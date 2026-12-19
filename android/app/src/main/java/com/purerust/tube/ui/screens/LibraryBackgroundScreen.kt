package com.purerust.tube.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.LibraryPlaylistId
import com.purerust.tube.ui.components.AmbientPastelMood
import com.purerust.tube.ui.components.OneUiAppBarState
import com.purerust.tube.ui.components.OneUiExpandableScaffold
import com.purerust.tube.ui.components.OneUiFocusBlock
import com.purerust.tube.ui.components.OneUiGoToTopButton
import com.purerust.tube.ui.components.OneUiIconButton
import com.purerust.tube.ui.components.OneUiInsetDivider
import com.purerust.tube.ui.components.OneUiLoadingIndicator
import com.purerust.tube.ui.components.OneUiSectionSubheader
import com.purerust.tube.ui.components.VideoOptionsBottomDialogs
import com.purerust.tube.ui.components.oneUiPressable
import com.purerust.tube.ui.components.rememberOneUiAppBarState
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiDimens
import com.purerust.tube.ui.theme.OneUiShapes

private data class UserPlaylistCard(
    val id: LibraryPlaylistId,
    val title: String,
    val subtitle: String,
    val countLabel: String,
    val pastelTag: String,
    val icon: ImageVector
)

/**
 * Clean YouTube-style Library Screen (Tab 3) styled with Samsung One UI 7 / 8:
 * - Lịch sử xem gần đây (horizontal compact cards)
 * - 4 real functional playlists: Video đã thích, Xem sau, Nhạc & MV yêu thích, Nhạc tập trung làm việc
 * - Tapping any playlist opens its full detail view with Play All, Shuffle, and 3-dot video options
 */
