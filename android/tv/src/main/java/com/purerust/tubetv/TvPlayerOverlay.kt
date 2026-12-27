package com.purerust.tubetv

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.purerust.tube.data.FeedItem
import kotlinx.coroutines.delay

private val YtRed = Color(0xFFFF0000)

@OptIn(UnstableApi::class)
@Composable
fun TvPlayerOverlay(
    exoPlayer: ExoPlayer,
    state: TvPlayerUiState,
    isLiked: Boolean,
    isWatchLater: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCycleQuality: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onSelectVideo: (FeedItem) -> Unit,
    onClose: () -> Unit
) {
    val item = state.currentItem ?: return
    var showOsd by remember { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val playBtnFocus = remember { FocusRequester() }

    fun bumpOsd() {
        showOsd = true
        lastInteractionMs = System.currentTimeMillis()
    }

    // Auto-hide OSD after 4.5 seconds of inactivity while playing
    LaunchedEffect(showOsd, lastInteractionMs, state.isPlaying, state.errorMessage) {
        if (showOsd && state.isPlaying && state.errorMessage == null) {
            delay(4500L)
            if (System.currentTimeMillis() - lastInteractionMs >= 4400L) {
                showOsd = false
            }
        }
    }

    LaunchedEffect(showOsd) {
        if (showOsd) {
            delay(60L)
            runCatching { playBtnFocus.requestFocus() }
        }
    }

    BackHandler(enabled = true) {
        onClose()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                lastInteractionMs = System.currentTimeMillis()
                when (keyEvent.key) {
                    Key.MediaPlayPause -> {
                        onTogglePlayPause()
                        bumpOsd()
                        true
                    }
                    Key.MediaFastForward -> {
                        onSeekBy(10_000L)
                        bumpOsd()
                        true
                    }
                    Key.MediaRewind -> {
                        onSeekBy(-10_000L)
                        bumpOsd()
                        true
                    }
                    Key.DirectionLeft -> {
                        if (!showOsd) {
                            onSeekBy(-10_000L)
                            bumpOsd()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionRight -> {
                        if (!showOsd) {
                            onSeekBy(10_000L)
                            bumpOsd()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (!showOsd) {
                            onTogglePlayPause()
                            bumpOsd()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (!showOsd) {
                            bumpOsd()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
    ) {
        // Full-screen 16:9 ExoPlayer surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                view.keepScreenOn = state.isPlaying || state.isBuffering
            },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering spinner
        if (state.isBuffering && state.errorMessage == null) {
            CircularProgressIndicator(
                color = YtRed,
                strokeWidth = 4.dp,
                modifier = Modifier
                    .size(56.dp)
                    .align(Alignment.Center)
            )
        }

        // Error state
        if (state.errorMessage != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xDD141414))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 28.dp, vertical = 20.dp)
            ) {
                Text(
                    text = state.errorMessage,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Classic YouTube Android TV OSD Overlay
        AnimatedVisibility(
            visible = showOsd || state.errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient + Title/Channel
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 40.dp, vertical = 28.dp)
                ) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${item.channelName}  •  ${state.selectedQuality}  •  Bấm BACK để thoát",
                        color = Color(0xFFB8B8B8),
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Bottom gradient + Red Seekbar + Controls + Up Next
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))
                            )
                        )
                        .padding(horizontal = 40.dp, vertical = 24.dp)
                ) {
                    // Time & Classic YouTube Red Progress Bar
                    val progress = if (state.durationMs > 0L) {
                        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatTimeMs(state.positionMs),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = formatTimeMs(state.durationMs),
                            color = Color(0xFFB8B8B8),
                            fontSize = 14.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress)
                                .background(YtRed)
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    // TV Control Buttons Row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvOsdButton(
                            icon = Icons.Rounded.SkipPrevious,
                            label = "Trước",
                            onClick = { bumpOsd(); onPrevious() }
                        )
                        TvOsdButton(
                            icon = Icons.Rounded.Replay10,
                            label = "-10s",
                            onClick = { bumpOsd(); onSeekBy(-10_000L) }
                        )
                        TvOsdButton(
                            icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            label = if (state.isPlaying) "Tạm dừng" else "Phát",
                            isPrimary = true,
                            modifier = Modifier.focusRequester(playBtnFocus),
                            onClick = { bumpOsd(); onTogglePlayPause() }
                        )
                        TvOsdButton(
                            icon = Icons.Rounded.Forward10,
                            label = "+10s",
                            onClick = { bumpOsd(); onSeekBy(10_000L) }
                        )
                        TvOsdButton(
                            icon = Icons.Rounded.SkipNext,
                            label = "Tiếp",
                            onClick = { bumpOsd(); onNext() }
                        )
                        TvOsdButton(
                            icon = Icons.Rounded.HighQuality,
                            label = state.selectedQuality,
                            onClick = { bumpOsd(); onCycleQuality() }
                        )
                        TvOsdButton(
                            icon = Icons.Rounded.ThumbUp,
                            label = if (isLiked) "Đã thích" else "Thích",
                            active = isLiked,
                            onClick = { bumpOsd(); onToggleLike() }
                        )
                        TvOsdButton(
                            icon = Icons.Rounded.WatchLater,
                            label = if (isWatchLater) "Đã lưu" else "Xem sau",
                            active = isWatchLater,
                            onClick = { bumpOsd(); onToggleWatchLater() }
                        )
                    }

                    // Classic Up Next horizontal strip
                    val upNext = state.relatedVideos.take(10)
                    if (upNext.isNotEmpty()) {
                        Spacer(Modifier.height(20.dp))
                        Text(
                            text = "Tiếp theo",
                            color = Color(0xFFD0D0D0),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(end = 24.dp)
                        ) {
                            items(upNext, key = { it.videoId }) { nextItem ->
                                TvUpNextMiniCard(
                                    item = nextItem,
                                    onClick = {
                                        bumpOsd()
                                        onSelectVideo(nextItem)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvOsdButton(
    icon: ImageVector,
    label: String,
    isPrimary: Boolean = false,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Row(
        modifier = modifier
            .graphicsLayer {
                val s = if (isFocused) 1.07f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    isFocused -> Color.White
                    isPrimary -> YtRed
                    active -> Color.White.copy(alpha = 0.24f)
                    else -> Color.White.copy(alpha = 0.12f)
                }
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isFocused) Color.Black else Color.White,
            modifier = Modifier.size(20.dp)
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

@Composable
private fun TvUpNextMiniCard(
    item: FeedItem,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Column(
        modifier = Modifier
            .width(210.dp)
            .graphicsLayer {
                val s = if (isFocused) 1.05f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1A1A1A))
            .then(if (isFocused) Modifier.border(2.5.dp, Color.White, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        AsyncImage(
            model = item.thumbnailUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF282828))
        )
        Text(
            text = item.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
}
