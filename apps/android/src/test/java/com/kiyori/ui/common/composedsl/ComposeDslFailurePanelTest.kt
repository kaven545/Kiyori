package com.kiyori.ui.common.composedsl

import android.app.Application
import android.content.res.Resources
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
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

// 面板的矢量图标在 draw 时需要真实的位图缓存，默认图形模拟会在布局断言前返回空位图。
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ComposeDslFailurePanelTest {
    private val failure = "Cannot resolve module ./configuration.ui\nAuthorization: Bearer private-value\n" +
        (1..300).joinToString("\n") { "frame $it: complete diagnostic" }

    @Test fun longDiagnosticKeepsActionsVisibleAtLargeFontAndCopiesCompleteRedactedText() {
        render(2f).use { panel ->
            assertFalse(panel.text().contains("frame 1:"))
            listOf("Retry", "Show diagnostic", "Copy diagnostic").forEach { label ->
                val bounds = panel.button(label).boundsInRoot
                assertTrue("$label outside viewport: $bounds", bounds.top >= 0 && bounds.bottom <= 400 && bounds.right <= 280)
            }
            panel.click("Copy diagnostic")
            panel.layout()
            val copied = panel.clipboard.entry!!.clipData.getItemAt(0).text.toString()
            assertTrue(copied.contains("frame 300: complete diagnostic"))
            assertFalse(copied.contains("private-value"))
            assertEquals(failure.replace("Bearer private-value", "<redacted>"), copied)
            panel.click("Show diagnostic")
            panel.layout()
            panel.scroll(200f)
            assertTrue(panel.text(), panel.text().contains("frame 1:"))
            assertTrue(panel.button("Hide diagnostic").boundsInRoot.bottom <= 400)
            panel.click("Retry")
            assertEquals(1, panel.retries)
        }
    }

    @Test fun replacementErrorCollapsesOldDiagnostic() {
        render().use { panel ->
            panel.click("Show diagnostic")
            panel.layout()
            panel.scroll(200f)
            assertTrue(panel.text(), panel.text().contains("frame 1:"))
            panel.error.value = "new error"
            panel.layout()
            assertNotNull(panel.button("Show diagnostic"))
            assertFalse(panel.text().contains("new error"))
        }
    }

    private fun render(font: Float = 1f): Panel {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val base = controller.get().resources
        val resources = object : Resources(base.assets, base.displayMetrics, base.configuration) {
            override fun getText(id: Int): CharSequence = when (id) {
                R.string.compose_dsl_failure_title -> "Page unavailable"
                R.string.compose_dsl_missing_module -> "A required module could not be loaded."
                R.string.compose_dsl_failure_hint -> "Please retry or copy the diagnostic."
                R.string.compose_dsl_show_diagnostic -> "Show diagnostic"
                R.string.compose_dsl_hide_diagnostic -> "Hide diagnostic"
                R.string.compose_dsl_copy_diagnostic -> "Copy diagnostic"
                R.string.toolbox_retry -> "Retry"
                else -> super.getText(id)
            }
        }
        val clipboard = TestClipboard(controller.get().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
        val panel = Panel(view, clipboard) { view.disposeComposition(); controller.pause().stop().destroy() }
        panel.error.value = failure
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources,
                LocalClipboard provides clipboard) {
                MaterialTheme { ComposeDslFailurePanel(panel.error.value, { panel.retries++ }, Modifier.fillMaxSize()) }
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        panel.layout()
        return panel
    }

    private class Panel(private val view: ComposeView, val clipboard: TestClipboard,
        private val dispose: () -> Unit) : java.io.Closeable {
        val error = androidx.compose.runtime.mutableStateOf("")
        var retries = 0
        private val clock = BroadcastFrameClock()
        private var frameTime = System.nanoTime()
        private val scope = CoroutineScope(Dispatchers.Main + clock)
        private val recomposer = Recomposer(scope.coroutineContext)
        init {
            view.setParentCompositionContext(recomposer)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
        }
        fun layout() = repeat(12) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            frameTime += 100_000_000L
            clock.sendFrame(frameTime)
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 280, 400)
            // Lazy 可见项的语义在 draw 后完成；只推进 measure/layout 会误报空正文。
            val bitmap = android.graphics.Bitmap.createBitmap(280, 400, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            bitmap.recycle()
        }
        fun nodes(): List<SemanticsNode> = buildList {
            fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
            visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
        }
        fun text() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString { it.text }
        fun button(label: String) = nodes().single { it.config.getOrNull(SemanticsActions.OnClick) != null &&
            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true }
        fun click(label: String) { assertTrue(button(label).config[SemanticsActions.OnClick].action!!.invoke()) }
        fun scroll(amount: Float) {
            val scroll = nodes().first { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
            assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, amount))
            layout()
        }
        override fun close() { dispose(); recomposer.cancel(); scope.cancel() }
    }

    private class TestClipboard(override val nativeClipboard: android.content.ClipboardManager) : Clipboard {
        var entry: ClipEntry? = null
        override suspend fun getClipEntry() = entry
        override suspend fun setClipEntry(clipEntry: ClipEntry?) { entry = clipEntry }
    }
}
