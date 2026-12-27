package com.purerust.tube.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.purerust.tube.bridge.RustCoreBridge
import com.purerust.tube.player.PrewarmedStreamCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Network & data repository bridging OkHttp, the Rust InnerTube/Extractor engine,
 * authenticated SAPISIDHASH Watch History syncing, and an offline-ready music/video catalog.
 */
class InnerTubeRepository(
    val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    val streamingOkHttpClient: OkHttpClient = defaultStreamingOkHttpClient(),
) {

    private data class CachedBundle(
        val bundle: ExtractedPlayerBundle,
        val fetchedAtMs: Long = System.currentTimeMillis(),
    )

    private val _weeklySavings = MutableStateFlow(defaultWeeklySavings())
    val weeklySavings: StateFlow<List<BandwidthSavingStat>> = _weeklySavings.asStateFlow()

    private val _watchHistory = MutableStateFlow<List<FeedItem>>(emptyList())
    val watchHistory: StateFlow<List<FeedItem>> = _watchHistory.asStateFlow()

    /** Only videos actively watched for >= 2 minutes (120s) are eligible for recommendations. */
    private val _recommendationWatchHistory = MutableStateFlow<List<FeedItem>>(emptyList())

    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _likedVideos = MutableStateFlow<List<FeedItem>>(emptyList())
    val likedVideos: StateFlow<List<FeedItem>> = _likedVideos.asStateFlow()

    private val _watchLaterVideos = MutableStateFlow<List<FeedItem>>(emptyList())
    val watchLaterVideos: StateFlow<List<FeedItem>> = _watchLaterVideos.asStateFlow()

    private val _favoriteMusicVideos = MutableStateFlow<List<FeedItem>>(emptyList())
    val favoriteMusicVideos: StateFlow<List<FeedItem>> = _favoriteMusicVideos.asStateFlow()

    private val _focusMusicVideos = MutableStateFlow<List<FeedItem>>(emptyList())
    val focusMusicVideos: StateFlow<List<FeedItem>> = _focusMusicVideos.asStateFlow()

    private val _subscribedChannelKeys = MutableStateFlow<Set<String>>(emptySet())
    val subscribedChannelKeys: StateFlow<Set<String>> = _subscribedChannelKeys.asStateFlow()

    /** Maps normalized channel key -> Pair(channelId, displayChannelName) for lower-priority Explore recommendations. */
    private val subscribedChannelMeta = ConcurrentHashMap<String, Pair<String, String>>()

    @Volatile
    private var cachedVisitorData: String? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val visitorDataDeferred: Deferred<String?>
    private val playerBundleCache = ConcurrentHashMap<String, CachedBundle>()
    private val inFlightPlayerRequests = ConcurrentHashMap<String, Deferred<Result<ExtractedPlayerBundle>>>()
    private val inFlightPrewarmUrls = ConcurrentHashMap.newKeySet<String>()
    private val relatedCache = ConcurrentHashMap<String, List<FeedItem>>()
    private val shortsCache = ConcurrentHashMap<String, List<ShortVideoItem>>()
    private val channelCache = ConcurrentHashMap<String, ChannelInfo>()
    private val curatedPlaylistCache = ConcurrentHashMap<LibraryPlaylistId, List<FeedItem>>()
    private val watchCountByTopic = ConcurrentHashMap<String, Int>()
    private val shortsRefreshCounter = AtomicInteger(0)

    init {
        // Pre-warm visitorData once on startup (shared across callers so /guide is never duplicated)
        visitorDataDeferred = repoScope.async {
            fetchVisitorDataOnce()
        }
    }

    /**
     * Initializes persistent storage for watch history, frequently watched topics, and recent searches.
     */
    fun initContext(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        loadPersistedSignals(sp)
    }

    private fun loadPersistedSignals(sp: SharedPreferences) {
        runCatching {
            val searchesRaw = sp.getString(KEY_RECENT_SEARCHES, null)
            if (!searchesRaw.isNullOrBlank()) {
                val arr = JSONArray(searchesRaw)
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val q = arr.optString(i, "").trim()
                    if (q.isNotBlank() && q.lowercase() !in EXCLUDED_CATEGORY_TOPICS) list.add(q)
                }
                if (list.isNotEmpty()) _recentSearches.value = list.take(15)
            }

            val recFilterMigrated = sp.getBoolean(KEY_REC_FILTER_V2, false)
            if (recFilterMigrated) {
                val freqRaw = sp.getString(KEY_TOPIC_COUNTS, null)
                if (!freqRaw.isNullOrBlank()) {
                    val obj = JSONObject(freqRaw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optInt(k, 0)
                        if (k.isNotBlank() && v > 0) watchCountByTopic[k] = v
                    }
                }
                val qualifiedList = deserializeFeedItems(sp.getString(KEY_RECOMMENDATION_WATCH_HISTORY, null))
                if (qualifiedList.isNotEmpty() && _recommendationWatchHistory.value.isEmpty()) {
                    _recommendationWatchHistory.value = qualifiedList.take(50)
                }
            } else {
                // One-time migration: drop legacy pre-2-minute-filter topic counts so accidental taps never pollute recommendations
                sp.edit()
                    .putBoolean(KEY_REC_FILTER_V2, true)
                    .remove(KEY_TOPIC_COUNTS)
                    .remove(KEY_RECOMMENDATION_WATCH_HISTORY)
                    .apply()
            }

            val historyList = deserializeFeedItems(sp.getString(KEY_WATCH_HISTORY, null))
            if (historyList.isNotEmpty() && _watchHistory.value.isEmpty()) {
                _watchHistory.value = historyList.take(50)
            }

            val likedList = deserializeFeedItems(sp.getString(KEY_LIKED_VIDEOS, null))
            if (likedList.isNotEmpty() && _likedVideos.value.isEmpty()) {
                _likedVideos.value = likedList
            }

            val watchLaterList = deserializeFeedItems(sp.getString(KEY_WATCH_LATER, null))
            if (watchLaterList.isNotEmpty() && _watchLaterVideos.value.isEmpty()) {
                _watchLaterVideos.value = watchLaterList
            }

            val favMusicList = deserializeFeedItems(sp.getString(KEY_FAVORITE_MUSIC, null))
            if (favMusicList.isNotEmpty() && _favoriteMusicVideos.value.isEmpty()) {
                _favoriteMusicVideos.value = favMusicList
            }

            val focusMusicList = deserializeFeedItems(sp.getString(KEY_FOCUS_MUSIC, null))
            if (focusMusicList.isNotEmpty() && _focusMusicVideos.value.isEmpty()) {
                _focusMusicVideos.value = focusMusicList
            }

            val subsRaw = sp.getString(KEY_SUBSCRIBED_CHANNELS, null)
            if (!subsRaw.isNullOrBlank()) {
                val arr = JSONArray(subsRaw)
                val set = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotBlank()) set.add(s)
                }
                if (set.isNotEmpty()) _subscribedChannelKeys.value = set
            }

            val subsMetaRaw = sp.getString(KEY_SUBSCRIBED_CHANNEL_META, null)
            if (!subsMetaRaw.isNullOrBlank()) {
                val obj = JSONObject(subsMetaRaw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val entry = obj.optJSONObject(k) ?: continue
                    val cid = entry.optString("channelId", "").trim()
                    val cname = entry.optString("channelName", "").trim()
                    if (k.isNotBlank() && (cid.isNotBlank() || cname.isNotBlank())) {
                        subscribedChannelMeta[k] = cid to cname
                    }
                }
            }
        }
    }

    private fun deserializeFeedItems(raw: String?): List<FeedItem> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = mutableListOf<FeedItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val vid = o.optString("videoId", "")
            val title = o.optString("title", "")
            if (vid.isNotBlank() && title.isNotBlank()) {
                list.add(
                    FeedItem(
                        videoId = vid,
                        title = title,
                        channelName = o.optString("channelName", "YouTube"),
                        channelId = o.optString("channelId", ""),
                        channelAvatarUrl = o.optString("channelAvatarUrl", ""),
                        durationText = o.optString("durationText", "3:30"),
                        durationSeconds = o.optLong("durationSeconds", 210L),
                        viewsText = o.optString("viewsText", ""),
                        publishedText = o.optString("publishedText", ""),
                        thumbnailUrl = o.optString("thumbnailUrl", "https://i.ytimg.com/vi/$vid/hqdefault.jpg"),
                        categoryPastel = o.optString("categoryPastel", "blue"),
                        isMusic = o.optBoolean("isMusic", false),
                    ),
                )
            }
        }
        return list
    }

    private fun serializeFeedItems(items: List<FeedItem>, limit: Int = 100): String {
        val arr = JSONArray()
        items.take(limit).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("videoId", item.videoId)
                    put("title", item.title)
                    put("channelName", item.channelName)
                    put("channelId", item.channelId)
                    put("channelAvatarUrl", item.channelAvatarUrl)
                    put("durationText", item.durationText)
                    put("durationSeconds", item.durationSeconds)
                    put("viewsText", item.viewsText)
                    put("publishedText", item.publishedText)
                    put("thumbnailUrl", item.thumbnailUrl)
                    put("categoryPastel", item.categoryPastel)
                    put("isMusic", item.isMusic)
                },
            )
        }
        return arr.toString()
    }

    private fun persistSignalsAsync() {
        val sp = prefs ?: return
        repoScope.launch {
            runCatching {
                val searchesArr = JSONArray()
                _recentSearches.value.take(15).forEach { searchesArr.put(it) }

                val freqObj = JSONObject()
                watchCountByTopic.entries
                    .sortedByDescending { it.value }
                    .take(30)
                    .forEach { (k, v) -> freqObj.put(k, v) }

                val subsArr = JSONArray()
                _subscribedChannelKeys.value.forEach { subsArr.put(it) }

                val subsMetaObj = JSONObject()
                subscribedChannelMeta.forEach { (k, pair) ->
                    subsMetaObj.put(
                        k,
                        JSONObject().apply {
                            put("channelId", pair.first)
                            put("channelName", pair.second)
                        },
                    )
                }

                sp.edit()
                    .putBoolean(KEY_REC_FILTER_V2, true)
                    .putString(KEY_RECENT_SEARCHES, searchesArr.toString())
                    .putString(KEY_TOPIC_COUNTS, freqObj.toString())
                    .putString(KEY_WATCH_HISTORY, serializeFeedItems(_watchHistory.value, 50))
                    .putString(KEY_RECOMMENDATION_WATCH_HISTORY, serializeFeedItems(_recommendationWatchHistory.value, 50))
                    .putString(KEY_LIKED_VIDEOS, serializeFeedItems(_likedVideos.value, 150))
                    .putString(KEY_WATCH_LATER, serializeFeedItems(_watchLaterVideos.value, 150))
                    .putString(KEY_FAVORITE_MUSIC, serializeFeedItems(_favoriteMusicVideos.value, 150))
                    .putString(KEY_FOCUS_MUSIC, serializeFeedItems(_focusMusicVideos.value, 150))
                    .putString(KEY_SUBSCRIBED_CHANNELS, subsArr.toString())
                    .putString(KEY_SUBSCRIBED_CHANNEL_META, subsMetaObj.toString())
                    .apply()
            }
        }
    }

    private fun playlistFlowFor(playlistId: LibraryPlaylistId): MutableStateFlow<List<FeedItem>> = when (playlistId) {
        LibraryPlaylistId.LIKED -> _likedVideos
        LibraryPlaylistId.WATCH_LATER -> _watchLaterVideos
        LibraryPlaylistId.FAVORITE_MUSIC -> _favoriteMusicVideos
        LibraryPlaylistId.FOCUS_MUSIC -> _focusMusicVideos
    }

    fun toggleLikeVideo(item: FeedItem): Boolean = toggleVideoInPlaylist(LibraryPlaylistId.LIKED, item)

    fun isVideoInPlaylist(playlistId: LibraryPlaylistId, videoId: String): Boolean =
        playlistFlowFor(playlistId).value.any { it.videoId == videoId }

    fun isVideoSavedAnywhere(videoId: String): Boolean =
        _watchLaterVideos.value.any { it.videoId == videoId } ||
            _favoriteMusicVideos.value.any { it.videoId == videoId } ||
            _focusMusicVideos.value.any { it.videoId == videoId }

    fun addVideoToPlaylist(playlistId: LibraryPlaylistId, item: FeedItem): Boolean {
        val flow = playlistFlowFor(playlistId)
        if (flow.value.any { it.videoId == item.videoId }) return false
        flow.value = (listOf(item) + flow.value).take(150)
        persistSignalsAsync()
        return true
    }

    fun removeVideoFromPlaylist(playlistId: LibraryPlaylistId, videoId: String) {
        val flow = playlistFlowFor(playlistId)
        val filtered = flow.value.filterNot { it.videoId == videoId }
        if (filtered.size != flow.value.size) {
            flow.value = filtered
            persistSignalsAsync()
        }
    }

    fun toggleVideoInPlaylist(playlistId: LibraryPlaylistId, item: FeedItem): Boolean {
        val flow = playlistFlowFor(playlistId)
        val exists = flow.value.any { it.videoId == item.videoId }
        flow.value = if (exists) {
            flow.value.filterNot { it.videoId == item.videoId }
        } else {
            (listOf(item) + flow.value).take(150)
        }
        persistSignalsAsync()
        return !exists
    }

    fun toggleSubscribeChannel(channelId: String, channelName: String = ""): Boolean {
        val idKey = channelId.trim().lowercase()
        val nameKey = channelName.trim().lowercase()
        val primaryKey = idKey.ifBlank { nameKey }
        if (primaryKey.isBlank()) return false

        val current = _subscribedChannelKeys.value
        val alreadySub = (idKey.isNotBlank() && idKey in current) || (nameKey.isNotBlank() && nameKey in current)
        if (alreadySub) {
            val updated = current.toMutableSet().apply {
                if (idKey.isNotBlank()) remove(idKey)
                if (nameKey.isNotBlank()) remove(nameKey)
            }
            _subscribedChannelKeys.value = updated
            if (idKey.isNotBlank()) subscribedChannelMeta.remove(idKey)
            if (nameKey.isNotBlank()) subscribedChannelMeta.remove(nameKey)
        } else {
            _subscribedChannelKeys.value = current + primaryKey
            subscribedChannelMeta[primaryKey] = channelId.trim() to channelName.trim()
        }
        persistSignalsAsync()
        return !alreadySub
    }

    fun isChannelSubscribed(channelId: String, channelName: String): Boolean {
        val set = _subscribedChannelKeys.value
        val idKey = channelId.trim().lowercase()
        val nameKey = channelName.trim().lowercase()
        return (idKey.isNotBlank() && idKey in set) || (nameKey.isNotBlank() && nameKey in set)
    }

    /**
     * Loads real playable YouTube tracks for curated Library playlists ("Nhạc & MV yêu thích",
     * "Nhạc tập trung làm việc") so they work immediately even before the user manually adds tracks.
     */
    suspend fun fetchCuratedPlaylistVideos(
        playlistId: LibraryPlaylistId,
        session: YouTubeAccountSession? = null,
        forceRefresh: Boolean = false,
    ): List<FeedItem> = withContext(Dispatchers.IO) {
        if (playlistId != LibraryPlaylistId.FAVORITE_MUSIC && playlistId != LibraryPlaylistId.FOCUS_MUSIC) {
            return@withContext playlistFlowFor(playlistId).value
        }
        if (!forceRefresh) {
            curatedPlaylistCache[playlistId]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }

        val queries = when (playlistId) {
            LibraryPlaylistId.FAVORITE_MUSIC -> listOf(
                "MV ca nhạc Vpop hay nhất official",
                "nhạc trẻ hay nhất hiện nay official MV",
            )
            LibraryPlaylistId.FOCUS_MUSIC -> listOf(
                "nhạc lofi chill tập trung làm việc học tập",
                "piano acoustic không lời thư giãn làm việc",
            )
            else -> emptyList()
        }

        val fetched = coroutineScope {
            queries.map { q ->
                async(Dispatchers.IO) {
                    val spec = RustCoreBridge.buildInnerTubeRequest(
                        endpoint = "search",
                        query = q,
                        clientProfile = "WEB",
                        session = session,
                    )
                    executeInnerTubePost(spec).getOrNull()?.let { parseFeedItemsFromInnerTubeJson(it) }.orEmpty()
                }
            }.flatMap { it.await() }
        }

        val seen = hashSetOf<String>()
        val deduped = fetched.filter { it.videoId.isNotBlank() && seen.add(it.videoId) }.take(24)
        if (deduped.isNotEmpty()) {
            curatedPlaylistCache[playlistId] = deduped
        }
        deduped
    }

    /**
     * Fetches real YouTube Channel metadata (avatar, banner, subscriber count, description)
     * and the channel's uploaded videos via InnerTube `/youtubei/v1/browse`.
     */
    suspend fun fetchChannelDetails(
        channelId: String,
        channelName: String,
        fallbackAvatarUrl: String = "",
        session: YouTubeAccountSession? = null,
        forceRefresh: Boolean = false,
    ): ChannelInfo = withContext(Dispatchers.IO) {
        val cacheKey = channelId.takeIf { it.startsWith("UC") } ?: "name:${channelName.trim().lowercase()}"
        if (!forceRefresh) {
            channelCache[cacheKey]?.let { return@withContext it }
        }

        var resolvedChannelId = channelId.trim().takeIf { it.startsWith("UC") }.orEmpty()

        // If we don't have a UC... channelId yet, look it up via InnerTube search
        if (resolvedChannelId.isBlank() && channelName.isNotBlank()) {
            val searchSpec = RustCoreBridge.buildInnerTubeRequest(
                endpoint = "search",
                query = channelName,
                clientProfile = "WEB",
                session = session,
            )
            executeInnerTubePost(searchSpec).getOrNull()?.let { searchJson ->
                resolvedChannelId = findChannelIdInSearchJson(searchJson, channelName).orEmpty()
            }
        }

        var parsedInfo: ChannelInfo? = null
        if (resolvedChannelId.startsWith("UC")) {
            // Browse the channel's Videos tab directly (params = EgZ2aWRlb3PyBgQKAjoA)
            val videosTabJson = executeChannelBrowse(
                browseId = resolvedChannelId,
                params = "EgZ2aWRlb3PyBgQKAjoA",
                session = session,
            )
            if (!videosTabJson.isNullOrBlank()) {
                parsedInfo = parseChannelInfoFromBrowseJson(
                    rawJson = videosTabJson,
                    channelId = resolvedChannelId,
                    fallbackName = channelName,
                    fallbackAvatarUrl = fallbackAvatarUrl,
                )
            }
            // If Videos tab returned no videos (e.g. Topic/Artist channel), try root channel browse
            if (parsedInfo == null || parsedInfo.videos.isEmpty()) {
                val rootJson = executeChannelBrowse(
                    browseId = resolvedChannelId,
                    params = null,
                    session = session,
                )
                if (!rootJson.isNullOrBlank()) {
                    val rootParsed = parseChannelInfoFromBrowseJson(
                        rawJson = rootJson,
                        channelId = resolvedChannelId,
                        fallbackName = channelName,
                        fallbackAvatarUrl = fallbackAvatarUrl,
                    )
                    parsedInfo = if (parsedInfo != null && rootParsed.videos.isNotEmpty()) {
                        parsedInfo.copy(
                            videos = rootParsed.videos,
                            avatarUrl = parsedInfo.avatarUrl.ifBlank { rootParsed.avatarUrl },
                            bannerUrl = parsedInfo.bannerUrl.ifBlank { rootParsed.bannerUrl },
                            subscriberCountText = parsedInfo.subscriberCountText.ifBlank { rootParsed.subscriberCountText },
                            description = parsedInfo.description.ifBlank { rootParsed.description },
                        )
                    } else {
                        rootParsed
                    }
                }
            }
        }

        // Fallback: if browse still returned no videos, search videos by channelName
        val finalVideos = parsedInfo?.videos?.takeIf { it.isNotEmpty() } ?: run {
            if (channelName.isNotBlank()) {
                val spec = RustCoreBridge.buildInnerTubeRequest(
                    endpoint = "search",
                    query = channelName,
                    clientProfile = "WEB",
                    session = session,
                )
                executeInnerTubePost(spec).getOrNull()?.let { parseFeedItemsFromInnerTubeJson(it) }.orEmpty()
            } else {
                emptyList()
            }
        }

        val result = (parsedInfo ?: ChannelInfo(
            channelId = resolvedChannelId,
            name = channelName.ifBlank { "Kênh YouTube" },
            avatarUrl = fallbackAvatarUrl,
        )).copy(
            channelId = resolvedChannelId.ifBlank { parsedInfo?.channelId.orEmpty() },
            name = (parsedInfo?.name ?: "").ifBlank { channelName.ifBlank { "Kênh YouTube" } },
            avatarUrl = (parsedInfo?.avatarUrl ?: "").ifBlank { fallbackAvatarUrl },
            videos = finalVideos,
        )

        if (result.videos.isNotEmpty()) {
            channelCache[cacheKey] = result
            if (result.channelId.startsWith("UC")) {
                channelCache[result.channelId] = result
            }
        }
        result
    }

    private fun executeChannelBrowse(
        browseId: String,
        params: String?,
        session: YouTubeAccountSession?,
    ): String? {
        val clientObj = JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", "2.20250101.01.00")
            put("hl", "vi")
            put("gl", "VN")
        }
        val body = JSONObject().apply {
            put("context", JSONObject().put("client", clientObj))
            put("browseId", browseId)
            if (!params.isNullOrBlank()) {
                put("params", params)
            }
        }
        val headers = linkedMapOf(
            "Content-Type" to "application/json",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            "X-YouTube-Client-Name" to "1",
            "X-YouTube-Client-Version" to "2.20250101.01.00",
            "Accept-Language" to "vi-VN,vi;q=0.9,en;q=0.8",
        )
        if (session != null && session.isAuthenticated && session.sapisid.isNotBlank()) {
            headers["Authorization"] = RustCoreBridge.signSapisidHash(session.sapisid)
            headers["Cookie"] = session.rawCookieHeader
            headers["Origin"] = "https://www.youtube.com"
            headers["X-Origin"] = "https://www.youtube.com"
            headers["X-Goog-AuthUser"] = session.authUserIndex.toString()
        }
        val spec = InnerTubeRequestSpec(
            url = "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false",
            method = "POST",
            headers = headers,
            bodyJson = body.toString(),
        )
        return executeInnerTubePost(spec).getOrNull()
    }

    private fun findChannelIdInSearchJson(rawJson: String, targetName: String): String? {
        var foundChannelRendererId: String? = null
        var foundVideoOwnerId: String? = null
        fun scan(node: Any?) {
            if (foundChannelRendererId != null) return
            when (node) {
                is JSONObject -> {
                    val cr = node.optJSONObject("channelRenderer")
                    if (cr != null) {
                        val cid = cr.optString("channelId", "")
                        if (cid.startsWith("UC")) {
                            foundChannelRendererId = cid
                            return
                        }
                    }
                    if (foundVideoOwnerId == null) {
                        val vr = node.optJSONObject("videoRenderer")
                        if (vr != null) {
                            val owner = extractTextRuns(vr.optJSONObject("ownerText"))
                            val cid = extractChannelIdFromRenderer(vr)
                            if (cid.startsWith("UC") && (owner.equals(targetName, ignoreCase = true) || owner.contains(targetName, ignoreCase = true))) {
                                foundVideoOwnerId = cid
                            }
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext() && foundChannelRendererId == null) {
                        scan(node.opt(keys.next()))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (foundChannelRendererId != null) break
                        scan(node.opt(i))
                    }
                }
            }
        }
        runCatching { scan(JSONObject(rawJson)) }
        return foundChannelRendererId ?: foundVideoOwnerId
    }

    private fun parseChannelInfoFromBrowseJson(
        rawJson: String,
        channelId: String,
        fallbackName: String,
        fallbackAvatarUrl: String,
    ): ChannelInfo {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return ChannelInfo(channelId = channelId, name = fallbackName, avatarUrl = fallbackAvatarUrl)

        val meta = root.optJSONObject("metadata")?.optJSONObject("channelMetadataRenderer")
        var name = meta?.optString("title", "").orEmpty()
        var description = meta?.optString("description", "").orEmpty()
        var avatarUrl = meta?.optJSONObject("avatar")?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url", "") else "" }
            .orEmpty()
        var handle = ""
        var subscriberCountText = ""
        var videoCountText = ""
        var bannerUrl = ""

        val header = root.optJSONObject("header")
        val c4 = header?.optJSONObject("c4TabbedHeaderRenderer")
        if (c4 != null) {
            if (name.isBlank()) name = c4.optString("title", "")
            handle = extractTextRuns(c4.optJSONObject("channelHandleText"))
            subscriberCountText = extractTextRuns(c4.optJSONObject("subscriberCountText"))
            videoCountText = extractTextRuns(c4.optJSONObject("videosCountText"))
            if (avatarUrl.isBlank()) {
                val arr = c4.optJSONObject("avatar")?.optJSONArray("thumbnails")
                if (arr != null && arr.length() > 0) {
                    avatarUrl = arr.optJSONObject(arr.length() - 1)?.optString("url", "").orEmpty()
                }
            }
            val bannerArr = c4.optJSONObject("banner")?.optJSONArray("thumbnails")
            if (bannerArr != null && bannerArr.length() > 0) {
                bannerUrl = bannerArr.optJSONObject(bannerArr.length() - 1)?.optString("url", "").orEmpty()
            }
        }

        // Modern YouTube WEB header: pageHeaderRenderer -> content -> pageHeaderViewModel
        val pageHeader = header?.optJSONObject("pageHeaderRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("pageHeaderViewModel")
        if (pageHeader != null) {
            if (name.isBlank()) {
                name = pageHeader.optJSONObject("title")
                    ?.optJSONObject("dynamicTextViewModel")
                    ?.optJSONObject("text")
                    ?.optString("content", "")
                    .orEmpty()
            }
            val metadataRows = pageHeader.optJSONObject("metadata")
                ?.optJSONObject("contentMetadataViewModel")
                ?.optJSONArray("metadataRows")
            if (metadataRows != null) {
                for (r in 0 until metadataRows.length()) {
                    val parts = metadataRows.optJSONObject(r)?.optJSONArray("metadataParts") ?: continue
                    for (p in 0 until parts.length()) {
                        val txt = parts.optJSONObject(p)?.optJSONObject("text")?.optString("content", "").orEmpty().trim()
                        when {
                            txt.startsWith("@") && handle.isBlank() -> handle = txt
                            (txt.contains("đăng ký", true) || txt.contains("subscriber", true)) && subscriberCountText.isBlank() ->
                                subscriberCountText = txt
                            txt.contains("video", true) && videoCountText.isBlank() ->
                                videoCountText = txt
                        }
                    }
                }
            }
            if (avatarUrl.isBlank()) {
                val sources = pageHeader.optJSONObject("image")
                    ?.optJSONObject("decoratedAvatarViewModel")
                    ?.optJSONObject("avatar")
                    ?.optJSONObject("avatarViewModel")
                    ?.optJSONObject("image")
                    ?.optJSONArray("sources")
                if (sources != null && sources.length() > 0) {
                    avatarUrl = sources.optJSONObject(sources.length() - 1)?.optString("url", "").orEmpty()
                }
            }
            if (bannerUrl.isBlank()) {
                val bannerSources = pageHeader.optJSONObject("banner")
                    ?.optJSONObject("imageBannerViewModel")
                    ?.optJSONObject("image")
                    ?.optJSONArray("sources")
                if (bannerSources != null && bannerSources.length() > 0) {
                    bannerUrl = bannerSources.optJSONObject(bannerSources.length() - 1)?.optString("url", "").orEmpty()
                }
            }
        }

        val normalizedAvatar = when {
            avatarUrl.startsWith("//") -> "https:$avatarUrl"
            avatarUrl.startsWith("http") -> avatarUrl
            else -> fallbackAvatarUrl
        }
        val normalizedBanner = when {
            bannerUrl.startsWith("//") -> "https:$bannerUrl"
            bannerUrl.startsWith("http") -> bannerUrl
            else -> ""
        }
        val effectiveName = name.ifBlank { fallbackName.ifBlank { "Kênh YouTube" } }

        val videos = parseFeedItemsFromInnerTubeJson(
            rawJson = rawJson,
            defaultChannelName = effectiveName,
            defaultChannelId = channelId,
            defaultChannelAvatarUrl = normalizedAvatar,
        )

        return ChannelInfo(
            channelId = channelId,
            name = effectiveName,
            handle = handle,
            subscriberCountText = subscriberCountText,
            videoCountText = videoCountText,
            description = description,
            avatarUrl = normalizedAvatar,
            bannerUrl = normalizedBanner,
            videos = videos,
        )
    }

    fun recordSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        // Category filter tabs (Tất cả, Video hot, Âm nhạc, ...) are never saved to search history
        if (clean.lowercase() in EXCLUDED_CATEGORY_TOPICS) return
        val updated = (listOf(clean) + _recentSearches.value.filterNot { it.equals(clean, ignoreCase = true) }).take(15)
        _recentSearches.value = updated
        // NOTE: Search queries are kept ONLY for search-bar quick history, never for video recommendations.
        persistSignalsAsync()
    }

    /**
     * Battery-friendly prefetch: warms at most 1 upcoming video bundle (called only during active playback).
     */
    fun prefetchTopVideos(items: List<FeedItem>, session: YouTubeAccountSession? = null) {
        items.take(1).forEach { item ->
            val cached = getValidCachedBundle(item.videoId)
            if (cached == null && !inFlightPlayerRequests.containsKey(item.videoId)) {
                repoScope.launch {
                    fetchPlayerBundle(videoId = item.videoId, session = session, fallbackItem = item)
                }
            }
        }
    }

    /**
     * Battery-friendly Shorts pre-warm: only prepares the immediate next Short (1 item) so swiping
     * feels instant without downloading extra unused streams over cellular/Wi-Fi.
     */
    fun prewarmShortStreams(items: List<FeedItem>, session: YouTubeAccountSession? = null) {
        items.take(1).forEach { item ->
            repoScope.launch {
                val bundle = getValidCachedBundle(item.videoId)
                    ?: fetchPlayerBundle(videoId = item.videoId, session = session, fallbackItem = item).getOrNull()
                    ?: return@launch

                val (videoTrack, audioTrack) = selectFastShortStreams(bundle)
                listOfNotNull(videoTrack?.url, audioTrack?.url)
                    .distinct()
                    .forEach { url ->
                        prewarmStreamHeadBytes(url)
                    }
            }
        }
    }

    private fun prewarmStreamHeadBytes(url: String) {
        if (url.isBlank() || url.contains(".m3u8", ignoreCase = true)) return
        if (PrewarmedStreamCache.contains(url)) return
        if (!inFlightPrewarmUrls.add(url)) return
        try {
            val ua = userAgentForStreamUrl(url)
            val endByte = PrewarmedStreamCache.PREWARM_BYTES - 1L
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", ua)
                .header("Range", "bytes=0-$endByte")
                .header("Accept", "*/*")
                .build()
            streamingOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val bytes = resp.body?.bytes() ?: return
                if (bytes.isEmpty()) return
                val contentRange = resp.header("Content-Range")
                val totalLen = contentRange
                    ?.substringAfterLast('/', "")
                    ?.trim()
                    ?.toLongOrNull()
                    // On HTTP 206 Content-Length describes only the cached prefix.
                    ?: resp.header("Content-Length")?.takeIf { resp.code == 200 }?.toLongOrNull()
                    ?: -1L
                PrewarmedStreamCache.put(url, bytes, totalLen)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Prewarm head bytes skipped: ${e.message}")
        } finally {
            inFlightPrewarmUrls.remove(url)
        }
    }

    private fun getValidCachedBundle(videoId: String): ExtractedPlayerBundle? {
        val entry = playerBundleCache[videoId] ?: return null
        if (System.currentTimeMillis() - entry.fetchedAtMs > BUNDLE_CACHE_TTL_MS) {
            playerBundleCache.remove(videoId)
            return null
        }
        return entry.bundle
    }

    /**
     * Evicts a cached player bundle (and any pre-warmed head bytes for its stream URLs)
     * so playback recovery can resolve fresh, non-expired CDN URLs.
     */
    private val badClientsByVideo = ConcurrentHashMap<String, MutableSet<String>>()

    /** Marks the InnerTube client that produced [url] as rejected (HTTP 403 mid-stream, e.g. missing PO token) and evicts the cached bundle. */
    fun reportBadStream(videoId: String, url: String?) {
        val client = url?.let { Regex("[?&]c=([A-Z_]+)").find(it)?.groupValues?.get(1) }
        if (client != null) badClientsByVideo.getOrPut(videoId) { ConcurrentHashMap.newKeySet() }.add(client)
        invalidatePlayerBundle(videoId)
    }
    fun invalidatePlayerBundle(videoId: String) {
        val removed = playerBundleCache.remove(videoId)?.bundle
        if (removed != null) {
            removed.videoStreams.forEach { PrewarmedStreamCache.remove(it.url) }
            removed.audioStreams.forEach { PrewarmedStreamCache.remove(it.url) }
            removed.muxedStreams.forEach { PrewarmedStreamCache.remove(it.url) }
        }
    }

    /**
     * Fetches a fresh anonymous `visitorData` token from `/youtubei/v1/guide` once.
     * Callers await the shared startup Deferred with a short timeout so video playback never stalls.
     */
    private suspend fun ensureVisitorData(): String? {
        cachedVisitorData?.takeIf { it.isNotBlank() }?.let { return it }
        return withTimeoutOrNull(1800L) {
            visitorDataDeferred.await()
        } ?: cachedVisitorData
    }

    private fun fetchVisitorDataOnce(forceRefresh: Boolean = false): String? {
        if (!forceRefresh) {
            cachedVisitorData?.takeIf { it.isNotBlank() }?.let { return it }
        }

        // Primary: /youtubei/v1/visitor_id with VISIONOS returns a full signed visitorData
        // that avoids HTTP 400 "Precondition check failed" on VISIONOS /player requests.
        val visionOsVdata = runCatching {
            val body = """{"context":{"client":{"clientName":"VISIONOS","clientVersion":"0.1","hl":"vi","gl":"VN","deviceMake":"Apple","deviceModel":"RealityDevice14,1","osName":"visionOS","osVersion":"1.3.21O771"}}}"""
                .toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                .post(body)
                .header("Content-Type", "application/json")
                .header("User-Agent", VISIONOS_USER_AGENT)
                .header("X-YouTube-Client-Name", "101")
                .header("X-YouTube-Client-Version", "0.1")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optJSONObject("responseContext")?.optString("visitorData", "")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()

        if (visionOsVdata != null) {
            cachedVisitorData = visionOsVdata
            Log.i(TAG, "Fetched VISIONOS visitor_id (len=${visionOsVdata.length})")
            return visionOsVdata
        }

        return runCatching {
            val body = """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20250101.01.00","hl":"vi","gl":"VN"}}}"""
                .toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/guide?prettyPrint=false")
                .post(body)
                .header("Content-Type", "application/json")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                val vdata = json.optJSONObject("responseContext")?.optString("visitorData", "")?.takeIf { it.isNotBlank() }
                if (vdata != null) {
                    cachedVisitorData = vdata
                    Log.i(TAG, "Fetched fallback WEB visitorData (len=${vdata.length})")
                }
                vdata
            }
        }.getOrNull()
    }

    /**
     * Fetches real YouTube streams for the EXACT `videoId`:
     * - Deduplicates concurrent in-flight requests (reuses active prefetch Deferred if user taps early)
     * - Races `ANDROID_VR` + `VISIONOS` in parallel (+ staggered `IOS`) and returns the FIRST valid bundle,
     *   immediately cancelling the slower clients!
     * - Falls back to parallel fast Piped mirrors if needed.
     */
    suspend fun fetchPlayerBundle(
        videoId: String,
        session: YouTubeAccountSession? = null,
        poToken: String? = null,
        clientProfile: String = "VISIONOS",
        fallbackItem: FeedItem? = null,
    ): Result<ExtractedPlayerBundle> {
        getValidCachedBundle(videoId)?.let { cached ->
            Log.i(TAG, "Instant cache hit for videoId=$videoId")
            return Result.success(cached)
        }

        // Reuse any already in-flight request (e.g. from prefetchTopVideos) instead of duplicating HTTP calls
        inFlightPlayerRequests[videoId]?.let { existing ->
            Log.i(TAG, "Joining in-flight fetchPlayerBundle for videoId=$videoId")
            return existing.await()
        }

        // Register before starting. A fast failure must not stay in the map forever,
        // and a losing prefetch must never remove the winning request.
        val deferred = repoScope.async(start = CoroutineStart.LAZY) {
            resolvePlayerBundleFast(videoId, session, poToken, fallbackItem)
        }
        val raced = inFlightPlayerRequests.putIfAbsent(videoId, deferred)
        return if (raced != null) {
            deferred.cancel()
            raced.await()
        } else {
            deferred.invokeOnCompletion { inFlightPlayerRequests.remove(videoId, deferred) }
            deferred.await()
        }
    }

    private suspend fun resolvePlayerBundleFast(
        videoId: String,
        session: YouTubeAccountSession?,
        poToken: String?,
        fallbackItem: FeedItem?,
    ): Result<ExtractedPlayerBundle> = withContext(Dispatchers.IO) {
        val visitorData = ensureVisitorData()

        // Race clean zero-403 clients first:
        // - VISIONOS (0ms) handles regular videos (1080p H.264 + AAC + HLS, no PO token needed)
        // - ANDROID_KIDS (0ms) handles "Made for Kids" videos (which VR/VISIONOS block as UNPLAYABLE!) with 1080p H.264 + AAC, zero 403
        // - ANDROID_VR (200ms) backup for regular videos
        // - IOS_KIDS (350ms) backup for Kids videos (direct + HLS, zero 403)
        // - IOS (2500ms) last-resort fallback only if all 4 clean clients fail
        val allClients = listOf(
            InnerTubeDirectClient(
                name = "VISIONOS",
                version = "0.1",
                clientId = "101",
                userAgent = VISIONOS_USER_AGENT,
                extraClientFields = mapOf("deviceMake" to "Apple", "deviceModel" to "RealityDevice14,1", "osName" to "visionOS", "osVersion" to "1.3.21O771"),
            ) to 0L,
            InnerTubeDirectClient(
                name = "ANDROID_KIDS",
                version = "9.20.1",
                clientId = "18",
                userAgent = ANDROID_KIDS_USER_AGENT,
                extraClientFields = mapOf("osName" to "Android", "osVersion" to "14", "androidSdkVersion" to 34),
            ) to 0L,
            InnerTubeDirectClient(
                name = "ANDROID_VR",
                version = "1.60.19",
                clientId = "28",
                userAgent = VR_YOUTUBE_USER_AGENT,
                extraClientFields = mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "osName" to "Android", "osVersion" to "12L", "androidSdkVersion" to 32),
            ) to 200L,
            InnerTubeDirectClient(
                name = "IOS_KIDS",
                version = "9.20.1",
                clientId = "19",
                userAgent = IOS_KIDS_USER_AGENT,
                extraClientFields = mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82"),
            ) to 350L,
            InnerTubeDirectClient(
                name = "IOS",
                version = "20.10.4",
                clientId = "5",
                userAgent = IOS_YOUTUBE_USER_AGENT,
                extraClientFields = mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82"),
            ) to 2500L,
        )

        val bad = badClientsByVideo[videoId].orEmpty()
        val clientsToRace = allClients.filter { it.first.name !in bad }.ifEmpty { allClients }

        val networkFailures = AtomicInteger()
        val racedWinner = coroutineScope {
            val winner = CompletableDeferred<ExtractedPlayerBundle?>()
            val remaining = AtomicInteger(clientsToRace.size)

            val jobs = clientsToRace.map { (client, staggerMs) ->
                launch(Dispatchers.IO) {
                    if (staggerMs > 0L) delay(staggerMs)
                    if (winner.isCompleted) return@launch
                    val spec = buildDirectPlayerRequest(videoId, client, session, poToken, visitorData)
                    var postResult = executeInnerTubePost(spec)
                    // If VISIONOS fails with HTTP 400 (stale/rejected visitorData), refresh visitor_id once and retry immediately
                    if (client.name == "VISIONOS" && postResult.isFailure && postResult.exceptionOrNull()?.message?.contains("HTTP 400") == true) {
                        val refreshedVd = fetchVisitorDataOnce(forceRefresh = true)
                        if (!refreshedVd.isNullOrBlank()) {
                            postResult = executeInnerTubePost(buildDirectPlayerRequest(videoId, client, session, poToken, refreshedVd))
                        }
                    }
                    val body = postResult
                        .onFailure { if (it is IOException) networkFailures.incrementAndGet() }
                        .getOrNull()
                    val bundle = body?.let { parseDirectInnerTubePlayerJson(it, videoId, fallbackItem) }
                    Log.i(TAG, "Client ${client.name} videoId=$videoId bodyNull=${body == null} bundle=${bundle != null} status=${body?.let { Regex("\"status\":\"([A-Z_]+)\"").find(it)?.groupValues?.get(1) }} reason=${body?.let { Regex("\"reason\":\"([^\"]{0,80})").find(it)?.groupValues?.get(1) }}")
                    if (bundle != null &&
                        bundle.videoId == videoId &&
                        (bundle.muxedStreams.isNotEmpty() || bundle.bestVideoStream != null || bundle.bestAudioStream != null)
                    ) {
                        if (winner.complete(bundle)) {
                            Log.i(TAG, "Race winner for videoId=$videoId -> ${client.name} (muxed=${bundle.muxedStreams.size}, video=${bundle.videoStreams.size}, audio=${bundle.audioStreams.size})")
                        }
                    } else if (remaining.decrementAndGet() == 0) {
                        winner.complete(null)
                    }
                }
            }

            val result = winner.await()
            jobs.forEach { it.cancel() }
            result
        }

        if (racedWinner != null) {
            playerBundleCache[videoId] = CachedBundle(racedWinner)
            return@withContext Result.success(racedWinner)
        }

        // Tier 2: Parallel fast Piped mirror fallback (5s cap instead of 60s sequential hang)
        fetchViaPublicMirrorParallel(videoId, fallbackItem)?.let { mirroredBundle ->
            playerBundleCache[videoId] = CachedBundle(mirroredBundle)
            Log.i(TAG, "Resolved exact videoId=$videoId via parallel public mirror fallback")
            return@withContext Result.success(mirroredBundle)
        }

        if (networkFailures.get() == clientsToRace.size) {
            Result.failure(IOException("Kết nối mạng bị gián đoạn. Vui lòng thử lại."))
        } else {
            Result.failure(IllegalStateException("Không thể tải luồng phát cho video này. Vui lòng thử lại."))
        }
    }

    /**
     * Parses YouTube `/youtubei/v1/player` JSON preserving exact untouched CDN `url`s
     * (never mutating `n` or `sig` parameters so googlevideo.com never returns HTTP 403),
     * stripping all ad payloads (`adPlacements`, `playerAds`, `adSlots`), and supporting
     * direct HLS manifests (`hlsManifestUrl`) for live streams and iOS adaptive playback.
     */
    private fun parseDirectInnerTubePlayerJson(
        playerJson: String,
        expectedVideoId: String,
        fallbackItem: FeedItem?,
    ): ExtractedPlayerBundle? {
        val root = runCatching { JSONObject(playerJson) }.getOrNull() ?: return null
        val playabilityStatus = root.optJSONObject("playabilityStatus")?.optString("status", "").orEmpty()
        if (playabilityStatus.isNotBlank() && playabilityStatus != "OK") {
            Log.w(TAG, "Playability=$playabilityStatus for $expectedVideoId")
            return null
        }

        val details = root.optJSONObject("videoDetails")
        val videoId = details?.optString("videoId", "")?.takeIf { it.isNotBlank() } ?: expectedVideoId
        val streamingData = root.optJSONObject("streamingData") ?: return null

        val adsStripped = (root.optJSONArray("adPlacements")?.length() ?: 0) +
            (root.optJSONArray("playerAds")?.length() ?: 0) +
            (root.optJSONArray("adSlots")?.length() ?: 0)

        val muxed = mutableListOf<StreamTrack>()
        val videos = mutableListOf<StreamTrack>()
        val audios = mutableListOf<StreamTrack>()

        fun ingestFormats(arr: JSONArray?, isMuxed: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val directUrl = f.optString("url", "").trim()
                if (directUrl.isBlank() || !directUrl.startsWith("http")) continue
                val fullMime = f.optString("mimeType", "")
                val mimeBase = fullMime.substringBefore(";").trim()
                val codecs = Regex("""codecs="([^"]+)"""").find(fullMime)?.groupValues?.getOrNull(1).orEmpty()
                val isAudio = mimeBase.startsWith("audio/", ignoreCase = true)
                val track = StreamTrack(
                    itag = f.optInt("itag", 0),
                    url = directUrl,
                    mimeType = mimeBase,
                    codecs = codecs,
                    bitrate = f.optLong("bitrate", 0L),
                    width = f.optInt("width", 0).takeIf { it > 0 },
                    height = f.optInt("height", 0).takeIf { it > 0 },
                    fps = f.optInt("fps", 0).takeIf { it > 0 },
                    contentLength = f.optString("contentLength", "").toLongOrNull(),
                    audioQuality = f.optString("audioQuality", "").takeIf { it.isNotBlank() },
                    isAudioOnly = isAudio && !isMuxed,
                    isMuxed = isMuxed,
                    approxDurationMs = f.optString("approxDurationMs", "").toLongOrNull(),
                )
                when {
                    isMuxed -> muxed.add(track)
                    isAudio -> audios.add(track)
                    else -> videos.add(track)
                }
            }
        }

        ingestFormats(streamingData.optJSONArray("formats"), isMuxed = true)
        ingestFormats(streamingData.optJSONArray("adaptiveFormats"), isMuxed = false)

        // Include HLS manifest if returned (e.g. IOS client or live streams)
        val hlsUrl = streamingData.optString("hlsManifestUrl", "").trim()
        if (hlsUrl.startsWith("http")) {
            muxed.add(
                0,
                StreamTrack(
                    itag = 95,
                    url = hlsUrl,
                    mimeType = "application/x-mpegURL",
                    codecs = "avc1, mp4a",
                    bitrate = 2_000_000L,
                    width = 1280,
                    height = 720,
                    fps = 30,
                    isAudioOnly = false,
                    isMuxed = true,
                ),
            )
        }

        if (muxed.isEmpty() && videos.isEmpty() && audios.isEmpty()) return null

        val bestAudio = audios
            .filter { it.mimeType.contains("mp4", ignoreCase = true) }
            .maxByOrNull { it.bitrate }
            ?: audios.maxByOrNull { it.bitrate }
            ?: muxed.firstOrNull()

        val shortDimension: (StreamTrack) -> Int = { t ->
            val w = t.width ?: 0
            val h = t.height ?: 0
            if (w > 0 && h > 0) minOf(w, h) else maxOf(w, h)
        }
        // Prefer 720p H.264 MP4 (itag 136 or short-side 720) first for instant <400ms startup + HD clarity, then 1080p H.264
        val bestVideo = videos
            .firstOrNull { it.itag == 136 }
            ?: videos.firstOrNull {
                shortDimension(it) in 480..720 &&
                    it.mimeType.contains("mp4", ignoreCase = true) &&
                    it.codecs.contains("avc1", ignoreCase = true)
            }
            ?: videos.firstOrNull { it.itag == 137 }
            ?: videos
                .filter { shortDimension(it) in 360..1080 && it.mimeType.contains("mp4", ignoreCase = true) && it.codecs.contains("avc1", ignoreCase = true) }
                .maxByOrNull { shortDimension(it) * 10_000_000L + it.bitrate }
            ?: videos
                .filter { shortDimension(it) <= 1080 && (it.mimeType.contains("mp4", true) || it.mimeType.contains("webm", true)) }
                .maxByOrNull { shortDimension(it) * 10_000_000L + it.bitrate }
            ?: videos.maxByOrNull { shortDimension(it) * 10_000_000L + it.bitrate }
            ?: muxed.maxByOrNull { shortDimension(it) }

        val durationSeconds = details?.optString("lengthSeconds", "0")?.toLongOrNull()
            ?: fallbackItem?.durationSeconds
            ?: 0L
        val viewCount = details?.optString("viewCount", "0")?.toLongOrNull() ?: 0L
        val thumbs = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumbUrl = if (thumbs != null && thumbs.length() > 0) {
            thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        } else {
            fallbackItem?.thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }

        val trackingObj = root.optJSONObject("playbackTracking")
        val tracking = PlaybackTracking(
            playbackUrl = trackingObj?.optJSONObject("videostatsPlaybackUrl")?.optString("baseUrl")?.takeIf { it.isNotBlank() },
            watchtimeUrl = trackingObj?.optJSONObject("videostatsWatchtimeUrl")?.optString("baseUrl")?.takeIf { it.isNotBlank() },
            atrUrl = trackingObj?.optJSONObject("atrUrl")?.optString("baseUrl")?.takeIf { it.isNotBlank() },
        )

        return ExtractedPlayerBundle(
            videoId = videoId,
            title = details?.optString("title", "")?.takeIf { it.isNotBlank() } ?: fallbackItem?.title ?: videoId,
            author = details?.optString("author", "")?.takeIf { it.isNotBlank() } ?: fallbackItem?.channelName ?: "YouTube",
            channelId = details?.optString("channelId", "").orEmpty(),
            durationSeconds = durationSeconds,
            viewCount = viewCount,
            thumbnailUrl = thumbUrl,
            isLive = details?.optBoolean("isLiveContent", false) ?: false,
            muxedStreams = muxed,
            videoStreams = videos,
            audioStreams = audios,
            bestAudioStream = bestAudio,
            bestVideoStream = bestVideo,
            dashManifestXml = "",
            adsStrippedCount = adsStripped,
            tracking = tracking,
        )
    }

    private data class InnerTubeDirectClient(
        val name: String,
        val version: String,
        val clientId: String,
        val userAgent: String,
        val extraClientFields: Map<String, Any> = emptyMap(),
        val useSession: Boolean = false,
    )

    private fun buildDirectPlayerRequest(
        videoId: String,
        client: InnerTubeDirectClient,
        session: YouTubeAccountSession?,
        poToken: String?,
        visitorData: String?,
    ): InnerTubeRequestSpec {
        val clientObj = JSONObject().apply {
            put("clientName", client.name)
            put("clientVersion", client.version)
            put("hl", "vi")
            put("gl", "VN")
            client.extraClientFields.forEach { (k, v) ->
                if (k != "thirdParty") {
                    put(k, v)
                }
            }
            if (client.useSession) put("clientScreen", "WATCH")
            if (!visitorData.isNullOrBlank() && !(client.useSession && session != null && session.isAuthenticated)) {
                put("visitorData", visitorData)
            }
        }

        val contextObj = JSONObject().apply {
            put("client", clientObj)
            if (client.extraClientFields.containsKey("thirdParty")) {
                put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
            }
        }

        val body = JSONObject().apply {
            put("context", contextObj)
            put("videoId", videoId)
            put("racyCheckOk", true)
            put("contentCheckOk", true)
            if (!poToken.isNullOrBlank()) {
                put("serviceIntegrityDimensions", JSONObject().put("poToken", poToken))
            }
        }

        // CRITICAL: Never attach Web Cookie or SAPISIDHASH to VISIONOS / ANDROID_VR / IOS /player requests!
        // Attaching matching Web SAPISIDHASH + Cookie to non-WEB clients causes YouTube to return UNPLAYABLE / HTTP 400.
        val headers = linkedMapOf(
            "Content-Type" to "application/json",
            "User-Agent" to client.userAgent,
            "X-YouTube-Client-Name" to client.clientId,
            "X-YouTube-Client-Version" to client.version,
            "Accept-Language" to "vi-VN,vi;q=0.9,en;q=0.8",
        )
        if (client.useSession && session != null && session.isAuthenticated && session.sapisid.isNotBlank()) {
            headers["Authorization"] = RustCoreBridge.signSapisidHash(session.sapisid)
            headers["Cookie"] = session.rawCookieHeader
            headers["Origin"] = "https://www.youtube.com"
            headers["X-Origin"] = "https://www.youtube.com"
            headers["X-Goog-AuthUser"] = session.authUserIndex.toString()
        }

        return InnerTubeRequestSpec(
            url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            method = "POST",
            headers = headers,
            bodyJson = body.toString(),
        )
    }

    private suspend fun fetchViaPublicMirrorParallel(videoId: String, fallbackItem: FeedItem?): ExtractedPlayerBundle? =
        withTimeoutOrNull(5000L) {
            coroutineScope {
                val pipedInstances = listOf(
                    "https://pipedapi.kavin.rocks",
                    "https://api.piped.private.coffee",
                    "https://pipedapi.adminforge.de",
                )
                val winner = CompletableDeferred<ExtractedPlayerBundle?>()
                val remaining = AtomicInteger(pipedInstances.size)
                val jobs = pipedInstances.map { base ->
                    launch(Dispatchers.IO) {
                        val bundle = runCatching {
                            val req = Request.Builder()
                                .url("$base/streams/$videoId")
                                .get()
                                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) PureRustTube/1.0")
                                .build()
                            okHttpClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use null
                                val raw = resp.body?.string().orEmpty()
                                if (raw.isBlank()) return@use null
                                parsePipedStreamsJson(videoId, raw, fallbackItem)
                            }
                        }.getOrNull()
                        if (bundle != null) {
                            winner.complete(bundle)
                        } else if (remaining.decrementAndGet() == 0) {
                            winner.complete(null)
                        }
                    }
                }
                val result = winner.await()
                jobs.forEach { it.cancel() }
                result
            }
        }

    private fun parsePipedStreamsJson(
        videoId: String,
        rawJson: String,
        fallbackItem: FeedItem?,
    ): ExtractedPlayerBundle? {
        val root = JSONObject(rawJson)
        val title = root.optString("title", fallbackItem?.title ?: videoId)
        val author = root.optString("uploader", fallbackItem?.channelName ?: "YouTube")
        val duration = root.optLong("duration", fallbackItem?.durationSeconds ?: 0L)
        val thumbnail = root.optString("thumbnailUrl", fallbackItem?.thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")

        val videoTracks = mutableListOf<StreamTrack>()
        val muxedTracks = mutableListOf<StreamTrack>()
        val audioTracks = mutableListOf<StreamTrack>()

        val videoArr = root.optJSONArray("videoStreams")
        if (videoArr != null) {
            for (i in 0 until videoArr.length()) {
                val obj = videoArr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "")
                if (url.isBlank()) continue
                val videoOnly = obj.optBoolean("videoOnly", true)
                val track = StreamTrack(
                    itag = obj.optInt("itag", 248),
                    url = url,
                    mimeType = obj.optString("mimeType", "video/mp4"),
                    codecs = obj.optString("codec", "avc1"),
                    bitrate = obj.optLong("bitrate", 1_500_000L),
                    width = obj.optInt("width", 1280).takeIf { it > 0 },
                    height = obj.optInt("height", 720).takeIf { it > 0 },
                    fps = obj.optInt("fps", 30).takeIf { it > 0 },
                    isAudioOnly = false,
                    isMuxed = !videoOnly,
                )
                if (videoOnly) videoTracks.add(track) else muxedTracks.add(track)
            }
        }

        val audioArr = root.optJSONArray("audioStreams")
        if (audioArr != null) {
            for (i in 0 until audioArr.length()) {
                val obj = audioArr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "")
                if (url.isBlank()) continue
                audioTracks.add(
                    StreamTrack(
                        itag = obj.optInt("itag", 251),
                        url = url,
                        mimeType = obj.optString("mimeType", "audio/webm"),
                        codecs = obj.optString("codec", "opus"),
                        bitrate = obj.optLong("bitrate", 160_000L),
                        isAudioOnly = true,
                        isMuxed = false,
                    ),
                )
            }
        }

        val bestAudio = audioTracks.maxByOrNull { it.bitrate } ?: muxedTracks.firstOrNull()
        val bestVideo = videoTracks.filter { (it.height ?: 0) <= 1080 }.maxByOrNull { (it.height ?: 0) * 1_000_000L + it.bitrate }
            ?: muxedTracks.maxByOrNull { it.height ?: 0 }

        if (bestAudio == null && bestVideo == null && muxedTracks.isEmpty()) return null

        return ExtractedPlayerBundle(
            videoId = videoId,
            title = title,
            author = author,
            durationSeconds = duration,
            thumbnailUrl = thumbnail,
            muxedStreams = muxedTracks,
            videoStreams = videoTracks,
            audioStreams = audioTracks,
            bestAudioStream = bestAudio,
            bestVideoStream = bestVideo,
            tracking = PlaybackTracking(
                playbackUrl = "https://www.youtube.com/api/stats/playback?docid=$videoId&ns=yt",
                watchtimeUrl = "https://www.youtube.com/api/stats/watchtime?docid=$videoId&ns=yt",
            ),
        )
    }

    /** Use the default WEB search ranking for the active session, including subsequent pages. */
    internal suspend fun searchVideos(
        query: String,
        session: YouTubeAccountSession?,
        cursor: SearchCursor? = null,
    ): SearchPage? = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext SearchPage(emptyList())
        val base = RustCoreBridge.buildInnerTubeRequest(
            endpoint = "search",
            clientProfile = "WEB",
            query = cleanQuery,
            continuation = cursor?.token,
            session = session,
        )
        val body = JSONObject(base.bodyJson)
        // The native bridge requires the query argument, but a continuation replaces it on the wire.
        if (cursor != null) body.remove("query")
        val spec = base.withVisitorData(body, cursor?.visitorData)
        val raw = executeInnerTubePost(spec).getOrElse {
            return@withContext if (session?.isAuthenticated == true && it is UnauthorizedException) {
                SearchPage(emptyList(), signedOut = true)
            } else null
        }
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext null
        if (session?.isAuthenticated == true && root.isSignedOutResponse()) {
            return@withContext SearchPage(emptyList(), signedOut = true)
        }
        if (root.has("error")) return@withContext null
        val sections = root.searchSections() ?: return@withContext null
        val visitor = root.optJSONObject("responseContext")?.optString("visitorData", "")?.takeIf { it.isNotBlank() }
            ?: cursor?.visitorData
        val next = sections.nextSearchToken()?.takeUnless { it == cursor?.token }
        SearchPage(
            items = parseFeedItems(sections, limit = Int.MAX_VALUE),
            refinements = root.searchRefinements(),
            next = next?.let { SearchCursor(it, visitor) },
        )
    }

    /**
     * Fetches similar / Up-Next videos for the currently watching video:
     * - Driven by YouTube `/youtubei/v1/next` (similar videos to the watched item)
     * - For episodic content (e.g. Tập 5, Ep 5, Phần 5), actively queries the series & next episode
     * - Ranked by episode proximity to the currently watching episode (ep+1, ep-1, ep+2...) + newest first
     */
    suspend fun fetchRelatedVideosForWatching(
        currentItem: FeedItem,
        session: YouTubeAccountSession? = null,
        forceRefresh: Boolean = false,
    ): List<FeedItem> = withContext(Dispatchers.IO) {
        if (currentItem.videoId.isBlank()) return@withContext emptyList()
        if (session?.isAuthenticated == true) {
            // Account recommendations must retain YouTube's order and stay out of the guest cache.
            return@withContext fetchWatchNextVideos(currentItem.videoId, session).take(24)
        }
        if (!forceRefresh) {
            relatedCache[currentItem.videoId]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }

        val epInfo = extractEpisodeInfo(currentItem.title)
        val topicQuery = extractTopicQuery(currentItem)

        val fetchedLists = coroutineScope {
            val tasks = mutableListOf<Deferred<List<FeedItem>>>()
            // 1. Native YouTube Watch-Next similar videos for the exact video being watched
            tasks.add(
                async(Dispatchers.IO) {
                    fetchWatchNextVideos(currentItem.videoId, session)
                },
            )
            // 2. If episodic, fetch adjacent episodes & series uploads
            if (epInfo.episodeNumber != null && epInfo.seriesQuery.isNotBlank()) {
                val nextEp = epInfo.episodeNumber + 1
                tasks.add(
                    async(Dispatchers.IO) {
                        executeSearchWithParams(
                            query = "${epInfo.seriesQuery} tập $nextEp",
                            params = null,
                            session = session,
                        )
                    },
                )
                tasks.add(
                    async(Dispatchers.IO) {
                        executeSearchWithParams(
                            query = epInfo.seriesQuery,
                            params = SEARCH_PARAM_THIS_MONTH,
                            session = session,
                        )
                    },
                )
            } else if (topicQuery.isNotBlank()) {
                // 3. Similar recent videos matching the watched video's topic
                tasks.add(
                    async(Dispatchers.IO) {
                        executeSearchWithParams(
                            query = topicQuery,
                            params = SEARCH_PARAM_THIS_MONTH,
                            session = session,
                        )
                    },
                )
            }
            tasks.map { it.await() }
        }

        val seen = hashSetOf(currentItem.videoId)
        val combined = mutableListOf<FeedItem>()
        for (list in fetchedLists) {
            for (item in list) {
                if (item.videoId.isNotBlank() && seen.add(item.videoId)) {
                    combined.add(item)
                }
            }
        }

        val ranked = rankVideosByEpisodeAndRecency(
            items = combined,
            anchorItem = currentItem,
        ).take(24)

        if (ranked.isNotEmpty()) {
            relatedCache[currentItem.videoId] = ranked
            prefetchTopVideos(ranked.take(1), session)
        }
        ranked
    }

    /** Home and its filters share the same signed WEB session. Preserve server ranking. */
    internal suspend fun fetchHomePage(
        session: YouTubeAccountSession?,
        topic: HomeTopic = HomeTopic.ALL,
    ): HomePage? = withContext(Dispatchers.IO) {
        val base = RustCoreBridge.buildInnerTubeRequest(
            endpoint = "browse", clientProfile = "WEB", browseId = "FEwhat_to_watch", session = session,
        )
        val raw = executeInnerTubePost(topic.applyTo(base)).getOrElse {
            return@withContext if (session?.isAuthenticated == true && it is UnauthorizedException) {
                HomePage(emptyList(), signedOut = true)
            } else null
        }
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext null
        if (session?.isAuthenticated == true && root.isSignedOutResponse()) {
            return@withContext HomePage(emptyList(), signedOut = true)
        }
        if (root.has("error")) return@withContext null
        HomePage(
            items = parseFeedItems(root),
            topics = if (topic == HomeTopic.ALL) parseHomeTopics(root) else emptyList(),
        )
    }

    /**
     * Fetches real, playable YouTube Shorts (vertical / short-duration VODs, never dead or 24/7 live streams)
     * in parallel across diverse Shorts queries, and prefetches the first Shorts immediately.
     */
    suspend fun fetchShortsFeed(
        session: YouTubeAccountSession? = null,
        forceRefresh: Boolean = false,
    ): List<ShortVideoItem> = withContext(Dispatchers.IO) {
        val cacheKey = "shorts:${session?.isAuthenticated == true}"
        if (!forceRefresh) {
            shortsCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { cached ->
                prewarmShortStreams(cached.take(1).map { it.toFeedItem() }, session)
                return@withContext cached
            }
        } else {
            shortsCache.remove(cacheKey)
        }

        val seed = if (forceRefresh) shortsRefreshCounter.incrementAndGet() else shortsRefreshCounter.get()
        val rng = Random(System.currentTimeMillis() + seed * 3571L)

        val shortsQueryPool = mutableListOf(
            "#shorts giải trí hài hước Việt Nam",
            "#shorts nhạc trẻ cover acoustic hay",
            "#shorts review công nghệ mẹo hay",
            "#shorts ẩm thực du lịch Việt Nam",
            "#shorts trending vietnam",
            "#shorts bóng đá thể thao highlights",
        )
        // Personalize Shorts ONLY from videos intentionally watched >= 2 minutes (never search history or accidental taps)
        _recommendationWatchHistory.value.firstOrNull()?.let { lastWatched ->
            val watchedTopic = extractTopicQuery(lastWatched)
            if (watchedTopic.isNotBlank()) {
                shortsQueryPool.add(0, "$watchedTopic #shorts")
            }
        }

        val selectedQueries = shortsQueryPool.shuffled(rng).take(3)
        val rawFeedItems = coroutineScope {
            selectedQueries.map { q ->
                async(Dispatchers.IO) {
                    val spec = RustCoreBridge.buildInnerTubeRequest(
                        endpoint = "search",
                        query = q,
                        clientProfile = "WEB",
                        session = session,
                    )
                    executeInnerTubePost(spec).getOrNull()?.let { json ->
                        parseShortsFromInnerTubeJson(json)
                    }.orEmpty()
                }
            }.flatMap { it.await() }
        }

        val seen = hashSetOf<String>()
        val deduped = rawFeedItems
            .filter { it.videoId.isNotBlank() && seen.add(it.videoId) }
            .shuffled(rng)
            .take(25)

        if (deduped.isNotEmpty()) {
            shortsCache[cacheKey] = deduped
            prewarmShortStreams(deduped.take(1).map { it.toFeedItem() }, session)
            Log.i(TAG, "Loaded ${deduped.size} real playable YouTube Shorts")
        }
        deduped
    }

    private fun ShortVideoItem.toFeedItem(): FeedItem = FeedItem(
        videoId = videoId,
        title = title,
        channelName = channelName,
        durationText = "0:59",
        durationSeconds = 59L,
        viewsText = likesText,
        publishedText = "Shorts",
        thumbnailUrl = thumbnailUrl,
        categoryPastel = categoryPastel,
        isMusic = false,
    )

    private fun parseShortsFromInnerTubeJson(rawJson: String): List<ShortVideoItem> {
        val result = mutableListOf<ShortVideoItem>()
        val seenIds = hashSetOf<String>()
        val pastels = listOf("pink", "lavender", "blue", "yellow", "mint")

        fun addShort(
            vid: String,
            title: String,
            channel: String,
            viewsOrLikes: String,
        ) {
            if (vid.isBlank() || title.isBlank() || !seenIds.add(vid)) return
            val cleanChannel = channel.ifBlank { "YouTube Shorts" }
            val handle = "@" + cleanChannel.replace(Regex("""\s+"""), "").take(18)
            result.add(
                ShortVideoItem(
                    videoId = vid,
                    title = title,
                    channelName = cleanChannel,
                    channelHandle = handle,
                    likesText = viewsOrLikes.ifBlank { "Shorts" },
                    commentsText = "Bình luận",
                    musicTitle = "Âm thanh gốc — $cleanChannel",
                    thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                    categoryPastel = pastels[result.size % pastels.size],
                ),
            )
        }

        fun scan(node: Any?) {
            when (node) {
                is JSONObject -> {
                    // 1. Native YouTube Shorts shelf item (reelItemRenderer)
                    val reel = node.optJSONObject("reelItemRenderer")
                    if (reel != null) {
                        val vid = reel.optString("videoId", "")
                        val title = extractTextRuns(reel.optJSONObject("headline"))
                        val views = extractTextRuns(reel.optJSONObject("viewCountText"))
                        addShort(vid, title, "YouTube Shorts", views)
                    }

                    // 2. Modern YouTube shortsLockupViewModel
                    val lockup = node.optJSONObject("shortsLockupViewModel")
                    if (lockup != null) {
                        val vid = lockup.optJSONObject("onTap")
                            ?.optJSONObject("innertubeCommand")
                            ?.optJSONObject("reelWatchEndpoint")
                            ?.optString("videoId", "")
                            .orEmpty()
                        val overlay = lockup.optJSONObject("overlayMetadata")
                        val title = overlay?.optJSONObject("primaryText")?.optString("content", "").orEmpty()
                        val views = overlay?.optJSONObject("secondaryText")?.optString("content", "").orEmpty()
                        addShort(vid, title, "YouTube Shorts", views)
                    }

                    // 3. Short-duration VOD videoRenderer (<= 95s, excluding live streams)
                    val vr = node.optJSONObject("videoRenderer")
                    if (vr != null) {
                        val vid = vr.optString("videoId", "")
                        val lengthText = extractTextRuns(vr.optJSONObject("lengthText"))
                        val isLive = lengthText.isBlank() ||
                            lengthText.contains("LIVE", ignoreCase = true) ||
                            lengthText.contains("TRỰC TIẾP", ignoreCase = true)
                        val durSec = if (!isLive) parseDurationSeconds(lengthText) else 9999L
                        val title = extractTextRuns(vr.optJSONObject("title"))
                        val looksLikeShort = durSec in 5L..95L ||
                            (durSec in 5L..180L && title.contains("#short", ignoreCase = true))
                        if (!isLive && looksLikeShort) {
                            val channel = extractTextRuns(vr.optJSONObject("ownerText"))
                                .ifBlank { extractTextRuns(vr.optJSONObject("longBylineText")) }
                            val views = extractTextRuns(vr.optJSONObject("shortViewCountText"))
                            addShort(vid, title, channel, views)
                        }
                    }

                    val keys = node.keys()
                    while (keys.hasNext() && result.size < 20) {
                        scan(node.opt(keys.next()))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (result.size >= 20) break
                        scan(node.opt(i))
                    }
                }
            }
        }

        runCatching { scan(JSONObject(rawJson)) }
        return result
    }

    private fun executeSearchRawWithParams(
        query: String,
        params: String?,
        session: YouTubeAccountSession?,
    ): String? {
        val baseSpec = RustCoreBridge.buildInnerTubeRequest(
            endpoint = "search",
            query = query,
            clientProfile = "WEB",
            session = session,
        )
        val spec = if (!params.isNullOrBlank()) {
            val patchedBody = runCatching {
                JSONObject(baseSpec.bodyJson).apply { put("params", params) }.toString()
            }.getOrDefault(baseSpec.bodyJson)
            baseSpec.copy(bodyJson = patchedBody)
        } else {
            baseSpec
        }
        return executeInnerTubePost(spec).getOrNull()
    }

    private fun executeSearchWithParams(
        query: String,
        params: String?,
        session: YouTubeAccountSession?,
    ): List<FeedItem> =
        executeSearchRawWithParams(query, params, session)
            ?.let { parseFeedItemsFromInnerTubeJson(it) }
            .orEmpty()

    private fun fetchWatchNextVideos(
        videoId: String,
        session: YouTubeAccountSession?,
    ): List<FeedItem> {
        val spec = RustCoreBridge.buildInnerTubeRequest(
            endpoint = "next",
            videoId = videoId,
            clientProfile = "WEB",
            session = session,
        )
        return executeInnerTubePost(spec).getOrNull()?.let { json ->
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
            if (session?.isAuthenticated == true && root.isSignedOutResponse()) return emptyList()
            parseFeedItems(root).filterNot { it.videoId == videoId }
        }.orEmpty()
    }

    private data class EpisodeInfo(
        val episodeNumber: Int?,
        val seriesQuery: String,
        val seriesTokens: Set<String>,
    )

    private fun extractEpisodeInfo(title: String): EpisodeInfo {
        if (title.isBlank()) return EpisodeInfo(null, "", emptySet())

        val match = EPISODE_PATTERNS.firstNotNullOfOrNull { regex -> regex.find(title) }
        val episodeNumber = match?.groupValues?.lastOrNull { it.isNotBlank() }?.toIntOrNull()

        val stripped = (if (match != null) title.removeRange(match.range) else title)
            .replace(Regex("""[\[\(\|【][^\]\)\|】]*[\]\)\|】]"""), " ")
            .replace(
                Regex(
                    """\b(official|mv|video|lyric|lyrics|audio|hd|4k|full|vietsub|thuyết\s*minh|thuyet\s*minh|lồng\s*tiếng|long\s*tieng|trọn\s*bộ|tron\s*bo|tập\s*cuối|tap\s*cuoi|preview|trailer|teaser|shorts?)\b""",
                    RegexOption.IGNORE_CASE,
                ),
                " ",
            )
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val words = stripped.split(" ").filter { it.length >= 2 }
        val seriesQuery = words.take(6).joinToString(" ")
        val tokens = words.map { it.lowercase() }.filterNot { it in SERIES_STOP_WORDS }.toSet()
        return EpisodeInfo(
            episodeNumber = episodeNumber,
            seriesQuery = seriesQuery,
            seriesTokens = tokens,
        )
    }

    private fun isSameSeries(
        anchor: FeedItem,
        anchorEp: EpisodeInfo,
        candidate: FeedItem,
        candEp: EpisodeInfo,
    ): Boolean {
        if (anchorEp.episodeNumber == null || candEp.episodeNumber == null) return false
        val overlap = anchorEp.seriesTokens.intersect(candEp.seriesTokens).size
        val minSize = minOf(anchorEp.seriesTokens.size, candEp.seriesTokens.size)
        val sameChannel = (anchor.channelId.isNotBlank() && anchor.channelId == candidate.channelId) ||
            (anchor.channelName.isNotBlank() &&
                !anchor.channelName.equals("YouTube", ignoreCase = true) &&
                anchor.channelName.equals(candidate.channelName, ignoreCase = true))

        return when {
            overlap >= 2 -> true
            minSize > 0 && overlap.toFloat() / minSize.toFloat() >= 0.5f && overlap >= 1 -> true
            sameChannel && overlap >= 1 -> true
            else -> false
        }
    }

    /**
     * Sorts videos strictly by newest upload time first (Live / minutes / hours / days / weeks / months / years).
     */
    private fun sortByNewestFirst(items: List<FeedItem>): List<FeedItem> =
        items.withIndex()
            .sortedWith(
                compareBy<IndexedValue<FeedItem>>(
                    { parsePublishedAgeMinutes(it.value.publishedText) },
                    { it.index },
                ),
            )
            .map { it.value }

    /**
     * Ranks recommended videos based on:
     * 1. Episodes closest to the currently watching / most recently watched episode
     *    (preferring next episode ep+1, then ep-1, ep+2, ep-2, ...).
     * 2. Upload time (newest first via [parsePublishedAgeMinutes]).
     * 3. Gently deprioritizing exact videoIds already watched when showing Explore home recommendations.
     */
    private fun rankVideosByEpisodeAndRecency(
        items: List<FeedItem>,
        anchorItem: FeedItem?,
        deprioritizeVideoIds: Set<String> = emptySet(),
    ): List<FeedItem> {
        if (items.size <= 1) return items
        if (anchorItem == null) return sortByNewestFirst(items)

        val anchorEp = extractEpisodeInfo(anchorItem.title)
        val hasAnchorEpisode = anchorEp.episodeNumber != null

        return items.withIndex()
            .sortedWith(
                compareBy<IndexedValue<FeedItem>>(
                    // Tier 0: same-series adjacent episodes (not exact same videoId)
                    // Tier 1: unwatched similar videos
                    // Tier 2: already-watched videos (deprioritized)
                    { indexed ->
                        val cand = indexed.value
                        val isDeprioritized = cand.videoId in deprioritizeVideoIds
                        if (hasAnchorEpisode && cand.videoId != anchorItem.videoId) {
                            val candEp = extractEpisodeInfo(cand.title)
                            val sameSeries = isSameSeries(anchorItem, anchorEp, cand, candEp)
                            val epDist = if (sameSeries && candEp.episodeNumber != null) {
                                kotlin.math.abs(candEp.episodeNumber - anchorEp.episodeNumber!!)
                            } else {
                                Int.MAX_VALUE
                            }
                            when {
                                sameSeries && epDist in 1..6 && !isDeprioritized -> 0
                                sameSeries && epDist in 1..6 -> 1
                                !isDeprioritized -> 2
                                else -> 3
                            }
                        } else {
                            if (!isDeprioritized) 2 else 3
                        }
                    },
                    // Within same-series episodes: closest episode distance first
                    { indexed ->
                        if (!hasAnchorEpisode) return@compareBy 0
                        val cand = indexed.value
                        val candEp = extractEpisodeInfo(cand.title)
                        if (isSameSeries(anchorItem, anchorEp, cand, candEp) && candEp.episodeNumber != null) {
                            kotlin.math.abs(candEp.episodeNumber - anchorEp.episodeNumber!!)
                        } else {
                            Int.MAX_VALUE
                        }
                    },
                    // At equal episode distance (e.g. ep+1 vs ep-1): prefer NEXT episode (ep+1)
                    { indexed ->
                        if (!hasAnchorEpisode) return@compareBy 0
                        val cand = indexed.value
                        val candEp = extractEpisodeInfo(cand.title)
                        if (isSameSeries(anchorItem, anchorEp, cand, candEp) && candEp.episodeNumber != null) {
                            if (candEp.episodeNumber > anchorEp.episodeNumber!!) 0 else 1
                        } else {
                            0
                        }
                    },
                    // Always prioritize newest videos by upload time!
                    { indexed -> parsePublishedAgeMinutes(indexed.value.publishedText) },
                    // Stable fallback
                    { indexed -> indexed.index },
                ),
            )
            .map { it.value }
    }

    /**
     * Converts Vietnamese & English YouTube `publishedTimeText` (e.g. "2 giờ trước", "3 days ago",
     * "Phát trực tiếp", "1 tuần trước") into an approximate age in minutes for newest-first sorting.
     */
    private fun parsePublishedAgeMinutes(publishedText: String): Long {
        val raw = publishedText.trim().lowercase()
        if (raw.isBlank()) return UNKNOWN_AGE_MINUTES
        if (raw.contains("đang phát") || raw.contains("trực tiếp") && !raw.contains("trước") || raw == "live") {
            return 0L
        }
        if (raw.contains("vừa xong") || raw.contains("just now") || raw.contains("hôm nay") || raw.contains("today")) {
            return 1L
        }
        val num = Regex("""\d+""").find(raw)?.value?.toLongOrNull() ?: return UNKNOWN_AGE_MINUTES
        return when {
            raw.contains("giây") || raw.contains("sec") -> 1L
            raw.contains("phút") || raw.contains("min") -> num
            raw.contains("giờ") || raw.contains("hour") || raw.contains("hr") -> num * 60L
            raw.contains("ngày") || raw.contains("day") -> num * 1440L
            raw.contains("tuần") || raw.contains("week") || raw.contains("wk") -> num * 10_080L
            raw.contains("tháng") || raw.contains("month") || raw.contains("mo") -> num * 43_200L
            raw.contains("năm") || raw.contains("year") || raw.contains("yr") -> num * 525_600L
            else -> UNKNOWN_AGE_MINUTES
        }
    }

    private fun extractTopicQuery(item: FeedItem): String {
        val cleanTitle = item.title
            .replace(Regex("""[\[\(\|【][^\]\)\|】]*[\]\)\|】]"""), " ")
            .replace(Regex("""\b(official|mv|video|lyric|lyrics|audio|hd|4k|full|vietsub)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val words = cleanTitle.split(" ").filter { it.length >= 2 }
        return when {
            words.size >= 3 -> words.take(4).joinToString(" ")
            item.channelName.isNotBlank() && !item.channelName.equals("YouTube", ignoreCase = true) -> item.channelName
            else -> cleanTitle
        }
    }

    private fun interleaveLists(first: List<FeedItem>, second: List<FeedItem>): List<FeedItem> {
        val result = ArrayList<FeedItem>(first.size + second.size)
        val maxLen = maxOf(first.size, second.size)
        for (i in 0 until maxLen) {
            if (i < first.size) result.add(first[i])
            if (i < second.size) result.add(second[i])
        }
        return result
    }

    /**
     * Fires YouTube's `videostatsPlaybackUrl` or `videostatsWatchtimeUrl` beacon with
     * `SAPISIDHASH` Authorization + Cookies so playback syncs to the user's real Watch History.
     */
    suspend fun syncWatchHistoryBeacon(
        tracking: PlaybackTracking,
        currentTimeSec: Double,
        durationSec: Double,
        cpn: String,
        session: YouTubeAccountSession?,
        isInitialPlayback: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        if (session == null || !session.isAuthenticated || !session.watchHistorySyncEnabled) {
            return@withContext false
        }

        val targetBaseUrl = if (isInitialPlayback) {
            tracking.playbackUrl ?: tracking.watchtimeUrl
        } else {
            tracking.watchtimeUrl ?: tracking.playbackUrl
        } ?: return@withContext false

        val beaconUrl = RustCoreBridge.buildWatchtimeBeacon(
            baseWatchtimeUrl = targetBaseUrl,
            currentTimeSec = currentTimeSec,
            durationSec = durationSec,
            cpn = cpn,
        )

        runCatching {
            val req = Request.Builder()
                .url(beaconUrl)
                .get()
                .header("Authorization", RustCoreBridge.signSapisidHash(session.sapisid))
                .header("Cookie", session.rawCookieHeader)
                .header("Origin", "https://www.youtube.com")
                .header("X-Origin", "https://www.youtube.com")
                .header("X-Goog-AuthUser", session.authUserIndex.toString())
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
                )
                .build()

            okHttpClient.newCall(req).execute().use { response ->
                response.isSuccessful
            }
        }.getOrDefault(false)
    }

    fun getFallbackCatalog(): List<FeedItem> = RustCoreBridge.getDemoFeed()

    /**
     * Fetches the authenticated user's real YouTube profile name, handle/email, and avatar photo
     * from `/youtubei/v1/account/account_menu`.
     */
    suspend fun fetchAccountProfile(session: YouTubeAccountSession): YouTubeAccountSession? =
        withContext(Dispatchers.IO) {
            if (!session.isAuthenticated || session.sapisid.isBlank()) return@withContext null
            runCatching {
                val body = """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20250101.01.00","hl":"vi","gl":"VN"}}}"""
                    .toRequestBody(JSON_MEDIA_TYPE)
                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/account/account_menu?prettyPrint=false")
                    .post(body)
                    .header("Content-Type", "application/json")
                    .header("Authorization", RustCoreBridge.signSapisidHash(session.sapisid))
                    .header("Cookie", session.rawCookieHeader)
                    .header("Origin", "https://www.youtube.com")
                    .header("X-Origin", "https://www.youtube.com")
                    .header("X-Goog-AuthUser", session.authUserIndex.toString())
                    .build()

                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string().orEmpty()
                    var name = ""
                    var emailOrHandle = ""
                    var avatarUrl = ""

                    fun scanHeader(node: Any?) {
                        when (node) {
                            is JSONObject -> {
                                val header = node.optJSONObject("activeAccountHeaderRenderer")
                                if (header != null) {
                                    name = extractTextRuns(header.optJSONObject("accountName"))
                                    emailOrHandle = extractTextRuns(header.optJSONObject("channelHandle"))
                                        .ifBlank { extractTextRuns(header.optJSONObject("email")) }
                                    val thumbs = header.optJSONObject("accountPhoto")?.optJSONArray("thumbnails")
                                    if (thumbs != null && thumbs.length() > 0) {
                                        val u = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "").orEmpty()
                                        avatarUrl = if (u.startsWith("//")) "https:$u" else u
                                    }
                                    return
                                }
                                val keys = node.keys()
                                while (keys.hasNext() && name.isBlank()) {
                                    scanHeader(node.opt(keys.next()))
                                }
                            }
                            is JSONArray -> {
                                for (i in 0 until node.length()) {
                                    if (name.isNotBlank()) break
                                    scanHeader(node.opt(i))
                                }
                            }
                        }
                    }

                    scanHeader(JSONObject(raw))
                    if (name.isNotBlank() || avatarUrl.isNotBlank()) {
                        session.copy(
                            accountLabel = name.ifBlank { session.accountLabel },
                            accountEmail = emailOrHandle,
                            accountAvatarUrl = avatarUrl,
                        )
                    } else {
                        null
                    }
                }
            }.getOrNull()
        }

    /**
     * Records an opened video in Library Watch History ONLY.
     * Does NOT feed into recommendations — a video must be actively watched for >= 2 minutes
     * (via [recordQualifiedRecommendationWatch]) to distinguish intentional watching from accidental taps.
     */
    fun recordPlayedItem(item: FeedItem) {
        val current = _watchHistory.value.filterNot { it.videoId == item.videoId }
        _watchHistory.value = (listOf(item) + current).take(50)
        persistSignalsAsync()
    }

    /**
     * Records a video that the user actively watched for >= 2 minutes (120s) into the recommendation engine.
     */
    fun recordQualifiedRecommendationWatch(item: FeedItem) {
        if (item.videoId.isBlank() || item.publishedText == "Shorts") return
        val currentQualified = _recommendationWatchHistory.value.filterNot { it.videoId == item.videoId }
        _recommendationWatchHistory.value = (listOf(item) + currentQualified).take(50)

        val topic = extractTopicQuery(item)
        if (topic.isNotBlank()) {
            watchCountByTopic[topic] = (watchCountByTopic[topic] ?: 0) + 1
        }
        val channel = item.channelName.trim()
        if (channel.isNotBlank() && !channel.equals("YouTube", ignoreCase = true)) {
            watchCountByTopic[channel] = (watchCountByTopic[channel] ?: 0) + 1
        }
        persistSignalsAsync()
        Log.i(TAG, "Qualified video (>=2m watched) added to recommendations: ${item.videoId} (${item.title})")
    }

    /**
     * Increments today's Samsung Health-style Pill Bar Chart telemetry when listening
     * in Audio-Only background mode (~1.8 MB saved per 15s compared to 1080p video).
     */
    fun recordAudioOnlyPlayback(secondsPlayed: Long) {
        if (secondsPlayed <= 0L) return
        val savedMbDelta = (secondsPlayed.toFloat() / 60f) * 7.2f
        val batteryDelta = (secondsPlayed.toFloat() / 60f) * 0.14f
        val list = _weeklySavings.value.toMutableList()
        if (list.isNotEmpty()) {
            val lastIdx = list.lastIndex
            val today = list[lastIdx]
            list[lastIdx] = today.copy(
                savedMb = today.savedMb + savedMbDelta,
                batterySavedPercent = (today.batterySavedPercent + batteryDelta).coerceAtMost(45f),
                audioMinutes = today.audioMinutes + (secondsPlayed / 60L).toInt().coerceAtLeast(1),
            )
            _weeklySavings.value = list
        }
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private class UnauthorizedException : IllegalStateException("InnerTube HTTP 401")

    private fun executeInnerTubePost(spec: InnerTubeRequestSpec): Result<String> = runCatching {
        val body = spec.bodyJson.toRequestBody(JSON_MEDIA_TYPE)
        val reqBuilder = Request.Builder().url(spec.url)
        if (spec.method.equals("GET", ignoreCase = true)) {
            reqBuilder.get()
        } else {
            reqBuilder.post(body)
        }
        spec.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                reqBuilder.header(k, v)
            }
        }
        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "InnerTube HTTP ${resp.code} for url=${spec.url}")
                if (resp.code == 401) throw UnauthorizedException()
                error("InnerTube HTTP ${resp.code}")
            }
            resp.body?.string().orEmpty()
        }
    }.onFailure { err ->
        Log.w(TAG, "executeInnerTubePost failed for ${spec.url}: ${err.message}")
    }

    private fun extractChannelIdFromRenderer(renderer: JSONObject): String {
        fun browseIdFromRuns(obj: JSONObject?): String {
            val runs = obj?.optJSONArray("runs") ?: return ""
            for (i in 0 until runs.length()) {
                val bid = runs.optJSONObject(i)
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId", "")
                    .orEmpty()
                if (bid.startsWith("UC")) return bid
            }
            return ""
        }
        return browseIdFromRuns(renderer.optJSONObject("ownerText"))
            .ifBlank { browseIdFromRuns(renderer.optJSONObject("longBylineText")) }
            .ifBlank { browseIdFromRuns(renderer.optJSONObject("shortBylineText")) }
            .ifBlank {
                renderer.optJSONObject("channelThumbnailSupportedRenderers")
                    ?.optJSONObject("channelThumbnailWithLinkRenderer")
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId", "")
                    .orEmpty()
            }
            .ifBlank {
                renderer.optJSONObject("owner")
                    ?.optJSONObject("videoOwnerRenderer")
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId", "")
                    .orEmpty()
            }
    }

    private fun parseFeedItemsFromInnerTubeJson(
        rawJson: String,
        defaultChannelName: String = "",
        defaultChannelId: String = "",
        defaultChannelAvatarUrl: String = "",
    ): List<FeedItem> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        return parseFeedItems(root, defaultChannelName, defaultChannelId, defaultChannelAvatarUrl)
    }

    private fun parseFeedItems(
        root: Any,
        defaultChannelName: String = "",
        defaultChannelId: String = "",
        defaultChannelAvatarUrl: String = "",
        limit: Int = 30,
    ): List<FeedItem> {
        val items = mutableListOf<FeedItem>()
        val seenIds = hashSetOf<String>()
        val pastels = listOf("lavender", "yellow", "pink", "blue", "mint")

        fun collect(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val renderer = node.optJSONObject("videoRenderer")
                        ?: node.optJSONObject("compactVideoRenderer")
                        ?: node.optJSONObject("gridVideoRenderer")
                    if (renderer != null) {
                        val vid = renderer.optString("videoId", "")
                        if (vid.isNotBlank() && seenIds.add(vid)) {
                            val title = extractTextRuns(renderer.optJSONObject("title"))
                            val channel = extractTextRuns(renderer.optJSONObject("ownerText"))
                                .ifBlank { extractTextRuns(renderer.optJSONObject("longBylineText")) }
                                .ifBlank { extractTextRuns(renderer.optJSONObject("shortBylineText")) }
                                .ifBlank { defaultChannelName.ifBlank { "YouTube" } }
                            val channelId = extractChannelIdFromRenderer(renderer)
                                .ifBlank { defaultChannelId }
                            val duration = extractTextRuns(renderer.optJSONObject("lengthText"))
                                .ifBlank { "3:45" }
                            val views = extractTextRuns(renderer.optJSONObject("shortViewCountText"))
                                .ifBlank { extractTextRuns(renderer.optJSONObject("viewCountText")) }
                            val published = extractTextRuns(renderer.optJSONObject("publishedTimeText"))

                            // Extract real channel avatar URL from channelThumbnailSupportedRenderers / owner
                            val channelThumbs = renderer
                                .optJSONObject("channelThumbnailSupportedRenderers")
                                ?.optJSONObject("channelThumbnailWithLinkRenderer")
                                ?.optJSONObject("thumbnail")
                                ?.optJSONArray("thumbnails")
                                ?: renderer
                                    .optJSONObject("owner")
                                    ?.optJSONObject("videoOwnerRenderer")
                                    ?.optJSONObject("thumbnail")
                                    ?.optJSONArray("thumbnails")
                            val rawAvatar = if (channelThumbs != null && channelThumbs.length() > 0) {
                                channelThumbs.optJSONObject(channelThumbs.length() - 1)?.optString("url", "").orEmpty()
                            } else {
                                ""
                            }
                            val channelAvatarUrl = when {
                                rawAvatar.startsWith("//") -> "https:$rawAvatar"
                                rawAvatar.startsWith("http") -> rawAvatar
                                else -> defaultChannelAvatarUrl
                            }

                            if (title.isNotBlank()) {
                                items.add(
                                    FeedItem(
                                        videoId = vid,
                                        title = title,
                                        channelName = channel,
                                        channelId = channelId,
                                        channelAvatarUrl = channelAvatarUrl,
                                        durationText = duration,
                                        durationSeconds = parseDurationSeconds(duration),
                                        viewsText = views,
                                        publishedText = published,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                        categoryPastel = pastels[items.size % pastels.size],
                                        isMusic = title.contains("music", true) ||
                                            title.contains("lofi", true) ||
                                            title.contains("nhạc", true) ||
                                            title.contains("mv", true) ||
                                            title.contains("acoustic", true) ||
                                            title.contains("audio", true),
                                    ),
                                )
                            }
                        }
                    }

                    // Modern YouTube WEB /next & /browse lockupViewModel support
                    val lockup = node.optJSONObject("lockupViewModel")
                    if (lockup != null) {
                        val contentType = lockup.optString("contentType", "")
                        val vid = lockup.optString("contentId", "")
                        if ((contentType.isBlank() || contentType.contains("VIDEO", ignoreCase = true)) &&
                            vid.length == 11 &&
                            seenIds.add(vid)
                        ) {
                            val metaVm = lockup.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                            val title = metaVm?.optJSONObject("title")?.optString("content", "").orEmpty().trim()
                            val rows = metaVm?.optJSONObject("metadata")
                                ?.optJSONObject("contentMetadataViewModel")
                                ?.optJSONArray("metadataRows")
                            var channel = defaultChannelName
                            var views = ""
                            var published = ""
                            if (rows != null) {
                                for (r in 0 until rows.length()) {
                                    val parts = rows.optJSONObject(r)?.optJSONArray("metadataParts") ?: continue
                                    for (p in 0 until parts.length()) {
                                        val txt = parts.optJSONObject(p)?.optJSONObject("text")?.optString("content", "").orEmpty().trim()
                                        if (txt.isBlank()) continue
                                        when {
                                            r == 0 && channel.isBlank() -> channel = txt
                                            txt.contains("lượt xem", true) || txt.contains("view", true) -> views = txt
                                            txt.contains("trước", true) || txt.contains("ago", true) ||
                                                txt.contains("trực tiếp", true) || txt.equals("live", true) -> published = txt
                                            channel.isBlank() -> channel = txt
                                        }
                                    }
                                }
                            }
                            // Duration badge inside contentImage.thumbnailViewModel.overlays
                            var duration = "3:45"
                            val overlays = lockup.optJSONObject("contentImage")
                                ?.optJSONObject("thumbnailViewModel")
                                ?.optJSONArray("overlays")
                            if (overlays != null) {
                                for (o in 0 until overlays.length()) {
                                    val badges = overlays.optJSONObject(o)
                                        ?.optJSONObject("thumbnailOverlayBadgeViewModel")
                                        ?.optJSONArray("thumbnailBadges") ?: continue
                                    for (b in 0 until badges.length()) {
                                        val badgeText = badges.optJSONObject(b)
                                            ?.optJSONObject("thumbnailBadgeViewModel")
                                            ?.optString("text", "")
                                            .orEmpty()
                                            .trim()
                                        if (badgeText.contains(":")) {
                                            duration = badgeText
                                            break
                                        }
                                    }
                                }
                            }
                            val avatarSources = metaVm?.optJSONObject("image")
                                ?.optJSONObject("decoratedAvatarViewModel")
                                ?.optJSONObject("avatar")
                                ?.optJSONObject("avatarViewModel")
                                ?.optJSONObject("image")
                                ?.optJSONArray("sources")
                            val rawAvatar = if (avatarSources != null && avatarSources.length() > 0) {
                                avatarSources.optJSONObject(avatarSources.length() - 1)?.optString("url", "").orEmpty()
                            } else {
                                ""
                            }
                            val channelAvatarUrl = when {
                                rawAvatar.startsWith("//") -> "https:$rawAvatar"
                                rawAvatar.startsWith("http") -> rawAvatar
                                else -> defaultChannelAvatarUrl
                            }
                            if (title.isNotBlank()) {
                                items.add(
                                    FeedItem(
                                        videoId = vid,
                                        title = title,
                                        channelName = channel.ifBlank { "YouTube" },
                                        channelId = defaultChannelId,
                                        channelAvatarUrl = channelAvatarUrl,
                                        durationText = duration,
                                        durationSeconds = parseDurationSeconds(duration),
                                        viewsText = views,
                                        publishedText = published,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                        categoryPastel = pastels[items.size % pastels.size],
                                        isMusic = title.contains("music", true) ||
                                            title.contains("lofi", true) ||
                                            title.contains("nhạc", true) ||
                                            title.contains("mv", true) ||
                                            title.contains("acoustic", true) ||
                                            title.contains("audio", true),
                                    ),
                                )
                            }
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext() && items.size < limit) {
                        collect(node.opt(keys.next()))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (items.size >= limit) break
                        collect(node.opt(i))
                    }
                }
            }
        }

        collect(root)
        return items
    }

    private fun extractTextRuns(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun parseDurationSeconds(text: String): Long {
        val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> 240L
        }
    }

    private fun buildOfflineFallbackBundle(videoId: String, item: FeedItem?): ExtractedPlayerBundle {
        val catalogMatch = item ?: getFallbackCatalog().firstOrNull { it.videoId == videoId }
        val duration = catalogMatch?.durationSeconds?.takeIf { it > 0L } ?: 240L

        val opusTrack = StreamTrack(
            itag = 251,
            url = FALLBACK_SAMPLE_AUDIO_URL,
            mimeType = "audio/webm",
            codecs = "opus",
            bitrate = 160_000L,
            audioQuality = "AUDIO_QUALITY_MEDIUM",
            isAudioOnly = true,
            isMuxed = false,
            initRange = 0L to 287L,
            indexRange = 288L to 920L,
            approxDurationMs = duration * 1000L,
        )
        val aacTrack = StreamTrack(
            itag = 140,
            url = FALLBACK_SAMPLE_AUDIO_URL,
            mimeType = "audio/mp4",
            codecs = "mp4a.40.2",
            bitrate = 128_000L,
            audioQuality = "AUDIO_QUALITY_MEDIUM",
            isAudioOnly = true,
            isMuxed = false,
            initRange = 0L to 740L,
            indexRange = 741L to 1620L,
            approxDurationMs = duration * 1000L,
        )
        val video1080 = StreamTrack(
            itag = 248,
            url = FALLBACK_SAMPLE_VIDEO_URL,
            mimeType = "video/mp4",
            codecs = "avc1.640028",
            bitrate = 2_450_000L,
            width = 1920,
            height = 1080,
            fps = 60,
            isAudioOnly = false,
            isMuxed = false,
            initRange = 0L to 720L,
            indexRange = 721L to 2048L,
            approxDurationMs = duration * 1000L,
        )
        val muxed720 = StreamTrack(
            itag = 22,
            url = FALLBACK_SAMPLE_VIDEO_URL,
            mimeType = "video/mp4",
            codecs = "avc1.64001F, mp4a.40.2",
            bitrate = 1_450_000L,
            width = 1280,
            height = 720,
            fps = 30,
            isAudioOnly = false,
            isMuxed = true,
            approxDurationMs = duration * 1000L,
        )

        val dashXml = RustCoreBridge.generateDashMpdFallback(
            durationSeconds = duration,
            videoStreams = listOf(video1080),
            audioStreams = listOf(opusTrack, aacTrack),
        )

        return ExtractedPlayerBundle(
            videoId = videoId,
            title = catalogMatch?.title ?: "PureRust Demo Stream ($videoId)",
            author = catalogMatch?.channelName ?: "PureRust Tube",
            channelId = catalogMatch?.channelId ?: "",
            durationSeconds = duration,
            viewCount = 1_250_000L,
            thumbnailUrl = catalogMatch?.thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            isLive = false,
            muxedStreams = listOf(muxed720),
            videoStreams = listOf(video1080),
            audioStreams = listOf(opusTrack, aacTrack),
            bestAudioStream = opusTrack,
            bestVideoStream = video1080,
            dashManifestXml = dashXml,
            adsStrippedCount = catalogMatch?.adsBlockedEstimate ?: 3,
            tracking = PlaybackTracking(
                playbackUrl = "https://www.youtube.com/api/stats/playback?docid=$videoId&ns=yt",
                watchtimeUrl = "https://www.youtube.com/api/stats/watchtime?docid=$videoId&ns=yt",
            ),
        )
    }

    companion object {
        private const val TAG = "InnerTubeRepository"
        private const val PREFS_NAME = "purerust_tube_recommendations"
        private const val KEY_RECENT_SEARCHES = "recent_searches"
        private const val KEY_TOPIC_COUNTS = "topic_counts"
        private const val KEY_WATCH_HISTORY = "watch_history"
        private const val KEY_RECOMMENDATION_WATCH_HISTORY = "recommendation_watch_history"
        private const val KEY_REC_FILTER_V2 = "rec_filter_v2_min2m"
        private const val KEY_LIKED_VIDEOS = "liked_videos"
        private const val KEY_WATCH_LATER = "watch_later_videos"
        private const val KEY_FAVORITE_MUSIC = "favorite_music_videos"
        private const val KEY_FOCUS_MUSIC = "focus_music_videos"
        private const val KEY_SUBSCRIBED_CHANNELS = "subscribed_channels"
        private const val KEY_SUBSCRIBED_CHANNEL_META = "subscribed_channel_meta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val SEARCH_PARAM_THIS_MONTH = "EgIIBA=="
        private const val UNKNOWN_AGE_MINUTES = Long.MAX_VALUE / 2L

        private val EPISODE_PATTERNS = listOf(
            Regex("""(?i)\b(?:tập|tap)\s*[:.#-]?\s*(\d{1,4})\b"""),
            Regex("""(?i)\b(?:phần|phan|chương|chuong|hồi|hoi)\s*[:.#-]?\s*(\d{1,4})\b"""),
            Regex("""(?i)\b(?:episode|ep\.?|part|pt\.?)\s*[:.#-]?\s*(\d{1,4})\b"""),
            Regex("""(?i)\bS\d{1,2}\s*E(\d{1,4})\b"""),
            Regex("""#(\d{1,4})\b"""),
        )

        private val SERIES_STOP_WORDS = setOf(
            "và", "của", "cho", "với", "trong", "những", "các", "một", "là", "bị", "được", "tại", "khi",
            "the", "and", "for", "with", "from", "part", "episode", "ep", "tap", "tập", "phần", "phan",
            "full", "hd", "4k", "vietsub", "official", "video", "moi", "mới", "nhat", "nhất",
        )

        private val EXCLUDED_CATEGORY_TOPICS = setOf(
            "tất cả",
            "video hot",
            "âm nhạc",
            "mv ca nhạc",
            "giải trí & vlog",
            "công nghệ",
            "lo-fi & chill",
            "trực tiếp",
            "mới tải lên",
        )

        /**
         * Selects lightweight, hardware-decoded H.264/MP4 streams for YouTube Shorts
         * (preferring <= 720p short-side H.264 + AAC, or direct non-HLS muxed MP4)
         * so Shorts start playing in <300ms instead of downloading massive 1080x1920 60fps streams.
         */
        fun selectFastShortStreams(bundle: ExtractedPlayerBundle): Pair<StreamTrack?, StreamTrack?> {
            val shortDim: (StreamTrack) -> Int = { t ->
                val w = t.width ?: 0
                val h = t.height ?: 0
                if (w > 0 && h > 0) minOf(w, h) else maxOf(w, h)
            }
            val fastVideo = bundle.videoStreams
                .filter {
                    shortDim(it) in 360..720 &&
                        it.mimeType.contains("mp4", ignoreCase = true) &&
                        it.codecs.contains("avc1", ignoreCase = true)
                }
                .minByOrNull { kotlin.math.abs(shortDim(it) - 480) * 10_000_000L + it.bitrate }
                ?: bundle.videoStreams
                    .filter { shortDim(it) in 360..720 && it.mimeType.contains("mp4", ignoreCase = true) }
                    .minByOrNull { it.bitrate }
                ?: bundle.muxedStreams.firstOrNull { !it.url.contains(".m3u8", ignoreCase = true) }
                ?: bundle.bestVideoStream

            val fastAudio = if (fastVideo != null && fastVideo.isMuxed) {
                null
            } else {
                bundle.audioStreams
                    .filter { it.mimeType.contains("mp4", ignoreCase = true) }
                    .minByOrNull { kotlin.math.abs(it.bitrate - 128_000L) }
                    ?: bundle.bestAudioStream
            }
            return fastVideo to fastAudio
        }

        const val TV_YOUTUBE_USER_AGENT = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
        const val ANDROID_KIDS_USER_AGENT =
            "com.google.android.apps.youtube.kids/9.20.1 (Linux; U; Android 14) gzip"
        const val IOS_KIDS_USER_AGENT =
            "com.google.ios.youtubekids/9.20.1 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        const val IOS_YOUTUBE_USER_AGENT =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        const val VISIONOS_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko)"
        const val VR_YOUTUBE_USER_AGENT =
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

        fun userAgentForStreamUrl(url: String): String = when {
            url.contains("c=ANDROID_KIDS", ignoreCase = true) -> ANDROID_KIDS_USER_AGENT
            url.contains("c=IOS_KIDS", ignoreCase = true) -> IOS_KIDS_USER_AGENT
            url.contains("c=ANDROID_VR", ignoreCase = true) -> VR_YOUTUBE_USER_AGENT
            url.contains("c=VISIONOS", ignoreCase = true) -> VISIONOS_USER_AGENT
            url.contains("c=TVHTML5", ignoreCase = true) -> TV_YOUTUBE_USER_AGENT
            url.contains("c=IOS", ignoreCase = true) -> IOS_YOUTUBE_USER_AGENT
            else -> VISIONOS_USER_AGENT
        }

        // Royalty-free public test streams used only when offline / YouTube throttles unsigned demo requests
        private const val FALLBACK_SAMPLE_AUDIO_URL =
            "https://storage.googleapis.com/exoplayer-test-media-0/play.mp3"
        private const val FALLBACK_SAMPLE_VIDEO_URL =
            "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"

        @Volatile
        private var sharedInstance: InnerTubeRepository? = null

        fun getInstance(): InnerTubeRepository =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: InnerTubeRepository().also { sharedInstance = it }
            }

        private const val BUNDLE_CACHE_TTL_MS = 3L * 60L * 60L * 1000L // 3 hours

        fun defaultOkHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .build()
        }

        fun defaultStreamingOkHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .build()
        }

        private fun defaultWeeklySavings(): List<BandwidthSavingStat> = listOf(
            BandwidthSavingStat("T2", savedMb = 148f, batterySavedPercent = 12f, audioMinutes = 35, pastelKey = "blue"),
            BandwidthSavingStat("T3", savedMb = 235f, batterySavedPercent = 18f, audioMinutes = 54, pastelKey = "mint"),
            BandwidthSavingStat("T4", savedMb = 192f, batterySavedPercent = 15f, audioMinutes = 46, pastelKey = "lavender"),
            BandwidthSavingStat("T5", savedMb = 310f, batterySavedPercent = 24f, audioMinutes = 72, pastelKey = "yellow"),
            BandwidthSavingStat("T6", savedMb = 284f, batterySavedPercent = 21f, audioMinutes = 65, pastelKey = "pink"),
            BandwidthSavingStat("T7", savedMb = 396f, batterySavedPercent = 29f, audioMinutes = 94, pastelKey = "mint"),
            BandwidthSavingStat("CN", savedMb = 260f, batterySavedPercent = 19f, audioMinutes = 61, pastelKey = "blue"),
        )
    }
}
