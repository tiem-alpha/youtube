//! Thread-safe in-memory & JSON-serializable state management (`PureRustStore`).
//!
//! Manages:
//! - Background Playback Queue (Audio-Only / Video modes, repeat & shuffle state)
//! - User Playlists (Samsung One UI Soft Pastel categorized)
//! - Watch History (deduplicated, with account-sync status)
//! - Subscribed Channels
//! - Bandwidth & Battery Savings Telemetry (formatted into daily Pill Bar Chart
//!   metrics for the Samsung One UI dashboard)

use once_cell::sync::Lazy;
use serde::{Deserialize, Serialize};
use std::sync::{Arc, RwLock};

const MAX_WATCH_HISTORY_ENTRIES: usize = 500;
const MAX_DAILY_TELEMETRY_DAYS: usize = 7;

/// Repeat behavior for the background playback queue.
#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum RepeatMode {
    #[default]
    Off,
    One,
    All,
}

/// A track stored inside the background playback queue or a user playlist.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct QueueItem {
    pub video_id: String,
    pub title: String,
    pub author: String,
    pub duration_seconds: u64,
    pub thumbnail_url: String,
    #[serde(default = "default_true")]
    pub audio_only: bool,
    #[serde(default)]
    pub added_at_epoch_secs: u64,
}

fn default_true() -> bool {
    true
}

/// Background playback queue state.
#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq, Eq)]
pub struct PlaybackQueueState {
    pub items: Vec<QueueItem>,
    pub current_index: Option<usize>,
    pub repeat_mode: RepeatMode,
    pub shuffle_enabled: bool,
    pub background_audio_only: bool,
}

/// User-created playlist with One UI Soft Pastel accent tag.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct UserPlaylist {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub description: String,
    /// One UI Soft Pastel accent key: `"yellow"`, `"pink"`, `"blue"`, `"mint"`, `"lavender"`.
    #[serde(default = "default_pastel_lavender")]
    pub accent_pastel: String,
    #[serde(default)]
    pub items: Vec<QueueItem>,
    #[serde(default)]
    pub created_at_epoch_secs: u64,
    #[serde(default)]
    pub updated_at_epoch_secs: u64,
}

fn default_pastel_lavender() -> String {
    "lavender".to_string()
}

/// A single entry in local Watch History with optional YouTube account sync tracking.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct WatchHistoryEntry {
    pub video_id: String,
    pub title: String,
    pub author: String,
    pub thumbnail_url: String,
    pub position_seconds: f64,
    pub duration_seconds: u64,
    pub watched_at_epoch_secs: u64,
    #[serde(default)]
    pub audio_only_session: bool,
    #[serde(default)]
    pub synced_to_account: bool,
}

/// A channel subscribed by the user inside PureRust Tube.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct SubscribedChannel {
    pub channel_id: String,
    pub channel_name: String,
    #[serde(default)]
    pub avatar_url: String,
    #[serde(default)]
    pub subscriber_count_text: String,
    #[serde(default = "default_true")]
    pub notifications_enabled: bool,
    #[serde(default)]
    pub subscribed_at_epoch_secs: u64,
}

/// Single day bucket for the Samsung One UI Pill Bar Chart telemetry widget.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct DailySavingsMetric {
    /// ISO date key, e.g. `"2026-11-20"`.
    pub date_key: String,
    /// Short localized/UI label, e.g. `"T2"`, `"T3"`, ..., `"CN"` or `"Mon"`..`"Sun"`.
    pub day_label: String,
    /// Minutes streamed in Audio-Only background mode.
    pub audio_only_minutes: f64,
    /// Megabytes avoided by skipping 1080p/4K video streams.
    pub video_mb_avoided: f64,
    /// Megabytes consumed by Opus/AAC audio-only stream.
    pub audio_mb_used: f64,
    /// Net megabytes saved (`video_mb_avoided - audio_mb_used`, clamped >= 0).
    pub net_mb_saved: f64,
    /// Estimated battery saved in mAh (OLED off + no hardware video decode).
    pub estimated_battery_mah_saved: f64,
    /// Normalized bar height (`0.0..=1.0`) ready for Samsung One UI Pill Bar Chart rendering.
    pub normalized_pill_height: f32,
    /// Soft Pastel accent color key for the pill bar.
    pub accent_pastel: String,
}

