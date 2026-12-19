package com.purerust.tube.player

import com.purerust.tube.data.ExtractedPlayerBundle
import com.purerust.tube.data.StreamTrack

internal class PlaybackRecovery {
    enum class Action { REPREPARE, REFRESH, STOP }

    private var attempts = 0
    private var lastFailureMs = 0L

    fun reset() {
        attempts = 0
    }

    fun next(positionMs: Long, refreshRequired: Boolean): Action {
        // A momentary STATE_READY at the same damaged range isn't a successful recovery.
        if (positionMs - lastFailureMs >= 30_000L) reset()
        lastFailureMs = positionMs
        if (attempts >= 2) return Action.STOP
        attempts++
        return if (attempts == 1 && !refreshRequired) Action.REPREPARE else Action.REFRESH
    }
}

internal fun ExtractedPlayerBundle.separateAudio(): StreamTrack? =
    bestAudioStream?.takeIf { it.isAudioOnly } ?: audioStreams.firstOrNull { it.isAudioOnly }

// MergingMediaSource has just one video track, so ExoPlayer cannot lower its bitrate itself.
internal fun ExtractedPlayerBundle.withLowerVideoBitrate(): ExtractedPlayerBundle {
    val current = bestVideoStream ?: return this
    if (isLive || current.isMuxed || separateAudio() == null) return this
    val lighter = videoStreams
        .filter {
            (it.height ?: 0) in 360..480 && it.bitrate > 0 && it.bitrate < current.bitrate &&
                it.codecs.contains("avc1", ignoreCase = true)
        }
        .minByOrNull { it.bitrate } ?: return this
    return copy(bestVideoStream = lighter)
}
