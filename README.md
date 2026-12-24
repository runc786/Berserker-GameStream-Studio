# Berserker Studio

A privacy-focused, multi-platform Android live streaming app built with **Kotlin**, **Jetpack Compose**, **RootEncoder**, and **Google ML Kit**.

Designed for mobile and PC-to-phone gamers who want full control over stream privacy, real-time face-tracking masks, and multi-platform broadcasting without relying on bloated third-party studio apps.

## Features

- **Multi-Platform Streaming** — Broadcast directly to **YouTube**, **Twitch**, **Kick**, **Facebook Live**, or any **Custom RTMP/RTMPS** endpoint.
- **PC & Phone Capture Modes** — Stream directly from your Android screen (`MediaProjection`) or ingest a local PC feed via **RTSP**.
- **Privacy-First Architecture**
  - `FLAG_SECURE` applied to both the main studio UI and the floating overlay so stream keys, server URLs, and personal info are blocked from screen capture.
  - Auto-blackout **Privacy Shield** while live.
  - Stream keys and server URLs are masked with `*` by default and **hard-locked** from being revealed during an active broadcast.
- **Real-Time Face-Tracking Masks (Offline)** — Uses **ML Kit Face Detection** + **CameraX** to lock cartoon/hero masks to your face, with smooth interpolation, front-camera mirroring, and a manual **Calibrate Face Lock** button.
- **Stream Focus Mode (Auto DND)** — Automatically enables Do Not Disturb (`INTERRUPTION_FILTER_NONE`) when you go live to block floating calls, messages, and popups, and restores your previous mode when the stream ends.
- **Disconnect Detection & Alerts** — Monitors `RootEncoder` connection callbacks and fires a high-priority notification immediately if a long-duration stream drops or disconnects.
- **Floating Overlay Controls** — Compact draggable `● LIVE` / `● OFFLINE` pill with quick **Mute**, **Cam**, **Flip**, and **End** controls.
- **Account Switching** — Integrated Android `AccountManager` picker for fast YouTube channel switching.

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3
- **Streaming Engine:** [RootEncoder](https://github.com/pedroSG94/RootEncoder) (RTMP/RTMPS/RTSP)
- **Camera & Face Tracking:** CameraX, Google ML Kit Face Detection (`com.google.mlkit:face-detection:16.1.7`)
- **Auth & APIs:** Google Identity Services (`AuthorizationClient`), YouTube Live Streaming API

## Project Structure

```text
app/src/main/java/com/aruncharak/gamestream/
├── MainActivity.kt         # Compose UI, privacy shield, DND mode, locked key controls
├── StreamStudioService.kt  # Foreground streaming service, ConnectChecker, disconnect alerts
├── OverlayService.kt       # Floating draggable pill (FLAG_SECURE)
├── FacecamOverlay.kt       # CameraX preview + ML Kit face tracking & calibration
├── FaceMaskManager.kt      # Offline mask catalog & bitmap loader
├── StreamPlatform.kt       # Ingest URLs for YouTube, Twitch, Kick, Facebook, Custom RTMP
├── AudioRouter.kt          # Mic routing & status tracking
└── YouTubeLiveApi.kt       # YouTube broadcast creation & teardown
```

## Setup

1. Clone the repository and open it in **Android Studio**.
2. Sync Gradle to download dependencies (including `RootEncoder`, CameraX, and ML Kit Face Detection).
3. On your Android device, grant the requested runtime permissions:
   - **Camera & Microphone**
   - **Display over other apps** (for the floating pill)
   - **Do Not Disturb access** (for blocking popups/calls while live)
4. Select your platform, paste your server URL & stream key (or connect YouTube), optionally calibrate your face mask, and tap **Go Live**.

## License

MIT License — feel free to use, modify, and contribute.
