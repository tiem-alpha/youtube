package com.purerust.tube.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.purerust.tube.R
import com.purerust.tube.auth.AccountSessionManager
import com.purerust.tube.auth.YouTubeWebViewLogin
import com.purerust.tube.data.YouTubeAccountSession
import com.purerust.tube.ui.components.AmbientPastelMood
import com.purerust.tube.ui.components.OneUiAppBarState
import com.purerust.tube.ui.components.OneUiBottomAnchoredDialog
import com.purerust.tube.ui.components.OneUiExpandableScaffold
import com.purerust.tube.ui.components.OneUiFocusBlock
import com.purerust.tube.ui.components.OneUiInsetDivider
import com.purerust.tube.ui.components.OneUiSectionSubheader
import com.purerust.tube.ui.components.OneUiSwitch
import com.purerust.tube.ui.components.oneUiPressable
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiDimens
import com.purerust.tube.ui.theme.OneUiShapes
import com.purerust.tube.ui.theme.OneUiThemeAccent

/**
 * Clean High-Level User Account Screen (Tab 4) styled with Samsung One UI 7 / 8:
 * - Only shows essential user-facing account & preference info (NO technical/engine diagnostics)
 * - Google Sign-In via embedded WebView, Account status, Watch History Sync, Theme & Default Quality
 */
