package com.purerust.tube.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure Tuber-style draggable & pinch-resizable Floating Mini-Player overlay service.
 *
 * Uses `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY` with `FLAG_NOT_FOCUSABLE`
 * and `PixelFormat.TRANSLUCENT`, binding a Media3 [PlayerView] directly to
 * [PurePlaybackService]'s shared `ExoPlayer` instance.
 */
@OptIn(UnstableApi::class)
class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var layoutParams: WindowManager.LayoutParams
    private var rootContainer: FrameLayout? = null
    private var playerView: PlayerView? = null
    private var controlsOverlay: FrameLayout? = null
    private var playPauseButton: ImageButton? = null
    private var titleView: TextView? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideControlsRunnable = Runnable {
        controlsOverlay?.animate()?.alpha(0f)?.setDuration(180L)?.withEndAction {
            controlsOverlay?.visibility = View.GONE
        }?.start()
    }

    private var currentWidthPx: Int = 0
    private var minWidthPx: Int = 0
    private var maxWidthPx: Int = 0

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePlayPauseIcon(isPlaying)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!hasOverlayPermission(this)) {
            stopSelf()
            return
        }

        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        minWidthPx = dpToPx(184)
        maxWidthPx = dpToPx(340)
        currentWidthPx = dpToPx(244)

        startForegroundNotification()
        setupFloatingWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CLOSE) {
            stopSelf()
            return START_NOT_STICKY
        }
        bindToSharedPlayer()
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(hideControlsRunnable)
        PurePlaybackService.getSharedPlayer()?.removeListener(playerListener)
        playerView?.player = null
        rootContainer?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        rootContainer = null
        playerView = null
        controlsOverlay = null
        PurePlaybackService.activeInstance?.setFloatingModeActive(false)
        isRunning = false
        super.onDestroy()
    }

    // -------------------------------------------------------------------------
    // Window & Controls Setup
    // -------------------------------------------------------------------------

    private fun startForegroundNotification() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Cửa sổ nổi Tube",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Hiển thị trình phát video nổi trên các ứng dụng khác"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)

        val closePending = PendingIntent.getService(
            this,
            101,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_CLOSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Tube — Cửa sổ nổi")
            .setContentText("Kéo để di chuyển • Chụm 2 ngón để đổi kích thước")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Đóng", closePending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun setupFloatingWindow() {
        val heightPx = (currentWidthPx * 9f / 16f).roundToInt()

        layoutParams = WindowManager.LayoutParams(
            currentWidthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dpToPx(16)
            y = dpToPx(120)
        }

        val cornerRadiusPx = dpToPx(20).toFloat()
        val container = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#171719"))
                cornerRadius = cornerRadiusPx
                setStroke(dpToPx(1), Color.argb(40, 255, 255, 255))
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
            clipToOutline = true
            elevation = dpToPx(8).toFloat()
        }

        val pv = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        container.addView(pv)
        playerView = pv

        val overlay = buildControlsOverlay()
        container.addView(overlay)
        controlsOverlay = overlay

        attachDragAndPinchListeners(container)

        rootContainer = container
        windowManager.addView(container, layoutParams)
        bindToSharedPlayer()
        showControlsTemporarily()
    }

    private fun buildControlsOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(135, 16, 17, 20))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        // Top bar: Title + Audio-Only + Return Fullscreen + Close
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(8), dpToPx(6), dpToPx(6), dpToPx(4))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
        }

        val tvTitle = TextView(this).apply {
            text = PurePlaybackService.playerUiState.value.currentItem?.title ?: "Tube"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = tvTitle
        topBar.addView(tvTitle)

        // Switch to Audio-Only Background button
        topBar.addView(
            createOverlayIconButton(
                iconRes = android.R.drawable.ic_lock_silent_mode_off,
                contentDesc = "Chỉ nghe nhạc nền",
            ) {
                PurePlaybackService.activeInstance?.switchToBackgroundAudioOnlyMode(enabled = true)
                stopSelf()
            },
        )

        // Return to Fullscreen App button
        topBar.addView(
            createOverlayIconButton(
                iconRes = android.R.drawable.ic_menu_crop,
                contentDesc = "Mở toàn màn hình",
            ) {
                packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(this)
                }
                stopSelf()
            },
        )

        // Close Overlay button
        topBar.addView(
            createOverlayIconButton(
                iconRes = android.R.drawable.ic_menu_close_clear_cancel,
                contentDesc = "Đóng cửa sổ nổi",
            ) {
                stopSelf()
            },
        )

        overlay.addView(topBar)

        // Center playback controls: Play/Pause & Next
        val centerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }

        val btnPlayPause = createOverlayIconButton(
            iconRes = android.R.drawable.ic_media_pause,
            contentDesc = "Phát / Tạm dừng",
            sizeDp = 40,
        ) {
            PurePlaybackService.activeInstance?.togglePlayPause()
            showControlsTemporarily()
        }
        playPauseButton = btnPlayPause
        centerBar.addView(btnPlayPause)

        centerBar.addView(
            createOverlayIconButton(
                iconRes = android.R.drawable.ic_media_next,
                contentDesc = "Bài tiếp theo",
                sizeDp = 36,
            ) {
                PurePlaybackService.activeInstance?.skipToNext()
                showControlsTemporarily()
            },
        )

        overlay.addView(centerBar)
        return overlay
    }

    private fun createOverlayIconButton(
        iconRes: Int,
        contentDesc: String,
        sizeDp: Int = 30,
        onClick: () -> Unit,
    ): ImageButton = ImageButton(this).apply {
        setImageResource(iconRes)
        contentDescription = contentDesc
        setColorFilter(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(90, 255, 255, 255))
        }
        val px = dpToPx(sizeDp)
        layoutParams = LinearLayout.LayoutParams(px, px).apply {
            marginStart = dpToPx(4)
            marginEnd = dpToPx(4)
        }
        setPadding(dpToPx(5), dpToPx(5), dpToPx(5), dpToPx(5))
        setOnClickListener { onClick() }
    }

    private fun attachDragAndPinchListeners(container: View) {
        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val newWidth = (currentWidthPx * detector.scaleFactor)
                        .roundToInt()
                        .coerceIn(minWidthPx, maxWidthPx)
                    if (newWidth != currentWidthPx) {
                        currentWidthPx = newWidth
                        layoutParams.width = currentWidthPx
                        layoutParams.height = (currentWidthPx * 9f / 16f).roundToInt()
                        runCatching { windowManager.updateViewLayout(container, layoutParams) }
                    }
                    return true
                }
            },
        )

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        container.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            if (scaleDetector.isInProgress) {
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).roundToInt()
                    val dy = (event.rawY - initialTouchY).roundToInt()
                    if (abs(dx) > 6 || abs(dy) > 6) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val metrics = resources.displayMetrics
                        layoutParams.x = (initialX + dx).coerceIn(0, (metrics.widthPixels - layoutParams.width).coerceAtLeast(0))
                        layoutParams.y = (initialY + dy).coerceIn(0, (metrics.heightPixels - layoutParams.height).coerceAtLeast(0))
                        runCatching { windowManager.updateViewLayout(container, layoutParams) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        toggleControlsVisibility()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun bindToSharedPlayer() {
        val service = PurePlaybackService.activeInstance
        val player = PurePlaybackService.getSharedPlayer()
        if (player != null) {
            service?.setFloatingModeActive(true)
            playerView?.player = player
            player.removeListener(playerListener)
            player.addListener(playerListener)
            updatePlayPauseIcon(player.isPlaying)
        }
        titleView?.text = PurePlaybackService.playerUiState.value.currentItem?.title ?: "Tube"
    }

    private fun updatePlayPauseIcon(isPlaying: Boolean) {
        playPauseButton?.setImageResource(
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        )
    }

    private fun toggleControlsVisibility() {
        val overlay = controlsOverlay ?: return
        if (overlay.visibility == View.VISIBLE) {
            mainHandler.removeCallbacks(hideControlsRunnable)
            overlay.visibility = View.GONE
        } else {
            showControlsTemporarily()
        }
    }

    private fun showControlsTemporarily() {
        val overlay = controlsOverlay ?: return
        mainHandler.removeCallbacks(hideControlsRunnable)
        overlay.alpha = 1f
        overlay.visibility = View.VISIBLE
        mainHandler.postDelayed(hideControlsRunnable, 3500L)
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics,
        ).roundToInt()

    companion object {
        private const val CHANNEL_ID = "purerust_floating_overlay"
        private const val NOTIFICATION_ID = 4202
        const val ACTION_CLOSE = "com.purerust.tube.floating.CLOSE"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun hasOverlayPermission(context: Context): Boolean =
            Settings.canDrawOverlays(context)

        fun createOverlayPermissionIntent(context: Context): Intent =
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun startOverlay(context: Context): Boolean {
            if (!hasOverlayPermission(context)) return false
            val intent = Intent(context, FloatingOverlayService::class.java)
            context.startForegroundService(intent)
            return true
        }

        fun stopOverlay(context: Context) {
            context.stopService(Intent(context, FloatingOverlayService::class.java))
        }
    }
}
