#!/usr/bin/env python3
"""Generate one image per storyboard scene and sequence them into an MP4.

This worker uses open Diffusers model weights locally. It does not call a paid
video-generation API. GPU acceleration is strongly recommended; CPU mode is
available for experimentation but can be very slow.
"""
from __future__ import annotations

import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any

import torch
from diffusers import AutoPipelineForText2Image


DEFAULT_MODEL = "stabilityai/sd-turbo"
MAX_SCENES = 20


def load_storyboard(path: Path) -> dict[str, Any]:
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, str):
        raw = json.loads(raw)
    if isinstance(raw, dict) and isinstance(raw.get("storyboardJson"), str):
        raw = json.loads(raw["storyboardJson"])
    if not isinstance(raw, dict) or not isinstance(raw.get("scenes"), list):
        raise ValueError("Storyboard JSON must contain a scenes array.")
    scenes = raw["scenes"]
    if not 2 <= len(scenes) <= MAX_SCENES:
        raise ValueError(f"Storyboard must contain 2 to {MAX_SCENES} scenes.")
    return raw


def ffmpeg_executable() -> str:
    system_ffmpeg = shutil.which("ffmpeg")
    if system_ffmpeg:
        return system_ffmpeg
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception as exc:
        raise RuntimeError("FFmpeg is required. Install ffmpeg or imageio-ffmpeg.") from exc


def run_checked(command: list[str]) -> None:
    command = list(command)
    if command and command[0] == "ffmpeg":
        command[0] = ffmpeg_executable()
    result = subprocess.run(command, capture_output=True, text=True)
    if result.returncode:
        detail = (result.stderr or result.stdout)[-4000:]
        raise RuntimeError(f"Command failed ({result.returncode}): {detail}")


def generate_images(storyboard: dict[str, Any], output_dir: Path,
                    model_id: str, device: str) -> list[tuple[Path, int]]:
    output_dir.mkdir(parents=True, exist_ok=True)
    actual_device = "cuda" if device == "auto" and torch.cuda.is_available() else device
    if actual_device == "auto":
        actual_device = "cpu"
    if actual_device == "cuda" and not torch.cuda.is_available():
        raise RuntimeError("CUDA was requested but no NVIDIA CUDA GPU is available.")

    dtype = torch.float16 if actual_device == "cuda" else torch.float32
    print(f"Loading image model {model_id} on {actual_device} ...", flush=True)
    pipeline = AutoPipelineForText2Image.from_pretrained(
        model_id, torch_dtype=dtype, use_safetensors=True
    )
    pipeline = pipeline.to(actual_device)
    if actual_device == "cuda":
        pipeline.enable_attention_slicing()

    generated: list[tuple[Path, int]] = []
    for index, scene in enumerate(storyboard["scenes"], start=1):
        if not isinstance(scene, dict):
            raise ValueError(f"Scene {index} must be a JSON object.")
        prompt = str(scene.get("visualPrompt") or scene.get("imagePrompt") or "").strip()
        if not prompt:
            raise ValueError(f"Scene {index} has no visualPrompt.")
        duration = int(scene.get("durationSeconds") or 5)
        duration = max(1, min(duration, 60))
        print(f"Generating scene {index}/{len(storyboard['scenes'])} ...", flush=True)
        image = pipeline(
            prompt=prompt,
            num_inference_steps=1,
            guidance_scale=0.0,
            width=512,
            height=512,
        ).images[0]
        image_path = output_dir / f"scene-{index:02d}.png"
        image.save(image_path, format="PNG")
        generated.append((image_path, duration))
        print(f"Saved {image_path}", flush=True)

    del pipeline
    if torch.cuda.is_available():
        torch.cuda.empty_cache()
    return generated


def assemble_video(scenes: list[tuple[Path, int]], output: Path,
                   aspect_ratio: str, fps: int) -> None:
    ffmpeg_executable()
    if aspect_ratio not in {"9:16", "16:9"}:
        raise ValueError("aspect ratio must be 9:16 or 16:9")
    width, height = (720, 1280) if aspect_ratio == "9:16" else (1280, 720)
    output.parent.mkdir(parents=True, exist_ok=True)
    clip_dir = output.parent / (output.stem + "-clips")
    clip_dir.mkdir(parents=True, exist_ok=True)
    clip_paths: list[Path] = []

    for index, (image_path, duration) in enumerate(scenes, start=1):
        clip_path = clip_dir / f"clip-{index:02d}.mp4"
        run_checked([
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
            "-loop", "1", "-framerate", str(fps), "-i", str(image_path),
            "-t", str(duration),
            "-vf", f"scale={width}:{height}:force_original_aspect_ratio=increase,"
                   f"crop={width}:{height},format=yuv420p",
            "-r", str(fps), "-an", "-c:v", "libx264", "-preset", "veryfast",
            "-crf", "23", "-movflags", "+faststart", str(clip_path)
        ])
        clip_paths.append(clip_path)

    concat_file = clip_dir / "concat.txt"
    concat_file.write_text(
        "".join(f"file '{p.resolve().as_posix()}'\n" for p in clip_paths), encoding="utf-8"
    )
    run_checked([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
        "-f", "concat", "-safe", "0", "-i", str(concat_file.resolve()),
        "-c", "copy", "-movflags", "+faststart", str(output.resolve())
    ])
    print(f"Final video: {output.resolve()}", flush=True)


