//! JSON Command Dispatcher & Zero-Dependency C-ABI JNI Bridge.
//!
//! Provides:
//! 1. [`dispatch_json_command`] — unified JSON-in / JSON-out dispatcher covering InnerTube
//!    requests, ad-free player extraction, MPEG-DASH MPD generation, `SAPISIDHASH` auth
//!    signing, cookie parsing, watchtime beacons, demo catalog, and local store telemetry.
//! 2. Raw C-ABI JNI exports (`Java_com_purerust_tube_bridge_RustCoreBridge_*`) implemented
//!    against the standard `JNINativeInterface` vtable layout (`jni.h`) with zero external
//!    JNI crate dependencies, so the library compiles cleanly on both Windows host and
//!    Android NDK targets.

use crate::auth::{
    build_authenticated_headers, build_watchtime_beacon_url, generate_sapisidhash,
    generate_sapisidhash_header, parse_youtube_cookies, YouTubeAccountSession,
    DEFAULT_YOUTUBE_ORIGIN,
};
use crate::dash::generate_dash_mpd;
use crate::extractor::{
    demo_music_catalog, extract_feed_items, extract_player_bundle, parse_cipher_ops_from_base_js,
    CipherOp, StreamTrack,
};
use crate::innertube::{
    build_browse_request, build_next_request, build_player_request, build_search_request,
    ClientProfile,
};
use crate::storage::{global_store, QueueItem, WatchHistoryEntry};
use once_cell::sync::Lazy;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_void};
use std::panic::catch_unwind;
use std::sync::RwLock;
use std::time::{SystemTime, UNIX_EPOCH};

/// Engine version exposed in `"ping"` / `"engine_status"` responses.
pub const ENGINE_VERSION: &str = env!("CARGO_PKG_VERSION");

/// Cached active session updated whenever `parse_cookies` or `set_session` is dispatched.
static ACTIVE_SESSION: Lazy<RwLock<Option<YouTubeAccountSession>>> = Lazy::new(|| RwLock::new(None));

fn current_unix_timestamp() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(1_700_000_000)
}

fn ok_json<T: Serialize>(data: T) -> String {
    serde_json::to_string(&json!({
        "ok": true,
        "data": data,
    }))
    .unwrap_or_else(|e| err_json(&format!("Serialization error: {e}")))
}

fn err_json(msg: &str) -> String {
    serde_json::to_string(&json!({
        "ok": false,
        "error": msg,
    }))
    .unwrap_or_else(|_| "{\"ok\":false,\"error\":\"internal_serialization_error\"}".to_string())
}

fn parse_client_profile(raw: Option<&str>, has_session: bool) -> ClientProfile {
    match raw.map(|s| s.trim().to_ascii_lowercase()).as_deref() {
        Some("web") => ClientProfile::Web,
        Some("android") => ClientProfile::Android,
        Some("android_music") | Some("androidmusic") | Some("music") => ClientProfile::AndroidMusic,
        Some("ios") => ClientProfile::Ios,
        Some("tv_html5") | Some("tvhtml5") | Some("tv") => ClientProfile::TvHtml5,
        _ => {
            if has_session {
                ClientProfile::Web
            } else {
                ClientProfile::Android
            }
        }
    }
}