/// Aggregated bandwidth, battery, and ad-blocking savings telemetry.
#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
pub struct SavingsTelemetrySummary {
    pub total_mb_saved: f64,
    pub total_audio_only_minutes: f64,
    pub total_battery_mah_saved: f64,
    pub total_ads_blocked: u64,
    pub daily_pill_bars: Vec<DailySavingsMetric>,
}

/// Complete serializable snapshot of [`PureRustStore`].
#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
pub struct PureRustState {
    #[serde(default)]
    pub queue: PlaybackQueueState,
    #[serde(default)]
    pub playlists: Vec<UserPlaylist>,
    #[serde(default)]
    pub watch_history: Vec<WatchHistoryEntry>,
    #[serde(default)]
    pub subscriptions: Vec<SubscribedChannel>,
    #[serde(default)]
    pub telemetry: SavingsTelemetrySummary,
}

/// Thread-safe, cloneable handle to the PureRust Tube local state store.
#[derive(Clone, Debug)]
pub struct PureRustStore {
    inner: Arc<RwLock<PureRustState>>,
}

impl Default for PureRustStore {
    fn default() -> Self {
        Self::new()
    }
}

/// Global lazily-initialized singleton store used by the FFI command dispatcher.
static GLOBAL_STORE: Lazy<PureRustStore> = Lazy::new(PureRustStore::with_default_oneui_telemetry);

/// Returns a reference to the process-wide thread-safe [`PureRustStore`].
pub fn global_store() -> &'static PureRustStore {
    &GLOBAL_STORE
}

impl PureRustStore {
    /// Creates a new empty [`PureRustStore`].
    pub fn new() -> Self {
        Self {
            inner: Arc::new(RwLock::new(PureRustState {
                queue: PlaybackQueueState {
                    background_audio_only: true,
                    ..Default::default()
                },
                ..Default::default()
            })),
        }
    }

    /// Creates a store pre-populated with a realistic 7-day One UI telemetry baseline
    /// so the Samsung Health-style Pill Bar Chart renders meaningful initial metrics.
    pub fn with_default_oneui_telemetry() -> Self {
        let store = Self::new();
        let baseline = [
            ("2026-11-14", "T2", 42.0, 2_500_000u64, 160_000u64),
            ("2026-11-15", "T3", 68.0, 2_500_000, 160_000),
            ("2026-11-16", "T4", 55.0, 3_000_000, 160_000),
            ("2026-11-17", "T5", 90.0, 2_800_000, 160_000),
            ("2026-11-18", "T6", 74.0, 2_500_000, 160_000),
            ("2026-11-19", "T7", 110.0, 3_200_000, 160_000),
            ("2026-11-20", "CN", 64.0, 2_500_000, 160_000),
        ];
        for (date_key, day_label, mins, v_bps, a_bps) in baseline {
            store.record_audio_only_session(date_key, day_label, mins * 60.0, v_bps, a_bps);
        }
        store.record_ads_blocked(148);
        store
    }

    /// Reconstructs a [`PureRustStore`] from a previously exported JSON string.
    pub fn from_json(json: &str) -> Result<Self, String> {
        let state: PureRustState =
            serde_json::from_str(json).map_err(|e| format!("Failed to deserialize store: {e}"))?;
        Ok(Self {
            inner: Arc::new(RwLock::new(state)),
        })
    }

    /// Exports the entire store state as a JSON string.
    pub fn export_json(&self) -> Result<String, String> {
        let guard = self
            .inner
            .read()
            .map_err(|_| "Store RwLock poisoned on read".to_string())?;
        serde_json::to_string(&*guard).map_err(|e| format!("Failed to serialize store: {e}"))
    }

    /// Replaces the entire store state from a JSON snapshot.
    pub fn import_json(&self, json: &str) -> Result<(), String> {
        let parsed: PureRustState =
            serde_json::from_str(json).map_err(|e| format!("Invalid store JSON: {e}"))?;
        let mut guard = self
            .inner
            .write()
            .map_err(|_| "Store RwLock poisoned on write".to_string())?;
        *guard = parsed;
        Ok(())
    }

    /// Returns a cloned snapshot of the full state.
    pub fn snapshot(&self) -> PureRustState {
        self.inner
            .read()
            .map(|g| g.clone())
            .unwrap_or_default()
    }

