package com.kiyori.feature.toolbox.screens.anima

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
import com.kiyori.data.imagegeneration.*
import com.kiyori.feature.toolbox.screens.imagegeneration.*
import java.io.File
import java.time.Duration
import kotlinx.coroutines.*
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

/** 调用真实控件的语义动作，验证精确参数和无障碍尺寸；不代替手机推理验收。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalImagePrecisionControlsTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun galleryGroupsPublishedImagesAndFiltersPersistedFavorites() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val store = com.kiyori.data.anima.AnimaResultStore(com.kiyori.platform.storage.KiyoriPaths.animaResultsDir(context))
        val request = LocalImageRequest("localdream-00000000-0000-0000-0000-000000000001", LocalImageFormat.SD15_MNN, "gallery fixture")
        val bitmap = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        val png = java.io.ByteArrayOutputStream().use { output -> bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output); output.toByteArray() }
        bitmap.recycle()
        val first = store.publishLocal(png, request, 100)
        store.publishLocal(png, request, 100)
        assertEquals("The production store must contain both published fixtures", 2, store.list(100).size)
        LocalImageWorkspaceStore(context).saveFavoriteImageIds(setOf(first.id))
        val loading = UnconfinedTestDispatcher()
        ui(366, 1f, { LocalImageTheme { LocalImageGallery(null, onReuse = { _, _ -> }, onUseImage = {}, onSettings = {}, loadDispatcher = loading) } }) { ui ->
            fun count() = ui.nodes().count { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("作品缩略图") == true }
            // 实际读盘和 UI 提交都由测试显式推进，不能依赖其他检查并行时 IO 在几秒内完成。
            loading.scheduler.runCurrent()
            ui.frame()
            assertEquals("Gallery after loading: ${ui.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }}", 2, count())
            assertNotNull(ui.text("今天"))
            assertTrue(requireNotNull(ui.actionNode(ui.description("搜索作品")).config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
            val field = ui.nodes().first { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            assertTrue(requireNotNull(field.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString(first.id))); ui.frame()
            assertEquals(1, count())
            val updatedField = ui.nodes().first { it.config.getOrNull(SemanticsProperties.EditableText) != null }
            assertTrue(requireNotNull(updatedField.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString("no-matching-image"))); ui.frame()
            assertEquals(0, count()); assertNotNull(ui.text("没有匹配的作品。"))
            assertTrue(requireNotNull(ui.actionNode(ui.description("关闭作品搜索")).config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
            assertEquals(2, count())
            ui.click("收藏"); assertEquals(1, count())
            ui.click("成功"); assertEquals(2, count())
            ui.click("失败"); assertEquals(0, count())
            assertNotNull(ui.text("当前没有失败任务"))
        }
    }

    @Test fun structuredLogsKeepStepsAndFiltersReadableAtNarrowLargeFonts() {
        val request = "5dfe42bf-cd14-4931-80ac-5b606dd4e0da"
        val report = (1..6).joinToString("\n") { step ->
            """{"event":"local_engine","request":"$request","operation":20,"component":2,"graph":-1,"sampling_step":$step,"microseconds":5000000,"status":0,"peak_rss_bytes":1000000000}"""
        }
        for ((width, font) in listOf(320 to 1.5f, 360 to 1f)) {
            ui(width, font, { Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) { LocalImageLogContent(report) } }) { ui ->
                assertNotNull(ui.text("图执行"))
                assertNotNull(ui.text("30.00 秒"))
                ui.click("逐步")
                assertNotNull(ui.text("第 1 步")); assertNotNull(ui.text("第 6 步"))
                ui.screenshot("日志逐步-$width-$font")
                ui.click("错误"); assertNotNull(ui.text("当前任务未记录错误"))
                ui.click("概览"); ui.screenshot("日志概览-$width-$font")
            }
        }
    }

    private class Ui(val view: ComposeView, val frame: () -> Unit) {
        fun nodes(): List<SemanticsNode> = buildList {
            fun collect(node: SemanticsNode) { add(node); node.children.forEach(::collect) }
            collect((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }
        fun text(label: String) = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == label } == true }
        fun actionNode(node: SemanticsNode) = generateSequence(node) { it.parent }.first { it.config.getOrNull(SemanticsActions.OnClick) != null }
        fun click(label: String) { assertTrue(requireNotNull(actionNode(text(label)).config.getOrNull(SemanticsActions.OnClick)?.action)()); frame() }
        fun description(value: String) = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(value) == true }
        fun screenshot(name: String) {
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File("build/outputs/local-image-layout-qa/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use {
                assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }; bitmap.recycle()
        }
    }

    private fun ui(width: Int, font: Float, content: @Composable () -> Unit, test: (Ui) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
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
        view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalResources provides resources) {
            MaterialTheme { Surface { Column { content() } } }
        } }
        controller.get().setContentView(view)
        var time = System.nanoTime()
        fun frame() { repeat(5) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            time += 100_000_000L; clock.sendFrame(time)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, 1200)
        } }
        try { frame(); test(Ui(view, ::frame)) }
        finally { view.disposeComposition(); recomposer.cancel(); scope.cancel(); controller.pause().stop().destroy() }
    }

    @Test fun stepsTwelveAndFourteenStayExactAcrossSliderInputAndButtons() {
        for ((width, font) in listOf(320 to 1.5f, 360 to 1f, 800 to 1.5f)) {
            var steps by mutableStateOf("10")
            var busy by mutableStateOf(false)
            ui(width, font, { LocalImageSamplingPanel(steps, { steps = it }, true, busy) }) { ui ->
                for (value in listOf(12, 14)) {
                    ui.click("$value 步"); assertEquals("$value", steps)
                    steps = "10"; ui.frame()
                    val slider = ui.nodes().first { it.config.getOrNull(SemanticsActions.SetProgress) != null }
                    assertTrue(requireNotNull(slider.config.getOrNull(SemanticsActions.SetProgress)?.action)(value - 0.000001f))
                    ui.frame(); assertEquals("$value", steps)
                }
                fun field() = ui.nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
                fun set(value: String) { assertTrue(requireNotNull(field().config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString(value))); ui.frame() }
                set("12"); assertEquals("12", steps)
                val add = ui.actionNode(ui.description("增加一步"))
                assertTrue(requireNotNull(add.config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
                assertEquals("13", steps)
                val minus = ui.actionNode(ui.description("减少一步"))
                assertTrue(requireNotNull(minus.config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
                assertEquals("12", steps)
                set(""); assertNotNull(ui.text("请输入 1–50 的整数步数。"))
                set("50")
                assertTrue(ui.actionNode(ui.description("增加一步")).config.contains(SemanticsProperties.Disabled))
                set("1")
                assertTrue(ui.actionNode(ui.description("减少一步")).config.contains(SemanticsProperties.Disabled))
                busy = true; ui.frame()
                assertTrue(ui.actionNode(ui.text("14 步")).config.contains(SemanticsProperties.Disabled))
                busy = false; steps = "14"; ui.frame()
                ui.nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }.forEach {
                    assertTrue(it.boundsInRoot.left >= 0 && it.boundsInRoot.right <= width + 1)
                }
                ui.screenshot("精确步数-$width-$font")
            }
        }
    }

    @Test fun customNativeResolutionSwapsExactlyAndShowsAlignmentError() {
        for ((width, font) in listOf(320 to 1.5f, 800 to 1f)) {
            val model = LocalImageModel("localdream-00000000-0000-0000-0000-000000000001", "MNN", LocalImageFormat.SD15_MNN,
                "", 100, LocalImageFormat.SD15_MNN.requiredFiles, "a".repeat(64))
            var w by mutableStateOf("512"); var h by mutableStateOf("512")
            ui(width, font, { LocalImageCanvasPanel(model, w, h, "1:1", false, { a, b -> w = a; h = b }, { assertEquals("1:1", it) }) }) { ui ->
                ui.click("1920 × 1080"); assertEquals("1920", w); assertEquals("1080", h)
                val swap = ui.actionNode(ui.description("交换宽高"))
                assertTrue(requireNotNull(swap.config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
                assertEquals("1080", w); assertEquals("1920", h)
                assertNotNull(ui.text("原生画布 · 无裁剪"))
                val field = ui.nodes().first { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "1080" }
                assertTrue(requireNotNull(field.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString("1081"))); ui.frame()
                assertEquals("1081", w)
                assertNotNull(ui.text("宽高必须是 8 的倍数；不会自动裁剪或取整。"))
                ui.click("2048 × 2048"); assertEquals("2048", w); assertEquals("2048", h)
                ui.screenshot("自定义原生画布-$width-$font")
            }
        }
    }

    @Test fun animaGlobalCanvasUsesCompiledShapeAndRetiredWindowsRemainReadable() {
        val original = LocalImageModel("localdream-00000000-0000-0000-0000-000000000001", "Anima", LocalImageFormat.ANIMA_QNN,
            "", 100, LocalImageFormat.ANIMA_QNN.requiredFiles, "a".repeat(64))
        var model by mutableStateOf(original.copy(files = original.files + "anima-global.json", nativeWidth = 1920, nativeHeight = 1080))
        var w by mutableStateOf("1920"); var h by mutableStateOf("1080")
        var aspect by mutableStateOf("1:1"); var busy by mutableStateOf(false)
        ui(360, 1.5f, { LocalImageCanvasPanel(model, w, h, aspect, busy, { a, b -> w = a; h = b }, {
            aspect = it; if (it != "1:1") { w = "1024"; h = "1024" }
        }) }) { ui ->
            assertNotNull(ui.text("全局原生扩散"))
            ui.click("1920 × 1080"); assertEquals("1920", w); assertEquals("1080", h)
            busy = true; ui.frame()
            assertTrue(ui.actionNode(ui.text("1920 × 1080")).config.contains(SemanticsProperties.Disabled))
            busy = false; ui.frame()
            ui.screenshot("Anima全局原生-360-1.5")
            model = original; ui.frame()
            assertNotNull(ui.text("旧分块参数 · 已停用"))
            ui.click("1024 × 1024"); assertNotNull(ui.text("原生画布 · 无裁剪"))
            // 历史区域由显式操作进入，不能把高分辨率请求混入裁剪模式。
            aspect = "9:16"; ui.frame()
            assertNotNull(ui.text("比例区域 · 解码后裁出"))
            assertEquals("1024", w)
            ui.click("1024 × 1024"); assertEquals("1:1", aspect)
            assertNotNull(ui.text("原生画布 · 无裁剪"))
        }
    }

    @Test fun compactPromptCapsulesPreserveTouchTargetsAndWeightRemovalActions() {
        for ((width, font) in listOf(320 to 1.5f, 360 to 1f)) {
            var prompt by mutableStateOf("cat, (garden)")
            var enabled by mutableStateOf(true)
            ui(width, font, { PromptChips(prompt, emptyList(), enabled, { prompt = it }) }) { ui ->
                ui.click("cat"); assertEquals("(cat), (garden)", prompt)
                val cat = ui.actionNode(ui.text("cat"))
                assertTrue(cat.boundsInRoot.height >= 48f)
                assertTrue(cat.boundsInRoot.right <= width + 1)
                val actions = ui.nodes().first { it.config.getOrNull(SemanticsActions.CustomActions) != null }.config[SemanticsActions.CustomActions]
                assertTrue(actions.first { it.label == "减小权重" }.action()); ui.frame()
                assertEquals("cat, (garden)", prompt)
                val remove = ui.nodes().first { it.config.getOrNull(SemanticsActions.CustomActions) != null }.config[SemanticsActions.CustomActions]
                assertTrue(remove.first { it.label == "移除标签" }.action()); ui.frame()
                assertEquals("(garden)", prompt)
                enabled = false; ui.frame()
                assertTrue(ui.actionNode(ui.text("garden")).config.contains(SemanticsProperties.Disabled))
                enabled = true; ui.frame(); ui.screenshot("紧凑提示词-$width-$font")
            }
        }
    }

    @Test fun generationSettingsUseGroupedNavigationAndReturnWithoutLosingThePage() {
        var management = 0
        ui(320, 1.5f, { LocalImageSettingsPage(false) { management++ } }) { ui ->
            assertNotNull(ui.text("性能与内存"))
            ui.click("保存位置")
            assertNotNull(ui.text("默认保存位置"))
            assertTrue(requireNotNull(ui.actionNode(ui.description("返回图片生成设置")).config.getOrNull(SemanticsActions.OnClick)?.action)())
            ui.frame()
            assertNotNull(ui.text("性能与内存"))
            val power = ui.view.context.getSystemService(android.os.PowerManager::class.java)
            shadowOf(power).setCurrentThermalStatus(android.os.PowerManager.THERMAL_STATUS_CRITICAL)
            ui.click("设备与运行")
            repeat(20) {
                if (ui.nodes().none { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.startsWith("系统热状态：危急") } == true }) {
                    runBlocking { delay(5) }; ui.frame()
                }
            }
            assertTrue(ui.nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.startsWith("系统热状态：危急") } == true })
            assertNotNull(ui.text("生成会继续，系统可能调整运行频率。"))
            assertFalse(ui.nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.contains("降温后再生成") } == true })
            ui.screenshot("图片生成设置-热状态-320-1.5")
            assertTrue(requireNotNull(ui.actionNode(ui.description("返回图片生成设置")).config.getOrNull(SemanticsActions.OnClick)?.action)())
            ui.frame()
            ui.click("引擎与许可")
            assertNotNull(ui.text("Local Dream"))
            assertTrue(requireNotNull(ui.actionNode(ui.description("返回图片生成设置")).config.getOrNull(SemanticsActions.OnClick)?.action)())
            ui.frame(); ui.click("Harem 模型管理"); assertEquals(1, management)
            ui.screenshot("图片生成设置-分组-320-1.5")
        }
    }

    @Test fun negativePromptCanCollapseWithoutLosingItsRestoredValue() {
        LocalPromptLibraryStore(org.robolectric.RuntimeEnvironment.getApplication()).save(LocalPromptLibrary(emptyList()))
        var negative by mutableStateOf("blur")
        var positive by mutableStateOf("cat, garden, soft lighting")
        ui(360, 1f, { LocalPromptEditor(positive, { positive = it }, negative, { negative = it }) }) { ui ->
            fun hasNegative() = ui.nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "blur" }
            assertTrue(hasNegative())
            val showTags = ui.nodes().flatMap { it.config.getOrNull(SemanticsActions.CustomActions).orEmpty() }.first { it.label == "显示负面标签" }
            assertTrue(showTags.action()); ui.frame()
            val chip = ui.nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { label -> label.startsWith("blur，") } == true }
            assertTrue(requireNotNull(ui.actionNode(chip).config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
            assertNotEquals("Negative tags must retain their weight action", "blur", negative)
            assertTrue(negative.contains("blur"))
            negative = "blur"; ui.frame()
            val removable = ui.nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { label -> label.startsWith("blur，") } == true }
            assertTrue(requireNotNull(removable.config.getOrNull(SemanticsActions.CustomActions)).first { it.label == "移除标签" }.action()); ui.frame()
            assertEquals("", negative)
            negative = "blur"; ui.frame()
            val hideTags = ui.nodes().flatMap { it.config.getOrNull(SemanticsActions.CustomActions).orEmpty() }.first { it.label == "隐藏负面标签" }
            assertTrue(hideTags.action()); ui.frame()
            // 点击生产负面提示词标题，验证折叠仍保留原始正文。
            fun toggle() {
                val button = ui.nodes().filter { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == "负面提示词" } == true }
                    .mapNotNull { node -> generateSequence(node) { it.parent }.firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null } }.last()
                assertTrue(requireNotNull(button.config.getOrNull(SemanticsActions.OnClick)?.action)()); ui.frame()
            }
            toggle(); assertFalse(hasNegative()); assertEquals("blur", negative)
            toggle(); assertTrue(hasNegative())
            toggle(); ui.screenshot("提示词编辑-360-1.0")
        }
    }
}