fn merge_headers_case_insensitive(
    base: &mut Vec<(String, String)>,
    extra: Vec<(String, String)>,
) {
    for (k, v) in extra {
        if let Some(existing) = base
            .iter_mut()
            .find(|(ek, _)| ek.eq_ignore_ascii_case(&k))
        {
            existing.1 = v;
        } else {
            base.push((k, v));
        }
    }
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct BuildInnerTubePayload {
    #[serde(alias = "type", alias = "kind")]
    endpoint: Option<String>,
    #[serde(alias = "videoId")]
    video_id: Option<String>,
    query: Option<String>,
    #[serde(alias = "browseId")]
    browse_id: Option<String>,
    continuation: Option<String>,
    #[serde(alias = "client")]
    profile: Option<String>,
    #[serde(alias = "poToken")]
    po_token: Option<String>,
    #[serde(alias = "visitorData")]
    visitor_data: Option<String>,
    session: Option<YouTubeAccountSession>,
    #[serde(alias = "rawCookies", alias = "cookies")]
    raw_cookies: Option<String>,
    origin: Option<String>,
    #[serde(alias = "timestampSecs")]
    timestamp_secs: Option<u64>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct ExtractPlayerPayload {
    #[serde(alias = "playerJson")]
    player_json: Option<Value>,
    #[serde(alias = "baseJs")]
    base_js: Option<String>,
    #[serde(alias = "cipherOps")]
    cipher_ops: Option<Vec<CipherOp>>,
    #[serde(alias = "nSalt")]
    n_salt: Option<String>,
    #[serde(alias = "poToken")]
    po_token: Option<String>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct GenerateDashPayload {
    #[serde(alias = "durationSeconds")]
    duration_seconds: u64,
    #[serde(alias = "videoStreams")]
    video_streams: Vec<StreamTrack>,
    #[serde(alias = "audioStreams")]
    audio_streams: Vec<StreamTrack>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct SignSapisidPayload {
    sapisid: String,
    #[serde(alias = "secure1pApisid")]
    secure_1papisid: Option<String>,
    #[serde(alias = "secure3pApisid")]
    secure_3papisid: Option<String>,
    origin: Option<String>,
    #[serde(alias = "timestampSecs")]
    timestamp_secs: Option<u64>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct ParseCookiesPayload {
    #[serde(alias = "rawCookies", alias = "rawCookieStr", alias = "cookies")]
    raw_cookies: Option<String>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct WatchtimeBeaconPayload {
    #[serde(alias = "baseWatchtimeUrl", alias = "url")]
    base_watchtime_url: String,
    #[serde(alias = "currentTimeSec")]
    current_time_sec: f64,
    #[serde(alias = "durationSec")]
    duration_sec: f64,
    cpn: Option<String>,
}

#[derive(Deserialize, Default)]
#[serde(default)]
struct RecordAudioSavingPayload {
    #[serde(alias = "dateKey")]
    date_key: String,
    #[serde(alias = "dayLabel")]
    day_label: String,
    #[serde(alias = "durationSeconds")]
    duration_seconds: f64,
    #[serde(alias = "videoBitrateBps")]
    video_bitrate_bps: u64,
    #[serde(alias = "audioBitrateBps")]
    audio_bitrate_bps: u64,
}

/// Dispatches a named command with a JSON payload into the PureRust Core engine and
/// returns a JSON response string (`{"ok":true,"data":...}` or `{"ok":false,"error":"..."}`).
pub fn dispatch_json_command(action: &str, payload_json: &str) -> String {
    match action.trim() {
        "ping" | "engine_status" => handle_engine_status(),
        "build_innertube_request" => handle_build_innertube_request(payload_json),
        "extract_player_bundle" => handle_extract_player_bundle(payload_json),
        "extract_feed_items" => handle_extract_feed_items(payload_json),
        "generate_dash_mpd" => handle_generate_dash_mpd(payload_json),
        "sign_sapisidhash" => handle_sign_sapisidhash(payload_json),
        "parse_cookies" => handle_parse_cookies(payload_json),
        "build_watchtime_beacon" => handle_build_watchtime_beacon(payload_json),
        "demo_feed" => ok_json(demo_music_catalog()),
        "store_snapshot" => ok_json(global_store().snapshot()),
        "store_telemetry" => ok_json(global_store().get_savings_telemetry()),
        "record_audio_saving" => handle_record_audio_saving(payload_json),
        "enqueue_track" => handle_enqueue_track(payload_json),
        "record_watch_history" => handle_record_watch_history(payload_json),
        other => err_json(&format!("Unknown action: '{other}'")),
    }
}

fn handle_engine_status() -> String {
    let active_auth = ACTIVE_SESSION
        .read()
        .ok()
        .and_then(|g| g.clone())
        .map(|s| {
            json!({
                "is_authenticated": s.is_authenticated,
                "auth_user_index": s.auth_user_index,
                "has_visitor_id": s.visitor_info.is_some(),
            })
        })
        .unwrap_or_else(|| {
            json!({
                "is_authenticated": false,
                "auth_user_index": 0,
                "has_visitor_id": false,
            })
        });

    let snap = global_store().snapshot();
    ok_json(json!({
        "engine": "purerust_core",
        "version": ENGINE_VERSION,
        "status": "ready",
        "pure_rust": true,
        "capabilities": [
            "innertube_v1",
            "ad_stripper",
            "cipher_decipher",
            "n_param_anti_throttle",
            "dash_mpd_generator",
            "audio_only_opus_selector",
            "rfc3174_sha1_sapisidhash",
            "watchtime_beacon_sync",
            "background_queue_store",
            "bandwidth_savings_telemetry"
        ],
        "active_auth": active_auth,
        "store_summary": {
            "queue_len": snap.queue.items.len(),
            "playlists_count": snap.playlists.len(),
            "history_count": snap.watch_history.len(),
            "subscriptions_count": snap.subscriptions.len(),
            "total_mb_saved": snap.telemetry.total_mb_saved,
            "total_ads_blocked": snap.telemetry.total_ads_blocked,
        }
    }))
}

fn handle_build_innertube_request(payload_json: &str) -> String {
    let req: BuildInnerTubePayload = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid build_innertube_request payload: {e}")),
    };

    let resolved_session = req.session.or_else(|| {
        req.raw_cookies
            .as_deref()
            .filter(|s| !s.trim().is_empty())
            .map(parse_youtube_cookies)
    });
    let has_auth_session = resolved_session
        .as_ref()
        .map(|s| s.is_authenticated)
        .unwrap_or(false);

    let profile = parse_client_profile(req.profile.as_deref(), has_auth_session);
    let endpoint = req
        .endpoint
        .as_deref()
        .map(|s| s.trim().to_ascii_lowercase())
        .unwrap_or_else(|| {
            if req.video_id.is_some() {
                "player".to_string()
            } else if req.query.is_some() {
                "search".to_string()
            } else {
                "browse".to_string()
            }
        });

    let visitor_data = req.visitor_data.as_deref().or_else(|| {
        resolved_session
            .as_ref()
            .and_then(|s| s.visitor_info.as_deref())
    });

    let mut spec = match endpoint.as_str() {
        "player" => {
            let vid = match req.video_id.as_deref().filter(|s| !s.trim().is_empty()) {
                Some(v) => v,
                None => return err_json("Missing required 'video_id' for player request"),
            };
            build_player_request(vid, profile, req.po_token.as_deref(), visitor_data)
        }
        "search" => {
            let q = match req.query.as_deref().filter(|s| !s.trim().is_empty()) {
                Some(v) => v,
                None => return err_json("Missing required 'query' for search request"),
            };
            build_search_request(q, profile, req.continuation.as_deref())
        }
        "browse" => {
            let bid = req.browse_id.as_deref().unwrap_or("FEwhat_to_watch");
            build_browse_request(bid, profile, req.continuation.as_deref())
        }
        "next" => {
            let vid = req.video_id.as_deref().unwrap_or("");
            if vid.trim().is_empty() && req.continuation.as_deref().unwrap_or("").trim().is_empty() {
                return err_json("Missing required 'video_id' or 'continuation' for next request");
            }
            build_next_request(vid, profile, req.continuation.as_deref())
        }
        other => return err_json(&format!("Unsupported InnerTube endpoint: '{other}'")),
    };

    if let Some(ref session) = resolved_session {
        let origin = req.origin.as_deref().unwrap_or(DEFAULT_YOUTUBE_ORIGIN);
        let ts = req.timestamp_secs.unwrap_or_else(current_unix_timestamp);
        let auth_headers = build_authenticated_headers(session, origin, ts);
        merge_headers_case_insensitive(&mut spec.headers, auth_headers);
    }

    ok_json(spec)
}

fn handle_extract_player_bundle(payload_json: &str) -> String {
    let req: ExtractPlayerPayload = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid extract_player_bundle payload: {e}")),
    };

    let raw_player_json = match req.player_json {
        Some(Value::String(s)) => s,
        Some(other) => other.to_string(),
        None => {
            // Allow passing a raw YouTube /player response directly.
            payload_json.to_string()
        }
    };

    let cipher_ops = if let Some(ops) = req.cipher_ops {
        ops
    } else if let Some(ref js) = req.base_js {
        parse_cipher_ops_from_base_js(js)
    } else {
        Vec::new()
    };

    let n_salt = req.n_salt.as_deref().unwrap_or("");
    let po_token = req
        .po_token
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty());

    match extract_player_bundle(&raw_player_json, &cipher_ops, n_salt, po_token) {
        Ok(bundle) => {
            if bundle.ads_stripped_count > 0 {
                global_store().record_ads_blocked(bundle.ads_stripped_count as u64);
            }
            ok_json(bundle)
        }
        Err(e) => err_json(&e),
    }
}

fn handle_extract_feed_items(payload_json: &str) -> String {
    let raw = if let Ok(Value::Object(map)) = serde_json::from_str::<Value>(payload_json) {
        if let Some(v) = map
            .get("feed_json")
            .or_else(|| map.get("json"))
            .or_else(|| map.get("browse_json"))
        {
            match v {
                Value::String(s) => s.clone(),
                other => other.to_string(),
            }
        } else {
            payload_json.to_string()
        }
    } else {
        payload_json.to_string()
    };

    match extract_feed_items(&raw) {
        Ok(items) => ok_json(items),
        Err(e) => err_json(&e),
    }
}

fn handle_generate_dash_mpd(payload_json: &str) -> String {
    let req: GenerateDashPayload = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid generate_dash_mpd payload: {e}")),
    };
    let mpd = generate_dash_mpd(
        req.duration_seconds,
        &req.video_streams,
        &req.audio_streams,
    );
    ok_json(json!({
        "mpd_xml": mpd,
        "duration_seconds": req.duration_seconds,
        "video_tracks": req.video_streams.len(),
        "audio_tracks": req.audio_streams.len(),
    }))
}

fn handle_sign_sapisidhash(payload_json: &str) -> String {
    let req: SignSapisidPayload = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid sign_sapisidhash payload: {e}")),
    };
    if req.sapisid.trim().is_empty() {
        return err_json("Missing required 'sapisid' field");
    }

    let origin = req
        .origin
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(DEFAULT_YOUTUBE_ORIGIN);
    let ts = req.timestamp_secs.unwrap_or_else(current_unix_timestamp);

    let authorization = if req.secure_1papisid.is_some() || req.secure_3papisid.is_some() {
        generate_sapisidhash_header(
            &req.sapisid,
            req.secure_1papisid.as_deref(),
            req.secure_3papisid.as_deref(),
            origin,
            ts,
        )
    } else {
        generate_sapisidhash(&req.sapisid, origin, ts)
    };

    ok_json(json!({
        "authorization": authorization,
        "timestamp_secs": ts,
        "origin": origin,
    }))
}

fn handle_parse_cookies(payload_json: &str) -> String {
    let raw = match serde_json::from_str::<ParseCookiesPayload>(payload_json) {
        Ok(p) if p.raw_cookies.is_some() => p.raw_cookies.unwrap_or_default(),
        _ => payload_json.to_string(),
    };
    let session = parse_youtube_cookies(&raw);
    if let Ok(mut guard) = ACTIVE_SESSION.write() {
        *guard = Some(session.clone());
    }
    ok_json(session)
}

fn handle_build_watchtime_beacon(payload_json: &str) -> String {
    let req: WatchtimeBeaconPayload = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid build_watchtime_beacon payload: {e}")),
    };
    let cpn = req.cpn.as_deref().unwrap_or("purerust_cpn0001");
    let url = build_watchtime_beacon_url(
        &req.base_watchtime_url,
        req.current_time_sec,
        req.duration_sec,
        cpn,
    );
    ok_json(json!({
        "beacon_url": url,
    }))
}

