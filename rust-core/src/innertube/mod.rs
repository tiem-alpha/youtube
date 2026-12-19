//! InnerTube API client profiles and request builders for PureRust Tube.
//!
//! Generates authentic YouTube InnerTube `/player`, `/search`, `/browse`, and `/next`
//! request specifications with platform-accurate client contexts, PO Token support,
//! Visitor Data propagation, and signature timestamps (STS).

use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};

/// Base YouTube InnerTube v1 API origin.
pub const INNERTUBE_BASE_URL: &str = "https://www.youtube.com/youtubei/v1";

/// Default YouTube HTML5 player signature timestamp (STS) sent in playbackContext.
pub const DEFAULT_SIGNATURE_TIMESTAMP: u64 = 20073;

/// Supported YouTube InnerTube client profiles.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum ClientProfile {
    Web,
    Android,
    AndroidMusic,
    Ios,
    TvHtml5,
}

impl Default for ClientProfile {
    fn default() -> Self {
        Self::Android
    }
}

impl ClientProfile {
    /// Parses a profile name loosely (case-insensitive, supports snake_case & PascalCase).
    pub fn from_str_loose(value: &str) -> Self {
        match value.trim().to_ascii_lowercase().as_str() {
            "web" | "desktop" => Self::Web,
            "android" => Self::Android,
            "android_music" | "androidmusic" | "music" => Self::AndroidMusic,
            "ios" | "iphone" => Self::Ios,
            "tvhtml5" | "tv_html5" | "tv" => Self::TvHtml5,
            _ => Self::Android,
        }
    }

    /// Official InnerTube `context.client.clientName`.
    pub fn client_name(&self) -> &'static str {
        match self {
            Self::Web => "WEB",
            Self::Android => "ANDROID",
            Self::AndroidMusic => "ANDROID_MUSIC",
            Self::Ios => "IOS",
            Self::TvHtml5 => "TVHTML5",
        }
    }

    /// Official numeric `X-YouTube-Client-Name` header ID.
    pub fn client_id(&self) -> &'static str {
        match self {
            Self::Web => "1",
            Self::Android => "3",
            Self::AndroidMusic => "21",
            Self::Ios => "5",
            Self::TvHtml5 => "7",
        }
    }

    /// Realistic `context.client.clientVersion` and `X-YouTube-Client-Version`.
    pub fn client_version(&self) -> &'static str {
        match self {
            Self::Web => "2.20250410.01.00",
            Self::Android => "19.44.38",
            Self::AndroidMusic => "7.25.52",
            Self::Ios => "19.45.4",
            Self::TvHtml5 => "7.20250410.16.00",
        }
    }

    /// Realistic HTTP `User-Agent` matching the InnerTube client profile.
    pub fn user_agent(&self) -> &'static str {
        match self {
            Self::Web => {
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 \
                 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
            }
            Self::Android => {
                "com.google.android.youtube/19.44.38 (Linux; U; Android 15; vi_VN; \
                 SM-S928B Build/AP3A.240905.015.A2) gzip"
            }
            Self::AndroidMusic => {
                "com.google.android.apps.youtube.music/7.25.52 (Linux; U; Android 15; vi_VN; \
                 SM-S928B Build/AP3A.240905.015.A2) gzip"
            }
            Self::Ios => {
                "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X; vi_VN)"
            }
            Self::TvHtml5 => {
                "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version \
                 (KHTML, like Gecko) SmartTV/2025"
            }
        }
    }

    /// Returns the `Origin` header for this profile.
    pub fn origin(&self) -> &'static str {
        match self {
            Self::AndroidMusic => "https://music.youtube.com",
            _ => "https://www.youtube.com",
        }
    }

    /// Full InnerTube endpoint URL with `prettyPrint=false`.
    pub fn endpoint_url(&self, endpoint: &str) -> String {
        let clean = endpoint.trim_start_matches('/');
        format!("{INNERTUBE_BASE_URL}/{clean}?prettyPrint=false")
    }

    /// Builds the InnerTube `context.client` JSON object for this profile.
    pub fn build_client_context(&self, visitor_data: Option<&str>) -> Value {
        let mut client = Map::new();
        client.insert("clientName".into(), json!(self.client_name()));
        client.insert("clientVersion".into(), json!(self.client_version()));
        client.insert("hl".into(), json!("vi"));
        client.insert("gl".into(), json!("VN"));
        client.insert("utcOffsetMinutes".into(), json!(420));
        client.insert("userAgent".into(), json!(self.user_agent()));

        match self {
            Self::Web => {
                client.insert("platform".into(), json!("DESKTOP"));
                client.insert("browserName".into(), json!("Chrome"));
                client.insert("browserVersion".into(), json!("135.0.0.0"));
                client.insert("osName".into(), json!("Windows"));
                client.insert("osVersion".into(), json!("10.0"));
            }
            Self::Android | Self::AndroidMusic => {
                client.insert("platform".into(), json!("MOBILE"));
                client.insert("osName".into(), json!("Android"));
                client.insert("osVersion".into(), json!("15"));
                client.insert("androidSdkVersion".into(), json!(35));
                client.insert("deviceMake".into(), json!("Samsung"));
                client.insert("deviceModel".into(), json!("SM-S928B"));
            }
            Self::Ios => {
                client.insert("platform".into(), json!("MOBILE"));
                client.insert("osName".into(), json!("iOS"));
                client.insert("osVersion".into(), json!("18.2.0.22C152"));
                client.insert("deviceMake".into(), json!("Apple"));
                client.insert("deviceModel".into(), json!("iPhone16,2"));
            }
            Self::TvHtml5 => {
                client.insert("platform".into(), json!("TV"));
                client.insert("clientScreen".into(), json!("WATCH"));
            }
        }

        if let Some(vd) = visitor_data.map(str::trim).filter(|s| !s.is_empty()) {
            client.insert("visitorData".into(), json!(vd));
        }

        json!({
            "client": Value::Object(client),
            "user": {
                "lockedSafetyMode": false
            },
            "request": {
                "useSsl": true,
                "internalExperimentFlags": [],
                "consistencyTokenJars": []
            }
        })
    }

    /// Standard HTTP headers for an InnerTube POST call.
    pub fn build_headers(&self, visitor_data: Option<&str>) -> Vec<(String, String)> {
        let origin = self.origin();
        let mut headers = vec![
            ("Content-Type".into(), "application/json".into()),
            ("Accept".into(), "application/json".into()),
            ("User-Agent".into(), self.user_agent().into()),
            ("X-YouTube-Client-Name".into(), self.client_id().into()),
            (
                "X-YouTube-Client-Version".into(),
                self.client_version().into(),
            ),
            ("Origin".into(), origin.into()),
            ("Referer".into(), format!("{origin}/")),
        ];

        if let Some(vd) = visitor_data.map(str::trim).filter(|s| !s.is_empty()) {
            headers.push(("X-Goog-Visitor-Id".into(), vd.to_string()));
        }

        headers
    }
}