@Composable
fun LibraryBackgroundScreen(
    watchHistory: List<FeedItem>,
    likedVideos: List<FeedItem>,
    watchLaterVideos: List<FeedItem>,
    favoriteMusicVideos: List<FeedItem>,
    focusMusicVideos: List<FeedItem>,
    curatedFavoriteMusic: List<FeedItem>,
    curatedFocusMusic: List<FeedItem>,
    isLoadingCurated: Boolean,
    onLoadCuratedPlaylist: (LibraryPlaylistId, Boolean) -> Unit,
    listState: LazyListState,
    appBarState: OneUiAppBarState,
    onWatchVideo: (FeedItem, List<FeedItem>) -> Unit,
    onAddToQueue: (FeedItem) -> Unit,
    onSaveToPlaylist: (FeedItem) -> Unit,
    onDownloadVideo: (FeedItem) -> Unit,
    onShareVideo: (FeedItem) -> Unit,
    onRemoveFromPlaylist: (LibraryPlaylistId, FeedItem) -> Unit,
    floatingButtonOnLeft: Boolean = false,
    bottomChromeHeight: Dp
) {
    val colors = LocalOneUiColors.current
    var openedPlaylist by remember { mutableStateOf<LibraryPlaylistId?>(null) }
    var actionMenuTarget by remember { mutableStateOf<FeedItem?>(null) }
    var actionMenuRemovePlaylist by remember { mutableStateOf<LibraryPlaylistId?>(null) }

    // Automatically load live curated tracks when opening Music / Focus playlists
    LaunchedEffect(openedPlaylist) {
        val pl = openedPlaylist
        if (pl == LibraryPlaylistId.FAVORITE_MUSIC && curatedFavoriteMusic.isEmpty()) {
            onLoadCuratedPlaylist(pl, false)
        } else if (pl == LibraryPlaylistId.FOCUS_MUSIC && curatedFocusMusic.isEmpty()) {
            onLoadCuratedPlaylist(pl, false)
        }
    }

    val activePlaylist = openedPlaylist
    if (activePlaylist != null) {
        BackHandler(enabled = true) { openedPlaylist = null }

        val userSavedItems = when (activePlaylist) {
            LibraryPlaylistId.LIKED -> likedVideos
            LibraryPlaylistId.WATCH_LATER -> watchLaterVideos
            LibraryPlaylistId.FAVORITE_MUSIC -> favoriteMusicVideos
            LibraryPlaylistId.FOCUS_MUSIC -> focusMusicVideos
        }
        val curatedItems = when (activePlaylist) {
            LibraryPlaylistId.FAVORITE_MUSIC -> curatedFavoriteMusic
            LibraryPlaylistId.FOCUS_MUSIC -> curatedFocusMusic
            else -> emptyList()
        }
        val userSavedIds = remember(userSavedItems) { userSavedItems.map { it.videoId }.toSet() }
        val combinedItems = remember(userSavedItems, curatedItems) {
            val seen = HashSet<String>()
            (userSavedItems + curatedItems).filter { seen.add(it.videoId) }
        }
        val detailListState = rememberLazyListState()
        val detailAppBarState = rememberOneUiAppBarState()
        val tone = colors.pastelForTag(activePlaylist.pastelTag)
        val playlistIcon = when (activePlaylist) {
            LibraryPlaylistId.LIKED -> Icons.Rounded.ThumbUp
            LibraryPlaylistId.WATCH_LATER -> Icons.Rounded.WatchLater
            LibraryPlaylistId.FAVORITE_MUSIC, LibraryPlaylistId.FOCUS_MUSIC -> Icons.AutoMirrored.Rounded.PlaylistPlay
        }
        val isCuratedType = activePlaylist == LibraryPlaylistId.FAVORITE_MUSIC ||
            activePlaylist == LibraryPlaylistId.FOCUS_MUSIC

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas)
                .statusBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OneUiIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Quay lại Thư viện",
                        onClick = { openedPlaylist = null }
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = activePlaylist.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isCuratedType) {
                        OneUiIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Làm mới gợi ý",
                            onClick = { onLoadCuratedPlaylist(activePlaylist, true) }
                        )
                    }
                }

                LazyColumn(
                    state = detailListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = OneUiDimens.ScreenHorizontalMargin,
                        end = OneUiDimens.ScreenHorizontalMargin,
                        top = 6.dp,
                        bottom = bottomChromeHeight + 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Playlist Header Focus Block
                    item(key = "pl_header") {
                        OneUiFocusBlock(contentPadding = PaddingValues(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(OneUiShapes.Inner)
                                        .background(tone.container),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = playlistIcon,
                                        contentDescription = null,
                                        tint = tone.ink,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activePlaylist.title,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = colors.textPrimary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${combinedItems.size} video • ${activePlaylist.subtitle}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }

                            if (combinedItems.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .oneUiPressable(shape = OneUiShapes.Pill) {
                                                onWatchVideo(combinedItems.first(), combinedItems)
                                            }
                                            .background(colors.accent, OneUiShapes.Pill),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = colors.onAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Phát tất cả",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.onAccent
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .oneUiPressable(shape = OneUiShapes.Pill) {
                                                val shuffled = combinedItems.shuffled()
                                                onWatchVideo(shuffled.first(), shuffled)
                                            }
                                            .background(colors.controlSubtle, OneUiShapes.Pill),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = null,
                                            tint = colors.textPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Trộn bài",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isLoadingCurated && combinedItems.isEmpty()) {
                        item(key = "pl_loading") {
                            OneUiFocusBlock(contentPadding = PaddingValues(32.dp)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OneUiLoadingIndicator(size = 40.dp)
                                    Text(
                                        text = "Đang tải danh sách phát từ YouTube...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    } else if (combinedItems.isEmpty()) {
                        item(key = "pl_empty") {
                            OneUiFocusBlock(contentPadding = PaddingValues(24.dp)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Chưa có video nào trong \"${activePlaylist.title}\"",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = when (activePlaylist) {
                                            LibraryPlaylistId.LIKED ->
                                                "Nhấn nút Thích khi xem video hoặc Shorts để thêm vào đây."
                                            LibraryPlaylistId.WATCH_LATER ->
                                                "Nhấn nút Lưu hoặc dấu 3 chấm dọc trên video để lưu vào Xem sau."
                                            else ->
                                                "Nhấn nút Lưu khi xem video để thêm bài hát yêu thích vào danh sách này."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "pl_items_block") {
                            OneUiFocusBlock {
                                combinedItems.forEachIndexed { idx, item ->
                                    val isUserSaved = item.videoId in userSavedIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onWatchVideo(item, combinedItems) }
                                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(108.dp)
                                                .aspectRatio(16f / 9f)
                                                .clip(OneUiShapes.Inner)
                                                .background(colors.controlSubtle)
                                        ) {
                                            AsyncImage(
                                                model = item.thumbnailUrl,
                                                contentDescription = item.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(4.dp)
                                                    .clip(OneUiShapes.Small)
                                                    .background(Color.Black.copy(alpha = 0.78f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = item.durationText,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = Color.White
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = colors.textPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = item.channelName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OneUiIconButton(
                                            icon = Icons.Rounded.MoreVert,
                                            contentDescription = "Tùy chọn video",
                                            onClick = {
                                                actionMenuTarget = item
                                                actionMenuRemovePlaylist = if (isUserSaved) activePlaylist else null
                                            },
                                            size = 38.dp
                                        )
                                    }
                                    if (idx < combinedItems.lastIndex) {
                                        OneUiInsetDivider(startInset = 14.dp, endInset = 14.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            OneUiGoToTopButton(
                listState = detailListState,
                appBarState = detailAppBarState,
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

        VideoOptionsBottomDialogs(
            target = actionMenuTarget,
            onDismiss = {
                actionMenuTarget = null
                actionMenuRemovePlaylist = null
            },
            onAddToQueue = onAddToQueue,
            onSaveToPlaylist = onSaveToPlaylist,
            onDownloadVideo = onDownloadVideo,
            onShareVideo = onShareVideo,
            removeLabel = actionMenuRemovePlaylist?.let { "Xóa khỏi ${it.title}" },
            onRemoveFromPlaylist = actionMenuRemovePlaylist?.let { pl ->
                { item -> onRemoveFromPlaylist(pl, item) }
            },
        )
        return
    }

    // Main Library Overview
    val favMusicTotal = remember(favoriteMusicVideos, curatedFavoriteMusic) {
        (favoriteMusicVideos + curatedFavoriteMusic).distinctBy { it.videoId }.size
    }
    val focusMusicTotal = remember(focusMusicVideos, curatedFocusMusic) {
        (focusMusicVideos + curatedFocusMusic).distinctBy { it.videoId }.size
    }

    val playlists = listOf(
        UserPlaylistCard(
            id = LibraryPlaylistId.LIKED,
            title = LibraryPlaylistId.LIKED.title,
            subtitle = LibraryPlaylistId.LIKED.subtitle,
            countLabel = "${likedVideos.size} video",
            pastelTag = LibraryPlaylistId.LIKED.pastelTag,
            icon = Icons.Rounded.ThumbUp
        ),
        UserPlaylistCard(
            id = LibraryPlaylistId.WATCH_LATER,
            title = LibraryPlaylistId.WATCH_LATER.title,
            subtitle = LibraryPlaylistId.WATCH_LATER.subtitle,
            countLabel = "${watchLaterVideos.size} video",
            pastelTag = LibraryPlaylistId.WATCH_LATER.pastelTag,
            icon = Icons.Rounded.WatchLater
        ),
        UserPlaylistCard(
            id = LibraryPlaylistId.FAVORITE_MUSIC,
            title = LibraryPlaylistId.FAVORITE_MUSIC.title,
            subtitle = LibraryPlaylistId.FAVORITE_MUSIC.subtitle,
            countLabel = if (favMusicTotal > 0) "$favMusicTotal video" else "Tuyển chọn MV",
            pastelTag = LibraryPlaylistId.FAVORITE_MUSIC.pastelTag,
            icon = Icons.AutoMirrored.Rounded.PlaylistPlay
        ),
        UserPlaylistCard(
            id = LibraryPlaylistId.FOCUS_MUSIC,
            title = LibraryPlaylistId.FOCUS_MUSIC.title,
            subtitle = LibraryPlaylistId.FOCUS_MUSIC.subtitle,
            countLabel = if (focusMusicTotal > 0) "$focusMusicTotal video" else "Lo-Fi & Piano",
            pastelTag = LibraryPlaylistId.FOCUS_MUSIC.pastelTag,
            icon = Icons.AutoMirrored.Rounded.PlaylistPlay
        )
    )

    OneUiExpandableScaffold(
        title = "Thư viện",
        subtitle = "Lịch sử xem • Danh sách phát • Video đã lưu",
        appBarState = appBarState,
        ambientMood = AmbientPastelMood.WARM_OFFICE,
        canExpandOnPull = {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        },
        floatingOverlay = {
            OneUiGoToTopButton(
                listState = listState,
                appBarState = appBarState,
                showAfterIndex = 3,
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
    ) { contentModifier ->
        LazyColumn(
            state = listState,
            modifier = contentModifier,
            contentPadding = PaddingValues(
                start = OneUiDimens.ScreenHorizontalMargin,
                end = OneUiDimens.ScreenHorizontalMargin,
                top = 6.dp,
                bottom = bottomChromeHeight + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Recent Watch History (Horizontal YouTube-style shelf)
            item(key = "history_header") {
                OneUiSectionSubheader(
                    title = "Video đã xem gần đây",
                    trailing = {
                        Text(
                            text = "${watchHistory.size} video",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accent
                        )
                    }
                )
            }

            item(key = "history_shelf") {
                if (watchHistory.isEmpty()) {
                    OneUiFocusBlock(contentPadding = PaddingValues(20.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(OneUiShapes.Inner)
                                    .background(colors.pastelBlue.container),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = colors.pastelBlue.ink,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Chưa có lịch sử xem",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "Các video và MV bạn xem ở tab Khám phá sẽ hiển thị tại đây.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(watchHistory.take(12), key = { it.videoId }) { item ->
                            OneUiFocusBlock(
                                contentPadding = PaddingValues(8.dp),
                                modifier = Modifier
                                    .width(172.dp)
                                    .oneUiPressable(shape = OneUiShapes.FocusBlock) {
                                        onWatchVideo(item, watchHistory)
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(OneUiShapes.Inner)
                                        .background(colors.controlSubtle)
                                ) {
                                    AsyncImage(
                                        model = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .clip(OneUiShapes.Small)
                                            .background(Color.Black.copy(alpha = 0.78f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = item.durationText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = Color.White
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.5.sp
                                    ),
                                    color = colors.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.channelName,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Playlists Focus Block (all 4 playlists open their real detail view)
            item(key = "playlists_header") {
                OneUiSectionSubheader(title = "Danh sách phát của bạn")
            }

            item(key = "playlists_block") {
                OneUiFocusBlock {
                    playlists.forEachIndexed { idx, pl ->
                        val tone = colors.pastelForTag(pl.pastelTag)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openedPlaylist = pl.id }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(OneUiShapes.Inner)
                                    .background(tone.container),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = pl.icon,
                                    contentDescription = null,
                                    tint = tone.ink,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "${pl.countLabel} • ${pl.subtitle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Mở danh sách phát",
                                tint = colors.textTertiary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (idx < playlists.lastIndex) {
                            OneUiInsetDivider(startInset = 78.dp, endInset = 18.dp)
                        }
                    }
                }
            }

            // 3. Quick Preview of Watch Later Videos (if user saved items)
            if (watchLaterVideos.isNotEmpty()) {
                item(key = "saved_header") {
                    OneUiSectionSubheader(title = "Xem sau (${watchLaterVideos.size})")
                }
                item(key = "saved_block") {
                    OneUiFocusBlock {
                        watchLaterVideos.take(6).forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onWatchVideo(item, watchLaterVideos) }
                                    .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = item.thumbnailUrl,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(92.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(OneUiShapes.Inner)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = colors.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.channelName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OneUiIconButton(
                                    icon = Icons.Rounded.MoreVert,
                                    contentDescription = "Tùy chọn video",
                                    onClick = {
                                        actionMenuTarget = item
                                        actionMenuRemovePlaylist = LibraryPlaylistId.WATCH_LATER
                                    },
                                    size = 38.dp
                                )
                            }
                            if (idx < watchLaterVideos.take(6).lastIndex) {
                                OneUiInsetDivider(startInset = 16.dp, endInset = 16.dp)
                            }
                        }
                    }
                }
            }
        }
    }

    VideoOptionsBottomDialogs(
        target = actionMenuTarget,
        onDismiss = {
            actionMenuTarget = null
            actionMenuRemovePlaylist = null
        },
        onAddToQueue = onAddToQueue,
        onSaveToPlaylist = onSaveToPlaylist,
        onDownloadVideo = onDownloadVideo,
        onShareVideo = onShareVideo,
        removeLabel = actionMenuRemovePlaylist?.let { "Xóa khỏi ${it.title}" },
        onRemoveFromPlaylist = actionMenuRemovePlaylist?.let { pl ->
            { item -> onRemoveFromPlaylist(pl, item) }
        },
    )
}
