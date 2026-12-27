package com.purerust.tube.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.LinkedHashMap

/**
 * Lightweight in-memory head-byte cache for pre-warmed Shorts / Up-Next streams.
 * Serving the first ~384 KB directly from RAM eliminates cold-start network latency when swiping Shorts.
 */
object PrewarmedStreamCache {
    data class Entry(
        val bytes: ByteArray,
        val totalLength: Long,
        val cachedAtMs: Long = System.currentTimeMillis(),
    )

    private const val MAX_ENTRIES = 10
    private const val TTL_MS = 10L * 60L * 1000L // 10 minutes
    const val PREWARM_BYTES = 393_216L // 384 KB

    private val map = object : LinkedHashMap<String, Entry>(MAX_ENTRIES + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(url: String): Entry? {
        val entry = map[url] ?: return null
        if (System.currentTimeMillis() - entry.cachedAtMs > TTL_MS) {
            map.remove(url)
            return null
        }
        return entry
    }

    @Synchronized
    fun contains(url: String): Boolean = get(url) != null

    @Synchronized
    fun put(url: String, bytes: ByteArray, totalLength: Long) {
        if (bytes.isEmpty()) return
        map[url] = Entry(bytes = bytes, totalLength = totalLength)
    }

    @Synchronized
    fun remove(url: String) {
        map.remove(url)
    }
}

/**
 * Chunked HTTP Range [DataSource] wrapper for YouTube `googlevideo.com` progressive/adaptive streams.
 *
 * YouTube's CDN heavily throttles single open-ended HTTP GET requests (often down to ~50-150 KB/s).
 * Splitting open-ended reads into bounded HTTP Range chunks (`Range: bytes=start-end`)
 * bypasses CDN progressive throttling and speeds up video buffering by 5x-10x while reusing
 * OkHttp keep-alive/HTTP2 connections.
 *
 * Also serves pre-warmed initial bytes from [PrewarmedStreamCache] in 0ms for instant Shorts startup.
 */
@OptIn(UnstableApi::class)
class YoutubeChunkedDataSource(
    private val upstream: DataSource,
    private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            YoutubeChunkedDataSource(upstreamFactory.createDataSource(), chunkSizeBytes)
    }

    private var originalSpec: DataSpec? = null
    private var chunkingEnabled: Boolean = false
    private var isAudioStream: Boolean = false
    private var nextChunkPosition: Long = 0L
    private var remainingInChunk: Long = 0L
    private var knownTotalLength: Long = C.LENGTH_UNSET.toLong()
    private var endOfStream: Boolean = false
    private var isOpen: Boolean = false
    private var isFirstChunk: Boolean = true

    // In-memory pre-warmed prefix state
    private var cachedEntry: PrewarmedStreamCache.Entry? = null
    private var cachedReadOffset: Int = 0
    private var cachedBytesRemaining: Int = 0

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        originalSpec = dataSpec
        endOfStream = false
        isFirstChunk = true
        knownTotalLength = C.LENGTH_UNSET.toLong()
        cachedEntry = null
        cachedReadOffset = 0
        cachedBytesRemaining = 0
        val uriStr = dataSpec.uri.toString()
        isAudioStream = uriStr.contains("mime=audio", ignoreCase = true)

        // Fast path: serve initial bytes from PrewarmedStreamCache if available for this position
        val prewarmed = PrewarmedStreamCache.get(uriStr)
        if (prewarmed != null && dataSpec.position >= 0L && dataSpec.position < prewarmed.bytes.size.toLong()) {
            val posInt = dataSpec.position.toInt()
            val availInCache = prewarmed.bytes.size - posInt
            val requestedLen = dataSpec.length
            val serveFromCache = if (requestedLen != C.LENGTH_UNSET.toLong()) {
                minOf(availInCache.toLong(), requestedLen).toInt()
            } else {
                availInCache
            }
            if (serveFromCache > 0) {
                cachedEntry = prewarmed
                cachedReadOffset = posInt
                cachedBytesRemaining = serveFromCache
                nextChunkPosition = dataSpec.position + serveFromCache
                knownTotalLength = prewarmed.totalLength
                chunkingEnabled = dataSpec.length == C.LENGTH_UNSET.toLong() &&
                    uriStr.contains("googlevideo.com", ignoreCase = true) &&
                    uriStr.contains("videoplayback", ignoreCase = true) &&
                    !uriStr.contains(".m3u8", ignoreCase = true) &&
                    !uriStr.contains("range=", ignoreCase = true)
                return when {
                    requestedLen != C.LENGTH_UNSET.toLong() -> {
                        if (prewarmed.totalLength != C.LENGTH_UNSET.toLong()) {
                            minOf(requestedLen, (prewarmed.totalLength - dataSpec.position).coerceAtLeast(0L))
                        } else {
                            requestedLen
                        }
                    }
                    prewarmed.totalLength != C.LENGTH_UNSET.toLong() && prewarmed.totalLength >= dataSpec.position ->
                        prewarmed.totalLength - dataSpec.position
                    else -> C.LENGTH_UNSET.toLong()
                }
            }
        }

