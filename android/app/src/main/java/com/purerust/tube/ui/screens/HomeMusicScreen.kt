package com.purerust.tube.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.East
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material.icons.rounded.West
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.YouTubeAccountSession
import com.purerust.tube.ui.components.AmbientPastelMood
import com.purerust.tube.ui.components.OneUiAppBarState
import com.purerust.tube.ui.components.OneUiBottomAnchoredDialog
import com.purerust.tube.ui.components.OneUiBottomPillSearchBar
import com.purerust.tube.ui.components.OneUiExpandableScaffold
import com.purerust.tube.ui.components.OneUiFocusBlock
import com.purerust.tube.ui.components.OneUiGoToTopButton
import com.purerust.tube.ui.components.OneUiIconButton
import com.purerust.tube.ui.components.OneUiInsetDivider
import com.purerust.tube.ui.components.OneUiLoadingIndicator
import com.purerust.tube.ui.components.OneUiNeutralChip
import com.purerust.tube.ui.components.OneUiPullToRefreshIndicator
import com.purerust.tube.ui.components.oneUiListRowClickable
import com.purerust.tube.ui.components.oneUiPressable
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiDimens as ThemeDimens
import com.purerust.tube.ui.theme.OneUiMotion
import com.purerust.tube.ui.theme.OneUiShapes
import kotlinx.coroutines.launch

