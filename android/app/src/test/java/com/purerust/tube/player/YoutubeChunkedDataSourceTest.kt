package com.purerust.tube.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.EOFException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.Mockito

class YoutubeChunkedDataSourceTest {
    private val uri = Mockito.mock(Uri::class.java).also {
        Mockito.`when`(it.toString()).thenReturn("https://cdn.googlevideo.com/videoplayback?mime=audio%2Fmp4")
    }
    private val spec = DataSpec.Builder().setUri(uri).build()
    private val bytes = ByteArray(12) { it.toByte() }

    private inner class FakeCdn(
        val total: String = bytes.size.toString(),
        val cutFirstAt: Int? = null,
        val onOpen: (Int) -> Unit = {},
        val onRead: (Int, Int) -> Unit = { _, _ -> },
    ) : DataSource {
        val positions = mutableListOf<Long>()
        var closes = 0
        var position = 0
        override fun open(dataSpec: DataSpec): Long {
            positions.add(dataSpec.position)
            position = dataSpec.position.toInt()
            onOpen(positions.size)
            return dataSpec.length
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            onRead(positions.size, position)
            if ((positions.size == 1 && position == cutFirstAt) || position == bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(4, length, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }
        override fun getResponseHeaders() = mapOf("content-range" to listOf("bytes $position-11/$total"))
        override fun getUri() = this@YoutubeChunkedDataSourceTest.uri
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun close() { closes++ }
    }

    private fun drain(cdn: FakeCdn): ByteArray {
        val source = YoutubeChunkedDataSource(cdn)
        try {
            source.open(spec)
            val output = ByteArray(bytes.size + 1)
            var offset = 0
            while (offset < output.size) {
                val n = source.read(output, offset, output.size - offset)
                if (n == C.RESULT_END_OF_INPUT) break
                offset += n
            }
            return output.copyOf(offset)
        } finally {
            source.close()
        }
    }

    @Test fun truncatedAudioResumesFromFirstMissingByte() {
        val cdn = FakeCdn(cutFirstAt = 4)
        assertArrayEquals(bytes, drain(cdn))
        assertEquals(listOf(0L, 4L), cdn.positions)
    }

    @Test fun repeatedTruncationFailsInsteadOfEndingPlayback() {
        val cdn = FakeCdn(total = "20")
        assertThrows(EOFException::class.java) { drain(cdn) }
        assertEquals(listOf(0L, 12L, 12L), cdn.positions)
    }

    @Test fun prewarmedPrefixAndInterruptedRangeAreJoinedExactlyOnce() {
        val cdn = FakeCdn(cutFirstAt = 8)
        PrewarmedStreamCache.put(uri.toString(), bytes.copyOf(4), bytes.size.toLong())
        try {
            assertArrayEquals(bytes, drain(cdn))
            assertEquals(listOf(4L, 8L), cdn.positions)
        } finally {
            PrewarmedStreamCache.remove(uri.toString())
        }
    }

    @Test fun shortFinalRangeWithUnknownTotalEndsNormally() {
        val cdn = FakeCdn(total = "*")
        assertArrayEquals(bytes, drain(cdn))
        assertEquals(listOf(0L), cdn.positions)
    }

    @Test fun confirmed416AtEndOfCachedPrefixIsNormal() {
        val cdn = FakeCdn(onOpen = {
            val headers = mapOf("Content-Range" to listOf("bytes */12"))
            throw HttpDataSource.InvalidResponseCodeException(416, null, null, headers, spec, byteArrayOf())
        })
        PrewarmedStreamCache.put(uri.toString(), bytes, C.LENGTH_UNSET.toLong())
        try {
            assertArrayEquals(bytes, drain(cdn))
            assertEquals(listOf(12L), cdn.positions)
        } finally {
            PrewarmedStreamCache.remove(uri.toString())
        }
    }

    @Test fun transientTimeoutResumesWithoutDuplicateBytes() {
        val cdn = FakeCdn(onRead = { attempt, position ->
            if (attempt == 1 && position == 4) throw SocketTimeoutException()
        })
        assertArrayEquals(bytes, drain(cdn))
        assertEquals(listOf(0L, 4L), cdn.positions)
    }

    @Test fun failedOpenIsClosedBeforeRetrying() {
        val cdn = FakeCdn(onOpen = { if (it == 1) throw SocketTimeoutException() })
        assertArrayEquals(bytes, drain(cdn))
        assertEquals(2, cdn.closes)
    }

    @Test fun cancellationDoesNotRetry() {
        val cdn = FakeCdn(onRead = { _, _ -> throw InterruptedIOException() })
        assertThrows(InterruptedIOException::class.java) { drain(cdn) }
        assertEquals(listOf(0L), cdn.positions)
    }

    @Test fun unexpected416IsAnError() {
        val cdn = FakeCdn(onOpen = {
            throw HttpDataSource.InvalidResponseCodeException(416, null, null, emptyMap(), spec, byteArrayOf())
        })
        assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) { drain(cdn) }
        assertEquals(listOf(0L), cdn.positions)
    }
}
