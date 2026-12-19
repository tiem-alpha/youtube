//! Pure-Rust YouTube Account Authentication & Watch History Sync module.
//!
//! Implements:
//! - RFC 3174 SHA-1 (`sha1_bytes`, `sha1_hex`) with zero external crypto crates
//! - `SAPISIDHASH` / `SAPISID1PHASH` / `SAPISID3PHASH` InnerTube authorization signing
//! - YouTube cookie jar parsing into [`YouTubeAccountSession`]
//! - Authenticated HTTP header construction for InnerTube API calls
//! - Watchtime beacon URL synthesis for syncing Watch History back to the user's account

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use url::Url;

/// Default YouTube web origin used when signing `SAPISIDHASH` tokens.
pub const DEFAULT_YOUTUBE_ORIGIN: &str = "https://www.youtube.com";

/// Default fallback host when a relative watchtime beacon path is supplied.
const DEFAULT_WATCHTIME_BASE: &str = "https://s.youtube.com";

/// Represents an authenticated (or anonymous visitor) YouTube account session
/// extracted from browser / WebView cookies.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct YouTubeAccountSession {
    #[serde(default)]
    pub sapisid: String,
    #[serde(default)]
    pub hsid: Option<String>,
    #[serde(default)]
    pub ssid: Option<String>,
    #[serde(default)]
    pub sid: Option<String>,
    #[serde(default)]
    pub apisid: Option<String>,
    #[serde(default)]
    pub visitor_info: Option<String>,
    #[serde(default)]
    pub login_info: Option<String>,
    #[serde(default)]
    pub raw_cookie_header: String,
    #[serde(default)]
    pub auth_user_index: u8,
    #[serde(default)]
    pub is_authenticated: bool,
}

impl Default for YouTubeAccountSession {
    fn default() -> Self {
        Self {
            sapisid: String::new(),
            hsid: None,
            ssid: None,
            sid: None,
            apisid: None,
            visitor_info: None,
            login_info: None,
            raw_cookie_header: String::new(),
            auth_user_index: 0,
            is_authenticated: false,
        }
    }
}

/// Computes the 20-byte RFC 3174 SHA-1 message digest of `data`.
pub fn sha1_bytes(data: &[u8]) -> [u8; 20] {
    let mut h0: u32 = 0x6745_2301;
    let mut h1: u32 = 0xEFCD_AB89;
    let mut h2: u32 = 0x98BA_DCFE;
    let mut h3: u32 = 0x1032_5476;
    let mut h4: u32 = 0xC3D2_E1F0;

    let bit_len: u64 = (data.len() as u64).wrapping_mul(8);

    // Pre-processing: append 0x80, zero pad until len % 64 == 56, then 64-bit big-endian bit length.
    let mut padded = Vec::with_capacity(data.len() + 72);
    padded.extend_from_slice(data);
    padded.push(0x80);
    while padded.len() % 64 != 56 {
        padded.push(0x00);
    }
    padded.extend_from_slice(&bit_len.to_be_bytes());

    let mut w = [0u32; 80];
    for chunk in padded.chunks_exact(64) {
        for (i, word) in chunk.chunks_exact(4).enumerate() {
            w[i] = u32::from_be_bytes([word[0], word[1], word[2], word[3]]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }

        let mut a = h0;
        let mut b = h1;
        let mut c = h2;
        let mut d = h3;
        let mut e = h4;

        for (i, &wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5A82_7999u32),
                20..=39 => (b ^ c ^ d, 0x6ED9_EBA1u32),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1B_BCDC_u32),
                _ => (b ^ c ^ d, 0xCA62_C1D6u32),
            };

            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }

        h0 = h0.wrapping_add(a);
        h1 = h1.wrapping_add(b);
        h2 = h2.wrapping_add(c);
        h3 = h3.wrapping_add(d);
        h4 = h4.wrapping_add(e);
    }

    let mut out = [0u8; 20];
    out[0..4].copy_from_slice(&h0.to_be_bytes());
    out[4..8].copy_from_slice(&h1.to_be_bytes());
    out[8..12].copy_from_slice(&h2.to_be_bytes());
    out[12..16].copy_from_slice(&h3.to_be_bytes());
    out[16..20].copy_from_slice(&h4.to_be_bytes());
    out
}

