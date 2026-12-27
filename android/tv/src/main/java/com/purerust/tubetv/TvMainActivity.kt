package com.purerust.tubetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.purerust.tube.auth.AccountSessionManager
import com.purerust.tube.auth.YouTubeWebViewLogin
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.HomeTopic
import com.purerust.tube.data.InnerTubeRepository
import com.purerust.tube.data.LibraryPlaylistId
import com.purerust.tube.data.YouTubeAccountSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val TvCanvas = Color(0xFF0F0F0F)
private val TvSidebarBg = Color(0xFF161616)
private val TvCardBg = Color(0xFF1C1C1C)
private val TvChipBg = Color(0xFF272727)
private val TvRed = Color(0xFFFF0000)
private val TvTextPrimary = Color(0xFFF1F1F1)
private val TvTextSecondary = Color(0xFFAAAAAA)

private enum class TvNavSection(val label: String, val icon: ImageVector) {
    SEARCH("Tìm kiếm", Icons.Rounded.Search),
    HOME("Trang chủ", Icons.Rounded.Home),
    MUSIC("Âm nhạc", Icons.Rounded.MusicNote),
    LIBRARY("Thư viện", Icons.Rounded.VideoLibrary),
    ACCOUNT("Tài khoản", Icons.Rounded.AccountCircle)
}

/**
 * Classic YouTube Android TV edition — Ad-Free, 100% Foreground-Only (NO background service).
 */
class TvMainActivity : ComponentActivity() {

    private lateinit var repository: InnerTubeRepository
    private lateinit var accountSessionManager: AccountSessionManager
    private lateinit var tvPlayer: TvPlayerController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repository = InnerTubeRepository.getInstance().also { it.initContext(applicationContext) }
        accountSessionManager = AccountSessionManager.getInstance(applicationContext)
        tvPlayer = TvPlayerController(this, repository, accountSessionManager)

        setContent {
            ClassicYouTubeTvApp(
                repository = repository,
                accountSessionManager = accountSessionManager,
                tvPlayer = tvPlayer
            )
        }
    }

    override fun onStop() {
        super.onStop()
        // Strictly NO background playback: pause immediately when leaving app or turning off TV
        tvPlayer.pauseForBackground()
    }

    override fun onDestroy() {
        tvPlayer.release()
        super.onDestroy()
    }
}

