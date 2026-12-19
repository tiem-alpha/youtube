# PureRust Tube — Tổng hợp Context, Requirements, Tech Stack & Kiến trúc Dự án

---

## 1. Context (Bối cảnh & Mục tiêu)

**PureRust Tube** (`com.purerust.tube`) là ứng dụng Android xem YouTube & nghe nhạc không quảng cáo theo phong cách **Samsung One UI 7 / 8**, kết hợp lõi xử lý native **Rust (`purerust_core`)** qua JNI và trình phát **AndroidX Media3 (ExoPlayer + MediaSessionService)**.

Mục tiêu cốt lõi:
- Trải nghiệm xem video, MV ca nhạc và YouTube Shorts mượt mà, không quảng cáo, không cần YouTube API key.
- Phát nền liên tục khi ẩn ứng dụng hoặc tắt màn hình (tự động chuyển sang chế độ **Audio-Only** để tiết kiệm pin và băng thông, tự khôi phục hình ảnh khi mở lại).
- Giao diện công thái học một tay chuẩn Samsung One UI (*Expandable Toolbar*, *Focus Block*, *Soft Pastel Office* ở Light Mode và *OLED True Black* ở Dark Mode).
- Tốc độ tải API và phát video nhanh, không bị YouTube CDN bóp băng thông.

---

## 2. Requirements (Yêu cầu chức năng & UX đã triển khai)

### 2.1. Giao diện & Điều hướng (Samsung One UI 7 / 8)
- **4 tab chính** dạng Floating Pill Bottom Navigation (không vuốt ngang giữa các tab): `Khám phá`, `Shorts`, `Thư viện`, `Tài khoản`.
- **Expandable Toolbar:** Vùng xem mở rộng phía trên (`240dp`) tự thu gọn mượt theo cuộn về thanh `56dp` có nút hành động (Làm mới, chuyển Sáng/Tối); bấm lại tab đang chọn hoặc nút *Go-to-Top* sẽ cuộn về đầu và mở rộng lại toolbar.
- **Thanh tìm kiếm trên Top + Floating Search Button ở dưới:**
  - Thanh tìm kiếm dạng Pill ghim ngay dưới Expandable Toolbar, kèm chip gợi ý từ lịch sử tìm kiếm gần đây.
  - Nút Floating Search ở góc dưới bên phải (tầm ngón cái): bấm vào sẽ tự thu gọn toolbar, focus thẳng vào ô tìm kiếm trên top và mở bàn phím tương tự bấm trực tiếp thanh tìm kiếm.
  - Nút *Go-to-Top* tự xếp gọn phía trên nút Floating Search, tự ẩn sau `2.8s` khi không cuộn.
- **Tìm kiếm thông minh (Debounce 600ms):**
  - Khi gõ liên tục, hệ thống không bắn request tìm kiếm ngay; chỉ thực thi tìm kiếm và lưu lịch sử khi người dùng **bấm nút Search / chọn chip gợi ý** hoặc **ngừng gõ 600ms**.

### 2.2. Khám phá & Cá nhân hóa gợi ý
- **Mix đa dạng Video & MV:** Tab `Khám phá` (`Tất cả`) trộn lẫn video thường (Giải trí, Vlog, Review công nghệ, Podcast, Thể thao, Kiến thức...) và MV ca nhạc, không chỉ hiển thị MV ca nhạc.
- **Cá nhân hóa dựa trên hành vi cục bộ & tài khoản:**
  - Tự động lưu bền vững (`SharedPreferences`) lịch sử xem gần đây, tần suất chủ đề/kênh hay xem và từ khóa tìm kiếm gần đây.
  - Khi bấm **Reload**, xoay vòng & xáo trộn hạt giống chủ đề và đẩy các video đã hiện ở đầu danh sách cũ xuống để luôn trả về gợi ý mới.
- **Hiển thị tăng dần (Progressive Streaming):** Tải song song nhiều chủ đề qua `channelFlow`; luồng nào trả về trước sẽ hiển thị ngay lên UI mà không chờ tải xong toàn bộ.

