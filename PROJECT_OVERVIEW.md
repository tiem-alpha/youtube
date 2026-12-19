# PureRust Tube — Project Context, Requirements, Tech Stack & Architecture

---

## 1. Context & Objectives

**PureRust Tube** (`com.purerust.tube`) is an ad-free YouTube and YouTube Music Android client styled after **Samsung One UI 7 / 8**, combining a native **Rust core (`purerust_core`)** via JNI with **AndroidX Media3 (ExoPlayer + MediaSessionService)**.

Core objectives:
- Smooth, ad-free playback for videos, music videos, and YouTube Shorts without requiring a YouTube API key.
- Seamless background playback when minimizing the app or turning off the screen (automatically switches to **Audio-Only** mode to save battery and bandwidth, and restores video rendering upon resume).
- Ergonomic one-handed Samsung One UI design (*Expandable Toolbar*, *Focus Block*, *Soft Pastel Office* Light Mode, and *OLED True Black* Dark Mode).
- Fast API response and video streaming without YouTube CDN progressive throttling.

---

## 2. Implemented Functional & UX Requirements

### 2.1. UI & Navigation (Samsung One UI 7 / 8)
- **4 Primary Tabs** in a Floating Pill Bottom Navigation bar (no horizontal swipe between tabs): `Explore`, `Shorts`, `Library`, `Account`.
- **Expandable Toolbar:** Top viewing area (`240dp`) smoothly collapses on scroll to a `56dp` bar with action buttons (Refresh, Light/Dark toggle); tapping the active tab or the *Go-to-Top* button scrolls back to the top and expands the toolbar.
- **Top Search Bar + Thumb-Reachable Floating Search Button:**
  - Pill-shaped search bar pinned right below the Expandable Toolbar, accompanied by recent search suggestion chips.
  - Floating Search button at the bottom-right corner: tapping it collapses the toolbar, focuses the top search bar, and opens the keyboard.
  - *Go-to-Top* button stacks neatly above the Floating Search button and auto-hides after `2.8s` of inactivity.
- **Smart Search (600ms Debounce):**
  - Avoids firing requests on every keystroke; executes search and saves history only when the user taps Search, picks a suggestion chip, or pauses typing for `600ms`.

### 2.2. Discovery & Local Personalization
- **Diverse Video & Music Mix:** The `Explore` (`All`) tab mixes standard videos (Entertainment, Vlogs, Tech Reviews, Podcasts, Sports, Knowledge, etc.) alongside music videos.
- **On-Device Behavioral Personalization:**
  - Persists (`SharedPreferences`) recent watch history, frequently watched topics/channels, and recent search queries.
  - Tapping **Reload** rotates and shuffles topic seeds and demotes previously surfaced top videos so fresh recommendations always appear.
- **Progressive Streaming Feed:** Fetches multiple topic streams in parallel via `channelFlow`; whichever stream resolves first renders immediately on the UI.

### 2.3. Video Overflow Menu (`MoreVert`)
Bottom-anchored dialog providing 6 actions:
1. **Add to Queue:** Appends the video to the end of the active playback queue, prefetches it, and displays it in order under *Up Next*.
2. **Save to Watch Later:** Saves the video to the *Watch Later* list in the Library tab.
3. **Download:** Resolves the direct stream URL and downloads it to the `Downloads` folder via Android `DownloadManager`.
4. **Share:** Opens the system Share Sheet with `https://youtu.be/<videoId>`.
5. **Hide Video:** Removes the video immediately from the current feed and filters it out for the session.
6. **Report:** Allows selecting a report reason, submits feedback, and hides the video.

### 2.4. YouTube Shorts
- Fetches **authentic YouTube Shorts** from InnerTube (`reelItemRenderer`, `shortsLockupViewModel`, and short VODs; filters out 24/7 livestreams and broken links).
- Full-screen vertical swipe (`VerticalPager`) with auto-play for the current item and prefetching for the next 2 Shorts.
- **No Background Leak:** Switching tabs stops the Short and clears it from the Mini-Player; backgrounding the app or turning off the screen pauses playback instead of switching to background audio.

