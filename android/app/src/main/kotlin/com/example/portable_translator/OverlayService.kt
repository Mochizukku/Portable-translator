package com.example.portable_translator

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class OverlayService : Service() {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        const val ACTION_START = "com.example.portable_translator.ACTION_START"
        const val ACTION_UPDATE_PROFILE = "com.example.portable_translator.ACTION_UPDATE_PROFILE"
        const val ACTION_STOP = "com.example.portable_translator.ACTION_STOP"

        const val EXTRA_PROFILE_JSON = "extra_profile_json"
        const val EXTRA_PROJECTION_RESULT_CODE = "extra_projection_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"

        private const val NOTIFICATION_CHANNEL_ID = "portable_translator_overlay"
        private const val NOTIFICATION_ID = 1001
        private const val PULL_THRESHOLD_DP = 48f
        private const val EDGE_HIT_WIDTH_DP = 22f
        private const val EDGE_PILL_WIDTH_DP = 6f
        private const val EDGE_PILL_HEIGHT_DP = 76f
        private const val LIVE_INTERVAL_MS = 1500L
        private const val OVERLAY_HIDE_DELAY_MS = 120L
    }

    private enum class DragMode { NONE, VERTICAL, HORIZONTAL }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private lateinit var screenCaptureManager: ScreenCaptureManager
    private val translationEngine = TranslationEngine()

    private var translationOverlayView: TranslationOverlayView? = null
    private var edgeHandleView: View? = null
    private var edgeParams: WindowManager.LayoutParams? = null
    private var toolbarView: View? = null
    private var toolbarParams: WindowManager.LayoutParams? = null
    private var regionSelectorView: View? = null

    private var currentProfile: GameProfile = GameProfile()
    private var selectedRegion: Rect? = null
    private var isLiveMode: Boolean = false
    private var isTranslating: Boolean = false

    private var langButton: TextView? = null
    private var liveButton: TextView? = null
    private var regionButton: TextView? = null

    private val liveLoopRunnable = object : Runnable {
        override fun run() {
            if (!isLiveMode || !isRunning) return
            if (!isTranslating) {
                triggerTranslation(fromLiveLoop = true)
            }
            mainHandler.postDelayed(this, LIVE_INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        screenCaptureManager = ScreenCaptureManager(this) {
            showToast("Screen capture session ended")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_PROFILE -> {
                intent.getStringExtra(EXTRA_PROFILE_JSON)?.let { applyProfileJson(it) }
                return START_STICKY
            }
        }

        intent?.getStringExtra(EXTRA_PROFILE_JSON)?.let { applyProfileJson(it) }

        val resultCode = intent?.getIntExtra(EXTRA_PROJECTION_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val projectionData = intent?.let { extractProjectionData(it) }
        val hasProjectionToken = resultCode == Activity.RESULT_OK && projectionData != null

        // Android 14+ requires startForeground(MEDIA_PROJECTION) before getMediaProjection().
        startForegroundIfAllowed(hasProjectionToken)

        if (hasProjectionToken && !screenCaptureManager.isReady) {
            val started = screenCaptureManager.start(resultCode, projectionData!!)
            if (!started) {
                showToast("Failed to initialize screen capture")
                stopSelf()
                return START_NOT_STICKY
            }
        }

        if (translationOverlayView == null) {
            addTranslationOverlay()
        }
        if (edgeHandleView == null) {
            addEdgeHandle()
        }

        isRunning = true
        if (isLiveMode) {
            startLiveLoop()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopLiveLoop()
        mainHandler.removeCallbacksAndMessages(null)
        removeRegionSelector()
        removeToolbar()
        removeEdgeHandle()
        removeTranslationOverlay()
        screenCaptureManager.release()
        translationEngine.close()
        super.onDestroy()
    }

    private fun extractProjectionData(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
        }

    private fun applyProfileJson(json: String) {
        currentProfile = GameProfile.fromJson(json)
        isLiveMode = currentProfile.captureMode == "live"
        if (isLiveMode && isRunning) {
            startLiveLoop()
        } else {
            stopLiveLoop()
        }
        refreshToolbarLabels()
    }

    private fun startForegroundIfAllowed(hasProjectionToken: Boolean) {
        createNotificationChannel()
        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (hasProjectionToken) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (hasProjectionToken) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Game Translator Overlay",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active while the floating game translator edge handle is shown"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, OverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("Game Translator Active")
            .setContentText("Drag the edge pill inward to open translator tools")
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setOngoing(true)
            .setContentIntent(contentPendingIntent)
            .addAction(
                Notification.Action.Builder(null, "Stop", stopPendingIntent).build()
            )
            .build()
    }

    // --- Pass-Through Translation Layer (WindowManager Layer 2) ---

    private fun addTranslationOverlay() {
        val overlay = TranslationOverlayView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        translationOverlayView = overlay
        windowManager.addView(overlay, params)
    }

    private fun removeTranslationOverlay() {
        translationOverlayView?.let { runCatching { windowManager.removeView(it) } }
        translationOverlayView = null
    }

    // --- Capture -> ML Kit OCR -> Translate -> Render Pipeline ---

    private fun triggerTranslation(fromLiveLoop: Boolean = false) {
        if (isTranslating) return
        if (!screenCaptureManager.isReady) {
            if (!fromLiveLoop) showToast("Screen capture is not active")
            return
        }

        isTranslating = true
        if (!fromLiveLoop) {
            hideToolbar()
        }

        // Temporarily hide our own translation boxes so OCR reads clean game text.
        translationOverlayView?.visibility = View.INVISIBLE

        val cropRect = selectedRegion
        mainHandler.postDelayed({
            screenCaptureManager.captureFrame(cropRect) { bitmap ->
                translationOverlayView?.visibility = View.VISIBLE
                if (bitmap == null) {
                    isTranslating = false
                    if (!fromLiveLoop) showToast("Could not capture frame")
                    return@captureFrame
                }

                val offsetX = cropRect?.left ?: 0
                val offsetY = cropRect?.top ?: 0
                translationEngine.processBitmap(
                    bitmap = bitmap,
                    profile = currentProfile,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    onComplete = { blocks ->
                        bitmap.recycle()
                        isTranslating = false
                        translationOverlayView?.setBlocks(blocks)
                        if (blocks.isEmpty() && !fromLiveLoop) {
                            showToast("No text detected")
                        }
                    },
                    onError = { errorMsg ->
                        bitmap.recycle()
                        isTranslating = false
                        if (!fromLiveLoop) showToast(errorMsg)
                    }
                )
            }
        }, OVERLAY_HIDE_DELAY_MS)
    }

    private fun startLiveLoop() {
        mainHandler.removeCallbacks(liveLoopRunnable)
        mainHandler.post(liveLoopRunnable)
    }

    private fun stopLiveLoop() {
        mainHandler.removeCallbacks(liveLoopRunnable)
    }

    // --- Region Selector Overlay ---

    private fun openRegionSelector() {
        if (regionSelectorView != null) return
        hideToolbar()
        edgeHandleView?.visibility = View.INVISIBLE

        val selector = object : View(this) {
            private val scrimPaint = Paint().apply {
                color = Color.argb(95, 0, 0, 0)
                style = Paint.Style.FILL
            }
            private val boxFillPaint = Paint().apply {
                color = Color.argb(45, 0, 229, 255)
                style = Paint.Style.FILL
            }
            private val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(0, 229, 255)
                style = Paint.Style.STROKE
                strokeWidth = dpToPx(2f).toFloat()
            }
            private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics
                )
                textAlign = Paint.Align.CENTER
            }

            private var startX = 0f
            private var startY = 0f
            private var currentRect: Rect? = null

            override fun onDraw(canvas: Canvas) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
                canvas.drawText(
                    "Drag to select translation region",
                    width / 2f,
                    dpToPx(64f).toFloat(),
                    hintPaint
                )
                currentRect?.let { r ->
                    canvas.drawRect(r, boxFillPaint)
                    canvas.drawRect(r, boxBorderPaint)
                }
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX
                        startY = event.rawY
                        currentRect = Rect(
                            startX.roundToInt(),
                            startY.roundToInt(),
                            startX.roundToInt(),
                            startY.roundToInt()
                        )
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val left = min(startX, event.rawX).roundToInt()
                        val top = min(startY, event.rawY).roundToInt()
                        val right = max(startX, event.rawX).roundToInt()
                        val bottom = max(startY, event.rawY).roundToInt()
                        currentRect = Rect(left, top, right, bottom)
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val r = currentRect
                        removeRegionSelector()
                        edgeHandleView?.visibility = View.VISIBLE
                        if (r != null && r.width() >= dpToPx(24f) && r.height() >= dpToPx(24f)) {
                            selectedRegion = r
                            refreshToolbarLabels()
                            triggerTranslation(fromLiveLoop = false)
                        } else {
                            showToast("Region too small; cancelled")
                        }
                        return true
                    }
                }
                return super.onTouchEvent(event)
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        regionSelectorView = selector
        windowManager.addView(selector, params)
    }

    private fun removeRegionSelector() {
        regionSelectorView?.let { runCatching { windowManager.removeView(it) } }
        regionSelectorView = null
    }

    // --- XArena-Style Edge Pill & Toolbar (WindowManager Layer 1) ---

    private fun addEdgeHandle() {
        val screenHeight = resources.displayMetrics.heightPixels
        val hitWidthPx = dpToPx(EDGE_HIT_WIDTH_DP)
        val pillWidthPx = dpToPx(EDGE_PILL_WIDTH_DP)
        val pillHeightPx = dpToPx(EDGE_PILL_HEIGHT_DP)
        val pullThresholdPx = dpToPx(PULL_THRESHOLD_DP).toFloat()
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        val pillVisual = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = pillWidthPx / 2f
                setColor(Color.argb(190, 235, 245, 255))
                setStroke(dpToPx(1f), Color.argb(140, 0, 229, 255))
            }
        }

        val container = FrameLayout(this).apply {
            addView(
                pillVisual,
                FrameLayout.LayoutParams(pillWidthPx, pillHeightPx).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    marginEnd = dpToPx(3f)
                }
            )
        }

        val params = WindowManager.LayoutParams(
            hitWidthPx,
            pillHeightPx + dpToPx(16f),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 0
            y = (screenHeight * 0.35f).roundToInt()
        }

        var downRawX = 0f
        var downRawY = 0f
        var initialY = 0
        var dragMode = DragMode.NONE
        var triggeredPull = false

        container.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    initialY = params.y
                    dragMode = DragMode.NONE
                    triggeredPull = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY

                    if (dragMode == DragMode.NONE && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragMode = if (abs(dy) > abs(dx)) DragMode.VERTICAL else DragMode.HORIZONTAL
                    }

                    when (dragMode) {
                        DragMode.VERTICAL -> {
                            val maxY = (screenHeight - params.height - dpToPx(24f)).coerceAtLeast(0)
                            params.y = (initialY + dy.roundToInt()).coerceIn(dpToPx(24f), maxY)
                            windowManager.updateViewLayout(view, params)
                        }
                        DragMode.HORIZONTAL -> {
                            val inwardPull = -dx
                            if (inwardPull > 0f) {
                                pillVisual.translationX = -(inwardPull.coerceAtMost(pullThresholdPx) * 0.25f)
                                pillVisual.alpha = 1f
                                if (!triggeredPull && inwardPull >= pullThresholdPx) {
                                    triggeredPull = true
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    showToolbar()
                                }
                            }
                        }
                        DragMode.NONE -> Unit
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pillVisual.translationX = 0f
                    pillVisual.alpha = 0.85f
                    dragMode = DragMode.NONE
                    true
                }
                else -> false
            }
        }

        edgeHandleView = container
        edgeParams = params
        windowManager.addView(container, params)
    }

    private fun removeEdgeHandle() {
        edgeHandleView?.let { runCatching { windowManager.removeView(it) } }
        edgeHandleView = null
        edgeParams = null
    }

    private fun showToolbar() {
        if (toolbarView != null) return
        edgeHandleView?.visibility = View.INVISIBLE

        val pullBackThresholdPx = dpToPx(PULL_THRESHOLD_DP).toFloat()
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f

        val panel = object : LinearLayout(this) {
            override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downRawX = event.rawX
                    MotionEvent.ACTION_MOVE -> {
                        val outwardDrag = event.rawX - downRawX
                        if (outwardDrag > touchSlop) return true
                    }
                }
                return super.onInterceptTouchEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(10f), dpToPx(10f), dpToPx(10f), dpToPx(10f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(14f).toFloat()
                setColor(Color.argb(232, 22, 25, 34))
                setStroke(dpToPx(1f), Color.argb(120, 0, 229, 255))
            }
        }

        val header = TextView(this).apply {
            text = "Translator"
            setTextColor(Color.argb(180, 180, 225, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dpToPx(6f))
        }
        panel.addView(header)

        val translateBtn = createToolbarButton("Translate Now") {
            triggerTranslation(fromLiveLoop = false)
        }
        val regionBtn = createToolbarButton(regionLabel()) {
            if (selectedRegion != null) {
                selectedRegion = null
                refreshToolbarLabels()
                showToast("Switched to Full Screen")
            } else {
                openRegionSelector()
            }
        }.also { regionButton = it }

        val liveBtn = createToolbarButton(liveLabel()) {
            isLiveMode = !isLiveMode
            if (isLiveMode) startLiveLoop() else stopLiveLoop()
            refreshToolbarLabels()
        }.also { liveButton = it }

        val langBtn = createToolbarButton(langLabel()) {
            val nextLang = when (currentProfile.sourceLang) {
                "zh" -> "ja"
                "ja" -> "id"
                else -> "zh"
            }
            currentProfile = currentProfile.copy(
                sourceLang = nextLang,
                ocrScript = GameProfile.scriptForLang(nextLang)
            )
            refreshToolbarLabels()
        }.also { langButton = it }

        val clearBtn = createToolbarButton("Clear / Hide", isDanger = true) {
            isLiveMode = false
            stopLiveLoop()
            translationOverlayView?.clear()
            hideToolbar()
        }

        listOf(translateBtn, regionBtn, liveBtn, langBtn, clearBtn).forEachIndexed { idx, btn ->
            panel.addView(
                btn,
                LinearLayout.LayoutParams(
                    dpToPx(132f),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dpToPx(6f)
                }
            )
        }

        panel.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> {
                    hideToolbar()
                    true
                }
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val outwardDrag = event.rawX - downRawX
                    if (outwardDrag >= pullBackThresholdPx) {
                        hideToolbar()
                    }
                    true
                }
                else -> false
            }
        }

        val screenHeight = resources.displayMetrics.heightPixels
        val anchorY = edgeParams?.y ?: (screenHeight / 3)
        val clampedY = anchorY.coerceIn(
            dpToPx(32f),
            (screenHeight - dpToPx(280f)).coerceAtLeast(dpToPx(32f))
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dpToPx(12f)
            y = clampedY
        }

        toolbarView = panel
        toolbarParams = params
        windowManager.addView(panel, params)
    }

    private fun hideToolbar() {
        removeToolbar()
        edgeHandleView?.visibility = View.VISIBLE
    }

    private fun removeToolbar() {
        toolbarView?.let { runCatching { windowManager.removeView(it) } }
        toolbarView = null
        toolbarParams = null
        langButton = null
        liveButton = null
        regionButton = null
    }

    private fun createToolbarButton(
        label: String,
        isDanger: Boolean = false,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        setTextColor(if (isDanger) Color.rgb(255, 138, 128) else Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER
        setPadding(dpToPx(10f), dpToPx(8f), dpToPx(10f), dpToPx(8f))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(8f).toFloat()
            setColor(
                if (isDanger) Color.argb(180, 64, 28, 32)
                else Color.argb(190, 40, 48, 66)
            )
        }
        setOnClickListener { onClick() }
    }

    private fun refreshToolbarLabels() {
        langButton?.text = langLabel()
        liveButton?.text = liveLabel()
        regionButton?.text = regionLabel()
    }

    private fun langLabel(): String = "Lang: ${currentProfile.sourceLang.uppercase()} -> EN"
    private fun liveLabel(): String = if (isLiveMode) "Live Mode: ON" else "Live Mode: OFF"
    private fun regionLabel(): String = if (selectedRegion != null) "Region: Clear" else "Region Select"

    private fun showToast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dpToPx(dp: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            resources.displayMetrics
        ).roundToInt()
}
