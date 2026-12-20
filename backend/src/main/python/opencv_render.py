#!/usr/bin/env python3
"""Create a cinematic MP4 with animated camera moves and spoken narration."""
import json
import subprocess
import sys
from pathlib import Path

import cv2
import numpy as np


def prepare_scene(image, width, height):
    # Overscan once so each frame can move independently without black borders.
    return cv2.resize(
        image,
        (int(width * 1.28), int(height * 1.28)),
        interpolation=cv2.INTER_LINEAR,
    )


def cinematic_frame(prepared, width, height, progress, scene_index):
    ph, pw = prepared.shape[:2]
    # Slow push-in plus a visible lateral camera drift, alternating direction.
    zoom = 1.03 + 0.17 * progress
    crop_w = max(width, min(pw, int(pw / zoom)))
    crop_h = max(height, min(ph, int(ph / zoom)))
    max_x = max(0, pw - crop_w)
    max_y = max(0, ph - crop_h)
    direction = 1 if scene_index % 2 == 0 else -1
    travel = 0.18 + 0.64 * progress
    x = int(max_x * (travel if direction > 0 else 1.0 - travel))
    y = int(max_y * (0.35 + 0.30 * progress))
    crop = prepared[y:y + crop_h, x:x + crop_w]
    frame = cv2.resize(crop, (width, height), interpolation=cv2.INTER_LINEAR)
    return cv2.convertScaleAbs(frame, alpha=1.06, beta=-3)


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
    previous_scene_frame = None
    try:
        for scene_index, scene in enumerate(scenes):
            image = cv2.imread(str(scene["image"]), cv2.IMREAD_COLOR)
            if image is None:
                raise RuntimeError("Could not read storyboard image: " + str(scene["image"]))
            prepared = prepare_scene(image, width, height)
            seconds = max(1, int(scene["durationSeconds"]))
            frame_count = seconds * fps
            previous_frame = None
            for frame_number in range(frame_count):
                progress = frame_number / max(1, frame_count - 1)
                frame = cinematic_frame(prepared, width, height, progress, scene_index)
                # Short cross-dissolve between scenes instead of abrupt slideshow cuts.
                fade_frames = max(1, int(fps * 0.45))
                if scene_index > 0 and frame_number < fade_frames and previous_scene_frame is not None:
                    alpha = (frame_number + 1) / fade_frames
                    frame = cv2.addWeighted(previous_scene_frame, 1.0 - alpha, frame, alpha, 0)
                writer.write(frame)
                previous_frame = frame
            previous_scene_frame = previous_frame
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
        "tamil": "ta-IN-PallaviNeural",
        "kannada": "kn-IN-SapnaNeural",
        "malayalam": "ml-IN-SobhanaNeural",
        "marathi": "mr-IN-AarohiNeural",
        "bengali": "bn-IN-TanishaaNeural",
    }
    voice = voices.get(language, "en-IN-NeerjaNeural")
    narration_path = output_path.with_name("voiceover.mp3")
    edge_tts = "/opt/venv/bin/edge-tts"
    # Slightly slower pacing and explicit punctuation help neural TTS sound less rushed.
    narration = narration.replace("…", ". ").replace(";", ", ")
    run([edge_tts, "--voice", voice, "--rate=-8%", "--pitch=+0Hz",
         "--text", narration, "--write-media", str(narration_path)])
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