/// Complete HTTP request specification produced by Rust for Android/native transport execution.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InnerTubeRequestSpec {
    pub url: String,
    pub method: String,
    pub headers: Vec<(String, String)>,
    pub body_json: String,
}

/// Builds a `/youtubei/v1/player` request specification for extracting streams and metadata.
///
/// Includes `playbackContext.contentPlaybackContext.signatureTimestamp`, optional
/// `context.client.visitorData`, and optional `serviceIntegrityDimensions.poToken`
/// for YouTube bot-guard / PO Token verification.
pub fn build_player_request(
    video_id: &str,
    profile: ClientProfile,
    po_token: Option<&str>,
    visitor_data: Option<&str>,
) -> InnerTubeRequestSpec {
    let mut body = Map::new();
    body.insert("context".into(), profile.build_client_context(visitor_data));
    body.insert("videoId".into(), json!(video_id));
    body.insert("contentCheckOk".into(), json!(true));
    body.insert("racyCheckOk".into(), json!(true));
    body.insert(
        "playbackContext".into(),
        json!({
            "contentPlaybackContext": {
                "html5Preference": "HTML5_PREF_WANTS",
                "signatureTimestamp": DEFAULT_SIGNATURE_TIMESTAMP
            }
        }),
    );

    if let Some(pot) = po_token.map(str::trim).filter(|s| !s.is_empty()) {
        body.insert(
            "serviceIntegrityDimensions".into(),
            json!({
                "poToken": pot
            }),
        );
    }

    let body_json = serde_json::to_string(&Value::Object(body)).unwrap_or_else(|_| "{}".into());

    InnerTubeRequestSpec {
        url: profile.endpoint_url("player"),
        method: "POST".into(),
        headers: profile.build_headers(visitor_data),
        body_json,
    }
}

/// Builds a `/youtubei/v1/search` request specification with optional pagination continuation.
pub fn build_search_request(
    query: &str,
    profile: ClientProfile,
    continuation: Option<&str>,
) -> InnerTubeRequestSpec {
    let mut body = Map::new();
    body.insert("context".into(), profile.build_client_context(None));

    if let Some(token) = continuation.map(str::trim).filter(|s| !s.is_empty()) {
        body.insert("continuation".into(), json!(token));
    } else {
        body.insert("query".into(), json!(query));
    }

    let body_json = serde_json::to_string(&Value::Object(body)).unwrap_or_else(|_| "{}".into());

    InnerTubeRequestSpec {
        url: profile.endpoint_url("search"),
        method: "POST".into(),
        headers: profile.build_headers(None),
        body_json,
    }
}