        // Only chunk open-ended googlevideo.com /videoplayback requests (not HLS .m3u8 or already-ranged URLs)
        chunkingEnabled = dataSpec.length == C.LENGTH_UNSET.toLong() &&
            uriStr.contains("googlevideo.com", ignoreCase = true) &&
            uriStr.contains("videoplayback", ignoreCase = true) &&
            !uriStr.contains(".m3u8", ignoreCase = true) &&
            !uriStr.contains("range=", ignoreCase = true)

        if (!chunkingEnabled) {
            isOpen = true
            return upstream.open(dataSpec)
        }

        nextChunkPosition = dataSpec.position
        if (!openNextChunk()) {
            endOfStream = true
            return 0L
        }

        return if (knownTotalLength >= dataSpec.position) {
            knownTotalLength - dataSpec.position
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0

        // 1. Drain any pre-warmed bytes from RAM first (0ms latency)
        val entry = cachedEntry
        if (entry != null && cachedBytesRemaining > 0) {
            val toCopy = minOf(length, cachedBytesRemaining)
            System.arraycopy(entry.bytes, cachedReadOffset, buffer, offset, toCopy)
            cachedReadOffset += toCopy
            cachedBytesRemaining -= toCopy
            if (cachedBytesRemaining == 0) {
                cachedEntry = null
                // If the original request was bounded and fully satisfied by cache, we're done
                val orig = originalSpec
                if (orig != null && orig.length != C.LENGTH_UNSET.toLong() &&
                    nextChunkPosition >= orig.position + orig.length
                ) {
                    endOfStream = true
                } else if (entry.totalLength != C.LENGTH_UNSET.toLong() &&
                    nextChunkPosition >= entry.totalLength
                ) {
                    endOfStream = true
                }
            }
            return toCopy
        }

        if (endOfStream) return C.RESULT_END_OF_INPUT

        // 2. If we finished draining cache and haven't opened upstream yet, open upstream at nextChunkPosition
        if (!isOpen) {
            val orig = originalSpec ?: return C.RESULT_END_OF_INPUT
            if (!chunkingEnabled) {
                val remainingReq = if (orig.length != C.LENGTH_UNSET.toLong()) {
                    (orig.position + orig.length - nextChunkPosition).coerceAtLeast(0L)
                } else {
                    C.LENGTH_UNSET.toLong()
                }
                if (remainingReq == 0L) {
                    endOfStream = true
                    return C.RESULT_END_OF_INPUT
                }
                val contSpec = orig.buildUpon()
                    .setPosition(nextChunkPosition)
                    .setLength(remainingReq)
                    .build()
                isOpen = true
                upstream.open(contSpec)
            } else if (!openNextChunk()) {
                endOfStream = true
                return C.RESULT_END_OF_INPUT
            }
        }

        if (!chunkingEnabled) {
            return upstream.read(buffer, offset, length)
        }

        var readRetries = 0
        while (true) {
            val bytesRead = try {
                val count = upstream.read(buffer, offset, length)
                // A clean socket close can still truncate a range. Retry from the first missing byte.
                if (count == C.RESULT_END_OF_INPUT && remainingInChunk > 0 && nextChunkPosition < knownTotalLength) {
                    throw EOFException("Stream interrupted at byte $nextChunkPosition of $knownTotalLength")
                }
                count
            } catch (e: IOException) {
                if (isCancellationOrFatalHttp(e) || readRetries >= MAX_CHUNK_RETRIES) {
                    throw e
                }
                // Transparently recover from idle HTTP/2 RST_STREAM / TCP reset / SocketTimeout mid-chunk
                readRetries += 1
                if (!openNextChunk()) {
                    endOfStream = true
                    return C.RESULT_END_OF_INPUT
                }
                continue
            }

            if (bytesRead != C.RESULT_END_OF_INPUT) {
                nextChunkPosition += bytesRead
                if (remainingInChunk > 0L) {
                    remainingInChunk -= bytesRead
                }
                return bytesRead
            }

            // Without a document size a short final range is normal.
            if (remainingInChunk > 0L || !openNextChunk()) {
                endOfStream = true
                return C.RESULT_END_OF_INPUT
            }
        }
    }