@Composable
fun AccountEngineScreen(
    session: YouTubeAccountSession,
    accountSessionManager: AccountSessionManager,
    selectedQuality: String,
    listState: LazyListState,
    appBarState: OneUiAppBarState,
    isDarkTheme: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    selectedThemeAccent: OneUiThemeAccent = OneUiThemeAccent.LOGO_PURPLE,
    onSelectThemeAccent: (OneUiThemeAccent) -> Unit = {},
    onToggleWatchHistorySync: (Boolean) -> Unit,
    onSelectDefaultQuality: (String) -> Unit,
    onWebViewCookiesExtracted: (String) -> Unit,
    onSignOut: () -> Unit,
    bottomChromeHeight: Dp
) {
    val colors = LocalOneUiColors.current
    var showWebViewSheet by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }

    OneUiExpandableScaffold(
        title = "Tài khoản",
        subtitle = if (session.isAuthenticated) {
            "Đã đồng bộ đề xuất & lịch sử YouTube"
        } else {
            "Đăng nhập để nhận đề xuất video dành riêng cho bạn"
        },
        appBarState = appBarState,
        ambientMood = AmbientPastelMood.CLEAN_FOCUS,
        canExpandOnPull = {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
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
            // 1. User Profile Focus Block
            item(key = "profile_block") {
                OneUiFocusBlock {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(
                                    if (session.isAuthenticated) colors.pastelMint.container
                                    else colors.pastelBlue.container
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (session.isAuthenticated) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.AccountCircle
                                },
                                contentDescription = null,
                                tint = if (session.isAuthenticated) colors.pastelMint.ink else colors.pastelBlue.ink,
                                modifier = Modifier.size(34.dp)
                            )
                            if (session.accountAvatarUrl.isNotBlank()) {
                                AsyncImage(
                                    model = session.accountAvatarUrl,
                                    contentDescription = session.accountLabel,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (session.isAuthenticated) {
                                    session.accountLabel.ifBlank { "Tài khoản YouTube" }
                                } else {
                                    "Chưa đăng nhập"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (session.isAuthenticated && session.accountEmail.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = session.accountEmail,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = colors.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (session.isAuthenticated) {
                                    "Đang đồng bộ danh sách đề xuất và lịch sử xem của bạn"
                                } else {
                                    "Đăng nhập Google để xem gợi ý video & MV theo sở thích"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }

                    OneUiInsetDivider(startInset = 20.dp, endInset = 20.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Primary CTA: Sign in / Switch Google Account
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .oneUiPressable(shape = OneUiShapes.Pill) {
                                    showWebViewSheet = true
                                }
                                .background(colors.accent, OneUiShapes.Pill),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = colors.onAccent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (session.isAuthenticated) "Đổi tài khoản Google" else "Đăng nhập Google",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onAccent
                            )
                        }

                        if (session.isAuthenticated) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .oneUiPressable(shape = OneUiShapes.Pill) {
                                        showSignOutDialog = true
                                    }
                                    .background(colors.controlSubtle, OneUiShapes.Pill),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = null,
                                    tint = colors.destructive,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Đăng xuất",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.destructive
                                )
                            }
                        }
                    }
                }
            }

            // 2. General User Preferences Focus Block
            item(key = "prefs_header") {
                OneUiSectionSubheader(title = "Tùy chọn chung")
            }

            item(key = "prefs_block") {
                OneUiFocusBlock {
                    // Watch history sync
                    AccountPreferenceToggleRow(
                        icon = Icons.Rounded.History,
                        pastelTag = "lavender",
                        title = "Đồng bộ lịch sử xem",
                        subtitle = "Cập nhật gợi ý video phù hợp hơn với bạn",
                        checked = session.watchHistorySyncEnabled,
                        onCheckedChange = onToggleWatchHistorySync
                    )

                    OneUiInsetDivider(startInset = 72.dp, endInset = 20.dp)

                    // Dark Mode OLED toggle
                    AccountPreferenceToggleRow(
                        icon = Icons.Rounded.DarkMode,
                        pastelTag = "yellow",
                        title = "Chế độ tối",
                        subtitle = if (isDarkTheme) "Đang bật nền tối dịu mắt" else "Đang dùng nền sáng dịu mắt",
                        checked = isDarkTheme,
                        onCheckedChange = onToggleDarkTheme
                    )

                    OneUiInsetDivider(startInset = 72.dp, endInset = 20.dp)

                    // App Theme Color Selector (Xanh blue, Tím nhẹ, Đỏ hồng nhẹ, Xám)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 15.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(OneUiShapes.Inner)
                                    .background(colors.accentSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Màu chủ đề",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = selectedThemeAccent.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.accent
                                )
                            }
                        }

                        val accentRows = remember { OneUiThemeAccent.entries.chunked(2) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            accentRows.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEach { preset ->
                                        val isSelected = selectedThemeAccent == preset
                                        val swatch = if (colors.isDark) preset.swatchDark else preset.swatchLight
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .oneUiPressable(shape = OneUiShapes.Control, scaleDown = 0.96f) {
                                                    onSelectThemeAccent(preset)
                                                }
                                                .background(
                                                    color = if (isSelected) swatch.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                                                    else colors.controlSubtle,
                                                    shape = OneUiShapes.Control
                                                )
                                                .border(
                                                    width = if (isSelected) 1.5.dp else 1.dp,
                                                    color = if (isSelected) swatch else colors.hairlineBorder,
                                                    shape = OneUiShapes.Control
                                                )
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(swatch),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = if (colors.isDark && preset != OneUiThemeAccent.BLUE && preset != OneUiThemeAccent.LOGO_PURPLE) {
                                                            androidx.compose.ui.graphics.Color(0xFF101114)
                                                        } else {
                                                            androidx.compose.ui.graphics.Color.White
                                                        },
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    OneUiInsetDivider(startInset = 72.dp, endInset = 20.dp)

                    // Default video quality
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showQualityDialog = true }
                            .padding(horizontal = 20.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(OneUiShapes.Inner)
                                .background(colors.pastelMint.container),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HighQuality,
                                contentDescription = null,
                                tint = colors.pastelMint.ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Chất lượng video mặc định",
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                color = colors.textPrimary
                            )
                            Text(
                                text = selectedQuality,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accent
                            )
                        }
                    }
                }
            }

            // 3. About App (High-Level only)
            item(key = "about_header") {
                OneUiSectionSubheader(title = "Thông tin ứng dụng")
            }

            item(key = "about_block") {
                OneUiFocusBlock {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_app_logo),
                            contentDescription = "Tube Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(OneUiShapes.Inner)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Tube",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = colors.textPrimary
                            )
                            Text(
                                text = "Phiên bản 1.0 • Xem video & nghe nhạc mượt mà không gián đoạn",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    // Bottom-Anchored Google Sign-In WebView Sheet
    if (showWebViewSheet) {
        Dialog(
            onDismissRequest = { showWebViewSheet = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrimOverlay),
                contentAlignment = Alignment.BottomCenter
            ) {
                YouTubeWebViewLogin(
                    onCookiesExtracted = { cookies ->
                        showWebViewSheet = false
                        onWebViewCookiesExtracted(cookies)
                    },
                    onDismiss = { showWebViewSheet = false },
                    accountSessionManager = accountSessionManager,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.90f)
                )
            }
        }
    }

    // Bottom-Anchored Sign-Out Confirmation Dialog
    if (showSignOutDialog) {
        OneUiBottomAnchoredDialog(
            title = "Đăng xuất tài khoản?",
            onDismissRequest = { showSignOutDialog = false },
            confirmText = "Đăng xuất",
            dismissText = "Hủy",
            confirmDestructive = true,
            onConfirm = {
                showSignOutDialog = false
                onSignOut()
            }
        ) {
            Text(
                text = "Bạn vẫn có thể tiếp tục xem video, nhưng đề xuất cá nhân hóa sẽ tạm dừng cho đến khi bạn đăng nhập lại.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }
    }

    // Bottom-Anchored Default Quality Picker Dialog
    if (showQualityDialog) {
        OneUiBottomAnchoredDialog(
            title = "Chất lượng video mặc định",
            onDismissRequest = { showQualityDialog = false },
            confirmText = "Đóng",
            dismissText = "Tự động",
            onConfirm = { showQualityDialog = false }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Chọn độ phân giải ưu tiên khi phát video:",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                listOf("Tự động", "1080p", "720p", "480p").forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(OneUiShapes.Control)
                            .background(
                                if (selectedQuality == option) colors.accentSoft else colors.controlSubtle
                            )
                            .clickable {
                                onSelectDefaultQuality(option)
                                showQualityDialog = false
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (selectedQuality == option) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (selectedQuality == option) colors.accent else colors.textPrimary
                        )
                        if (selectedQuality == option) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountPreferenceToggleRow(
    icon: ImageVector,
    pastelTag: String,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalOneUiColors.current
    val tone = colors.pastelForTag(pastelTag)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(OneUiShapes.Inner)
                .background(tone.container),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tone.ink,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        OneUiSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
