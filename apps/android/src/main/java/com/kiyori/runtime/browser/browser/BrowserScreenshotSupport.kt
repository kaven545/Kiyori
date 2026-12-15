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

private val screenshotMutex = Mutex()

internal suspend fun StandardBrowserSessionTools.takeScreenshot(
    session: BrowserToolSession, filename: String?, type: String, fullPage: Boolean, ref: String?, selector: String? = null,
): JSONObject = withTimeoutOrNull(45_000L) {
    screenshotMutex.withLock {
        val chatId = ArtifactStorageAccess.currentChatId()
        // 前台已打开浏览器时使用窗口 PixelCopy；否则保持在后台悬浮球锚点中零打断离屏截屏，绝不抢占用户页面。
        val foregroundWindow = resolveForegroundBrowserWindowIfVisible(session)
        val useBackgroundAnchor = foregroundWindow == null
        if (useBackgroundAnchor) {
            prepareBackgroundAnchorForScreenshot(session)
        }
        val webView = session.webView
        val original = withContext(Dispatchers.Main.immediate) {
            intArrayOf(webView.scrollX, webView.scrollY, webView.width, webView.height)
        }
        val document = withContext(Dispatchers.Main.immediate) { session.credentialDocumentToken }
        var ownedScrollX = original[0]
        var ownedScrollY = original[1]
        fun validate() {
            check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id &&
                session.credentialDocumentToken == document) { "Browser session or document changed during screenshot" }
            if (useBackgroundAnchor) check(browserHost?.hasBackgroundAnchorPresentation() == true) {
                "Browser presentation changed during background screenshot"
            }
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
            bitmap = when {
                fullPage -> {
                    val (width, height) = withContext(Dispatchers.IO) { resolveFullPageBitmapSize(webView) }
                    val tiles = BrowserScreenshotPolicy.tiles(width, height, original[2], original[3])
                    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(result)
                        for (tile in tiles) {
                            withContext(Dispatchers.Main.immediate) {
                                validate()
                                webView.scrollTo(tile.scrollX, tile.scrollY)
                                ownedScrollX = tile.scrollX
                                ownedScrollY = tile.scrollY
                            }
                            val image = captureFrame(tile.source)
                            try { canvas.drawBitmap(image, tile.x.toFloat(), tile.y.toFloat(), null) } finally { image.recycle() }
                            check(withContext(Dispatchers.IO) { resolveFullPageBitmapSize(webView) } == (width to height)) {
                                "Page dimensions changed during full-page screenshot"
                            }
                        }
                        result
                    } catch (error: Throwable) { result.recycle(); throw error }
                }
                ref != null || selector != null -> {
                    val region = withContext(Dispatchers.IO) { resolveElementRect(webView, ref, selector) }
                        ?: error("Screenshot target was not found")
                    withContext(Dispatchers.Main.immediate) {
                        // resolveElementRect 显式滚入目标；之后的用户滚动必须使捕获失效。
                        ownedScrollX = webView.scrollX
                        ownedScrollY = webView.scrollY
                        validate()
                    }
                    captureFrame(region)
                }
                else -> captureFrame(null)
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
        ensureSessionAttachedOnMain(session.id)
        val activity = ActivityLifecycleManager.getCurrentActivity() ?: return@withContext null
        if (!ActivityLifecycleManager.isAppInForeground() || activity.isFinishing || activity.isDestroyed) return@withContext null
        if (session.webView.isAttachedToWindow && session.webView.isShown && session.webView.width > 0 && session.webView.height > 0 &&
            session.webView.rootView === activity.window.peekDecorView()?.rootView) {
            runCatching {
                BrowserSurfaceCapture.checkPresentation(session.webView, activity.window)
                activity.window
            }.getOrNull()
        } else null
    } ?: return null
    BrowserSurfaceCapture.awaitReady(session.webView, window) {
        check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id) { "Browser changed while waiting for presentation" }
    }
    return window
}

private suspend fun StandardBrowserSessionTools.prepareBackgroundAnchorForScreenshot(session: BrowserToolSession) {
    withContext(Dispatchers.Main.immediate) {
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
            val size = if (browserHost?.hasBackgroundAnchorPresentation() == true && view.isAttachedToWindow &&
                !view.isLayoutRequested && view.width > 0 && view.height > 0) view.width to view.height else null
            (size != null && size == previous).also { previous = size }
        }
        if (ready) return
        delay(32)
    }
    error("Background browser anchor was not attached with a valid viewport within 8 seconds")
}