@Composable
private fun ClassicYouTubeTvApp(
    repository: InnerTubeRepository,
    accountSessionManager: AccountSessionManager,
    tvPlayer: TvPlayerController
) {
    val scope = rememberCoroutineScope()
    val accountSession by accountSessionManager.sessionFlow.collectAsState()
    val playerState by tvPlayer.state.collectAsState()
    val watchHistory by repository.watchHistory.collectAsState()
    val likedVideos by repository.likedVideos.collectAsState()
    val watchLaterVideos by repository.watchLaterVideos.collectAsState()
    val recentSearches by repository.recentSearches.collectAsState()

    val likedIds = remember(likedVideos) { likedVideos.map { it.videoId }.toSet() }
    val watchLaterIds = remember(watchLaterVideos) { watchLaterVideos.map { it.videoId }.toSet() }

    var activeSection by remember { mutableStateOf(TvNavSection.HOME) }
    var isSidebarFocused by remember { mutableStateOf(false) }
    val sidebarFocusRequester = remember { FocusRequester() }

    val homeFeed = remember { mutableStateListOf<FeedItem>() }
    var homeTopics by remember { mutableStateOf(listOf(HomeTopic.ALL)) }
    var selectedTopic by remember { mutableStateOf(HomeTopic.ALL) }
    var isLoadingHome by remember { mutableStateOf(true) }
    var homeError by remember { mutableStateOf<String?>(null) }

    val musicFeed = remember { mutableStateListOf<FeedItem>() }
    var isLoadingMusic by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    val searchResults = remember { mutableStateListOf<FeedItem>() }
    var isSearching by remember { mutableStateOf(false) }

    var showWebViewLogin by remember { mutableStateOf(false) }

    fun loadHome(topic: HomeTopic = selectedTopic, forceRefresh: Boolean = false) {
        scope.launch {
            isLoadingHome = true
            homeError = null
            try {
                val page = repository.fetchHomePage(accountSession, topic)
                if (page != null && page.items.isNotEmpty()) {
                    if (page.topics.isNotEmpty() && topic == HomeTopic.ALL) {
                        homeTopics = page.topics
                    }
                    homeFeed.clear()
                    homeFeed.addAll(page.items)
                } else {
                    // YouTube returns empty FEwhat_to_watch when signed out; load live trending/popular Vietnamese videos
                    val fallbackQuery = if (topic == HomeTopic.ALL) {
                        "video nổi bật Việt Nam MV nhạc trẻ giải trí"
                    } else {
                        topic.label
                    }
                    val searchFallback = repository.searchVideos(fallbackQuery, accountSession)
                    if (searchFallback != null && searchFallback.items.isNotEmpty()) {
                        homeFeed.clear()
                        homeFeed.addAll(searchFallback.items)
                    } else {
                        homeError = "Chưa tải được danh sách video. Kiểm tra mạng hoặc thử làm mới."
                    }
                }
            } catch (e: Exception) {
                homeError = "Lỗi tải video: ${e.message ?: "Không rõ"}"
            } finally {
                isLoadingHome = false
            }
        }
    }

    fun loadMusic(forceRefresh: Boolean = false) {
        scope.launch {
            isLoadingMusic = true
            try {
                val page = repository.searchVideos(
                    query = "nhạc trẻ MV official hot nhất",
                    session = accountSession
                )
                if (page != null) {
                    musicFeed.clear()
                    musicFeed.addAll(page.items)
                }
            } catch (_: Exception) {
            } finally {
                isLoadingMusic = false
            }
        }
    }

    fun runSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        repository.recordSearchQuery(q)
        scope.launch {
            isSearching = true
            try {
                val page = repository.searchVideos(
                    query = q,
                    session = accountSession
                )
                if (page != null) {
                    searchResults.clear()
                    searchResults.addAll(page.items)
                }
            } catch (_: Exception) {
            } finally {
                isSearching = false
            }
        }
    }

    LaunchedEffect(accountSession.isAuthenticated, accountSession.rawCookieHeader) {
        loadHome(HomeTopic.ALL, forceRefresh = true)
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

    LaunchedEffect(activeSection) {
        if (activeSection == TvNavSection.MUSIC && musicFeed.isEmpty()) {
            loadMusic()
        }
    }

    // Focus Home item on startup so TV user immediately sees the classic sidebar cursor
    LaunchedEffect(Unit) {
        delay(200L)
        runCatching { sidebarFocusRequester.requestFocus() }
    }

    // Pressing BACK while in right content jumps cleanly to the Left Sidebar (classic YouTube TV UX!)
    BackHandler(enabled = playerState.currentItem == null && !showWebViewLogin && !isSidebarFocused) {
        runCatching { sidebarFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvCanvas)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Classic Left Collapsible Sidebar Rail
            val sidebarWidth by animateDpAsState(
                targetValue = if (isSidebarFocused) 224.dp else 76.dp,
                label = "tvSidebarWidth"
            )

            Column(
                modifier = Modifier
                    .width(sidebarWidth)
                    .fillMaxHeight()
                    .background(TvSidebarBg)
                    .padding(vertical = 24.dp)
                    .focusGroup()
                    .onFocusChanged { isSidebarFocused = it.hasFocus },
                horizontalAlignment = Alignment.Start
            ) {
                // Brand badge at top of rail
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(TvRed),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Tube TV",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    if (isSidebarFocused) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Tube TV",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))

                TvNavSection.entries.forEach { section ->
                    val isSelected = section == activeSection
                    val interactionSource = remember { MutableInteractionSource() }
                    val isFocused by interactionSource.collectIsFocusedAsState()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .then(
                                if (isSelected) Modifier.focusRequester(sidebarFocusRequester)
                                else Modifier
                            )
                            .background(
                                when {
                                    isFocused -> Color.White
                                    isSelected -> Color.White.copy(alpha = 0.10f)
                                    else -> Color.Transparent
                                }
                            )
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) {
                                activeSection = section
                            }
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Classic red indicator bar on selected tab
                        if (isSelected && !isFocused) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(24.dp)
                                    .background(TvRed, RoundedCornerShape(99.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Icon(
                            imageVector = section.icon,
                            contentDescription = section.label,
                            tint = when {
                                isFocused -> Color.Black
                                isSelected -> Color.White
                                else -> TvTextSecondary
                            },
                            modifier = Modifier.size(26.dp)
                        )
                        if (isSidebarFocused) {
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = section.label,
                                color = when {
                                    isFocused -> Color.Black
                                    isSelected -> Color.White
                                    else -> TvTextSecondary
                                },
                                fontSize = 16.sp,
                                fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Right Main Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(TvCanvas)
            ) {
                when (activeSection) {
                    TvNavSection.HOME -> {
                        TvHomeGridScreen(
                            title = "Trang chủ",
                            topics = homeTopics,
                            selectedTopic = selectedTopic,
                            onSelectTopic = { topic ->
                                selectedTopic = topic
                                loadHome(topic, forceRefresh = false)
                            },
                            items = homeFeed,
                            isLoading = isLoadingHome,
                            errorText = homeError,
                            onRefresh = { loadHome(selectedTopic, forceRefresh = true) },
                            onPlayVideo = { item -> tvPlayer.playVideo(item, homeFeed.toList()) }
                        )
                    }

                    TvNavSection.MUSIC -> {
                        TvHomeGridScreen(
                            title = "Âm nhạc & MV",
                            topics = emptyList(),
                            selectedTopic = HomeTopic.ALL,
                            onSelectTopic = {},
                            items = musicFeed,
                            isLoading = isLoadingMusic,
                            errorText = if (!isLoadingMusic && musicFeed.isEmpty()) "Chưa tải được danh sách nhạc." else null,
                            onRefresh = { loadMusic(forceRefresh = true) },
                            onPlayVideo = { item -> tvPlayer.playVideo(item, musicFeed.toList()) }
                        )
                    }

                    TvNavSection.SEARCH -> {
                        TvSearchScreen(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onSubmit = { runSearch(it) },
                            recentSearches = recentSearches,
                            results = searchResults,
                            isSearching = isSearching,
                            onPlayVideo = { item -> tvPlayer.playVideo(item, searchResults.toList()) }
                        )
                    }

                    TvNavSection.LIBRARY -> {
                        TvLibraryScreen(
                            watchHistory = watchHistory,
                            likedVideos = likedVideos,
                            watchLaterVideos = watchLaterVideos,
                            onPlayVideo = { item, queue -> tvPlayer.playVideo(item, queue) }
                        )
                    }

                    TvNavSection.ACCOUNT -> {
                        TvAccountScreen(
                            session = accountSession,
                            onOpenLogin = { showWebViewLogin = true },
                            onSignOut = { accountSessionManager.signOut() }
                        )
                    }
                }
            }
        }

        // Full-Screen Foreground TV Player Overlay
        if (playerState.currentItem != null) {
            val activeId = playerState.currentItem?.videoId.orEmpty()
            TvPlayerOverlay(
                exoPlayer = tvPlayer.exoPlayer,
                state = playerState,
                isLiked = activeId in likedIds,
                isWatchLater = activeId in watchLaterIds,
                onTogglePlayPause = { tvPlayer.togglePlayPause() },
                onSeekBy = { tvPlayer.seekBy(it) },
                onPrevious = { tvPlayer.playPrevious() },
                onNext = { tvPlayer.playNext() },
                onCycleQuality = { tvPlayer.cycleQuality() },
                onToggleLike = {
                    playerState.currentItem?.let { repository.toggleLikeVideo(it) }
                },
                onToggleWatchLater = {
                    playerState.currentItem?.let {
                        repository.toggleVideoInPlaylist(LibraryPlaylistId.WATCH_LATER, it)
                    }
                },
                onSelectVideo = { next -> tvPlayer.playVideo(next, playerState.relatedVideos) },
                onClose = { tvPlayer.stopPlayback() }
            )
        }

        // Google Sign-In Dialog
        if (showWebViewLogin) {
            Dialog(
                onDismissRequest = { showWebViewLogin = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    YouTubeWebViewLogin(
                        accountSessionManager = accountSessionManager,
                        onCookiesExtracted = { showWebViewLogin = false },
                        onDismiss = { showWebViewLogin = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHomeGridScreen(
    title: String,
    topics: List<HomeTopic>,
    selectedTopic: HomeTopic,
    onSelectTopic: (HomeTopic) -> Unit,
    items: List<FeedItem>,
    isLoading: Boolean,
    errorText: String?,
    onRefresh: () -> Unit,
    onPlayVideo: (FeedItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 22.dp)
    ) {
        // Header + Refresh button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = TvTextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            TvActionPill(
                icon = Icons.Rounded.Refresh,
                label = "Làm mới",
                onClick = onRefresh
            )
        }

        if (topics.size > 1) {
            Spacer(Modifier.height(14.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 16.dp)
            ) {
                items(topics, key = { it.label }) { topic ->
                    TvTopicChip(
                        label = topic.label,
                        selected = topic.label == selectedTopic.label,
                        onClick = { onSelectTopic(topic) }
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        when {
            isLoading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = TvRed, strokeWidth = 4.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("Đang tải video từ YouTube...", color = TvTextSecondary, fontSize = 16.sp)
                    }
                }
            }
            errorText != null && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorText, color = TvTextSecondary, fontSize = 16.sp)
                        Spacer(Modifier.height(16.dp))
                        TvActionPill(icon = Icons.Rounded.Refresh, label = "Thử lại", onClick = onRefresh)
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items, key = { it.videoId }) { video ->
                        ClassicTvVideoCard(
                            item = video,
                            onClick = { onPlayVideo(video) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    recentSearches: List<String>,
    results: List<FeedItem>,
    isSearching: Boolean,
    onPlayVideo: (FeedItem) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var inputFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 22.dp)
    ) {
        Text(
            text = "Tìm kiếm",
            color = TvTextPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TvCardBg)
                    .border(
                        width = if (inputFocused) 2.5.dp else 1.dp,
                        color = if (inputFocused) Color.White else Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = TvTextSecondary)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("Nhập tên video, bài hát, kênh...", color = TvTextSecondary, fontSize = 16.sp)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                        cursorBrush = SolidColor(TvRed),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            keyboard?.hide()
                            onSubmit(query)
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { inputFocused = it.isFocused }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                                    focusManager.moveFocus(FocusDirection.Down)
                                    true
                                } else false
                            }
                    )
                }
            }

            TvActionPill(
                icon = Icons.Rounded.Search,
                label = "Tìm",
                onClick = {
                    keyboard?.hide()
                    onSubmit(query)
                }
            )
        }

        if (recentSearches.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recentSearches.take(8)) { term ->
                    TvTopicChip(
                        label = term,
                        selected = false,
                        onClick = {
                            onQueryChange(term)
                            onSubmit(term)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        if (isSearching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = TvRed)
            }
        } else if (results.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nhập từ khóa rồi bấm Tìm để xem kết quả YouTube", color = TvTextSecondary, fontSize = 16.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(results, key = { it.videoId }) { video ->
                    ClassicTvVideoCard(item = video, onClick = { onPlayVideo(video) })
                }
            }
        }
    }
}

