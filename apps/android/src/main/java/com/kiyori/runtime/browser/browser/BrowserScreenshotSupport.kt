package com.kiyori.runtime.browser.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.Window
import com.ai.assistance.operit.core.application.ActivityLifecycleManager
import com.kiyori.runtime.tools.ArtifactStorageAccess
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal val screenshotMutex = Mutex()

internal suspend fun StandardBrowserSessionTools.takeScreenshot(
    session: BrowserToolSession, filename: String?, type: String, fullPage: Boolean, ref: String?, selector: String? = null,
    viewport: BrowserViewportSize? = null,
): JSONObject = withTimeoutOrNull(45_000L) {
    val document = session.credentialDocumentToken
    fun checkTarget() {
        check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id &&
            session.credentialDocumentToken == document) { "Browser session or document changed during screenshot" }
    }
    screenshotMutex.withLock {
        val chatId = ArtifactStorageAccess.currentChatId()
        withContext(Dispatchers.Main.immediate) { checkTarget() }
        val metrics = viewport?.let {
            val host = BrowserViewportPolicy.checkedLayout(it, context.applicationContext.resources.displayMetrics.density)
            if (selector == null && ref == null) BrowserScreenshotPolicy.checkSize(host.width, host.height)
            kotlinx.coroutines.runInterruptible(Dispatchers.IO) { resizeBrowserViewport(session, it, document) }
        }
        // 前台已打开浏览器时使用窗口 PixelCopy；否则保持在后台悬浮球锚点中零打断离屏截屏，绝不抢占用户页面。
        val foregroundWindow = resolveForegroundBrowserWindowIfVisible(session)
        val useBackgroundAnchor = foregroundWindow == null
        if (useBackgroundAnchor) {
            prepareBackgroundAnchorForScreenshot(session)
        }
        val webView = session.webView
        val original = withContext(Dispatchers.Main.immediate) {
            checkTarget()
            if (viewport != null) {
                val host = BrowserViewportPolicy.checkedLayout(viewport, context.applicationContext.resources.displayMetrics.density)
                check(webView.width == host.width && webView.height == host.height) { "Viewport changed after resize" }
            }
            intArrayOf(webView.scrollX, webView.scrollY, webView.width, webView.height)
        }
        var anchor: BrowserBackgroundAnchor.Capture? = null
        var ownedScrollX = original[0]
        var ownedScrollY = original[1]
        fun validate() {
            checkTarget()
            if (useBackgroundAnchor) check(browserHost?.ownsBackgroundView(webView) == true) {
                "Browser presentation changed during background screenshot"
            }
            anchor?.validate()
            check(webView.width == original[2] && webView.height == original[3] &&
                webView.scrollX == ownedScrollX && webView.scrollY == ownedScrollY) { "Browser viewport or scroll changed during screenshot" }
        }
        suspend fun captureFrame(region: Rect? = null): Bitmap =
            if (foregroundWindow != null) {
                BrowserSurfaceCapture.capture(webView, foregroundWindow, region, ::validate)
            } else {
                BrowserSurfaceCapture.captureBackground(webView, region, ::validate)
            }
        var bitmap: Bitmap? = null
        try {
            if (useBackgroundAnchor) withContext(Dispatchers.Main.immediate) {
                validate()
                browserHost?.setAgentBackgroundActivity(active = true, capturingScreenshot = true)
            }
            val element = if (ref != null || selector != null) {
                val region = withContext(Dispatchers.IO) { resolveElementRect(webView, ref, selector) }
                    ?: error("Screenshot target was not found")
                withContext(Dispatchers.Main.immediate) {
                    // resolveElementRect 显式滚入目标；之后的用户滚动必须使捕获失效。
                    ownedScrollX = webView.scrollX
                    ownedScrollY = webView.scrollY
                    validate()
                }
                region
            } else null
            val crop = if (fullPage) null else BrowserScreenshotPolicy.viewportCrop(original[2], original[3], element)
            val (width, height) = if (crop == null) {
                withContext(Dispatchers.IO) { resolveFullPageBitmapSize(webView) }
            } else crop.width() to crop.height()
            val pages = if (crop == null) BrowserScreenshotPolicy.tiles(width, height, original[2], original[3])
                else listOf(BrowserScreenshotTile(0, 0, ownedScrollX, ownedScrollY, crop))
            if (useBackgroundAnchor && android.os.Build.VERSION.SDK_INT >= 34) {
                withContext(Dispatchers.Main.immediate) {
                    validate()
                    anchor = checkNotNull(browserHost).beginBackgroundCapture(webView)
                }
            }
            val surfaces = BrowserScreenshotPolicy.planSurfaces(pages, anchor?.aperture)
            val copies = surfaces.sumOf { it.size }
            // 整页和窗口共用一个输出缓冲，不为每个页面块再分配一张完整的视口图。
            val canvas = if (copies > 1) {
                val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap = output
                Canvas(output)
            } else null
            for ((index, page) in pages.withIndex()) {
                if (fullPage) withContext(Dispatchers.Main.immediate) {
                    validate()
                    webView.scrollTo(page.scrollX, page.scrollY)
                    ownedScrollX = page.scrollX
                    ownedScrollY = page.scrollY
                }
                for (tile in surfaces[index]) {
                    if (anchor != null) withContext(Dispatchers.Main.immediate) {
                        validate()
                        anchor.position(tile)
                    }
                    val image = captureFrame(tile.source)
                    if (canvas == null) {
                        bitmap = image
                    } else try {
                        val x = page.x + tile.source.left - page.source.left
                        val y = page.y + tile.source.top - page.source.top
                        canvas.drawBitmap(image, x.toFloat(), y.toFloat(), null)
                    } finally {
                        image.recycle()
                    }
                }
                if (fullPage) check(withContext(Dispatchers.IO) { resolveFullPageBitmapSize(webView) } == (width to height)) {
                    "Page dimensions changed during full-page screenshot"
                }
            }
            withContext(Dispatchers.Main.immediate) {
                validate()
                anchor?.close()
            }
            val captured = requireNotNull(bitmap)
            val uniformBlankWarning = useBackgroundAnchor && BrowserSurfaceCapture.isLikelyUniformBlank(captured)
            withContext(Dispatchers.IO) {
                val png = type == "png"
                val output = resolveBrowserOutputFile(filename, "page", if (png) "png" else "jpg", chatId)
                try {
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { stream ->
                        check(captured.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, stream)) { "Screenshot encoding failed" }
                    }
                    JSONObject().put("path", output.absolutePath).put("width", captured.width).put("height", captured.height)
                        .put("bytes", output.length()).put("mimeType", if (png) "image/png" else "image/jpeg")
                        .put("captureMethod", when {
                            !useBackgroundAnchor -> "window_pixelcopy"
                            android.os.Build.VERSION.SDK_INT >= 34 -> "background_anchor_pixelcopy"
                            else -> "background_anchor_render"
                        })
                        .put("keptInBackground", useBackgroundAnchor)
                        .put("fullPageStitched", fullPage)
                        .put("viewportWidthPx", original[2]).put("viewportHeightPx", original[3])
                        .put("frameCopies", copies)
                        .put("viewportStitched", copies > pages.size)
                        .apply {
                            if (metrics != null) {
                                put("clientWidthCss", metrics.clientWidth).put("clientHeightCss", metrics.clientHeight)
                                put("innerWidthCss", metrics.innerWidth).put("innerHeightCss", metrics.innerHeight)
                                put("visualWidthCss", metrics.visualWidth).put("visualHeightCss", metrics.visualHeight)
                            }
                            anchor?.aperture?.let {
                                put("windowWidthPx", it.width()).put("windowHeightPx", it.height())
                            }
                            if (copies > 1) put("timing", "Multiple rendered frames. Animation may differ across tiles.")
                        }
                        .put("hint", "Inspect with read_file(path, direct_image=true)")
                        .apply {
                            if (uniformBlankWarning) {
                                put("backgroundRenderWarning", "Uniform background frame. This is not visual verification. Check canvas readiness and document visibility. Background animation frames may pause. Inspect in foreground if needed.")
                            }
                        }
                } catch (error: Exception) {
                    if ((filename.isNullOrBlank() || !File(filename).isAbsolute) && !output.delete()) {
                        error.addSuppressed(java.io.IOException("Cannot remove incomplete screenshot"))
                    }
                    throw error
                }
            }
        } finally {
            try {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    anchor?.close()
                    // 只撤销仍属于本次操作的滚动，不覆盖手动滚动或新文档。
                    if (sessionById(session.id) === session && session.credentialDocumentToken == document &&
                        webView.scrollX == ownedScrollX && webView.scrollY == ownedScrollY) webView.scrollTo(original[0], original[1])
                    if (useBackgroundAnchor) {
                        browserHost?.setAgentBackgroundActivity(active = false, capturingScreenshot = false)
                    }
                }
            } finally { bitmap?.recycle() }
        }
    }
} ?: error("Screenshot timed out after 45 seconds")

