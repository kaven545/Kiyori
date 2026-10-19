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
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** 验证生产表单的测量与编辑语义，防止缩小外观时破坏焦点、密码或字体缩放。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class KiyoriCompactTextFieldTest {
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
        val base = controller.get().resources
        val resources = object : Resources(base.assets, base.displayMetrics, base.configuration) {
            override fun getText(id: Int): CharSequence = when (id) {
                R.string.toolbox_invalid_input -> "输入有误"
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
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 280, 400)
        }
        return Rendered(view) { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private class Rendered(private val view: ComposeView, private val dispose: () -> Unit) : java.io.Closeable {
        fun nodes(): List<SemanticsNode> = buildList {
            fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
            visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.rootSemanticsNode)
        }
        fun node(tag: String): SemanticsNode = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
        override fun close() = dispose()
    }
}
