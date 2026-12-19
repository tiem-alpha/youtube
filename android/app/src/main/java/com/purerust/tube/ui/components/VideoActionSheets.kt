package com.purerust.tube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WatchLater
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purerust.tube.data.FeedItem
import com.purerust.tube.data.LibraryPlaylistId
import com.purerust.tube.ui.theme.LocalOneUiColors
import com.purerust.tube.ui.theme.OneUiShapes

/**
 * Reusable Samsung One UI Bottom-Anchored 3-Dot Video Options Dialog + Report Dialog.
 * Used across Home/Explore, NowPlaying Up-Next suggestions, Channel videos, and Library playlists.
 */
@Composable
fun VideoOptionsBottomDialogs(
    target: FeedItem?,
    onDismiss: () -> Unit,
    onAddToQueue: (FeedItem) -> Unit,
    onSaveToPlaylist: (FeedItem) -> Unit,
    onDownloadVideo: (FeedItem) -> Unit,
    onShareVideo: (FeedItem) -> Unit,
    onHideVideo: ((FeedItem) -> Unit)? = null,
    onReportVideo: ((FeedItem, String) -> Unit)? = null,
    removeLabel: String? = null,
    onRemoveFromPlaylist: ((FeedItem) -> Unit)? = null,
) {
    val colors = LocalOneUiColors.current
    var reportDialogTarget by remember { mutableStateOf<FeedItem?>(null) }

    target?.let { item ->
        OneUiBottomAnchoredDialog(
            title = item.title,
            onDismissRequest = onDismiss,
            dismissText = "Đóng"
        ) {
            Text(
                text = item.channelName,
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
                    onDismiss()
                    onAddToQueue(item)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Lưu vào danh sách phát",
                onClick = {
                    onDismiss()
                    onSaveToPlaylist(item)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.Download,
                label = "Tải xuống (Download)",
                onClick = {
                    onDismiss()
                    onDownloadVideo(item)
                }
            )
            OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
            VideoActionMenuRow(
                icon = Icons.Rounded.Share,
                label = "Chia sẻ (Share)",
                onClick = {
                    onDismiss()
                    onShareVideo(item)
                }
            )
            if (removeLabel != null && onRemoveFromPlaylist != null) {
                OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
                VideoActionMenuRow(
                    icon = Icons.Rounded.DeleteOutline,
                    label = removeLabel,
                    tint = colors.destructive,
                    onClick = {
                        onDismiss()
                        onRemoveFromPlaylist(item)
                    }
                )
            }
            if (onHideVideo != null) {
                OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
                VideoActionMenuRow(
                    icon = Icons.Rounded.VisibilityOff,
                    label = "Ẩn video này",
                    onClick = {
                        onDismiss()
                        onHideVideo(item)
                    }
                )
            }
            if (onReportVideo != null) {
                OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
                VideoActionMenuRow(
                    icon = Icons.Rounded.Flag,
                    label = "Báo cáo",
                    tint = colors.destructive,
                    onClick = {
                        onDismiss()
                        reportDialogTarget = item
                    }
                )
            }
        }
    }

    reportDialogTarget?.let { item ->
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
                        onReportVideo?.invoke(item, reason)
                    }
                )
                if (idx < reportReasons.lastIndex) {
                    OneUiInsetDivider(startInset = 0.dp, endInset = 0.dp)
                }
            }
        }
    }
}

/**
 * Samsung One UI Bottom-Anchored "Lưu vào danh sách phát" Picker Dialog.
 * Lets the user save/remove a video across Xem sau, Nhạc & MV yêu thích, and Nhạc tập trung làm việc.
 */
@Composable
fun SaveToPlaylistDialog(
    target: FeedItem?,
    watchLaterIds: Set<String>,
    favoriteMusicIds: Set<String>,
    focusMusicIds: Set<String>,
    onTogglePlaylist: (LibraryPlaylistId, FeedItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalOneUiColors.current
    val item = target ?: return

    val options = listOf(
        Triple(LibraryPlaylistId.WATCH_LATER, Icons.Rounded.WatchLater, item.videoId in watchLaterIds),
        Triple(LibraryPlaylistId.FAVORITE_MUSIC, Icons.AutoMirrored.Rounded.PlaylistPlay, item.videoId in favoriteMusicIds),
        Triple(LibraryPlaylistId.FOCUS_MUSIC, Icons.AutoMirrored.Rounded.PlaylistPlay, item.videoId in focusMusicIds),
    )

    OneUiBottomAnchoredDialog(
        title = "Lưu vào danh sách phát",
        onDismissRequest = onDismiss,
        dismissText = "Xong"
    ) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(10.dp))

        options.forEachIndexed { idx, (playlistId, icon, isSaved) ->
            val tone = colors.pastelForTag(playlistId.pastelTag)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .oneUiListRowClickable(onClick = { onTogglePlaylist(playlistId, item) })
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playlistId.title,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = playlistId.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isSaved) colors.accent else colors.controlSubtle),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSaved) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Đã lưu",
                            tint = colors.onAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            if (idx < options.lastIndex) {
                OneUiInsetDivider(startInset = 56.dp, endInset = 0.dp)
            }
        }
    }
}

@Composable
fun VideoActionMenuRow(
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
