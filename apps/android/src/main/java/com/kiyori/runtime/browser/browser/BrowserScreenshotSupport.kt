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
        val window = showBrowserForScreenshot(session)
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
            check(webView.width == original[2] && webView.height == original[3] &&
                webView.scrollX == ownedScrollX && webView.scrollY == ownedScrollY) { "Browser viewport or scroll changed during screenshot" }
        }
        var bitmap: Bitmap? = null
        try {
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
                            val image = BrowserSurfaceCapture.capture(webView, window, tile.source, ::validate)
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
                    BrowserSurfaceCapture.capture(webView, window, region, ::validate)
                }
                else -> BrowserSurfaceCapture.capture(webView, window, validate = ::validate)
            }
            val captured = requireNotNull(bitmap)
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
                        .put("captureMethod", "window_pixelcopy").put("fullPageStitched", fullPage)
                        .put("hint", "Inspect with read_file(path, direct_image=true)")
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
                }
            } finally { bitmap?.recycle() }
        }
    }
} ?: error("Screenshot timed out after 45 seconds")

private suspend fun StandardBrowserSessionTools.showBrowserForScreenshot(session: BrowserToolSession): Window {
    withContext(Dispatchers.Main.immediate) {
        ensureSessionAttachedOnMain(session.id)
        // 复用 Shell 导航 owner：呈现同一 WebView 并关闭 AI/书签等遮挡抽屉。
        createBrowserHostCallbacks(context).onOpenAppShellBrowser()
    }
    val deadline = SystemClock.uptimeMillis() + 10_000L
    var lastFailure = "Browser Home has no attached window"
    while (SystemClock.uptimeMillis() < deadline) {
        val window = withContext(Dispatchers.Main.immediate) {
            check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id) {
                "Browser session changed while presenting screenshot"
            }
            val activity = ActivityLifecycleManager.getCurrentActivity()
            if (activity != null && ActivityLifecycleManager.isAppInForeground() && !activity.isFinishing && !activity.isDestroyed && browserHost?.hasAppPresentation() == true &&
                session.webView.isAttachedToWindow && session.webView.isShown && session.webView.width > 0 && session.webView.height > 0 &&
                session.webView.rootView === activity.window.peekDecorView()?.rootView) {
                try {
                    BrowserSurfaceCapture.checkPresentation(session.webView, activity.window)
                    activity.window
                } catch (error: IllegalStateException) {
                    lastFailure = error.message.orEmpty()
                    null
                }
            } else null
        }
        if (window != null) {
            BrowserSurfaceCapture.awaitReady(session.webView, window) {
                check(sessionById(session.id) === session && StandardBrowserSessionTools.activeSessionId == session.id) { "Browser changed while waiting for presentation" }
            }
            return window
        }
        delay(32)
    }
    error("Screenshot requires the visible Browser Home window; foreground presentation was not available: $lastFailure")
}
