package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriDarkColorScheme
import com.kiyori.design.theme.KiyoriLightColorScheme
import com.kiyori.design.theme.KiyoriTheme
import java.io.File
import java.nio.file.Files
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

/**
 * 生产 Composable 多断点、深浅主题、大字体、横屏与关键编辑态离线渲染、语义树核查与截图生成测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageEditorLayoutTest {

    @Test fun unifiedEditorRendersAcrossBreakpointsThemesFontsAndKeyStatesWithoutOverflow() {
        val tempRoot = Files.createTempDirectory("editor-layout-store").toFile()
        try {
            // 1. 启动页（空态）：窄屏 320dp 2.0x 大字体、360dp 浅色、840dp 宽窗深色
            renderScenario("hub-320-2.0x-light", tempRoot, 320, 720, 2.0f, dark = false, createDoc = false, tool = null)
            renderScenario("hub-360-1.0x-light", tempRoot, 360, 780, 1.0f, dark = false, createDoc = false, tool = null)
            renderScenario("hub-840-1.0x-dark", tempRoot, 840, 680, 1.0f, dark = true, createDoc = false, tool = null)

            // 2. 编辑态 + 调节面板：411dp 竖屏深色、360dp 1.5x 大字体浅色、840dp 宽窗、720x360 横屏低高度
            renderScenario("adjust-411-1.0x-dark", tempRoot, 411, 820, 1.0f, dark = true, createDoc = true, tool = EditorToolCategory.ADJUST)
            renderScenario("adjust-360-1.5x-light", tempRoot, 360, 780, 1.5f, dark = false, createDoc = true, tool = EditorToolCategory.ADJUST)
            renderScenario("adjust-840-1.0x-light", tempRoot, 840, 680, 1.0f, dark = false, createDoc = true, tool = EditorToolCategory.ADJUST)
            renderScenario("adjust-720x360-landscape-dark", tempRoot, 720, 360, 1.0f, dark = true, createDoc = true, tool = EditorToolCategory.ADJUST)

            // 3. 文字选中、AI 超分与批量状态
            renderScenario("text-360-1.0x-light", tempRoot, 360, 780, 1.0f, dark = false, createDoc = true, tool = EditorToolCategory.TEXT)
            renderScenario("upscale-600-1.0x-dark", tempRoot, 600, 760, 1.0f, dark = true, createDoc = true, tool = EditorToolCategory.UPSCALE)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun renderScenario(
        name: String,
        rootDir: File,
        width: Int,
        height: Int,
        fontScale: Float,
        dark: Boolean,
        createDoc: Boolean,
        tool: EditorToolCategory?,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val storeDir = File(rootDir, name)
        val store = ImageDraftStore(File(storeDir, "drafts"), File(storeDir, "assets"), File(storeDir, "presets"))
        val vm = ImageEditorViewModel(
            application = controller.get().application,
            initialTool = tool,
            loadCatalog = { RealSrCatalog.parse(File("src/main/assets/image_processing/models.json").readText()) },
            draftStoreOverride = store,
        )
        if (createDoc) {
            vm.createBlankCanvas(600, 400, Color.rgb(66, 133, 244), "示例照片")
            if (tool == EditorToolCategory.TEXT) vm.addTextLayer("Kiyori 示例文字")
            if (tool != null) vm.selectTool(tool)
        }

        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }

        val original = controller.get().resources
        val resources = object : android.content.res.Resources(controller.get().assets, original.displayMetrics, original.configuration) {
            override fun getText(id: Int): CharSequence = if (id == R.string.toolbox_invalid_input) "输入无效" else original.getText(id)
        }
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalResources provides resources) {
                KiyoriTheme(colorScheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme) {
                    ImageEditorScreen(initialTool = tool, vmOverride = vm)
                }
            }
        }
        controller.get().setContentView(view)
        try {
            repeat(10) { idx ->
                Snapshot.sendApplyNotifications()
                clock.sendFrame(System.nanoTime() + idx * 100_000_000L)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
            }
            val owner = view.getChildAt(0) as ViewRootForTest
            val root = owner.semanticsOwner.unmergedRootSemanticsNode
            fun flatten(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::flatten)
            val all = flatten(root)
            val texts = all.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

            if (!createDoc) {
                assertTrue("[$name] missing 选择图片 in $texts", "选择图片" in texts)
                assertTrue("[$name] missing 新建画布 in $texts", "新建画布" in texts)
            } else {
                assertTrue("[$name] missing 导出 in $texts", "导出" in texts)
            }

            // 校验可见顶栏与非滚动容器内的关键按钮不发生越界裁切
            val exportNode = all.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "导出" } == true }
            if (exportNode != null) {
                assertTrue("[$name] export button bounds ${exportNode.boundsInRoot} overflow $width", exportNode.boundsInRoot.left >= -1f && exportNode.boundsInRoot.right <= width + 1f)
            }

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val outFile = File("build/outputs/image-editor-layout/$name.png")
            outFile.parentFile!!.mkdirs()
            outFile.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
