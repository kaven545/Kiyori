package com.kiyori.ui.components

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** 与输入弹窗回归相同的手动帧驱动；真实生产 Dialog 和原生字段，不依赖 Espresso 全局 idle。 */
internal class NativeDialogHarness(content: @Composable () -> Unit) : java.io.Closeable {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val view = ComposeView(controller.get())
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Main + clock)
    private val recomposer = Recomposer(scope.coroutineContext)
    private var frameTime = System.nanoTime()

    init {
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setParentCompositionContext(recomposer)
        view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) { MaterialTheme(content = content) } }
        controller.get().setContentView(view)
        controller.visible()
        controller.get().window.decorView.dispatchWindowFocusChanged(true)
        frames()
    }

    fun frames() {
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            clock.sendFrame(frameTime.also { frameTime += 32_000_000L })
            shadowOf(Looper.getMainLooper()).idle()
            val decor = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView ?: view
            fun force(target: View) {
                target.forceLayout()
                if (target is ViewGroup) repeat(target.childCount) { force(target.getChildAt(it)) }
            }
            force(decor)
            decor.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, 400, 900)
            val bitmap = android.graphics.Bitmap.createBitmap(400, 900, android.graphics.Bitmap.Config.ARGB_8888)
            decor.draw(android.graphics.Canvas(bitmap))
            bitmap.recycle()
        }
    }

    fun button(label: String): SemanticsNode = nodes().single {
        it.config.getOrNull(SemanticsActions.OnClick) != null &&
            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true
    }

    fun click(label: String) {
        val button = button(label)
        check(button.config.getOrNull(SemanticsProperties.Disabled) == null) { "Button is disabled: $label" }
        assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
        frames()
    }

    fun hasText(text: String): Boolean = nodes().any {
        it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true ||
            it.config.getOrNull(SemanticsProperties.EditableText)?.text == text
    }

    private fun nodes(): List<SemanticsNode> = buildList {
        fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
        fun findRoot(target: View) {
            if (target is ViewRootForTest) visit(target.semanticsOwner.rootSemanticsNode)
            else if (target is ViewGroup) repeat(target.childCount) { findRoot(target.getChildAt(it)) }
        }
        findRoot(ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView ?: view)
    }

    override fun close() {
        view.disposeComposition()
        recomposer.cancel()
        scope.cancel()
        controller.pause().stop().destroy()
    }
}
