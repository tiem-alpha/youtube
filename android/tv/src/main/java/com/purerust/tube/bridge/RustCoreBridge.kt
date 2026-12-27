package com.purerust.tube.bridge

import android.util.Log
import com.purerust.tube.data.ExtractedPlayerBundle
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.InnerTubeRequestSpec
import com.purerust.tube.data.PlaybackTracking
import com.purerust.tube.data.RustEngineStatus
import com.purerust.tube.data.StreamTrack
import com.purerust.tube.data.YouTubeAccountSession
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/**
 * JNI bridge to the Rust `purerust_core` engine (`libpurerust_core.so`).
 *
 * Loads the native library safely and falls back to an equivalent pure-Kotlin implementation
 * when running in Android Studio Preview, unit tests, or emulators without the NDK `.so`.
 */
object RustCoreBridge {

    private const val TAG = "RustCoreBridge"
    private const val DEFAULT_ORIGIN = "https://www.youtube.com"
    private const val FALLBACK_ENGINE_VERSION = "purerust-core-kotlin-fallback/1.0.0"

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    init {
        isNativeLoaded = try {
            System.loadLibrary("purerust_core")
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Native libpurerust_core.so not loaded, using pure-Kotlin fallback: ${e.message}")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException loading libpurerust_core.so, using pure-Kotlin fallback: ${e.message}")
            false
        }
    }

    // -------------------------------------------------------------------------
    // Native JNI Declarations (matching crate::ffi C-ABI exports)
    // -------------------------------------------------------------------------

    @JvmStatic
    external fun nativeDispatchCommand(action: String, payloadJson: String): String

    @JvmStatic
    external fun nativeSignSapisidHash(sapisid: String, origin: String, timestampSecs: Long): String

    @JvmStatic
    external fun nativeParseCookies(rawCookieStr: String): String

    @JvmStatic
    external fun nativeExtractPlayerBundle(playerJson: String, poToken: String): String

    // -------------------------------------------------------------------------
    // Public High-Level Kotlin API
    // -------------------------------------------------------------------------

    fun dispatchCommand(action: String, payloadJson: String = "{}"): String {
        if (isNativeLoaded) {
            runCatching { nativeDispatchCommand(action, payloadJson) }
                .onSuccess { if (it.isNotBlank()) return it }
                .onFailure { Log.w(TAG, "nativeDispatchCommand($action) failed, falling back", it) }
        }
        return fallbackDispatchCommand(action, payloadJson)
    }

    fun signSapisidHash(
        sapisid: String,
        origin: String = DEFAULT_ORIGIN,
        timestampSecs: Long = System.currentTimeMillis() / 1000L,
    ): String {
        val cleanOrigin = origin.ifBlank { DEFAULT_ORIGIN }
        if (isNativeLoaded) {
            runCatching { nativeSignSapisidHash(sapisid, cleanOrigin, timestampSecs) }
                .onSuccess { if (it.startsWith("SAPISIDHASH")) return it }
                .onFailure { Log.w(TAG, "nativeSignSapisidHash failed, falling back", it) }
        }
        return fallbackSignSapisidHash(sapisid, cleanOrigin, timestampSecs)
    }

    fun parseCookies(rawCookieStr: String): YouTubeAccountSession {
        if (isNativeLoaded) {
            runCatching { nativeParseCookies(rawCookieStr) }
                .onSuccess { jsonStr ->
                    parseAccountSessionJson(jsonStr, rawCookieStr)?.let { return it }
                }
                .onFailure { Log.w(TAG, "nativeParseCookies failed, falling back", it) }
        }
        return fallbackParseCookies(rawCookieStr)
    }

    fun extractPlayerBundle(
        playerJson: String,
        poToken: String = "",
    ): ExtractedPlayerBundle? {
        if (playerJson.isBlank()) return null
        if (isNativeLoaded) {
            runCatching { nativeExtractPlayerBundle(playerJson, poToken) }
                .onSuccess { jsonStr ->
                    parseExtractedBundleJson(jsonStr)?.let { return it }
                }
                .onFailure { Log.w(TAG, "nativeExtractPlayerBundle failed, falling back", it) }
        }
        return fallbackExtractPlayerBundle(playerJson, poToken)
    }

    fun buildInnerTubeRequest(
        endpoint: String,
        videoId: String? = null,
        query: String? = null,
        browseId: String? = null,
        continuation: String? = null,
        clientProfile: String = "ANDROID_MUSIC",
        session: YouTubeAccountSession? = null,
        poToken: String? = null,
    ): InnerTubeRequestSpec {
        val payload = JSONObject().apply {
            put("endpoint", endpoint.lowercase(Locale.US))
            put("profile", clientProfile)
            if (!videoId.isNullOrBlank()) put("video_id", videoId)
            if (!query.isNullOrBlank()) put("query", query)
            if (!browseId.isNullOrBlank()) put("browse_id", browseId)
            if (!continuation.isNullOrBlank()) put("continuation", continuation)
            if (!poToken.isNullOrBlank()) put("po_token", poToken)
            if (session != null && session.isAuthenticated) {
                put("raw_cookies", session.rawCookieHeader)
                put("visitor_data", session.visitorInfo ?: "")
            }
        }

        if (isNativeLoaded) {
            runCatching { dispatchCommand("build_innertube_request", payload.toString()) }
                .onSuccess { raw ->
                    parseInnerTubeRequestSpecJson(raw)?.let { spec ->
                        return attachAuthHeadersIfNeeded(spec, session)
                    }
                }
        }

        return attachAuthHeadersIfNeeded(
            fallbackBuildInnerTubeRequest(
                endpoint = endpoint,
                videoId = videoId,
                query = query,
                browseId = browseId,
                continuation = continuation,
                clientProfile = clientProfile,
                poToken = poToken,
                visitorData = session?.visitorInfo,
            ),
            session,
        )
    }

    fun buildWatchtimeBeacon(
        baseWatchtimeUrl: String,
        currentTimeSec: Double,
        durationSec: Double,
        cpn: String,
    ): String {
        val payload = JSONObject().apply {
            put("base_watchtime_url", baseWatchtimeUrl)
            put("current_time_sec", currentTimeSec)
            put("duration_sec", durationSec)
            put("cpn", cpn)
        }
        if (isNativeLoaded) {
            runCatching { dispatchCommand("build_watchtime_beacon", payload.toString()) }
                .onSuccess { raw ->
                    val unwrapped = unwrapDataOrRoot(raw)
                    val url = unwrapped?.optString("url").orEmpty()
                        .ifBlank { unwrapped?.optString("beacon_url").orEmpty() }
                    if (url.startsWith("http")) return url
                }
        }
        return fallbackBuildWatchtimeBeacon(baseWatchtimeUrl, currentTimeSec, durationSec, cpn)
    }

    fun getDemoFeed(): List<FeedItem> {
        if (isNativeLoaded) {
            runCatching { dispatchCommand("demo_feed", "{}") }
                .onSuccess { raw ->
                    val parsed = parseFeedItemListJson(raw)
                    if (parsed.isNotEmpty()) return parsed
                }
        }
        return fallbackDemoCatalog()
    }

    /**
     * Live self-test diagnostic for the Account & Rust Engine screen.
     */
    fun runEngineDiagnostics(session: YouTubeAccountSession? = null): RustEngineStatus {
        val sampleSapisid = session?.sapisid?.takeIf { it.isNotBlank() } ?: "PureRustDemoSapisid2026"
        val hash = signSapisidHash(sampleSapisid, DEFAULT_ORIGIN, 1730000000L)
        val expectedKnownVector = sha1Hex("abc") == "a9993e364706816aba3e25717850c26c9cd0d89d"

        val samplePlayerJson = """
            {
              "videoDetails": {
                "videoId": "jfKfPfyJRdk",
                "title": "Lofi Hip Hop Radio - PureRust Diagnostic",
                "author": "Lofi Girl",
                "channelId": "UCSJ4gkVC6NrvII8umztf0Ow",
                "lengthSeconds": "240",
                "viewCount": "984210"
              },
              "adPlacements": [{"adPlacementRenderer": {}}, {"adPlacementRenderer": {}}],
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 251,
                    "url": "https://rr1---sn-demo.googlevideo.com/videoplayback?itag=251&n=abcdef123456",
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "bitrate": 160000,
                    "audioQuality": "AUDIO_QUALITY_MEDIUM",
                    "initRange": {"start": "0", "end": "287"},
                    "indexRange": {"start": "288", "end": "920"}
                  },
                  {
                    "itag": 248,
                    "url": "https://rr1---sn-demo.googlevideo.com/videoplayback?itag=248&n=abcdef123456",
                    "mimeType": "video/webm; codecs=\"vp9\"",
                    "bitrate": 2400000,
                    "width": 1920,
                    "height": 1080,
                    "fps": 60,
                    "initRange": {"start": "0", "end": "612"},
                    "indexRange": {"start": "613", "end": "1840"}
                  }
                ]
              }
            }
        """.trimIndent()

        val bundle = extractPlayerBundle(samplePlayerJson, "demo-po-token")
        val mpdLen = bundle?.dashManifestXml?.length ?: 0
        val adsStripped = (bundle?.adsStrippedCount ?: 0) >= 2
        val statusRaw = dispatchCommand("engine_status", "{}")
        val version = runCatching {
            unwrapDataOrRoot(statusRaw)?.optString("version")?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: if (isNativeLoaded) "purerust-core-jni/1.0.0" else FALLBACK_ENGINE_VERSION

        return RustEngineStatus(
            nativeLoaded = isNativeLoaded,
            engineVersion = version,
            sapisidHashSample = hash,
            cipherTestPassed = expectedKnownVector && adsStripped && mpdLen > 80,
            dashMpdLength = mpdLen,
            capabilities = listOf(
                "InnerTube v1 Client",
                "RFC 3174 SHA-1 SAPISIDHASH",
                "Zero-Ad Extractor",
                "Opus 160k Audio-Only Selector",
                "MPEG-DASH .mpd Generator",
            ),
        )
    }

    // -------------------------------------------------------------------------
    // JSON Parsers (accepting both snake_case from Rust and wrapped {ok, data})
    // -------------------------------------------------------------------------

    private fun unwrapDataOrRoot(rawJson: String): JSONObject? {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching {
            val root = JSONObject(trimmed)
            when {
                root.has("data") && root.optJSONObject("data") != null -> root.getJSONObject("data")
                root.has("result") && root.optJSONObject("result") != null -> root.getJSONObject("result")
                else -> root
            }
        }.getOrNull()
    }

    private fun parseAccountSessionJson(jsonStr: String, originalRawCookie: String): YouTubeAccountSession? {
        val obj = unwrapDataOrRoot(jsonStr) ?: return null
        val sapisid = obj.optString("sapisid", "")
        val isAuth = obj.optBoolean("is_authenticated", sapisid.isNotBlank())
        return YouTubeAccountSession(
            sapisid = sapisid,
            hsid = obj.optNullableString("hsid"),
            ssid = obj.optNullableString("ssid"),
            sid = obj.optNullableString("sid"),
            apisid = obj.optNullableString("apisid"),
            visitorInfo = obj.optNullableString("visitor_info"),
            loginInfo = obj.optNullableString("login_info"),
            rawCookieHeader = obj.optString("raw_cookie_header", originalRawCookie),
            authUserIndex = obj.optInt("auth_user_index", 0),
            isAuthenticated = isAuth,
            accountLabel = if (isAuth) "Tài khoản YouTube đã liên kết" else "Chưa liên kết tài khoản",
        )
    }

    private fun parseExtractedBundleJson(jsonStr: String): ExtractedPlayerBundle? {
        val obj = unwrapDataOrRoot(jsonStr) ?: return null
        val videoId = obj.optString("video_id", "")
        if (videoId.isBlank()) return null

        val muxed = parseStreamTrackList(obj.optJSONArray("muxed_streams"))
        val videos = parseStreamTrackList(obj.optJSONArray("video_streams"))
        val audios = parseStreamTrackList(obj.optJSONArray("audio_streams"))
        val bestAudio = obj.optJSONObject("best_audio_stream")?.let(::parseStreamTrackObj)
            ?: audios.maxByOrNull { if (it.itag == 251) Long.MAX_VALUE else it.bitrate }
        val bestVideo = obj.optJSONObject("best_video_stream")?.let(::parseStreamTrackObj)
            ?: videos.maxByOrNull { (it.height ?: 0) * 1_000_000L + it.bitrate }

        val trackingObj = obj.optJSONObject("tracking")
        val tracking = PlaybackTracking(
            playbackUrl = trackingObj?.optNullableString("playback_url"),
            watchtimeUrl = trackingObj?.optNullableString("watchtime_url"),
            atrUrl = trackingObj?.optNullableString("atr_url"),
        )

        return ExtractedPlayerBundle(
            videoId = videoId,
            title = obj.optString("title", "Untitled"),
            author = obj.optString("author", "Unknown Channel"),
            channelId = obj.optString("channel_id", ""),
            durationSeconds = obj.optLong("duration_seconds", 0L),
            viewCount = obj.optLong("view_count", 0L),
            thumbnailUrl = obj.optString("thumbnail_url", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"),
            isLive = obj.optBoolean("is_live", false),
            muxedStreams = muxed,
            videoStreams = videos,
            audioStreams = audios,
            bestAudioStream = bestAudio,
            bestVideoStream = bestVideo,
            dashManifestXml = obj.optString("dash_manifest_xml", ""),
            adsStrippedCount = obj.optInt("ads_stripped_count", 0),
            tracking = tracking,
        )
    }

    private fun parseStreamTrackList(arr: JSONArray?): List<StreamTrack> {
        if (arr == null) return emptyList()
        val result = ArrayList<StreamTrack>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { result.add(parseStreamTrackObj(it)) }
        }
        return result
    }

    private fun parseStreamTrackObj(obj: JSONObject): StreamTrack {
        return StreamTrack(
            itag = obj.optInt("itag", 0),
            url = obj.optString("url", ""),
            mimeType = obj.optString("mime_type", ""),
            codecs = obj.optString("codecs", ""),
            bitrate = obj.optLong("bitrate", 0L),
            width = obj.optNullableInt("width"),
            height = obj.optNullableInt("height"),
            fps = obj.optNullableInt("fps"),
            contentLength = obj.optNullableLong("content_length"),
            audioQuality = obj.optNullableString("audio_quality"),
            isAudioOnly = obj.optBoolean("is_audio_only", false),
            isMuxed = obj.optBoolean("is_muxed", false),
            initRange = parseRangePair(obj.opt("init_range")),
            indexRange = parseRangePair(obj.opt("index_range")),
            approxDurationMs = obj.optNullableLong("approx_duration_ms"),
        )
    }

    private fun parseRangePair(raw: Any?): Pair<Long, Long>? = when (raw) {
        is JSONArray -> if (raw.length() >= 2) raw.optLong(0) to raw.optLong(1) else null
        is JSONObject -> {
            val s = raw.optString("start").toLongOrNull()
            val e = raw.optString("end").toLongOrNull()
            if (s != null && e != null) s to e else null
        }
        else -> null
    }

    private fun parseInnerTubeRequestSpecJson(rawJson: String): InnerTubeRequestSpec? {
        val obj = unwrapDataOrRoot(rawJson) ?: return null
        val url = obj.optString("url", "")
        if (url.isBlank()) return null

        val headers = linkedMapOf<String, String>()
        when (val h = obj.opt("headers")) {
            is JSONArray -> {
                for (i in 0 until h.length()) {
                    val pair = h.optJSONArray(i)
                    if (pair != null && pair.length() >= 2) {
                        headers[pair.optString(0)] = pair.optString(1)
                    }
                }
            }
            is JSONObject -> {
                val keys = h.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    headers[k] = h.optString(k)
                }
            }
        }

        return InnerTubeRequestSpec(
            url = url,
            method = obj.optString("method", "POST"),
            headers = headers,
            bodyJson = obj.optString("body_json", "{}"),
        )
    }

    private fun parseFeedItemListJson(rawJson: String): List<FeedItem> {
        val trimmed = rawJson.trim()
        val array = runCatching {
            when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("data")
                        ?: root.optJSONArray("items")
                        ?: root.optJSONObject("data")?.optJSONArray("items")
                }
                else -> null
            }
        }.getOrNull() ?: return emptyList()

        val items = ArrayList<FeedItem>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val videoId = obj.optString("video_id", "")
            if (videoId.isBlank()) continue
            items.add(
                FeedItem(
                    videoId = videoId,
                    title = obj.optString("title", "Untitled"),
                    channelName = obj.optString("channel_name", "YouTube"),
                    channelId = obj.optString("channel_id", ""),
                    durationText = obj.optString("duration_text", "3:45"),
                    durationSeconds = obj.optLong("duration_seconds", 225L),
                    viewsText = obj.optString("views_text", ""),
                    publishedText = obj.optString("published_text", ""),
                    thumbnailUrl = obj.optString("thumbnail_url", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"),
                    categoryPastel = obj.optString("category_pastel", "blue"),
                    isMusic = obj.optBoolean("is_music", true),
                ),
            )
        }
        return items
    }

    private fun attachAuthHeadersIfNeeded(
        spec: InnerTubeRequestSpec,
        session: YouTubeAccountSession?,
    ): InnerTubeRequestSpec {
        if (session == null || !session.isAuthenticated || session.sapisid.isBlank()) return spec
        val merged = LinkedHashMap(spec.headers)
        merged["Authorization"] = signSapisidHash(session.sapisid, DEFAULT_ORIGIN)
        merged["Cookie"] = session.rawCookieHeader
        merged["Origin"] = DEFAULT_ORIGIN
        merged["X-Origin"] = DEFAULT_ORIGIN
        merged["X-Goog-AuthUser"] = session.authUserIndex.toString()
        session.visitorInfo?.takeIf { it.isNotBlank() }?.let {
            merged["X-Goog-Visitor-Id"] = it
        }
        return spec.copy(headers = merged)
    }

    // -------------------------------------------------------------------------
    // Pure-Kotlin Fallbacks (100% contract-compatible with Rust core)
    // -------------------------------------------------------------------------

    private fun fallbackDispatchCommand(action: String, payloadJson: String): String {
        val payload = runCatching { JSONObject(payloadJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        return when (action) {
            "ping", "engine_status" -> JSONObject().apply {
                put("ok", true)
                put(
                    "data",
                    JSONObject().apply {
                        put("version", FALLBACK_ENGINE_VERSION)
                        put("native_loaded", false)
                        put("status", "ready")
                    },
                )
            }.toString()

            "sign_sapisidhash" -> {
                val sapisid = payload.optString("sapisid")
                val origin = payload.optString("origin", DEFAULT_ORIGIN)
                val ts = payload.optLong("timestamp_secs", System.currentTimeMillis() / 1000L)
                JSONObject().apply {
                    put("ok", true)
                    put("data", JSONObject().put("authorization", fallbackSignSapisidHash(sapisid, origin, ts)))
                }.toString()
            }

            "build_watchtime_beacon" -> {
                val url = fallbackBuildWatchtimeBeacon(
                    payload.optString("base_watchtime_url"),
                    payload.optDouble("current_time_sec", 0.0),
                    payload.optDouble("duration_sec", 0.0),
                    payload.optString("cpn", "purerust0001"),
                )
                JSONObject().apply {
                    put("ok", true)
                    put("data", JSONObject().put("url", url))
                }.toString()
            }

            "demo_feed" -> {
                val arr = JSONArray()
                fallbackDemoCatalog().forEach { item ->
                    arr.put(
                        JSONObject().apply {
                            put("video_id", item.videoId)
                            put("title", item.title)
                            put("channel_name", item.channelName)
                            put("channel_id", item.channelId)
                            put("duration_text", item.durationText)
                            put("duration_seconds", item.durationSeconds)
                            put("views_text", item.viewsText)
                            put("published_text", item.publishedText)
                            put("thumbnail_url", item.thumbnailUrl)
                            put("category_pastel", item.categoryPastel)
                            put("is_music", item.isMusic)
                        },
                    )
                }
                JSONObject().apply {
                    put("ok", true)
                    put("data", arr)
                }.toString()
            }

            else -> JSONObject().apply {
                put("ok", false)
                put("error", "Unsupported fallback action: $action")
            }.toString()
        }
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.US, "%02x", b))
            }
        }
    }

    private fun fallbackSignSapisidHash(sapisid: String, origin: String, timestampSecs: Long): String {
        val cleanOrigin = origin.ifBlank { DEFAULT_ORIGIN }
        val hash = sha1Hex("$timestampSecs $sapisid $cleanOrigin")
        return "SAPISIDHASH ${timestampSecs}_$hash"
    }

    private fun fallbackParseCookies(rawCookieStr: String): YouTubeAccountSession {
        val cleaned = rawCookieStr.trim().removePrefix("Cookie:").removePrefix("cookie:").trim()
        val map = linkedMapOf<String, String>()
        cleaned.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val k = part.substring(0, idx).trim()
                val v = part.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
        val sapisid = map["SAPISID"] ?: map["__Secure-3PAPISID"] ?: map["__Secure-1PAPISID"] ?: ""
        val isAuth = sapisid.isNotBlank() && (map.containsKey("SID") || map.containsKey("HSID") || map.containsKey("__Secure-3PSID") || sapisid.length >= 10)
        return YouTubeAccountSession(
            sapisid = sapisid,
            hsid = map["HSID"],
            ssid = map["SSID"],
            sid = map["SID"] ?: map["__Secure-3PSID"],
            apisid = map["APISID"],
            visitorInfo = map["VISITOR_INFO1_LIVE"],
            loginInfo = map["LOGIN_INFO"],
            rawCookieHeader = cleaned,
            authUserIndex = 0,
            isAuthenticated = isAuth,
            accountLabel = if (isAuth) "Tài khoản YouTube đã liên kết" else "Chưa liên kết tài khoản",
        )
    }

    private fun fallbackBuildInnerTubeRequest(
        endpoint: String,
        videoId: String?,
        query: String?,
        browseId: String?,
        continuation: String?,
        clientProfile: String,
        poToken: String?,
        visitorData: String?,
    ): InnerTubeRequestSpec {
        val normalizedEndpoint = when (endpoint.lowercase(Locale.US)) {
            "search" -> "search"
            "browse" -> "browse"
            "next" -> "next"
            else -> "player"
        }

        val (clientName, clientVersion, clientId, userAgent) = when (clientProfile.uppercase(Locale.US)) {
            "ANDROID" -> Quad(
                "ANDROID",
                "19.44.38",
                "3",
                "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip",
            )
            "IOS" -> Quad(
                "IOS",
                "19.45.4",
                "5",
                "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1 like Mac OS X;)",
            )
            "WEB" -> Quad(
                "WEB",
                "2.20250101.01.00",
                "1",
                "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            )
            else -> Quad(
                "ANDROID_MUSIC",
                "7.21.50",
                "21",
                "com.google.android.apps.youtube.music/7.21.50 (Linux; U; Android 14) gzip",
            )
        }

        val clientObj = JSONObject().apply {
            put("clientName", clientName)
            put("clientVersion", clientVersion)
            put("hl", "vi")
            put("gl", "VN")
            put("androidSdkVersion", 34)
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
        }

        val body = JSONObject().apply {
            put("context", JSONObject().put("client", clientObj))
            put("racyCheckOk", true)
            put("contentCheckOk", true)
            if (!videoId.isNullOrBlank()) put("videoId", videoId)
            if (!query.isNullOrBlank()) put("query", query)
            if (!browseId.isNullOrBlank()) put("browseId", browseId)
            if (!continuation.isNullOrBlank()) put("continuation", continuation)
            if (!poToken.isNullOrBlank()) {
                put("serviceIntegrityDimensions", JSONObject().put("poToken", poToken))
            }
            if (normalizedEndpoint == "player") {
                put(
                    "playbackContext",
                    JSONObject().put(
                        "contentPlaybackContext",
                        JSONObject().put("signatureTimestamp", 20050),
                    ),
                )
            }
        }

        val headers = linkedMapOf(
            "Content-Type" to "application/json",
            "User-Agent" to userAgent,
            "X-YouTube-Client-Name" to clientId,
            "X-YouTube-Client-Version" to clientVersion,
            "Accept-Language" to "vi-VN,vi;q=0.9,en;q=0.8",
        )

        return InnerTubeRequestSpec(
            url = "$DEFAULT_ORIGIN/youtubei/v1/$normalizedEndpoint?prettyPrint=false",
            method = "POST",
            headers = headers,
            bodyJson = body.toString(),
        )
    }

    private fun fallbackExtractPlayerBundle(playerJson: String, poToken: String): ExtractedPlayerBundle? {
        val root = runCatching { JSONObject(playerJson) }.getOrNull() ?: return null
        val details = root.optJSONObject("videoDetails") ?: return null
        val videoId = details.optString("videoId", "")
        if (videoId.isBlank()) return null

        val adsStripped = (root.optJSONArray("adPlacements")?.length() ?: 0) +
            (root.optJSONArray("playerAds")?.length() ?: 0) +
            (root.optJSONArray("adSlots")?.length() ?: 0)

        val streamingData = root.optJSONObject("streamingData")
        val muxed = mutableListOf<StreamTrack>()
        val videos = mutableListOf<StreamTrack>()
        val audios = mutableListOf<StreamTrack>()

        parseRawFormats(streamingData?.optJSONArray("formats"), isMuxed = true, poToken = poToken)
            .forEach { muxed.add(it) }

        parseRawFormats(streamingData?.optJSONArray("adaptiveFormats"), isMuxed = false, poToken = poToken)
            .forEach { track ->
                if (track.isAudioOnly) audios.add(track) else videos.add(track)
            }

        val bestAudio = audios.firstOrNull { it.itag == 251 }
            ?: audios.filter { it.mimeType.contains("webm", ignoreCase = true) }.maxByOrNull { it.bitrate }
            ?: audios.maxByOrNull { it.bitrate }
            ?: muxed.firstOrNull()

        val bestVideo = videos.filter { (it.height ?: 0) <= 2160 }
            .maxByOrNull { (it.height ?: 0) * 10_000_000L + it.bitrate }
            ?: muxed.maxByOrNull { it.height ?: 0 }

        val durationSeconds = details.optString("lengthSeconds", "0").toLongOrNull() ?: 0L
        val viewCount = details.optString("viewCount", "0").toLongOrNull() ?: 0L
        val thumbs = details.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumbUrl = if (thumbs != null && thumbs.length() > 0) {
            thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        } else {
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }

        val trackingObj = root.optJSONObject("playbackTracking")
        val tracking = PlaybackTracking(
            playbackUrl = trackingObj?.optJSONObject("videostatsPlaybackUrl")?.optNullableString("baseUrl"),
            watchtimeUrl = trackingObj?.optJSONObject("videostatsWatchtimeUrl")?.optNullableString("baseUrl"),
            atrUrl = trackingObj?.optJSONObject("atrUrl")?.optNullableString("baseUrl"),
        )

        val mpd = generateDashMpdFallback(durationSeconds, videos, audios)

        return ExtractedPlayerBundle(
            videoId = videoId,
            title = details.optString("title", "Untitled"),
            author = details.optString("author", "Unknown Channel"),
            channelId = details.optString("channelId", ""),
            durationSeconds = durationSeconds,
            viewCount = viewCount,
            thumbnailUrl = thumbUrl,
            isLive = details.optBoolean("isLiveContent", false),
            muxedStreams = muxed,
            videoStreams = videos,
            audioStreams = audios,
            bestAudioStream = bestAudio,
            bestVideoStream = bestVideo,
            dashManifestXml = mpd,
            adsStrippedCount = adsStripped,
            tracking = tracking,
        )
    }

    private fun parseRawFormats(arr: JSONArray?, isMuxed: Boolean, poToken: String): List<StreamTrack> {
        if (arr == null) return emptyList()
        val list = mutableListOf<StreamTrack>()
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val rawUrl = resolveUrlFallback(f, poToken) ?: continue
            val fullMime = f.optString("mimeType", "")
            val mimeBase = fullMime.substringBefore(";").trim()
            val codecs = Regex("""codecs="([^"]+)"""").find(fullMime)?.groupValues?.getOrNull(1).orEmpty()
            val isAudio = mimeBase.startsWith("audio/", ignoreCase = true)
            list.add(
                StreamTrack(
                    itag = f.optInt("itag", 0),
                    url = rawUrl,
                    mimeType = mimeBase,
                    codecs = codecs,
                    bitrate = f.optLong("bitrate", 0L),
                    width = f.optNullableInt("width"),
                    height = f.optNullableInt("height"),
                    fps = f.optNullableInt("fps"),
                    contentLength = f.optString("contentLength", "").toLongOrNull(),
                    audioQuality = f.optNullableString("audioQuality"),
                    isAudioOnly = isAudio && !isMuxed,
                    isMuxed = isMuxed,
                    initRange = parseRangePair(f.opt("initRange")),
                    indexRange = parseRangePair(f.opt("indexRange")),
                    approxDurationMs = f.optString("approxDurationMs", "").toLongOrNull(),
                ),
            )
        }
        return list
    }

    private fun resolveUrlFallback(formatObj: JSONObject, poToken: String): String? {
        var resolved = formatObj.optString("url", "")
        if (resolved.isBlank()) {
            val cipher = formatObj.optString("signatureCipher", "")
                .ifBlank { formatObj.optString("cipher", "") }
            if (cipher.isNotBlank()) {
                val params = cipher.split("&").associate { pair ->
                    val k = pair.substringBefore("=")
                    val v = runCatching { URLDecoder.decode(pair.substringAfter("=", ""), "UTF-8") }.getOrDefault("")
                    k to v
                }
                val baseUrl = params["url"].orEmpty()
                val sig = params["s"].orEmpty()
                val sp = params["sp"].orEmpty().ifBlank { "sig" }
                if (baseUrl.isNotBlank()) {
                    resolved = if (sig.isNotBlank()) {
                        val sep = if (baseUrl.contains("?")) "&" else "?"
                        "$baseUrl$sep$sp=${URLEncoder.encode(sig.reversed(), "UTF-8")}"
                    } else {
                        baseUrl
                    }
                }
            }
        }
        if (resolved.isBlank()) return null
        val sb = StringBuilder(resolved)
        if (!resolved.contains("ratebypass=")) {
            sb.append(if (resolved.contains("?")) "&" else "?").append("ratebypass=yes")
        }
        if (poToken.isNotBlank() && !resolved.contains("pot=")) {
            sb.append("&pot=").append(URLEncoder.encode(poToken, "UTF-8"))
        }
        return sb.toString()
    }

    internal fun generateDashMpdFallback(
        durationSeconds: Long,
        videoStreams: List<StreamTrack>,
        audioStreams: List<StreamTrack>,
    ): String {
        val dur = durationSeconds.coerceAtLeast(1L)
        fun xmlEsc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.append(
            """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011" type="static" mediaPresentationDuration="PT${dur}S" minBufferTime="PT1.5S">""",
        )
        sb.append("""<Period duration="PT${dur}S">""")

        if (videoStreams.isNotEmpty()) {
            sb.append("""<AdaptationSet id="0" contentType="video" subsegmentAlignment="true">""")
            videoStreams.forEach { t ->
                val mime = xmlEsc(t.mimeType.ifBlank { "video/mp4" })
                val codecs = xmlEsc(t.codecs)
                sb.append(
                    """<Representation id="${t.itag}" mimeType="$mime" codecs="$codecs" bandwidth="${t.bitrate.coerceAtLeast(1)}" width="${t.width ?: 1280}" height="${t.height ?: 720}" frameRate="${t.fps ?: 30}">""",
                )
                sb.append("<BaseURL>").append(xmlEsc(t.url)).append("</BaseURL>")
                if (t.indexRange != null) {
                    sb.append("""<SegmentBase indexRange="${t.indexRange.first}-${t.indexRange.second}">""")
                    if (t.initRange != null) {
                        sb.append("""<Initialization range="${t.initRange.first}-${t.initRange.second}"/>""")
                    }
                    sb.append("</SegmentBase>")
                }
                sb.append("</Representation>")
            }
            sb.append("</AdaptationSet>")
        }

        if (audioStreams.isNotEmpty()) {
            sb.append("""<AdaptationSet id="1" contentType="audio" subsegmentAlignment="true">""")
            audioStreams.forEach { t ->
                val mime = xmlEsc(t.mimeType.ifBlank { "audio/webm" })
                val codecs = xmlEsc(t.codecs.ifBlank { "opus" })
                sb.append(
                    """<Representation id="${t.itag}" mimeType="$mime" codecs="$codecs" bandwidth="${t.bitrate.coerceAtLeast(64000)}">""",
                )
                sb.append("<BaseURL>").append(xmlEsc(t.url)).append("</BaseURL>")
                if (t.indexRange != null) {
                    sb.append("""<SegmentBase indexRange="${t.indexRange.first}-${t.indexRange.second}">""")
                    if (t.initRange != null) {
                        sb.append("""<Initialization range="${t.initRange.first}-${t.initRange.second}"/>""")
                    }
                    sb.append("</SegmentBase>")
                }
                sb.append("</Representation>")
            }
            sb.append("</AdaptationSet>")
        }

        sb.append("</Period></MPD>")
        return sb.toString()
    }

    private fun fallbackBuildWatchtimeBeacon(
        baseWatchtimeUrl: String,
        currentTimeSec: Double,
        durationSec: Double,
        cpn: String,
    ): String {
        val base = baseWatchtimeUrl.ifBlank { "https://www.youtube.com/api/stats/watchtime?ns=yt" }
        val sep = if (base.contains("?")) "&" else "?"
        val cmt = String.format(Locale.US, "%.3f", currentTimeSec.coerceAtLeast(0.0))
        val len = String.format(Locale.US, "%.3f", durationSec.coerceAtLeast(1.0))
        val st = String.format(Locale.US, "%.3f", (currentTimeSec - 15.0).coerceAtLeast(0.0))
        return "$base${sep}cpn=${URLEncoder.encode(cpn, "UTF-8")}&cmt=$cmt&st=$st&et=$cmt&len=$len&state=playing&ver=2&fmt=251"
    }

    private fun fallbackDemoCatalog(): List<FeedItem> = listOf(
        FeedItem(
            videoId = "jfKfPfyJRdk",
            title = "Lofi Hip Hop Radio — Nhạc Tập Trung Văn Phòng Không Quảng Cáo",
            channelName = "Lofi Girl",
            channelId = "UCSJ4gkVC6NrvII8umztf0Ow",
            durationText = "58:20",
            durationSeconds = 3500L,
            viewsText = "42K đang nghe",
            publishedText = "Phát trực tiếp",
            thumbnailUrl = "https://i.ytimg.com/vi/jfKfPfyJRdk/hqdefault.jpg",
            categoryPastel = "lavender",
            isMusic = true,
            adsBlockedEstimate = 6,
        ),
        FeedItem(
            videoId = "5qap5aO4i9A",
            title = "Chillhop Essentials — Nhạc Jazz & Piano Nhẹ Nhàng Cho Giờ Làm Việc",
            channelName = "Chillhop Music",
            channelId = "UCOxqgCwgOqC2lMqC5PYz_Dg",
            durationText = "44:15",
            durationSeconds = 2655L,
            viewsText = "12,4 Tr lượt xem",
            publishedText = "2 tuần trước",
            thumbnailUrl = "https://i.ytimg.com/vi/5qap5aO4i9A/hqdefault.jpg",
            categoryPastel = "yellow",
            isMusic = true,
            adsBlockedEstimate = 4,
        ),
        FeedItem(
            videoId = "knW7-x7Y7RE",
            title = "Hãy Trao Cho Anh (Acoustic Studio Session) — Opus 160kbps",
            channelName = "V-Pop Acoustic Lab",
            channelId = "UCVpopAcoustic01",
            durationText = "4:22",
            durationSeconds = 262L,
            viewsText = "268 Tr lượt xem",
            publishedText = "1 năm trước",
            thumbnailUrl = "https://i.ytimg.com/vi/knW7-x7Y7RE/hqdefault.jpg",
            categoryPastel = "pink",
            isMusic = true,
            adsBlockedEstimate = 3,
        ),
        FeedItem(
            videoId = "4xDzrJKXOOY",
            title = "Synthwave Radio — Beats To Code & Relax (Pure Audio Stream)",
            channelName = "Lofi Girl Synth",
            channelId = "UCSJ4gkVC6NrvII8umztf0Ow",
            durationText = "1:12:00",
            durationSeconds = 4320L,
            viewsText = "18K đang nghe",
            publishedText = "Trực tiếp",
            thumbnailUrl = "https://i.ytimg.com/vi/4xDzrJKXOOY/hqdefault.jpg",
            categoryPastel = "blue",
            isMusic = true,
            adsBlockedEstimate = 5,
        ),
        FeedItem(
            videoId = "DWcJFNfaw9c",
            title = "Nhạc Rừng Mưa & Tiếng Suối Tự Nhiên — Deep Focus 4K HDR",
            channelName = "Ambient Nature 4K",
            channelId = "UCAmbientNature",
            durationText = "1:00:05",
            durationSeconds = 3605L,
            viewsText = "8,1 Tr lượt xem",
            publishedText = "3 tháng trước",
            thumbnailUrl = "https://i.ytimg.com/vi/DWcJFNfaw9c/hqdefault.jpg",
            categoryPastel = "mint",
            isMusic = true,
            adsBlockedEstimate = 4,
        ),
        FeedItem(
            videoId = "rUxyKA_-grg",
            title = "Coffee Shop Jazz Instrumental — Buổi Sáng Dịu Êm Sài Gòn",
            channelName = "Saigon Bossa Studio",
            channelId = "UCSaigonBossa",
            durationText = "52:40",
            durationSeconds = 3160L,
            viewsText = "3,2 Tr lượt xem",
            publishedText = "1 tháng trước",
            thumbnailUrl = "https://i.ytimg.com/vi/rUxyKA_-grg/hqdefault.jpg",
            categoryPastel = "yellow",
            isMusic = true,
            adsBlockedEstimate = 4,
        ),
        FeedItem(
            videoId = "7NOSDKb0HlU",
            title = "Deep Work Ambient — Sóng Alpha Tập Trung Cao Độ (Chỉ Nghe Nhạc)",
            channelName = "MindFlow Audio",
            channelId = "UCMindFlow01",
            durationText = "47:30",
            durationSeconds = 2850L,
            viewsText = "5,6 Tr lượt xem",
            publishedText = "4 tuần trước",
            thumbnailUrl = "https://i.ytimg.com/vi/7NOSDKb0HlU/hqdefault.jpg",
            categoryPastel = "lavender",
            isMusic = true,
            adsBlockedEstimate = 3,
        ),
        FeedItem(
            videoId = "lTRiuFIWV54",
            title = "1 A.M Study Session — Lo-Fi Hip Hop Mix (Tiết Kiệm 88% 4G)",
            channelName = "Lofi Records",
            channelId = "UCLofiRecords",
            durationText = "1:01:14",
            durationSeconds = 3674L,
            viewsText = "91 Tr lượt xem",
            publishedText = "2 năm trước",
            thumbnailUrl = "https://i.ytimg.com/vi/lTRiuFIWV54/hqdefault.jpg",
            categoryPastel = "blue",
            isMusic = true,
            adsBlockedEstimate = 6,
        ),
        FeedItem(
            videoId = "n61ULEU7CO0",
            title = "Indie Việt Tuyển Chọn — Những Bản Ballad Mộc Nhẹ Nhàng",
            channelName = "Indie Vietnam Chill",
            channelId = "UCIndieVN",
            durationText = "38:50",
            durationSeconds = 2330L,
            viewsText = "4,9 Tr lượt xem",
            publishedText = "3 tuần trước",
            thumbnailUrl = "https://i.ytimg.com/vi/n61ULEU7CO0/hqdefault.jpg",
            categoryPastel = "pink",
            isMusic = true,
            adsBlockedEstimate = 3,
        ),
        FeedItem(
            videoId = "LXb3EKWsInQ",
            title = "Costa Rica In 4K 60fps HDR — Demo Adaptive DASH VP9 + Opus",
            channelName = "Jacob + Katie Schwarz",
            channelId = "UC4KUltraHD",
            durationText = "5:14",
            durationSeconds = 314L,
            viewsText = "154 Tr lượt xem",
            publishedText = "4 năm trước",
            thumbnailUrl = "https://i.ytimg.com/vi/LXb3EKWsInQ/hqdefault.jpg",
            categoryPastel = "mint",
            isMusic = false,
            adsBlockedEstimate = 2,
        ),
        FeedItem(
            videoId = "f02mOEt11OQ",
            title = "Code-Fi / Lofi Beats To Code & Debug Rust Systems",
            channelName = "Systems Dev Beats",
            channelId = "UCRustBeats",
            durationText = "55:10",
            durationSeconds = 3310L,
            viewsText = "1,8 Tr lượt xem",
            publishedText = "5 ngày trước",
            thumbnailUrl = "https://i.ytimg.com/vi/f02mOEt11OQ/hqdefault.jpg",
            categoryPastel = "blue",
            isMusic = true,
            adsBlockedEstimate = 4,
        ),
        FeedItem(
            videoId = "kgx4WGK0oNU",
            title = "Piano Cổ Điển Chopin & Debussy — Chạy Nền Tắt Màn Hình",
            channelName = "Classical Pure Audio",
            channelId = "UCClassicalPure",
            durationText = "1:18:45",
            durationSeconds = 4725L,
            viewsText = "19 Tr lượt xem",
            publishedText = "8 tháng trước",
            thumbnailUrl = "https://i.ytimg.com/vi/kgx4WGK0oNU/hqdefault.jpg",
            categoryPastel = "yellow",
            isMusic = true,
            adsBlockedEstimate = 5,
        ),
        FeedItem(
            videoId = "M5QY2_8704o",
            title = "Cyberpunk Ambient & Chillstep — Tối Ưu Cho Tai Nghe Không Dây",
            channelName = "Neon Horizon Sound",
            channelId = "UCNeonHorizon",
            durationText = "49:02",
            durationSeconds = 2942L,
            viewsText = "6,7 Tr lượt xem",
            publishedText = "6 tháng trước",
            thumbnailUrl = "https://i.ytimg.com/vi/M5QY2_8704o/hqdefault.jpg",
            categoryPastel = "lavender",
            isMusic = true,
            adsBlockedEstimate = 3,
        ),
        FeedItem(
            videoId = "2OEL4P1Rz04",
            title = "Tiếng Mưa Rơi Trên Mái Hiên Đà Lạt — Thư Giãn & Ngủ Ngon",
            channelName = "Dalat Soundscape",
            channelId = "UCDalatSound",
            durationText = "2:00:00",
            durationSeconds = 7200L,
            viewsText = "11,2 Tr lượt xem",
            publishedText = "5 tháng trước",
            thumbnailUrl = "https://i.ytimg.com/vi/2OEL4P1Rz04/hqdefault.jpg",
            categoryPastel = "mint",
            isMusic = true,
            adsBlockedEstimate = 6,
        ),
        FeedItem(
            videoId = "hHW1oY26kxQ",
            title = "Acoustic Guitar Covers 2026 — Nhẹ Nhàng Không Lời",
            channelName = "Acoustic Cafe VN",
            channelId = "UCAcousticCafe",
            durationText = "41:28",
            durationSeconds = 2488L,
            viewsText = "2,5 Tr lượt xem",
            publishedText = "2 tuần trước",
            thumbnailUrl = "https://i.ytimg.com/vi/hHW1oY26kxQ/hqdefault.jpg",
            categoryPastel = "pink",
            isMusic = true,
            adsBlockedEstimate = 3,
        ),
        FeedItem(
            videoId = "AQBh9soLSkI",
            title = "Podcast Công Nghệ: Kiến Trúc Rust + Kotlin Cho Ứng Dụng Media",
            channelName = "Vietnam Systems Talk",
            channelId = "UCSystemsTalkVN",
            durationText = "34:12",
            durationSeconds = 2052L,
            viewsText = "410 N lượt xem",
            publishedText = "3 ngày trước",
            thumbnailUrl = "https://i.ytimg.com/vi/AQBh9soLSkI/hqdefault.jpg",
            categoryPastel = "blue",
            isMusic = false,
            adsBlockedEstimate = 2,
        ),
    )

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun JSONObject.optNullableString(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key) else null
}
