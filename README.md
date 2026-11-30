# Android Screen Recorder — V0.1

A lightweight, native Android screen recording application built with **Kotlin**, **Jetpack Compose**, **Material 3**, **MVVM**, **MediaProjection**, **MediaRecorder (H.264 / AAC / MP4)**, and **MediaStore**.

---

## Features

- **Screen Capture & Encoding**: Native `MediaProjection` + `MediaRecorder` with hardware-assisted H.264 video (`30 FPS`), optional AAC microphone audio, and MP4 output saved to `Movies/ScreenRecorder` via `MediaStore`.
- **Automatic Aspect Ratio & Codec Detection**: Detects device display dimensions, preserves the original aspect ratio, aligns dimensions to 16px boundaries, and validates against the device's H.264 encoder capabilities (`720p` and `1080p`).
- **Background Recording & Persistent Notification**: Runs in an independent foreground service (`ScreenRecordService`) with a persistent notification and one-tap **Stop** action. Continues recording when minimized or removed from recent apps.
- **Explicit State Machine**: `Idle` → `Starting` → `Recording` → `Stopping` → `Error`, preventing duplicate sessions and safely handling rapid Start/Stop taps or system projection termination.
- **Recordings Manager**: View video thumbnails, file name, duration, size, and date; **Play**, **Share**, **Rename**, **Delete**, and **Sort** by date (Newest / Oldest).
- **Privacy First**: No internet permission, no analytics, no ads, no accessibility services, and no legacy storage permissions.

---

## Tech Stack

| Component | Version / Detail |
| --- | --- |
| Language | Kotlin 2.1.20 |
| UI | Jetpack Compose (BOM `2025.07.00`) + Material 3 (Light & Dark themes) |
| Architecture | MVVM (`MainViewModel` + `StateFlow` + `RecordingStateHolder` + `ScreenRecordService`) |
| Min / Target / Compile SDK | `29` (Android 10) / `36` (Android 16) / `36` |
| Build System | Gradle Kotlin DSL (`AGP 8.9.1`, `Gradle 8.11.1`, `JDK 17`) |

---

## Build & Installation Instructions

### Option 1: Build Debug APK Automatically via GitHub Actions (No Local Android Studio Required)

1. Extract this ZIP and push the project contents to a new GitHub repository (`main` or `master` branch).
2. Open your repository on GitHub and click the **Actions** tab.
3. Wait for the **Build Debug APK** workflow (`.github/workflows/build-debug-apk.yml`) to finish (you can also trigger it manually via **Run workflow**).
4. Click the completed workflow run → scroll to **Artifacts** → download **`AndroidScreenRecorder-debug-apk`**.
5. Unzip the downloaded artifact on your Android phone (Android 10+) and tap **`app-debug.apk`** to install (enable *Install unknown apps* if prompted).

### Option 2: Build Locally in Android Studio

1. Install **Android Studio** (Meerkat / Narwhal or newer) with **Android SDK Platform 36** and **JDK 17**.
2. Open the extracted `AndroidScreenRecorder` folder in Android Studio and let Gradle sync.
3. Connect an Android 10+ physical device (with USB Debugging enabled) and click **Run**, or build via CLI:
   ```bash
   gradle assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   *(If you prefer using `./gradlew`, run `gradle wrapper` once locally to generate the wrapper scripts and JAR.)*

---

## Manual Testing Checklist (Acceptance Tests)

Run all 10 tests on a physical Android 10–16 device:

- [ ] **1. Install & Launch**: Install `app-debug.apk` and verify clean launch in both Light and Dark system themes.
- [ ] **2. 5-Minute Recording with Microphone**: Select **Microphone** and **1080p**, grant permissions, record for 5 minutes, stop, and verify audio/video sync and clear playback.
- [ ] **3. Silent Recording**: Select **Silent** and **720p**, record for 30 seconds, stop, and verify silent MP4 playback.
- [ ] **4. Background Recording**: Start recording, minimize the app, open other apps (browser, settings, launcher), then return or stop from the notification.
- [ ] **5. Notification Stop Action**: Start recording, pull down the notification shade, tap **Stop**, and confirm the file is finalized and appears in **Recordings**.
- [ ] **6. MP4 Integrity**: Play saved MP4 files in the system gallery / video player and confirm valid duration, seeking, and no corruption.
- [ ] **7. 10 Consecutive Sessions**: Start and stop 10 back-to-back recordings without restarting the app; verify fresh consent prompt each time and all 10 files saved cleanly.
- [ ] **8. Denied Permissions**: Deny screen capture consent, deny microphone permission, and deny notification permission; verify meaningful error messages and zero crashes.
- [ ] **9. Share, Rename & Delete**: Rename a recording, share it to another app, and delete it; verify MediaStore updates immediately.
- [ ] **10. Portrait & Landscape**: Record a session starting in portrait, rotate mid-recording, and record another session starting in landscape; confirm no crashes or corrupt files.

---

## Known Limitations (V0.1 Scope)

- **No Internal Audio Capture**: Only silent and microphone audio are supported in V0.1 (`AudioPlaybackCapture` is intentionally out of scope).
- **Protected Content (`FLAG_SECURE`)**: Apps that mark their windows as secure (banking apps, DRM video) appear black in recordings, per Android platform security rules.
- **Mid-Recording Rotation**: Rotating the device while a recording is active keeps the encoder surface fixed at the starting orientation (letterboxed via `VirtualDisplay` auto-mirror) to avoid corrupting the H.264 MP4 stream.
- **Minimum Recording Duration**: Recordings stopped in under ~1 second before the encoder writes valid frames are automatically discarded to prevent corrupt 0-byte MP4 files.
- **Out-of-Scope Features**: Floating overlay controls, face camera, in-app video editor, ads, subscriptions, and cloud storage are intentionally excluded from V0.1.