fn handle_record_audio_saving(payload_json: &str) -> String {
    let req: RecordAudioSavingPayload = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid record_audio_saving payload: {e}")),
    };
    global_store().record_audio_only_session(
        &req.date_key,
        &req.day_label,
        req.duration_seconds,
        req.video_bitrate_bps,
        req.audio_bitrate_bps,
    );
    ok_json(global_store().get_savings_telemetry())
}

fn handle_enqueue_track(payload_json: &str) -> String {
    let item: QueueItem = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid enqueue_track payload: {e}")),
    };
    global_store().enqueue(item);
    ok_json(global_store().get_queue())
}

fn handle_record_watch_history(payload_json: &str) -> String {
    let entry: WatchHistoryEntry = match serde_json::from_str(payload_json) {
        Ok(v) => v,
        Err(e) => return err_json(&format!("Invalid record_watch_history payload: {e}")),
    };
    global_store().record_watch_progress(entry);
    ok_json(global_store().get_watch_history(50))
}

// =============================================================================
// Zero-Dependency Raw C-ABI JNI Table & Exports (`jni.h` standard ABI)
// =============================================================================

/// Opaque JNI jobject / jclass / jstring reference types matching `jni.h`.
pub type JObject = *mut c_void;
pub type JClass = JObject;
#[allow(non_camel_case_types)]
pub type jstring = JObject;
#[allow(non_camel_case_types)]
pub type jboolean = u8;
#[allow(non_camel_case_types)]
pub type jlong = i64;

