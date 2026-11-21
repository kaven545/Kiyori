package com.kiyori.runtime.tools.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.kiyori.platform.util.AppLogger
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Dedicated manager for capturing screenshots using Android's MediaProjection API.
 * This is used for Standard permission level users who don't have ADB access.
 */
class MediaProjectionCaptureManager(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val onStopped: (() -> Unit)? = null,
) {

    companion object {
        private const val TAG = "MediaProjectionCapture"
    }

    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var latestImage: Image? = null

    private val callbackHandler = Handler(Looper.getMainLooper())
    private var projectionCallback: MediaProjection.Callback? = null
    val isReady: Boolean get() = virtualDisplay != null
    
    /**
     * Set up the virtual display using the MediaProjection token.
     */
    @Synchronized
    fun setupDisplay() {
        if (virtualDisplay != null) return
        
        try {
            ensureProjectionCallbackRegistered()

            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)

            val bounds = if (Build.VERSION.SDK_INT >= 30) windowManager.maximumWindowMetrics.bounds else null
            val width = bounds?.width() ?: metrics.widthPixels
            val height = bounds?.height() ?: metrics.heightPixels
            val densityDpi = metrics.densityDpi

            // Using RGBA_8888
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
            imageReader = reader
            listenForFrames(reader)

            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR

            virtualDisplay = mediaProjection.createVirtualDisplay(
                    "OperitScreenCapture",
                    width,
                    height,
                    densityDpi,
                    flags,
                    reader.surface,
                    null,
                    null
            )
            
            AppLogger.d(TAG, "Created MediaProjection virtual display: ${width}x${height}")
        } catch (e: Exception) {
            try {
                imageReader?.close()
            } catch (_: Exception) {
            }
            imageReader = null
            AppLogger.e(TAG, "Failed to create MediaProjection virtual display", e)
        }
    }

    fun onDisplayConfigurationChanged() {
        // API 34+ 由 onCapturedContentResize 提供应用画面尺寸，不能以整屏尺寸覆盖它。
        if (Build.VERSION.SDK_INT >= 34) return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        resizeDisplay(metrics.widthPixels, metrics.heightPixels)
    }

    private fun ensureProjectionCallbackRegistered() {
        if (projectionCallback != null) return

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                AppLogger.w(TAG, "MediaProjection stopped")
                release()
                if (onStopped != null) onStopped.invoke() else if (MediaProjectionHolder.mediaProjection === mediaProjection) {
                    MediaProjectionHolder.clear(context)
                }
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                resizeDisplay(width, height)
            }
        }

        projectionCallback = callback
        try {
            mediaProjection.registerCallback(callback, callbackHandler)
        } catch (e: Exception) {
            projectionCallback = null
            AppLogger.e(TAG, "Failed to register MediaProjection callback", e)
        }
    }

    /** Android 14 的一次授权只允许创建一个 display；旋转/选定应用尺寸变化必须原地 resize。 */
    @Synchronized
    private fun resizeDisplay(width: Int, height: Int) {
        val display = virtualDisplay ?: return
        if (width <= 0 || height <= 0 || imageReader?.let { it.width == width && it.height == height } == true) return
        val replacement = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        try {
            display.surface = null
            display.resize(width, height, context.resources.configuration.densityDpi)
            display.surface = replacement.surface
            latestImage?.close(); latestImage = null
            imageReader?.close()
            imageReader = replacement
            listenForFrames(replacement)
        } catch (failure: Exception) {
            replacement.close()
            AppLogger.e(TAG, "Failed to resize MediaProjection display", failure)
            mediaProjection.stop()
        }
    }

    private fun listenForFrames(reader: ImageReader) {
        reader.setOnImageAvailableListener({ available ->
            synchronized(this) {
                if (imageReader === available) try {
                    val frame = available.acquireLatestImage()
                    if (frame != null) { latestImage?.close(); latestImage = frame }
                } catch (failure: Exception) {
                    AppLogger.e(TAG, "Failed to receive projection frame", failure)
                }
            }
        }, callbackHandler)
    }

    /**
     * Capture the latest frame as a raw bitmap.
     */
    @Synchronized
    fun captureToBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        var image: Image? = null
        return try {
            // Try to get the latest image
            // 持续取走队列，只保留一个原始帧；否则生产端满队列后停止推进，按球可能取到旧页面。
            image = latestImage ?: reader.acquireLatestImage()
            latestImage = null
            if (image == null) {
                 // Sometimes it takes a moment for the first frame to arrive
                 return null
            }

            projectionImageBitmap(image)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error capturing frame from MediaProjection", e)
            null
        } finally {
            image?.close()
        }
    }

    /**
     * Capture the latest frame to a file.
     */
    fun captureToFile(file: File): Boolean {
        val bitmap = captureToBitmap() ?: return false
        return try {
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return false
                }
            }
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error writing MediaProjection capture to file", e)
            false
        } finally {
            bitmap.recycle()
        }
    }

    @Synchronized
    fun release() {
        val display = virtualDisplay; virtualDisplay = null
        val frame = latestImage; latestImage = null
        val reader = imageReader; imageReader = null
        val callback = projectionCallback
        projectionCallback = null
        // 各资源独立释放，单个厂商实现抛错不能让其余窗口/帧仍被持有。
        listOf<() -> Unit>({ display?.release() }, { frame?.close() }, { reader?.close() }).forEach { release ->
            try { release() } catch (failure: Exception) { AppLogger.e(TAG, "Error releasing projection resource", failure) }
        }
        if (callback != null) {
            try {
                mediaProjection.unregisterCallback(callback)
            } catch (failure: Exception) {
                AppLogger.w(TAG, "Failed to unregister stopped projection callback", failure)
            }
        }
    }
}

/** 按有效像素拷贝 RGBA 行，兼容末行没有尾部 padding 的缓冲；避免裁剪回收同一 Bitmap。 */
internal fun projectionImageBitmap(image: Image): Bitmap {
    require(image.width > 0 && image.height > 0)
    val plane = image.planes[0]
    require(plane.pixelStride == 4 && plane.rowStride >= image.width * 4 && plane.rowStride % 4 == 0)
    val widthBytes = image.width * 4
    val source = plane.buffer.duplicate()
    require(source.remaining().toLong() >= (image.height - 1L) * plane.rowStride + widthBytes)
    val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
    try {
        if (plane.rowStride == widthBytes) bitmap.copyPixelsFromBuffer(source) else {
            val packed = ByteBuffer.allocateDirect(Math.multiplyExact(widthBytes, image.height))
            val start = source.position()
            repeat(image.height) { row ->
                val offset = start + row * plane.rowStride
                source.limit(offset + widthBytes); source.position(offset); packed.put(source)
            }
            packed.rewind(); bitmap.copyPixelsFromBuffer(packed)
        }
        return bitmap
    } catch (failure: Exception) { bitmap.recycle(); throw failure }
}