/// Computes the lowercase 40-character hexadecimal RFC 3174 SHA-1 digest of `data`.
pub fn sha1_hex(data: &[u8]) -> String {
    hex::encode(sha1_bytes(data))
}

/// Normalizes an origin string, defaulting to `https://www.youtube.com` if empty.
fn normalize_origin(origin: &str) -> &str {
    let trimmed = origin.trim().trim_end_matches('/');
    if trimmed.is_empty() {
        DEFAULT_YOUTUBE_ORIGIN
    } else {
        trimmed
    }
}

/// Computes a single named SAPISID hash scheme token:
/// `"{scheme} {timestamp_secs}_{sha1_hex(\"{timestamp_secs} {cookie_val} {origin}\")}"`.
fn build_scheme_hash(scheme: &str, cookie_val: &str, origin: &str, timestamp_secs: u64) -> String {
    let effective_origin = normalize_origin(origin);
    let payload = format!("{timestamp_secs} {cookie_val} {effective_origin}");
    let digest = sha1_hex(payload.as_bytes());
    format!("{scheme} {timestamp_secs}_{digest}")
}

/// Generates a YouTube InnerTube `SAPISIDHASH` token:
/// `"SAPISIDHASH {timestamp_secs}_{sha1_hex}"` where SHA-1 is computed over
/// `"{timestamp_secs} {sapisid} {origin}"`.
///
/// If `origin` is empty or whitespace, defaults to `"https://www.youtube.com"`.
pub fn generate_sapisidhash(sapisid: &str, origin: &str, timestamp_secs: u64) -> String {
    build_scheme_hash("SAPISIDHASH", sapisid.trim(), origin, timestamp_secs)
}

/// Generates a `SAPISID1PHASH` token (first-party `__Secure-1PAPISID` cookie).
pub fn generate_sapisid1phash(secure_1papisid: &str, origin: &str, timestamp_secs: u64) -> String {
    build_scheme_hash(
        "SAPISID1PHASH",
        secure_1papisid.trim(),
        origin,
        timestamp_secs,
    )
}

/// Generates a `SAPISID3PHASH` token (third-party `__Secure-3PAPISID` cookie).
pub fn generate_sapisid3phash(secure_3papisid: &str, origin: &str, timestamp_secs: u64) -> String {
    build_scheme_hash(
        "SAPISID3PHASH",
        secure_3papisid.trim(),
        origin,
        timestamp_secs,
    )
}

/// Generates a full YouTube `Authorization` header value containing `SAPISIDHASH`
/// and optionally `SAPISID1PHASH` / `SAPISID3PHASH` when the corresponding secure
/// cookies are supplied.
pub fn generate_sapisidhash_header(
    sapisid: &str,
    secure_1papisid: Option<&str>,
    secure_3papisid: Option<&str>,
    origin: &str,
    timestamp_secs: u64,
) -> String {
    let mut parts = Vec::with_capacity(3);
    if !sapisid.trim().is_empty() {
        parts.push(generate_sapisidhash(sapisid, origin, timestamp_secs));
    }
    if let Some(v1p) = secure_1papisid.map(str::trim).filter(|s| !s.is_empty()) {
        parts.push(generate_sapisid1phash(v1p, origin, timestamp_secs));
    }
    if let Some(v3p) = secure_3papisid.map(str::trim).filter(|s| !s.is_empty()) {
        parts.push(generate_sapisid3phash(v3p, origin, timestamp_secs));
    }
    parts.join(" ")
}

