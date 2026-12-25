package com.kiyori.app.ai.shell

import android.app.Application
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.ai.assistance.operit.R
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

/** 沿用 KiyoriTextInputDialogTest 的手动帧时钟，避免原生字段使 Espresso 全局 idle 超时。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class KiyoriAccountInputDialogTest {
    @Test fun completeFormCanSubmitAndShortPasswordShowsAnErrorWithoutSending() {
        var submitted: AccountForm? = null
        render(onSubmit = { submitted = it }).use { ui ->
            assertTrue(ui.disabled(ui.register()))
            ui.fill("123456789")
            assertFalse(ui.disabled(ui.register()))
            ui.click(ui.register())
            assertNotNull(ui.fields()[3].config.getOrNull(SemanticsProperties.Error))
            assertNull(submitted)
            ui.edit(3, "1234567890")
            ui.click(ui.register())
            assertEquals(AccountForm("example_user", "1234567890", "example@example.test", "123456", null), submitted)
        }
    }

    @Test fun sendingCodeCooldownDoesNotDisableCompleteRegistrationAndBusyDoes() {
        val busy = mutableStateOf(false)
        var sends = 0
        var submits = 0
        render(busy = busy, onSendCode = { _, sent -> sends++; sent() }, onSubmit = { submits++ }).use { ui ->
            ui.fill("valid-password-12")
            ui.click(ui.button(R.string.kiyori_account_send_email_code))
            ui.edit(2, "123456")
            assertFalse(ui.disabled(ui.register()))
            ui.click(ui.register())
            assertEquals(1, sends)
            assertEquals(1, submits)
            busy.value = true
            ui.frames()
            assertTrue(ui.disabled(ui.register()))
            assertTrue(ui.fields().all(ui::disabled))
        }
    }

    @Test fun multibytePasswordIsValidatedByCodePointsAndUtf8ByteLimit() {
        var submits = 0
        render(onSubmit = { submits++ }).use { ui ->
            ui.fill("密".repeat(171)) // 513 UTF-8 bytes，不能只按 String.length 判断。
            ui.click(ui.register())
            assertEquals(0, submits)
            ui.edit(3, "😀".repeat(9))
            ui.click(ui.register())
            assertEquals(0, submits)
            ui.edit(3, "😀".repeat(10))
            ui.click(ui.register())
            assertEquals(1, submits)
        }
    }

    @Test
    @Config(sdk = [30])
    fun imeInsetsDoNotCreateASecondBlankAreaInsideTheResizedDialog() {
        render(height = 480).use { ui ->
            val before = ui.scroll().boundsInRoot.height
            ViewCompat.dispatchApplyWindowInsets(ui.decor, WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 240))
                .setVisible(WindowInsetsCompat.Type.ime(), true).build())
            ui.frames()
            assertEquals(before, ui.scroll().boundsInRoot.height, 1f)
            ui.scroll().config[SemanticsActions.ScrollBy].action!!.invoke(0f, 100_000f)
            ui.frames()
            val password = ui.fields()[3].boundsInRoot
            val register = ui.register().boundsInRoot
            assertTrue("密码应能滚入短窗口：$password", password.height >= 48f && password.bottom <= 480f)
            assertTrue("注册按钮必须可见：$register", register.height > 0f && register.bottom <= 480f)
        }
    }

    private fun render(
        height: Int = 600,
        busy: State<Boolean> = mutableStateOf(false),
        onSendCode: (String, () -> Unit) -> Unit = { _, _ -> },
        onSubmit: (AccountForm) -> Unit = {},
    ): Rendered {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Main + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        view.setParentCompositionContext(recomposer)
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MaterialTheme { AccountInputDialog(AccountSheet.REGISTER, "", busy.value, null, {}, onSendCode, onSubmit) }
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        controller.get().window.decorView.dispatchWindowFocusChanged(true)
        return Rendered(view, clock, height) {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }.also { it.frames() }
    }

    private class Rendered(
        private val view: ComposeView,
        private val clock: BroadcastFrameClock,
        private val height: Int,
        private val dispose: () -> Unit,
    ) : java.io.Closeable {
        val decor: View get() = requireNotNull(ShadowDialog.getLatestDialog().window).decorView
        private var time = System.nanoTime()
        private val frameBitmap = android.graphics.Bitmap.createBitmap(400, height, android.graphics.Bitmap.Config.ARGB_8888)
        private val frameCanvas = android.graphics.Canvas(frameBitmap)
        fun frames() {
            repeat(4) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
                clock.sendFrame(time.also { time += 32_000_000L })
                shadowOf(Looper.getMainLooper()).idle()
                fun force(target: View) {
                    target.forceLayout()
                    if (target is ViewGroup) repeat(target.childCount) { force(target.getChildAt(it)) }
                }
                force(decor)
                decor.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, 400, height)
                decor.draw(frameCanvas)
            }
        }
        fun fields() = nodes().filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }
        fun button(id: Int) = nodes().single { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == view.context.getString(id) } == true
        }
        fun register() = button(R.string.kiyori_account_register)
        fun disabled(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Disabled) != null
        fun scroll() = nodes().first { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
        fun edit(index: Int, value: String) {
            assertTrue(fields()[index].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value)))
            frames()
        }
        fun click(node: SemanticsNode) {
            assertFalse(disabled(node))
            assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
            frames()
        }
        fun fill(password: String) {
            edit(0, "example_user"); edit(1, "example@example.test"); edit(2, "123456"); edit(3, password)
        }
        private fun nodes(): List<SemanticsNode> = buildList {
            fun visit(node: SemanticsNode) { add(node); node.children.forEach(::visit) }
            fun findRoot(target: View) {
                if (target is ViewRootForTest) visit(target.semanticsOwner.rootSemanticsNode)
                else if (target is ViewGroup) repeat(target.childCount) { findRoot(target.getChildAt(it)) }
            }
            findRoot(decor)
        }
        override fun close() {
            frameBitmap.recycle()
            dispose()
        }
    }
}