### 2.5. Video Player, Background Playback & Stability
- **Zero Black Screen on Resume:** Attaches `LifecycleEventObserver` (`ON_PAUSE` / `ON_RESUME`) and `onRelease` to `PlayerView`, automatically re-binding the video surface when returning from background Audio-Only mode.
- **OS-Resilient Background Playback:**
  - Runs a Foreground Service with `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`.
  - Holds `PowerManager.PARTIAL_WAKE_LOCK` + `WifiManager.WifiLock` during playback and track transitions.
  - Requests `POST_NOTIFICATIONS` (Android 13+) and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- **Notification & Lock Screen Controls:** Uses `MediaStyleNotificationHelper.MediaStyle(session)` with `VISIBILITY_PUBLIC`, loads video thumbnails as `largeIcon`, and exposes *Previous / Play-Pause / Next* controls.

### 2.6. API Performance & Anti-Throttling
- **InnerTube Client Racing:** Races `ANDROID_VR` + `VISIONOS` (and adds `IOS` after `250ms`) in parallel, takes the fastest valid response, cancels slower requests, and falls back to parallel Piped mirrors (`5s` timeout).
- **In-Flight Request Deduplication (`inFlightPlayerRequests`):** Reuses ongoing prefetch requests when the user taps a video early.
- **Chunked HTTP Range (`1.5 MB / chunk`):** Wraps `OkHttpDataSource` in `YoutubeChunkedDataSource` for `googlevideo.com/videoplayback` to bypass YouTube CDN progressive throttling.
- **Separated API vs. Streaming `OkHttpClient`:** `maxRequestsPerHost = 16`, `maxRequests = 64`, `ConnectionPool(16, 5m)`.
- **Tuned ExoPlayer Buffering:** `minBufferMs = 20s`, `maxBufferMs = 60s`, fast start `bufferForPlaybackMs = 650ms`, and `backBuffer = 15s` for instant `-10s` rewind from RAM; automatically prefetches the next 2 *Up Next* videos on `STATE_READY`.

---

## 3. Tech Stack

| Layer | Technology / Library | Version / Notes |
| --- | --- | --- |
| **Android App** | Kotlin, Jetpack Compose, Material 3 | `compileSdk 35`, `minSdk 26`, `targetSdk 35`, JVM 17 |
| **Compose BOM** | `androidx.compose:compose-bom` | `2024.10.01`, `activity-compose 1.9.3`, `lifecycle 2.8.7` |
| **Media Engine** | AndroidX Media3 (`exoplayer`, `dash`, `hls`, `session`, `ui`, `datasource-okhttp`) | `1.4.1` |
| **Networking** | OkHttp 4 | `4.12.0` (2 isolated clients: API & Streaming) |
| **Image Loading** | Coil Compose | `2.7.0` |
| **Async / Reactive** | Kotlin Coroutines & Flow (`channelFlow`, `StateFlow`) | `1.9.0` |
| **Security / Storage** | `androidx.security:security-crypto`, `SharedPreferences` | `1.1.0-alpha06` |
| **Native Core** | Rust (`purerust_core`, `cdylib` + `rlib` via JNI `libpurerust_core.so`) | Edition 2021 (`serde`, `serde_json`, `url`, `regex`, `base64`, `hex`) |

---

## 4. System Architecture

