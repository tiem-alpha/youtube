package com.purerust.tube.player

import com.purerust.tube.data.ExtractedPlayerBundle
import com.purerust.tube.data.StreamTrack
import com.purerust.tube.player.PlaybackRecovery.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaybackRecoveryTest {
    private val audio = StreamTrack(140, "audio", "audio/mp4", isAudioOnly = true)
    private val hd = StreamTrack(136, "hd", "video/mp4", "avc1", bitrate = 1_500_000, height = 720)
    private val sd = hd.copy(itag = 134, url = "sd", height = 360, bitrate = 400_000)
    private val bundle = ExtractedPlayerBundle(
        videoId = "id", title = "title", author = "author",
        videoStreams = listOf(hd, sd), audioStreams = listOf(audio),
        bestVideoStream = hd, bestAudioStream = audio,
    )

    @Test fun repeatedErrorsAtTheSamePositionStopAfterTwoAttempts() {
        val recovery = PlaybackRecovery()
        assertEquals(Action.REPREPARE, recovery.next(5_000, false))
        assertEquals(Action.REFRESH, recovery.next(5_100, false))
        assertEquals(Action.STOP, recovery.next(5_100, false))
        assertEquals(Action.REPREPARE, recovery.next(40_000, false))
    }

    @Test fun expiredUrlGoesDirectlyToRefreshAndNewItemResetsBudget() {
        val recovery = PlaybackRecovery()
        assertEquals(Action.REFRESH, recovery.next(10_000, true))
        recovery.reset()
        assertEquals(Action.REPREPARE, recovery.next(0, false))
    }

    @Test fun backgroundCanStartWithoutOpeningVideo() {
        assertSame(audio, bundle.separateAudio())
        val muxed = hd.copy(isMuxed = true)
        val hls = bundle.copy(audioStreams = emptyList(), bestAudioStream = muxed, bestVideoStream = muxed)
        assertNull(hls.separateAudio())
        assertSame(hls, hls.withLowerVideoBitrate())
    }

    @Test fun lowerBitrateKeepsOriginalAudioAndCachedQuality() {
        val fallback = bundle.withLowerVideoBitrate()
        assertSame(sd, fallback.bestVideoStream)
        assertSame(audio, fallback.bestAudioStream)
        assertSame(hd, bundle.bestVideoStream)
        assertSame(fallback, fallback.withLowerVideoBitrate())
    }
}
