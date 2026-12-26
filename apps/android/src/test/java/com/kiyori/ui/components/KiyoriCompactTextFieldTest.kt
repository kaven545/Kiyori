package com.kiyori.ui.components

import android.app.Application
import android.content.res.Resources
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriToolboxTheme
import com.kiyori.feature.toolbox.screens.apppermissions.AppPermissionFilters
import com.kiyori.feature.toolbox.screens.apppermissions.AppScope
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
import kotlinx.coroutines.*

/** 验证生产表单的测量与编辑语义，防止缩小外观时破坏焦点、密码或字体缩放。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class KiyoriCompactTextFieldTest {
    @Test fun visibleOutlineFillsTheEditableWidthEvenWithAnEmptyValueAndShortLabel() {
        for (font in listOf(1f, 2f)) render(font) {
            KiyoriCompactTextField("", {}, Modifier.fillMaxWidth().testTag("field"),
                label = { Text("描述") }, minLines = 3)
        }.use { rendered ->
            val field = rendered.node("field")
            assertEquals(280f, field.boundsInRoot.width, 1f)
            val bitmap = rendered.capture()
            try {
                // 原错误中编辑语义占满 280px，但实际描边只有标签那么宽；不能只测外层 bounds。
                val edgePixels = (277 until 280).sumOf { x ->
                    (24 until 64).count { y -> bitmap.getPixel(x, y) != android.graphics.Color.WHITE }
                }
                assertTrue("可见描边必须延伸至容器右边缘", edgePixels >= 20)
            } finally { bitmap.recycle() }
        }
    }
    @Test fun permissionSearchKeepsAllScopesAccessibleAtLargeFonts() {
        for (font in listOf(1f, 2f)) {
            var selected = AppScope.USER
            render(font) { AppPermissionFilters("", {}, selected, { selected = it }) }.use { rendered ->
                val query = rendered.node("permission-query")
                val scopes = rendered.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }
                assertEquals(3, scopes.size)
                assertTrue(scopes[1].boundsInRoot.top >= query.boundsInRoot.bottom)
                assertTrue(scopes[1].config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(AppScope.SYSTEM, selected)
                assertTrue(selected.includes(true) && !selected.includes(false))
                assertTrue(scopes[2].config[SemanticsActions.OnClick].action!!.invoke())
                assertTrue(selected.includes(true) && selected.includes(false))
                rendered.nodes().forEach { node ->
                    val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                    layouts.forEach { assertTrue("文字不能纵向裁切", it.size.height >= it.multiParagraph.height) }
                }
            }
        }
    }
    @Test fun pluginFieldPreservesSelectionPasswordAndDisabledSemantics() {
        var changed: TextFieldValue? = null
        render {
            Column {
                ToolboxAwareTextField(TextFieldValue("draft", TextRange(1, 3), TextRange(0, 4)), { changed = it },
                    Modifier.testTag("plugin"), label = { Text("插件参数") })
                ToolboxAwareTextField(TextFieldValue("secret"), {}, Modifier.testTag("plugin-password"),
                    visualTransformation = PasswordVisualTransformation())
                ToolboxAwareTextField(TextFieldValue("disabled"), {}, Modifier.testTag("plugin-disabled"), enabled = false)
            }
        }.use { rendered ->
            val node = rendered.node("plugin")
            assertEquals(TextRange(1, 3), node.config[SemanticsProperties.TextSelectionRange])
            assertTrue(node.config[SemanticsActions.SetSelection].action!!.invoke(2, 4, false))
            assertEquals(TextRange(2, 4), changed!!.selection)
            assertNotNull(rendered.node("plugin-password").config.getOrNull(SemanticsProperties.Password))
            assertNotNull(rendered.node("plugin-disabled").config.getOrNull(SemanticsProperties.Disabled))
        }
    }

    @Test fun pluginFieldGrowsForSystemLargeFonts() {
        fun height(font: Float) = render(font) {
            ToolboxAwareTextField(TextFieldValue("插件参数"), {}, Modifier.fillMaxWidth().testTag("plugin"), minLines = 2)
        }.use { it.node("plugin").boundsInRoot.height }
        assertTrue(height(2f) > height(1f))
    }

    @Test fun callerFocusAndEditingActionsReachTheEditableNode() {
        val requester = FocusRequester()
        var value = "草稿"
        render {
            var draft by remember { mutableStateOf(value) }
            KiyoriCompactTextField(draft, { draft = it; value = it },
                Modifier.testTag("field").focusRequester(requester), label = { Text("命令") }, singleLine = true)
            LaunchedEffect(Unit) { requester.requestFocus() }
        }.use { rendered ->
            val field = rendered.node("field")
            assertEquals(true, field.config[SemanticsProperties.Focused])
            assertNotNull(field.config.getOrNull(SemanticsActions.SetText))
            assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("新命令")))
            assertEquals("新命令", value)
            assertTrue(field.boundsInRoot.height >= 44f)
        }
    }

    @Test fun passwordErrorAndDisabledStatesKeepTheirSemantics() {
        render {
            Column {
                KiyoriCompactTextField("private", {}, Modifier.testTag("password"),
                    visualTransformation = PasswordVisualTransformation(), isError = true,
                    supportingText = { Text("需要填写凭据") })
                KiyoriCompactTextField("不可编辑", {}, Modifier.testTag("disabled"), enabled = false)
            }
        }.use { rendered ->
            val password = rendered.node("password")
            assertNotNull(password.config.getOrNull(SemanticsProperties.Password))
            assertEquals("输入有误", password.config[SemanticsProperties.Error])
            assertNotNull(rendered.node("disabled").config.getOrNull(SemanticsProperties.Disabled))
            assertTrue(rendered.nodes().any { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "需要填写凭据" } == true
            })
        }
    }

    @Test fun largeFontsGrowTheFieldInsteadOfClippingIt() {
        fun height(font: Float): Float = render(font) {
            KiyoriCompactTextField("正文", {}, Modifier.fillMaxWidth().testTag("field"),
                label = { Text("任务说明") }, minLines = 2)
        }.use { it.node("field").boundsInRoot.height }
        assertTrue(height(2f) > height(1f))
    }

    private fun render(font: Float = 1f, content: @Composable () -> Unit): Rendered {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        // measure/layout 不会稳定推进窗口 Choreographer；焦点和重组必须由真实帧时钟驱动。
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Main + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setParentCompositionContext(recomposer)
        val base = controller.get().resources
        val resources = object : Resources(base.assets, base.displayMetrics, base.configuration) {
            override fun getText(id: Int): CharSequence = when (id) {
                R.string.toolbox_invalid_input -> "输入有误"
                R.string.toolbox_permissions_search_hint -> "应用名称或包名"
                R.string.toolbox_show_system_apps -> "系统应用"
                R.string.clear -> "清空"
                else -> super.getText(id)
            }
        }
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) {
                MaterialTheme { KiyoriToolboxTheme { Column(content = { content() }) } }
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        controller.get().window.decorView.dispatchWindowFocusChanged(true)
        var frameTime = System.nanoTime()
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            clock.sendFrame(frameTime.also { frameTime += 16_000_000L })
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 280, 400)
            val frame = android.graphics.Bitmap.createBitmap(280, 400, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(frame))
            frame.recycle()
        }
        return Rendered(view) { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
    }

    private class Rendered(private val view: ComposeView, private val dispose: () -> Unit) : java.io.Closeable {
        fun capture(): android.graphics.Bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height,
            android.graphics.Bitmap.Config.ARGB_8888).also {
            it.eraseColor(android.graphics.Color.WHITE)
            view.draw(android.graphics.Canvas(it))
        }
        fun nodes(): List<SemanticsNode> = buildList {
            fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
            visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
        }
        fun node(tag: String): SemanticsNode = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
        override fun close() = dispose()
    }
}
