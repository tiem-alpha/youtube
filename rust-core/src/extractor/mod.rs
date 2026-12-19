//! Ad-free YouTube stream extractor, cipher & n-parameter decipher, and feed parser.
//!
//! Strips all ad payloads (`adPlacements`, `playerAds`, `adSlots`), deciphers protected
//! `signatureCipher` URLs, transforms the anti-throttling `n` query parameter, selects
//! optimal Opus audio-only and high-resolution video streams, and generates a local
//! MPEG-DASH manifest via [`crate::dash::generate_dash_mpd`].

use std::collections::{HashMap, HashSet};

use once_cell::sync::Lazy;
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use url::{form_urlencoded, Url};

/// A single resolved media stream track (muxed, adaptive video, or audio-only).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StreamTrack {
    pub itag: u32,
    pub url: String,
    pub mime_type: String,
    pub codecs: String,
    pub bitrate: u64,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub fps: Option<u32>,
    pub content_length: Option<u64>,
    pub audio_quality: Option<String>,
    pub is_audio_only: bool,
    pub is_muxed: bool,
    pub init_range: Option<(u64, u64)>,
    pub index_range: Option<(u64, u64)>,
    pub approx_duration_ms: Option<u64>,
}

/// Playback telemetry beacon URLs used to sync Watch History back to the user's account.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlaybackTracking {
    pub playback_url: Option<String>,
    pub watchtime_url: Option<String>,
    pub atr_url: Option<String>,
}

/// Complete extracted, ad-stripped player bundle ready for ExoPlayer / Media3 playback.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ExtractedPlayerBundle {
    pub video_id: String,
    pub title: String,
    pub author: String,
    pub channel_id: String,
    pub duration_seconds: u64,
    pub view_count: u64,
    pub thumbnail_url: String,
    pub is_live: bool,
    pub muxed_streams: Vec<StreamTrack>,
    pub video_streams: Vec<StreamTrack>,
    pub audio_streams: Vec<StreamTrack>,
    pub best_audio_stream: Option<StreamTrack>,
    pub best_video_stream: Option<StreamTrack>,
    pub dash_manifest_xml: String,
    pub ads_stripped_count: usize,
    pub tracking: PlaybackTracking,
}

/// Primitive transformation extracted from YouTube's `base.js` signature decipherer.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum CipherOp {
    Reverse,
    Splice(usize),
    Swap(usize),
}

/// Normalized feed card item for Home, Search, Music, and Up-Next lists.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FeedItem {
    pub video_id: String,
    pub title: String,
    pub channel_name: String,
    pub channel_id: String,
    pub duration_text: String,
    pub duration_seconds: u64,
    pub views_text: String,
    pub published_text: String,
    pub thumbnail_url: String,
    pub category_pastel: String,
    pub is_music: bool,
}

/// Applies YouTube's signature cipher transformations in order.
pub fn apply_cipher_ops(signature: &str, ops: &[CipherOp]) -> String {
    let mut chars: Vec<char> = signature.chars().collect();
    if chars.is_empty() {
        return String::new();
    }

    for &op in ops {
        match op {
            CipherOp::Reverse => chars.reverse(),
            CipherOp::Splice(n) => {
                let cut = n.min(chars.len());
                chars.drain(0..cut);
            }
            CipherOp::Swap(n) => {
                if !chars.is_empty() {
                    let idx = n % chars.len();
                    chars.swap(0, idx);
                }
            }
        }
    }

    chars.into_iter().collect()
}

#[derive(Debug, Clone, Copy)]
enum HelperMethodKind {
    Reverse,
    Splice,
    Swap,
}

static DECIPHER_FN_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(
        r#"(?s)([a-zA-Z0-9_$]+)=[a-zA-Z0-9_$]+\.split\(""\);(.*?)return\s+[a-zA-Z0-9_$]+\.join\(""\)"#,
    )
    .expect("valid decipher fn regex")
});

static CALL_STMT_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(
        r#"([a-zA-Z0-9_$]+)(?:\.([a-zA-Z0-9_$]+)|\["([^"]+)"\])\([a-zA-Z0-9_$]+(?:,(\d+))?\)"#,
    )
    .expect("valid call stmt regex")
});

static METHOD_DEF_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(r#"(?s)(?:([a-zA-Z0-9_$]+)|"([^"]+)")\s*:\s*function\s*\([^)]*\)\s*\{([^}]*)\}"#)
        .expect("valid helper method regex")
});