/// JNI environment pointer (`typedef const struct JNINativeInterface_ *JNIEnv;`).
pub type JNIEnv = *const JNINativeInterface;

/// Minimal C-ABI compatible `JNINativeInterface_` vtable matching JNI 1.6+ / Android NDK.
///
/// Exact indices per `jni.h`:
/// - `0..167`  : reserved & class/object/field/method functions
/// - `167`     : `NewStringUTF`
/// - `168`     : `GetStringUTFLength`
/// - `169`     : `GetStringUTFChars`
/// - `170`     : `ReleaseStringUTFChars`
#[repr(C)]
pub struct JNINativeInterface {
    pub _pad_0_to_166: [*const c_void; 167],
    pub new_string_utf:
        Option<unsafe extern "system" fn(env: *mut JNIEnv, utf: *const c_char) -> jstring>,
    pub _get_string_utf_length: *const c_void,
    pub get_string_utf_chars: Option<
        unsafe extern "system" fn(
            env: *mut JNIEnv,
            string: jstring,
            is_copy: *mut jboolean,
        ) -> *const c_char,
    >,
    pub release_string_utf_chars:
        Option<unsafe extern "system" fn(env: *mut JNIEnv, string: jstring, utf: *const c_char)>,
}

/// Safely reads a Java `jstring` into a Rust `String` using `GetStringUTFChars`
/// and immediately releases it with `ReleaseStringUTFChars`.
unsafe fn jstring_to_rust(env: *mut JNIEnv, input: jstring) -> String {
    if env.is_null() || input.is_null() {
        return String::new();
    }
    let table = *env;
    if table.is_null() {
        return String::new();
    }
    let Some(get_chars) = (*table).get_string_utf_chars else {
        return String::new();
    };
    let mut is_copy: jboolean = 0;
    let ptr = get_chars(env, input, &mut is_copy);
    if ptr.is_null() {
        return String::new();
    }
    let text = CStr::from_ptr(ptr).to_string_lossy().into_owned();
    if let Some(release_chars) = (*table).release_string_utf_chars {
        release_chars(env, input, ptr);
    }
    text
}

