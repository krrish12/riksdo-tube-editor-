# Riksdo Tube Editor

An Android-first AI video creation and editing app inspired by modern mobile video editors.

## Architecture
- Android: Kotlin, Jetpack Compose, Material 3.
- Backend: Spring Boot service (to be added) keeps Gemini and media-provider credentials server-side.
- Gemini: story ideation, script generation, scene breakdowns, captions, and editing assistance.
- Video rendering: provider adapter; Gemini text generation is not itself a complete video-rendering pipeline.

## Android build
Open this repository in Android Studio with JDK 17 and Android SDK 35, then run the `app` configuration.

## Planned complete workflow
Idea → Gemini script/storyboard → scene assets → narration → editable timeline → MP4 export.
The app supports user-selected durations up to 5 minutes. Actual video generation and export require a configured backend and media provider.
