# PureRust Tube — Architecture & Contract Specification (Argon Lead)

This document defines the exact contracts between the 4 parallel **Neon** workers.
Every worker MUST follow the module boundaries and JSON/JNI contracts below.

## 1. Directory Ownership (Strictly Disjoint)

1. **`neo-rust-extractor`**:
   - `rust-core/src/innertube/mod.rs`
   - `rust-core/src/extractor/mod.rs`
   - `rust-core/src/dash/mod.rs`
2. **`neo-rust-auth-ffi`**:
   - `rust-core/src/auth/mod.rs`
   - `rust-core/src/storage/mod.rs`
   - `rust-core/src/ffi/mod.rs`
   - `rust-core/src/lib.rs`
3. **`neo-android-engine`**:
   - `android/app/src/main/java/com/purerust/tube/bridge/RustCoreBridge.kt`
   - `android/app/src/main/java/com/purerust/tube/data/Models.kt`
   - `android/app/src/main/java/com/purerust/tube/data/InnerTubeRepository.kt`
   - `android/app/src/main/java/com/purerust/tube/player/PurePlaybackService.kt`
   - `android/app/src/main/java/com/purerust/tube/player/FloatingOverlayService.kt`
   - `android/app/src/main/java/com/purerust/tube/player/PipController.kt`
   - `android/app/src/main/java/com/purerust/tube/auth/AccountSessionManager.kt`
   - `android/app/src/main/java/com/purerust/tube/auth/YouTubeWebViewLogin.kt`
4. **`neo-oneui-ui`**:
   - `android/app/src/main/java/com/purerust/tube/ui/theme/OneUiTheme.kt`
   - `android/app/src/main/java/com/purerust/tube/ui/components/OneUiComponents.kt`
   - `android/app/src/main/java/com/purerust/tube/ui/screens/HomeMusicScreen.kt`
   - `android/app/src/main/java/com/purerust/tube/ui/screens/NowPlayingSheet.kt`
   - `android/app/src/main/java/com/purerust/tube/ui/screens/LibraryBackgroundScreen.kt`
   - `android/app/src/main/java/com/purerust/tube/ui/screens/AccountEngineScreen.kt`
   - `android/app/src/main/java/com/purerust/tube/MainActivity.kt`

## 2. Rust Crate Dependencies (`rust-core/Cargo.toml`)
IMPORTANT: Do NOT edit `rust-core/Cargo.toml`. It is pre-configured with exact cached crate versions so `cargo test --offline` succeeds inside the sandbox without network access:
- `serde = { version = "=1.0.229", features = ["derive"] }`
- `serde_json = "=1.0.154"`
- `url = "=2.5.8"`
- `percent-encoding = "=2.3.2"`
- `base64 = "=0.23.1"`
- `hex = "=0.4.3"`
- `regex = "=1.13.1"`
- `once_cell = "=1.21.4"`
- `thiserror = "=2.0.21"`
- `anyhow = "=1.0.104"`

## 3. Rust Module API Contracts (`purerust_core`)

### 3.1 `crate::innertube` (owned by `neo-rust-extractor`)
- `pub enum ClientProfile { Web, Android, AndroidMusic, Ios, TvHtml5 }`
- `pub struct InnerTubeRequestSpec { pub url: String, pub method: String, pub headers: Vec<(String, String)>, pub body_json: String }`
- `pub fn build_player_request(video_id: &str, profile: ClientProfile, po_token: Option<&str>, visitor_data: Option<&str>) -> InnerTubeRequestSpec`
- `pub fn build_search_request(query: &str, profile: ClientProfile, continuation: Option<&str>) -> InnerTubeRequestSpec`
- `pub fn build_browse_request(browse_id: &str, profile: ClientProfile, continuation: Option<&str>) -> InnerTubeRequestSpec`

