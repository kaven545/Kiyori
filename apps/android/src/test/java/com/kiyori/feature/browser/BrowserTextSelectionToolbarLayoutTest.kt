package com.kiyori.feature.browser

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionTextSelectionActionsState
import java.io.File
import java.time.Duration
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
class BrowserTextSelectionToolbarLayoutTest {
    @Test fun `six real actions render compactly and remain reachable with large fonts`() {
        for ((width, font) in listOf(360 to 1f, 280 to 1f, 280 to 2f)) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val view = ComposeView(controller.get())
            val invoked = mutableListOf<String>()
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                    MaterialTheme {
                        BrowserTextSelectionToolbar(WebSessionTextSelectionActionsState(width / 2, 140),
                            onAskAi = { invoked += "问AI" }, onCopy = { invoked += "复制" },
                            onSelectAll = { invoked += "全选" }, onSearch = { invoked += "搜索" },
                            onTranslate = { invoked += "翻译" }, onShare = { invoked += "分享" })
                    }
                }
            }
            try {
                controller.get().setContentView(view); controller.visible()
                fun frame() {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, width, 260)
                }
                repeat(4) { frame() }
                val nodes = mutableListOf<SemanticsNode>()
                fun collect(node: SemanticsNode) { nodes += node; node.children.forEach(::collect) }
                collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                val expected = listOf("问AI", "复制", "全选", "搜索", "翻译", "分享")
                val actions = expected.map { label ->
                    nodes.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true }
                }
                if (font == 1f) actions.forEach {
                    assertTrue(it.boundsInRoot.left >= 0 && it.boundsInRoot.right <= width)
                    assertTrue(it.boundsInRoot.height in 39f..44f)
                } else {
                    val scroll = nodes.first { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
                    assertTrue(requireNotNull(scroll.config.getOrNull(SemanticsActions.ScrollBy)?.action)(1000f, 0f))
                    repeat(3) { frame() }
                }
                actions.forEach { node ->
                    val click = generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()
                    assertTrue(click())
                }
                assertEquals(expected, invoked)
                val bitmap = android.graphics.Bitmap.createBitmap(width, 260, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.rgb(242, 243, 245))
                view.draw(android.graphics.Canvas(bitmap))
                val output = File("build/outputs/browser-selection-qa/toolbar-$width-$font.png")
                output.parentFile!!.mkdirs()
                output.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            } finally { view.disposeComposition(); controller.pause().stop().destroy() }
        }
    }
}
