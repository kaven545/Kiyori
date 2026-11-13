package com.kiyori.integration.imagegeneration

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.layout.Column
import com.abrah.nightmare.embedded.GenerationLogButton
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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

    @Before fun prepare() = runBlocking {
        ImageGenerationDesign.install(KiyoriImageGenerationChrome)
        store = GenerationLogStore.get(RuntimeEnvironment.getApplication())
        store.begin("canvas", "{\"width\":2048,\"height\":2048,\"steps\":10,\"seed\":4242,\"prompt\":\"星空与山峦\"}",
            "Anima Turbo BF16 · 最高 2048 × 2048 · 可变 · 7.20 GiB", "HONOR · Android 16 · arm64-v8a")
        store.recordState(RunLogState(lines = listOf(RunLine("采样器", "开始加载 Anima 模型"),
            RunLine("采样器", "DSP connection failed", true)), totalMs = 1234))
        store.append("后端", "backend launch --token secret-ui-test --width 2048")
        store.end("失败", "DSP connection failed")
        store.sessions()
        Unit
    }

    private fun open(dark: Boolean = false, scale: Float = 1f) {
        val appearance = Intent().putExtra("kiyori.appearance.dark", dark).putExtra("kiyori.appearance.scale", scale)
        rule.setContent { KiyoriImageGenerationChrome.Theme(appearance) {
            Column {
                KiyoriImageGenerationChrome.TopBar("图片生成", {}) { GenerationLogButton({}, selected = true) }
                GenerationLogScreen(store)
            }
        } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("复制全部").fetchSemanticsNodes().isNotEmpty() &&
            rule.onAllNodesWithText("开始 · canvas").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun capture(name: String) {
        val bitmap = rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        val file = File("build/outputs/ui-design/image-generation/logs-$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun copiesCompleteUnfilteredTaskAndOffersReadableAndStructuredExports() {
        open()
        rule.onNodeWithText("复制全部").performClick()
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        rule.waitUntil(10_000) { clipboard.primaryClip?.getItemAt(0)?.text?.contains("4242") == true }
        val text = clipboard.primaryClip!!.getItemAt(0).text.toString()
        assertTrue(text.contains("--width 2048"))
        assertFalse(text.contains("secret-ui-test"))
        rule.onNodeWithText("导出分享").performClick()
        rule.onNodeWithText("保存 Markdown (.md)").assertIsDisplayed()
        rule.onNodeWithText("保存 JSONL (.jsonl)").assertIsDisplayed()
        rule.onNodeWithText("分享 Markdown 文件").assertIsDisplayed()
        capture("export-light")
    }

    @Test fun darkTimelineKeepsActionsReachable() {
        open(dark = true)
        rule.onNodeWithText("导出分享").assertIsDisplayed()
        rule.onNodeWithText("完整日志").performClick()
        rule.onNodeWithText("搜索日志").performTextInput("DSP")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("2 条匹配记录").fetchSemanticsNodes().isNotEmpty() }
        capture("dark-search")
    }

    @Test
    @Config(sdk = [35], qualifiers = "zh-rCN-w320dp-h800dp-mdpi")
    fun narrowLargeTextKeepsBothPrimaryActionsAndTabsVisible() {
        open(scale = 1.5f)
        rule.onNodeWithText("复制全部").assertIsDisplayed()
        rule.onNodeWithText("导出分享").assertIsDisplayed()
        rule.onNodeWithText("参数与环境").assertIsDisplayed()
        capture("narrow-large")
    }
}
