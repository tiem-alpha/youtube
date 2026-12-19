//! `purerust_core` — Pure-Rust Core Engine for PureRust Tube.
//!
//! Modules:
//! - [`innertube`] — YouTube InnerTube v1 API client profile & request builders
//! - [`extractor`] — Ad-free stream extraction, signature cipher & n-param deciphering, feed parser
//! - [`dash`] — MPEG-DASH `.mpd` manifest generator for adaptive 1080p/4K + Opus audio playback
//! - [`auth`] — Pure-Rust RFC 3174 SHA-1, `SAPISIDHASH` signing, cookie parsing & watchtime beacons
//! - [`storage`] — Thread-safe background queue, playlists, watch history & One UI savings telemetry
//! - [`ffi`] — Unified JSON command dispatcher and zero-dependency C-ABI JNI exports

pub mod auth;
pub mod dash;
pub mod extractor;
pub mod ffi;
pub mod innertube;
pub mod storage;

// Re-export key public types & entry points for convenient downstream usage.
pub use auth::{
    build_authenticated_headers, build_watchtime_beacon_url, generate_sapisid1phash,
    generate_sapisid3phash, generate_sapisidhash, generate_sapisidhash_header,
    parse_youtube_cookies, sha1_bytes, sha1_hex, YouTubeAccountSession, DEFAULT_YOUTUBE_ORIGIN,
};
pub use dash::generate_dash_mpd;
pub use extractor::{
    apply_cipher_ops, demo_music_catalog, extract_feed_items, extract_player_bundle,
    parse_cipher_ops_from_base_js, resolve_stream_url, transform_n_param, CipherOp,
    ExtractedPlayerBundle, FeedItem, PlaybackTracking, StreamTrack,
};
pub use ffi::dispatch_json_command;
pub use innertube::{
    build_browse_request, build_next_request, build_player_request, build_search_request,
    ClientProfile, InnerTubeRequestSpec,
};
pub use storage::{
    global_store, DailySavingsMetric, PlaybackQueueState, PureRustState, PureRustStore, QueueItem,
    RepeatMode, SavingsTelemetrySummary, SubscribedChannel, UserPlaylist, WatchHistoryEntry,
};