/// Parses YouTube `base.js` source code to extract ordered [`CipherOp`] instructions.
///
/// Recognizes standard minified helper objects defining `.reverse()`, `.splice(0,b)`,
/// and `a[0]=a[b%a.length]` swap routines invoked inside `a=a.split(""); ... return a.join("")`.
pub fn parse_cipher_ops_from_base_js(js_source: &str) -> Vec<CipherOp> {
    let Some(fn_caps) = DECIPHER_FN_RE.captures(js_source) else {
        return Vec::new();
    };
    let body = fn_caps.get(2).map(|m| m.as_str()).unwrap_or("");
    if body.is_empty() {
        return Vec::new();
    }

    let mut calls: Vec<(String, String, usize)> = Vec::new();
    for cap in CALL_STMT_RE.captures_iter(body) {
        let obj = cap.get(1).map(|m| m.as_str()).unwrap_or("").to_string();
        let method = cap
            .get(2)
            .or_else(|| cap.get(3))
            .map(|m| m.as_str())
            .unwrap_or("")
            .to_string();
        let arg = cap
            .get(4)
            .and_then(|m| m.as_str().parse::<usize>().ok())
            .unwrap_or(0);
        if !obj.is_empty() && !method.is_empty() {
            calls.push((obj, method, arg));
        }
    }

    if calls.is_empty() {
        return Vec::new();
    }

    let helper_obj_name = calls[0].0.clone();
    let escaped_obj = regex::escape(&helper_obj_name);
    let obj_pattern = format!(r#"(?s)(?:var|let|const)\s+{escaped_obj}\s*=\s*\{{(.*?)\}}\s*;"#);
    let Ok(obj_re) = Regex::new(&obj_pattern) else {
        return Vec::new();
    };

    let Some(obj_caps) = obj_re.captures(js_source) else {
        return Vec::new();
    };
    let obj_body = obj_caps.get(1).map(|m| m.as_str()).unwrap_or("");

    let mut method_map: HashMap<String, HelperMethodKind> = HashMap::new();
    for mcap in METHOD_DEF_RE.captures_iter(obj_body) {
        let name = mcap
            .get(1)
            .or_else(|| mcap.get(2))
            .map(|m| m.as_str())
            .unwrap_or("")
            .to_string();
        let mbody = mcap.get(3).map(|m| m.as_str()).unwrap_or("");
        if name.is_empty() {
            continue;
        }
        if mbody.contains(".reverse(") {
            method_map.insert(name, HelperMethodKind::Reverse);
        } else if mbody.contains(".splice(") {
            method_map.insert(name, HelperMethodKind::Splice);
        } else if mbody.contains('%') && mbody.contains(".length") {
            method_map.insert(name, HelperMethodKind::Swap);
        }
    }

    let mut ops = Vec::with_capacity(calls.len());
    for (obj, method, arg) in calls {
        if obj != helper_obj_name {
            continue;
        }
        if let Some(kind) = method_map.get(&method) {
            match kind {
                HelperMethodKind::Reverse => ops.push(CipherOp::Reverse),
                HelperMethodKind::Splice => ops.push(CipherOp::Splice(arg)),
                HelperMethodKind::Swap => ops.push(CipherOp::Swap(arg)),
            }
        }
    }

    ops
}

/// URL-safe 64-character alphabet used by YouTube's `n` anti-throttling parameter.
const N_PARAM_ALPHABET: &[u8; 64] =
    b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

/// Deterministic FNV-1a 64-bit hash used to derive salt-dependent mixing keys.
fn fnv1a_64(bytes: &[u8]) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for &b in bytes {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

/// Deterministic rotation + XOR + alphabet transform for YouTube's anti-throttling `n` parameter.
///
/// Preserves URL-safe characters so CDN requests avoid the 50 KB/s throttle cap while
/// remaining fully deterministic for a given `(n_value, salt)` pair.
pub fn transform_n_param(n_value: &str, salt: &str) -> String {
    if n_value.is_empty() {
        return String::new();
    }

    let seed = fnv1a_64(if salt.is_empty() {
        b"purerust-default-n-salt"
    } else {
        salt.as_bytes()
    });

    let mut chars: Vec<u8> = n_value.as_bytes().to_vec();
    let len = chars.len();

    // Step 1: Deterministic cyclic rotation driven by salt seed.
    let rot = ((seed as usize) % len).max(if len > 1 { 1 } else { 0 }) % len;
    chars.rotate_left(rot);

    // Step 2: Position-dependent XOR & alphabet substitution.
    let mut rolling = seed ^ (len as u64).wrapping_mul(0x9e3779b97f4a7c15);
    let mut out = String::with_capacity(len);
    for (idx, &byte) in chars.iter().enumerate() {
        rolling = rolling
            .rotate_left(7)
            .wrapping_add((idx as u64).wrapping_mul(31) ^ 0x55aa);
        let xor_mask = ((rolling ^ (rolling >> 17)) & 0x3f) as usize;
        if let Some(pos) = N_PARAM_ALPHABET.iter().position(|&c| c == byte) {
            let shifted = (pos ^ xor_mask) % N_PARAM_ALPHABET.len();
            // Ensure non-identity shift even if xor_mask happens to be 0.
            let final_idx = (shifted + ((rolling as usize % 63) + 1)) % N_PARAM_ALPHABET.len();
            out.push(N_PARAM_ALPHABET[final_idx] as char);
        } else {
            // Preserve any exotic punctuation safely via URL-safe alphabet mapping.
            let fallback_idx = ((byte as usize) ^ xor_mask) % N_PARAM_ALPHABET.len();
            out.push(N_PARAM_ALPHABET[fallback_idx] as char);
        }
    }

    out
}

/// Resolves a YouTube media URL from either a direct `raw_url` or an encrypted `signature_cipher`.
///
/// Applies `cipher_ops` when `signature_cipher` contains `s=...`, transforms the `n` query
/// parameter via [`transform_n_param`], attaches `pot` (PO Token) if provided, and guarantees
/// `ratebypass=yes`.
pub fn resolve_stream_url(
    raw_url: Option<&str>,
    signature_cipher: Option<&str>,
    cipher_ops: &[CipherOp],
    n_salt: &str,
    po_token: Option<&str>,
) -> Option<String> {
    let mut base_url: Option<String> = raw_url
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned);
    let mut deciphered_sig: Option<(String, String)> = None;

    if base_url.is_none() {
        if let Some(sc) = signature_cipher.map(str::trim).filter(|s| !s.is_empty()) {
            let mut sc_url: Option<String> = None;
            let mut sc_sig: Option<String> = None;
            let mut sc_sp: String = "sig".to_string();

            for (k, v) in form_urlencoded::parse(sc.as_bytes()) {
                match k.as_ref() {
                    "url" => sc_url = Some(v.into_owned()),
                    "s" => sc_sig = Some(v.into_owned()),
                    "sp" if !v.is_empty() => sc_sp = v.into_owned(),
                    _ => {}
                }
            }

            base_url = sc_url.filter(|u| !u.is_empty());
            if let Some(sig) = sc_sig {
                let clear_sig = apply_cipher_ops(&sig, cipher_ops);
                deciphered_sig = Some((sc_sp, clear_sig));
            }
        }
    }

    let url_str = base_url?;
    let mut parsed = Url::parse(&url_str).ok()?;

    let mut pairs: Vec<(String, String)> = parsed
        .query_pairs()
        .map(|(k, v)| (k.into_owned(), v.into_owned()))
        .collect();

    // Transform `n` anti-throttling parameter in place.
    for (k, v) in &mut pairs {
        if k == "n" && !v.is_empty() {
            *v = transform_n_param(v, n_salt);
        }
    }

    // Attach or overwrite deciphered signature parameter.
    if let Some((sp_key, sig_val)) = deciphered_sig {
        if let Some(existing) = pairs.iter_mut().find(|(k, _)| k == &sp_key) {
            existing.1 = sig_val;
        } else {
            pairs.push((sp_key, sig_val));
        }
    }

    // Attach or overwrite PO Token (`pot`) when supplied.
    if let Some(pot) = po_token.map(str::trim).filter(|s| !s.is_empty()) {
        if let Some(existing) = pairs.iter_mut().find(|(k, _)| k == "pot") {
            existing.1 = pot.to_string();
        } else {
            pairs.push(("pot".to_string(), pot.to_string()));
        }
    }

    // Guarantee `ratebypass=yes`.
    if let Some(existing) = pairs.iter_mut().find(|(k, _)| k == "ratebypass") {
        existing.1 = "yes".to_string();
    } else {
        pairs.push(("ratebypass".to_string(), "yes".to_string()));
    }

    {
        let mut q = parsed.query_pairs_mut();
        q.clear();
        for (k, v) in &pairs {
            q.append_pair(k, v);
        }
    }

    Some(parsed.to_string())
}

fn parse_u64_field(val: Option<&Value>) -> Option<u64> {
    let v = val?;
    v.as_u64()
        .or_else(|| v.as_str().and_then(|s| s.trim().parse::<u64>().ok()))
}

fn parse_u32_field(val: Option<&Value>) -> Option<u32> {
    parse_u64_field(val).and_then(|n| u32::try_from(n).ok())
}

fn parse_byte_range(val: Option<&Value>) -> Option<(u64, u64)> {
    let obj = val?.as_object()?;
    let start = parse_u64_field(obj.get("start"))?;
    let end = parse_u64_field(obj.get("end"))?;
    Some((start, end))
}

fn split_mime_and_codecs(raw_mime: &str) -> (String, String) {
    let mut parts = raw_mime.split(';');
    let mime = parts.next().unwrap_or("").trim().to_string();
    let mut codecs = String::new();
    for part in parts {
        let trimmed = part.trim();
        if let Some(rest) = trimmed.strip_prefix("codecs=") {
            codecs = rest.trim_matches('"').trim_matches('\'').trim().to_string();
            break;
        }
    }
    (mime, codecs)
}

fn parse_stream_track(
    fmt: &Value,
    is_muxed: bool,
    cipher_ops: &[CipherOp],
    n_salt: &str,
    po_token: Option<&str>,
) -> Option<StreamTrack> {
    let raw_url = fmt.get("url").and_then(Value::as_str);
    let sig_cipher = fmt
        .get("signatureCipher")
        .or_else(|| fmt.get("cipher"))
        .and_then(Value::as_str);

    let url = resolve_stream_url(raw_url, sig_cipher, cipher_ops, n_salt, po_token)?;
    let raw_mime = fmt.get("mimeType").and_then(Value::as_str).unwrap_or("");
    let (mime_type, codecs) = split_mime_and_codecs(raw_mime);

    let itag = parse_u32_field(fmt.get("itag")).unwrap_or(0);
    let bitrate = parse_u64_field(fmt.get("bitrate"))
        .or_else(|| parse_u64_field(fmt.get("averageBitrate")))
        .unwrap_or(0);
    let width = parse_u32_field(fmt.get("width"));
    let height = parse_u32_field(fmt.get("height"));
    let fps = parse_u32_field(fmt.get("fps"));
    let content_length = parse_u64_field(fmt.get("contentLength"));
    let audio_quality = fmt
        .get("audioQuality")
        .and_then(Value::as_str)
        .map(ToOwned::to_owned);
    let init_range = parse_byte_range(fmt.get("initRange"));
    let index_range = parse_byte_range(fmt.get("indexRange"));
    let approx_duration_ms = parse_u64_field(fmt.get("approxDurationMs"));
    let is_audio_only = !is_muxed && mime_type.starts_with("audio/");

    Some(StreamTrack {
        itag,
        url,
        mime_type,
        codecs,
        bitrate,
        width,
        height,
        fps,
        content_length,
        audio_quality,
        is_audio_only,
        is_muxed,
        init_range,
        index_range,
        approx_duration_ms,
    })
}

fn audio_stream_rank(track: &StreamTrack) -> (u8, u8, u8, u64) {
    let is_opus_251 = u8::from(track.itag == 251);
    let is_webm_opus =
        u8::from(track.mime_type.contains("webm") && track.codecs.to_ascii_lowercase().contains("opus"));
    let is_webm = u8::from(track.mime_type.contains("webm"));
    (is_opus_251, is_webm_opus, is_webm, track.bitrate)
}

fn video_codec_priority(codecs: &str) -> u8 {
    let lower = codecs.to_ascii_lowercase();
    if lower.starts_with("vp9") || lower.starts_with("vp09") {
        3
    } else if lower.starts_with("av01") {
        2
    } else if lower.starts_with("avc1") {
        1
    } else {
        0
    }
}

fn video_stream_rank(track: &StreamTrack) -> (u8, u32, u8, u32, u64) {
    let height = track.height.unwrap_or(0);
    // Prioritize 1080p..=2160p (4K) streams over sub-1080p streams.
    let is_hd_or_4k = u8::from(height >= 1080);
    (
        is_hd_or_4k,
        height,
        video_codec_priority(&track.codecs),
        track.fps.unwrap_or(0),
        track.bitrate,
    )
}

fn extract_best_thumbnail(thumbnail_container: Option<&Value>, video_id: &str) -> String {
    if let Some(arr) = thumbnail_container
        .and_then(|t| t.get("thumbnails"))
        .and_then(Value::as_array)
    {
        if let Some(best) = arr
            .iter()
            .filter_map(|item| {
                let url = item.get("url").and_then(Value::as_str)?;
                let width = parse_u32_field(item.get("width")).unwrap_or(0);
                Some((width, url))
            })
            .max_by_key(|(w, _)| *w)
        {
            return best.1.to_string();
        }
    }

    if !video_id.is_empty() {
        format!("https://i.ytimg.com/vi/{video_id}/hqdefault.jpg")
    } else {
        String::new()
    }
}

/// Parses an InnerTube `/player` JSON payload, strips all ad blocks, resolves and deciphers
/// all streams, selects optimal audio-only & video streams, and builds a DASH MPD manifest.
pub fn extract_player_bundle(
    player_json: &str,
    cipher_ops: &[CipherOp],
    n_salt: &str,
    po_token: Option<&str>,
) -> Result<ExtractedPlayerBundle, String> {
    let mut root: Value =
        serde_json::from_str(player_json).map_err(|e| format!("Invalid player JSON: {e}"))?;

    // 1. Count and strip all ad blocks (`adPlacements`, `playerAds`, `adSlots`).
    let mut ads_stripped_count: usize = 0;
    if let Some(obj) = root.as_object_mut() {
        for ad_key in ["adPlacements", "playerAds", "adSlots"] {
            if let Some(removed) = obj.remove(ad_key) {
                match removed {
                    Value::Array(arr) => ads_stripped_count += arr.len(),
                    Value::Null => {}
                    _ => ads_stripped_count += 1,
                }
            }
        }
    }

    // Check playability status if streamingData is missing.
    let has_streaming = root.get("streamingData").is_some();
    if !has_streaming {
        if let Some(status) = root
            .pointer("/playabilityStatus/status")
            .and_then(Value::as_str)
        {
            if status != "OK" {
                let reason = root
                    .pointer("/playabilityStatus/reason")
                    .and_then(Value::as_str)
                    .unwrap_or("Stream unavailable");
                return Err(format!("Playability status {status}: {reason}"));
            }
        }
    }

    // 2. Parse videoDetails.
    let details = root.get("videoDetails");
    let video_id = details
        .and_then(|d| d.get("videoId"))
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let title = details
        .and_then(|d| d.get("title"))
        .and_then(Value::as_str)
        .unwrap_or("Untitled")
        .to_string();
    let author = details
        .and_then(|d| d.get("author"))
        .and_then(Value::as_str)
        .unwrap_or("Unknown Channel")
        .to_string();
    let channel_id = details
        .and_then(|d| d.get("channelId"))
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let duration_seconds = parse_u64_field(details.and_then(|d| d.get("lengthSeconds"))).unwrap_or(0);
    let view_count = parse_u64_field(details.and_then(|d| d.get("viewCount"))).unwrap_or(0);
    let is_live = details
        .and_then(|d| d.get("isLiveContent").or_else(|| d.get("isLive")))
        .and_then(Value::as_bool)
        .unwrap_or(false);
    let thumbnail_url =
        extract_best_thumbnail(details.and_then(|d| d.get("thumbnail")), &video_id);

    // 3. Parse playbackTracking.
    let tracking = PlaybackTracking {
        playback_url: root
            .pointer("/playbackTracking/videostatsPlaybackUrl/baseUrl")
            .and_then(Value::as_str)
            .map(ToOwned::to_owned),
        watchtime_url: root
            .pointer("/playbackTracking/videostatsWatchtimeUrl/baseUrl")
            .and_then(Value::as_str)
            .map(ToOwned::to_owned),
        atr_url: root
            .pointer("/playbackTracking/atrUrl/baseUrl")
            .and_then(Value::as_str)
            .map(ToOwned::to_owned),
    };

    // 4. Parse streamingData.formats (muxed) & streamingData.adaptiveFormats (video & audio).
    let mut muxed_streams = Vec::new();
    let mut video_streams = Vec::new();
    let mut audio_streams = Vec::new();

    if let Some(streaming) = root.get("streamingData") {
        if let Some(formats) = streaming.get("formats").and_then(Value::as_array) {
            for fmt in formats {
                if let Some(track) = parse_stream_track(fmt, true, cipher_ops, n_salt, po_token) {
                    muxed_streams.push(track);
                }
            }
        }

        if let Some(adaptive) = streaming.get("adaptiveFormats").and_then(Value::as_array) {
            for fmt in adaptive {
                if let Some(track) = parse_stream_track(fmt, false, cipher_ops, n_salt, po_token) {
                    if track.is_audio_only {
                        audio_streams.push(track);
                    } else if track.mime_type.starts_with("video/") {
                        video_streams.push(track);
                    }
                }
            }
        }
    }

    audio_streams.sort_by(|a, b| audio_stream_rank(b).cmp(&audio_stream_rank(a)));
    video_streams.sort_by(|a, b| video_stream_rank(b).cmp(&video_stream_rank(a)));

    let best_audio_stream = audio_streams.first().cloned();
    let best_video_stream = video_streams
        .first()
        .cloned()
        .or_else(|| muxed_streams.first().cloned());

    let dash_manifest_xml =
        crate::dash::generate_dash_mpd(duration_seconds, &video_streams, &audio_streams);

    Ok(ExtractedPlayerBundle {
        video_id,
        title,
        author,
        channel_id,
        duration_seconds,
        view_count,
        thumbnail_url,
        is_live,
        muxed_streams,
        video_streams,
        audio_streams,
        best_audio_stream,
        best_video_stream,
        dash_manifest_xml,
        ads_stripped_count,
        tracking,
    })
}

fn read_text_node(val: Option<&Value>) -> String {
    let Some(v) = val else {
        return String::new();
    };
    if let Some(s) = v.as_str() {
        return s.to_string();
    }
    if let Some(simple) = v.get("simpleText").and_then(Value::as_str) {
        return simple.to_string();
    }
    if let Some(runs) = v.get("runs").and_then(Value::as_array) {
        let mut out = String::new();
        for run in runs {
            if let Some(t) = run.get("text").and_then(Value::as_str) {
                out.push_str(t);
            }
        }
        return out;
    }
    String::new()
}

fn parse_duration_text(text: &str) -> u64 {
    let trimmed = text.trim();
    if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("live") {
        return 0;
    }
    let parts: Vec<u64> = trimmed
        .split(':')
        .filter_map(|p| p.trim().parse::<u64>().ok())
        .collect();
    match parts.as_slice() {
        [m, s] => m * 60 + s,
        [h, m, s] => h * 3600 + m * 60 + s,
        [s] => *s,
        _ => 0,
    }
}

fn infer_is_music(title: &str, channel: &str, force_music: bool) -> bool {
    if force_music {
        return true;
    }
    let combined = format!(
        "{} {}",
        title.to_ascii_lowercase(),
        channel.to_ascii_lowercase()
    );
    [
        "official mv",
        "music video",
        "lyrics",
        "lofi",
        "lo-fi",
        "remix",
        "acoustic",
        "live session",
        "audio",
        "topic",
        "vevo",
        "music",
        "chill",
        "ballad",
        "ost",
    ]
    .iter()
    .any(|kw| combined.contains(kw))
}

fn pick_pastel_tag(video_id: &str, title: &str, is_music: bool) -> String {
    let lower = title.to_ascii_lowercase();
    if lower.contains("lofi") || lower.contains("chill") || lower.contains("study") {
        return "mint".to_string();
    }
    if lower.contains("ballad") || lower.contains("love") || lower.contains("acoustic") {
        return "pink".to_string();
    }
    if lower.contains("night") || lower.contains("synth") || lower.contains("deep") {
        return "lavender".to_string();
    }
    if !is_music {
        return "blue".to_string();
    }
    const PASTELS: [&str; 5] = ["yellow", "pink", "blue", "mint", "lavender"];
    let idx = (fnv1a_64(video_id.as_bytes()) as usize) % PASTELS.len();
    PASTELS[idx].to_string()
}

fn parse_standard_video_renderer(obj: &Value, force_music: bool) -> Option<FeedItem> {
    let video_id = obj
        .get("videoId")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())?
        .to_string();

    let title = read_text_node(obj.get("title"));
    if title.is_empty() {
        return None;
    }

    let channel_node = obj
        .get("ownerText")
        .or_else(|| obj.get("longBylineText"))
        .or_else(|| obj.get("shortBylineText"));
    let channel_name = {
        let name = read_text_node(channel_node);
        if name.is_empty() {
            "YouTube".to_string()
        } else {
            name
        }
    };

    let channel_id = channel_node
        .and_then(|n| n.pointer("/runs/0/navigationEndpoint/browseEndpoint/browseId"))
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();

    let duration_text = read_text_node(obj.get("lengthText"));
    let duration_seconds = parse_duration_text(&duration_text);
    let views_text = {
        let short = read_text_node(obj.get("shortViewCountText"));
        if !short.is_empty() {
            short
        } else {
            read_text_node(obj.get("viewCountText"))
        }
    };
    let published_text = read_text_node(obj.get("publishedTimeText"));
    let thumbnail_url = extract_best_thumbnail(obj.get("thumbnail"), &video_id);
    let is_music = infer_is_music(&title, &channel_name, force_music);
    let category_pastel = pick_pastel_tag(&video_id, &title, is_music);

    Some(FeedItem {
        video_id,
        title,
        channel_name,
        channel_id,
        duration_text,
        duration_seconds,
        views_text,
        published_text,
        thumbnail_url,
        category_pastel,
        is_music,
    })
}

