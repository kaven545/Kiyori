package com.kiyori.runtime.browser.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.webkit.WebView
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val BACKGROUND_RENDER_WARNING =
    "Uniform background frame. This is not visual verification. Check canvas readiness and document visibility. Background animation frames may pause. Inspect in foreground if needed."

/**
 * 仅真正单帧且该帧采样为单色的后台锚点截图才提示空帧。
 * 多帧拼接的最终合成图混合了不同块/滚动位置，不能再据合成图采样误报“单帧空帧”；前台窗口像素也不产生后台警告。
 */
internal fun backgroundRenderWarning(
    backgroundAnchor: Boolean,
    frameCopies: Int,
    uniformBlankFrame: Boolean,
): String? =
    if (backgroundAnchor && frameCopies == 1 && uniformBlankFrame) BACKGROUND_RENDER_WARNING else null

/** 与 Android Bitmap 解耦的单色帧采样，便于在纯 JVM 单测中覆盖采样点和边界。 */
internal fun isLikelyUniformBlankFrame(width: Int, height: Int, pixelAt: (Int, Int) -> Int): Boolean {
    if (width <= 0 || height <= 0) return true
    val sampleCols = 6
    val sampleRows = 6
    val firstPixel = pixelAt(width / 2, height / 2)
    for (r in 1..sampleRows) {
        val y = (height * r / (sampleRows + 1)).coerceIn(0, height - 1)
        for (c in 1..sampleCols) {
            val x = (width * c / (sampleCols + 1)).coerceIn(0, width - 1)
            if (pixelAt(x, y) != firstPixel) return false
        }
    }
    return true
}

/** 只复制真实窗口 Surface；禁止用软件重绘或页面 canvas 导出代替浏览器像素。 */
internal object BrowserSurfaceCapture {
    private val main = Handler(Looper.getMainLooper())

    suspend fun awaitReady(webView: WebView, window: Window, validate: () -> Unit) {
        checkNotNull(withTimeoutOrNull(10_000L) {
            withContext(Dispatchers.Main.immediate) {
                checkPresentation(webView, window)
                awaitFrame(webView, validate)
                checkPresentation(webView, window)
            }
        }) { "Browser presentation frame timed out after 10 seconds" }
    }

    suspend fun capture(webView: WebView, window: Window, region: Rect? = null, validate: () -> Unit = {}): Bitmap =
        captureWindow(webView, window, region, validate)

    private suspend fun captureWindow(webView: WebView, window: Window?, region: Rect?, validate: () -> Unit): Bitmap {
        val completed = AtomicReference<Bitmap?>()
        try {
            val result = withTimeoutOrNull(10_000L) {
                withContext(Dispatchers.Main.immediate) {
                    val root = webView.rootView
                    sourceRect(webView, window, region)
                    validate()
                    awaitFrame(webView, validate)
                    check(webView.rootView === root) { "Browser window changed before capture" }
                    val source = sourceRect(webView, window, region)
                    val bitmap = Bitmap.createBitmap(source.width(), source.height(), Bitmap.Config.ARGB_8888)
                    // 请求无法取消；超时/取消后 bitmap 仍归 PixelCopy，必须等回调到达才回收。
                    suspendCancellableCoroutine<Bitmap> { continuation ->
                        try {
                            val complete: (Int) -> Unit = { code ->
                                if (!continuation.isActive) {
                                    bitmap.recycle()
                                } else if (code != PixelCopy.SUCCESS) {
                                    bitmap.recycle()
                                    continuation.resumeWithException(IllegalStateException("Window PixelCopy failed: code=$code"))
                                } else {
                                    try {
                                        validate()
                                        check(webView.rootView === root && source == sourceRect(webView, window, region)) { "Browser moved during screenshot" }
                                        completed.set(bitmap)
                                        continuation.resume(bitmap, onCancellation = { _, value, _ ->
                                            if (completed.compareAndSet(value, null)) value.recycle()
                                        })
                                    } catch (error: Exception) {
                                        bitmap.recycle()
                                        continuation.resumeWithException(error)
                                    }
                                }
                            }
                            if (window != null) {
                                // Window 重载可按 surfaceInsets 修改传入的 Rect。保留窗口坐标用于回调校验。
                                PixelCopy.request(window, Rect(source), bitmap, { complete(it) }, main)
                            } else if (Build.VERSION.SDK_INT >= 34) {
                                // 只读取本应用的透明锚点 Surface。请求失败必须显式传播，不能切换到其他窗口。
                                val request = PixelCopy.Request.Builder.ofWindow(webView)
                                    .setSourceRect(Rect(source)).setDestinationBitmap(bitmap).build()
                                PixelCopy.request(request, webView.context.mainExecutor) { complete(it.status) }
                            } else {
                                error("PixelCopy without a Window requires Android 14 or later")
                            }
                        } catch (error: Exception) {
                            bitmap.recycle()
                            continuation.resumeWithException(error)
                        }
                    }
                }
            } ?: error("Browser frame/PixelCopy timed out after 10 seconds")
            completed.compareAndSet(result, null)
            return result
        } finally {
            // withContext 返回调用方时也可能被取消；已完成但未交出的结果仍由这里释放。
            completed.getAndSet(null)?.recycle()
        }
    }

