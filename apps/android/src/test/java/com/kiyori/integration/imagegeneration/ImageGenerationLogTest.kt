package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.Graph
import com.abrah.nightmare.canvas.CanvasScreen
import com.abrah.nightmare.canvas.CanvasState
import com.abrah.nightmare.canvas.Workflow
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.abrah.nightmare.canvas.RunLine
import com.abrah.nightmare.canvas.RunLogState
import com.abrah.nightmare.embedded.GenerationLogScreen
import com.abrah.nightmare.embedded.GenerationLogStore
import com.abrah.nightmare.embedded.ImageGenerationDesign
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
class ImageGenerationLogTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var store: GenerationLogStore
    private lateinit var preparedSession: String

    @Before fun prepare() = runBlocking {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        val app = RuntimeEnvironment.getApplication()
        com.abrah.nightmare.embedded.NightmareLocales(app).save(android.os.LocaleList.getEmptyLocaleList())
        store = GenerationLogStore.get(app)
        store.begin("canvas", "{\"width\":2048,\"height\":2048,\"steps\":10,\"seed\":4242,\"prompt\":\"星空与山峦\"}",
            "Anima Turbo BF16 · 最高 2048 × 2048 · 可变 · 7.20 GiB", "HONOR · Android 16 · arm64-v8a")
        store.recordState(RunLogState(lines = listOf(RunLine("采样器", "开始加载 Anima 模型"),
            RunLine("采样器", "DSP connection failed", true)), totalMs = 1234))
        store.append("后端", "backend launch --token secret-ui-test --width 2048")
        store.end("失败", "DSP connection failed")
        store.sessions()
        preparedSession = store.activeId
        Unit
    }

    @org.junit.After fun clearModuleLocale() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        com.abrah.nightmare.embedded.NightmareLocales(app).save(android.os.LocaleList.getEmptyLocaleList())
        Unit
    }

    private fun open(dark: Boolean = false, scale: Float = 1f) {
        val appearance = Intent().putExtra("kiyori.appearance.dark", dark).putExtra("kiyori.appearance.scale", scale)
        rule.setContent { KiyoriImageGenerationChrome.Theme(appearance) {
            Box(Modifier.fillMaxSize()) {
                CanvasScreen(state = CanvasState(Workflow(Graph(emptyList()), emptyMap()), framePending = false),
                    types = emptyMap(), status = emptyMap(), busy = false, image = null,
                    onGesture = {}, onRun = {}, onBack = {},
                    modelLabel = "不应在日志页显示的模型", logContent = { GenerationLogScreen(store) })
            }
        } }
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("复制全部").fetchSemanticsNodes().isNotEmpty() &&
            rule.onAllNodesWithText("开始 ·", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("正在读取…").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun physicalTouchCanSwitchTabsInsideWorkbenchOverlay() {
        open()
        rule.onNodeWithText("完整日志").performTouchInput { click() }
        rule.onNodeWithText("完整日志").assertIsSelected()
        rule.onNodeWithText("不应在日志页显示的模型").assertDoesNotExist()
        rule.onNodeWithContentDescription("设备信息").assertDoesNotExist()
    }

    private fun capture(name: String, dialog: Boolean = false) {
        val node = if (dialog) rule.onNode(isDialog()) else rule.onAllNodes(isRoot()).onLast()
        val bitmap = node.captureToImage().asAndroidBitmap()
        val file = File("build/outputs/ui-design/image-generation/logs-$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun copiesCompleteUnfilteredTaskAndOffersReadableAndStructuredExports() {
        open()
        rule.onNodeWithContentDescription("搜索日志").performTextInput("不匹配")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("没有匹配的日志").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("复制全部").performTouchInput { click() }
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        rule.waitUntil(10_000) { clipboard.primaryClip?.getItemAt(0)?.text?.contains("4242") == true }
        val text = clipboard.primaryClip!!.getItemAt(0).text.toString()
        assertTrue(text.contains("--width 2048"))
        assertFalse(text.contains("secret-ui-test"))
        rule.onNodeWithContentDescription("导出分享").performTouchInput { click() }
        rule.onNodeWithText("保存 Markdown (.md)").assertIsDisplayed()
        rule.onNodeWithText("保存 JSONL (.jsonl)").assertIsDisplayed()
        rule.onNodeWithText("分享 Markdown 文件").assertIsDisplayed()
        rule.onNodeWithText("分享 JSONL 文件").assertIsDisplayed()
        capture("export-light", dialog = true)
    }

    @Test fun darkTimelineKeepsActionsReachable() {
        open(dark = true)
        rule.onNodeWithContentDescription("导出分享").assertIsDisplayed()
        rule.onNodeWithText("完整日志").performTouchInput { click() }
        rule.onNodeWithContentDescription("搜索日志").performTouchInput { click() }
        rule.onNodeWithContentDescription("搜索日志").assertIsFocused()
        rule.onNodeWithContentDescription("搜索日志").performTextInput("DSP")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("2 条匹配记录").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("搜索日志").performImeAction()
        rule.onNodeWithContentDescription("搜索日志").assertIsNotFocused()
        capture("dark-search")
    }

    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w320dp-h800dp-mdpi")
    fun narrowLargeTextKeepsBothPrimaryActionsAndTabsVisible() {
        open(scale = 1.5f)
        rule.onNodeWithContentDescription("复制全部").assertIsDisplayed()
        rule.onNodeWithContentDescription("导出分享").assertIsDisplayed()
        rule.onNodeWithText("参数与环境").assertIsDisplayed()
        capture("narrow-large")
    }

    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w800dp-h360dp-mdpi")
    fun landscapeKeepsReadableListBelowCompactControls() {
        open()
        rule.onNodeWithText("开始加载 Anima 模型").assertIsDisplayed()
        rule.onNodeWithContentDescription("搜索日志").assertHeightIsAtLeast(48.dp)
        capture("landscape")
    }

    @Test fun earlierPagesAndLiveUpdatesKeepTheReaderInControl() {
        runBlocking { repeat(240) { store.append("节点", "分页事件 $it") }; store.sessions() }
        open()
        rule.onNodeWithText("加载更早记录", substring = true).performTouchInput { click() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("加载更早记录", substring = true).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("generation-log-list").performScrollToNode(hasText("分页事件 0"))
        rule.onNodeWithText("分页事件 0").assertIsDisplayed()
        runBlocking { store.append("节点", "实时追加事件"); store.sessions() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("246 条记录").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("分页事件 0").assertIsDisplayed()
        rule.onNodeWithContentDescription("到最新").performTouchInput { click() }
        rule.onNodeWithText("实时追加事件").assertIsDisplayed()
    }

    @Test fun physicalScrollAndLatestWorkAndFiltersCanBeCleared() {
        runBlocking {
            repeat(80) { store.append("节点", "列表事件 $it") }
            store.sessions()
        }
        open()
        val list = rule.onNodeWithTag("generation-log-list")
        list.performTouchInput { swipeUp() }
        rule.onNodeWithText("开始加载 Anima 模型").assertIsNotDisplayed()
        rule.onNodeWithContentDescription("到最新").performTouchInput { click() }
        rule.onNodeWithText("列表事件 79").assertIsDisplayed()
        rule.onNodeWithContentDescription("仅错误").performTouchInput { click() }
        rule.onNodeWithContentDescription("仅错误").assertIsOn()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("2 条匹配记录").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("搜索日志").performTextInput("不存在的日志")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("没有匹配的日志").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("清除筛选").performTouchInput { click() }
        rule.onNodeWithContentDescription("仅错误").assertIsOff()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("开始加载 Anima 模型").fetchSemanticsNodes().isNotEmpty() }
        capture("timeline-light")
    }

    @Test fun longEntryExpandsAndCopiesFullTextWithDiagnosticContext() {
        val detail = (1..30).joinToString("\n") { "参数第 $it 行" }
        runBlocking { store.append("参数", detail, "长参数节点"); store.sessions() }
        open()
        rule.onNodeWithText("参数与环境").performTouchInput { click() }
        rule.onNodeWithContentDescription("搜索日志").performTextInput("长参数节点")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("展开全文", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("复制此条日志").performTouchInput { click() }
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        rule.waitUntil(10_000) { clipboard.primaryClip?.getItemAt(0)?.text?.contains("参数第 30 行") == true }
        assertTrue(clipboard.primaryClip!!.getItemAt(0).text.contains("长参数节点"))
        rule.onNodeWithText("展开全文", substring = true).performTouchInput { click() }
        rule.onNodeWithTag("generation-log-list").performScrollToNode(hasText("收起"))
        capture("long-before-collapse")
        rule.onNodeWithText("收起").performTouchInput { click() }
        capture("long-after-collapse")
        rule.onNodeWithText("展开全文", substring = true).assertIsDisplayed()
    }

    @Test fun sessionPickerUsesTouchAndChangesTheCopiedTask() {
        runBlocking { store.begin("第二次运行", "{}", "另一个模型", "设备环境"); store.sessions() }
        open()
        rule.onNodeWithContentDescription("选择运行记录").performTouchInput { click() }
        rule.onNodeWithText("选择运行记录").assertIsDisplayed()
        val partialHeight = rule.onNodeWithTag("generation-log-sessions").fetchSemanticsNode().boundsInRoot.height
        rule.onNodeWithContentDescription("展开 / 收起").performTouchInput {
            swipe(center, center.copy(y = center.y - 400f), 300)
        }
        rule.waitForIdle()
        assertTrue(rule.onNodeWithTag("generation-log-sessions").fetchSemanticsNode().boundsInRoot.height > partialHeight + 150f)
        capture("sessions-expanded", dialog = true)
        rule.onNodeWithTag("generation-log-sessions").performScrollToNode(hasTestTag("generation-log-session-$preparedSession"))
        rule.onNodeWithTag("generation-log-session-$preparedSession").performTouchInput { click() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("选择运行记录").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithContentDescription("复制全部").performTouchInput { click() }
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        rule.waitUntil(10_000) { clipboard.primaryClip?.getItemAt(0)?.text?.contains("4242") == true }
        assertFalse(clipboard.primaryClip!!.getItemAt(0).text.contains("另一个模型"))
    }

    @Test fun pickerDeletesAnArchiveAndClearKeepsTheRunningTask() {
        runBlocking { store.begin("正在运行的任务", "{}", "当前模型", "设备"); store.sessions() }
        val running = store.activeId
        open()
        rule.onNodeWithContentDescription("选择运行记录").performTouchInput { click() }
        rule.onNodeWithTag("generation-log-sessions").performScrollToNode(hasContentDescription("删除记录 ${preparedSession.take(8)}"))
        rule.onNodeWithContentDescription("删除记录 ${preparedSession.take(8)}").performClick()
        rule.onNodeWithText("删除这条运行记录？").assertIsDisplayed()
        rule.onNodeWithText("删除", useUnmergedTree = true).performClick()
        rule.waitUntil(10_000) { runBlocking { store.sessions().none { it.id == preparedSession } } }
        rule.onNodeWithText("清空记录").performClick()
        rule.onNodeWithText("清空运行记录？").assertIsDisplayed()
        rule.onNodeWithText("清空", useUnmergedTree = true).performClick()
        rule.waitUntil(10_000) { runBlocking { store.sessions().map { it.id } == listOf(running) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("1 条 ·", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("删除记录 ${running.take(8)}").assertIsNotEnabled()
        capture("sessions-running", dialog = true)
        runBlocking { store.end("完成", null); store.sessions() }
    }

    @Test fun summaryExplainsTimingAndMissingMemoryEvidence() {
        runBlocking {
            store.append("后端", "sampling completed, taking 96.14s")
            store.append("后端", "[WARNING] optional capability unavailable")
            store.sessions()
        }
        open()
        rule.onNodeWithText("参数与环境").performClick()
        // 切换视图会在 IO 队列读取记录；等待实际摘要出现，不能依赖点击后的即时重组。
        rule.waitUntil(10_000) { rule.onAllNodesWithText("运行摘要").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("运行摘要").performClick()
        rule.onNodeWithTag("generation-log-list").performScrollToNode(hasText("96.14 秒"))
        rule.onNodeWithText("96.14 秒").assertIsDisplayed()
        rule.onNodeWithTag("generation-log-list").performScrollToNode(hasText("此记录无采样，无法判断物理内存峰值与降频"))
        rule.onNodeWithText("此记录无采样，无法判断物理内存峰值与降频").assertIsDisplayed()
        capture("summary")
    }
}