@Composable
private fun TvLibraryScreen(
    watchHistory: List<FeedItem>,
    likedVideos: List<FeedItem>,
    watchLaterVideos: List<FeedItem>,
    onPlayVideo: (FeedItem, List<FeedItem>) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val activeList = when (selectedTab) {
        0 -> watchHistory
        1 -> likedVideos
        else -> watchLaterVideos
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 22.dp)
    ) {
        Text("Thư viện", color = TvTextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvTopicChip("Lịch sử (${watchHistory.size})", selectedTab == 0) { selectedTab = 0 }
            TvTopicChip("Đã thích (${likedVideos.size})", selectedTab == 1) { selectedTab = 1 }
            TvTopicChip("Xem sau (${watchLaterVideos.size})", selectedTab == 2) { selectedTab = 2 }
        }
        Spacer(Modifier.height(18.dp))

        if (activeList.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Danh sách đang trống", color = TvTextSecondary, fontSize = 16.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(activeList, key = { it.videoId }) { video ->
                    ClassicTvVideoCard(item = video, onClick = { onPlayVideo(video, activeList) })
                }
            }
        }
    }
}

@Composable
private fun TvAccountScreen(
    session: YouTubeAccountSession,
    onOpenLogin: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 28.dp)
    ) {
        Text("Tài khoản", color = TvTextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(24.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(TvCardBg)
                .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2C2C2C)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = TvTextSecondary,
                    modifier = Modifier.size(44.dp)
                )
                if (session.accountAvatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = session.accountAvatarUrl,
                        contentDescription = session.accountLabel,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                }
            }
            Spacer(Modifier.width(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (session.isAuthenticated) session.accountLabel.ifBlank { "Tài khoản YouTube" } else "Chưa đăng nhập",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (session.isAuthenticated) {
                        session.accountEmail.ifBlank { "Đã đồng bộ đề xuất video YouTube của bạn" }
                    } else {
                        "Đăng nhập Google để nhận đề xuất video theo tài khoản YouTube"
                    },
                    color = TvTextSecondary,
                    fontSize = 15.sp
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvActionPill(
                icon = Icons.Rounded.Language,
                label = if (session.isAuthenticated) "Đổi tài khoản Google" else "Đăng nhập Google",
                highlight = true,
                onClick = onOpenLogin
            )
            if (session.isAuthenticated) {
                TvActionPill(
                    icon = Icons.AutoMirrored.Rounded.Logout,
                    label = "Đăng xuất",
                    onClick = onSignOut
                )
            }
        }

        Spacer(Modifier.height(32.dp))
        Text(
            text = "Tube TV • Không quảng cáo • Không chạy ngầm (tự dừng ngay khi thoát app)",
            color = TvTextSecondary,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun ClassicTvVideoCard(
    item: FeedItem,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = if (isFocused) 1.04f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .background(if (isFocused) Color(0xFF262626) else TvCardBg)
            .then(
                if (isFocused) Modifier.border(3.dp, Color.White, RoundedCornerShape(12.dp))
                else Modifier
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF242424))
        ) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (item.durationText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.durationText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (item.channelAvatarUrl.isNotBlank()) {
                AsyncImage(
                    model = item.channelAvatarUrl,
                    contentDescription = item.channelName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF333333))
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(4.dp))
                val meta = buildString {
                    append(item.channelName)
                    if (item.viewsText.isNotBlank()) {
                        append("  •  ")
                        append(item.viewsText)
                    }
                }
                Text(
                    text = meta,
                    color = TvTextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TvTopicChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    isFocused -> Color.White
                    selected -> Color(0xFFE5E5E5)
                    else -> TvChipBg
                }
            )
            .then(
                if (isFocused) Modifier.border(2.dp, TvRed, RoundedCornerShape(999.dp))
                else Modifier
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            color = if (isFocused || selected) Color.Black else TvTextPrimary,
            fontSize = 14.sp,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun TvActionPill(
    icon: ImageVector,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    isFocused -> Color.White
                    highlight -> TvRed
                    else -> TvChipBg
                }
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isFocused) Color.Black else Color.White,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = if (isFocused) Color.Black else Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
