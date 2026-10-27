package com.kiyori.feature.toolbox.screens.anima

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
import com.kiyori.data.imagegeneration.*
import com.kiyori.feature.toolbox.screens.imagegeneration.LocalImageGenerationScreen
import java.io.File
import java.time.Duration
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

/** 生产 Compose 页面与真实模型目录投影；不启动 native，不代表手机出图验收。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalImageWorkspaceLayoutTest {
    @Before fun initializeFileProviders() {
        val thread = Thread.currentThread(); val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }

    @Test fun modelCreationAndFourTabNavigationAtPhoneAndTabletWidths() {
        listOf(320 to 1.5f, 360 to 1f, 800 to 1.5f).forEach { (width, font) -> render(width, font) }
    }

    @Test @Config(sdk = [28]) fun olderAndroidCanBrowseAllTabsWithoutReadingNewSocApi() {
        assertEquals("", currentLocalImageSoc())
        render(360, 1f)
    }

    private fun render(width: Int, font: Float) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val context = controller.get()
        LocalPromptLibraryStore(context).save(LocalPromptLibrary(LocalPromptLibraryStore.parse(File("src/main/assets/local_image/prompt-library.txt").readText())))
        val id = "localdream-00000000-0000-0000-0000-000000000001"
        val model = LocalImageModel(id, "布局测试 SD1.5", LocalImageFormat.SD15_MNN, "", 1024,
            LocalImageFormat.SD15_MNN.requiredFiles + "vae_encoder.mnn", "a".repeat(64))
        val directory = File(LocalImageLibrary.store(context).root, id).apply { mkdirs() }
        File(directory, ".kiyori-model.json").writeText(model.json().toString())
        LocalImageWorkspaceStore(context).select(id)
        val library = LocalImageLibrary.get(context)
        library.refresh()
        runBlocking { withTimeout(5000) { library.state.first { it.models.any { value -> value.id == id } } } }
        val view = ComposeView(context)
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        var time = System.nanoTime()
        fun layout() { repeat(5) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            time += 100_000_000L; clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, 1000)
        } }
        fun nodes(): List<SemanticsNode> = buildList {
            fun collect(node: SemanticsNode) { add(node); node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }
        fun click(text: String) {
            val node = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true }
            assertTrue(generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
            layout()
        }
        val original = context.resources
        val resources = object : android.content.res.Resources(context.assets, original.displayMetrics, original.configuration) {
            override fun getText(id: Int): CharSequence = if (id == R.string.toolbox_invalid_input) "输入无效" else original.getText(id)
        }
        view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) {
            MaterialTheme { LocalImageGenerationScreen() }
        } }
        context.setContentView(view)
        try {
            layout()
            val creation = nodes()
            val root = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode.layoutInfo.coordinates
            val fields = creation.filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            assertTrue(fields.size >= 2)
            fields.forEach { node -> val bounds = root.localBoundingBoxOf(node.layoutInfo.coordinates, clipBounds = false)
                assertTrue("Field outside viewport: $bounds", bounds.left >= 0 && bounds.right <= width + 1)
            }
            val start = creation.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "开始生成" } == true }
            assertTrue(start.boundsInRoot.height > 0 && start.boundsInRoot.bottom <= 1000)
            assertTrue(generateSequence(start) { it.parent }.any { it.config.contains(SemanticsProperties.Disabled) })
            assertTrue(requireNotNull(fields.first().config.getOrNull(SemanticsActions.SetText)?.action)(androidx.compose.ui.text.AnnotatedString("a calm cat")))
            layout()
            for ((tab, label) in listOf("模型" to "导入完整模型 ZIP", "作品" to "还没有作品。成功生成后会自动保存在这里。", "设置" to "生成设置", "创作" to "画面描述")) {
                click(tab)
                val bitmap = android.graphics.Bitmap.createBitmap(width, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                val target = File("build/outputs/local-image-layout-qa/$tab-$width-$font.png").apply { parentFile!!.mkdirs() }
                target.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }; bitmap.recycle()
                val labels = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                assertTrue("Missing $label at $width/$font: $labels", label in labels)
            }
            assertTrue("Draft must survive tab navigation", nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "a calm cat" })
        } finally { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
    }
}