```mermaid
flowchart TD
    UI["Jetpack Compose UI (One UI 7/8)\nMainActivity • HomeMusicScreen • ShortsScreen\nNowPlayingSheet • Library • Account"]
    SVC["PurePlaybackService\n(MediaSessionService + Foreground MediaStyle\n+ WakeLock/WifiLock + ExoPlayer)"]
    CDS["YoutubeChunkedDataSource\n(1.5 MB HTTP Range Chunking)"]
    REPO["InnerTubeRepository\n(Race Clients • In-Flight Dedup\n• Progressive Feed • Shorts • Personalization)"]
    BRIDGE["RustCoreBridge (JNI + Kotlin Fallback)"]
    RUST["Rust Native Core (purerust_core)\ninnertube • extractor • dash • auth • ffi"]
    YT["YouTube InnerTube API & googlevideo.com CDN"]

    UI -->|"Commands & StateFlow"| SVC
    UI -->|"Feed / Search / Shorts Flow"| REPO
    SVC -->|"fetchPlayerBundle / Prefetch"| REPO
    SVC -->|"Adaptive & Audio Streams"| CDS
    CDS -->|"streamingOkHttpClient"| YT
    REPO -->|"okHttpClient (API)"| YT
    REPO -->|"Build Requests & SAPISIDHASH"| BRIDGE
    BRIDGE -->|"JNI C-ABI"| RUST
```

### Key Directory Layout

```text
youtubr_pure/
├── android/app/src/main/
│   ├── AndroidManifest.xml
│   └── java/com/purerust/tube/
│       ├── MainActivity.kt                  # 4-tab coordinator, 600ms search, 3-dot actions, permissions
│       ├── auth/
│       │   ├── AccountSessionManager.kt     # Encrypted YouTube login session manager
│       │   └── YouTubeWebViewLogin.kt       # WebView cookie extractor for login
│       ├── bridge/
│       │   └── RustCoreBridge.kt            # JNI bridge to libpurerust_core.so + Kotlin fallback
│       ├── data/
│       │   ├── Models.kt                    # FeedItem, ShortVideoItem, ExtractedPlayerBundle, PlayerUiState
│       │   └── InnerTubeRepository.kt       # Feed/Search/Shorts/Player APIs, client racing, personalization
│       ├── player/
│       │   ├── PurePlaybackService.kt       # MediaSessionService, Foreground Notification, WakeLock, Queue
│       │   ├── YoutubeChunkedDataSource.kt  # 1.5MB Range chunking to bypass googlevideo.com throttling
│       │   ├── FloatingOverlayService.kt    # Floating overlay player support
│       │   └── PipController.kt             # Picture-in-Picture support
│       └── ui/
│           ├── theme/OneUiTheme.kt          # Soft Pastel / OLED Dark tokens, Shapes, Motion
│           ├── components/OneUiComponents.kt# ExpandableScaffold, FocusBlock, PillSearch, BottomDialog
│           └── screens/
│               ├── HomeMusicScreen.kt       # Explore feed, Top Search, Floating Search FAB, 3-dot menu
│               ├── ShortsScreen.kt          # VerticalPager Shorts, prefetch, lifecycle surface
│               ├── NowPlayingSheet.kt       # Video player UI, Fullscreen, Seek, Surface re-bind
│               ├── LibraryBackgroundScreen.kt # Watch history & Playlists / Watch Later
│               └── AccountEngineScreen.kt   # Account, Theme, Default quality settings
├── rust-core/
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs
│       ├── innertube/mod.rs                 # InnerTube request builders (player/search/browse)
│       ├── extractor/mod.rs                 # Ad filtering, cipher/n-param decoding, stream extraction
│       ├── dash/mod.rs                      # MPEG-DASH MPD manifest generator
│       ├── auth/mod.rs                      # SHA-1 SAPISIDHASH, cookie parsing, watchtime beacon
│       ├── storage/mod.rs                   # Core config storage
│       └── ffi/mod.rs                       # C-ABI / JNI exports
├── ARCHITECTURE_PLAN.md                     # Initial JNI & module contract specification
├── PROJECT_OVERVIEW.md                      # This overview document
└── build_apk.ps1                            # End-to-end APK build script
```

---

## 5. Build & Install

```powershell
# 1. Build Debug APK
gradle -p android assembleDebug --no-daemon

# 2. Install onto an Android device via ADB and launch
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.purerust.tube/.MainActivity
```
