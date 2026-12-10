package com.kiyori.runtime.browser.browser

import android.graphics.Bitmap
import android.graphics.Color
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith

/** 只在真实 Android 渲染现场运行；宿主 JVM 或源码检查不能替代这些像素断言。 */
@RunWith(AndroidJUnit4::class)
class BrowserSurfaceCaptureAndroidTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private lateinit var webView: WebView
    private lateinit var window: android.view.Window

    @After fun releaseWebView() {
        if (::webView.isInitialized) activity.scenario.onActivity {
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.destroy()
        }
    }

    private fun load(body: String) {
        val ready = CountDownLatch(1)
        activity.scenario.onActivity { host ->
            window = host.window
            webView = WebView(host).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) { ready.countDown() }
                }
            }
            host.setContentView(FrameLayout(host).apply {
                addView(webView, FrameLayout.LayoutParams(-1, -1))
            })
            webView.loadDataWithBaseURL("https://screenshot.invalid/", """
                <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body{margin:0;width:100%;height:100%;overflow:hidden}</style>$body
            """.trimIndent(), "text/html", "UTF-8", null)
        }
        assertTrue("Local fixture did not finish loading", ready.await(15, TimeUnit.SECONDS))
    }

    private fun capture(label: String): Bitmap = runBlocking {
        BrowserSurfaceCapture.capture(webView, window).also { image ->
            activity.scenario.onActivity { host ->
                val directory = File(host.getExternalFilesDir(null), "screenshot-regression").apply { mkdirs() }
                File(directory, "$label.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        }
    }

    private fun assertColor(image: Bitmap, x: Float, y: Float, expected: Int) {
        val pixel = image.getPixel((image.width * x).toInt(), (image.height * y).toInt())
        assertTrue("Expected red channel $expected, got $pixel", kotlin.math.abs(Color.red(pixel) - Color.red(expected)) <= 8)
        assertTrue("Expected green channel $expected, got $pixel", kotlin.math.abs(Color.green(pixel) - Color.green(expected)) <= 8)
        assertTrue("Expected blue channel $expected, got $pixel", kotlin.math.abs(Color.blue(pixel) - Color.blue(expected)) <= 8)
    }

    @Test fun canvasRendererPixelsAndSubsequentFrameChangesAreCaptured() {
        load("""
            <canvas id="c" style="width:100%;height:100%"></canvas><script>
            const c=document.getElementById('c');c.width=innerWidth;c.height=innerHeight;
            const ctx=c.getContext('2d');window.paint=color=>{ctx.fillStyle=color;ctx.fillRect(0,0,c.width,c.height)};paint('#ff0000');
            </script>
        """)
        capture("canvas-red").let { try { assertColor(it, .5f, .5f, Color.RED) } finally { it.recycle() } }
        val updated = CountDownLatch(1)
        activity.scenario.onActivity { webView.evaluateJavascript("paint('#0000ff')") { updated.countDown() } }
        assertTrue(updated.await(5, TimeUnit.SECONDS))
        capture("canvas-blue").let { try { assertColor(it, .5f, .5f, Color.BLUE) } finally { it.recycle() } }
    }

    @Test fun domAndTransformedLayerAreCapturedInTheSameCoordinateSpace() {
        load("""<div style="position:absolute;inset:0 50% 0 0;background:#ff0000"></div>
            <div style="position:absolute;inset:0 0 0 50%;background:#0000ff;transform:translateZ(0);will-change:transform"></div>""")
        capture("dom-layers").let { image ->
            try { assertColor(image, .25f, .5f, Color.RED); assertColor(image, .75f, .5f, Color.BLUE) } finally { image.recycle() }
        }
    }

    @Test fun transparentPresentationFailsInsteadOfReturningAWhiteSuccess() {
        load("""<canvas></canvas>""")
        activity.scenario.onActivity { (webView.parent as android.view.View).alpha = 0f }
        assertThrows(IllegalStateException::class.java) { runBlocking { BrowserSurfaceCapture.capture(webView, window) } }
    }
}
