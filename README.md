# Riksdo Tube Editor

Android-first AI video creator built with Kotlin, Jetpack Compose, Spring Boot and Google Gemini.

## AI creation
- Gemini creates multilingual scripts and scene-by-scene storyboards.
- **Gemini Omni 1.2 Flash** creates genuine text-to-video or image-to-video clips with generated motion and native audio.
- Omni clips are currently 3–15 seconds per generation. Longer projects are made by creating multiple clips and assembling them.
- The storyboard renderer remains available as a lower-cost fallback. It generates still images and adds camera movement, transitions and a voice-over; it is not genuine AI video generation.

## Editor workflow
- Create a script and storyboard from a text idea.
- Choose text-to-video or provide a reference image for image-to-video.
- Generate a real Omni clip and save the returned MP4.
- Use the storyboard renderer for a multi-scene draft with voice-over and optional background music.
- The existing scene timeline supports reordering and duration changes. Full YouTube Create-style multitrack editing, independent track trimming/keyframes and a saved project library remain future work.

## Backend configuration
Set `GEMINI_API_KEY` on the backend host. It is used only by Spring Boot and is never embedded in the Android APK.
- `GEMINI_MODEL`: storyboard model (default `gemini-3.5-flash-lite`).
- `OMNI_VIDEO_MODEL`: defaults to `gemini-omni-1.2-flash`.
- `GEMINI_BASE_URL`: defaults to `https://generativelanguage.googleapis.com/v1beta`.

## API
- `GET /api/v1/health`
- `POST /api/v1/ai/storyboard`
- `POST /api/v1/videos/omni/generate`: JSON fields `prompt`, optional `imageBase64` and `imageMimeType`, `durationSeconds` (3–15), `aspectRatio` (9:16 or 16:9), and optional `resolution` (360p, 720p, 1080p, 4k). Returns a base64-encoded MP4.
- `POST /api/v1/videos/storyboard-render`: submit a multi-scene image-based draft.
- `GET /api/v1/videos/storyboard-render/{jobId}`: poll the draft job.
- `GET /api/v1/videos/storyboard-render/{jobId}/scenes/{sceneIndex}/preview`: fetch a scene preview.
- `GET /api/v1/videos/storyboard-render/{jobId}/download`: download the draft MP4.
- `POST /api/v1/videos/merge`: assemble 2–20 MP4 clips.

## Cost and limits
Gemini Omni video generation is a metered API feature and is not guaranteed to be free. Use short clips and check Google AI Studio usage and billing before generating at scale. The storyboard fallback uses a third-party image service whose availability and free quota can change.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. CI runs the Android debug APK build and backend Maven tests.