/// Safely converts a Rust `&str` into a new Java `jstring` using `NewStringUTF`.
/// Interior NUL bytes (if any) are replaced with spaces so `CString` never panics.
unsafe fn rust_to_jstring(env: *mut JNIEnv, output: &str) -> jstring {
    if env.is_null() {
        return std::ptr::null_mut();
    }
    let table = *env;
    if table.is_null() {
        return std::ptr::null_mut();
    }
    let Some(new_utf) = (*table).new_string_utf else {
        return std::ptr::null_mut();
    };

    let c_str = match CString::new(output) {
        Ok(s) => s,
        Err(_) => {
            let sanitized = output.replace('\0', " ");
            CString::new(sanitized).unwrap_or_else(|_| CString::new("").unwrap())
        }
    };
    new_utf(env, c_str.as_ptr())
}

/// JNI export: `RustCoreBridge.nativeDispatchCommand(action: String, payloadJson: String): String`
#[no_mangle]
pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_nativeDispatchCommand(
    env: *mut JNIEnv,
    _class: JClass,
    action: jstring,
    payload_json: jstring,
) -> jstring {
    let result = catch_unwind(|| {
        let action_str = jstring_to_rust(env, action);
        let payload_str = jstring_to_rust(env, payload_json);
        dispatch_json_command(&action_str, &payload_str)
    })
    .unwrap_or_else(|_| err_json("Rust core panic caught at JNI boundary"));

    rust_to_jstring(env, &result)
}

