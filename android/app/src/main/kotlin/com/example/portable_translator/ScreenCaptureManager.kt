package com.example.portable_translator

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Keeps a single MediaProjection + VirtualDisplay session alive while in-game
 * and captures frames strictly on demand (no continuous 60 fps polling).
 */
class ScreenCaptureManager(
    private val context: Context,
    private val onProjectionStopped: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth: Int = 0
    private var screenHeight: Int = 0
    private var screenDensityDpi: Int = 0

    val isReady: Boolean
        get() = mediaProjection != null && imageReader != null

    fun start(resultCode: Int, data: Intent): Boolean {
        release()

        val projectionManager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                ?: return false

        val projection = projectionManager.getMediaProjection(resultCode, data) ?: return false

        val metrics = getRealDisplayMetrics()
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensityDpi = metrics.densityDpi

        val thread = HandlerThread("ScreenCaptureThread").apply { start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler

        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post {
                        release()
                        onProjectionStopped()
                    }
                }
            },
            handler
        )

        val reader = ImageReader.newInstance(
            screenWidth,
            screenHeight,
            PixelFormat.RGBA_8888,
            2
        )

        val display = projection.createVirtualDisplay(
            "PortableTranslatorCapture",
            screenWidth,
            screenHeight,
            screenDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        mediaProjection = projection
        imageReader = reader
        virtualDisplay = display
        return true
    }

    /**
     * Captures a single frame on demand and optionally crops it to [cropRect].
     */
    fun captureFrame(cropRect: Rect?, onCaptured: (Bitmap?) -> Unit) {
        val reader = imageReader
        val handler = captureHandler
        if (reader == null || handler == null) {
            mainHandler.post { onCaptured(null) }
            return
        }

        handler.post {
            val image = reader.acquireLatestImage()
            if (image != null) {
                val bitmap = imageToBitmap(image, cropRect)
                image.close()
                mainHandler.post { onCaptured(bitmap) }
                return@post
            }

            // If no buffered frame is immediately ready, wait briefly for the next frame.
            var delivered = false
            val timeoutRunnable = Runnable {
                if (!delivered) {
                    delivered = true
                    reader.setOnImageAvailableListener(null, null)
                    mainHandler.post { onCaptured(null) }
                }
            }
            handler.postDelayed(timeoutRunnable, 400L)

            reader.setOnImageAvailableListener(
                { availableReader ->
                    if (delivered) return@setOnImageAvailableListener
                    val nextImage = availableReader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    delivered = true
                    handler.removeCallbacks(timeoutRunnable)
                    availableReader.setOnImageAvailableListener(null, null)
                    val bitmap = imageToBitmap(nextImage, cropRect)
                    nextImage.close()
                    mainHandler.post { onCaptured(bitmap) }
                },
                handler
            )
        }
    }

    fun release() {
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        runCatching { captureThread?.quitSafely() }

        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        captureHandler = null
        captureThread = null
    }

    private fun imageToBitmap(image: Image, cropRect: Rect?): Bitmap? {
        return runCatching {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width

            val fullBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            fullBitmap.copyPixelsFromBuffer(buffer)

            val trimmed = Bitmap.createBitmap(fullBitmap, 0, 0, image.width, image.height)
            if (trimmed !== fullBitmap) fullBitmap.recycle()

            if (cropRect == null || cropRect.isEmpty) {
                trimmed
            } else {
                val left = cropRect.left.coerceIn(0, trimmed.width - 1)
                val top = cropRect.top.coerceIn(0, trimmed.height - 1)
                val right = cropRect.right.coerceIn(left + 1, trimmed.width)
                val bottom = cropRect.bottom.coerceIn(top + 1, trimmed.height)
                val cropped = Bitmap.createBitmap(trimmed, left, top, right - left, bottom - top)
                if (cropped !== trimmed) trimmed.recycle()
                cropped
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getRealDisplayMetrics(): DisplayMetrics {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(metrics)
        return metrics
    }
}
