package com.purerust.tube

import android.Manifest
import android.app.DownloadManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.purerust.tube.auth.AccountSessionManager
import com.purerust.tube.data.ChannelInfo
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.HomeTopic
import com.purerust.tube.data.InnerTubeRepository
import com.purerust.tube.data.LibraryPlaylistId
import com.purerust.tube.data.SearchCursor
import com.purerust.tube.data.ShortVideoItem
import com.purerust.tube.player.PurePlaybackService
import com.purerust.tube.ui.components.OneUiFloatingPillBottomNav
import com.purerust.tube.ui.components.OneUiNavTab
import com.purerust.tube.ui.components.OneUiNowBar
import com.purerust.tube.ui.components.OneUiPillSnackbar
import com.purerust.tube.ui.components.SaveToPlaylistDialog
import com.purerust.tube.ui.components.rememberOneUiAppBarState
import com.purerust.tube.ui.screens.AccountEngineScreen
import com.purerust.tube.ui.screens.ChannelDetailScreen
import com.purerust.tube.ui.screens.HomeMusicScreen
import com.purerust.tube.ui.screens.LibraryBackgroundScreen
import com.purerust.tube.ui.screens.NowPlayingSheet
import com.purerust.tube.ui.screens.ShortsScreen
import com.purerust.tube.ui.screens.toShortFeedItem
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiTheme
import com.purerust.tube.ui.theme.OneUiThemeAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * PureRust Tube MainActivity — YouTube-style 4-Tab Experience styled with Samsung One UI 7 / 8:
 * 1. Khám phá (Personalized Videos & MV Music feed)
 * 2. Shorts (Full-screen vertical swipe feed)
 * 3. Thư viện (Watch History & Playlists)
 * 4. Tài khoản (High-level user account & preferences)
 *
 * Background playback & Screen-off Audio-Only switching happen automatically:
 * - When the user minimizes the app or turns off the screen -> seamlessly continues Audio-Only in background.
 * - When the user turns the screen back on or returns to the app -> seamlessly restores Video playback.
 */
class MainActivity : ComponentActivity() {

    private lateinit var repository: InnerTubeRepository
    private lateinit var accountSessionManager: AccountSessionManager

    private var playbackService: PurePlaybackService? = null
    private var isServiceBound: Boolean = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PurePlaybackService.LocalBinder
            playbackService = binder?.getService()
            isServiceBound = playbackService != null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService = null
            isServiceBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        repository = InnerTubeRepository.getInstance().also {
            it.initContext(applicationContext)
        }
        accountSessionManager = AccountSessionManager.getInstance(applicationContext)

        // Start and bind background Media3 playback service
        PurePlaybackService.startService(this)
        val bindIntent = Intent(this, PurePlaybackService::class.java).apply {
            action = PurePlaybackService.ACTION_LOCAL_BIND
        }
        bindService(bindIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        requestBackgroundPlaybackPermissionsIfNeeded()

        setContent {
            val systemDark = isSystemInDarkTheme()
            val appPrefs = remember { getSharedPreferences("purerust_tube_prefs", Context.MODE_PRIVATE) }
            var darkThemeOverride by remember { mutableStateOf<Boolean?>(null) }
            var selectedThemeAccent by remember {
                mutableStateOf(OneUiThemeAccent.fromKey(appPrefs.getString("app_theme_accent", OneUiThemeAccent.LOGO_PURPLE.key)))
            }
            val effectiveDarkTheme = darkThemeOverride ?: systemDark

            OneUiTheme(darkTheme = effectiveDarkTheme, themeAccent = selectedThemeAccent) {
                PureRustTubeApp(
                    repository = repository,
                    accountSessionManager = accountSessionManager,
                    isDarkTheme = effectiveDarkTheme,
                    onToggleDarkTheme = { darkThemeOverride = !effectiveDarkTheme },
                    onSetDarkTheme = { darkThemeOverride = it },
                    selectedThemeAccent = selectedThemeAccent,
                    onSelectThemeAccent = { accent ->
                        selectedThemeAccent = accent
                        appPrefs.edit().putString("app_theme_accent", accent.key).apply()
                    },
                    onSetFullscreenOrientation = { fullscreen -> setFullscreenMode(fullscreen) },
                    autoPlayFirstRequested = intent?.getBooleanExtra("auto_play_first", false) == true,
                    serviceProvider = { playbackService ?: PurePlaybackService.activeInstance }
                )
            }
        }
    }