/// JNI alias matching `ARCHITECTURE_PLAN.md`: `RustCoreBridge.dispatchCommand(action, payloadJson)`
#[no_mangle]
pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_dispatchCommand(
    env: *mut JNIEnv,
    class: JClass,
    action: jstring,
    payload_json: jstring,
) -> jstring {
    Java_com_purerust_tube_bridge_RustCoreBridge_nativeDispatchCommand(
        env,
        class,
        action,
        payload_json,
    )
}

/// JNI export: `RustCoreBridge.nativeSignSapisidHash(sapisid: String, origin: String, timestampSecs: Long): String`
#[no_mangle]
pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_nativeSignSapisidHash(
    env: *mut JNIEnv,
    _class: JClass,
    sapisid: jstring,
    origin: jstring,
    timestamp_secs: jlong,
) -> jstring {
    let result = catch_unwind(|| {
        let sapisid_str = jstring_to_rust(env, sapisid);
        let origin_str = jstring_to_rust(env, origin);
        let ts = if timestamp_secs > 0 {
            timestamp_secs as u64
        } else {
            current_unix_timestamp()
        };
        generate_sapisidhash(&sapisid_str, &origin_str, ts)
    })
    .unwrap_or_default();

    rust_to_jstring(env, &result)
}

/// JNI export: `RustCoreBridge.nativeParseCookies(rawCookieStr: String): String`
///
/// Returns the JSON-serialized [`YouTubeAccountSession`].
#[no_mangle]
pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_nativeParseCookies(
    env: *mut JNIEnv,
    _class: JClass,
    raw_cookie_str: jstring,
) -> jstring {
    let result = catch_unwind(|| {
        let raw = jstring_to_rust(env, raw_cookie_str);
        let session = parse_youtube_cookies(&raw);
        if let Ok(mut guard) = ACTIVE_SESSION.write() {
            *guard = Some(session.clone());
        }
        serde_json::to_string(&session).unwrap_or_else(|e| err_json(&e.to_string()))
    })
    .unwrap_or_else(|_| err_json("Rust core panic caught in nativeParseCookies"));

    rust_to_jstring(env, &result)
}

/// JNI export: `RustCoreBridge.nativeExtractPlayerBundle(playerJson: String, poToken: String): String`
///
/// Returns the JSON-serialized [`crate::extractor::ExtractedPlayerBundle`] (or `{"ok":false,"error":...}` on error).
#[no_mangle]
pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_nativeExtractPlayerBundle(
    env: *mut JNIEnv,
    _class: JClass,
    player_json: jstring,
    po_token: jstring,
) -> jstring {
    let result = catch_unwind(|| {
        let raw_player = jstring_to_rust(env, player_json);
        let raw_pot = jstring_to_rust(env, po_token);
        let pot_opt = if raw_pot.trim().is_empty() {
            None
        } else {
            Some(raw_pot.trim())
        };
        match extract_player_bundle(&raw_player, &[], "", pot_opt) {
            Ok(bundle) => {
                if bundle.ads_stripped_count > 0 {
                    global_store().record_ads_blocked(bundle.ads_stripped_count as u64);
                }
                serde_json::to_string(&bundle).unwrap_or_else(|e| err_json(&e.to_string()))
            }
            Err(e) => err_json(&e),
        }
    })
    .unwrap_or_else(|_| err_json("Rust core panic caught in nativeExtractPlayerBundle"));

    rust_to_jstring(env, &result)
}

