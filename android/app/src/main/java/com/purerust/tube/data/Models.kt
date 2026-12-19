package com.purerust.tube.data

/**
 * Shared immutable data models across the PureRust Tube Android engine,
 * Rust JNI bridge, Media3 playback services, and Samsung One UI Compose UI.
 */
data class StreamTrack(
    val itag: Int,
    val url: String,
    val mimeType: String,
    val codecs: String = "",
    val bitrate: Long = 0L,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val contentLength: Long? = null,
    val audioQuality: String? = null,
    val isAudioOnly: Boolean = false,
    val isMuxed: Boolean = false,
    val initRange: Pair<Long, Long>? = null,
    val indexRange: Pair<Long, Long>? = null,
    val approxDurationMs: Long? = null,
) {
    val bitrateKbps: Int
        get() = (bitrate / 1000L).toInt().coerceAtLeast(0)

    val codecShortName: String
        get() = when {
            codecs.contains("opus", ignoreCase = true) -> "Opus"
            codecs.contains("mp4a", ignoreCase = true) -> "AAC"
            codecs.contains("av01", ignoreCase = true) -> "AV1"
            codecs.contains("vp9", ignoreCase = true) || codecs.contains("vp09", ignoreCase = true) -> "VP9"
            codecs.contains("avc1", ignoreCase = true) -> "H.264"
            mimeType.contains("webm", ignoreCase = true) -> if (isAudioOnly) "Opus" else "VP9"
            else -> if (isAudioOnly) "Audio" else "MP4"
        }

    val qualityLabel: String
        get() = if (isAudioOnly) {
            "$codecShortName ${bitrateKbps.coerceAtLeast(128)}kbps"
        } else {
            val h = height ?: 720
            val fpsSuffix = if ((fps ?: 30) > 30) "${fps}" else ""
            "${h}p$fpsSuffix $codecShortName"
        }
}

data class PlaybackTracking(
    val playbackUrl: String? = null,
    val watchtimeUrl: String? = null,
    val atrUrl: String? = null,
)

data class ExtractedPlayerBundle(
    val videoId: String,
    val title: String,
    val author: String,
    val channelId: String = "",
    val durationSeconds: Long = 0L,
    val viewCount: Long = 0L,
    val thumbnailUrl: String = "",
    val isLive: Boolean = false,
    val muxedStreams: List<StreamTrack> = emptyList(),
    val videoStreams: List<StreamTrack> = emptyList(),
    val audioStreams: List<StreamTrack> = emptyList(),
    val bestAudioStream: StreamTrack? = null,
    val bestVideoStream: StreamTrack? = null,
    val dashManifestXml: String = "",
    val adsStrippedCount: Int = 0,
    val tracking: PlaybackTracking = PlaybackTracking(),
) {
    fun estimatedAudioOnlySavingsPercent(): Int {
        val audioBitrate = bestAudioStream?.bitrate ?: return 87
        val videoBitrate = bestVideoStream?.bitrate ?: return 87
        val total = videoBitrate + audioBitrate
        if (total <= 0L) return 87
        return (((videoBitrate.toDouble() / total.toDouble()) * 100.0).toInt()).coerceIn(60, 96)
    }

    fun hasAdaptiveDash(): Boolean =
        dashManifestXml.contains("<MPD") && (videoStreams.isNotEmpty() || audioStreams.isNotEmpty())
}

data class FeedItem(
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val channelAvatarUrl: String = "",
    val durationText: String = "0:00",
    val durationSeconds: Long = 0L,
    val viewsText: String = "",
    val publishedText: String = "",
    val thumbnailUrl: String = "",
    val categoryPastel: String = "blue", // "yellow", "pink", "blue", "mint", "lavender"
    val isMusic: Boolean = true,
    val adsBlockedEstimate: Int = 3,
)

data class YouTubeAccountSession(
    val sapisid: String = "",
    val hsid: String? = null,
    val ssid: String? = null,
    val sid: String? = null,
    val apisid: String? = null,
    val visitorInfo: String? = null,
    val loginInfo: String? = null,
    val rawCookieHeader: String = "",
    val authUserIndex: Int = 0,
    val isAuthenticated: Boolean = false,
    val accountLabel: String = "Chưa liên kết tài khoản",
    val accountEmail: String = "",
    val accountAvatarUrl: String = "",
    val watchHistorySyncEnabled: Boolean = true,
)

enum class PlaybackMode {
    VIDEO_HD,
    AUDIO_ONLY_BACKGROUND,
    FLOATING_POPUP,
    PIP_WINDOW,
}

data class PlayerUiState(
    val currentItem: FeedItem? = null,
    val currentBundle: ExtractedPlayerBundle? = null,
    val queue: List<FeedItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackMode: PlaybackMode = PlaybackMode.VIDEO_HD,
    val isAudioOnlyBackground: Boolean = false,
    val autoAudioOnlyOnScreenOff: Boolean = true,
    val wakeLockActive: Boolean = false,
    val activeItag: Int = 251,
    val activeCodecLabel: String = "Tự động (HD)",
    val adsBlockedTotal: Int = 0,
    val volume: Float = 0.85f,
    val playbackSpeed: Float = 1.0f,
    val captionsEnabled: Boolean = false,
    val sleepTimerRemainingSec: Int? = null,
    val selectedQuality: String = "Tự động",
    val equalizerPreset: String = "Phòng thu (Flat)",
    val watchHistorySyncedCount: Int = 0,
    val errorMessage: String? = null,
)

data class ShortVideoItem(
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val channelHandle: String,
    val likesText: String,
    val commentsText: String,
    val musicTitle: String,
    val thumbnailUrl: String,
    val categoryPastel: String = "pink",
)

data class ChannelInfo(
    val channelId: String,
    val name: String,
    val handle: String = "",
    val subscriberCountText: String = "",
    val videoCountText: String = "",
    val description: String = "",
    val avatarUrl: String = "",
    val bannerUrl: String = "",
    val videos: List<FeedItem> = emptyList(),
)

enum class LibraryPlaylistId(
    val key: String,
    val title: String,
    val subtitle: String,
    val pastelTag: String,
) {
    LIKED("liked", "Video đã thích", "Các video bạn đã nhấn Thích", "pink"),
    WATCH_LATER("watch_later", "Xem sau", "Video bạn đã lưu để xem lại", "blue"),
    FAVORITE_MUSIC("favorite_music", "Nhạc & MV yêu thích", "Tuyển chọn MV ca nhạc của bạn", "lavender"),
    FOCUS_MUSIC("focus_music", "Nhạc tập trung làm việc", "Lo-Fi, Piano, Acoustic nhẹ nhàng", "yellow"),
}

data class BandwidthSavingStat(
    val dayLabel: String,
    val savedMb: Float,
    val batterySavedPercent: Float,
    val audioMinutes: Int = 0,
    val pastelKey: String = "mint",
)

data class InnerTubeRequestSpec(
    val url: String,
    val method: String = "POST",
    val headers: Map<String, String> = emptyMap(),
    val bodyJson: String = "{}",
)

data class RustEngineStatus(
    val nativeLoaded: Boolean,
    val engineVersion: String,
    val sapisidHashSample: String,
    val cipherTestPassed: Boolean,
    val dashMpdLength: Int,
    val capabilities: List<String> = emptyList(),
)
