# Riksdo Tube Editor

Android-first AI video creator built with Kotlin, Jetpack Compose, Spring Boot, Gemini and Google Veo.

## Current workflow
- Generate a multilingual script and scene-by-scene storyboard with Gemini.
- Start asynchronous text-to-video generation with Veo through the backend.
- Poll Veo operation status without exposing provider credentials in the Android APK.
- Android app supports portrait, landscape and square framing; duration planning up to 5 minutes.

## Important provider limits
A single Veo generation is a short clip (the current integration requests 4–8 seconds). The 15–300 second setting in the storyboard screen is a target for script/storyboard planning; it does not yet automatically create and stitch enough clips for a finished 5-minute film. Timeline editing, voice/music tracks, project persistence and MP4 assembly remain separate production features. Veo availability, model access, quotas and billing depend on the Google AI account and selected model.

## Backend configuration
Set these environment variables on the backend host:
- `GEMINI_API_KEY`: required for Gemini storyboard generation.
- `VEO_API_KEY`: optional separate key for Veo; defaults to `GEMINI_API_KEY`.
- `VEO_MODEL`: defaults to `veo-3.1-generate-preview`.
- `GEMINI_MODEL`: defaults to `gemini-2.5-flash`.

Never put provider keys in Android resources, BuildConfig, source control or client requests.

## API
- `GET /api/v1/health`
- `POST /api/v1/ai/storyboard`
- `POST /api/v1/videos/generate` with `prompt`, optional `aspectRatio` and `durationSeconds` (4–8).
- `GET /api/v1/videos/operations?name=<operationName>`

## Build
Open in Android Studio with JDK 17 and Android SDK 35. CI runs the Android debug APK build and backend Maven tests.
