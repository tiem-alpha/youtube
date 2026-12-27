package com.purerust.tubetv

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.purerust.tube.auth.AccountSessionManager
import com.purerust.tube.data.ExtractedPlayerBundle
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.InnerTubeRepository
import com.purerust.tube.player.YoutubeChunkedDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TvPlayerUiState(
    val currentItem: FeedItem? = null,
    val queue: List<FeedItem> = emptyList(),
    val currentIndex: Int = 0,
    val relatedVideos: List<FeedItem> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val selectedQuality: String = "Auto",
    val errorMessage: String? = null
)

/**
 * Foreground-ONLY ExoPlayer controller for Android TV.
 * Zero background service, zero wake locks, zero notifications.
 * Immediately pauses on background and releases cleanly on destroy.
 */
@OptIn(UnstableApi::class)
class TvPlayerController(
    context: Context,
    private val repository: InnerTubeRepository,
    private val accountSessionManager: AccountSessionManager
) {
    companion object {
        private const val TAG = "TvPlayerController"
        val QUALITY_OPTIONS = listOf("Auto", "1080p", "720p", "480p", "360p")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loadJob: Job? = null
    private var relatedJob: Job? = null
    private var tickerJob: Job? = null
    private var currentBundle: ExtractedPlayerBundle? = null
    private var autoRecoverCount = 0
    private var refreshJob: Job? = null

    /** Proactively refresh stream URLs shortly before real CDN expiry (typically ~6h), never forcing premature mid-video reloads. */
    private fun scheduleProactiveRefresh(item: FeedItem, bundle: ExtractedPlayerBundle) {
        refreshJob?.cancel()
        val url = bundle.bestVideoStream?.url ?: bundle.muxedStreams.firstOrNull()?.url ?: return
        val expireSec = Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
        val untilExpireMs = expireSec?.let { it * 1000L - System.currentTimeMillis() - 15 * 60_000L }
        val delayMs = (untilExpireMs ?: (4L * 60L * 60_000L)).coerceIn(5 * 60_000L, 5L * 60L * 60_000L)
        refreshJob = scope.launch {
            kotlinx.coroutines.delay(delayMs)
            // Wait until actually playing with a healthy buffer ahead
            while (_state.value.currentItem?.videoId == item.videoId) {
                val ahead = exoPlayer.bufferedPosition - exoPlayer.currentPosition
                if (exoPlayer.isPlaying && ahead > 20_000L) break
                kotlinx.coroutines.delay(5_000L)
            }
            if (_state.value.currentItem?.videoId != item.videoId) return@launch
            repository.invalidatePlayerBundle(item.videoId)
            val fresh = repository.fetchPlayerBundle(
                videoId = item.videoId,
                session = accountSessionManager.currentSession,
                fallbackItem = item
            ).getOrNull() ?: return@launch
            if (_state.value.currentItem?.videoId != item.videoId) return@launch
            currentBundle = fresh
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            prepareSource(fresh, _state.value.selectedQuality, startPosMs = pos)
            exoPlayer.playWhenReady = wasPlaying
            scheduleProactiveRefresh(item, fresh)
        }
    }

    private val _state = MutableStateFlow(TvPlayerUiState())
    val state: StateFlow<TvPlayerUiState> = _state.asStateFlow()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setLoadControl(
            DefaultLoadControl.Builder()
                // TV Box plugged into wall power: wide 60s-150s buffer + 15s back-buffer, fast 1.5s start, 96MB cap (safe with largeHeap=512MB)
                .setBufferDurationsMs(60_000, 150_000, 1_500, 3_000)
                .setBackBuffer(15_000, true)
                .setTargetBufferBytes(96 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        // Keep CPU + Wi-Fi awake at full throughput while actively playing on Android TV box (released automatically on pause/stop)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) { startTicker(); autoRecoverCount = 0 } else stopTicker()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                val dur = exoPlayer.duration.takeIf { it > 0 } ?: _state.value.durationMs
                _state.update { it.copy(isBuffering = buffering, durationMs = dur) }
                if (playbackState == Player.STATE_ENDED) {
                    playNext()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "ExoPlayer error: ${error.errorCodeName}", error)
                val isHttpOrNet = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                val item = _state.value.currentItem
                if (isHttpOrNet && item != null && autoRecoverCount < 3) {
                    // Stream URL likely expired (403) -> re-extract and resume at same position
                    autoRecoverCount++
                    repository.reportBadStream(item.videoId, currentBundle?.let { it.bestAudioStream?.url ?: it.bestVideoStream?.url ?: it.muxedStreams.firstOrNull()?.url })
                    val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    _state.update { it.copy(isBuffering = true, errorMessage = null) }
                    loadJob?.cancel()
                    loadJob = scope.launch {
                        val bundle = repository.fetchPlayerBundle(
                            videoId = item.videoId,
                            session = accountSessionManager.currentSession,
                            fallbackItem = item
                        ).getOrNull()
                        if (bundle == null) {
                            _state.update {
                                it.copy(isBuffering = false, errorMessage = "Không lấy được luồng phát. Bấm OK để thử lại.")
                            }
                            return@launch
                        }
                        currentBundle = bundle
                        prepareSource(bundle, _state.value.selectedQuality, startPosMs = resumePos)
                        scheduleProactiveRefresh(item, bundle)
                    }
                    return
                }
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "Không phát được video (${error.errorCodeName}). Bấm OK để thử lại."
                    )
                }
            }
        })
    }

    fun playVideo(item: FeedItem, queue: List<FeedItem> = emptyList()) {
        autoRecoverCount = 0
        loadJob?.cancel()
        relatedJob?.cancel()
        val effectiveQueue = if (queue.any { it.videoId == item.videoId }) queue else listOf(item) + queue
        val idx = effectiveQueue.indexOfFirst { it.videoId == item.videoId }.coerceAtLeast(0)

        repository.recordPlayedItem(item)
        _state.update {
            it.copy(
                currentItem = item,
                queue = effectiveQueue,
                currentIndex = idx,
                relatedVideos = emptyList(),
                isBuffering = true,
                isPlaying = false,
                positionMs = 0L,
                durationMs = item.durationSeconds * 1000L,
                errorMessage = null
            )
        }

        exoPlayer.stop()
        exoPlayer.clearMediaItems()

        loadJob = scope.launch {
            val session = accountSessionManager.currentSession
            val bundle = repository.fetchPlayerBundle(
                videoId = item.videoId,
                session = session,
                fallbackItem = item
            ).getOrNull()
            if (bundle == null) {
                _state.update {
                    it.copy(
                        isBuffering = false,
                        errorMessage = "Không lấy được luồng phát. Bấm OK để thử lại."
                    )
                }
                return@launch
            }
            currentBundle = bundle
            prepareSource(bundle, _state.value.selectedQuality, startPosMs = 0L)
            scheduleProactiveRefresh(item, bundle)
        }

        relatedJob = scope.launch {
            val related = repository.fetchRelatedVideosForWatching(
                currentItem = item,
                session = accountSessionManager.currentSession
            )
            if (_state.value.currentItem?.videoId == item.videoId) {
                _state.update { it.copy(relatedVideos = related) }
            }
        }
    }

    fun retry() {
        val item = _state.value.currentItem ?: return
        playVideo(item, _state.value.queue)
    }

    fun togglePlayPause() {
        if (_state.value.errorMessage != null) {
            retry()
            return
        }
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        val dur = exoPlayer.duration.takeIf { it > 0 } ?: _state.value.durationMs
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, dur.coerceAtLeast(0L))
        exoPlayer.seekTo(target)
        _state.update { it.copy(positionMs = target) }
    }

    fun playNext() {
        val st = _state.value
        val nextFromRelated = st.relatedVideos.firstOrNull { it.videoId != st.currentItem?.videoId }
        if (st.currentIndex + 1 < st.queue.size) {
            playVideo(st.queue[st.currentIndex + 1], st.queue)
        } else if (nextFromRelated != null) {
            playVideo(nextFromRelated, st.relatedVideos)
        }
    }

    fun playPrevious() {
        if (exoPlayer.currentPosition > 5_000L) {
            exoPlayer.seekTo(0L)
            _state.update { it.copy(positionMs = 0L) }
            return
        }
        val st = _state.value
        if (st.currentIndex > 0 && st.queue.isNotEmpty()) {
            playVideo(st.queue[st.currentIndex - 1], st.queue)
        }
    }

    fun cycleQuality() {
        val cur = _state.value.selectedQuality
        val next = QUALITY_OPTIONS[(QUALITY_OPTIONS.indexOf(cur) + 1) % QUALITY_OPTIONS.size]
        setQuality(next)
    }

    fun setQuality(quality: String) {
        _state.update { it.copy(selectedQuality = quality) }
        val bundle = currentBundle ?: return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        prepareSource(bundle, quality, startPosMs = pos)
    }

    fun stopPlayback() {
        loadJob?.cancel()
        relatedJob?.cancel()
        refreshJob?.cancel()
        stopTicker()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        currentBundle = null
        _state.update {
            it.copy(
                currentItem = null,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                errorMessage = null
            )
        }
    }

    /** Called in Activity.onStop() — strictly NO background playback. */
    fun pauseForBackground() {
        stopTicker()
        exoPlayer.pause()
        _state.update { it.copy(isPlaying = false) }
    }

    fun release() {
        stopPlayback()
        exoPlayer.release()
        scope.cancel()
    }

    private fun prepareSource(bundle: ExtractedPlayerBundle, quality: String, startPosMs: Long) {
        val sampleUrl = bundle.bestVideoStream?.url
            ?: bundle.muxedStreams.firstOrNull()?.url
            ?: bundle.bestAudioStream?.url
            ?: ""
        val httpFactory = buildHttpDataSourceFactory(sampleUrl)
        val source = buildMediaSource(bundle, quality, httpFactory) ?: run {
            _state.update {
                it.copy(isBuffering = false, errorMessage = "Video không có luồng phát khả dụng.")
            }
            return
        }
        exoPlayer.setMediaSource(source, startPosMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    private fun buildHttpDataSourceFactory(sampleUrl: String): DataSource.Factory {
        val ua = InnerTubeRepository.userAgentForStreamUrl(sampleUrl)
        val headers = hashMapOf(
            "Accept" to "*/*",
            "Accept-Language" to "vi-VN,vi;q=0.9,en;q=0.8"
        )
        val okHttpFactory = OkHttpDataSource.Factory(repository.streamingOkHttpClient)
            .setUserAgent(ua)
            .setDefaultRequestProperties(headers)
        return YoutubeChunkedDataSource.Factory(okHttpFactory)
    }

    private fun buildMediaSource(
        bundle: ExtractedPlayerBundle,
        quality: String,
        httpFactory: DataSource.Factory
    ): MediaSource? {
        val maxHeight = when (quality) {
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            "360p" -> 360
            else -> 1080 // Cap Auto at 1080p for smooth 100% hardware-decoded playback on RK3328 TV box
        }

        // Prefer hardware-accelerated codecs on Android TV Box (H.264 avc1 first, then VP9; avoid software AV1!)
        val eligibleVideos = bundle.videoStreams.filter { (it.height ?: 0) in 1..maxHeight }
        val hwH264 = eligibleVideos.filter {
            it.mimeType.contains("mp4", ignoreCase = true) && it.codecs.contains("avc1", ignoreCase = true)
        }
        val hwVp9 = eligibleVideos.filter {
            it.codecs.contains("vp09", ignoreCase = true) || it.codecs.contains("vp9", ignoreCase = true)
        }
        val preferredPool = when {
            hwH264.isNotEmpty() -> hwH264
            hwVp9.isNotEmpty() -> hwVp9
            else -> eligibleVideos
        }
        val chosenVideo = preferredPool
            .maxByOrNull { ((it.height ?: 0) * 10_000L) + (it.bitrate / 1000L) }
            ?: bundle.bestVideoStream
        val bestAudio = bundle.audioStreams
            .filter { it.mimeType.contains("mp4", ignoreCase = true) }
            .maxByOrNull { it.bitrate }
            ?: bundle.bestAudioStream

        if (chosenVideo != null && bestAudio != null && chosenVideo.url != bestAudio.url) {
            val videoSource = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(chosenVideo.url)))
            val audioSource = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(bestAudio.url)))
            return MergingMediaSource(videoSource, audioSource)
        }

        val hlsTrack = bundle.muxedStreams.firstOrNull {
            it.mimeType.contains("mpegURL", ignoreCase = true) || it.url.contains(".m3u8")
        }
        if (hlsTrack != null) {
            val hlsItem = MediaItem.Builder()
                .setUri(Uri.parse(hlsTrack.url))
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
            return HlsMediaSource.Factory(httpFactory).createMediaSource(hlsItem)
        }

        val fallbackUrl = bundle.muxedStreams.firstOrNull()?.url
            ?: chosenVideo?.url
            ?: bestAudio?.url
            ?: return null
        return ProgressiveMediaSource.Factory(httpFactory)
            .createMediaSource(MediaItem.fromUri(Uri.parse(fallbackUrl)))
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.takeIf { it > 0 } ?: _state.value.durationMs
                _state.update { it.copy(positionMs = pos, durationMs = dur) }
                delay(500L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }
}
