package com.purerust.tube.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.PlayerUiState
import com.purerust.tube.player.PurePlaybackService
import com.purerust.tube.ui.components.OneUiFocusBlock
import com.purerust.tube.ui.components.OneUiIconButton
import com.purerust.tube.ui.components.OneUiInsetDivider
import com.purerust.tube.ui.components.OneUiLoadingIndicator
import com.purerust.tube.ui.components.OneUiPastelChip
import com.purerust.tube.ui.components.OneUiSectionSubheader
import com.purerust.tube.ui.components.OneUiSwitch
import com.purerust.tube.ui.components.VideoOptionsBottomDialogs
import com.purerust.tube.ui.components.oneUiPressable
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiMotion
import com.purerust.tube.ui.theme.OneUiShapes
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val PlaybackSpeedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
private val SleepTimerOptions = listOf(
    null to "Tắt",
    15 to "15 phút",
    30 to "30 phút",
    45 to "45 phút",
    60 to "60 phút",
    90 to "90 phút",
    120 to "120 phút"
)
private val QualityOptions = listOf("Tự động", "1080p", "720p", "480p", "360p")

/**
 * YouTube-style Watch Video Screen with:
 * - Fullscreen landscape mode toggle (`isFullscreen` + `onToggleFullscreen`)
 * - Smoothly draggable Seek / Progress bar (`isDraggingSeek` + `dragSeekFraction`)
 * - Touch video & drag down to minimize to the bottom Mini-Player bar
 * - Zero horizontal padding on Up-Next suggested video frames
 */