def generate_wan_video(storyboard: dict[str, Any], output: Path,
                       aspect_ratio: str, device: str = "auto",
                       model_id: str = "Wan-AI/Wan2.1-T2V-1.3B-Diffusers") -> None:
    """Generate real temporal video clips with Wan2.1 and concatenate them."""
    from diffusers import DiffusionPipeline
    from diffusers.utils import export_to_video

    if shutil.which("ffmpeg") is None:
        raise RuntimeError("FFmpeg is required. Install it and ensure it is on PATH.")
    if aspect_ratio not in {"9:16", "16:9"}:
        raise ValueError("aspect ratio must be 9:16 or 16:9")
    actual_device = "cuda" if device == "auto" and torch.cuda.is_available() else device
    if actual_device != "cuda" or not torch.cuda.is_available():
        raise RuntimeError(
            "Wan2.1 T2V requires an NVIDIA CUDA GPU. Run this worker on a GPU runtime "
            "(for example, a Colab T4); free CPU-only Render is not supported."
        )

    scenes = storyboard.get("scenes")
    if not isinstance(scenes, list) or not 1 <= len(scenes) <= 6:
        raise ValueError("Wan2.1 supports 1 to 6 scenes per request to limit GPU time.")
    output.parent.mkdir(parents=True, exist_ok=True)
    clip_dir = output.parent / (output.stem + "-wan-clips")
    clip_dir.mkdir(parents=True, exist_ok=True)

    print(f"Loading Wan2.1 model {model_id} on CUDA ...", flush=True)
    pipe = DiffusionPipeline.from_pretrained(
        model_id, torch_dtype=torch.float16
    ).to("cuda")
    if hasattr(pipe, "enable_attention_slicing"):
        pipe.enable_attention_slicing()

    clips: list[Path] = []
    try:
        for index, scene in enumerate(scenes, start=1):
            if not isinstance(scene, dict):
                raise ValueError(f"Scene {index} must be a JSON object.")
            prompt = str(
                scene.get("visualPrompt") or scene.get("imagePrompt") or scene.get("prompt") or ""
            ).strip()
            if not prompt:
                raise ValueError(f"Scene {index} has no visualPrompt.")
            print(f"Generating Wan2.1 scene {index}/{len(scenes)} ...", flush=True)
            result = pipe(prompt, num_frames=49)
            frames = result.frames[0]
            clip_path = clip_dir / f"wan-scene-{index:02d}.mp4"
            export_to_video(frames, str(clip_path), fps=16)
            clips.append(clip_path)
            del result
    finally:
        del pipe
        if torch.cuda.is_available():
            torch.cuda.empty_cache()

    concat_file = clip_dir / "concat.txt"
    concat_file.write_text(
        "".join(f"file '{p.resolve().as_posix()}'\\n" for p in clips),
        encoding="utf-8"
    )
    run_checked([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
        "-f", "concat", "-safe", "0", "-i", str(concat_file.resolve()),
        "-c:v", "libx264", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
        str(output.resolve())
    ])
    print(f"Wan2.1 video: {output.resolve()}", flush=True)


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Generate storyboard images and sequence them into an MP4."
    )
    parser.add_argument("--storyboard", required=True, type=Path,
                        help="JSON returned by Riksdo's /api/v1/ai/storyboard")
    parser.add_argument("--output", type=Path, default=Path("output/riksdo-video.mp4"))
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--device", choices=("auto", "cpu", "cuda"), default="auto")
    parser.add_argument("--aspect-ratio", choices=("9:16", "16:9"), default="9:16")
    parser.add_argument("--fps", type=int, default=24)
    args = parser.parse_args()

    if not 12 <= args.fps <= 60:
        parser.error("--fps must be between 12 and 60")
    try:
        storyboard = load_storyboard(args.storyboard)
        image_dir = args.output.parent / (args.output.stem + "-images")
        scenes = generate_images(storyboard, image_dir, args.model, args.device)
        assemble_video(scenes, args.output, args.aspect_ratio, args.fps)
        return 0
    except Exception as exc:
        print(f"Video pipeline failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
