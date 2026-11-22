package com.kiyori.ui.components

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

/**
 * 原生字段在 Robolectric Espresso 的全局 idle 轮询中持续测量；沿用 CompactTextFieldTest 的
 * 手动帧时钟驱动真实 Dialog、字段和可保存注册表，断言仍覆盖编辑、选区、重建和 IME 提交。
 * 不替换生产字段或焦点逻辑，不将此测试作为系统 IME / 像素现场证据。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class KiyoriTextInputDialogTest {
    @Test fun textAndSelectionSurviveRecreationAndSubmitTheEditedDraft() {
        var submitted: String? = null
        val content: @Composable () -> Unit = {
            KiyoriTextInputDialog("重命名", "原始名称", { submitted = it }, {},
                confirmText = "保存名称", dismissText = "放弃修改")
        }
        val registry = SaveableStateRegistry(null) { true }
        val saved = render(registry, content = content).use { rendered ->
            assertTrue("普通窗口应有真实字段布局：${rendered.describe()}", rendered.field().boundsInRoot.height > 0f)
            assertTrue(rendered.field().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("尚未保存的名称")))
            rendered.frames()
            assertTrue(rendered.field().config[SemanticsActions.SetSelection].action!!.invoke(1, 4, false))
            rendered.frames()
            assertEquals(TextRange(1, 4), rendered.field().config[SemanticsProperties.TextSelectionRange])
            registry.performSave()
        }
        render(SaveableStateRegistry(saved) { true }, content = content).use { rendered ->
            assertEquals("尚未保存的名称", rendered.field().config[SemanticsProperties.EditableText].text)
            assertEquals(TextRange(1, 4), rendered.field().config[SemanticsProperties.TextSelectionRange])
            assertTrue(rendered.button("保存名称").config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals("尚未保存的名称", submitted)
        }
    }

    @Test fun invalidAndBusyInputBlockSubmissionUntilTheTaskIsReady() {
        val busy = mutableStateOf(false)
        var submitted: String? = null
        render {
            KiyoriTextInputDialog("输入名称", "", { submitted = it }, {}, busy = busy.value,
                confirmText = "保存输入", dismissText = "取消输入",
                validate = { if (it.isBlank()) "名称不能为空" else null })
        }.use { rendered ->
            assertNotNull(rendered.button("保存输入").config.getOrNull(SemanticsProperties.Disabled))
            rendered.field().config[SemanticsActions.OnImeAction].action!!.invoke()
            assertNull(submitted)
            rendered.field().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("有效名称"))
            rendered.frames()
            busy.value = true
            rendered.frames()
            assertNotNull(rendered.field().config.getOrNull(SemanticsProperties.Disabled))
            assertNotNull(rendered.button("保存输入").config.getOrNull(SemanticsProperties.Disabled))
            assertNotNull(rendered.button("取消输入").config.getOrNull(SemanticsProperties.Disabled))
            assertNull(submitted)
            busy.value = false
            rendered.frames()
            rendered.field().config[SemanticsActions.OnImeAction].action!!.invoke()
            assertEquals("有效名称", submitted)
        }
    }

    @Test fun longMessageKeepsInputAndConfirmationReachableOnAShortScreenAtLargeFonts() {
        render(width = 280, height = 280, font = 2f) {
            KiyoriTextInputDialog("输入", "正文", {}, {}, message = "很长的说明\n".repeat(80),
                singleLine = false, minLines = 4, confirmText = "保存", dismissText = "取消")
        }.use { rendered ->
            rendered.scrollToEnd()
            val input = rendered.field().boundsInRoot
            assertTrue("输入字段至少露出一个可读行：$input；${rendered.describe()}", input.height >= 48f)
            assertTrue("输入字段不能落在窗口之外：$input", input.top >= 0 && input.bottom <= 281f)
            val confirm = rendered.button("保存").boundsInRoot
            assertTrue("确认必须可见：$confirm", confirm.height > 0 && confirm.bottom <= 281f)
        }
    }

    private fun render(
        registry: SaveableStateRegistry = SaveableStateRegistry(null) { true },
        width: Int = 400,
        height: Int = 800,
        font: Float = 1f,
        content: @Composable () -> Unit,
    ): Rendered {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Main + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setParentCompositionContext(recomposer)
        view.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry, LocalDensity provides Density(1f, font)) {
                MaterialTheme(content = content)
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        controller.get().window.decorView.dispatchWindowFocusChanged(true)
        return Rendered(view, clock, width, height) {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }.also { it.frames() }
    }

    private class Rendered(
        private val view: ComposeView,
        private val clock: BroadcastFrameClock,
        private val width: Int,
        private val height: Int,
        private val dispose: () -> Unit,
    ) : java.io.Closeable {
        private var frameTime = System.nanoTime()
        fun frames() {
            repeat(4) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
                clock.sendFrame(frameTime.also { frameTime += 32_000_000L })
                shadowOf(Looper.getMainLooper()).idle()
                val decor = ShadowDialog.getLatestDialog()?.window?.decorView ?: view
                fun force(target: View) {
                    target.forceLayout()
                    if (target is ViewGroup) repeat(target.childCount) { force(target.getChildAt(it)) }
                }
                force(decor)
                decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, width, height)
                val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                decor.draw(android.graphics.Canvas(bitmap))
                bitmap.recycle()
            }
        }
        // 禁用字段会移除 SetText 动作，但仍保留正文和 Disabled 语义；定位不能依赖可编辑状态。
        fun field(): SemanticsNode = nodes().single { it.config.getOrNull(SemanticsProperties.EditableText) != null }
        fun button(text: String): SemanticsNode = nodes().single { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
        }
        fun scrollToEnd() {
            val scroll = nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke()?.let { it > 0f } == true &&
                    node.config.getOrNull(SemanticsActions.ScrollBy) != null
            }
            assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 100_000f))
            frames()
        }
        fun describe(): String = nodes().mapNotNull { node ->
            node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { "scroll=${it.value()}/${it.maxValue()}" }
                ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text.take(8) }?.let { "$it:${node.boundsInRoot}" }
        }.joinToString()
        private fun nodes(): List<SemanticsNode> = buildList {
            fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
            fun findRoot(view: View) {
                if (view is ViewRootForTest) visit(view.semanticsOwner.rootSemanticsNode)
                else if (view is ViewGroup) repeat(view.childCount) { findRoot(view.getChildAt(it)) }
            }
            findRoot(requireNotNull(ShadowDialog.getLatestDialog().window).decorView)
        }
        override fun close() = dispose()
    }
}