/// Parses a raw HTTP `Cookie` header string (or newline-separated cookie list)
/// into a key-value map.
fn parse_cookie_map(raw_cookie_str: &str) -> (HashMap<String, String>, String) {
    let stripped = raw_cookie_str
        .trim()
        .strip_prefix("Cookie:")
        .or_else(|| raw_cookie_str.trim().strip_prefix("cookie:"))
        .unwrap_or(raw_cookie_str.trim())
        .trim();

    let mut map = HashMap::new();
    let mut normalized_pairs = Vec::new();

    for segment in stripped.split([';', '\n', '\r']) {
        let trimmed = segment.trim();
        if trimmed.is_empty() {
            continue;
        }
        if let Some((k, v)) = trimmed.split_once('=') {
            let key = k.trim();
            let val = v.trim();
            if key.is_empty() {
                continue;
            }
            // Skip standard Set-Cookie attributes if a raw Set-Cookie block was pasted.
            let lower = key.to_ascii_lowercase();
            if matches!(
                lower.as_str(),
                "path" | "domain" | "expires" | "max-age" | "samesite" | "priority"
            ) {
                continue;
            }
            map.insert(key.to_string(), val.to_string());
            normalized_pairs.push(format!("{key}={val}"));
        }
    }

    (map, normalized_pairs.join("; "))
}

/// Parses a raw YouTube cookie string into a [`YouTubeAccountSession`].
///
/// Extracts `SAPISID` (falling back to `__Secure-3PAPISID`, then `__Secure-1PAPISID`),
/// `HSID`, `SSID`, `SID`, `APISID`, `VISITOR_INFO1_LIVE`, and `LOGIN_INFO`.
pub fn parse_youtube_cookies(raw_cookie_str: &str) -> YouTubeAccountSession {
    let (map, normalized_header) = parse_cookie_map(raw_cookie_str);

    let sapisid = map
        .get("SAPISID")
        .or_else(|| map.get("__Secure-3PAPISID"))
        .or_else(|| map.get("__Secure-1PAPISID"))
        .cloned()
        .unwrap_or_default();

    let hsid = map.get("HSID").filter(|v| !v.is_empty()).cloned();
    let ssid = map.get("SSID").filter(|v| !v.is_empty()).cloned();
    let sid = map.get("SID").filter(|v| !v.is_empty()).cloned();
    let apisid = map.get("APISID").filter(|v| !v.is_empty()).cloned();
    let visitor_info = map
        .get("VISITOR_INFO1_LIVE")
        .filter(|v| !v.is_empty())
        .cloned();
    let login_info = map.get("LOGIN_INFO").filter(|v| !v.is_empty()).cloned();

    let is_authenticated = !sapisid.is_empty();

    YouTubeAccountSession {
        sapisid,
        hsid,
        ssid,
        sid,
        apisid,
        visitor_info,
        login_info,
        raw_cookie_header: normalized_header,
        auth_user_index: 0,
        is_authenticated,
    }
}

/// Synthesizes a `Cookie` header from the structured fields of [`YouTubeAccountSession`]
/// when `raw_cookie_header` is empty.
fn synthesize_cookie_header(session: &YouTubeAccountSession) -> String {
    if !session.raw_cookie_header.trim().is_empty() {
        return session.raw_cookie_header.trim().to_string();
    }

    let mut pairs = Vec::new();
    if !session.sapisid.trim().is_empty() {
        pairs.push(format!("SAPISID={}", session.sapisid.trim()));
    }
    if let Some(ref v) = session.hsid {
        pairs.push(format!("HSID={v}"));
    }
    if let Some(ref v) = session.ssid {
        pairs.push(format!("SSID={v}"));
    }
    if let Some(ref v) = session.sid {
        pairs.push(format!("SID={v}"));
    }
    if let Some(ref v) = session.apisid {
        pairs.push(format!("APISID={v}"));
    }
    if let Some(ref v) = session.visitor_info {
        pairs.push(format!("VISITOR_INFO1_LIVE={v}"));
    }
    if let Some(ref v) = session.login_info {
        pairs.push(format!("LOGIN_INFO={v}"));
    }
    pairs.join("; ")
}