### 2.3. Menu tùy chọn 3 chấm dọc (`MoreVert`) trên từng video
Hộp thoại neo sát đáy (*Bottom-Anchored Dialog*) gồm 6 hành động:
1. **Thêm vào hàng đợi (cuối queue):** Đưa video vào cuối queue đang phát, tự động prefetch và hiển thị đúng thứ tự trong *Video tiếp theo*.
2. **Lưu vào Xem sau:** Lưu vào danh sách *Xem sau* trong Tab Thư viện.
3. **Tải xuống (Download):** Lấy URL luồng trực tiếp và tải về thư mục `Downloads` qua Android `DownloadManager`.
4. **Chia sẻ (Share):** Mở Share Sheet hệ thống kèm link `https://youtu.be/<videoId>`.
5. **Ẩn video này:** Xóa ngay khỏi danh sách hiện tại và lọc bỏ trong phiên.
6. **Báo cáo:** Chọn lý do báo cáo, gửi phản hồi và ẩn video khỏi danh sách.

### 2.4. YouTube Shorts
- Tải **YouTube Shorts thật** từ InnerTube (`reelItemRenderer`, `shortsLockupViewModel`, và VOD ngắn; lọc bỏ livestream 24/7 và link hỏng).
- Vuốt dọc toàn màn hình (`VerticalPager`), tự động phát trang hiện tại và prefetch trước 2 Short kế tiếp.
- **Không chạy nền:** Khi chuyển sang tab khác sẽ dừng hẳn Short và xóa khỏi Mini-Player; khi ẩn app hoặc tắt màn hình sẽ tạm dừng (pause) thay vì phát nền Audio-Only.