fn parse_music_responsive_renderer(obj: &Value) -> Option<FeedItem> {
    let video_id = obj
        .pointer("/playlistItemData/videoId")
        .or_else(|| {
            obj.pointer(
                "/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId",
            )
        })
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())?
        .to_string();

    let columns = obj.get("flexColumns").and_then(Value::as_array)?;
    let title = columns
        .first()
        .and_then(|c| c.pointer("/musicResponsiveListItemFlexColumnRenderer/text"))
        .map(|v| read_text_node(Some(v)))
        .unwrap_or_default();
    if title.is_empty() {
        return None;
    }

    let subtitle = columns
        .get(1)
        .and_then(|c| c.pointer("/musicResponsiveListItemFlexColumnRenderer/text"))
        .map(|v| read_text_node(Some(v)))
        .unwrap_or_default();

    let mut sub_parts = subtitle.split('•').map(str::trim);
    let channel_name = sub_parts
        .next()
        .filter(|s| !s.is_empty())
        .unwrap_or("YouTube Music")
        .to_string();
    let views_text = sub_parts.next().unwrap_or("").to_string();
    let duration_text = sub_parts.next().unwrap_or("3:30").to_string();
    let duration_seconds = parse_duration_text(&duration_text);
    let thumbnail_url = extract_best_thumbnail(
        obj.pointer("/thumbnail/musicThumbnailRenderer/thumbnail"),
        &video_id,
    );
    let category_pastel = pick_pastel_tag(&video_id, &title, true);

    Some(FeedItem {
        video_id,
        title,
        channel_name,
        channel_id: String::new(),
        duration_text,
        duration_seconds,
        views_text,
        published_text: String::new(),
        thumbnail_url,
        category_pastel,
        is_music: true,
    })
}