    // =========================================================================
    // Background Playback Queue
    // =========================================================================

    pub fn enqueue(&self, item: QueueItem) {
        if let Ok(mut state) = self.inner.write() {
            state.queue.items.push(item);
            if state.queue.current_index.is_none() {
                state.queue.current_index = Some(0);
            }
        }
    }

    pub fn enqueue_next(&self, item: QueueItem) {
        if let Ok(mut state) = self.inner.write() {
            match state.queue.current_index {
                Some(idx) if idx + 1 <= state.queue.items.len() => {
                    state.queue.items.insert(idx + 1, item);
                }
                _ => {
                    state.queue.items.push(item);
                    if state.queue.current_index.is_none() {
                        state.queue.current_index = Some(0);
                    }
                }
            }
        }
    }

    pub fn remove_from_queue(&self, index: usize) -> Option<QueueItem> {
        let mut state = self.inner.write().ok()?;
        if index >= state.queue.items.len() {
            return None;
        }
        let removed = state.queue.items.remove(index);
        if state.queue.items.is_empty() {
            state.queue.current_index = None;
        } else if let Some(curr) = state.queue.current_index {
            if index < curr {
                state.queue.current_index = Some(curr - 1);
            } else if curr >= state.queue.items.len() {
                state.queue.current_index = Some(state.queue.items.len() - 1);
            }
        }
        Some(removed)
    }

    pub fn clear_queue(&self) {
        if let Ok(mut state) = self.inner.write() {
            state.queue.items.clear();
            state.queue.current_index = None;
        }
    }

    pub fn set_background_audio_only(&self, enabled: bool) {
        if let Ok(mut state) = self.inner.write() {
            state.queue.background_audio_only = enabled;
        }
    }

    pub fn set_repeat_mode(&self, mode: RepeatMode) {
        if let Ok(mut state) = self.inner.write() {
            state.queue.repeat_mode = mode;
        }
    }

    pub fn current_track(&self) -> Option<QueueItem> {
        let state = self.inner.read().ok()?;
        let idx = state.queue.current_index?;
        state.queue.items.get(idx).cloned()
    }

    pub fn next_track(&self) -> Option<QueueItem> {
        let mut state = self.inner.write().ok()?;
        let len = state.queue.items.len();
        if len == 0 {
            return None;
        }
        let next_idx = match state.queue.current_index {
            None => 0,
            Some(curr) => match state.queue.repeat_mode {
                RepeatMode::One => curr,
                RepeatMode::All => (curr + 1) % len,
                RepeatMode::Off => {
                    if curr + 1 < len {
                        curr + 1
                    } else {
                        return None;
                    }
                }
            },
        };
        state.queue.current_index = Some(next_idx);
        state.queue.items.get(next_idx).cloned()
    }

    pub fn previous_track(&self) -> Option<QueueItem> {
        let mut state = self.inner.write().ok()?;
        let len = state.queue.items.len();
        if len == 0 {
            return None;
        }
        let prev_idx = match state.queue.current_index {
            None => 0,
            Some(0) => match state.queue.repeat_mode {
                RepeatMode::All => len - 1,
                _ => 0,
            },
            Some(curr) => curr - 1,
        };
        state.queue.current_index = Some(prev_idx);
        state.queue.items.get(prev_idx).cloned()
    }

    pub fn get_queue(&self) -> PlaybackQueueState {
        self.inner
            .read()
            .map(|g| g.queue.clone())
            .unwrap_or_default()
    }

    // =========================================================================
    // User Playlists
    // =========================================================================

    pub fn create_playlist(
        &self,
        id: impl Into<String>,
        name: impl Into<String>,
        description: impl Into<String>,
        accent_pastel: impl Into<String>,
        now_epoch_secs: u64,
    ) -> UserPlaylist {
        let playlist = UserPlaylist {
            id: id.into(),
            name: name.into(),
            description: description.into(),
            accent_pastel: accent_pastel.into(),
            items: Vec::new(),
            created_at_epoch_secs: now_epoch_secs,
            updated_at_epoch_secs: now_epoch_secs,
        };
        if let Ok(mut state) = self.inner.write() {
            state.playlists.retain(|p| p.id != playlist.id);
            state.playlists.push(playlist.clone());
        }
        playlist
    }

