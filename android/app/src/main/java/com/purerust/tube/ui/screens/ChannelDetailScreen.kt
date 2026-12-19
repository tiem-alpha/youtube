package com.purerust.tube.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.purerust.tube.data.ChannelInfo
import com.purerust.tube.data.FeedItem
import com.purerust.tube.ui.components.OneUiFocusBlock
import com.purerust.tube.ui.components.OneUiGoToTopButton
import com.purerust.tube.ui.components.OneUiIconButton
import com.purerust.tube.ui.components.OneUiLoadingIndicator
import com.purerust.tube.ui.components.OneUiSectionSubheader
import com.purerust.tube.ui.components.VideoOptionsBottomDialogs
import com.purerust.tube.ui.components.oneUiPressable
import com.purerust.tube.ui.components.rememberOneUiAppBarState
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiDimens
import com.purerust.tube.ui.theme.OneUiShapes

/**
 * Samsung One UI 7 / 8 Channel Details & Videos Overlay Screen:
 * - Shows channel banner, avatar, name, handle, subscriber count, description & Subscribe button
 * - Lists the channel's uploaded videos with 3-dot vertical action menu on every item
 */
@Composable
fun ChannelDetailScreen(
    visible: Boolean,
    channelInfo: ChannelInfo?,
    isLoading: Boolean,
    isSubscribed: Boolean,
    onToggleSubscribe: () -> Unit,
    onShareChannel: (ChannelInfo) -> Unit,
    onDismiss: () -> Unit,
    onWatchVideo: (FeedItem, List<FeedItem>) -> Unit,
    onAddToQueue: (FeedItem) -> Unit,
    onSaveToPlaylist: (FeedItem) -> Unit,
    onDownloadVideo: (FeedItem) -> Unit,
    onShareVideo: (FeedItem) -> Unit,
    onHideVideo: (FeedItem) -> Unit,
    onReportVideo: (FeedItem, String) -> Unit,
    floatingButtonOnLeft: Boolean = false,
    bottomChromeHeight: Dp,
) {
    val colors = LocalOneUiColors.current
    val listState = rememberLazyListState()
    val appBarState = rememberOneUiAppBarState()
    var expandDescription by remember(channelInfo?.channelId, channelInfo?.name) { mutableStateOf(false) }
    var actionMenuTarget by remember { mutableStateOf<FeedItem?>(null) }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it / 4 }) + fadeIn(tween(200)),
        exit = slideOutVertically(targetOffsetY = { it / 4 }) + fadeOut(tween(160))
    ) {
        val info = channelInfo
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas)
                .statusBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar: Back + Channel Title + Share
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OneUiIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Quay lại",
                        onClick = onDismiss
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = info?.name ?: "Thông tin kênh",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (info != null) {
                        OneUiIconButton(
                            icon = Icons.Rounded.Share,
                            contentDescription = "Chia sẻ kênh",
                            onClick = { onShareChannel(info) }
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = bottomChromeHeight + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Channel Header Focus Block
                    item(key = "channel_header") {
                        OneUiFocusBlock(
                            modifier = Modifier.padding(horizontal = OneUiDimens.ScreenHorizontalMargin),
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            if (!info?.bannerUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = info?.bannerUrl,
                                    contentDescription = info?.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(104.dp)
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(colors.pastelBlue.container),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = (info?.name ?: "K").take(1).uppercase(),
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = colors.pastelBlue.ink
                                        )
                                        if (!info?.avatarUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = info?.avatarUrl,
                                                contentDescription = info?.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(CircleShape)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(14.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = info?.name ?: "Đang tải kênh...",
                                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val metaLine = listOfNotNull(
                                            info?.handle?.takeIf { it.isNotBlank() },
                                            info?.subscriberCountText?.takeIf { it.isNotBlank() },
                                            info?.videoCountText?.takeIf { it.isNotBlank() }
                                        ).joinToString(" • ")
                                        if (metaLine.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (!info?.description.isNullOrBlank()) {
                                    Text(
                                        text = info?.description.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = if (expandDescription) 12 else 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { expandDescription = !expandDescription }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .oneUiPressable(shape = OneUiShapes.Pill, onClick = onToggleSubscribe)
                                            .background(
                                                if (isSubscribed) colors.controlSubtle else colors.textPrimary,
                                                OneUiShapes.Pill
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isSubscribed) "Đã đăng ký" else "Đăng ký kênh",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isSubscribed) colors.textPrimary else colors.focusBlock
                                        )
                                    }

                                    if (!info?.videos.isNullOrEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .height(42.dp)
                                                .oneUiPressable(shape = OneUiShapes.Pill) {
                                                    val vids = info?.videos.orEmpty()
                                                    if (vids.isNotEmpty()) onWatchVideo(vids.first(), vids)
                                                }
                                                .background(colors.accent, OneUiShapes.Pill)
                                                .padding(horizontal = 18.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                tint = colors.onAccent,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Phát tất cả",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.onAccent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Videos Section Header
                    item(key = "channel_videos_header") {
                        OneUiSectionSubheader(
                            title = "Video của kênh",
                            trailing = {
                                if (!isLoading && info != null) {
                                    Text(
                                        text = "${info.videos.size} video",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accent
                                    )
                                }
                            }
                        )
                    }

                    if (isLoading) {
                        item(key = "channel_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OneUiLoadingIndicator(size = 40.dp)
                                    Text(
                                        text = "Đang tải video của kênh...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    } else if (info?.videos.isNullOrEmpty()) {
                        item(key = "channel_empty") {
                            OneUiFocusBlock(
                                modifier = Modifier.padding(horizontal = OneUiDimens.ScreenHorizontalMargin),
                                contentPadding = PaddingValues(24.dp)
                            ) {
                                Text(
                                    text = "Chưa tải được video từ kênh này",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    } else {
                        val videos = info?.videos.orEmpty()
                        items(videos, key = { "ch_${it.videoId}" }) { video ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.focusBlock)
                                    .oneUiPressable(shape = RectangleShape, scaleDown = 0.99f) {
                                        onWatchVideo(video, videos)
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(colors.controlSubtle)
                                ) {
                                    AsyncImage(
                                        model = video.thumbnailUrl,
                                        contentDescription = video.title,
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
                                            text = video.durationText,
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = video.title,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                lineHeight = 20.sp
                                            ),
                                            color = colors.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = listOfNotNull(
                                                video.viewsText.takeIf { it.isNotBlank() },
                                                video.publishedText.takeIf { it.isNotBlank() }
                                            ).joinToString(" • ").ifBlank { video.channelName },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OneUiIconButton(
                                        icon = Icons.Rounded.MoreVert,
                                        contentDescription = "Tùy chọn video",
                                        onClick = { actionMenuTarget = video },
                                        size = 38.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OneUiGoToTopButton(
                listState = listState,
                appBarState = appBarState,
                showAfterIndex = 4,
                autoFadeDelayMs = 2800L,
                modifier = Modifier
                    .align(if (floatingButtonOnLeft) Alignment.BottomStart else Alignment.BottomEnd)
                    .padding(
                        start = if (floatingButtonOnLeft) 20.dp else 0.dp,
                        end = if (floatingButtonOnLeft) 0.dp else 20.dp,
                        bottom = bottomChromeHeight + 16.dp
                    )
            )
        }
    }

    VideoOptionsBottomDialogs(
        target = actionMenuTarget,
        onDismiss = { actionMenuTarget = null },
        onAddToQueue = onAddToQueue,
        onSaveToPlaylist = onSaveToPlaylist,
        onDownloadVideo = onDownloadVideo,
        onShareVideo = onShareVideo,
        onHideVideo = onHideVideo,
        onReportVideo = onReportVideo,
    )
}
