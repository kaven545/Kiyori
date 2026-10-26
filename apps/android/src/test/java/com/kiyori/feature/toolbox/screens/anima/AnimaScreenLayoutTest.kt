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
import androidx.compose.ui.semantics.SemanticsActions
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.kiyori.integration.anima.AnimaGenerationCoordinator
import com.kiyori.integration.anima.AnimaGenerationState
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.data.anima.AnimaFailure
import com.kiyori.data.anima.AnimaModelCatalog
import com.kiyori.data.anima.AnimaModelRepository

/** 实际生产页面的测量和渲染；不启动 worker、不下载模型，也不证明真机视觉验收。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimaScreenLayoutTest {
    @Before fun initializeHostFileSystems() {
        org.robolectric.shadows.ShadowBuild.setHardware("mt6991")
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

    @Test fun libraryAndDiagnosticActionsRenderAtLargeFontSizes() {
        render(360, 1f, false, library = true)
        render(320, 1.5f, false, library = true)
        render(360, 1f, true, logs = true)
        render(320, 1.5f, true, logs = true)
    }

    @Test fun failedGenerationOpensAndCopiesItsBoundedDiagnosticReport() {
        render(360, 1f, false, logs = true, failure = true)
    }

    @Test fun legacySelectionCannotExposeRetiredModelsInCreation() {
        render(320, 1.5f, false, legacy = true)
    }

    @Test fun allFiveCanvasCardsChangeTheCurrentGenerationDimensions() {
        render(360, 1f, false, chooseCanvas = true)
    }

    @Test fun installedOldFilesAreManagedOnlyInSettings() {
        render(360, 1f, true, oldInstalled = true)
        render(320, 1.5f, false, library = true, oldInstalled = true)
    }

    @Test fun liveProgressExplainsActualStepsWithoutStartingTheWorker() {
        render(360, 1f, false, running = true)
        render(320, 1.5f, false, running = true)
    }

    private fun render(width: Int, font: Float, settings: Boolean, library: Boolean = false, logs: Boolean = false,
        failure: Boolean = false, legacy: Boolean = false, chooseCanvas: Boolean = false, oldInstalled: Boolean = false, running: Boolean = false) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        val coordinator = AnimaGenerationCoordinator.get(controller.get())
        val models = AnimaModelRepository.get(controller.get())
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(5_000) {
            models.state.first { it.operation == null }
        } }
        @Suppress("UNCHECKED_CAST")
        val modelState = AnimaModelRepository::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(models) as kotlinx.coroutines.flow.MutableStateFlow<com.kiyori.data.anima.AnimaModelLibraryState>
        val originalModels = modelState.value
        if (oldInstalled) modelState.value = originalModels.copy(models = originalModels.models.map {
            if (it.catalog == AnimaModelCatalog.turbo512) it.copy(installed = true) else it
        })
        val originalModel = models.settings.value.selectedModelId
        if (legacy) models.selectModel(AnimaModelCatalog.entries.first { !it.generationSupported }.id)
        @Suppress("UNCHECKED_CAST")
        val state = AnimaGenerationCoordinator::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(coordinator) as kotlinx.coroutines.flow.MutableStateFlow<AnimaGenerationState>
        val originalState = state.value
        if (running) state.value = AnimaGenerationState(requestId = "5dfe42bf-cd14-4931-80ac-5b606dd4e0da", running = true,
            phase = "NPU 去噪", requestedSteps = 8, startedElapsedMs = 1, completed = 10, total = 32)
        if (failure) {
            com.kiyori.platform.logging.KiyoriLogger.bindContext(controller.get()) { File(controller.get().filesDir, "package_logs") }
            state.value = AnimaGenerationState(errorCode = "ANIMA_NEURON_STATUS_8", phase = "生成失败",
                failurePhase = "NPU 去噪", failureDetail = "restoreFromCompiledNetwork / 8", runtimeVersion = "8.2.26")
            AnimaDiagnostics.record("failure", "NPU 去噪", runtime = "8.2.26", failure = AnimaFailure.classify(
                IllegalStateException("restoreFromCompiledNetwork failed with Neuron status 8"), "NPU 去噪"))
        }
        // 手动 measure/layout 不会驱动窗口 vsync；使用仓库已有的可控时钟模式验证切页重组。
        val clock = androidx.compose.runtime.BroadcastFrameClock()
        val frameScope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = androidx.compose.runtime.Recomposer(frameScope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        frameScope.launch { recomposer.runRecomposeAndApplyChanges() }
        var frameTime = System.nanoTime()
        fun frame() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            frameTime += 100_000_000L
            clock.sendFrame(frameTime)
        }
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
                frame()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, 900)
            }
            val nodes = mutableListOf<SemanticsNode>()
            fun collect(node: SemanticsNode) { nodes.add(node); node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
            if (library || logs) {
                val title = if (library) "模型库" else if (failure) "查看诊断日志" else "打开诊断日志"
                val label = nodes.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == title } == true }
                val action = generateSequence(label) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()
                assertTrue(action())
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                repeat(5) {
                    frame()
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, width, 900)
                }
                nodes.clear()
                collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                if (failure) {
                    // 等待真实日志队列与 Default/IO 调度完成，再驱动帧读取报告，而非把加载态当验收。
                    for (attempt in 0 until 100) {
                        if (nodes.any { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains("Anima 本地生图诊断") && it.text.contains("ANIMA_NEURON_STATUS_8") } == true }) break
                        Thread.sleep(10)
                        frame(); shadowOf(Looper.getMainLooper()).idle()
                        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                        view.layout(0, 0, width, 900)
                        nodes.clear(); collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                    }
                    assertTrue(nodes.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.contains("Anima 本地生图诊断") && text.text.contains("ANIMA_NEURON_STATUS_8") } == true })
                    val copy = nodes.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "复制日志" } == true }
                    assertTrue(generateSequence(copy) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
                    shadowOf(Looper.getMainLooper()).idle()
                    assertTrue(controller.get().getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString().contains("ANIMA_NEURON_STATUS_8"))
                    // 复制反馈会触发又一次重组；重新布局后再读取节点，避免使用已失效的语义快照。
                    repeat(5) {
                        frame(); shadowOf(Looper.getMainLooper()).idle()
                        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                        view.layout(0, 0, width, 900)
                    }
                    nodes.clear(); collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                }
            }
            val fields = nodes.filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            // 表单几何由生成/设置专用场景覆盖。日志工作流打开后，视口外编辑节点可尚未放置，
            // 该场景验证诊断导航、完整报告和真实复制，不对隐藏输入框伪造布局结论。
            if (!library && !logs) assertTrue("Production input must be composed", fields.isNotEmpty())
            val rootCoordinates = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode.layoutInfo.coordinates
            if (!logs) fields.forEach {
                // 诊断展开后输入可能在滚动视口外；测量未裁剪布局，不能把 boundsInRoot 的零矩形当宽度。
                val bounds = rootCoordinates.localBoundingBoxOf(it.layoutInfo.coordinates, clipBounds = false)
                val horizontalInsets = 96f
                assertTrue("Input must fill its padded container: $bounds, placed=${it.layoutInfo.isPlaced}, size=${it.size}", bounds.width >= minOf(width, 720) - horizontalInsets)
                assertTrue("Input must remain inside viewport horizontally", bounds.left >= 0 && bounds.right <= width + 1)
            }
            var labels = nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue("Visible production labels: $labels", labels.contains(if (library) "一键下载并安装" else if (settings || failure) "生图设置" else "本地创作"))
            if (library || !settings) {
                assertFalse(labels.contains("Anima Turbo v1.1"))
                assertFalse(labels.contains("Anima Base + Turbo LoRA"))
                assertFalse(labels.contains("兼容模型"))
            }
            if (settings && oldInstalled) assertTrue(labels.containsAll(listOf("旧模型文件", "删除旧文件", "Anima Turbo v1.1")))
            if (chooseCanvas) {
                val names = listOf("人像", "风景", "手机壁纸", "桌面壁纸", "近方形")
                val canvases = listOf(896 to 1152, 1152 to 896, 768 to 1344, 1344 to 768, 1024 to 1008)
                names.zip(canvases).forEach { (name, extent) ->
                    val label = nodes.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == name } == true }
                    assertTrue(generateSequence(label) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first()())
                    repeat(5) {
                        frame(); shadowOf(Looper.getMainLooper()).idle()
                        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
                        view.layout(0, 0, width, 900)
                    }
                    nodes.clear(); collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
                    labels = nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                    assertTrue(labels.contains("${extent.first} × ${extent.second} · CFG=1"))
                    assertEquals(1, nodes.count { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.RadioButton &&
                        it.config.getOrNull(SemanticsProperties.Selected) == true })
                }
            }
            if (logs) {
                assertTrue("Diagnostic actions: $labels", labels.containsAll(listOf("诊断日志", "复制日志", "导出日志")))
                assertTrue(labels.any { it == "刷新日志" || it == "读取中…" })
            }
            if (failure) assertTrue(labels.contains("失败阶段：NPU 去噪"))
            if (running) {
                assertTrue(labels.contains("已完成 2 / 8 步 · 图 10 / 32"))
                assertTrue(labels.any { it.startsWith("已用时 ") })
                assertFalse(labels.contains("开始生成"))
            }
            assertTrue(labels.contains("设置"))
            // 未安装时主操作可安装，不能提交生成；旧选择也必须进入Harem这一条流程。
            val start = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "一键安装模型，开始创作" } == true }
            if (!settings && !library && !failure && !running) {
                assertNotNull(start)
                assertFalse(labels.contains("开始生成"))
                assertTrue("Primary action stays in viewport while form scrolls", start!!.boundsInRoot.height > 0 && start.boundsInRoot.top >= 0 && start.boundsInRoot.bottom <= 900)
            }
            val bitmap = android.graphics.Bitmap.createBitmap(width, 900, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            view.draw(android.graphics.Canvas(bitmap))
            val file = File("build/outputs/anima-layout-qa/${if (running) "running" else if (legacy) "legacy-generate" else if (failure) "failure-diagnostics" else if (library) "library" else if (logs) "diagnostics" else if (settings) "settings" else "generate"}-$width-$font.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            if (legacy) {
                assertTrue(labels.contains("Anima Harem"))
                assertFalse(labels.contains("更新实验模型"))
                assertFalse(coordinator.state.value.running)
            }
        } finally { models.selectModel(originalModel); modelState.value = originalModels; state.value = originalState; view.disposeComposition(); recomposer.cancel(); frameScope.cancel(); controller.pause().stop().destroy() }
    }
}
