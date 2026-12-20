#!/usr/bin/env python3
"""FOMM image animation worker. Requires a compatible pretrained checkpoint."""
from __future__ import annotations

import os
import subprocess
import tempfile
from pathlib import Path

from fastapi import FastAPI, File, Header, HTTPException, UploadFile
from fastapi.responses import FileResponse

app = FastAPI(title="Riksdo FOMM Animation Worker", version="1.0.0")
ROOT = Path(os.getenv("FOMM_REPO_DIR", "/opt/first-order-model"))
CONFIG = Path(os.getenv("FOMM_CONFIG", str(ROOT / "config" / "vox-256.yaml")))
CHECKPOINT = Path(os.getenv("FOMM_CHECKPOINT", "/models/vox.pth.tar"))
MAX_BYTES = int(os.getenv("FOMM_MAX_UPLOAD_BYTES", str(25 * 1024 * 1024)))


def authorize(value: str | None) -> None:
    token = os.getenv("RIKSDO_WORKER_TOKEN", "").strip()
    if token and value != f"Bearer {token}":
        raise HTTPException(status_code=401, detail="Worker token is missing or invalid.")


async def save_upload(upload: UploadFile, destination: Path, allowed: set[str]) -> None:
    suffix = Path(upload.filename or "").suffix.lower()
    if suffix not in allowed:
        raise HTTPException(status_code=400, detail=f"Unsupported file type: {suffix or 'none'}")
    total = 0
    with destination.open("wb") as target:
        while chunk := await upload.read(1024 * 1024):
            total += len(chunk)
            if total > MAX_BYTES:
                raise HTTPException(status_code=413, detail="Upload exceeds worker size limit.")
            target.write(chunk)
    if total == 0:
        raise HTTPException(status_code=400, detail="Uploaded file is empty.")


@app.get("/health")
def health() -> dict[str, object]:
    return {
        "status": "ok" if ROOT.is_dir() and CONFIG.is_file() and CHECKPOINT.is_file() else "not_ready",
        "service": "riksdo-fomm-worker",
        "repositoryPresent": ROOT.is_dir(),
        "configPresent": CONFIG.is_file(),
        "checkpointPresent": CHECKPOINT.is_file(),
    }


@app.post("/animate")
async def animate(
    source_image: UploadFile = File(...),
    driving_video: UploadFile = File(...),
    authorization: str | None = Header(default=None),
) -> FileResponse:
    authorize(authorization)
    if not CONFIG.is_file() or not CHECKPOINT.is_file() or not (ROOT / "demo.py").is_file():
        raise HTTPException(
            status_code=503,
            detail="FOMM is not ready. Install the model repository and configure FOMM_CONFIG and FOMM_CHECKPOINT.",
        )

    work = Path(tempfile.mkdtemp(prefix="riksdo-fomm-"))
    source = work / "source.png"
    driving = work / "driving.mp4"
    result = work / "animated.mp4"
    await save_upload(source_image, source, {".png", ".jpg", ".jpeg", ".webp"})
    await save_upload(driving_video, driving, {".mp4", ".mov", ".avi", ".webm"})

    command = [
        "python", str(ROOT / "demo.py"),
        "--config", str(CONFIG),
        "--checkpoint", str(CHECKPOINT),
        "--source_image", str(source),
        "--driving_video", str(driving),
        "--result_video", str(result),
    ]
    try:
        completed = subprocess.run(
            command, cwd=ROOT, capture_output=True, text=True,
            timeout=int(os.getenv("FOMM_TIMEOUT_SECONDS", "600")), check=False,
        )
    except subprocess.TimeoutExpired as exc:
        raise HTTPException(status_code=504, detail="FOMM animation timed out.") from exc

    if completed.returncode != 0 or not result.is_file():
        detail = (completed.stderr or completed.stdout or "FOMM did not create an output video")[-1800:]
        raise HTTPException(status_code=503, detail=f"FOMM animation failed: {detail}")

    return FileResponse(result, media_type="video/mp4", filename="riksdo-animated-scene.mp4")