### 2.5. Trình phát Video, Phát nền & Độ ổn định
- **Không bị đen màn hình khi ẩn/mở lại:** Gắn `LifecycleEventObserver` (`ON_PAUSE` / `ON_RESUME`), `onRelease` cho `PlayerView` và tự động re-bind surface khi chuyển từ Audio-Only nền về Video.
- **Không bị hệ điều hành tắt khi tắt màn hình:**
  - Chạy Foreground Service chuẩn `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`.
  - Giữ `PowerManager.PARTIAL_WAKE_LOCK` + `WifiManager.WifiLock` suốt quá trình phát và chuyển bài giữa các video.
  - Xin quyền `POST_NOTIFICATIONS` (Android 13+) và `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- **Hiển thị trên Thanh thông báo & Màn hình khóa:** Dùng `MediaStyleNotificationHelper.MediaStyle(session)` với `VISIBILITY_PUBLIC`, tải ảnh thumbnail làm `largeIcon` và gắn nút điều khiển *Trước / Phát-Tạm dừng / Tiếp*.

### 2.6. Hiệu năng API & Chống bóp băng thông
- **Đua song song InnerTube clients:** Chạy đồng thời `ANDROID_VR` + `VISIONOS` (và bổ sung `IOS` sau `250ms`), lấy kết quả hợp lệ nhanh nhất và hủy các luồng chậm hơn; fallback Piped mirror song song giới hạn `5s`.
- **Gộp request trùng (`inFlightPlayerRequests`):** Tận dụng ngay kết quả đang prefetch khi người dùng bấm sớm.
- **Chunked HTTP Range (`1.5 MB / chunk`):** Bọc `YoutubeChunkedDataSource` quanh `OkHttpDataSource` cho `googlevideo.com/videoplayback` để vượt qua giới hạn bóp băng thông progressive của YouTube CDN.
- **Tách `OkHttpClient` API vs Streaming:** `maxRequestsPerHost = 16`, `maxRequests = 64`, `ConnectionPool(16, 5m)`.
- **Bộ đệm ExoPlayer tối ưu:** `minBufferMs = 20s`, `maxBufferMs = 60s`, khởi phát nhanh `bufferForPlaybackMs = 650ms`, kèm `backBuffer = 15s` giúp tua lùi `-10s` tức thì từ RAM; tự động prefetch 2 video *Up Next* khi `STATE_READY`.

---

## 3. Tech Stack

| Tầng | Công nghệ / Thư viện | Phiên bản / Ghi chú |
| --- | --- | --- |
| **Android App** | Kotlin, Jetpack Compose, Material 3 | `compileSdk 35`, `minSdk 26`, `targetSdk 35`, JVM 17 |
| **Compose BOM** | `androidx.compose:compose-bom` | `2024.10.01`, `activity-compose 1.9.3`, `lifecycle 2.8.7` |
| **Media Engine** | AndroidX Media3 (`exoplayer`, `dash`, `hls`, `session`, `ui`, `datasource-okhttp`) | `1.4.1` |
| **Networking** | OkHttp 4 | `4.12.0` (2 client tách biệt: API & Streaming) |
| **Image Loading** | Coil Compose | `2.7.0` |
| **Async / Reactive** | Kotlin Coroutines & Flow (`channelFlow`, `StateFlow`) | `1.9.0` |
| **Security / Storage** | `androidx.security:security-crypto`, `SharedPreferences` | `1.1.0-alpha06` |
| **Native Core** | Rust (`purerust_core`, `cdylib` + `rlib` qua JNI `libpurerust_core.so`) | Edition 2021 (`serde`, `serde_json`, `url`, `regex`, `base64`, `hex`) |

---

## 4. Kiến trúc Hệ thống (Architecture)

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

### Cấu trúc thư mục chính

```text
youtubr_pure/
├── android/app/src/main/
│   ├── AndroidManifest.xml
│   └── java/com/purerust/tube/
│       ├── MainActivity.kt                  # Điều phối 4 tab, search 600ms, 3-dot actions, xin quyền nền
│       ├── auth/
│       │   ├── AccountSessionManager.kt     # Quản lý phiên đăng nhập YouTube mã hóa
│       │   └── YouTubeWebViewLogin.kt       # WebView trích xuất cookie đăng nhập
│       ├── bridge/
│       │   └── RustCoreBridge.kt            # Cầu nối JNI sang libpurerust_core.so + fallback Kotlin
│       ├── data/
│       │   ├── Models.kt                    # FeedItem, ShortVideoItem, ExtractedPlayerBundle, PlayerUiState
│       │   └── InnerTubeRepository.kt       # API Feed/Search/Shorts/Player, đua client, cá nhân hóa
│       ├── player/
│       │   ├── PurePlaybackService.kt       # MediaSessionService, Foreground Notification, WakeLock, Queue
│       │   ├── YoutubeChunkedDataSource.kt  # Chia Range 1.5MB vượt bóp băng thông googlevideo.com
│       │   ├── FloatingOverlayService.kt    # Hỗ trợ cửa sổ nổi
│       │   └── PipController.kt             # Hỗ trợ Picture-in-Picture
│       └── ui/
│           ├── theme/OneUiTheme.kt          # Token màu Soft Pastel / OLED Dark, Shapes, Motion
│           ├── components/OneUiComponents.kt# ExpandableScaffold, FocusBlock, PillSearch, BottomDialog
│           └── screens/
│               ├── HomeMusicScreen.kt       # Khám phá, Top Search, Floating Search FAB, Menu 3 chấm
│               ├── ShortsScreen.kt          # VerticalPager Shorts, prefetch, lifecycle surface
│               ├── NowPlayingSheet.kt       # Màn xem video, Fullscreen, Seek, Surface re-bind
│               ├── LibraryBackgroundScreen.kt # Lịch sử xem & Danh sách phát / Xem sau
│               └── AccountEngineScreen.kt   # Tài khoản, Giao diện, Chất lượng mặc định
├── rust-core/
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs
│       ├── innertube/mod.rs                 # Tạo request InnerTube (player/search/browse)
│       ├── extractor/mod.rs                 # Lọc quảng cáo, giải mã cipher/n-param, trích xuất stream
│       ├── dash/mod.rs                      # Sinh MPEG-DASH MPD manifest
│       ├── auth/mod.rs                      # SHA-1 SAPISIDHASH, parse cookie, watchtime beacon
│       ├── storage/mod.rs                   # Lưu trữ cấu hình lõi
│       └── ffi/mod.rs                       # C-ABI / JNI exports
├── ARCHITECTURE_PLAN.md                     # Đặc tả contract JNI & module ban đầu
├── PROJECT_OVERVIEW.md                      # Tài liệu tổng hợp này
└── build_apk.ps1                            # Script build APK
```

---

## 5. Hướng dẫn Build & Cài đặt

```powershell
# 1. Build Debug APK
gradle -p android assembleDebug --no-daemon

# 2. Cài đặt lên thiết bị Android qua ADB và mở app
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.purerust.tube/.MainActivity
```