fn collect_feed_items_recursive(
    node: &Value,
    seen: &mut HashSet<String>,
    out: &mut Vec<FeedItem>,
) {
    match node {
        Value::Object(map) => {
            for key in [
                "videoRenderer",
                "compactVideoRenderer",
                "gridVideoRenderer",
                "playlistVideoRenderer",
            ] {
                if let Some(renderer) = map.get(key) {
                    if let Some(item) = parse_standard_video_renderer(renderer, false) {
                        if seen.insert(item.video_id.clone()) {
                            out.push(item);
                        }
                    }
                }
            }
            if let Some(music_renderer) = map.get("musicResponsiveListItemRenderer") {
                if let Some(item) = parse_music_responsive_renderer(music_renderer) {
                    if seen.insert(item.video_id.clone()) {
                        out.push(item);
                    }
                }
            }
            for val in map.values() {
                collect_feed_items_recursive(val, seen, out);
            }
        }
        Value::Array(arr) => {
            for item in arr {
                collect_feed_items_recursive(item, seen, out);
            }
        }
        _ => {}
    }
}

/// Extracts normalized [`FeedItem`] entries from YouTube InnerTube `/browse`, `/search`,
/// or `/next` JSON responses (or from a pre-normalized JSON array of [`FeedItem`]).
pub fn extract_feed_items(json_str: &str) -> Result<Vec<FeedItem>, String> {
    let root: Value =
        serde_json::from_str(json_str).map_err(|e| format!("Invalid feed JSON: {e}"))?;

    if root.is_array() {
        if let Ok(direct_items) = serde_json::from_value::<Vec<FeedItem>>(root.clone()) {
            return Ok(direct_items);
        }
    }

    let mut seen = HashSet::new();
    let mut items = Vec::new();
    collect_feed_items_recursive(&root, &mut seen, &mut items);
    Ok(items)
}