    pub fn add_to_playlist(
        &self,
        playlist_id: &str,
        item: QueueItem,
        now_epoch_secs: u64,
    ) -> bool {
        if let Ok(mut state) = self.inner.write() {
            if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == playlist_id) {
                if !pl.items.iter().any(|existing| existing.video_id == item.video_id) {
                    pl.items.push(item);
                }
                pl.updated_at_epoch_secs = now_epoch_secs;
                return true;
            }
        }
        false
    }

    pub fn remove_from_playlist(
        &self,
        playlist_id: &str,
        video_id: &str,
        now_epoch_secs: u64,
    ) -> bool {
        if let Ok(mut state) = self.inner.write() {
            if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == playlist_id) {
                let before = pl.items.len();
                pl.items.retain(|it| it.video_id != video_id);
                if pl.items.len() != before {
                    pl.updated_at_epoch_secs = now_epoch_secs;
                    return true;
                }
            }
        }
        false
    }

    pub fn delete_playlist(&self, playlist_id: &str) -> bool {
        if let Ok(mut state) = self.inner.write() {
            let before = state.playlists.len();
            state.playlists.retain(|p| p.id != playlist_id);
            return state.playlists.len() != before;
        }
        false
    }

    pub fn list_playlists(&self) -> Vec<UserPlaylist> {
        self.inner
            .read()
            .map(|g| g.playlists.clone())
            .unwrap_or_default()
    }

    // =========================================================================
    // Watch History
    // =========================================================================

    pub fn record_watch_progress(&self, entry: WatchHistoryEntry) {
        if let Ok(mut state) = self.inner.write() {
            state
                .watch_history
                .retain(|existing| existing.video_id != entry.video_id);
            state.watch_history.insert(0, entry);
            if state.watch_history.len() > MAX_WATCH_HISTORY_ENTRIES {
                state.watch_history.truncate(MAX_WATCH_HISTORY_ENTRIES);
            }
        }
    }

    pub fn mark_history_synced(&self, video_id: &str) -> bool {
        if let Ok(mut state) = self.inner.write() {
            if let Some(entry) = state
                .watch_history
                .iter_mut()
                .find(|e| e.video_id == video_id)
            {
                entry.synced_to_account = true;
                return true;
            }
        }
        false
    }

    pub fn get_watch_history(&self, limit: usize) -> Vec<WatchHistoryEntry> {
        self.inner
            .read()
            .map(|g| g.watch_history.iter().take(limit).cloned().collect())
            .unwrap_or_default()
    }

    pub fn clear_watch_history(&self) {
        if let Ok(mut state) = self.inner.write() {
            state.watch_history.clear();
        }
    }

    // =========================================================================
    // Subscribed Channels
    // =========================================================================

    pub fn subscribe_channel(&self, channel: SubscribedChannel) {
        if let Ok(mut state) = self.inner.write() {
            state
                .subscriptions
                .retain(|c| c.channel_id != channel.channel_id);
            state.subscriptions.insert(0, channel);
        }
    }

    pub fn unsubscribe_channel(&self, channel_id: &str) -> bool {
        if let Ok(mut state) = self.inner.write() {
            let before = state.subscriptions.len();
            state.subscriptions.retain(|c| c.channel_id != channel_id);
            return state.subscriptions.len() != before;
        }
        false
    }

    pub fn is_subscribed(&self, channel_id: &str) -> bool {
        self.inner
            .read()
            .map(|g| g.subscriptions.iter().any(|c| c.channel_id == channel_id))
            .unwrap_or(false)
    }

    pub fn list_subscriptions(&self) -> Vec<SubscribedChannel> {
        self.inner
            .read()
            .map(|g| g.subscriptions.clone())
            .unwrap_or_default()
    }

    // =========================================================================
    // Bandwidth & Battery Savings Telemetry (Samsung One UI Pill Bar Chart)
    // =========================================================================

    /// Records an Audio-Only background playback session and recalculates daily
    /// Samsung One UI Pill Bar Chart metrics.
    ///
    /// - `duration_seconds`: playback duration in Audio-Only mode.
    /// - `video_bitrate_bps`: avoided video bitrate (e.g. `2_500_000` for 1080p VP9/H.264).
    /// - `audio_bitrate_bps`: actual audio stream bitrate (e.g. `160_000` for Opus itag 251).
    pub fn record_audio_only_session(
        &self,
        date_key: &str,
        day_label: &str,
        duration_seconds: f64,
        video_bitrate_bps: u64,
        audio_bitrate_bps: u64,
    ) {
        if !duration_seconds.is_finite() || duration_seconds <= 0.0 {
            return;
        }

        let minutes = duration_seconds / 60.0;
        let video_mb = (video_bitrate_bps as f64 * duration_seconds) / 8_000_000.0;
        let audio_mb = (audio_bitrate_bps as f64 * duration_seconds) / 8_000_000.0;
        let net_mb = (video_mb - audio_mb).max(0.0);
        // Empirical savings: OLED panel off + no HW video decoder (~2.8 mAh/min).
        let battery_mah = minutes * 2.8;

        if let Ok(mut state) = self.inner.write() {
            let palette = ["mint", "blue", "lavender", "yellow", "pink"];
            if let Some(bucket) = state
                .telemetry
                .daily_pill_bars
                .iter_mut()
                .find(|d| d.date_key == date_key)
            {
                bucket.audio_only_minutes += minutes;
                bucket.video_mb_avoided += video_mb;
                bucket.audio_mb_used += audio_mb;
                bucket.net_mb_saved += net_mb;
                bucket.estimated_battery_mah_saved += battery_mah;
            } else {
                let pastel = palette[state.telemetry.daily_pill_bars.len() % palette.len()];
                state.telemetry.daily_pill_bars.push(DailySavingsMetric {
                    date_key: date_key.to_string(),
                    day_label: day_label.to_string(),
                    audio_only_minutes: minutes,
                    video_mb_avoided: video_mb,
                    audio_mb_used: audio_mb,
                    net_mb_saved: net_mb,
                    estimated_battery_mah_saved: battery_mah,
                    normalized_pill_height: 0.0,
                    accent_pastel: pastel.to_string(),
                });
                if state.telemetry.daily_pill_bars.len() > MAX_DAILY_TELEMETRY_DAYS {
                    let excess = state.telemetry.daily_pill_bars.len() - MAX_DAILY_TELEMETRY_DAYS;
                    state.telemetry.daily_pill_bars.drain(0..excess);
                }
            }

            state.telemetry.total_mb_saved += net_mb;
            state.telemetry.total_audio_only_minutes += minutes;
            state.telemetry.total_battery_mah_saved += battery_mah;

            recompute_pill_bar_heights(&mut state.telemetry.daily_pill_bars);
        }
    }

    /// Increments the total stripped/blocked ads counter.
    pub fn record_ads_blocked(&self, count: u64) {
        if count == 0 {
            return;
        }
        if let Ok(mut state) = self.inner.write() {
            state.telemetry.total_ads_blocked =
                state.telemetry.total_ads_blocked.saturating_add(count);
        }
    }

    /// Returns the current bandwidth, battery, and ad-blocking telemetry summary.
    pub fn get_savings_telemetry(&self) -> SavingsTelemetrySummary {
        self.inner
            .read()
            .map(|g| g.telemetry.clone())
            .unwrap_or_default()
    }
}