    private fun requestBackgroundPlaybackPermissionsIfNeeded() {
        // 1. Android 13+ requires POST_NOTIFICATIONS so the Foreground Media Service notification stays active
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
            }
        }
        // 2. Request ignoring battery optimizations once so OS / Samsung Doze never kills screen-off playback
        val prefs = getSharedPreferences("purerust_tube_prefs", Context.MODE_PRIVATE)
        val alreadyPrompted = prefs.getBoolean("battery_opt_prompted", false)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (!alreadyPrompted && pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
            prefs.edit().putBoolean("battery_opt_prompted", true).apply()
            runCatching {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
    }

    private fun setFullscreenMode(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onResume() {
        super.onResume()
        // Automatically restore Video playback when user returns to app or unlocks screen
        (playbackService ?: PurePlaybackService.activeInstance)?.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        // Automatically continue Audio-Only in background when app is minimized or screen turns off
        (playbackService ?: PurePlaybackService.activeInstance)?.onAppBackgrounded()
    }

    override fun onDestroy() {
        if (isServiceBound) {
            runCatching { unbindService(serviceConnection) }
            isServiceBound = false
        }
        super.onDestroy()
    }
}

@Composable
private fun PureRustTubeApp(
    repository: InnerTubeRepository,
    accountSessionManager: AccountSessionManager,
    isDarkTheme: Boolean,
    onToggleDarkTheme: () -> Unit,
    onSetDarkTheme: (Boolean) -> Unit,
    selectedThemeAccent: OneUiThemeAccent,
    onSelectThemeAccent: (OneUiThemeAccent) -> Unit,
    onSetFullscreenOrientation: (Boolean) -> Unit,
    autoPlayFirstRequested: Boolean = false,
    serviceProvider: () -> PurePlaybackService?
) {
    val colors = LocalOneUiColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val playerState by PurePlaybackService.playerUiState.collectAsState()
    val accountSession by accountSessionManager.sessionFlow.collectAsState()
    val watchHistory by repository.watchHistory.collectAsState()
    val recentSearches by repository.recentSearches.collectAsState()
    val likedVideos by repository.likedVideos.collectAsState()
    val watchLaterVideos by repository.watchLaterVideos.collectAsState()
    val favoriteMusicVideos by repository.favoriteMusicVideos.collectAsState()
    val focusMusicVideos by repository.focusMusicVideos.collectAsState()
    val subscribedChannelKeys by repository.subscribedChannelKeys.collectAsState()

    val likedVideoIds = remember(likedVideos) { likedVideos.map { it.videoId }.toSet() }
    val watchLaterIds = remember(watchLaterVideos) { watchLaterVideos.map { it.videoId }.toSet() }
    val favoriteMusicIds = remember(favoriteMusicVideos) { favoriteMusicVideos.map { it.videoId }.toSet() }
    val focusMusicIds = remember(focusMusicVideos) { focusMusicVideos.map { it.videoId }.toSet() }

    var selectedTab by remember { mutableStateOf(OneUiNavTab.DISCOVER) }
    var showWatchScreen by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var shortsReselectSignal by remember { mutableStateOf(0) }
    val uiPrefs = remember(context) {
        context.getSharedPreferences("purerust_tube_prefs", Context.MODE_PRIVATE)
    }
    var floatingButtonOnLeft by remember {
        mutableStateOf(uiPrefs.getBoolean("floating_button_on_left", false))
    }

    // Channel Detail Overlay State
    var showChannelScreen by remember { mutableStateOf(false) }
    var activeChannelInfo by remember { mutableStateOf<ChannelInfo?>(null) }
    var isLoadingChannel by remember { mutableStateOf(false) }

    // Save-to-Playlist Picker Dialog State
    var saveDialogTarget by remember { mutableStateOf<FeedItem?>(null) }

    // Curated Library Playlists State (live YouTube tracks for Nhạc & MV yêu thích / Nhạc tập trung làm việc)
    var curatedFavoriteMusic by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var curatedFocusMusic by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var isLoadingCuratedPlaylist by remember { mutableStateOf(false) }

    fun updateFullscreen(fullscreen: Boolean) {
        isFullscreen = fullscreen
        onSetFullscreenOrientation(fullscreen)
    }

    // Tie both the displayed feed and YouTube's opaque topic tokens to this login.
    val accountKey = remember(accountSession.rawCookieHeader, accountSession.authUserIndex, accountSession.isAuthenticated) { Any() }
    val feedItems = remember(accountKey) { mutableStateListOf<FeedItem>() }
    var homeTopics by remember(accountKey) { mutableStateOf(listOf(HomeTopic.ALL)) }
    var feedError by remember(accountKey) { mutableStateOf<String?>(null) }
    var displayedFeed by remember(accountKey) { mutableStateOf<String?>(null) }
    val shortsItems = remember { mutableStateListOf<ShortVideoItem>() }
    val hiddenVideoIds = remember(accountKey) { mutableStateListOf<String>() }

    var searchQuery by remember(accountKey) { mutableStateOf("") }
    var committedSearchQuery by remember(accountKey) { mutableStateOf("") }
    var searchSubmitNonce by remember(accountKey) { mutableStateOf(0) }
    var categorySelectNonce by remember(accountKey) { mutableStateOf(0) }
    var selectedCategory by remember(accountKey) { mutableStateOf(HomeTopic.ALL.label) }
    val searchKey = remember(accountKey, committedSearchQuery, searchSubmitNonce, categorySelectNonce) { Any() }
    var nextSearchPage by remember(searchKey) { mutableStateOf<SearchCursor?>(null) }
    var pageRequest by remember(searchKey) { mutableStateOf(0) }
    var refinements by remember(searchKey) { mutableStateOf(emptyList<String>()) }
    var isLoadingFeed by remember(accountKey) { mutableStateOf(true) }
    var isLoadingShorts by remember { mutableStateOf(false) }
    var didAutoPlayFirst by remember { mutableStateOf(false) }
    var relatedUpNext by remember(accountKey) { mutableStateOf<List<FeedItem>>(emptyList()) }

    val discoverListState = rememberLazyListState()
    val discoverAppBarState = rememberOneUiAppBarState()
    val libraryListState = rememberLazyListState()
    val libraryAppBarState = rememberOneUiAppBarState()
    val accountListState = rememberLazyListState()
    val accountAppBarState = rememberOneUiAppBarState()

    var snackbarMessage by remember { mutableStateOf<String?>(null) }

    fun showSnackbar(message: String) {
        snackbarMessage = message
    }

    LaunchedEffect(snackbarMessage) {
        if (snackbarMessage != null) {
            delay(3000L)
            snackbarMessage = null
        }
    }

    // Automatically fetch real YouTube Account Avatar, Name & Handle when signed in
    LaunchedEffect(accountKey) {
        if (accountSession.isAuthenticated && accountSession.accountAvatarUrl.isBlank()) {
            repository.fetchAccountProfile(accountSession)?.let { enriched ->
                accountSessionManager.updateProfileInfo(
                    accountName = enriched.accountLabel,
                    accountEmail = enriched.accountEmail,
                    avatarUrl = enriched.accountAvatarUrl
                )
            }
        }
    }

    // Load real playable YouTube Shorts when user enters the Shorts tab; pause previous video & resume on exit
    LaunchedEffect(selectedTab, accountSession.isAuthenticated) {
        if (selectedTab == OneUiNavTab.SHORTS) {
            serviceProvider()?.enterShortsMode()
            if (shortsItems.isEmpty() && !isLoadingShorts) {
                isLoadingShorts = true
                val loadedShorts = repository.fetchShortsFeed(session = accountSession, forceRefresh = false)
                shortsItems.clear()
                shortsItems.addAll(loadedShorts)
                isLoadingShorts = false
            }
        } else {
            serviceProvider()?.stopShortPlayback()
        }
    }

    // Debounce typing: only commit search after 1s pause (or immediately clear when empty)
    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            committedSearchQuery = ""
        } else {
            delay(1000L)
            committedSearchQuery = trimmed
        }
    }

    // Sync watch-screen visibility with playback service:
    // Minimizing to Mini-Player disables video decoding seamlessly (0ms audio gap) to save battery.
    LaunchedEffect(showWatchScreen) {
        serviceProvider()?.setVideoUiVisible(showWatchScreen)
    }

    LaunchedEffect(playerState.currentItem?.videoId, accountKey) {
        val watching = playerState.currentItem
        if (watching == null || watching.publishedText == "Shorts") {
            relatedUpNext = emptyList()
            return@LaunchedEffect
        }
        relatedUpNext = emptyList()
        val related = repository.fetchRelatedVideosForWatching(
            currentItem = watching,
            session = accountSession,
        )
        if (playerState.currentItem?.videoId == watching.videoId) {
            relatedUpNext = related
            if (related.isNotEmpty()) serviceProvider()?.updateRecommendedUpNext(watching.videoId, related)
        }
    }

    // One cancellable loader for refresh, account switches, filters and search.
    LaunchedEffect(searchKey, selectedCategory, pageRequest) {
        val query = committedSearchQuery.trim()
        val target = if (query.isEmpty()) "topic:$selectedCategory" else "search:$query"
        val cursor = nextSearchPage.takeIf { pageRequest > 0 }
        if (displayedFeed != target) feedItems.clear()
        isLoadingFeed = true
        feedError = null
        if (cursor == null) discoverListState.scrollToItem(0)

        fun loadFailed(signedOut: Boolean) {
            if (signedOut) {
                homeTopics = listOf(HomeTopic.ALL)
                nextSearchPage = null
                refinements = emptyList()
                feedItems.clear()
                feedError = "Phiên YouTube đã hết hạn. Hãy đăng nhập lại trong Tài khoản."
            } else {
                feedError = "Không tải được dữ liệu từ YouTube. Hãy kiểm tra mạng và thử lại."
            }
            if (feedItems.isNotEmpty()) showSnackbar(feedError.orEmpty())
            isLoadingFeed = false
        }

        val loaded = if (query.isNotEmpty()) {
            val page = repository.searchVideos(query, accountSession, cursor)
            if (page == null || page.signedOut) {
                loadFailed(page?.signedOut == true)
                return@LaunchedEffect
            }
            if (cursor == null) {
                repository.recordSearchQuery(query)
                refinements = page.refinements
            }
            nextSearchPage = page.next
            page.items
        } else {
            val topic = homeTopics.firstOrNull { it.label == selectedCategory } ?: HomeTopic.ALL
            val page = repository.fetchHomePage(accountSession, topic)
            if (page == null || page.signedOut) {
                loadFailed(page?.signedOut == true)
                return@LaunchedEffect
            }
            if (page.topics.isNotEmpty()) homeTopics = page.topics
            page.items
        }
        if (cursor == null) feedItems.clear()
        val seen = feedItems.mapTo(hashSetOf()) { it.videoId }
        val visible = loaded.filter { it.videoId !in hiddenVideoIds && seen.add(it.videoId) }
        feedItems.addAll(visible)
        displayedFeed = target
        isLoadingFeed = false
        if (visible.isNotEmpty() && query.isEmpty() && autoPlayFirstRequested && !didAutoPlayFirst) {
            var attempts = 0
            while (serviceProvider() == null && attempts++ < 10) delay(150L)
            val first = visible.first()
            serviceProvider()?.let {
                didAutoPlayFirst = true
                it.playFeedItem(item = first, queue = listOf(first), audioOnly = false)
                showWatchScreen = true
            }
        }
    }

    val hasActiveMiniPlayer = playerState.currentItem != null && selectedTab != OneUiNavTab.SHORTS
    val bottomChromeHeight = if (hasActiveMiniPlayer) 152.dp else 88.dp

    fun refreshDiscoverFeed() {
        committedSearchQuery = searchQuery.trim()
        categorySelectNonce++
    }

    fun watchVideo(item: FeedItem, customQueue: List<FeedItem>? = null) {
        val svc = serviceProvider()
        val hasPlaylistQueue = customQueue != null && customQueue.size > 1
        val targetQueue = customQueue?.takeIf { it.isNotEmpty() } ?: listOf(item)
        if (svc != null) {
            svc.setVideoUiVisible(true)
            svc.playFeedItem(
                item = item,
                queue = targetQueue,
                audioOnly = false,
                preserveQueueOrder = hasPlaylistQueue,
            )
        } else {
            repository.recordPlayedItem(item)
        }
        showWatchScreen = true
    }

    fun openChannel(channelId: String, channelName: String, channelAvatarUrl: String = "") {
        if (channelName.isBlank() && channelId.isBlank()) return
        // Minimize watch screen to Mini-Player so the video keeps playing while browsing the channel
        if (isFullscreen) updateFullscreen(false)
        showWatchScreen = false
        showChannelScreen = true
        activeChannelInfo = ChannelInfo(
            channelId = channelId,
            name = channelName.ifBlank { "Kênh YouTube" },
            avatarUrl = channelAvatarUrl
        )
        isLoadingChannel = true
        scope.launch {
            val loaded = repository.fetchChannelDetails(
                channelId = channelId,
                channelName = channelName,
                fallbackAvatarUrl = channelAvatarUrl,
                session = accountSession
            )
            activeChannelInfo = loaded
            isLoadingChannel = false
        }
    }

    fun toggleLikeVideo(item: FeedItem) {
        val nowLiked = repository.toggleLikeVideo(item)
        showSnackbar(if (nowLiked) "Đã thêm vào Video đã thích" else "Đã bỏ khỏi Video đã thích")
    }

    fun toggleSubscribeChannel(channelId: String, channelName: String) {
        val nowSub = repository.toggleSubscribeChannel(channelId, channelName)
        showSnackbar(
            if (nowSub) "Đã đăng ký kênh ${channelName.ifBlank { "này" }}"
            else "Đã hủy đăng ký kênh ${channelName.ifBlank { "này" }}"
        )
    }

    fun shareChannel(info: ChannelInfo) {
        val url = if (info.channelId.startsWith("UC")) {
            "https://www.youtube.com/channel/${info.channelId}"
        } else if (info.handle.startsWith("@")) {
            "https://www.youtube.com/${info.handle}"
        } else {
            "https://www.youtube.com/results?search_query=${Uri.encode(info.name)}"
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, info.name)
            putExtra(Intent.EXTRA_TEXT, "${info.name}\n$url")
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ kênh"))
        }.onFailure {
            showSnackbar("Không thể mở menu chia sẻ")
        }
    }

    fun saveToWatchLater(item: FeedItem) {
        val added = repository.addVideoToPlaylist(LibraryPlaylistId.WATCH_LATER, item)
        if (added) {
            showSnackbar("Đã lưu \"${item.title}\" vào Xem sau")
        } else {
            showSnackbar("Video đã có trong danh sách Xem sau")
        }
    }

    fun togglePlaylistItem(playlistId: LibraryPlaylistId, item: FeedItem) {
        val added = repository.toggleVideoInPlaylist(playlistId, item)
        showSnackbar(
            if (added) "Đã lưu vào \"${playlistId.title}\""
            else "Đã xóa khỏi \"${playlistId.title}\""
        )
    }

    fun loadCuratedPlaylist(playlistId: LibraryPlaylistId, forceRefresh: Boolean) {
        scope.launch {
            isLoadingCuratedPlaylist = true
            val loaded = repository.fetchCuratedPlaylistVideos(
                playlistId = playlistId,
                session = accountSession,
                forceRefresh = forceRefresh
            )
            when (playlistId) {
                LibraryPlaylistId.FAVORITE_MUSIC -> curatedFavoriteMusic = loaded
                LibraryPlaylistId.FOCUS_MUSIC -> curatedFocusMusic = loaded
                else -> Unit
            }
            isLoadingCuratedPlaylist = false
        }
    }

    fun addVideoToQueue(item: FeedItem) {
        val svc = serviceProvider()
        if (svc != null) {
            val pos = svc.addToQueue(item)
            showSnackbar("Đã thêm vào cuối hàng đợi (#$pos)")
        } else {
            showSnackbar("Trình phát chưa sẵn sàng")
        }
    }

    fun shareVideo(item: FeedItem) {
        val shareUrl = "https://youtu.be/${item.videoId}"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, "${item.title}\n$shareUrl")
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ video"))
        }.onFailure {
            showSnackbar("Không thể mở menu chia sẻ")
        }
    }

    fun downloadVideo(item: FeedItem) {
        showSnackbar("Đang chuẩn bị tải xuống \"${item.title}\"...")
        scope.launch {
            val result = repository.fetchPlayerBundle(
                videoId = item.videoId,
                session = accountSession,
                fallbackItem = item
            )
            result.onSuccess { bundle ->
                val targetTrack = bundle.muxedStreams.firstOrNull { !it.url.contains(".m3u8", ignoreCase = true) }
                    ?: bundle.bestVideoStream
                    ?: bundle.bestAudioStream
                val url = targetTrack?.url
                if (url.isNullOrBlank()) {
                    showSnackbar("Không tìm thấy luồng tải xuống cho video này")
                    return@onSuccess
                }
                val safeName = item.title
                    .replace(Regex("""[^\p{L}\p{N}\s._-]"""), "_")
                    .trim()
                    .take(48)
                    .ifBlank { item.videoId }
                val ext = if (targetTrack.isAudioOnly) "m4a" else "mp4"
                val ua = InnerTubeRepository.userAgentForStreamUrl(url)
                runCatching {
                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val req = DownloadManager.Request(Uri.parse(url))
                        .setTitle(item.title)
                        .setDescription("Đang tải từ Tube")
                        .addRequestHeader("User-Agent", ua)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$safeName.$ext")
                    dm.enqueue(req)
                    showSnackbar("Đang tải xuống vào thư mục Downloads")
                }.onFailure {
                    showSnackbar("Không thể bắt đầu tải xuống: ${it.message ?: "Lỗi hệ thống"}")
                }
            }.onFailure {
                showSnackbar("Không thể lấy liên kết tải xuống cho video này")
            }
        }
    }

    fun hideVideo(item: FeedItem) {
        if (item.videoId !in hiddenVideoIds) {
            hiddenVideoIds.add(item.videoId)
        }
        feedItems.removeAll { it.videoId == item.videoId }
        showSnackbar("Đã ẩn \"${item.title}\"")
    }

    fun reportVideo(item: FeedItem, reason: String) {
        if (item.videoId !in hiddenVideoIds) {
            hiddenVideoIds.add(item.videoId)
        }
        feedItems.removeAll { it.videoId == item.videoId }
        showSnackbar("Đã gửi báo cáo ($reason)")
    }

    val bottomNavFocusRequester = remember { FocusRequester() }
    var isBottomNavFocused by remember { mutableStateOf(false) }

    // On Android TV / D-pad remote: pressing BACK while browsing content jumps focus
    // straight to the Bottom Navigation Bar so user can easily switch tabs with Left/Right.
    // Pressing BACK a second time while already on the Bottom Nav exits normally.
    BackHandler(enabled = !showWatchScreen && !showChannelScreen && saveDialogTarget == null && !isBottomNavFocused) {
        runCatching { bottomNavFocusRequester.requestFocus() }
    }

    // Request initial focus on Bottom Nav when starting in non-touch (TV remote) mode
    LaunchedEffect(Unit) {
        delay(250L)
        runCatching { bottomNavFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && !showWatchScreen && !showChannelScreen && saveDialogTarget == null) {
                    when (keyEvent.key) {
                        Key.Menu -> {
                            runCatching { bottomNavFocusRequester.requestFocus() }
                            true
                        }
                        Key.ChannelUp, Key.PageUp -> {
                            val tabs = OneUiNavTab.entries
                            selectedTab = tabs[(tabs.indexOf(selectedTab) + 1) % tabs.size]
                            true
                        }
                        Key.ChannelDown, Key.PageDown -> {
                            val tabs = OneUiNavTab.entries
                            selectedTab = tabs[(tabs.indexOf(selectedTab) - 1 + tabs.size) % tabs.size]
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(200),
            label = "ytOneUiTabs"
        ) { tab ->
            when (tab) {
                OneUiNavTab.DISCOVER -> {
                    HomeMusicScreen(
                        feedItems = feedItems,
                        isLoading = isLoadingFeed,
                        accountSession = accountSession,
                        searchChips = if (committedSearchQuery.isBlank()) recentSearches else refinements,
                        showingSearch = committedSearchQuery.isNotBlank(),
                        hasMoreResults = nextSearchPage != null && searchQuery.trim() == committedSearchQuery,
                        onLoadMore = { if (!isLoadingFeed && nextSearchPage != null) pageRequest++ },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onSearchSubmit = { submitted ->
                            val q = submitted.trim()
                            searchQuery = q
                            committedSearchQuery = q
                            searchSubmitNonce++
                        },
                        categories = homeTopics.map { it.label },
                        feedError = feedError,
                        selectedCategory = selectedCategory,
                        onSelectCategory = { cat ->
                            searchQuery = ""
                            committedSearchQuery = ""
                            selectedCategory = cat
                            categorySelectNonce++
                        },
                        listState = discoverListState,
                        appBarState = discoverAppBarState,
                        onWatchVideo = { watchVideo(it) },
                        onOpenChannel = { cid, cname, cavatar -> openChannel(cid, cname, cavatar) },
                        onAddToQueue = { addVideoToQueue(it) },
                        onSaveToWatchLater = { saveDialogTarget = it },
                        onDownloadVideo = { downloadVideo(it) },
                        onShareVideo = { shareVideo(it) },
                        onHideVideo = { hideVideo(it) },
                        onReportVideo = { item, reason -> reportVideo(item, reason) },
                        isDarkTheme = isDarkTheme,
                        onToggleDarkTheme = onToggleDarkTheme,
                        onRefreshFeed = { refreshDiscoverFeed() },
                        floatingButtonOnLeft = floatingButtonOnLeft,
                        onSetFloatingButtonOnLeft = { onLeft ->
                            floatingButtonOnLeft = onLeft
                            uiPrefs.edit().putBoolean("floating_button_on_left", onLeft).apply()
                            showSnackbar(
                                if (onLeft) "Đã chuyển nút nổi sang bên trái"
                                else "Đã chuyển nút nổi sang bên phải"
                            )
                        },
                        bottomChromeHeight = bottomChromeHeight
                    )
                }

                OneUiNavTab.SHORTS -> {
                    ShortsScreen(
                        shorts = shortsItems,
                        isLoading = isLoadingShorts,
                        playerState = playerState,
                        likedVideoIds = likedVideoIds,
                        subscribedChannelKeys = subscribedChannelKeys,
                        exoPlayerProvider = { PurePlaybackService.getSharedPlayer() },
                        onPlayShort = { shortFeedItem, queue ->
                            serviceProvider()?.playFeedItem(
                                item = shortFeedItem,
                                queue = queue,
                                audioOnly = false,
                                isShort = true
                            )
                        },
                        onPrefetchShorts = { upcoming ->
                            repository.prewarmShortStreams(upcoming, accountSession)
                        },
                        onTogglePlayPause = { serviceProvider()?.togglePlayPause() },
                        onRefreshShorts = {
                            scope.launch {
                                isLoadingShorts = true
                                val refreshed = repository.fetchShortsFeed(
                                    session = accountSession,
                                    forceRefresh = true
                                )
                                shortsItems.clear()
                                shortsItems.addAll(refreshed)
                                isLoadingShorts = false
                                showSnackbar("Đã làm mới YouTube Shorts")
                            }
                        },
                        onToggleLikeShort = { shortItem ->
                            toggleLikeVideo(shortItem.toShortFeedItem())
                        },
                        onToggleSubscribeShort = { shortItem ->
                            toggleSubscribeChannel(shortItem.channelId, shortItem.channelName)
                        },
                        onOpenChannel = { cid, cname -> openChannel(cid, cname) },
                        onShareShort = { shortItem -> shareVideo(shortItem.toShortFeedItem()) },
                        onShowMessage = { showSnackbar(it) },
                        reselectSignal = shortsReselectSignal,
                        bottomChromeHeight = 88.dp
                    )
                }

                OneUiNavTab.LIBRARY -> {
                    LibraryBackgroundScreen(
                        watchHistory = watchHistory,
                        likedVideos = likedVideos,
                        watchLaterVideos = watchLaterVideos,
                        favoriteMusicVideos = favoriteMusicVideos,
                        focusMusicVideos = focusMusicVideos,
                        curatedFavoriteMusic = curatedFavoriteMusic,
                        curatedFocusMusic = curatedFocusMusic,
                        isLoadingCurated = isLoadingCuratedPlaylist,
                        onLoadCuratedPlaylist = { plId, force -> loadCuratedPlaylist(plId, force) },
                        listState = libraryListState,
                        appBarState = libraryAppBarState,
                        onWatchVideo = { item, queue -> watchVideo(item, queue) },
                        onAddToQueue = { addVideoToQueue(it) },
                        onSaveToPlaylist = { saveDialogTarget = it },
                        onDownloadVideo = { downloadVideo(it) },
                        onShareVideo = { shareVideo(it) },
                        onRemoveFromPlaylist = { plId, item ->
                            repository.removeVideoFromPlaylist(plId, item.videoId)
                            showSnackbar("Đã xóa khỏi \"${plId.title}\"")
                        },
                        floatingButtonOnLeft = floatingButtonOnLeft,
                        bottomChromeHeight = bottomChromeHeight
                    )
                }

                OneUiNavTab.ACCOUNT -> {
                    AccountEngineScreen(
                        session = accountSession,
                        accountSessionManager = accountSessionManager,
                        selectedQuality = playerState.selectedQuality,
                        listState = accountListState,
                        appBarState = accountAppBarState,
                        isDarkTheme = isDarkTheme,
                        onToggleDarkTheme = onSetDarkTheme,
                        selectedThemeAccent = selectedThemeAccent,
                        onSelectThemeAccent = { accent ->
                            onSelectThemeAccent(accent)
                            showSnackbar("Đã đổi màu chủ đề: ${accent.label}")
                        },
                        onToggleWatchHistorySync = { enabled ->
                            accountSessionManager.setWatchHistorySyncEnabled(enabled)
                            showSnackbar(
                                if (enabled) "Đã bật đồng bộ lịch sử xem" else "Đã tắt đồng bộ lịch sử xem"
                            )
                        },
                        onSelectDefaultQuality = { q ->
                            serviceProvider()?.setSelectedQuality(q)
                            showSnackbar("Chất lượng mặc định: $q")
                        },
                        onWebViewCookiesExtracted = {
                            showSnackbar("Đã đăng nhập tài khoản YouTube thành công")
                        },
                        onSignOut = {
                            accountSessionManager.signOut()
                            showSnackbar("Đã đăng xuất tài khoản")
                        },
                        bottomChromeHeight = bottomChromeHeight
                    )
                }
            }
        }

        // Channel Details & Videos Overlay (sits above tabs, below NowPlayingSheet & Bottom Chrome)
        val activeChannelKey = activeChannelInfo?.let { it.channelId.ifBlank { it.name } }.orEmpty()
        ChannelDetailScreen(
            visible = showChannelScreen,
            channelInfo = activeChannelInfo,
            isLoading = isLoadingChannel,
            isSubscribed = activeChannelInfo?.let {
                repository.isChannelSubscribed(it.channelId, it.name) || activeChannelKey.trim().lowercase() in subscribedChannelKeys
            } == true,
            onToggleSubscribe = {
                activeChannelInfo?.let { toggleSubscribeChannel(it.channelId, it.name) }
            },
            onShareChannel = { shareChannel(it) },
            onDismiss = { showChannelScreen = false },
            onWatchVideo = { video, channelQueue -> watchVideo(video, channelQueue) },
            onAddToQueue = { addVideoToQueue(it) },
            onSaveToPlaylist = { saveDialogTarget = it },
            onDownloadVideo = { downloadVideo(it) },
            onShareVideo = { shareVideo(it) },
            onHideVideo = { hideVideo(it) },
            onReportVideo = { item, reason -> reportVideo(item, reason) },
            floatingButtonOnLeft = floatingButtonOnLeft,
            bottomChromeHeight = bottomChromeHeight,
        )

        // Bottom Floating Chrome: Compact Mini-Player (Now Bar) + 4-Tab Floating Pill Bottom Nav
        // Hidden while keyboard is open so the Search Bar sits directly above the keyboard!
        val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!isImeVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val activeItem = playerState.currentItem
                if (activeItem != null && selectedTab != OneUiNavTab.SHORTS) {
                    OneUiNowBar(
                        title = activeItem.title,
                        artist = activeItem.channelName,
                        isPlaying = playerState.isPlaying,
                        pastelTag = activeItem.categoryPastel,
                        onExpandSheet = { showWatchScreen = true },
                        onTogglePlayPause = { serviceProvider()?.togglePlayPause() },
                        onNextTrack = { serviceProvider()?.skipToNext() },
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )
                }

                OneUiFloatingPillBottomNav(
                    selectedTab = selectedTab,
                    onTabSelected = { newTab ->
                        showChannelScreen = false
                        selectedTab = newTab
                    },
                    onTabReselected = { tab ->
                        showChannelScreen = false
                        scope.launch {
                            when (tab) {
                                OneUiNavTab.DISCOVER -> {
                                    val isAtTop = discoverListState.firstVisibleItemIndex == 0 &&
                                        discoverListState.firstVisibleItemScrollOffset == 0
                                    if (isAtTop) {
                                        discoverAppBarState.expand()
                                        refreshDiscoverFeed()
                                    } else {
                                        discoverListState.animateScrollToItem(0)
                                        discoverAppBarState.expand()
                                    }
                                }
                                OneUiNavTab.SHORTS -> {
                                    shortsReselectSignal++
                                }
                                OneUiNavTab.LIBRARY -> {
                                    libraryListState.animateScrollToItem(0)
                                    libraryAppBarState.expand()
                                }
                                OneUiNavTab.ACCOUNT -> {
                                    accountListState.animateScrollToItem(0)
                                    accountAppBarState.expand()
                                }
                            }
                        }
                    },
                    focusRequester = bottomNavFocusRequester,
                    onFocusStateChanged = { isBottomNavFocused = it }
                )
            }
        }

        // Full YouTube-style Watch Video Screen:
        // Keep queued items ahead of YouTube recommendations.
        val upNext = remember(
            playerState.queue,
            playerState.currentIndex,
            relatedUpNext,
            hiddenVideoIds.toList(),
            playerState.currentItem?.videoId,
        ) {
            val currentId = playerState.currentItem?.videoId
            val queuedUpcoming = if (playerState.queue.isNotEmpty()) {
                playerState.queue.drop((playerState.currentIndex + 1).coerceAtMost(playerState.queue.size))
            } else {
                emptyList()
            }
            val seen = HashSet<String>().apply {
                if (currentId != null) add(currentId)
                hiddenVideoIds.forEach { add(it) }
                queuedUpcoming.forEach { add(it.videoId) }
            }
            queuedUpcoming.filterNot { it.videoId in hiddenVideoIds } + relatedUpNext.filter { seen.add(it.videoId) }
        }
        val currentPlayingItem = playerState.currentItem
        val isCurrentLiked = currentPlayingItem != null && currentPlayingItem.videoId in likedVideoIds
        val isCurrentSaved = currentPlayingItem != null && (
            currentPlayingItem.videoId in watchLaterIds ||
                currentPlayingItem.videoId in favoriteMusicIds ||
                currentPlayingItem.videoId in focusMusicIds
            )
        val isCurrentSubscribed = currentPlayingItem != null && run {
            val cid = currentPlayingItem.channelId.ifBlank { playerState.currentBundle?.channelId.orEmpty() }
            val cidKey = cid.trim().lowercase()
            val nameKey = currentPlayingItem.channelName.trim().lowercase()
            (cidKey.isNotBlank() && cidKey in subscribedChannelKeys) ||
                (nameKey.isNotBlank() && nameKey in subscribedChannelKeys)
        }

        NowPlayingSheet(
            visible = showWatchScreen,
            isFullscreen = isFullscreen,
            onToggleFullscreen = { updateFullscreen(it) },
            playerState = playerState,
            upNextItems = upNext,
            isLiked = isCurrentLiked,
            isSaved = isCurrentSaved,
            isSubscribed = isCurrentSubscribed,
            exoPlayerProvider = { PurePlaybackService.getSharedPlayer() },
            onDismiss = {
                if (isFullscreen) {
                    updateFullscreen(false)
                }
                showWatchScreen = false
            },
            onTogglePlayPause = { serviceProvider()?.togglePlayPause() },
            onSeekBy = { deltaMs -> serviceProvider()?.seekBy(deltaMs) },
            onSkipPrevious = { serviceProvider()?.skipToPrevious() },
            onSkipNext = { serviceProvider()?.skipToNext() },
            onSeekToFraction = { frac ->
                val targetMs = (playerState.durationMs * frac).toLong().coerceAtLeast(0L)
                serviceProvider()?.seekTo(targetMs)
            },
            onSelectSpeed = { spd ->
                serviceProvider()?.setPlaybackSpeed(spd)
                showSnackbar("Tốc độ phát: ${spd}x")
            },
            onToggleCaptions = { enabled ->
                serviceProvider()?.setCaptionsEnabled(enabled)
            },
            onSelectSleepTimer = { mins ->
                serviceProvider()?.setSleepTimer(mins)
            },
            onSelectQuality = { q ->
                serviceProvider()?.setSelectedQuality(q)
                showSnackbar("Chất lượng: $q")
            },
            onSelectUpNext = { next -> watchVideo(next) },
            onToggleLike = { toggleLikeVideo(it) },
            onToggleSubscribe = { item ->
                val cid = item.channelId.ifBlank { playerState.currentBundle?.channelId.orEmpty() }
                toggleSubscribeChannel(cid, item.channelName)
            },
            onShareVideo = { shareVideo(it) },
            onSaveToPlaylist = { saveDialogTarget = it },
            onOpenChannel = { cid, cname, cavatar -> openChannel(cid, cname, cavatar) },
            onAddToQueue = { addVideoToQueue(it) },
            onDownloadVideo = { downloadVideo(it) },
            onHideVideo = { hideVideo(it) },
            onReportVideo = { item, reason -> reportVideo(item, reason) },
            onRetry = { serviceProvider()?.retryPlayback() },
            onShowMessage = { showSnackbar(it) }
        )

        // Save-to-Playlist Picker Dialog (works from NowPlayingSheet, Home, Channel & Library)
        SaveToPlaylistDialog(
            target = saveDialogTarget,
            watchLaterIds = watchLaterIds,
            favoriteMusicIds = favoriteMusicIds,
            focusMusicIds = focusMusicIds,
            onTogglePlaylist = { plId, item -> togglePlaylistItem(plId, item) },
            onDismiss = { saveDialogTarget = null }
        )

        // Pill Snackbar (rendered LAST so it always floats above NowPlayingSheet & ChannelDetailScreen!)
        OneUiPillSnackbar(
            message = snackbarMessage,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (showWatchScreen) 28.dp else bottomChromeHeight + 68.dp)
        )
    }
}
