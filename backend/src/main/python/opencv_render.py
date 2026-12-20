#!/usr/bin/env python3
"""Create a cinematic MP4 with animated camera moves and spoken narration."""
import json
import subprocess
import sys
from pathlib import Path

import cv2
import numpy as np


def cinematic_frame(image, width, height, progress, scene_index):
    ih, iw = image.shape[:2]
    # Gentle alternating push-in / pull-out with a slow horizontal drift.
    direction = 1.0 if scene_index % 2 == 0 else -1.0
    zoom = 1.04 + 0.12 * progress
    scaled_w = max(width, int(width * zoom))
    scaled_h = max(height, int(height * zoom))
    resized = cv2.resize(image, (scaled_w, scaled_h), interpolation=cv2.INTER_CUBIC)
    extra_x = max(0, scaled_w - width)
    extra_y = max(0, scaled_h - height)
    drift = (progress - 0.5) * 0.65 * direction
    x = int(extra_x * (0.5 + drift))
    y = int(extra_y * (0.5 - drift * 0.25))
    x = max(0, min(extra_x, x))
    y = max(0, min(extra_y, y))
    frame = resized[y:y + height, x:x + width].copy()
    # Subtle cinematic contrast and color treatment without changing image identity.
    frame = cv2.convertScaleAbs(frame, alpha=1.06, beta=-3)
    return frame


def run(command):
    result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if result.returncode != 0:
        raise RuntimeError(result.stdout[-2500:] or "Media processing command failed.")


def main():
    if len(sys.argv) != 3:
        raise SystemExit("Usage: opencv_render.py manifest.json output.mp4")
    manifest_path, output_path = map(Path, sys.argv[1:])
    data = json.loads(manifest_path.read_text(encoding="utf-8"))
    width, height = (640, 1138) if data["aspectRatio"] == "9:16" else (1138, 640)
    fps = 20
    scenes = data["scenes"]
    total_seconds = sum(max(1, int(s["durationSeconds"])) for s in scenes)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    silent_path = output_path.with_name("silent-video.mp4")
    writer = cv2.VideoWriter(str(silent_path), cv2.VideoWriter_fourcc(*"mp4v"), fps, (width, height))
    if not writer.isOpened():
        raise RuntimeError("OpenCV could not initialize the MP4 video writer.")
    try:
        for scene_index, scene in enumerate(scenes):
            image = cv2.imread(str(scene["image"]), cv2.IMREAD_COLOR)
            if image is None:
                raise RuntimeError("Could not read storyboard image: " + str(scene["image"]))
            seconds = max(1, int(scene["durationSeconds"]))
            frame_count = seconds * fps
            for frame_number in range(frame_count):
                progress = frame_number / max(1, frame_count - 1)
                if frame_number == 0:
                    prepared = cv2.resize(image, (max(width, int(width * 1.16)), max(height, int(height * 1.16))), interpolation=cv2.INTER_LINEAR)
                ph, pw = prepared.shape[:2]
                zoom = 1.04 + 0.12 * progress
                cw = max(width, min(pw, int(width * 1.16 / zoom)))
                ch = max(height, min(ph, int(height * 1.16 / zoom)))
                crop = prepared[(ph-ch)//2:(ph-ch)//2+ch, (pw-cw)//2:(pw-cw)//2+cw]
                frame = cv2.resize(crop, (width, height), interpolation=cv2.INTER_LINEAR)
                writer.write(cv2.convertScaleAbs(frame, alpha=1.04, beta=-2))
    finally:
        writer.release()

    narration = " ".join(str(s.get("narration", "")).strip() for s in scenes if str(s.get("narration", "")).strip())
    if not narration:
        narration = str(data.get("narration", "")).strip()
    if not narration:
        raise RuntimeError("Storyboard contains no narration text; cannot create the requested voice-over.")

    language = str(data.get("language", "English")).lower()
    voices = {
        "telugu": "te-IN-ShrutiNeural",
        "hindi": "hi-IN-SwaraNeural",
        "english": "en-IN-NeerjaNeural",
    }
    voice = voices.get(language, "en-IN-NeerjaNeural")
    narration_path = output_path.with_name("voiceover.mp3")
    edge_tts = "/opt/venv/bin/edge-tts"
    run([edge_tts, "--voice", voice, "--text", narration, "--write-media", str(narration_path)])
    # Keep the full video duration; optionally mix user-selected background music under narration.
    music_path = data.get("musicPath")
    if music_path and Path(music_path).is_file():
        run([
            "ffmpeg", "-y", "-i", str(silent_path), "-i", str(narration_path),
            "-stream_loop", "-1", "-i", str(music_path),
            "-filter_complex",
            "[1:a]volume=1.0[voice];[2:a]volume=0.18[music];[voice][music]amix=inputs=2:duration=first:dropout_transition=2[a]",
            "-map", "0:v:0", "-map", "[a]", "-c:v", "copy", "-c:a", "aac",
            "-t", str(total_seconds), "-movflags", "+faststart", str(output_path)
        ])
    else:
        run([
            "ffmpeg", "-y", "-i", str(silent_path), "-i", str(narration_path),
            "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac",
            "-af", "apad", "-t", str(total_seconds), "-movflags", "+faststart", str(output_path)
        ])
    silent_path.unlink(missing_ok=True)
    narration_path.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
