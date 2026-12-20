# Riksdo Tube Editor

Android-first AI video creator built with Kotlin, Jetpack Compose, Spring Boot and Google Gemini.

## Scene animation with FOMM

The repository includes an optional First Order Motion Model (FOMM) worker for animating a still scene image with movement taken from a driving video. It is not text-to-video and does not invent motion from a prompt. See [python-video-worker/FOMM_SETUP.md](python-video-worker/FOMM_SETUP.md).

The FOMM worker requires a compatible pretrained checkpoint and a GPU-capable host for practical generation. The existing free Render CPU service is not suitable for FOMM inference. The worker is separate from the backend and is not automatically deployed by the Render Blueprint.

Configure these backend environment variables after deploying a compatible worker:
- `FOMM_WORKER_URL`: base URL of the FOMM worker.
- `FOMM_WORKER_TOKEN`: same bearer token configured as `RIKSDO_WORKER_TOKEN` on the worker.

The backend proxy endpoint is `POST /api/v1/videos/fomm/animate` with multipart fields `source_image` and `driving_video`. It returns an MP4 scene clip.

## Existing video workflow

- Gemini creates scripts and scene-by-scene storyboards.
- The storyboard renderer generates still scene images and assembles them with camera movement, transitions and voice-over. This is an image-based fallback, not genuine generative video.
- FOMM adds image animation when a suitable driving clip and compatible checkpoint are supplied.
- The existing clip merge endpoint can assemble MP4 clips.

## Backend configuration

Set `GEMINI_API_KEY` on the backend host. Keep API keys and worker tokens server-side; never embed them in the Android APK.

## API

- `GET /api/v1/health`
- `POST /api/v1/ai/storyboard`
- `POST /api/v1/videos/storyboard-render`
- `GET /api/v1/videos/storyboard-render/{jobId}`
- `GET /api/v1/videos/storyboard-render/{jobId}/scenes/{sceneIndex}/preview`
- `GET /api/v1/videos/storyboard-render/{jobId}/download`
- `POST /api/v1/videos/fomm/animate`
- `GET /api/v1/videos/fomm/health`
- `POST /api/v1/videos/merge`

## Build

Open in Android Studio with JDK 17 and Android SDK 35. CI runs the Android debug APK build and backend Maven tests.
