package com.purerust.tube.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.PlayerUiState
import com.purerust.tube.data.ShortVideoItem
import com.purerust.tube.ui.components.OneUiLoadingIndicator
import com.purerust.tube.ui.components.OneUiPullToRefreshIndicator
import com.purerust.tube.ui.components.oneUiPressable
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiShapes
import kotlinx.coroutines.delay

fun ShortVideoItem.toShortFeedItem(): FeedItem = FeedItem(
    videoId = videoId,
    title = title,
    channelName = channelName,
    durationText = "0:59",
    durationSeconds = 59L,
    viewsText = likesText,
    publishedText = "Shorts",
    thumbnailUrl = thumbnailUrl,
    categoryPastel = categoryPastel,
    isMusic = false
)

/**
 * Full-screen YouTube Shorts vertical swipe experience:
 * - Loads real playable YouTube Shorts via InnerTube
 * - Automatically plays the active Short & prefetches upcoming Shorts
 * - Proper PlayerView surface release & lifecycle re-binding (no black screen on swipe or resume)
 * - Buffering & error/retry overlays
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortsScreen(
    shorts: List<ShortVideoItem>,
    isLoading: Boolean,
    playerState: PlayerUiState,
    likedVideoIds: Set<String>,
    subscribedChannelKeys: Set<String>,
    exoPlayerProvider: () -> ExoPlayer?,
    onPlayShort: (FeedItem, List<FeedItem>) -> Unit,
    onPrefetchShorts: (List<FeedItem>) -> Unit,
    onTogglePlayPause: () -> Unit,
    onRefreshShorts: () -> Unit,
    onToggleLikeShort: (ShortVideoItem) -> Unit,
    onToggleSubscribeShort: (ShortVideoItem) -> Unit,
    onOpenChannel: (channelId: String, channelName: String) -> Unit,
    onShareShort: (ShortVideoItem) -> Unit,
    onShowMessage: (String) -> Unit,
    reselectSignal: Int = 0,
    bottomChromeHeight: Dp
) {
    val colors = LocalOneUiColors.current

    if (isLoading && shorts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OneUiLoadingIndicator(size = 44.dp)
                Text(
                    text = "Đang tải YouTube Shorts...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }
        return
    }

    if (shorts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                Text(
                    text = "Không tải được danh sách Shorts",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Box(
                    modifier = Modifier
                        .oneUiPressable(shape = OneUiShapes.Pill, onClick = onRefreshShorts)
                        .background(colors.accent, OneUiShapes.Pill)
                        .padding(horizontal = 22.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Tải lại",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
            }
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { shorts.size })
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var showTapFeedbackIcon by remember { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(isLoading) {
        if (!isLoading) isPullRefreshing = false
    }

    val shortFeedQueue = remember(shorts) { shorts.map { it.toShortFeedItem() } }

    // Tab reselect: if not at first Short -> jump to first Short; if already at first Short -> reload Shorts
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > 0 && shorts.isNotEmpty()) {
            if (pagerState.currentPage > 0) {
                pagerState.animateScrollToPage(0)
            } else {
                onRefreshShorts()
            }
        }
    }

    // Overscroll on first Short (pull down) or last Short (pull up past end) -> reload Shorts & jump to first
    val overscrollThresholdPx = with(density) { 84.dp.toPx() }
    val shortsOverscrollConnection = remember(pagerState, shorts.size, isLoading) {
        var bottomOverscrollPx = 0f
        var topOverscrollPx = 0f
        var triggered = false
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source != NestedScrollSource.UserInput || isLoading || triggered || shorts.isEmpty()) {
                    return Offset.Zero
                }
                if (available.y < 0f && pagerState.currentPage >= shorts.lastIndex) {
                    topOverscrollPx = 0f
                    bottomOverscrollPx += -available.y
                    if (bottomOverscrollPx >= overscrollThresholdPx) {
                        triggered = true
                        bottomOverscrollPx = 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRefreshShorts()
                        scope.launch { pagerState.scrollToPage(0) }
                    }
                } else if (available.y > 0f && pagerState.currentPage == 0) {
                    bottomOverscrollPx = 0f
                    topOverscrollPx += available.y
                    if (topOverscrollPx >= overscrollThresholdPx) {
                        triggered = true
                        topOverscrollPx = 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRefreshShorts()
                    }
                } else {
                    bottomOverscrollPx = 0f
                    topOverscrollPx = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                bottomOverscrollPx = 0f
                topOverscrollPx = 0f
                triggered = false
                return Velocity.Zero
            }
        }
    }

    // Auto-play the active Short & pre-warm the next 3 Shorts (bundles + initial bytes in RAM)
    LaunchedEffect(pagerState.currentPage, shorts) {
        val currentShort = shorts.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        if (playerState.currentItem?.videoId != currentShort.videoId) {
            onPlayShort(currentShort.toShortFeedItem(), shortFeedQueue)
        }
        val upcoming = listOfNotNull(
            shortFeedQueue.getOrNull(pagerState.currentPage + 1),
            shortFeedQueue.getOrNull(pagerState.currentPage + 2),
            shortFeedQueue.getOrNull(pagerState.currentPage + 3)
        )
        if (upcoming.isNotEmpty()) {
            onPrefetchShorts(upcoming)
        }
    }

    LaunchedEffect(showTapFeedbackIcon) {
        if (showTapFeedbackIcon) {
            delay(650L)
            showTapFeedbackIcon = false
        }
    }

    val shortsPullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isPullRefreshing,
        onRefresh = {
            isPullRefreshing = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onRefreshShorts()
        },
        state = shortsPullState,
        indicator = {
            OneUiPullToRefreshIndicator(
                state = shortsPullState,
                isRefreshing = isPullRefreshing,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        },
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(shortsOverscrollConnection)
        ) { page ->
            val shortItem = shorts[page]
            val isCurrentPage = page == pagerState.currentPage
            val isCurrentLoaded = isCurrentPage && playerState.currentItem?.videoId == shortItem.videoId
            val isLiked = shortItem.videoId in likedVideoIds
            val channelKey = shortItem.channelId.ifBlank { shortItem.channelName }.trim().lowercase()
            val isSubscribed = channelKey in subscribedChannelKeys || shortItem.channelName.trim().lowercase() in subscribedChannelKeys

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (isCurrentPage) {
                            onTogglePlayPause()
                            showTapFeedbackIcon = true
                        }
                    }
            ) {
                // Always keep crisp cover thumbnail underneath so there is zero black flash while buffering
                AsyncImage(
                    model = shortItem.thumbnailUrl,
                    contentDescription = shortItem.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Active video surface ONLY on the currently visible page with proper surface cleanup & resume re-bind
                val player = if (isCurrentPage) exoPlayerProvider() else null
                if (isCurrentPage && player != null && !playerState.isAudioOnlyBackground) {
                    val lifecycleOwner = LocalLifecycleOwner.current
                    var playerViewRef by remember(shortItem.videoId) { mutableStateOf<PlayerView?>(null) }

                    DisposableEffect(lifecycleOwner, player, shortItem.videoId) {
                        val observer = LifecycleEventObserver { _, event ->
                            val pv = playerViewRef ?: return@LifecycleEventObserver
                            when (event) {
                                Lifecycle.Event.ON_PAUSE -> pv.onPause()
                                Lifecycle.Event.ON_RESUME -> {
                                    pv.onResume()
                                    val active = exoPlayerProvider()
                                    if (active != null && pv.player !== active) {
                                        pv.player = active
                                    }
                                }
                                else -> Unit
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                        }
                    }

                    var wasAudioOnly by remember(shortItem.videoId) { mutableStateOf(false) }
                    LaunchedEffect(playerState.isAudioOnlyBackground) {
                        if (wasAudioOnly && !playerState.isAudioOnlyBackground) {
                            val pv = playerViewRef
                            val active = exoPlayerProvider()
                            if (pv != null && active != null) {
                                pv.onResume()
                                if (pv.player !== active) {
                                    pv.player = active
                                }
                            }
                        }
                        wasAudioOnly = playerState.isAudioOnlyBackground
                    }

                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                keepScreenOn = playerState.isPlaying
                                this.player = player
                                playerViewRef = this
                            }
                        },
                        update = { view ->
                            playerViewRef = view
                            view.keepScreenOn = playerState.isPlaying
                            if (view.player !== player) view.player = player
                        },
                        onRelease = { view ->
                            view.keepScreenOn = false
                            view.player = null
                            if (playerViewRef === view) playerViewRef = null
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Subtle top & bottom gradient scrims for readability
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(290.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                )

                // Buffering Spinner on active Short (suppressed during pull-to-refresh so only 1 spinner shows)
                if (!isPullRefreshing && isCurrentPage && (!isCurrentLoaded || playerState.isBuffering) && playerState.errorMessage == null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        OneUiLoadingIndicator(size = 38.dp)
                    }
                }

                // Error + Retry Overlay if a Short fails to play
                if (isCurrentLoaded && !playerState.isBuffering && playerState.errorMessage != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(OneUiShapes.Card)
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 22.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = playerState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                        Box(
                            modifier = Modifier
                                .oneUiPressable(shape = OneUiShapes.Pill) {
                                    onPlayShort(shortItem.toShortFeedItem(), shortFeedQueue)
                                }
                                .background(colors.accent, OneUiShapes.Pill)
                                .padding(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Thử lại",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }
                }

                // Top "Shorts" header + Refresh button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Shorts",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp
                        ),
                        color = Color.White
                    )
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .oneUiPressable(shape = CircleShape, scaleDown = 0.90f, onClick = onRefreshShorts)
                            .background(Color.Black.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Làm mới Shorts",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                // Center Play/Pause tap feedback (only when ready & not buffering)
                AnimatedVisibility(
                    visible = isCurrentLoaded && !playerState.isBuffering && playerState.errorMessage == null &&
                        (showTapFeedbackIcon || !playerState.isPlaying),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                // Right-side YouTube Shorts Action Column
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = bottomChromeHeight + 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    ShortActionButton(
                        icon = Icons.Rounded.ThumbUp,
                        label = shortItem.likesText,
                        tint = if (isLiked) Color(0xFF3E9EFF) else Color.White,
                        onClick = { onToggleLikeShort(shortItem) }
                    )
                    ShortActionButton(
                        icon = Icons.AutoMirrored.Rounded.Comment,
                        label = shortItem.commentsText,
                        tint = Color.White,
                        onClick = { onShowMessage("Bình luận (${shortItem.commentsText})") }
                    )
                    ShortActionButton(
                        icon = Icons.Rounded.Share,
                        label = "Chia sẻ",
                        tint = Color.White,
                        onClick = { onShareShort(shortItem) }
                    )
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(OneUiShapes.Inner)
                            .background(Color.White.copy(alpha = 0.2f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.65f), OneUiShapes.Inner),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Bottom-left Channel info + Subscribe pill + Description + Sound
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.78f)
                        .padding(start = 18.dp, bottom = bottomChromeHeight + 22.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .oneUiPressable(shape = OneUiShapes.Pill, scaleDown = 0.96f) {
                                    onOpenChannel(shortItem.channelId, shortItem.channelName)
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF3E9EFF)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = shortItem.channelName.take(1).uppercase(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = shortItem.channelHandle,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .oneUiPressable(shape = OneUiShapes.Pill) {
                                    onToggleSubscribeShort(shortItem)
                                }
                                .background(
                                    if (isSubscribed) Color.White.copy(alpha = 0.22f) else Color.White,
                                    OneUiShapes.Pill
                                )
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (isSubscribed) "Đã đăng ký" else "Đăng ký",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isSubscribed) Color.White else Color.Black
                            )
                        }
                    }

                    Text(
                        text = shortItem.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = shortItem.musicTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.oneUiPressable(shape = OneUiShapes.Control, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.38f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(25.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
