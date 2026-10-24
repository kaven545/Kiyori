package com.kiyori.feature.toolbox.screens.anima

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.io.File
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import com.ai.assistance.operit.R

/** 实际生产页面的测量和渲染；不启动 worker、不下载模型，也不证明真机视觉验收。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimaScreenLayoutTest {
    @Before fun initializeHostFileSystems() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }

    @Test fun generationInputsFillNarrowAndWideContainersAtLargeFontSizes() {
        for ((width, font) in listOf(360 to 1f, 320 to 1.5f, 800 to 1.5f)) render(width, font, false)
    }

    @Test fun modelSettingsRenderWithoutStartingInferenceOrTransfer() {
        for ((width, font) in listOf(360 to 1f, 320 to 1.5f)) render(width, font, true)
    }

    private fun render(width: Int, font: Float, settings: Boolean) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val originalResources = controller.get().resources
        // JVM 未打包应用资源；只提供公共输入组件所读的错误语义文本，不替换任何生产布局。
        val resources = object : android.content.res.Resources(controller.get().assets,
            originalResources.displayMetrics, originalResources.configuration) {
            override fun getText(id: Int): CharSequence =
                if (id == R.string.toolbox_invalid_input) "输入无效" else originalResources.getText(id)
        }
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) {
                MaterialTheme { AnimaLocalGenerationScreen(initialSettings = settings) }
            }
        }
        controller.get().setContentView(view)
        try {
            repeat(5) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, 900)
            }
            val nodes = mutableListOf<SemanticsNode>()
            fun collect(node: SemanticsNode) { nodes.add(node); node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
            val fields = nodes.filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            assertTrue("Production input must be composed", fields.isNotEmpty())
            fields.forEach {
                val horizontalInsets = if (settings) 96f else 64f
                assertTrue("Input must fill its padded container: ${it.boundsInRoot}",
                    it.boundsInRoot.width >= minOf(width, 720) - horizontalInsets)
                assertTrue("Input must remain inside viewport", it.boundsInRoot.left >= 0 && it.boundsInRoot.right <= width + 1)
            }
            val labels = nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue(labels.contains(if (settings) "生图设置" else "让灵感成为画面"))
            assertTrue(labels.contains("设置"))
            // 未安装时，页面不能发出可执行的生成命令。
            val start = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "开始生成" } == true }
            if (!settings) {
                assertNotNull(start)
                assertTrue("Uninstalled model must not enable generation",
                    generateSequence(start) { it.parent }.any { it.config.getOrNull(SemanticsProperties.Disabled) != null })
            }
            val bitmap = android.graphics.Bitmap.createBitmap(width, 900, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            view.draw(android.graphics.Canvas(bitmap))
            val file = File("build/outputs/anima-layout-qa/${if (settings) "settings" else "generate"}-$width-$font.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        } finally { view.disposeComposition(); controller.pause().stop().destroy() }
    }
}