/**
 * YouTube-style Home & Music Discovery Screen styled with Samsung One UI 7 / 8:
 * - Personalized Video & MV feed based on the linked YouTube account
 * - Large 16:9 YouTube-style cards inside 26.dp Squircle Focus Blocks (14.dp concentric thumbnails)
 * - Topic filters returned by YouTube Home
 * - One UI Bottom Pill Search Bar & auto-fading Go-to-Top button
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeMusicScreen(
    feedItems: List<FeedItem>,
    isLoading: Boolean,
    accountSession: YouTubeAccountSession,
    searchChips: List<String>,
    showingSearch: Boolean,
    hasMoreResults: Boolean,
    onLoadMore: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    categories: List<String>,
    feedError: String?,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    listState: LazyListState,
    appBarState: OneUiAppBarState,
    onWatchVideo: (FeedItem) -> Unit,
    onOpenChannel: (channelId: String, channelName: String, channelAvatarUrl: String) -> Unit,
    onAddToQueue: (FeedItem) -> Unit,
    onSaveToWatchLater: (FeedItem) -> Unit,
    onDownloadVideo: (FeedItem) -> Unit,
    onShareVideo: (FeedItem) -> Unit,
    onHideVideo: (FeedItem) -> Unit,
    onReportVideo: (FeedItem, String) -> Unit,
    isDarkTheme: Boolean,
    onToggleDarkTheme: () -> Unit,
    onRefreshFeed: () -> Unit,
    floatingButtonOnLeft: Boolean = false,
    onSetFloatingButtonOnLeft: (Boolean) -> Unit = {},
    bottomChromeHeight: Dp
) {
    val colors = LocalOneUiColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    var isSearchFocused by remember { mutableStateOf(false) }
    var actionMenuTarget by remember { mutableStateOf<FeedItem?>(null) }
    var reportDialogTarget by remember { mutableStateOf<FeedItem?>(null) }
    var showFloatingPosDialog by remember { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }
    val filteredItems = feedItems

    // Dismiss PullToRefresh spinner cleanly as soon as feed finishes reloading
    LaunchedEffect(isLoading) {
        if (!isLoading) {
            isPullRefreshing = false
        }
    }

    // Bottom overscroll-to-Reload (scrolled all the way down + pull up one more time)
    val overscrollThresholdPx = with(density) { 84.dp.toPx() }
    val overscrollRefreshConnection = remember(listState, appBarState, isLoading, filteredItems.size, showingSearch) {
        var bottomOverscrollPx = 0f
        var triggered = false
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (showingSearch || source != NestedScrollSource.UserInput || isLoading || triggered || filteredItems.isEmpty()) {
                    return Offset.Zero
                }
                if (available.y < 0f && !listState.canScrollForward) {
                    bottomOverscrollPx += -available.y
                    if (bottomOverscrollPx >= overscrollThresholdPx) {
                        triggered = true
                        bottomOverscrollPx = 0f
                        isPullRefreshing = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRefreshFeed()
                        scope.launch {
                            listState.animateScrollToItem(0)
                            appBarState.expand()
                        }
                    }
                } else {
                    bottomOverscrollPx = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                bottomOverscrollPx = 0f
                triggered = false
                return Velocity.Zero
            }
        }
    }

    val combinedQuickChips = remember(searchChips) {
        val pastelTags = listOf("blue", "pink", "lavender", "yellow", "mint")
        searchChips.take(6).mapIndexed { idx, q -> q to pastelTags[idx % pastelTags.size] }
    }

    // Clear search focus on Back press so search history chips dismiss cleanly
    BackHandler(enabled = isSearchFocused) {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    // Automatically hide soft keyboard & search history when user scrolls the video feed
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    val subtitleText = when {
        feedError != null -> "Khám phá video trên YouTube"
        showingSearch -> "Kết quả tìm kiếm từ YouTube"
        accountSession.isAuthenticated -> "Đề xuất từ YouTube cho ${accountSession.accountLabel}"
        else -> "Đề xuất từ YouTube"
    }

    OneUiExpandableScaffold(
        title = "Khám phá",
        subtitle = subtitleText,
        appBarState = appBarState,
        ambientMood = if (colors.isDark) AmbientPastelMood.CLEAN_FOCUS else AmbientPastelMood.WARM_OFFICE,
        canExpandOnPull = {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        },
        toolbarActions = {
            OneUiIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = if (showingSearch) "Làm mới kết quả" else "Làm mới đề xuất",
                onClick = onRefreshFeed
            )
            OneUiIconButton(
                icon = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = if (isDarkTheme) "Chế độ sáng" else "Chế độ tối",
                onClick = onToggleDarkTheme
            )
        },
        pinnedTopContent = {
            // Top Pill Search Bar pinned right beneath the Expandable Toolbar
            OneUiBottomPillSearchBar(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = "Tìm video, MV ca nhạc, chủ đề...",
                quickChips = if (isSearchFocused) combinedQuickChips else emptyList(),
                selectedChip = null,
                onChipClick = { chip ->
                    onSearchQueryChange(chip)
                    onSearchSubmit(chip)
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
                onSearchSubmit = {
                    onSearchSubmit(searchQuery)
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
                isSearching = isLoading,
                focusRequester = searchFocusRequester,
                onFocusChanged = { isSearchFocused = it },
                chipsBelowInput = true,
                modifier = Modifier.padding(
                    start = ThemeDimens.ScreenHorizontalMargin,
                    end = ThemeDimens.ScreenHorizontalMargin,
                    top = 2.dp,
                    bottom = 6.dp
                )
            )
        },
        floatingOverlay = {
            val isImeVisible = WindowInsets.ime.getBottom(density) > 0
            val fabAlignment = if (floatingButtonOnLeft) Alignment.BottomStart else Alignment.BottomEnd
            val fabHorizontalPad = if (floatingButtonOnLeft) {
                PaddingValues(start = 20.dp, bottom = bottomChromeHeight + 14.dp)
            } else {
                PaddingValues(end = 20.dp, bottom = bottomChromeHeight + 14.dp)
            }
            val goToTopPad = if (floatingButtonOnLeft) {
                PaddingValues(start = 20.dp, bottom = bottomChromeHeight + 78.dp)
            } else {
                PaddingValues(end = 20.dp, bottom = bottomChromeHeight + 78.dp)
            }

            // Go-to-Top Floating Button stacked cleanly above the bottom Floating Search Button (same side)
            if (!isImeVisible) {
                OneUiGoToTopButton(
                    listState = listState,
                    appBarState = appBarState,
                    showAfterIndex = 4,
                    autoFadeDelayMs = 2800L,
                    modifier = Modifier
                        .align(fabAlignment)
                        .padding(goToTopPad)
                )
            }

            // Bottom Floating Search Button:
            // - Tap: collapse toolbar, focus top search bar & open keyboard
            // - Long-press: open Left / Right position picker (moves both Search FAB & Go-to-Top together)
            AnimatedVisibility(
                visible = !isImeVisible,
                enter = fadeIn() + scaleIn(initialScale = 0.85f, animationSpec = OneUiMotion.OneUiSheetSpring),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                modifier = Modifier
                    .align(fabAlignment)
                    .padding(fabHorizontalPad)
            ) {
                val fabInteraction = remember { MutableInteractionSource() }
                val isFabPressed by fabInteraction.collectIsPressedAsState()
                val fabScale by animateFloatAsState(
                    targetValue = if (isFabPressed) 0.90f else 1f,
                    animationSpec = if (isFabPressed) {
                        tween(durationMillis = OneUiMotion.PressDurationMs, easing = OneUiMotion.PressEasing)
                    } else {
                        OneUiMotion.OneUiPressSpring
                    },
                    label = "floatingSearchFabScale"
                )
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .graphicsLayer {
                            scaleX = fabScale
                            scaleY = fabScale
                        }
                        .shadow(
                            elevation = if (colors.isDark) 12.dp else 8.dp,
                            shape = CircleShape,
                            ambientColor = colors.accent.copy(alpha = 0.35f),
                            spotColor = colors.accent.copy(alpha = 0.35f)
                        )
                        .clip(CircleShape)
                        .background(colors.accent, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .combinedClickable(
                            interactionSource = fabInteraction,
                            indication = ripple(color = Color.White.copy(alpha = 0.24f)),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    appBarState.collapse()
                                    searchFocusRequester.requestFocus()
                                    keyboardController?.show()
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showFloatingPosDialog = true
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Tìm kiếm video (ấn giữ để đổi vị trí trái/phải)",
                        tint = colors.onAccent,
                        modifier = Modifier.size(25.dp)
                    )
                }
            }
        }
    ) { contentModifier ->
        val pullToRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = {
                isPullRefreshing = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onRefreshFeed()
            },
            state = pullToRefreshState,
            indicator = {
                OneUiPullToRefreshIndicator(
                    state = pullToRefreshState,
                    isRefreshing = isPullRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = contentModifier
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(overscrollRefreshConnection),
                contentPadding = PaddingValues(
                top = 4.dp,
                bottom = bottomChromeHeight + 84.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // YouTube-style Category Filter Chips
            item(key = "yt_category_chips") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(
                        horizontal = ThemeDimens.ScreenHorizontalMargin,
                        vertical = 2.dp
                    )
                ) {
                    items(categories, key = { it }) { label ->
                        OneUiNeutralChip(
                            label = label,
                            selected = !showingSearch && selectedCategory == label,
                            onClick = { onSelectCategory(label) }
                        )
                    }
                }
            }

            if (isLoading && filteredItems.isEmpty() && !isPullRefreshing) {
                item(key = "loading_feed") {
                    OneUiFocusBlock(
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 44.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            OneUiLoadingIndicator(size = 42.dp)
                            Text(
                                text = "Đang tải video từ YouTube...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            } else if (!isLoading && filteredItems.isEmpty()) {
                item(key = "empty_feed") {
                    OneUiFocusBlock(
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .background(colors.pastelBlue.container),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SearchOff,
                                    contentDescription = null,
                                    tint = colors.pastelBlue.ink,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = if (feedError != null) "Chưa tải được video" else "Không tìm thấy video phù hợp",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = feedError ?: "Thử tìm từ khóa khác hoặc quay lại danh mục Tất cả.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Box(
                                modifier = Modifier
                                    .height(42.dp)
                                    .oneUiPressable(shape = OneUiShapes.Pill) {
                                        onSearchQueryChange("")
                                        onSelectCategory("Tất cả")
                                    }
                                    .background(colors.accent, OneUiShapes.Pill)
                                    .padding(horizontal = 22.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Xem tất cả",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onAccent
                                )
                            }
                        }
                    }
                }
            } else {
                // YouTube-style large 16:9 Video & MV Cards inside One UI Focus Blocks
                items(filteredItems, key = { it.videoId }) { item ->
                    YouTubeVideoCard(
                        item = item,
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onWatchVideo(item)
                        },
                        onChannelClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onOpenChannel(item.channelId, item.channelName, item.channelAvatarUrl)
                        },
                        onMoreClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            actionMenuTarget = item
                        }
                    )
                }

                // Keep existing results visible while refreshing.
                // Suppressed during pull-to-refresh so only a single loading indicator is visible.
                if (isLoading && !isPullRefreshing) {
                    item(key = "loading_more_topics") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OneUiLoadingIndicator(size = 22.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (showingSearch) "Đang tải kết quả..." else "Đang làm mới gợi ý...",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                } else if (hasMoreResults && !isLoading) {
                    item(key = "more_search_results") {
                        if (feedError == null) {
                            LaunchedEffect(Unit) { onLoadMore() }
                        } else {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                OneUiNeutralChip(label = "Thử tải thêm kết quả", selected = false, onClick = onLoadMore)
                            }
                        }
                    }
                } else if (!showingSearch) {
                    item(key = "pull_bottom_reload_hint") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.textTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Kéo thêm để làm mới đề xuất",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textTertiary
                            )
                        }
                    }
                }
            }
        }
        }
    }

    // Floating Button Position Picker Dialog (Left / Right)
    if (showFloatingPosDialog) {
        OneUiBottomAnchoredDialog(
            title = "Vị trí nút nổi",
            onDismissRequest = { showFloatingPosDialog = false },
            dismissText = "Đóng"
        ) {
            Text(
                text = "Nút tìm kiếm nổi và nút trở về đầu nhanh sẽ hiển thị cùng một phía.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .oneUiListRowClickable(onClick = {
                        showFloatingPosDialog = false
                        onSetFloatingButtonOnLeft(true)
                    })
                    .padding(vertical = 13.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.West,
                    contentDescription = "Bên trái",
                    tint = if (floatingButtonOnLeft) colors.accent else colors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Hiển thị bên trái",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = if (floatingButtonOnLeft) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (floatingButtonOnLeft) colors.accent else colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (floatingButtonOnLeft) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Đang chọn",
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .oneUiListRowClickable(onClick = {
                        showFloatingPosDialog = false
                        onSetFloatingButtonOnLeft(false)
                    })
                    .padding(vertical = 13.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.East,
                    contentDescription = "Bên phải",
                    tint = if (!floatingButtonOnLeft) colors.accent else colors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Hiển thị bên phải",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = if (!floatingButtonOnLeft) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (!floatingButtonOnLeft) colors.accent else colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (!floatingButtonOnLeft) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Đang chọn",
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    // Bottom-Anchored One UI Video Options Menu (3-dot menu)
    actionMenuTarget?.let { target ->
        OneUiBottomAnchoredDialog(
            title = target.title,
            onDismissRequest = { actionMenuTarget = null },
            dismissText = "Đóng"
        ) {
            Text(
                text = target.channelName,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(10.dp))

            VideoActionMenuRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Thêm vào hàng đợi (cuối queue)",
                onClick = {
                    actionMenuTarget = null
                    onAddToQueue(target)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.WatchLater,
                label = "Lưu vào danh sách phát",
                onClick = {
                    actionMenuTarget = null
                    onSaveToWatchLater(target)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.Download,
                label = "Tải xuống (Download)",
                onClick = {
                    actionMenuTarget = null
                    onDownloadVideo(target)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.Share,
                label = "Chia sẻ (Share)",
                onClick = {
                    actionMenuTarget = null
                    onShareVideo(target)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.VisibilityOff,
                label = "Ẩn video này",
                onClick = {
                    actionMenuTarget = null
                    onHideVideo(target)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.Flag,
                label = "Báo cáo",
                tint = colors.destructive,
                onClick = {
                    actionMenuTarget = null
                    reportDialogTarget = target
                }
            )
        }
    }

    // Report Reason Bottom-Anchored Dialog
    reportDialogTarget?.let { target ->
        val reportReasons = listOf(
            "Nội dung spam hoặc gây hiểu lầm",
            "Nội dung phản cảm / không phù hợp",
            "Vi phạm bản quyền",
            "Thông tin sai lệch"
        )
        OneUiBottomAnchoredDialog(
            title = "Báo cáo video",
            onDismissRequest = { reportDialogTarget = null },
            dismissText = "Hủy"
        ) {
            reportReasons.forEachIndexed { idx, reason ->
                VideoActionMenuRow(
                    icon = Icons.Rounded.Flag,
                    label = reason,
                    tint = colors.textPrimary,
                    onClick = {
                        reportDialogTarget = null
                        onReportVideo(target, reason)
                    }
                )
                if (idx < reportReasons.lastIndex) {
                    OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
                }
            }
        }
    }
}

@Composable
private fun VideoActionMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color = LocalOneUiColors.current.textPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .oneUiListRowClickable(onClick = onClick)
            .padding(vertical = 13.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun YouTubeVideoCard(
    item: FeedItem,
    onClick: () -> Unit,
    onChannelClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val colors = LocalOneUiColors.current
    val pastelTone = colors.pastelForTag(item.categoryPastel)

    // Zero padding around the 16:9 video frame (full edge-to-edge YouTube layout)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.focusBlock)
            .oneUiPressable(
                shape = androidx.compose.ui.graphics.RectangleShape,
                scaleDown = 0.99f,
                onClick = onClick
            )
    ) {
        // 16:9 YouTube Thumbnail with 0dp padding
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(pastelTone.container)
        ) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            if (item.isMusic) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(OneUiShapes.Pill)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "MV / Nhạc",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = Color.White
                    )
                }
            }

            // YouTube-style duration pill bottom-right
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(OneUiShapes.Small)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = item.durationText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp
                    ),
                    color = Color.White
                )
            }
        }

        // Metadata row below the edge-to-edge video thumbnail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .oneUiPressable(shape = CircleShape, scaleDown = 0.92f, onClick = onChannelClick)
                    .background(pastelTone.container, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.channelName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = pastelTone.ink
                )
                if (item.channelAvatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.channelAvatarUrl,
                        contentDescription = item.channelName,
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
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 21.sp
                    ),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                val metaParts = listOfNotNull(
                    item.channelName.takeIf { it.isNotBlank() },
                    item.viewsText.takeIf { it.isNotBlank() },
                    item.publishedText.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                Text(
                    text = metaParts,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OneUiIconButton(
                icon = Icons.Rounded.MoreVert,
                contentDescription = "Tùy chọn video",
                onClick = onMoreClick,
                size = 38.dp
            )
        }
    }
}