@Composable
fun NowPlayingSheet(
    visible: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    playerState: PlayerUiState,
    upNextItems: List<FeedItem>,
    isLiked: Boolean,
    isSaved: Boolean,
    isSubscribed: Boolean,
    exoPlayerProvider: () -> ExoPlayer?,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekToFraction: (Float) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleCaptions: (Boolean) -> Unit,
    onSelectSleepTimer: (Int?) -> Unit,
    onSelectQuality: (String) -> Unit,
    onSelectUpNext: (FeedItem) -> Unit,
    onToggleLike: (FeedItem) -> Unit,
    onToggleSubscribe: (FeedItem) -> Unit,
    onShareVideo: (FeedItem) -> Unit,
    onSaveToPlaylist: (FeedItem) -> Unit,
    onOpenChannel: (channelId: String, channelName: String, channelAvatarUrl: String) -> Unit,
    onAddToQueue: (FeedItem) -> Unit,
    onDownloadVideo: (FeedItem) -> Unit,
    onHideVideo: (FeedItem) -> Unit,
    onReportVideo: (FeedItem, String) -> Unit,
    onRetry: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val colors = LocalOneUiColors.current
    var controlsVisible by remember { mutableStateOf(true) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var upNextActionTarget by remember { mutableStateOf<FeedItem?>(null) }

    // Smoothly draggable seek bar state
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragSeekFraction by remember { mutableFloatStateOf(0f) }

    // Drag-down on video to minimize to bottom Mini-Player
    var rawDragOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedDragOffsetY by animateFloatAsState(
        targetValue = rawDragOffsetY,
        animationSpec = OneUiMotion.OneUiPressSpring,
        label = "watchSheetDragY"
    )

    BackHandler(enabled = visible) {
        when {
            showSettingsSheet -> showSettingsSheet = false
            isFullscreen -> onToggleFullscreen(false)
            else -> onDismiss()
        }
    }

    // Auto-hide video overlay controls after 3.2s while playing (unless dragging seek bar)
    LaunchedEffect(controlsVisible, playerState.isPlaying, showSettingsSheet, isDraggingSeek) {
        if (controlsVisible && playerState.isPlaying && !showSettingsSheet && !isDraggingSeek) {
            delay(3200L)
            controlsVisible = false
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(180))
    ) {
        val item = playerState.currentItem
        val livePositionMs by PurePlaybackService.playbackPositionMs.collectAsState()
        val sleepTimerRemainingSec by PurePlaybackService.sleepTimerRemainingSec.collectAsState()
        val liveProgress = if (playerState.durationMs > 0L) {
            (livePositionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val displayedProgress = if (isDraggingSeek) dragSeekFraction else liveProgress
        val displayedPositionMs = if (isDraggingSeek) {
            (playerState.durationMs * dragSeekFraction).toLong().coerceAtLeast(0L)
        } else {
            livePositionMs
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, animatedDragOffsetY.roundToInt()) }
                .background(if (isFullscreen) Color.Black else colors.canvas)
                .then(if (isFullscreen) Modifier else Modifier.statusBarsPadding())
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Top 16:9 (or Fullscreen) YouTube Video Player Container
                val videoModifier = if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }

                Box(
                    modifier = videoModifier
                        .background(Color.Black)
                        .pointerInput(isFullscreen) {
                            detectVerticalDragGestures(
                                onDragStart = { rawDragOffsetY = 0f },
                                onDragEnd = {
                                    if (!isFullscreen && rawDragOffsetY > 180f) {
                                        rawDragOffsetY = 0f
                                        onDismiss()
                                    } else {
                                        rawDragOffsetY = 0f
                                    }
                                },
                                onDragCancel = { rawDragOffsetY = 0f },
                                onVerticalDrag = { change, dragAmount ->
                                    if (!isFullscreen) {
                                        val next = (rawDragOffsetY + dragAmount).coerceAtLeast(0f)
                                        if (next > 0f) {
                                            change.consume()
                                            rawDragOffsetY = next
                                        }
                                    }
                                }
                            )
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { controlsVisible = !controlsVisible }
                ) {
                    val player = exoPlayerProvider()
                    val lifecycleOwner = LocalLifecycleOwner.current
                    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

                    // Smooth lifecycle binding: keep PlayerView surface attached without double detach/reattach stutter
                    DisposableEffect(lifecycleOwner, player) {
                        val observer = LifecycleEventObserver { _, event ->
                            val pv = playerViewRef ?: return@LifecycleEventObserver
                            when (event) {
                                Lifecycle.Event.ON_PAUSE -> pv.onPause()
                                Lifecycle.Event.ON_RESUME -> {
                                    pv.onResume()
                                    val activePlayer = exoPlayerProvider()
                                    if (activePlayer != null && pv.player !== activePlayer) {
                                        pv.player = activePlayer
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

                    // Smoothly resume PlayerView when returning from background Audio-Only without tearing down Surface
                    LaunchedEffect(playerState.isAudioOnlyBackground, visible) {
                        if (visible && !playerState.isAudioOnlyBackground) {
                            val pv = playerViewRef
                            val activePlayer = exoPlayerProvider()
                            if (pv != null && activePlayer != null) {
                                pv.onResume()
                                if (pv.player !== activePlayer) {
                                    pv.player = activePlayer
                                }
                            }
                        }
                    }

                    if (player != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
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
                    } else if (item != null) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Loading Spinner while resolving / buffering stream
                    if (playerState.isBuffering) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.42f)),
                            contentAlignment = Alignment.Center
                        ) {
                            OneUiLoadingIndicator(size = 46.dp)
                        }
                    }

                    // Clean Error + Retry Overlay if stream failed
                    if (!playerState.isBuffering && playerState.errorMessage != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = playerState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .oneUiPressable(shape = OneUiShapes.Pill, onClick = onRetry)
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

                    // CC Caption overlay when enabled
                    if (playerState.captionsEnabled && item != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = if (controlsVisible) 56.dp else 16.dp, start = 20.dp, end = 20.dp)
                                .clip(OneUiShapes.Small)
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "♪ ${item.title} ♪",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // YouTube-style Interactive Overlay Controls
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(180)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f))
                        ) {
                            // Top Bar: Minimize/Exit Fullscreen + Title (in fullscreen) + CC + Settings
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    OverlayPlayerIconButton(
                                        icon = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Thu nhỏ xuống dưới",
                                        onClick = {
                                            if (isFullscreen) {
                                                onToggleFullscreen(false)
                                            } else {
                                                onDismiss()
                                            }
                                        }
                                    )
                                    if (isFullscreen && item != null) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    if (playerState.playbackSpeed != 1.0f) {
                                        Box(
                                            modifier = Modifier
                                                .clip(OneUiShapes.Pill)
                                                .background(Color.White.copy(alpha = 0.22f))
                                                .clickable { showSettingsSheet = true }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "${playerState.playbackSpeed}x",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White
                                            )
                                        }
                                    }
                                    if (sleepTimerRemainingSec != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(OneUiShapes.Pill)
                                                .background(colors.accent.copy(alpha = 0.85f))
                                                .clickable { showSettingsSheet = true }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = formatTimerBadge(sleepTimerRemainingSec!!),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White
                                            )
                                        }
                                    }
                                    OverlayPlayerIconButton(
                                        icon = if (playerState.captionsEnabled) {
                                            Icons.Rounded.ClosedCaption
                                        } else {
                                            Icons.Rounded.ClosedCaptionOff
                                        },
                                        contentDescription = "Phụ đề (CC)",
                                        tint = if (playerState.captionsEnabled) Color(0xFF3E9EFF) else Color.White,
                                        onClick = {
                                            onToggleCaptions(!playerState.captionsEnabled)
                                            onShowMessage(
                                                if (!playerState.captionsEnabled) "Đã bật phụ đề (CC)"
                                                else "Đã tắt phụ đề"
                                            )
                                        }
                                    )
                                    OverlayPlayerIconButton(
                                        icon = Icons.Rounded.Settings,
                                        contentDescription = "Cài đặt phát",
                                        onClick = { showSettingsSheet = true }
                                    )
                                }
                            }

                            // Center Playback Controls: Prev / -10s / Play-Pause / +10s / Next
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                OverlayPlayerIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Bài trước",
                                    onClick = onSkipPrevious
                                )
                                OverlayPlayerIconButton(
                                    icon = Icons.Rounded.Replay10,
                                    contentDescription = "Tua lùi 10 giây",
                                    onClick = { onSeekBy(-10_000L) }
                                )
                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .oneUiPressable(shape = CircleShape, scaleDown = 0.90f) {
                                            onTogglePlayPause()
                                        }
                                        .background(Color.Black.copy(alpha = 0.58f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playerState.isPlaying) "Tạm dừng" else "Phát",
                                        tint = Color.White,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                                OverlayPlayerIconButton(
                                    icon = Icons.Rounded.Forward10,
                                    contentDescription = "Tua tới 10 giây",
                                    onClick = { onSeekBy(10_000L) }
                                )
                                OverlayPlayerIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Bài tiếp theo",
                                    onClick = onSkipNext
                                )
                            }

                            // Bottom Bar: Timestamp + Draggable Seek Bar + Fullscreen Toggle Button
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${formatDurationMs(displayedPositionMs)} / ${formatDurationMs(playerState.durationMs)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = playerState.selectedQuality,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                        OverlayPlayerIconButton(
                                            icon = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                            contentDescription = if (isFullscreen) "Thoát toàn màn hình" else "Toàn màn hình",
                                            onClick = { onToggleFullscreen(!isFullscreen) }
                                        )
                                    }
                                }
                                Slider(
                                    value = displayedProgress,
                                    onValueChange = { newFrac ->
                                        isDraggingSeek = true
                                        dragSeekFraction = newFrac.coerceIn(0f, 1f)
                                    },
                                    onValueChangeFinished = {
                                        onSeekToFraction(dragSeekFraction)
                                        isDraggingSeek = false
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color(0xFFFF0033),
                                        activeTrackColor = Color(0xFFFF0033),
                                        inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(28.dp)
                                )
                            }
                        }
                    }
                }

                // 2. Scrollable YouTube Video Details + Zero-Padding Up Next Recommendations (hidden in Fullscreen)
                if (!isFullscreen) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(top = 0.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Video Title, Channel & Action Pills
                        item(key = "watch_meta") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.focusBlock)
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Text(
                                    text = item?.title ?: "Đang phát video",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 23.sp
                                    ),
                                    color = colors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = listOfNotNull(
                                        item?.viewsText?.takeIf { it.isNotBlank() },
                                        item?.publishedText?.takeIf { it.isNotBlank() }
                                    ).joinToString(" • ").ifBlank { "Đang phát video" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                // Clickable Channel Row (opens Channel Info & Videos) + Subscribe Pill
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val tone = colors.pastelForTag(item?.categoryPastel ?: "blue")
                                    val effectiveChannelId = item?.channelId?.takeIf { it.isNotBlank() }
                                        ?: playerState.currentBundle?.channelId.orEmpty()
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .oneUiPressable(shape = OneUiShapes.Control, scaleDown = 0.98f) {
                                                if (item != null) {
                                                    onOpenChannel(
                                                        effectiveChannelId,
                                                        item.channelName,
                                                        item.channelAvatarUrl
                                                    )
                                                }
                                            }
                                            .padding(vertical = 4.dp, horizontal = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(tone.container),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = (item?.channelName ?: "Y").take(1).uppercase(),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = tone.ink
                                            )
                                            if (!item?.channelAvatarUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = item?.channelAvatarUrl,
                                                    contentDescription = item?.channelName,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(CircleShape)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = item?.channelName ?: "YouTube",
                                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = "Xem kênh",
                                                    tint = colors.textTertiary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Text(
                                                text = "Nhấn để xem thông tin & video của kênh",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .oneUiPressable(shape = OneUiShapes.Pill) {
                                                if (item != null) onToggleSubscribe(item)
                                            }
                                            .background(
                                                if (isSubscribed) colors.controlSubtle else colors.textPrimary,
                                                OneUiShapes.Pill
                                            )
                                            .padding(horizontal = 16.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = if (isSubscribed) "Đã đăng ký" else "Đăng ký",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isSubscribed) colors.textPrimary else colors.focusBlock
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // YouTube-style Action Pills Row: Thích, Chia sẻ, Lưu, Tốc độ, Hẹn giờ
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item {
                                        WatchActionPill(
                                            icon = Icons.Rounded.ThumbUp,
                                            label = if (isLiked) "Đã thích" else "Thích",
                                            highlighted = isLiked,
                                            onClick = { if (item != null) onToggleLike(item) }
                                        )
                                    }
                                    item {
                                        WatchActionPill(
                                            icon = Icons.Rounded.Share,
                                            label = "Chia sẻ",
                                            onClick = { if (item != null) onShareVideo(item) }
                                        )
                                    }
                                    item {
                                        WatchActionPill(
                                            icon = if (isSaved) Icons.Rounded.BookmarkAdded else Icons.AutoMirrored.Rounded.PlaylistAdd,
                                            label = if (isSaved) "Đã lưu" else "Lưu",
                                            highlighted = isSaved,
                                            onClick = { if (item != null) onSaveToPlaylist(item) }
                                        )
                                    }
                                    item {
                                        WatchActionPill(
                                            icon = Icons.Rounded.Speed,
                                            label = "${playerState.playbackSpeed}x",
                                            highlighted = playerState.playbackSpeed != 1.0f,
                                            onClick = { showSettingsSheet = true }
                                        )
                                    }
                                    item {
                                        WatchActionPill(
                                            icon = Icons.Rounded.Timer,
                                            label = sleepTimerRemainingSec?.let { formatTimerBadge(it) } ?: "Hẹn giờ",
                                            highlighted = sleepTimerRemainingSec != null,
                                            onClick = { showSettingsSheet = true }
                                        )
                                    }
                                }
                            }
                        }

                        // Up Next Suggested Videos (Zero Padding on Video Thumbnail, exact YouTube layout)
                        if (upNextItems.isNotEmpty()) {
                            item(key = "up_next_header") {
                                OneUiSectionSubheader(title = "Video tiếp theo")
                            }
                            items(upNextItems.take(10), key = { "upnext_${it.videoId}" }) { nextItem ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.focusBlock)
                                        .oneUiPressable(
                                            shape = RectangleShape,
                                            scaleDown = 0.99f
                                        ) { onSelectUpNext(nextItem) }
                                ) {
                                    // Edge-to-edge 16:9 thumbnail with 0dp padding
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f)
                                            .background(colors.controlSubtle)
                                    ) {
                                        AsyncImage(
                                            model = nextItem.thumbnailUrl,
                                            contentDescription = nextItem.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(10.dp)
                                                .clip(OneUiShapes.Small)
                                                .background(Color.Black.copy(alpha = 0.78f))
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = nextItem.durationText,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 11.sp
                                                ),
                                                color = Color.White
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        val nextTone = colors.pastelForTag(nextItem.categoryPastel)
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .oneUiPressable(shape = CircleShape, scaleDown = 0.92f) {
                                                    onOpenChannel(
                                                        nextItem.channelId,
                                                        nextItem.channelName,
                                                        nextItem.channelAvatarUrl
                                                    )
                                                }
                                                .background(nextTone.container, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = nextItem.channelName.take(1).uppercase(),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = nextTone.ink
                                            )
                                            if (nextItem.channelAvatarUrl.isNotBlank()) {
                                                AsyncImage(
                                                    model = nextItem.channelAvatarUrl,
                                                    contentDescription = nextItem.channelName,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(CircleShape)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = nextItem.title,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    lineHeight = 20.sp
                                                ),
                                                color = colors.textPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = listOfNotNull(
                                                    nextItem.channelName.takeIf { it.isNotBlank() },
                                                    nextItem.viewsText.takeIf { it.isNotBlank() },
                                                    nextItem.publishedText.takeIf { it.isNotBlank() }
                                                ).joinToString(" • "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OneUiIconButton(
                                            icon = Icons.Rounded.MoreVert,
                                            contentDescription = "Tùy chọn video",
                                            onClick = { upNextActionTarget = nextItem },
                                            size = 38.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Bottom-Anchored YouTube Playback Settings Sheet (Speed, Captions, Sleep Timer, Quality)
            AnimatedVisibility(
                visible = showSettingsSheet,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.scrimOverlay)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showSettingsSheet = false },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .navigationBarsPadding()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            ),
                        shape = OneUiShapes.Dialog,
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairlineBorder),
                        shadowElevation = 18.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(OneUiShapes.Pill)
                                    .background(colors.textTertiary.copy(alpha = 0.35f))
                            )

                            Text(
                                text = "Tùy chọn phát video",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )

                            // Playback Speed
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Speed, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Tốc độ phát (${playerState.playbackSpeed}x)",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.textPrimary
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(PlaybackSpeedOptions) { spd ->
                                        OneUiPastelChip(
                                            label = if (spd == 1.0f) "Chuẩn" else "${spd}x",
                                            pastelTone = colors.pastelForTag("blue"),
                                            selected = playerState.playbackSpeed == spd,
                                            onClick = { onSelectSpeed(spd) }
                                        )
                                    }
                                }
                            }

                            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)

                            // Captions (CC)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.ClosedCaption, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                                    Column {
                                        Text(
                                            text = "Phụ đề (Caption / CC)",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = if (playerState.captionsEnabled) "Tiếng Việt / Tự động" else "Đang tắt",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                                OneUiSwitch(
                                    checked = playerState.captionsEnabled,
                                    onCheckedChange = onToggleCaptions
                                )
                            }

                            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)

                            // Sleep Timer
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Timer, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Hẹn giờ tắt",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.textPrimary
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(SleepTimerOptions) { (mins, label) ->
                                        val remSec = sleepTimerRemainingSec
                                        val selected = (mins == null && remSec == null) ||
                                            (mins != null && remSec != null &&
                                                (remSec + 59) / 60 == mins)
                                        OneUiPastelChip(
                                            label = label,
                                            pastelTone = colors.pastelForTag("lavender"),
                                            selected = selected,
                                            onClick = {
                                                onSelectSleepTimer(mins)
                                                onShowMessage(
                                                    if (mins == null) "Đã tắt hẹn giờ"
                                                    else "Sẽ tự động dừng phát sau $mins phút"
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)

                            // Quality
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.HighQuality, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Chất lượng video",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.textPrimary
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(QualityOptions) { q ->
                                        OneUiPastelChip(
                                            label = q,
                                            pastelTone = colors.pastelForTag("mint"),
                                            selected = playerState.selectedQuality == q,
                                            onClick = { onSelectQuality(q) }
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .oneUiPressable(shape = OneUiShapes.Pill) { showSettingsSheet = false }
                                    .background(colors.controlSubtle, OneUiShapes.Pill),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Rounded.Check, null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Xong",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 4. Bottom-Anchored 3-Dot Action Menu for Up-Next Suggested Videos
    VideoOptionsBottomDialogs(
        target = upNextActionTarget,
        onDismiss = { upNextActionTarget = null },
        onAddToQueue = onAddToQueue,
        onSaveToPlaylist = onSaveToPlaylist,
        onDownloadVideo = onDownloadVideo,
        onShareVideo = onShareVideo,
        onHideVideo = onHideVideo,
        onReportVideo = onReportVideo,
    )
}

@Composable
private fun OverlayPlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .oneUiPressable(shape = CircleShape, scaleDown = 0.90f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun WatchActionPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalOneUiColors.current
    Row(
        modifier = Modifier
            .height(36.dp)
            .oneUiPressable(shape = OneUiShapes.Pill, onClick = onClick)
            .background(
                if (highlighted) colors.accentSoft else colors.controlSubtle,
                OneUiShapes.Pill
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlighted) colors.accent else colors.textPrimary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = if (highlighted) colors.accent else colors.textPrimary
        )
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

private fun formatTimerBadge(remainingSec: Int): String {
    val hours = remainingSec / 3600
    val mins = (remainingSec % 3600) / 60
    val secs = remainingSec % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}