### 3.2 `crate::extractor` (owned by `neo-rust-extractor`)
- `pub struct StreamTrack { pub itag: u32, pub url: String, pub mime_type: String, pub codecs: String, pub bitrate: u64, pub width: Option<u32>, pub height: Option<u32>, pub fps: Option<u32>, pub content_length: Option<u64>, pub audio_quality: Option<String>, pub is_audio_only: bool, pub is_muxed: bool, pub init_range: Option<(u64, u64)>, pub index_range: Option<(u64, u64)>, pub approx_duration_ms: Option<u64> }`
- `pub struct PlaybackTracking { pub playback_url: Option<String>, pub watchtime_url: Option<String>, pub atr_url: Option<String> }`
- `pub struct ExtractedPlayerBundle { pub video_id: String, pub title: String, pub author: String, pub channel_id: String, pub duration_seconds: u64, pub view_count: u64, pub thumbnail_url: String, pub is_live: bool, pub muxed_streams: Vec<StreamTrack>, pub video_streams: Vec<StreamTrack>, pub audio_streams: Vec<StreamTrack>, pub best_audio_stream: Option<StreamTrack>, pub best_video_stream: Option<StreamTrack>, pub dash_manifest_xml: String, pub ads_stripped_count: usize, pub tracking: PlaybackTracking }`
- `pub enum CipherOp { Reverse, Splice(usize), Swap(usize) }`
- `pub fn apply_cipher_ops(signature: &str, ops: &[CipherOp]) -> String`
- `pub fn parse_cipher_ops_from_base_js(js_source: &str) -> Vec<CipherOp>`
- `pub fn transform_n_param(n_value: &str, salt: &str) -> String`
- `pub fn resolve_stream_url(raw_url: Option<&str>, signature_cipher: Option<&str>, cipher_ops: &[CipherOp], n_salt: &str, po_token: Option<&str>) -> Option<String>`
- `pub fn extract_player_bundle(player_json: &str, cipher_ops: &[CipherOp], n_salt: &str, po_token: Option<&str>) -> Result<ExtractedPlayerBundle, String>`
- `pub struct FeedItem { pub video_id: String, pub title: String, pub channel_name: String, pub channel_id: String, pub duration_text: String, pub duration_seconds: u64, pub views_text: String, pub published_text: String, pub thumbnail_url: String, pub category_pastel: String, pub is_music: bool }`
- `pub fn extract_feed_items(json_str: &str) -> Result<Vec<FeedItem>, String>`

### 3.3 `crate::dash` (owned by `neo-rust-extractor`)
- `pub fn generate_dash_mpd(duration_seconds: u64, video_streams: &[StreamTrack], audio_streams: &[StreamTrack]) -> String`

### 3.4 `crate::auth` (owned by `neo-rust-auth-ffi`)
- `pub fn sha1_hex(data: &[u8]) -> String` (pure Rust RFC 3174 implementation)
- `pub fn generate_sapisidhash(sapisid: &str, origin: &str, timestamp_secs: u64) -> String`
- `pub struct YouTubeAccountSession { pub sapisid: String, pub hsid: Option<String>, pub ssid: Option<String>, pub sid: Option<String>, pub apisid: Option<String>, pub visitor_info: Option<String>, pub login_info: Option<String>, pub raw_cookie_header: String, pub auth_user_index: u8, pub is_authenticated: bool }`
- `pub fn parse_youtube_cookies(raw_cookie_str: &str) -> YouTubeAccountSession`
- `pub fn build_authenticated_headers(session: &YouTubeAccountSession, origin: &str, timestamp_secs: u64) -> Vec<(String, String)>`
- `pub fn build_watchtime_beacon_url(base_watchtime_url: &str, current_time_sec: f64, duration_sec: f64, cpn: &str) -> String`

### 3.5 `crate::ffi` (owned by `neo-rust-auth-ffi`)
Exposes both:
1. `pub fn dispatch_json_command(action: &str, payload_json: &str) -> String`
2. JNI exports (`#[no_mangle] pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_dispatchCommand(...) -> jstring` and convenience JNI functions `nativeSignSapisidHash`, `nativeExtractPlayerBundle`, `nativeParseCookies`, `nativeBuildInnerTubeRequest`).