/// Builds the authenticated HTTP headers required for signed YouTube InnerTube requests.
///
/// Includes `Authorization` (with `SAPISIDHASH`, and `SAPISID1PHASH`/`SAPISID3PHASH` when
/// the secure cookies are present in `raw_cookie_header`), `Cookie`, `Origin`, `X-Origin`,
/// `X-Goog-AuthUser`, and `X-Goog-Visitor-Id` (when available).
pub fn build_authenticated_headers(
    session: &YouTubeAccountSession,
    origin: &str,
    timestamp_secs: u64,
) -> Vec<(String, String)> {
    let effective_origin = normalize_origin(origin).to_string();
    let cookie_header = synthesize_cookie_header(session);
    let (cookie_map, _) = parse_cookie_map(&cookie_header);

    let mut headers = Vec::with_capacity(6);

    if session.is_authenticated && !session.sapisid.trim().is_empty() {
        let secure_1p = cookie_map.get("__Secure-1PAPISID").map(String::as_str);
        let secure_3p = cookie_map.get("__Secure-3PAPISID").map(String::as_str);
        let auth_value = generate_sapisidhash_header(
            &session.sapisid,
            secure_1p,
            secure_3p,
            &effective_origin,
            timestamp_secs,
        );
        headers.push(("Authorization".to_string(), auth_value));
    }

    if !cookie_header.is_empty() {
        headers.push(("Cookie".to_string(), cookie_header));
    }

    headers.push(("Origin".to_string(), effective_origin.clone()));
    headers.push(("X-Origin".to_string(), effective_origin));
    headers.push((
        "X-Goog-AuthUser".to_string(),
        session.auth_user_index.to_string(),
    ));

    if let Some(ref visitor) = session.visitor_info {
        if !visitor.trim().is_empty() {
            headers.push(("X-Goog-Visitor-Id".to_string(), visitor.trim().to_string()));
        }
    }

    headers
}

