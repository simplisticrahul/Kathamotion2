# KathaMotion Native — 100% Pure Kotlin + Jetpack Compose Android App

Zero WebView, zero HTML wrapper. Every screen, 2D cutout renderer, TTS voice, and MP4 video encoder is written natively in Kotlin for Android.

## Native Architecture
- **Jetpack Compose + Material 3 (`KathaStudioApp.kt`)**: Native dark studio UI with Timeline, JSON Studio, Cast & Scenes, and Export tabs.
- **Native 2D Canvas Engine (`KathaCanvasRenderer.kt`)**: Parses your exact KathaMotion JSON schema (`palettes`, `scenes`, `actors`, `shots`, `camera`, `cast`, `bg`/`fg` vector primitives) and renders 60 FPS animations with blinking, breathing, lip-sync, camera zoom/shake, vignette, and Hindi/English captions.
- **Hardware H.264 MP4 Exporter (`NativeMp4Exporter.kt`)**: Uses Android `MediaCodec` (`video/avc`) + `MediaMuxer` to export 16:9 (`1280x720`) or 9:16 (`720x1280`) MP4 videos directly to Android `Downloads`.
- **Native Android TTS (`NativeTtsManager.kt`)**: Speaks Hindi (`hi-IN`) and English (`en-US`) shot narration natively.