/// Builds a `/youtubei/v1/browse` request specification (e.g., `FEwhat_to_watch`, `FElibrary`, channel IDs).
pub fn build_browse_request(
    browse_id: &str,
    profile: ClientProfile,
    continuation: Option<&str>,
) -> InnerTubeRequestSpec {
    let mut body = Map::new();
    body.insert("context".into(), profile.build_client_context(None));

    if let Some(token) = continuation.map(str::trim).filter(|s| !s.is_empty()) {
        body.insert("continuation".into(), json!(token));
    } else {
        body.insert("browseId".into(), json!(browse_id));
    }

    let body_json = serde_json::to_string(&Value::Object(body)).unwrap_or_else(|_| "{}".into());

    InnerTubeRequestSpec {
        url: profile.endpoint_url("browse"),
        method: "POST".into(),
        headers: profile.build_headers(None),
        body_json,
    }
}

/// Builds a `/youtubei/v1/next` request specification for watch-next queue, related tracks, and comments.
pub fn build_next_request(
    video_id: &str,
    profile: ClientProfile,
    continuation: Option<&str>,
) -> InnerTubeRequestSpec {
    let mut body = Map::new();
    body.insert("context".into(), profile.build_client_context(None));

    if let Some(token) = continuation.map(str::trim).filter(|s| !s.is_empty()) {
        body.insert("continuation".into(), json!(token));
    } else {
        body.insert("videoId".into(), json!(video_id));
        body.insert("racyCheckOk".into(), json!(true));
        body.insert("contentCheckOk".into(), json!(true));
    }

    let body_json = serde_json::to_string(&Value::Object(body)).unwrap_or_else(|_| "{}".into());

    InnerTubeRequestSpec {
        url: profile.endpoint_url("next"),
        method: "POST".into(),
        headers: profile.build_headers(None),
        body_json,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_player_request_includes_po_token_visitor_and_sts() {
        let spec = build_player_request(
            "dQw4w9WgXcQ",
            ClientProfile::AndroidMusic,
            Some("MnT-PoToken-Example-99"),
            Some("CgtWaXNpdG9yMTIz"),
        );

        assert_eq!(
            spec.url,
            "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        );
        assert_eq!(spec.method, "POST");
        assert!(spec
            .headers
            .iter()
            .any(|(k, v)| k == "X-YouTube-Client-Name" && v == "21"));
        assert!(spec
            .headers
            .iter()
            .any(|(k, v)| k == "X-Goog-Visitor-Id" && v == "CgtWaXNpdG9yMTIz"));

        let parsed: Value = serde_json::from_str(&spec.body_json).expect("valid JSON");
        assert_eq!(parsed["videoId"], "dQw4w9WgXcQ");
        assert_eq!(parsed["context"]["client"]["clientName"], "ANDROID_MUSIC");
        assert_eq!(
            parsed["context"]["client"]["visitorData"],
            "CgtWaXNpdG9yMTIz"
        );
        assert_eq!(
            parsed["serviceIntegrityDimensions"]["poToken"],
            "MnT-PoToken-Example-99"
        );
        assert_eq!(
            parsed["playbackContext"]["contentPlaybackContext"]["signatureTimestamp"],
            DEFAULT_SIGNATURE_TIMESTAMP
        );
    }

    #[test]
    fn test_all_client_profiles_have_distinct_identities() {
        let profiles = [
            ClientProfile::Web,
            ClientProfile::Android,
            ClientProfile::AndroidMusic,
            ClientProfile::Ios,
            ClientProfile::TvHtml5,
        ];
        let mut names = std::collections::HashSet::new();
        let mut ids = std::collections::HashSet::new();
        for p in profiles {
            assert!(names.insert(p.client_name()));
            assert!(ids.insert(p.client_id()));
            assert!(!p.client_version().is_empty());
            assert!(!p.user_agent().is_empty());
        }
    }

    #[test]
    fn test_search_browse_and_next_requests() {
        let search = build_search_request("Sơn Tùng M-TP", ClientProfile::Web, None);
        assert_eq!(
            search.url,
            "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"
        );
        let search_json: Value = serde_json::from_str(&search.body_json).unwrap();
        assert_eq!(search_json["query"], "Sơn Tùng M-TP");

        let browse = build_browse_request("FEwhat_to_watch", ClientProfile::Android, None);
        assert_eq!(
            browse.url,
            "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false"
        );
        let browse_json: Value = serde_json::from_str(&browse.body_json).unwrap();
        assert_eq!(browse_json["browseId"], "FEwhat_to_watch");

        let next = build_next_request("abc123XYZ00", ClientProfile::Ios, Some("CONT_TOKEN_1"));
        assert_eq!(
            next.url,
            "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
        );
        let next_json: Value = serde_json::from_str(&next.body_json).unwrap();
        assert_eq!(next_json["continuation"], "CONT_TOKEN_1");
        assert!(next_json.get("videoId").is_none());
    }
}
