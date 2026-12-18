# Riksdo AI backend

Spring Boot 3 / Java 17 service. Gemini credentials must be configured as backend environment variables.

## Environment
- `GEMINI_API_KEY`: required; never place this value in the Android app or commit it.
- `GEMINI_MODEL`: optional; defaults to `gemini-2.5-flash`.
- `GEMINI_BASE_URL`: optional; defaults to the Gemini Developer API base URL.
- `PORT`: optional; defaults to 8080.

## API
- `GET /api/v1/health`
- `POST /api/v1/ai/storyboard`

Example request:
```json
{
  "prompt": "A hopeful short film about a student building a community garden",
  "language": "Telugu",
  "durationSeconds": 60,
  "aspectRatio": "9:16",
  "inputMode": "text_to_video"
}
```

The storyboard endpoint creates script and scene instructions only. Actual video rendering, voice generation, music licensing, timeline editing, and final MP4 export are separate production features and must not be represented as complete until their providers and media pipeline are implemented and tested.

## Local run
```bash
mvn spring-boot:run
```
