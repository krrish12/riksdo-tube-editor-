#!/usr/bin/env python3
"""Assemble storyboard stills into an MP4 using OpenCV."""
import json
import sys
from pathlib import Path

import cv2
import numpy as np


def fit_frame(image, width, height):
    ih, iw = image.shape[:2]
    scale = max(width / iw, height / ih)
    resized = cv2.resize(image, (round(iw * scale), round(ih * scale)), interpolation=cv2.INTER_AREA)
    y = max(0, (resized.shape[0] - height) // 2)
    x = max(0, (resized.shape[1] - width) // 2)
    frame = resized[y:y + height, x:x + width]
    if frame.shape[0] != height or frame.shape[1] != width:
        frame = cv2.resize(frame, (width, height), interpolation=cv2.INTER_AREA)
    return frame


def main():
    if len(sys.argv) != 3:
        raise SystemExit("Usage: opencv_render.py manifest.json output.mp4")
    manifest_path, output_path = map(Path, sys.argv[1:])
    data = json.loads(manifest_path.read_text(encoding="utf-8"))
    width, height = (720, 1280) if data["aspectRatio"] == "9:16" else (1280, 720)
    fps = 24
    output_path.parent.mkdir(parents=True, exist_ok=True)
    writer = cv2.VideoWriter(str(output_path), cv2.VideoWriter_fourcc(*"mp4v"), fps, (width, height))
    if not writer.isOpened():
        raise RuntimeError("OpenCV could not initialize the MP4 video writer.")
    try:
        for scene in data["scenes"]:
            image = cv2.imread(str(scene["image"]), cv2.IMREAD_COLOR)
            if image is None:
                raise RuntimeError("Could not read storyboard image: " + str(scene["image"]))
            frame = fit_frame(image, width, height)
            for _ in range(max(1, int(scene["durationSeconds"])) * fps):
                writer.write(frame)
    finally:
        writer.release()


if __name__ == "__main__":
    main()