    override fun getUri(): Uri? = upstream.uri ?: originalSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        originalSpec = null
        chunkingEnabled = false
        isAudioStream = false
        endOfStream = false
        remainingInChunk = 0L
        knownTotalLength = C.LENGTH_UNSET.toLong()
        isFirstChunk = true
        cachedEntry = null
        cachedReadOffset = 0
        cachedBytesRemaining = 0
        if (isOpen) {
            isOpen = false
            upstream.close()
        }
    }

    private fun closeUpstreamQuietly() {
        if (isOpen) {
            isOpen = false
            runCatching { upstream.close() }
        }
    }

    private fun isCancellationOrFatalHttp(e: IOException): Boolean {
        if (Thread.currentThread().isInterrupted) return true
        if (e is InterruptedIOException && e !is SocketTimeoutException) return true
        if (e is HttpDataSource.InvalidResponseCodeException) {
            val code = e.responseCode
            // Only retry transient HTTP status codes (408 timeout, 429 rate-limit, 5xx CDN hiccup)
            return code != 408 && code != 429 && code !in 500..599
        }
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is InterruptedException) return true
            if (cause is InterruptedIOException && cause !is SocketTimeoutException) return true
            val msg = cause.message
            if (msg != null && msg.equals("Canceled", ignoreCase = true)) return true
            cause = cause.cause
        }
        return false
    }

    @Throws(IOException::class)
    private fun openNextChunk(): Boolean {
        closeUpstreamQuietly()
        val base = originalSpec ?: return false
        if (knownTotalLength != C.LENGTH_UNSET.toLong() && nextChunkPosition >= knownTotalLength) {
            return false
        }

        val targetChunkSize = when {
            isFirstChunk -> FIRST_CHUNK_SIZE_BYTES
            isAudioStream -> minOf(chunkSizeBytes, AUDIO_CHUNK_SIZE_BYTES)
            else -> chunkSizeBytes
        }
        isFirstChunk = false
        val reqChunkSize = if (knownTotalLength != C.LENGTH_UNSET.toLong()) {
            minOf(targetChunkSize, (knownTotalLength - nextChunkPosition).coerceAtLeast(1L))
        } else {
            targetChunkSize
        }

        val chunkSpec = base.buildUpon()
            .setPosition(nextChunkPosition)
            .setLength(reqChunkSize)
            .build()

        var attempt = 0
        while (true) {
            try {
                // DataSource requires close() even when open() fails.
                isOpen = true
                val openedLength = upstream.open(chunkSpec)
                if (knownTotalLength == C.LENGTH_UNSET.toLong()) {
                    knownTotalLength = parseTotalLengthFromContentRange(upstream.responseHeaders)
                }
                if (openedLength == 0L && nextChunkPosition < knownTotalLength) {
                    throw EOFException("Empty range at byte $nextChunkPosition of $knownTotalLength")
                }
                remainingInChunk = if (openedLength != C.LENGTH_UNSET.toLong()) openedLength else reqChunkSize
                return openedLength != 0L
            } catch (e: IOException) {
                closeUpstreamQuietly()
                android.util.Log.w("YtChunk", "chunk fail pos=$nextChunkPosition size=$reqChunkSize total=$knownTotalLength attempt=$attempt err=$e params=${base.uri.query.orEmpty().split('&').joinToString("&") { p -> val k = p.substringBefore('='); if (k in setOf("c","cver","pot","n","sabr","ratebypass","range","alr","txp","sparams","mime","itag")) p.take(40) else k }}")
                // A 416 is EOF only if the requested offset equals the document size.
                if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode == 416 &&
                    knownTotalLength == C.LENGTH_UNSET.toLong() &&
                    parseTotalLengthFromContentRange(e.headerFields) == nextChunkPosition
                ) return false
                if (isCancellationOrFatalHttp(e) || attempt >= MAX_CHUNK_RETRIES) {
                    throw e
                }
                attempt++
                try {
                    Thread.sleep(RETRY_BACKOFF_MS * attempt)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw e
                }
            }
        }
    }

    private fun parseTotalLengthFromContentRange(headers: Map<String, List<String>>): Long {
        val value = headers.entries
            .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value
            ?.firstOrNull()
            ?: return C.LENGTH_UNSET.toLong()
        val slashIdx = value.lastIndexOf('/')
        if (slashIdx < 0 || slashIdx >= value.lastIndex) return C.LENGTH_UNSET.toLong()
        return value.substring(slashIdx + 1).trim().toLongOrNull() ?: C.LENGTH_UNSET.toLong()
    }

    companion object {
        private const val FIRST_CHUNK_SIZE_BYTES = 524_288L // 512 KB initial chunk for instant first-frame startup
        private const val AUDIO_CHUNK_SIZE_BYTES = 1_048_576L // 1 MB audio chunks (~64s of AAC audio per request on TV box)
        private const val DEFAULT_CHUNK_SIZE_BYTES = 3_145_728L // 3 MB video chunks: fewer HTTP round-trips on AC-powered TV box, well under YouTube's ~10 MB throttle threshold
        private const val MAX_CHUNK_RETRIES = 2
        private const val RETRY_BACKOFF_MS = 150L
    }
}
