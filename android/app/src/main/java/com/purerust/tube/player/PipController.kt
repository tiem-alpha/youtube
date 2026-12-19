package com.purerust.tube.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.core.content.ContextCompat

/**
 * Native Android Picture-in-Picture (PiP) controller with 16:9 aspect ratio,
 * Android 12+ auto-enter on Home gesture, and interactive [RemoteAction] controls
 * wired directly to [PurePlaybackService].
 */
object PipController {

    const val ACTION_PIP_PLAY_PAUSE = "com.purerust.tube.pip.PLAY_PAUSE"
    const val ACTION_PIP_NEXT = "com.purerust.tube.pip.NEXT"
    const val ACTION_PIP_AUDIO_ONLY = "com.purerust.tube.pip.AUDIO_ONLY"

    fun isPipSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun buildPipParams(
        context: Context,
        isPlaying: Boolean,
        sourceRectHint: Rect? = null,
        autoEnterEnabled: Boolean = true,
        title: String? = null,
    ): PictureInPictureParams {
        val playPauseAction = RemoteAction(
            Icon.createWithResource(
                context,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            ),
            if (isPlaying) "Tạm dừng" else "Phát",
            if (isPlaying) "Tạm dừng phát" else "Tiếp tục phát",
            createBroadcastIntent(context, ACTION_PIP_PLAY_PAUSE, 201),
        )

        val nextAction = RemoteAction(
            Icon.createWithResource(context, android.R.drawable.ic_media_next),
            "Tiếp theo",
            "Chuyển bài tiếp theo",
            createBroadcastIntent(context, ACTION_PIP_NEXT, 202),
        )

        val audioOnlyAction = RemoteAction(
            Icon.createWithResource(context, android.R.drawable.ic_lock_silent_mode_off),
            "Nghe nền",
            "Chuyển sang chế độ chỉ nghe nhạc",
            createBroadcastIntent(context, ACTION_PIP_AUDIO_ONLY, 203),
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(playPauseAction, nextAction, audioOnlyAction))

        if (sourceRectHint != null && !sourceRectHint.isEmpty) {
            builder.setSourceRectHint(sourceRectHint)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            builder.setTitle(title?.takeIf { it.isNotBlank() } ?: "Tube")
            builder.setSubtitle("Chế độ PiP • Không quảng cáo")
        }

        return builder.build()
    }

    fun enterPipMode(
        activity: Activity,
        isPlaying: Boolean,
        sourceRectHint: Rect? = null,
        title: String? = null,
    ): Boolean {
        if (!isPipSupported(activity)) return false
        PurePlaybackService.activeInstance?.setPipModeActive(true)
        val params = buildPipParams(
            context = activity,
            isPlaying = isPlaying,
            sourceRectHint = sourceRectHint,
            autoEnterEnabled = isPlaying,
            title = title,
        )
        return runCatching {
            activity.enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }

    fun updatePipParams(
        activity: Activity,
        isPlaying: Boolean,
        autoEnterEnabled: Boolean = isPlaying,
        sourceRectHint: Rect? = null,
        title: String? = null,
    ) {
        if (!isPipSupported(activity)) return
        val params = buildPipParams(
            context = activity,
            isPlaying = isPlaying,
            sourceRectHint = sourceRectHint,
            autoEnterEnabled = autoEnterEnabled,
            title = title,
        )
        runCatching { activity.setPictureInPictureParams(params) }
    }

    class PipActionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val service = PurePlaybackService.activeInstance ?: return
            when (intent?.action) {
                ACTION_PIP_PLAY_PAUSE -> service.togglePlayPause()
                ACTION_PIP_NEXT -> service.skipToNext()
                ACTION_PIP_AUDIO_ONLY -> service.switchToBackgroundAudioOnlyMode(enabled = true)
            }
        }
    }

    fun registerReceiver(context: Context): PipActionReceiver {
        val receiver = PipActionReceiver()
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_NEXT)
            addAction(ACTION_PIP_AUDIO_ONLY)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return receiver
    }

    fun unregisterReceiver(context: Context, receiver: PipActionReceiver) {
        runCatching { context.unregisterReceiver(receiver) }
    }

    private fun createBroadcastIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(action).setPackage(context.packageName),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