/// JNI convenience export: `RustCoreBridge.nativeBuildInnerTubeRequest(payloadJson: String): String`
#[no_mangle]
pub unsafe extern "system" fn Java_com_purerust_tube_bridge_RustCoreBridge_nativeBuildInnerTubeRequest(
    env: *mut JNIEnv,
    _class: JClass,
    payload_json: jstring,
) -> jstring {
    let result = catch_unwind(|| {
        let payload = jstring_to_rust(env, payload_json);
        dispatch_json_command("build_innertube_request", &payload)
    })
    .unwrap_or_else(|_| err_json("Rust core panic caught in nativeBuildInnerTubeRequest"));

    rust_to_jstring(env, &result)
}

#[cfg(test)]
mod tests {
    use super::*;

    // Mock JNI string heap allocation for testing the raw C-ABI JNI table on host OS.
    unsafe extern "system" fn mock_new_string_utf(
        _env: *mut JNIEnv,
        utf: *const c_char,
    ) -> jstring {
        if utf.is_null() {
            return std::ptr::null_mut();
        }
        let s = CStr::from_ptr(utf).to_owned();
        Box::into_raw(Box::new(s)) as jstring
    }

    unsafe extern "system" fn mock_get_string_utf_chars(
        _env: *mut JNIEnv,
        string: jstring,
        is_copy: *mut jboolean,
    ) -> *const c_char {
        if string.is_null() {
            return std::ptr::null();
        }
        if !is_copy.is_null() {
            *is_copy = 0;
        }
        let cstr_ref = &*(string as *const CString);
        cstr_ref.as_ptr()
    }

    unsafe extern "system" fn mock_release_string_utf_chars(
        _env: *mut JNIEnv,
        _string: jstring,
        _utf: *const c_char,
    ) {
        // No-op in mock; test frees Box<CString> explicitly.
    }

    fn make_mock_jstring(text: &str) -> jstring {
        Box::into_raw(Box::new(CString::new(text).unwrap())) as jstring
    }

    unsafe fn consume_mock_jstring(jstr: jstring) -> String {
        assert!(!jstr.is_null());
        let boxed = Box::from_raw(jstr as *mut CString);
        boxed.to_string_lossy().into_owned()
    }

    #[test]
    fn test_dispatch_ping_and_auth_and_demo_feed() {
        let ping_raw = dispatch_json_command("ping", "{}");
        let ping: Value = serde_json::from_str(&ping_raw).unwrap();
        assert_eq!(ping["ok"], true);
        assert_eq!(ping["data"]["engine"], "purerust_core");

        let sign_raw = dispatch_json_command(
            "sign_sapisidhash",
            r#"{"sapisid":"SAP_123","origin":"https://www.youtube.com","timestamp_secs":1700000000}"#,
        );
        let sign: Value = serde_json::from_str(&sign_raw).unwrap();
        assert_eq!(sign["ok"], true);
        assert!(sign["data"]["authorization"]
            .as_str()
            .unwrap()
            .starts_with("SAPISIDHASH 1700000000_"));

        let cookie_raw = dispatch_json_command(
            "parse_cookies",
            r#"{"raw_cookies":"SAPISID=abc; SID=def; VISITOR_INFO1_LIVE=vis1"}"#,
        );
        let cookie: Value = serde_json::from_str(&cookie_raw).unwrap();
        assert_eq!(cookie["ok"], true);
        assert_eq!(cookie["data"]["is_authenticated"], true);
        assert_eq!(cookie["data"]["sapisid"], "abc");

        let beacon_raw = dispatch_json_command(
            "build_watchtime_beacon",
            r#"{"base_watchtime_url":"https://s.youtube.com/api/stats/watchtime?docid=vid1","current_time_sec":30.0,"duration_sec":180.0,"cpn":"cpn9"}"#,
        );
        let beacon: Value = serde_json::from_str(&beacon_raw).unwrap();
        assert_eq!(beacon["ok"], true);
        assert!(beacon["data"]["beacon_url"]
            .as_str()
            .unwrap()
            .contains("cpn=cpn9"));

        let feed_raw = dispatch_json_command("demo_feed", "{}");
        let feed: Value = serde_json::from_str(&feed_raw).unwrap();
        assert_eq!(feed["ok"], true);
        assert!(feed["data"].as_array().unwrap().len() >= 10);
    }