    /**
     * 后台悬浮球（BrowserBackgroundAnchor）零打断离屏帧捕获：
     * WebView 已挂载在后台锚点并保持真实视口尺寸，等待最新视觉帧提交后直接按视口偏移绘制，
     * 全程不切换 Activity、不抢占用户前台页面。
     */
    suspend fun captureBackground(
        webView: WebView,
        region: Rect? = null,
        validate: () -> Unit = {},
    ): Bitmap {
        if (Build.VERSION.SDK_INT >= 34) return captureWindow(webView, null, region, validate)
        val completed = AtomicReference<Bitmap?>()
        try {
            val result = withTimeoutOrNull(10_000L) {
                withContext(Dispatchers.Main.immediate) {
                    check(webView.isAttachedToWindow && webView.width > 0 && webView.height > 0) {
                        "Background browser anchor is not attached or has empty viewport"
                    }
                    validate()
                    awaitBackgroundFrame(webView, validate)
                    validate()
                    val viewportWidth = webView.width
                    val viewportHeight = webView.height
                    val target = if (region != null) {
                        Rect(
                            region.left.coerceIn(0, viewportWidth),
                            region.top.coerceIn(0, viewportHeight),
                            region.right.coerceIn(0, viewportWidth),
                            region.bottom.coerceIn(0, viewportHeight),
                        )
                    } else {
                        Rect(0, 0, viewportWidth, viewportHeight)
                    }
                    check(target.width() > 0 && target.height() > 0) { "Background screenshot target region is empty" }
                    BrowserScreenshotPolicy.checkSize(target.width(), target.height())
                    val bitmap = Bitmap.createBitmap(target.width(), target.height(), Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.WHITE)
                        // View.draw already renders the scrolled viewport at the canvas origin. The
                        // target is a viewport-local crop, so translating by scroll again clips it.
                        canvas.translate(-target.left.toFloat(), -target.top.toFloat())
                        webView.draw(canvas)
                        completed.set(bitmap)
                        bitmap
                    } catch (error: Throwable) {
                        bitmap.recycle()
                        throw error
                    }
                }
            } ?: error("Background browser render capture timed out after 10 seconds")
            completed.compareAndSet(result, null)
            return result
        } finally {
            completed.getAndSet(null)?.recycle()
        }
    }

    /** 采样检测截屏是否为纯单色空帧（例如受保护视频/WebGL 独立 Surface 场景）。 */
    internal fun isLikelyUniformBlank(bitmap: Bitmap): Boolean =
        isLikelyUniformBlankFrame(bitmap.width, bitmap.height) { x, y -> bitmap.getPixel(x, y) }

    private suspend fun awaitBackgroundFrame(view: WebView, validate: () -> Unit) =
        suspendCancellableCoroutine<Unit> { continuation ->
            var finished = false
            fun complete() {
                if (finished) return
                finished = true
                if (!continuation.isActive) return
                try {
                    validate()
                    continuation.resume(Unit)
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
            continuation.invokeOnCancellation { finished = true }
            try {
                view.postVisualStateCallback(System.nanoTime(), object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        if (finished || !continuation.isActive) return
                        view.postOnAnimation { complete() }
                    }
                })
                view.invalidate()
            } catch (error: Exception) {
                finished = true
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }

    internal fun checkPresentation(view: WebView, window: Window) {
        check(Looper.myLooper() == Looper.getMainLooper())
        check(view.isAttachedToWindow && view.isShown && view.isHardwareAccelerated) {
            "Screenshot requires an attached, visible, hardware-rendered browser"
        }
        val decor = window.peekDecorView()
        check(decor != null && decor.isAttachedToWindow && view.rootView === decor.rootView) {
            "Browser is not attached to the capture window"
        }
        check(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0) { "Secure windows cannot be captured" }
        var ancestor: View? = view
        while (ancestor != null) {
            check(ancestor.alpha >= 0.999f && ancestor.scaleX == 1f && ancestor.scaleY == 1f &&
                ancestor.rotation == 0f && ancestor.rotationX == 0f && ancestor.rotationY == 0f) {
                "Screenshot requires an opaque, unscaled browser presentation"
            }
            ancestor = ancestor.parent as? View
        }
        check(view.width > 0 && view.height > 0) { "Browser viewport is empty" }
    }

    private fun sourceRect(view: WebView, window: Window?, region: Rect?): Rect {
        if (window != null) {
            checkPresentation(view, window)
        } else {
            val params = view.rootView.layoutParams as? WindowManager.LayoutParams
            check(view.isAttachedToWindow && view.isHardwareAccelerated && params != null &&
                params.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && params.alpha == 0f &&
                params.flags and WindowManager.LayoutParams.FLAG_SECURE == 0) {
                "Browser is no longer attached to the background capture window"
            }
        }
        val visibleScreen = Rect()
        check(view.getGlobalVisibleRect(visibleScreen)) { "Browser has no visible region" }
        val inWindow = IntArray(2).also(view::getLocationInWindow)
        // getGlobalVisibleRect 相对 root；PixelCopy(Window) 使用窗口坐标，不能混入屏幕/状态栏偏移。
        val rootWindow = IntArray(2).also(view.rootView::getLocationInWindow)
        visibleScreen.offset(rootWindow[0], rootWindow[1])
        return BrowserScreenshotPolicy.sourceRect(view.width, view.height, region, inWindow[0], inWindow[1], visibleScreen)
    }

    private suspend fun awaitFrame(view: WebView, validate: () -> Unit) = suspendCancellableCoroutine<Unit> { continuation ->
        val observer = view.viewTreeObserver
        var drawListener: ViewTreeObserver.OnDrawListener? = null
        var commit: Runnable? = null
        var finished = false
        fun cleanup() {
            if (observer.isAlive) {
                drawListener?.let(observer::removeOnDrawListener)
                if (Build.VERSION.SDK_INT >= 29) commit?.let(observer::unregisterFrameCommitCallback)
            }
            drawListener = null
            commit = null
        }
        fun complete() {
            if (finished) return
            finished = true
            cleanup()
            if (!continuation.isActive) return
            try {
                validate()
                continuation.resume(Unit)
            } catch (error: Exception) { continuation.resumeWithException(error) }
        }
        continuation.invokeOnCancellation { main.post { finished = true; cleanup() } }
        try {
            view.postVisualStateCallback(System.nanoTime(), object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (finished || !continuation.isActive) return
                    try {
                        validate()
                        if (Build.VERSION.SDK_INT >= 29) {
                            commit = Runnable { main.post { complete() } }
                            observer.registerFrameCommitCallback(requireNotNull(commit))
                        } else {
                            // API 26–28 没有帧提交回调：先观察真实 draw，再等待后续渲染帧。
                            drawListener = ViewTreeObserver.OnDrawListener {
                                if (finished) return@OnDrawListener
                                main.post {
                                    drawListener?.let { if (observer.isAlive) observer.removeOnDrawListener(it) }
                                    drawListener = null
                                    view.postOnAnimation { view.postOnAnimation { complete() } }
                                }
                            }
                            observer.addOnDrawListener(requireNotNull(drawListener))
                        }
                        view.invalidate()
                    } catch (error: Exception) {
                        finished = true
                        cleanup()
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
            view.invalidate()
        } catch (error: Exception) {
            finished = true
            cleanup()
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }
}
