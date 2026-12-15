package com.kiyori.runtime.browser.browser

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import com.kiyori.platform.util.AppLogger

/**
 * Keeps the active WebView attached while Browser Home is not composed.
 *
 * This object owns no browser state. The WindowManager root is invisible, non-focusable and
 * non-touchable; its only child is the same WebView owned by the active
 * StandardBrowserSessionTools WebSession. Its layout follows the active session viewport so page
 * JavaScript and browser tools observe the same geometry.
 */
internal class BrowserBackgroundAnchor(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val webViewHost = WebSessionWebViewHost()
    private val container =
        FrameLayout(appContext).apply {
            setBackgroundColor(Color.TRANSPARENT)
            // API 34 起需要真实合成帧。透明度交给窗口，View 的 alpha=0 会让渲染器跳过子树。
            if (android.os.Build.VERSION.SDK_INT < 34) alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isClickable = false
            isFocusable = false
            webViewHost.attachContainer(this)
        }

    private var params: WindowManager.LayoutParams? = null
    private var viewportSize: BrowserViewportSize? = null
    private var capture: Capture? = null

    /** 独占后台容器的滚动位置。前台交接先撤销租约，迟到的 finally 不得移动新页面。 */
    inner class Capture(private val view: WebView) {
        val aperture = windowArea(view)
        private var panX = 0
        private var panY = 0

        fun validate() {
            check(capture === this && view.parent === container && isAssignedTo(view) &&
                container.scrollX == panX && container.scrollY == panY &&
                windowArea(view) == aperture) {
                "Background capture window changed during screenshot"
            }
        }

        fun position(tile: BrowserSurfaceTile) {
            validate()
            panX = tile.panX
            panY = tile.panY
            container.scrollTo(panX, panY)
        }

        fun close() {
            if (capture !== this) return
            capture = null
            container.scrollTo(0, 0)
        }
    }

    // 透明锚点本身就是 ViewRoot 的根。对它取可见区域，不受子 WebView 滚动或本次平移影响。
    private fun windowArea(view: WebView): Rect {
        val area = Rect()
        check(container === view.rootView && container.isAttachedToWindow && container.getGlobalVisibleRect(area)) {
            "Background browser has no capture surface"
        }
        area.offset(-view.left, -view.top)
        return area
    }

    fun beginCapture(view: WebView): Capture {
        check(capture == null && isAssignedTo(view) && view.parent === container &&
            container.scrollX == 0 && container.scrollY == 0) { "Background browser capture is unavailable" }
        return Capture(view).also { capture = it }
    }

    val isAttached: Boolean
        get() = params != null

    val isWindowAttachedToRoot: Boolean
        get() = container.isAttachedToWindow

    fun ensureAttached(x: Int, y: Int): Boolean {
        if (isAttached) {
            moveTo(x, y)
            return true
        }
        // WindowManager.removeView() completes through ViewRoot on the render pipeline. Re-adding
        // the same root before its detach is observed can overlap two Surface lifecycles.
        if (container.isAttachedToWindow) {
            return false
        }
        val layoutParams = createLayoutParams(x, y)
        windowManager.addView(container, layoutParams)
        params = layoutParams
        return true
    }

    fun setActiveWebView(webView: WebView?) {
        if (!isAssignedTo(webView)) capture?.close()
        webViewHost.setActiveWebView(webView)
    }

    fun setViewportSize(width: Int?, height: Int?) {
        require((width == null) == (height == null)) {
            "Viewport width and height must be set together"
        }
        viewportSize =
            if (width == null) {
                null
            } else {
                BrowserViewportPolicy.requestedSize(width, requireNotNull(height))
            }
        webViewHost.setViewportSize(width, height)
        val size = currentWindowSize()
        val layoutParams = params ?: return
        if (layoutParams.width == size.width && layoutParams.height == size.height) {
            return
        }
        layoutParams.width = size.width
        layoutParams.height = size.height
        if (container.windowToken != null) {
            windowManager.updateViewLayout(container, layoutParams)
        }
    }

    fun detachActiveWebView(): WebView? {
        capture?.close()
        return webViewHost.detachActiveWebView()
    }

    fun isAssignedTo(webView: WebView?): Boolean = webViewHost.isAssignedTo(webView)

    fun moveTo(x: Int, y: Int) {
        val layoutParams = params ?: return
        if (layoutParams.x == x && layoutParams.y == y) {
            return
        }
        layoutParams.x = x
        layoutParams.y = y
        if (container.windowToken != null) {
            windowManager.updateViewLayout(container, layoutParams)
        }
    }

    fun detachWindow() {
        capture?.close()
        if (!isAttached) {
            return
        }
        windowManager.removeView(container)
        params = null
    }

    fun destroy() {
        webViewHost.clear()
        try {
            detachWindow()
        } catch (error: Exception) {
            AppLogger.w("BrowserBackgroundAnchor", "Failed to destroy browser background anchor", error)
            params = null
        }
    }

    private fun createLayoutParams(x: Int, y: Int): WindowManager.LayoutParams {
        val size = currentWindowSize()
        return WindowManager.LayoutParams(
            size.width,
            size.height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            BrowserBackgroundAnchorPolicy.anchorFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = 0f
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
    }

    private fun currentWindowSize(): BrowserViewportSize {
        val metrics = appContext.resources.displayMetrics
        // WebView 保留完整布局，仅限制透明窗口的缓冲分配。实际窗口还可能被系统进一步裁小。
        return BrowserViewportPolicy.hostSize(
            requestedWidth = viewportSize?.width?.coerceAtMost(metrics.widthPixels),
            requestedHeight = viewportSize?.height?.coerceAtMost(metrics.heightPixels),
            defaultWidth = metrics.widthPixels,
            defaultHeight = metrics.heightPixels,
        )
    }
}
