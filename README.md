<div align="center">

<img src="android/app/src/main/res/drawable/ic_app_logo.png" alt="PureRust Tube Logo" width="120" height="120" />

# PureRust Tube

**A fast, ad-free YouTube & YouTube Music client for Android — powered by a native Rust core and crafted with Samsung One UI 7/8 ergonomics.**

[![Release](https://img.shields.io/github/v/release/tiem-alpha/youtube?style=for-the-badge&color=FF6B6B&label=Latest%20Release)](https://github.com/tiem-alpha/youtube/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/tiem-alpha/youtube/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Rust](https://img.shields.io/badge/Rust-Native%20JNI%20Core-DEA584?style=for-the-badge&logo=rust&logoColor=black)](https://www.rust-lang.org/)
[![Media3](https://img.shields.io/badge/AndroidX-Media3%20ExoPlayer-4285F4?style=for-the-badge&logo=google&logoColor=white)](https://developer.android.com/media/media3)

[Features](#-features) • [Architecture](#-architecture) • [Download & Install](#-download--install) • [Build from Source](#-build-from-source) • [Tech Stack](#-tech-stack)

</div>

---

## ✨ Features

### 🎨 Samsung One UI 7 / 8 Ergonomic Design
- **One-Handed Layout:** Collapsible *Expandable Toolbar* (`240dp` → `56dp`) with smooth scroll-linked transitions, bottom-anchored dialogs, and a floating pill bottom navigation bar (`Explore`, `Shorts`, `Library`, `Account`).
- **Adaptive Themes:** *Soft Pastel Office* palette for Light Mode and true `#000000` *OLED Black* for Dark Mode.
- **Smart Search & Navigation:** Top pill search bar with 600ms debounced queries, recent search chips, a thumb-reachable *Floating Search* FAB, and an auto-hiding *Go-to-Top* button.

### 🚀 High-Performance Rust + Media3 Engine
- **Zero-Ad, No-API-Key Streaming:** Directly queries YouTube InnerTube APIs with a native Rust core (`libpurerust_core.so`) exposed via JNI (with automatic Kotlin fallback).
- **Client Racing & In-Flight Deduplication:** Races `ANDROID_VR`, `VISIONOS`, and `IOS` InnerTube clients in parallel, cancels slower requests, and falls back to Piped mirrors if needed.
- **Anti-Throttling Chunked Streaming:** Custom `YoutubeChunkedDataSource` wraps `OkHttpDataSource` with `1.5 MB` HTTP Range requests to bypass YouTube CDN progressive throttling.
- **Instant Playback & Seeking:** Tuned ExoPlayer buffer profile (`650ms` playback start, `15s` back-buffer for instant `-10s` rewind from RAM) with automatic prefetching of the next 2 queued videos.

### 🎧 Seamless Background Playback & Queue
- **True Background Audio:** Automatically switches to **Audio-Only** mode when backgrounded or when the screen turns off to save battery and bandwidth, then cleanly re-binds the video surface on resume with zero black screens.
- **Reliable Foreground Service:** Runs a `MediaSessionService` with `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`, `PARTIAL_WAKE_LOCK`, `WifiLock`, and full Lock Screen / Notification media controls with high-res thumbnails.
- **Queue & Library Management:** Add to queue, save to *Watch Later*, download directly via Android `DownloadManager`, share links, hide/report videos, and view local watch history.

### 📱 Dedicated YouTube Shorts
- **Full-Screen Vertical Pager:** Streams real YouTube Shorts (`reelItemRenderer` / `shortsLockupViewModel`) with pre-fetching for the next 2 Shorts.
- **Smart Lifecycle:** Automatically pauses when backgrounded or switching tabs instead of leaking into background audio.

### 🧠 Local Personalization & Optional Account Sync
- **Privacy-First Recommendations:** Learns your favorite topics, channels, and recent searches locally (`SharedPreferences`) and streams diverse home feeds progressively via `channelFlow`.
- **Optional Encrypted Login:** Sign in via WebView to sync account sessions using `androidx.security:security-crypto` and Rust-computed `SAPISIDHASH` authentication.

---

## 🏗 Architecture

```mermaid
flowchart TD
    UI["Jetpack Compose UI (One UI 7/8)\nHome • Shorts • NowPlaying • Library • Account"]
    SVC["PurePlaybackService\nMediaSessionService • Foreground MediaStyle • WakeLock • ExoPlayer"]
    CDS["YoutubeChunkedDataSource\n1.5 MB HTTP Range Chunking"]
    REPO["InnerTubeRepository\nClient Racing • In-Flight Dedup • Progressive Feed • Shorts"]
    BRIDGE["RustCoreBridge\nJNI C-ABI + Kotlin Fallback"]
    RUST["Rust Native Core (purerust_core)\ninnertube • extractor • dash • auth • ffi"]
    YT["YouTube InnerTube API & googlevideo.com CDN"]

    UI -->|"Commands & StateFlow"| SVC
    UI -->|"Feed / Search / Shorts Flow"| REPO
    SVC -->|"Player Bundle & Prefetch"| REPO
    SVC -->|"Adaptive & Audio Streams"| CDS
    CDS -->|"Streaming OkHttpClient"| YT
    REPO -->|"API OkHttpClient"| YT
    REPO -->|"Requests & SAPISIDHASH"| BRIDGE
    BRIDGE -->|"JNI"| RUST
```

### Project Structure

```text
youtubr_pure/
├── android/                  # Android app (Kotlin, Jetpack Compose, Media3)
│   └── app/src/main/
│       ├── java/com/purerust/tube/
│       │   ├── auth/         # Encrypted session manager & WebView login
│       │   ├── bridge/       # JNI bridge to libpurerust_core.so + Kotlin fallback
│       │   ├── data/         # InnerTubeRepository, client racing, models
│       │   ├── player/       # PurePlaybackService, YoutubeChunkedDataSource, PiP
│       │   └── ui/           # One UI 7/8 theme, components, and screens
│       └── jniLibs/          # Prebuilt native Rust libraries (.so)
├── rust-core/                # Native Rust crate (cdylib + rlib)
│   └── src/
│       ├── innertube/        # InnerTube request builders (player/search/browse)
│       ├── extractor/        # Ad filtering, cipher/n-param decoding, stream extraction
│       ├── dash/             # MPEG-DASH MPD manifest generator
│       ├── auth/             # SHA-1 SAPISIDHASH & cookie parsing
│       └── ffi/              # C-ABI / JNI exports
└── build_apk.ps1             # End-to-end Rust cross-compile + Gradle APK build script
```

---

## 📥 Download & Install

1. Go to the [**Releases**](https://github.com/tiem-alpha/youtube/releases/latest) page.
2. Download the latest `PureRustTube-*.apk` (or `app-release.apk`).
3. Enable **Install from unknown sources** on your Android device (Android 8.0 / API 26 or higher).
4. Install and launch **PureRust Tube**.
5. *(Recommended)* Grant **Notification** permission and allow **Unrestricted Battery Usage** for uninterrupted background playback.

---

## 🛠 Build from Source

### Prerequisites
- **Android SDK** (API 35) & **Android NDK** (r27 / r28)
- **JDK 17+** (or Android Studio JBR)
- **Rust Toolchain** (`rustup`, `cargo`) with Android targets (`aarch64-linux-android`, etc.)
- **Gradle** 8.x+

### Quick Build (Windows PowerShell)

Use the included all-in-one build script that runs Rust tests, cross-compiles `libpurerust_core.so`, copies it to `jniLibs/`, and builds the APK into `dist/`:

```powershell
# Debug APK (arm64-v8a)
.\build_apk.ps1

# Release APK (arm64-v8a + armeabi-v7a)
.\build_apk.ps1 -BuildType release -Abis @("arm64-v8a", "armeabi-v7a")

# Build and install directly to a connected device via ADB
.\build_apk.ps1 -BuildType debug -InstallToDevice
```

### Manual Gradle Build (if `.so` is already in `jniLibs/`)

```bash
cd android
gradle :app:assembleRelease --no-daemon
```

The compiled APK will be located at `android/app/build/outputs/apk/release/`.

---

## 🧰 Tech Stack

| Layer | Technology | Version / Details |
| :--- | :--- | :--- |
| **UI & App** | Kotlin, Jetpack Compose, Material 3 | `compileSdk 35`, `minSdk 26`, JVM 17 |
| **Compose** | `androidx.compose:compose-bom` | `2024.10.01`, Lifecycle `2.8.7` |
| **Media Engine** | AndroidX Media3 (`exoplayer`, `dash`, `hls`, `session`, `ui`) | `1.4.1` |
| **Networking** | OkHttp 4 | `4.12.0` (isolated API & Streaming clients) |
| **Image Loading** | Coil Compose | `2.7.0` |
| **Concurrency** | Kotlin Coroutines & Flow | `1.9.0` |
| **Security** | `androidx.security:security-crypto` | `1.1.0-alpha06` |
| **Native Core** | Rust (`purerust_core`, JNI `cdylib`) | Edition 2021 (`serde`, `regex`, `url`, `base64`, `hex`) |

---

## ⚠️ Disclaimer

PureRust Tube is an independent, open-source third-party client and is **not affiliated with, endorsed by, or sponsored by Google LLC or YouTube**. All trademarks, logos, and content belong to their respective owners. This project is provided for educational and personal use.

---

<div align="center">
Made with ❤️ using Rust & Jetpack Compose
</div>