/// Constructs a YouTube `/api/stats/watchtime` beacon URL for syncing Watch History
/// progress back to the user's Google/YouTube account.
///
/// Preserves existing query parameters on `base_watchtime_url` (such as `docid`, `ei`,
/// `plid`, `cl`, `of`) while setting accurate `cpn`, `st`, `et`, `cmt`, `len`, `state`,
/// `rti`, `final`, `ver`, and `ns` parameters.
pub fn build_watchtime_beacon_url(
    base_watchtime_url: &str,
    current_time_sec: f64,
    duration_sec: f64,
    cpn: &str,
) -> String {
    let trimmed = base_watchtime_url.trim();
    let normalized_input = if trimmed.starts_with("//") {
        format!("https:{trimmed}")
    } else if trimmed.starts_with('/') {
        format!("{DEFAULT_WATCHTIME_BASE}{trimmed}")
    } else if trimmed.is_empty() {
        format!("{DEFAULT_WATCHTIME_BASE}/api/stats/watchtime")
    } else {
        trimmed.to_string()
    };

    let mut parsed = Url::parse(&normalized_input)
        .unwrap_or_else(|_| Url::parse(&format!("{DEFAULT_WATCHTIME_BASE}/api/stats/watchtime")).unwrap());

    let safe_duration = if duration_sec.is_finite() && duration_sec > 0.0 {
        duration_sec
    } else {
        0.0
    };
    let clamped_time = if current_time_sec.is_finite() && current_time_sec > 0.0 {
        if safe_duration > 0.0 {
            current_time_sec.min(safe_duration)
        } else {
            current_time_sec
        }
    } else {
        0.0
    };

    let is_ended = safe_duration > 0.0 && clamped_time >= (safe_duration - 0.5).max(0.0);
    let state = if is_ended { "ended" } else { "playing" };
    let final_flag = if is_ended { "1" } else { "0" };
    let effective_cpn = if cpn.trim().is_empty() {
        "purerust_cpn0001"
    } else {
        cpn.trim()
    };

    let mut existing_pairs: Vec<(String, String)> = parsed
        .query_pairs()
        .map(|(k, v)| (k.into_owned(), v.into_owned()))
        .collect();

    let override_keys = [
        "cpn", "st", "et", "cmt", "len", "state", "rti", "final", "muted",
    ];
    existing_pairs.retain(|(k, _)| !override_keys.contains(&k.as_str()));

    let has_ns = existing_pairs.iter().any(|(k, _)| k == "ns");
    let has_ver = existing_pairs.iter().any(|(k, _)| k == "ver");

    let time_fmt = format!("{clamped_time:.3}");
    let len_fmt = format!("{safe_duration:.3}");
    let rti_fmt = (clamped_time.floor() as u64).to_string();

    {
        let mut query = parsed.query_pairs_mut();
        query.clear();
        for (k, v) in &existing_pairs {
            query.append_pair(k, v);
        }
        if !has_ns {
            query.append_pair("ns", "yt");
        }
        if !has_ver {
            query.append_pair("ver", "2");
        }
        query.append_pair("cpn", effective_cpn);
        query.append_pair("st", &time_fmt);
        query.append_pair("et", &time_fmt);
        query.append_pair("cmt", &time_fmt);
        query.append_pair("len", &len_fmt);
        query.append_pair("rti", &rti_fmt);
        query.append_pair("state", state);
        query.append_pair("final", final_flag);
        query.append_pair("muted", "0");
    }

    parsed.into()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_sha1_rfc3174_standard_vectors() {
        assert_eq!(
            sha1_hex(b""),
            "da39a3ee5e6b4b0d3255bfef95601890afd80709"
        );
        assert_eq!(
            sha1_hex(b"abc"),
            "a9993e364706816aba3e25717850c26c9cd0d89d"
        );
        assert_eq!(
            sha1_hex(b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
            "84983e441c3bd26ebaae4aa1f95129e5e54670f1"
        );
        assert_eq!(
            sha1_hex(b"The quick brown fox jumps over the lazy dog"),
            "2fd4e1c67a2d28fced849ee1bb76e7391b93eb12"
        );
    }

    #[test]
    fn test_sha1_bytes_length_and_million_a() {
        let digest = sha1_bytes(b"abc");
        assert_eq!(digest.len(), 20);
        assert_eq!(digest[0], 0xa9);
        assert_eq!(digest[19], 0x9d);

        let million_a = vec![b'a'; 1_000_000];
        assert_eq!(
            sha1_hex(&million_a),
            "34aa973cd4c4daa4f61eeb2bdbad27316534016f"
        );
    }

    #[test]
    fn test_generate_sapisidhash_and_default_origin() {
        let ts = 1_700_000_000u64;
        let sapisid = "TEST_SAPISID_VALUE/ABC123";
        let expected_digest =
            sha1_hex(format!("{ts} {sapisid} https://www.youtube.com").as_bytes());
        let expected = format!("SAPISIDHASH {ts}_{expected_digest}");

        assert_eq!(
            generate_sapisidhash(sapisid, "https://www.youtube.com", ts),
            expected
        );
        // Empty origin must default to https://www.youtube.com
        assert_eq!(generate_sapisidhash(sapisid, "", ts), expected);
        assert_eq!(generate_sapisidhash(sapisid, "   ", ts), expected);

        // Custom YouTube Music origin
        let music_expected = format!(
            "SAPISIDHASH {ts}_{}",
            sha1_hex(format!("{ts} {sapisid} https://music.youtube.com").as_bytes())
        );
        assert_eq!(
            generate_sapisidhash(sapisid, "https://music.youtube.com/", ts),
            music_expected
        );
    }

    #[test]
    fn test_generate_sapisid_1p_3p_header() {
        let ts = 1_700_000_123u64;
        let combined = generate_sapisidhash_header(
            "SAP_VAL",
            Some("1P_VAL"),
            Some("3P_VAL"),
            "https://www.youtube.com",
            ts,
        );
        assert!(combined.contains("SAPISIDHASH 1700000123_"));
        assert!(combined.contains("SAPISID1PHASH 1700000123_"));
        assert!(combined.contains("SAPISID3PHASH 1700000123_"));
        assert_eq!(combined.split("SAPISID").count(), 4);
    }

    #[test]
    fn test_parse_youtube_cookies_primary_and_fallback() {
        let raw = "Cookie: HSID=hsid_1; SSID=ssid_2; APISID=apisid_3; SAPISID=sapisid_4/xyz; SID=sid_5; VISITOR_INFO1_LIVE=vis_6; LOGIN_INFO=login_7";
        let session = parse_youtube_cookies(raw);
        assert!(session.is_authenticated);
        assert_eq!(session.sapisid, "sapisid_4/xyz");
        assert_eq!(session.hsid.as_deref(), Some("hsid_1"));
        assert_eq!(session.ssid.as_deref(), Some("ssid_2"));
        assert_eq!(session.apisid.as_deref(), Some("apisid_3"));
        assert_eq!(session.sid.as_deref(), Some("sid_5"));
        assert_eq!(session.visitor_info.as_deref(), Some("vis_6"));
        assert_eq!(session.login_info.as_deref(), Some("login_7"));
        assert_eq!(session.auth_user_index, 0);

        // Fallback to __Secure-3PAPISID when SAPISID is absent
        let raw_3p = "__Secure-3PAPISID=secure3p_val; SID=sid_only; VISITOR_INFO1_LIVE=v99";
        let session_3p = parse_youtube_cookies(raw_3p);
        assert!(session_3p.is_authenticated);
        assert_eq!(session_3p.sapisid, "secure3p_val");

        // Unauthenticated visitor-only cookies
        let anon = parse_youtube_cookies("VISITOR_INFO1_LIVE=anon_vis; YSC=abc");
        assert!(!anon.is_authenticated);
        assert!(anon.sapisid.is_empty());
        assert_eq!(anon.visitor_info.as_deref(), Some("anon_vis"));
    }

    #[test]
    fn test_build_authenticated_headers() {
        let raw = "SAPISID=sap_main; __Secure-1PAPISID=sap_1p; __Secure-3PAPISID=sap_3p; SID=sid_ok; VISITOR_INFO1_LIVE=visitor_xyz";
        let mut session = parse_youtube_cookies(raw);
        session.auth_user_index = 1;

        let headers = build_authenticated_headers(&session, "", 1_710_000_000);
        let map: HashMap<String, String> = headers.into_iter().collect();

        let auth = map.get("Authorization").expect("Authorization missing");
        assert!(auth.starts_with("SAPISIDHASH 1710000000_"));
        assert!(auth.contains("SAPISID1PHASH 1710000000_"));
        assert!(auth.contains("SAPISID3PHASH 1710000000_"));
        assert_eq!(
            map.get("Origin").map(String::as_str),
            Some("https://www.youtube.com")
        );
        assert_eq!(
            map.get("X-Origin").map(String::as_str),
            Some("https://www.youtube.com")
        );
        assert_eq!(map.get("X-Goog-AuthUser").map(String::as_str), Some("1"));
        assert_eq!(
            map.get("X-Goog-Visitor-Id").map(String::as_str),
            Some("visitor_xyz")
        );
        assert!(map.get("Cookie").unwrap().contains("SAPISID=sap_main"));
    }

    #[test]
    fn test_build_watchtime_beacon_url() {
        let base = "https://s.youtube.com/api/stats/watchtime?ns=yt&el=detailpage&docid=dQw4w9WgXcQ&ei=abc123";
        let playing = build_watchtime_beacon_url(base, 42.5, 212.0, "CPN_TEST_99");
        let parsed = Url::parse(&playing).unwrap();
        let params: HashMap<String, String> = parsed.query_pairs().into_owned().collect();

        assert_eq!(params.get("docid").map(String::as_str), Some("dQw4w9WgXcQ"));
        assert_eq!(params.get("cpn").map(String::as_str), Some("CPN_TEST_99"));
        assert_eq!(params.get("st").map(String::as_str), Some("42.500"));
        assert_eq!(params.get("et").map(String::as_str), Some("42.500"));
        assert_eq!(params.get("cmt").map(String::as_str), Some("42.500"));
        assert_eq!(params.get("len").map(String::as_str), Some("212.000"));
        assert_eq!(params.get("state").map(String::as_str), Some("playing"));
        assert_eq!(params.get("final").map(String::as_str), Some("0"));

        // Near end of video -> state=ended, final=1, clamped to duration
        let ended = build_watchtime_beacon_url("/api/stats/watchtime?docid=abc", 250.0, 212.0, "CPN2");
        let parsed_end = Url::parse(&ended).unwrap();
        let params_end: HashMap<String, String> = parsed_end.query_pairs().into_owned().collect();
        assert_eq!(params_end.get("et").map(String::as_str), Some("212.000"));
        assert_eq!(params_end.get("state").map(String::as_str), Some("ended"));
        assert_eq!(params_end.get("final").map(String::as_str), Some("1"));
    }
}