private suspend fun StandardBrowserSessionTools.resolveForegroundBrowserWindowIfVisible(session: BrowserToolSession): Window? {
    val window = withContext(Dispatchers.Main.immediate) {
        if (browserHost?.hasAppPresentation() != true) return@withContext null
        check(StandardBrowserSessionTools.activeSessionId == session.id && sessionById(session.id) === session) {
            "Active browser tab changed before foreground capture"
        }
        ensureSessionAttachedOnMain(session.id)
        val activity = ActivityLifecycleManager.getCurrentActivity()
        check(activity != null && ActivityLifecycleManager.isAppInForeground() && !activity.isFinishing && !activity.isDestroyed) {
            "Browser is assigned to the app window but the activity is not visible"
        }
        // 前台窗口检查失败（包括 FLAG_SECURE）不能被误判成后台截图并白等八秒。
        BrowserSurfaceCapture.checkPresentation(session.webView, activity.window)
        activity.window
    } ?: return null
    BrowserSurfaceCapture.awaitReady(session.webView, window) {
        check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id) { "Browser changed while waiting for presentation" }
    }
    return window
}

private suspend fun StandardBrowserSessionTools.prepareBackgroundAnchorForScreenshot(session: BrowserToolSession) {
    withContext(Dispatchers.Main.immediate) {
        check(StandardBrowserSessionTools.activeSessionId == session.id && sessionById(session.id) === session &&
            browserHost?.hasAppPresentation() != true) { "Browser presentation changed before background capture" }
        ensureBackgroundAnchorOnMain(context.applicationContext)
        ensureSessionAttachedOnMain(session.id)
    }
    val deadline = SystemClock.uptimeMillis() + 8_000L
    var previous: Pair<Int, Int>? = null
    while (SystemClock.uptimeMillis() < deadline) {
        val ready = withContext(Dispatchers.Main.immediate) {
            check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id) {
                "Browser session changed while preparing background screenshot"
            }
            val view = session.webView
            // 旧宿主移交及 resize 会短暂留下有效的旧尺寸。只在同一后台宿主布局稳定后冻结视口。
            val size = if (browserHost?.ownsBackgroundView(view) == true && view.isAttachedToWindow &&
                !view.rootView.isLayoutRequested &&
                !view.isLayoutRequested && view.width > 0 && view.height > 0) view.width to view.height else null
            (size != null && size == previous).also { previous = size }
        }
        if (ready) return
        delay(32)
    }
    error("Background browser anchor was not attached with a valid viewport within 8 seconds")
}