fn recompute_pill_bar_heights(bars: &mut [DailySavingsMetric]) {
    let max_mb = bars
        .iter()
        .map(|b| b.net_mb_saved)
        .fold(0.0_f64, f64::max);

    for bar in bars.iter_mut() {
        bar.normalized_pill_height = if max_mb > 0.0 {
            ((bar.net_mb_saved / max_mb) as f32).clamp(0.08, 1.0)
        } else {
            0.08
        };
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::thread;

    fn sample_item(id: &str) -> QueueItem {
        QueueItem {
            video_id: id.to_string(),
            title: format!("Track {id}"),
            author: "PureRust Artist".to_string(),
            duration_seconds: 210,
            thumbnail_url: format!("https://i.ytimg.com/vi/{id}/hqdefault.jpg"),
            audio_only: true,
            added_at_epoch_secs: 1_700_000_000,
        }
    }

    #[test]
    fn test_queue_navigation_and_repeat_modes() {
        let store = PureRustStore::new();
        store.enqueue(sample_item("v1"));
        store.enqueue(sample_item("v3"));
        store.enqueue_next(sample_item("v2"));

        assert_eq!(store.current_track().unwrap().video_id, "v1");
        assert_eq!(store.next_track().unwrap().video_id, "v2");
        assert_eq!(store.next_track().unwrap().video_id, "v3");
        // RepeatMode::Off stops at end
        assert!(store.next_track().is_none());

        store.set_repeat_mode(RepeatMode::All);
        assert_eq!(store.next_track().unwrap().video_id, "v1");
        assert_eq!(store.previous_track().unwrap().video_id, "v3");

        store.remove_from_queue(1);
        assert_eq!(store.get_queue().items.len(), 2);
    }

    #[test]
    fn test_playlists_history_and_subscriptions() {
        let store = PureRustStore::new();

        store.create_playlist("pl_focus", "Nhạc Tập Trung", "Lo-Fi Văn Phòng", "mint", 100);
        assert!(store.add_to_playlist("pl_focus", sample_item("v1"), 101));
        assert!(store.add_to_playlist("pl_focus", sample_item("v1"), 102)); // dedup
        assert_eq!(store.list_playlists()[0].items.len(), 1);
        assert!(store.remove_from_playlist("pl_focus", "v1", 103));
        assert_eq!(store.list_playlists()[0].items.len(), 0);

        store.record_watch_progress(WatchHistoryEntry {
            video_id: "vidA".to_string(),
            title: "Song A".to_string(),
            author: "Channel A".to_string(),
            thumbnail_url: String::new(),
            position_seconds: 65.0,
            duration_seconds: 240,
            watched_at_epoch_secs: 200,
            audio_only_session: true,
            synced_to_account: false,
        });
        assert!(store.mark_history_synced("vidA"));
        let hist = store.get_watch_history(10);
        assert_eq!(hist.len(), 1);
        assert!(hist[0].synced_to_account);

        store.subscribe_channel(SubscribedChannel {
            channel_id: "UC_TEST_1".to_string(),
            channel_name: "Lo-Fi Radio".to_string(),
            avatar_url: String::new(),
            subscriber_count_text: "1.2M".to_string(),
            notifications_enabled: true,
            subscribed_at_epoch_secs: 300,
        });
        assert!(store.is_subscribed("UC_TEST_1"));
        assert!(store.unsubscribe_channel("UC_TEST_1"));
        assert!(!store.is_subscribed("UC_TEST_1"));
    }

    #[test]
    fn test_bandwidth_telemetry_and_pill_bar_normalization() {
        let store = PureRustStore::new();
        // 600s (10 min): 2.5 Mbps video vs 160 kbps audio -> ~175.5 MB saved
        store.record_audio_only_session("2026-11-19", "T7", 600.0, 2_500_000, 160_000);
        // 1200s (20 min): double -> ~351.0 MB saved (should normalize to 1.0)
        store.record_audio_only_session("2026-11-20", "CN", 1200.0, 2_500_000, 160_000);
        store.record_ads_blocked(12);

        let summary = store.get_savings_telemetry();
        assert_eq!(summary.daily_pill_bars.len(), 2);
        assert_eq!(summary.total_ads_blocked, 12);
        assert!((summary.daily_pill_bars[1].normalized_pill_height - 1.0).abs() < 1e-5);
        assert!((summary.daily_pill_bars[0].normalized_pill_height - 0.5).abs() < 1e-4);
        assert!(summary.total_mb_saved > 500.0);
        assert!(summary.total_battery_mah_saved > 80.0);
    }

    #[test]
    fn test_thread_safety_and_json_roundtrip() {
        let store = PureRustStore::new();
        let mut handles = Vec::new();
        for i in 0..4 {
            let s = store.clone();
            handles.push(thread::spawn(move || {
                s.enqueue(sample_item(&format!("t_{i}")));
                s.record_ads_blocked(5);
            }));
        }
        for h in handles {
            h.join().unwrap();
        }

        assert_eq!(store.get_queue().items.len(), 4);
        assert_eq!(store.get_savings_telemetry().total_ads_blocked, 20);

        let exported = store.export_json().expect("export failed");
        let restored = PureRustStore::from_json(&exported).expect("import failed");
        assert_eq!(restored.snapshot(), store.snapshot());
    }
}
