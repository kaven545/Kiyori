package com.kiyori.feature.browser

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.runtime.browser.browser.BrowserConsoleEntry
import com.kiyori.runtime.browser.browser.WebSessionWebViewHost
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowserConsoleLayoutTest {
    @Test fun `console input and log controls remain usable across phone widths and large fonts`() {
        for ((width, height, font) in listOf(Triple(360, 640, 1f), Triple(360, 360, 1f), Triple(280, 520, 1f), Triple(280, 640, 2f), Triple(640, 280, 1f))) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val view = ComposeView(controller.get())
            // measure/layout 本身不会可靠地推进 Window Recomposer；用真实帧时钟驱动字段编辑与重组。
            val clock = BroadcastFrameClock()
            val scope = CoroutineScope(Dispatchers.Main + clock)
            val recomposer = Recomposer(scope.coroutineContext)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            view.setParentCompositionContext(recomposer)
            val webView = WebView(controller.get())
            val host = WebSessionWebViewHost().apply { setActiveWebView(webView) }
            val tools = BrowserPageTools(host).apply {
                selected = BrowserPageTool.CONSOLE; documentKey = "fixture"; url = "https://example.test/page"
            }
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                    MaterialTheme { KiyoriBrowserTheme {
                        BrowserConsoleContent(tools, webView, "fixture", listOf(BrowserConsoleEntry("error", "Fixture failure", sourceId = "app.js", lineNumber = 12)), onDismiss = {})
                    }
                    }
                }
            }
            try {
                controller.get().setContentView(view); controller.visible()
                fun layout(target: View) {
                    target.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    target.layout(0, 0, width, height)
                }
                val decor: View = view
                var frameTime = System.nanoTime()
                fun frame() {
                    Snapshot.sendApplyNotifications()
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    clock.sendFrame(frameTime.also { frameTime += 100_000_000L })
                    shadowOf(Looper.getMainLooper()).idle()
                    // Robolectric 不运行真实 Window traversal；每帧显式完成 measure/layout/draw，
                    // 否则 LazyColumn 的新 item 尚未布局就读取语义，会误报日志不存在。
                    view.forceLayout()
                    view.getChildAt(0)?.forceLayout()
                    layout(view)
                    val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                    view.draw(android.graphics.Canvas(bitmap))
                    bitmap.recycle()
                }
                repeat(6) { frame() }
                fun nodes(): List<SemanticsNode> {
                    val result = mutableListOf<SemanticsNode>()
                    fun collect(node: SemanticsNode) { result += node; node.children.forEach(::collect) }
                    fun roots(target: View) {
                        if (target is ViewRootForTest) collect(target.semanticsOwner.unmergedRootSemanticsNode)
                        else if (target is ViewGroup) for (index in 0 until target.childCount) roots(target.getChildAt(index))
                    }
                    roots(decor)
                    return result
                }
                fun label(text: String): SemanticsNode {
                    repeat(6) {
                        nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }?.let { return it }
                        frame()
                    }
                    error("Missing '$text' at $width x $height / font $font; texts=" + nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }.flatten().map { it.text })
                }
                fun click(node: SemanticsNode) {
                    assertTrue(generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first().invoke())
                    repeat(3) { frame() }
                }
                fun screenshot(name: String) {
                    val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    decor.draw(android.graphics.Canvas(bitmap))
                    val output = File("build/outputs/browser-console-qa/$name-$width-$height-$font.png")
                    output.parentFile!!.mkdirs()
                    output.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                }
                assertNotNull(label("控制台"))
                assertNotNull(label("表达式"))
                val field = nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
                assertTrue(requireNotNull(field.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString("document.title")))
                repeat(3) { frame() }
                assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "document.title" })
                screenshot("console")
                val run = label("运行")
                // 主动作固定在编辑区滚动容器之外，短屏/大字体也必须保持可见。
                assertTrue(run.boundsInRoot.width > 0)
                assertTrue(run.boundsInRoot.right <= width + 1)
                assertTrue("Run below viewport at $width x $height / $font: ${run.boundsInRoot}", run.boundsInRoot.bottom <= height + 1)
                assertTrue(requireNotNull(field.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString("x".repeat(BROWSER_CONSOLE_SOURCE_LIMIT + 1))))
                repeat(3) { frame() }
                assertTrue("Oversized paste must disable execution of the stale source", generateSequence(label("运行")) { it.parent }.any { it.config.contains(SemanticsProperties.Disabled) })
                assertTrue(requireNotNull(field.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString("document.title")))
                repeat(3) { frame() }
                click(label("日志"))
                screenshot("logs")
                assertNotNull(label("Fixture failure"))
                assertNotNull(label("跟随最新"))
                click(label("错误"))
                assertNotNull(label("Fixture failure"))
                val search = nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
                assertTrue(requireNotNull(search.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString("unmatched")))
                repeat(3) { frame() }
                assertNotNull(label("没有符合筛选条件的日志。"))
            } finally {
                view.disposeComposition(); recomposer.cancel(); scope.cancel()
                webView.destroy(); controller.pause().stop().destroy()
            }
        }
    }
}
