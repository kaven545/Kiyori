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
    @Test fun originalExportAndShareActionsFitNarrowLargeFontsAndDisableDuringWrites() {
        for ((width, font) in listOf(320 to 1.5f, 360 to 1f, 800 to 1.5f)) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val view = ComposeView(controller.get())
            val clock = BroadcastFrameClock()
            val scope = CoroutineScope(Dispatchers.Unconfined + clock)
            val recomposer = Recomposer(scope.coroutineContext)
            view.setParentCompositionContext(recomposer)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            var busy by mutableStateOf(false)
            var exports = 0; var shares = 0
            view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, font)) { MaterialTheme { androidx.compose.material3.Surface {
                com.kiyori.feature.toolbox.screens.imagegeneration.LocalImageViewerActions("1024 × 1024 · 原始 PNG", busy, false, true,
                    {}, { exports++ }, { shares++ }, {}, {})
            } } } }
            controller.get().setContentView(view)
            fun layout() { repeat(5) {
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                clock.sendFrame(System.nanoTime())
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.AT_MOST))
                view.layout(0, 0, width, view.measuredHeight)
            } }
            fun nodes(): List<SemanticsNode> = buildList {
                fun collect(node: SemanticsNode) { add(node); node.children.forEach(::collect) }
                collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
            }
            fun button(text: String): SemanticsNode {
                val label = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true }
                return generateSequence(label) { it.parent }.first { it.config.getOrNull(SemanticsActions.OnClick) != null }
            }
            try {
                layout()
                for (label in listOf("另存原始 PNG", "分享")) {
                    val node = button(label)
                    assertTrue(node.boundsInRoot.left >= -1 && node.boundsInRoot.right <= width + 1)
                    assertTrue(requireNotNull(node.config.getOrNull(SemanticsActions.OnClick)?.action).invoke())
                }
                assertEquals(1, exports); assertEquals(1, shares)
                val bitmap = android.graphics.Bitmap.createBitmap(width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                File("build/outputs/local-image-layout-qa/作品导出-$width-$font.png").apply { parentFile!!.mkdirs() }.outputStream().use {
                    assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }; bitmap.recycle()
                busy = true; layout()
                assertTrue(button("另存原始 PNG").config.contains(SemanticsProperties.Disabled))
                assertTrue(button("分享").config.contains(SemanticsProperties.Disabled))
            } finally { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
        }
    }
    @Before fun initializeFileProviders() {
        // Robolectric 每个测试创建新 Application；不能沿用上个测试指向旧私有目录的进程单例。
        LocalImageLibrary::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        val thread = Thread.currentThread(); val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }

    @Test fun modelCreationAndFiveTabNavigationAtPhoneAndTabletWidths() {
        listOf(320 to 1.5f, 360 to 1f, 800 to 1.5f).forEach { (width, font) -> render(width, font) }
    }

    @Test fun referenceViewportKeepsFivePagesAndPrimaryControlsReachable() {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MODEL", "SM8850")
        render(366, 1f, recommended = true, viewportHeight = 848)
    }

    @Test fun darkWorkspaceKeepsFivePagesAndActionsReachableAtLargeFont() {
        render(360, 1.5f, dark = true)
    }

    @Test fun favoriteSelectionIsPersistedAsAnIndependentCopy() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val store = LocalImageWorkspaceStore(context)
        assertTrue(store.favoriteImageIds().isEmpty())
        val ids = mutableSetOf("a", "b")
        store.saveFavoriteImageIds(ids)
        ids.clear()
        assertEquals(setOf("a", "b"), LocalImageWorkspaceStore(context).favoriteImageIds())
        store.saveFavoriteImageIds(setOf("b"))
        assertEquals(setOf("b"), store.favoriteImageIds())
    }

    @Test @Config(sdk = [28]) fun olderAndroidCanBrowseAllTabsWithoutReadingNewSocApi() {
        assertEquals("", currentLocalImageSoc())
        render(360, 1f)
    }

    @Test fun sm8850FirstVisitOffersDirectDownloadAndInstalledAnimaIsReadyToGenerate() {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MODEL", "SM8850")
        render(320, 1.5f, recommended = true, installed = false)
        render(360, 1f, recommended = true)
    }

    @Test fun aspectControlsFitLargeFontAndChangeActualOutputAtNarrowWidths() {
        for ((width, font) in listOf(320 to 1.5f, 360 to 1f, 800 to 1.5f)) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val view = ComposeView(controller.get())
            val clock = BroadcastFrameClock()
            val scope = CoroutineScope(Dispatchers.Unconfined + clock)
            val recomposer = Recomposer(scope.coroutineContext)
            view.setParentCompositionContext(recomposer)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            var aspect by mutableStateOf("1:1")
            var busy by mutableStateOf(false)
            val model = LocalImageModel("localdream-00000000-0000-0000-0000-000000000001", "Anima", LocalImageFormat.ANIMA_QNN,
                "SM8850", 100, LocalImageFormat.ANIMA_QNN.requiredFiles + "vae_encoder.bin", "a".repeat(64))
            val original = controller.get().resources
            val resources = object : android.content.res.Resources(controller.get().assets, original.displayMetrics, original.configuration) {
                override fun getText(id: Int): CharSequence = if (id == R.string.toolbox_invalid_input) "输入无效" else original.getText(id)
            }
            view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) { MaterialTheme { androidx.compose.material3.Surface {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier) {
                    com.kiyori.feature.toolbox.screens.imagegeneration.LocalImageCanvasPanel(model, "1024", "1024", aspect, busy,
                        { _, _ -> error("Fixed graph must not change") }, { aspect = it })
                }
            } } } }
            controller.get().setContentView(view)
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
            fun label(text: String) = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true }
            try {
                layout()
                assertFalse(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == "人像 3:4" } == true })
                val regionToggle = label("旧比例区域模式（含裁剪）")
                assertTrue(generateSequence(regionToggle) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
                layout()
                for (ratio in LocalImageAspectRatio.entries.filterNot { it.key == "1:1" }) {
                    val node = label("${ratio.title} ${ratio.key}")
                    assertTrue("Chip outside narrow layout", node.boundsInRoot.left >= 0 && node.boundsInRoot.right <= width + 1 && node.boundsInRoot.bottom <= 1000)
                    assertTrue(generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
                    layout()
                    assertNotNull(label("输出 ${ratio.width} × ${ratio.height}"))
                }
                busy = true; layout()
                assertTrue(generateSequence(label("手机壁纸 9:16")) { it.parent }.any { it.config.contains(SemanticsProperties.Disabled) })
                busy = false; layout()
                val bitmap = android.graphics.Bitmap.createBitmap(width, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                File("build/outputs/local-image-layout-qa/比例-$width-$font.png").apply { parentFile!!.mkdirs() }.outputStream().use {
                    assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                bitmap.recycle()
            } finally { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
        }
    }

    private fun render(width: Int, font: Float, recommended: Boolean = false, installed: Boolean = true, viewportHeight: Int = 1000, dark: Boolean = false) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val context = controller.get()
        LocalPromptLibraryStore(context).save(LocalPromptLibrary(LocalPromptLibraryStore.parse(File("src/main/assets/local_image/prompt-library.txt").readText())))
        val id = if (recommended) LocalImageDownloadCatalog.anima.modelId else "localdream-00000000-0000-0000-0000-000000000001"
        val format = if (recommended) LocalImageFormat.ANIMA_QNN else LocalImageFormat.SD15_MNN
        val model = LocalImageModel(id, if (recommended) "Anima Base v1 Turbo · 骁龙 8e5" else "布局测试模型", format, if (recommended) "SM8850" else "", 1024,
            format.requiredFiles + if (recommended) "vae_encoder.bin" else "vae_encoder.mnn", "a".repeat(64))
        if (installed) {
            val directory = File(LocalImageLibrary.store(context).root, id).apply { mkdirs() }
            File(directory, ".kiyori-model.json").writeText(model.json().toString())
        }
        LocalImageWorkspaceStore(context).select(if (installed) id else "")
        val library = LocalImageLibrary.get(context)
        library.refresh()
        if (installed) runBlocking { withTimeout(5000) {
            val state = library.state.first { it.error != null || it.models.any { value -> value.id == id } }
            assertNull("Model refresh failed", state.error)
        } }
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
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(viewportHeight, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, viewportHeight)
        } }
        fun nodes(): List<SemanticsNode> = buildList {
            fun collect(node: SemanticsNode) { add(node); node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }
        fun click(text: String) {
            val node = nodes().first { candidate ->
                candidate.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true &&
                    generateSequence(candidate) { it.parent }.any { it.config.getOrNull(SemanticsActions.OnClick) != null }
            }
            assertTrue(generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
            layout()
        }
        val original = context.resources
        var backs = 0
        val resources = object : android.content.res.Resources(context.assets, original.displayMetrics, original.configuration) {
            override fun getText(id: Int): CharSequence = if (id == R.string.toolbox_invalid_input) "输入无效" else original.getText(id)
        }
        view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) {
            // 生产入口使用产品根主题；域主题现在继承调用方，不能用默认紫色主题模拟产品色板。
            com.kiyori.design.theme.KiyoriTheme(colorScheme = com.kiyori.design.theme.resolveKiyoriColorScheme(dark)) {
                LocalImageGenerationScreen(onBack = { backs++ })
            }
        } }
        context.setContentView(view)
        try {
            layout()
            if (installed) {
                val compact = android.graphics.Bitmap.createBitmap(width, viewportHeight, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(compact))
                File("build/outputs/local-image-layout-qa/紧凑生图-$width-$font-$dark.png").apply { parentFile!!.mkdirs() }.outputStream().use {
                    assertTrue(compact.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }; compact.recycle()
            }
            if (installed) { click("画布尺寸"); layout() }
            val creation = nodes()
            if (installed) {
                val prompt = creation.first { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "提示词" } == true
                }
                val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                assertTrue(requireNotNull(prompt.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action).invoke(results))
                assertEquals("Unstyled text must use the shared theme foreground",
                    com.kiyori.design.theme.resolveKiyoriSettingsColors(dark).primaryText,
                    results.single().layoutInput.style.color)
            }
            val tabs = creation.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            assertEquals(5, tabs.size)
            for (tab in tabs) {
                assertTrue(tab.boundsInRoot.left >= -1 && tab.boundsInRoot.right <= width + 1)
                assertTrue("Navigation must be at bottom", tab.boundsInRoot.top >= viewportHeight - 100)
                assertEquals("Compact workspace navigation height", 50f, tab.boundsInRoot.height, 1f)
            }
            if (!installed) {
                val labels = creation.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                assertTrue("一键下载并安装 Anima" in labels)
                assertTrue("Hugging Face 官方源" in labels && "HF-Mirror 镜像" in labels)
                assertFalse(labels.any { it == "开始生成" })
                val bitmap = android.graphics.Bitmap.createBitmap(width, viewportHeight, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                File("build/outputs/local-image-layout-qa/Anima下载-$width-$font.png").apply { parentFile!!.mkdirs() }
                    .outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
                bitmap.recycle()
                return
            }
            val root = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode.layoutInfo.coordinates
            val fields = creation.filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            assertTrue("Collapsed sampling panel must leave the prompt editable", fields.isNotEmpty())
            fields.forEach { node -> val bounds = root.localBoundingBoxOf(node.layoutInfo.coordinates, clipBounds = false)
                assertTrue("Field outside viewport: $bounds", bounds.left >= 0 && bounds.right <= width + 1)
            }
            val start = creation.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "开始生成" } == true }
            assertTrue("Generate must scroll with the form", generateSequence(start) { it.parent }.any {
                it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null })
            assertEquals(!recommended, generateSequence(start) { it.parent }.any { it.config.contains(SemanticsProperties.Disabled) })
            click("高级参数")
            assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "保存参数预设" } == true })
            click("高级参数")
            assertFalse(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "保存参数预设" } == true })
            if (recommended) assertTrue(fields.any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == LocalImageDownloadCatalog.initialPrompt })
            if (recommended) {
                click("画布尺寸")
                click("旧比例区域模式（含裁剪）")
                click("人像 3:4")
                assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "输出 768 × 1024" } == true })
            }
            assertTrue(requireNotNull(fields.first().config.getOrNull(SemanticsActions.SetText)?.action)(androidx.compose.ui.text.AnnotatedString("a calm cat")))
            layout()
            for ((tab, label) in listOf("模型" to if (recommended && installed) "返回生图" else "导入完整模型 ZIP", "历史" to "还没有作品。成功生成后会自动保存在这里。", "日志" to "诊断日志", "设置" to "性能与内存", "生图" to "提示词")) {
                click(tab)
                val bitmap = android.graphics.Bitmap.createBitmap(width, viewportHeight, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                // TabRow 的指示器在绘制后测量位置；补帧后再捕获，避免把上个标签的动画起点当成最终截图。
                layout(); view.draw(android.graphics.Canvas(bitmap))
                val target = File("build/outputs/local-image-layout-qa/${if (recommended) "Anima-" else ""}$tab-$width-$font-$dark.png").apply { parentFile!!.mkdirs() }
                target.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }; bitmap.recycle()
                val labels = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                assertTrue("Missing $label at $width/$font: $labels", label in labels)
                assertTrue("Page title must track the selected tab", (if (tab == "生图") "图片生成" else "图片生成 · $tab") in labels)
                if (tab == "历史") {
                    click("失败")
                    assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == "当前没有失败任务" } == true })
                    click("查看失败诊断")
                    assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == "图片生成 · 日志" } == true })
                    click("历史"); click("收藏")
                    assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text.contains("还没有作品") || value.text.contains("暂无收藏") } == true })
                    click("全部")
                }
                if (tab == "设置") {
                    click("性能与内存")
                    val options = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                    assertTrue("SDXL 低内存模式" in options && "Anima 低内存模式" in options && "DiT 加速" in options)
                    for (name in listOf("大内存加速模式", "DiT 加速")) {
                        assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(name) == true &&
                            !it.config.contains(SemanticsProperties.Disabled) })
                    }
                    val performance = android.graphics.Bitmap.createBitmap(width, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                    view.draw(android.graphics.Canvas(performance))
                    File("build/outputs/local-image-layout-qa/性能-$width-$font.png").outputStream().use {
                        assertTrue(performance.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                    }; performance.recycle()
                    context.onBackPressedDispatcher.onBackPressed(); layout()
                    click("局域网访问")
                    assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { label -> label.text == "允许局域网访问" } == true })
                    val lan = android.graphics.Bitmap.createBitmap(width, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                    view.draw(android.graphics.Canvas(lan))
                    File("build/outputs/local-image-layout-qa/局域网-$width-$font.png").outputStream().use {
                        assertTrue(lan.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                    }; lan.recycle()
                    context.onBackPressedDispatcher.onBackPressed(); layout()
                }
            }
            assertTrue("Draft must survive tab navigation", nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "a calm cat" })
            if (recommended) assertTrue("Aspect must survive tab navigation", nodes().any {
                it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "输出 768 × 1024" } == true })
            val back = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("返回") == true }
            assertTrue(generateSequence(back) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
            assertEquals("Toolbar delegates to its original navigation source", 1, backs)
        } finally { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
    }
}