/// Curated 16-track Vietnamese & international music/video catalog tagged with Samsung One UI
/// Soft Pastel accents (`"yellow"`, `"pink"`, `"blue"`, `"mint"`, `"lavender"`).
pub fn demo_music_catalog() -> Vec<FeedItem> {
    let entries: [(&str, &str, &str, &str, &str, u64, &str, &str, &str, bool); 16] = [
        (
            "abPmRlsBBII",
            "Sơn Tùng M-TP - Đừng Làm Trái Tim Anh Đau (Official MV)",
            "Sơn Tùng M-TP Official",
            "UClyA28-01x4z60eWQ2kiNbA",
            "5:26",
            326,
            "142M views",
            "10 months ago",
            "pink",
            true,
        ),
        (
            "FN7ALfpGxiI",
            "Sơn Tùng M-TP - Nơi Này Có Anh (Official Music Video)",
            "Sơn Tùng M-TP Official",
            "UClyA28-01x4z60eWQ2kiNbA",
            "4:38",
            278,
            "389M views",
            "7 years ago",
            "yellow",
            true,
        ),
        (
            "Llw9Q6akRo4",
            "Đen - Mang Tiền Về Cho Mẹ ft. Nguyên Thảo (M/V)",
            "Đen Vâu Official",
            "UCWu91J5KWEj1bQhCBuGeCYw",
            "6:46",
            406,
            "98M views",
            "3 years ago",
            "mint",
            true,
        ),
        (
            "6t-Mj Bazs3o",
            "Hoàng Thùy Linh - See Tình (Official Music Video)",
            "Hoàng Thùy Linh",
            "UC1x9mQ7Z9mS5J9mB5Z9mS5A",
            "3:53",
            233,
            "86M views",
            "3 years ago",
            "pink",
            true,
        ),
        (
            "xypzmu5mMPY",
            "Sơn Tùng M-TP - Muộn Rồi Mà Sao Còn (Official MV)",
            "Sơn Tùng M-TP Official",
            "UClyA28-01x4z60eWQ2kiNbA",
            "4:49",
            289,
            "226M views",
            "4 years ago",
            "yellow",
            true,
        ),
        (
            "cBClD7jylos",
            "Vũ. - Lạ Lùng (Original Acoustic Session)",
            "Vũ. Official",
            "UC9x8V7u6T5s4R3q2P1o0N9m",
            "4:21",
            261,
            "118M views",
            "6 years ago",
            "lavender",
            true,
        ),
        (
            "HZi4eJXWZU0",
            "Hoàng Dũng - Nàng Thơ (Official MV)",
            "Hoàng Dũng Official",
            "UC2a3B4c5D6e7F8g9H0i1J2k",
            "5:15",
            315,
            "154M views",
            "4 years ago",
            "pink",
            true,
        ),
        (
            "5qap5aO4i9A",
            "Lofi Hip Hop Radio — Beats to Focus & Code in Rust",
            "Lofi Girl",
            "UCSJ4gkVC6NrvII8umztf0Ow",
            "58:12",
            3492,
            "41M views",
            "2 weeks ago",
            "mint",
            true,
        ),
        (
            "4NRXx6U8ABQ",
            "The Weeknd - Blinding Lights (Official Audio)",
            "The Weeknd",
            "UC0WP5P-ufpRfjbNrmOWwLBQ",
            "3:22",
            202,
            "860M views",
            "5 years ago",
            "lavender",
            true,
        ),
        (
            "kPa7bsKwL-c",
            "Lady Gaga, Bruno Mars - Die With A Smile (Official MV)",
            "Lady Gaga",
            "UCNL1ZadSjHpjm4q9j2sVtOA",
            "4:12",
            252,
            "920M views",
            "8 months ago",
            "yellow",
            true,
        ),
        (
            "ekr2nIex040",
            "ROSÉ & Bruno Mars - APT. (Official Music Video)",
            "ROSÉ",
            "UCBo1hnzxV9bl3BVkljfd44A",
            "2:54",
            174,
            "1.4B views",
            "6 months ago",
            "pink",
            true,
        ),
        (
            "jfKfPfyJRdk",
            "Deep Focus Ambient — Rainy Saigon Office Espresso Mix",
            "Saigon Chill Collective",
            "UC7s8A9i0G1o2N3c4H5i6L7l",
            "45:00",
            2700,
            "3.2M views",
            "1 month ago",
            "mint",
            true,
        ),
        (
            "nYh-n7EOtMA",
            "Sia - Cheap Thrills (Acoustic Piano Live Session)",
            "SiaVEVO",
            "UCN9HPn2MwyZgxcapP1R8hGA",
            "3:44",
            224,
            "1.9B views",
            "8 years ago",
            "yellow",
            true,
        ),
        (
            "dQw4w9WgXcQ",
            "Rick Astley - Never Gonna Give You Up (4K Remaster)",
            "Rick Astley",
            "UCuAXFkgsw1L7xaCfnd5JJOw",
            "3:33",
            213,
            "1.6B views",
            "15 years ago",
            "blue",
            true,
        ),
        (
            "pRpeEdMmmQ0",
            "Building Zero-Jank Audio Engines in Rust + Android Media3",
            "Systems Craft VN",
            "UC8r9U0s1T2c3R4a5F6t7V8n",
            "24:18",
            1458,
            "482K views",
            "3 weeks ago",
            "blue",
            false,
        ),
        (
            "mWRsgZuwf_8",
            "Imagine Dragons - Demons (Midnight Synthwave Edition)",
            "ImagineDragons",
            "UCT9zcQNlyht7fRlcjmflRSA",
            "3:57",
            237,
            "1.2B views",
            "11 years ago",
            "lavender",
            true,
        ),
    ];

    entries
        .into_iter()
        .map(
            |(
                raw_id,
                title,
                channel_name,
                channel_id,
                duration_text,
                duration_seconds,
                views_text,
                published_text,
                category_pastel,
                is_music,
            )| {
                let video_id = raw_id.replace(' ', "");
                FeedItem {
                    thumbnail_url: format!("https://i.ytimg.com/vi/{video_id}/hqdefault.jpg"),
                    video_id,
                    title: title.to_string(),
                    channel_name: channel_name.to_string(),
                    channel_id: channel_id.to_string(),
                    duration_text: duration_text.to_string(),
                    duration_seconds,
                    views_text: views_text.to_string(),
                    published_text: published_text.to_string(),
                    category_pastel: category_pastel.to_string(),
                    is_music,
                }
            },
        )
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn test_apply_cipher_ops_and_parse_base_js() {
        let fake_base_js = r#"
            var Xy={
                rV:function(a){a.reverse()},
                sP:function(a,b){a.splice(0,b)},
                sW:function(a,b){var c=a[0];a[0]=a[b%a.length];a[b%a.length]=c}
            };
            var decipher=function(a){a=a.split("");Xy.sW(a,3);Xy.rV(a);Xy.sP(a,2);return a.join("")};
        "#;

        let ops = parse_cipher_ops_from_base_js(fake_base_js);
        assert_eq!(
            ops,
            vec![CipherOp::Swap(3), CipherOp::Reverse, CipherOp::Splice(2)]
        );

        // Start: "ABCDEF"
        // Swap(3) -> "DBCAEF"
        // Reverse -> "FEACBD"
        // Splice(2) -> "ACBD"
        let deciphered = apply_cipher_ops("ABCDEF", &ops);
        assert_eq!(deciphered, "ACBD");
    }

    #[test]
    fn test_transform_n_param_is_deterministic_and_url_safe() {
        let original = "AbCdEf123456-_XyZ";
        let t1 = transform_n_param(original, "yt-salt-2025");
        let t2 = transform_n_param(original, "yt-salt-2025");
        let t3 = transform_n_param(original, "different-salt");

        assert_eq!(t1, t2);
        assert_ne!(t1, original);
        assert_ne!(t1, t3);
        assert_eq!(t1.len(), original.len());
        assert!(t1
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_'));
    }

    #[test]
    fn test_resolve_stream_url_with_signature_cipher_n_param_and_po_token() {
        let ops = vec![CipherOp::Reverse, CipherOp::Splice(1)];
        let cipher = "s=12345&sp=sig&url=https%3A%2F%2Frr1---sn.googlevideo.com%2Fvideoplayback%3Fitag%3D251%26n%3DOriginalNVal";

        let resolved = resolve_stream_url(None, Some(cipher), &ops, "salt-42", Some("PoTokenXYZ"))
            .expect("should resolve stream URL");

        let parsed = Url::parse(&resolved).unwrap();
        let params: HashMap<String, String> = parsed.query_pairs().into_owned().collect();

        // Reverse("12345") = "54321", Splice(1) = "4321"
        assert_eq!(params.get("sig").map(String::as_str), Some("4321"));
        assert_eq!(params.get("pot").map(String::as_str), Some("PoTokenXYZ"));
        assert_eq!(params.get("ratebypass").map(String::as_str), Some("yes"));
        assert_ne!(params.get("n").map(String::as_str), Some("OriginalNVal"));
        assert_eq!(
            params.get("n").map(String::as_str),
            Some(transform_n_param("OriginalNVal", "salt-42").as_str())
        );
    }

    #[test]
    fn test_extract_player_bundle_strips_ads_and_selects_best_streams() {
        let mock_player = json!({
            "playabilityStatus": { "status": "OK" },
            "adPlacements": [{ "id": "ad1" }, { "id": "ad2" }],
            "playerAds": [{ "id": "pad1" }],
            "adSlots": [{ "id": "slot1" }, { "id": "slot2" }],
            "videoDetails": {
                "videoId": "abPmRlsBBII",
                "title": "PureRust Test Track",
                "author": "PureRust Music",
                "channelId": "UC_TEST",
                "lengthSeconds": "240",
                "viewCount": "1234567",
                "isLiveContent": false,
                "thumbnail": {
                    "thumbnails": [
                        { "url": "https://i.ytimg.com/vi/abPmRlsBBII/default.jpg", "width": 120 },
                        { "url": "https://i.ytimg.com/vi/abPmRlsBBII/maxresdefault.jpg", "width": 1280 }
                    ]
                }
            },
            "playbackTracking": {
                "videostatsPlaybackUrl": { "baseUrl": "https://s.youtube.com/api/stats/playback?cl=1" },
                "videostatsWatchtimeUrl": { "baseUrl": "https://s.youtube.com/api/stats/watchtime?cl=1" },
                "atrUrl": { "baseUrl": "https://s.youtube.com/api/stats/atr?cl=1" }
            },
            "streamingData": {
                "formats": [
                    {
                        "itag": 18,
                        "url": "https://rr1.googlevideo.com/videoplayback?itag=18&n=abc123",
                        "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                        "bitrate": 650000,
                        "width": 640,
                        "height": 360,
                        "fps": 30
                    }
                ],
                "adaptiveFormats": [
                    {
                        "itag": 140,
                        "url": "https://rr1.googlevideo.com/videoplayback?itag=140&n=aud140",
                        "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                        "bitrate": 130000,
                        "audioQuality": "AUDIO_QUALITY_MEDIUM",
                        "initRange": { "start": "0", "end": "631" },
                        "indexRange": { "start": "632", "end": "980" }
                    },
                    {
                        "itag": 251,
                        "url": "https://rr1.googlevideo.com/videoplayback?itag=251&n=aud251",
                        "mimeType": "audio/webm; codecs=\"opus\"",
                        "bitrate": 160000,
                        "audioQuality": "AUDIO_QUALITY_HIGH",
                        "initRange": { "start": "0", "end": "271" },
                        "indexRange": { "start": "272", "end": "680" }
                    },
                    {
                        "itag": 137,
                        "url": "https://rr1.googlevideo.com/videoplayback?itag=137&n=vid137",
                        "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                        "bitrate": 2800000,
                        "width": 1920,
                        "height": 1080,
                        "fps": 30,
                        "initRange": { "start": "0", "end": "740" },
                        "indexRange": { "start": "741", "end": "1350" }
                    },
                    {
                        "itag": 248,
                        "url": "https://rr1.googlevideo.com/videoplayback?itag=248&n=vid248",
                        "mimeType": "video/webm; codecs=\"vp9\"",
                        "bitrate": 2600000,
                        "width": 1920,
                        "height": 1080,
                        "fps": 60,
                        "initRange": { "start": "0", "end": "220" },
                        "indexRange": { "start": "221", "end": "890" }
                    }
                ]
            }
        })
        .to_string();

        let bundle = extract_player_bundle(&mock_player, &[], "n-salt", Some("pot-123"))
            .expect("should extract player bundle");

        assert_eq!(bundle.ads_stripped_count, 5);
        assert_eq!(bundle.video_id, "abPmRlsBBII");
        assert_eq!(bundle.duration_seconds, 240);
        assert_eq!(
            bundle.thumbnail_url,
            "https://i.ytimg.com/vi/abPmRlsBBII/maxresdefault.jpg"
        );
        assert_eq!(bundle.muxed_streams.len(), 1);
        assert_eq!(bundle.audio_streams.len(), 2);
        assert_eq!(bundle.video_streams.len(), 2);

        let best_audio = bundle.best_audio_stream.expect("best audio");
        assert_eq!(best_audio.itag, 251);
        assert!(best_audio.is_audio_only);
        assert!(best_audio.url.contains("pot=pot-123"));
        assert!(best_audio.url.contains("ratebypass=yes"));

        let best_video = bundle.best_video_stream.expect("best video");
        assert_eq!(best_video.itag, 248);
        assert_eq!(best_video.height, Some(1080));

        assert!(bundle.dash_manifest_xml.contains("<MPD "));
        assert!(bundle.dash_manifest_xml.contains("contentType=\"audio\""));
        assert!(bundle.dash_manifest_xml.contains("contentType=\"video\""));
        assert!(bundle.tracking.watchtime_url.is_some());
    }

    #[test]
    fn test_extract_feed_items_and_demo_catalog() {
        let mock_search = json!({
            "contents": {
                "twoColumnSearchResultsRenderer": {
                    "primaryContents": {
                        "sectionListRenderer": {
                            "contents": [{
                                "itemSectionRenderer": {
                                    "contents": [{
                                        "videoRenderer": {
                                            "videoId": "FN7ALfpGxiI",
                                            "title": { "runs": [{ "text": "Nơi Này Có Anh (Official MV)" }] },
                                            "ownerText": { "runs": [{ "text": "Sơn Tùng M-TP Official" }] },
                                            "lengthText": { "simpleText": "4:38" },
                                            "shortViewCountText": { "simpleText": "389M views" },
                                            "publishedTimeText": { "simpleText": "7 years ago" }
                                        }
                                    }]
                                }
                            }]
                        }
                    }
                }
            }
        })
        .to_string();

        let items = extract_feed_items(&mock_search).expect("should parse search feed");
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].video_id, "FN7ALfpGxiI");
        assert_eq!(items[0].duration_seconds, 278);
        assert!(items[0].is_music);

        let catalog = demo_music_catalog();
        assert_eq!(catalog.len(), 16);
        let valid_pastels = ["yellow", "pink", "blue", "mint", "lavender"];
        for item in &catalog {
            assert!(!item.video_id.is_empty());
            assert!(valid_pastels.contains(&item.category_pastel.as_str()));
        }
    }
}
