# Riksdo Tube Editor

Android-first AI video creator built with Kotlin, Jetpack Compose, Spring Boot and Google Gemini.

## Current workflow
- Generate a multilingual script and scene-by-scene storyboard with Gemini.
- Generate short text-to-video clips with Gemini Omni 1.2 Flash using the Gemini Interactions API.
- Choose an image as the starting frame for image-to-video generation.
- Poll generation status and download the completed MP4 through the backend.
- Keep Gemini credentials on the backend; they are never embedded in the Android APK.

## Video length
Gemini Omni video generation currently returns short clips (the app allows 5–15 seconds per clip). The 15–300 second project duration setting is for storyboard planning. Automatic multi-clip sequencing, stitching into a single long video, full multitrack timeline editing, voice/music track controls and saved project library are not yet implemented.

## Backend configuration
Set these environment variables on the backend host:
- `GEMINI_API_KEY`: required for both storyboard and video generation.
- `GEMINI_MODEL`: defaults to `gemini-2.5-flash` for storyboard generation.
- `OMNI_VIDEO_MODEL`: defaults to `gemini-omni-1.2-flash`.

The old Gemini Developer API Veo preview integration has been removed because those preview models were retired. If you require Veo 3.1 specifically, use its generally available models through Google Cloud's Gemini Enterprise Agent Platform instead.

## API
- `GET /api/v1/health`
- `POST /api/v1/ai/storyboard`
- `POST /api/v1/videos/generate` with `prompt`, optional `imageBase64` / `imageMimeType`, `aspectRatio` and `durationSeconds` (5–15).
- `GET /api/v1/videos/operations?name=<interactionId>`
- `GET /api/v1/videos/download?interactionId=<interactionId>` returns the MP4 via a backend proxy.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. CI runs the Android debug APK build and backend Maven tests.
