#!/usr/bin/env python3
"""Small local HTTP wrapper for the Riksdo Diffusers image-sequence worker."""
from __future__ import annotations

import os
import tempfile
from pathlib import Path
from typing import Any

from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field

from generate_video import assemble_video, generate_images, generate_wan_video

app = FastAPI(title="Riksdo Local Video Worker", version="1.0.0")


class GenerateRequest(BaseModel):
    storyboard: dict[str, Any]
    aspectRatio: str = "9:16"
    fps: int = Field(default=24, ge=12, le=60)
    model: str = "stabilityai/sd-turbo"
    device: str = "auto"


def authorize(authorization: str | None) -> None:
    expected = os.getenv("RIKSDO_WORKER_TOKEN", "").strip()
    if expected and authorization != f"Bearer {expected}":
        raise HTTPException(status_code=401, detail="Worker token is missing or invalid.")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "riksdo-local-video-worker"}


@app.post("/generate")
def generate(
    request: GenerateRequest,
    authorization: str | None = Header(default=None),
) -> FileResponse:
    authorize(authorization)
    scenes = request.storyboard.get("scenes")
    if not isinstance(scenes, list) or not 2 <= len(scenes) <= 20:
        raise HTTPException(status_code=400, detail="Storyboard must contain 2 to 20 scenes.")
    if request.aspectRatio not in {"9:16", "16:9"}:
        raise HTTPException(status_code=400, detail="aspectRatio must be 9:16 or 16:9.")
    if request.device not in {"auto", "cpu", "cuda"}:
        raise HTTPException(status_code=400, detail="device must be auto, cpu, or cuda.")

    # Keep the generated artifact in a persistent temp location long enough for
    # FileResponse to stream it. The OS temp directory cleans it up later.
    root = Path(tempfile.mkdtemp(prefix="riksdo-worker-"))
    output = root / "riksdo-generated.mp4"
    try:
        if request.model == "Wan-AI/Wan2.1-T2V-1.3B-Diffusers":
            generate_wan_video(
                request.storyboard, output, request.aspectRatio, request.device, request.model
            )
        else:
            image_dir = root / "images"
            generated = generate_images(request.storyboard, image_dir, request.model, request.device)
            assemble_video(generated, output, request.aspectRatio, request.fps)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"Local generation failed: {exc}") from exc

    return FileResponse(
        path=output,
        media_type="video/mp4",
        filename="riksdo-generated.mp4",
        background=None,
    )
