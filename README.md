# Riksdo Tube Editor

Android-first AI video creator built with Kotlin, Jetpack Compose, Spring Boot and Google Gemini.

## Current workflow
- Generate a multilingual script and scene-by-scene storyboard with Gemini.
- Generate text-to-video or image-to-video clips with Gemini Omni 1.2 Flash through the Gemini Interactions API.
- Poll each generation and download its MP4 through the backend.
- Join multiple generated MP4 clips into one project export using the backend FFmpeg merge endpoint.
- Keep Gemini credentials on the backend; they are never embedded in the Android APK.

## Video length
Gemini Omni generates individual clips of 3–15 seconds. The app's 15–300 second setting controls storyboard planning; a longer final video is assembled from multiple scene clips. The merge endpoint accepts 2–20 clips (up to 50 MB each and 250 MB total). Full multitrack timeline editing, independent voice/music track controls and a saved project library are not yet implemented.

## Backend configuration
Set these environment variables on the backend host:
- `GEMINI_API_KEY`: required for storyboard and video generation.
- `GEMINI_MODEL`: defaults to `gemini-2.5-flash` for storyboard generation.
- `OMNI_VIDEO_MODEL`: defaults to `gemini-omni-1.2-flash`.

The old Gemini Developer API Veo preview integration has been removed because those preview models were retired. If you require Veo 3.1 specifically, use its generally available models through Google Cloud's Gemini Enterprise Agent Platform instead.

## API
- `GET /api/v1/health`
- `POST /api/v1/ai/storyboard`
- `POST /api/v1/videos/generate` with `prompt`, optional `imageBase64` / `imageMimeType`, `aspectRatio` and `durationSeconds` (5–15).
- `GET /api/v1/videos/operations?name=<interactionId>`
- `GET /api/v1/videos/download?interactionId=<interactionId>` returns one generated MP4.
- `POST /api/v1/videos/merge` accepts multipart `clips` MP4 files in scene order and returns one assembled MP4.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. CI runs the Android debug APK build and backend Maven tests.
