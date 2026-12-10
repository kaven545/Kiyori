package com.kiyori.runtime.browser.browser

import android.graphics.Bitmap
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

    suspend fun capture(webView: WebView, window: Window, region: Rect? = null, validate: () -> Unit = {}): Bitmap {
        val completed = AtomicReference<Bitmap?>()
        try {
            val result = withTimeoutOrNull(10_000L) {
                withContext(Dispatchers.Main.immediate) {
                    sourceRect(webView, window, region)
                    validate()
                    awaitFrame(webView, validate)
                    val source = sourceRect(webView, window, region)
                    val bitmap = Bitmap.createBitmap(source.width(), source.height(), Bitmap.Config.ARGB_8888)
                    // 请求无法取消；超时/取消后 bitmap 仍归 PixelCopy，必须等回调到达才回收。
                    suspendCancellableCoroutine<Bitmap> { continuation ->
                        try {
                            PixelCopy.request(window, source, bitmap, { code ->
                                if (!continuation.isActive) {
                                    bitmap.recycle()
                                } else if (code != PixelCopy.SUCCESS) {
                                    bitmap.recycle()
                                    continuation.resumeWithException(IllegalStateException("Window PixelCopy failed: code=$code"))
                                } else {
                                    try {
                                        validate()
                                        check(source == sourceRect(webView, window, region)) { "Browser moved during screenshot" }
                                        completed.set(bitmap)
                                        continuation.resume(bitmap, onCancellation = { _, value, _ ->
                                            if (completed.compareAndSet(value, null)) value.recycle()
                                        })
                                    } catch (error: Exception) {
                                        bitmap.recycle()
                                        continuation.resumeWithException(error)
                                    }
                                }
                            }, main)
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

    private fun sourceRect(view: WebView, window: Window, region: Rect?): Rect {
        checkPresentation(view, window)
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