    #[test]
    fn test_dispatch_build_innertube_request_with_auth() {
        let payload = json!({
            "endpoint": "player",
            "video_id": "dQw4w9WgXcQ",
            "profile": "web",
            "raw_cookies": "SAPISID=my_sap; SID=my_sid; VISITOR_INFO1_LIVE=my_vis",
            "timestamp_secs": 1_700_000_000u64
        })
        .to_string();

        let resp_raw = dispatch_json_command("build_innertube_request", &payload);
        let resp: Value = serde_json::from_str(&resp_raw).unwrap();
        assert_eq!(resp["ok"], true);
        let headers = resp["data"]["headers"].as_array().unwrap();
        assert!(headers
            .iter()
            .any(|h| h[0].as_str() == Some("Authorization")
                && h[1].as_str().unwrap().starts_with("SAPISIDHASH 1700000000_")));
    }

    #[test]
    fn test_raw_jni_vtable_exports_on_host() {
        let vtable = JNINativeInterface {
            _pad_0_to_166: [std::ptr::null(); 167],
            new_string_utf: Some(mock_new_string_utf),
            _get_string_utf_length: std::ptr::null(),
            get_string_utf_chars: Some(mock_get_string_utf_chars),
            release_string_utf_chars: Some(mock_release_string_utf_chars),
        };
        let mut env_ptr: JNIEnv = &vtable as *const JNINativeInterface;
        let env: *mut JNIEnv = &mut env_ptr as *mut JNIEnv;

        unsafe {
            // 1. nativeSignSapisidHash
            let j_sap = make_mock_jstring("TEST_SAP");
            let j_orig = make_mock_jstring("https://www.youtube.com");
            let out_sign = Java_com_purerust_tube_bridge_RustCoreBridge_nativeSignSapisidHash(
                env,
                std::ptr::null_mut(),
                j_sap,
                j_orig,
                1_700_000_000,
            );
            let signed = consume_mock_jstring(out_sign);
            let _ = consume_mock_jstring(j_sap);
            let _ = consume_mock_jstring(j_orig);
            assert_eq!(
                signed,
                generate_sapisidhash("TEST_SAP", "https://www.youtube.com", 1_700_000_000)
            );

            // 2. nativeParseCookies
            let j_cookie = make_mock_jstring("SAPISID=k1; SID=k2");
            let out_cookie = Java_com_purerust_tube_bridge_RustCoreBridge_nativeParseCookies(
                env,
                std::ptr::null_mut(),
                j_cookie,
            );
            let parsed_str = consume_mock_jstring(out_cookie);
            let _ = consume_mock_jstring(j_cookie);
            let parsed_session: YouTubeAccountSession = serde_json::from_str(&parsed_str).unwrap();
            assert!(parsed_session.is_authenticated);
            assert_eq!(parsed_session.sapisid, "k1");

            // 3. nativeDispatchCommand
            let j_act = make_mock_jstring("engine_status");
            let j_pay = make_mock_jstring("{}");
            let out_cmd = Java_com_purerust_tube_bridge_RustCoreBridge_nativeDispatchCommand(
                env,
                std::ptr::null_mut(),
                j_act,
                j_pay,
            );
            let cmd_str = consume_mock_jstring(out_cmd);
            let _ = consume_mock_jstring(j_act);
            let _ = consume_mock_jstring(j_pay);
            let cmd_val: Value = serde_json::from_str(&cmd_str).unwrap();
            assert_eq!(cmd_val["ok"], true);
            assert_eq!(cmd_val["data"]["pure_rust"], true);
        }
    }
}
