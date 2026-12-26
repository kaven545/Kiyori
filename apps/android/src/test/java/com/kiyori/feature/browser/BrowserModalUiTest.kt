package com.kiyori.feature.browser

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import com.kiyori.design.theme.softwareCanvasAppearance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkCollection
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkFolder
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionPageSourceState
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.runtime.browser.browser.BookmarkReadState
import com.kiyori.runtime.browser.browser.BrowserDiagnosticRetention
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowserModalUiTest {
    @get:Rule val compose = createComposeRule()
    private data class Layout(val width: Int, val height: Int, val font: Float, val dark: Boolean = false)
    private inner class Fixture(val width: Int, val height: Int, val font: Float, val dark: Boolean) : AutoCloseable {
        init {
            // 同时更新窗口 Resources，避免 Dialog 自动 traversal 又回到 Robolectric 默认470dp高度。
            org.robolectric.RuntimeEnvironment.setQualifiers("zh-rCN-w${width}dp-h${height}dp-mdpi")
        }
        private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        init {
            // Dialog 会按自己窗口的 Resources 重建 Density，不能只覆盖父 CompositionLocal。
            val resources = activity.get().resources
            resources.updateConfiguration(android.content.res.Configuration(resources.configuration).apply { fontScale = font }, resources.displayMetrics)
        }
        private val view = ComposeView(activity.get())
        // 同一场景窗口尺寸固定，逐帧复用位图，绘制主窗和弹层前各自清空。
        private val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        private val canvas = android.graphics.Canvas(bitmap)
        private fun draw(target: View) {
            bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
            target.draw(canvas)
        }
        private val root: View get() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView ?: view
        fun mount(content: @Composable () -> Unit) {
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, font), softwareCanvasAppearance(dark)) {
                    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                        KiyoriBrowserTheme { Surface(Modifier.fillMaxSize()) { content() } }
                    }
                }
            }
            activity.get().setContentView(view)
            activity.visible()
            repeat(8) { frame() }
        }
        fun frame() {
            Snapshot.sendApplyNotifications()
            // 独立 Dialog 有自己的 Recomposer；由正式测试时钟推进其帧，避免手工 idle 的竞态。
            compose.mainClock.advanceTimeBy(100)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            listOf(view, root).distinct().forEach { target ->
                target.forceLayout()
                (target as? ViewGroup)?.getChildAt(0)?.forceLayout()
                target.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                target.layout(0, 0, width, height)
                draw(target)
            }
            compose.waitForIdle()
        }
        fun nodes(): List<SemanticsNode> {
            val result = mutableListOf<SemanticsNode>()
            fun collect(node: SemanticsNode) { result += node; node.children.forEach(::collect) }
            fun visit(target: View) {
                if (target is ViewRootForTest) collect(target.semanticsOwner.unmergedRootSemanticsNode)
                else if (target is ViewGroup) for (index in 0 until target.childCount) visit(target.getChildAt(index))
            }
            visit(root)
            return result
        }
        fun text(value: String) = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == value } == true }
            ?: error("Missing '$value': " + nodes().joinToString { it.config.toString() })
        fun click(node: SemanticsNode) {
            assertTrue(generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }.first().invoke())
            repeat(4) { frame() }
        }
        fun screenshot(name: String) {
            draw(root)
            val output = File("build/outputs/browser-menu-qa/$name-$width-$height-$font-$dark.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        }
        override fun close() {
            try {
                view.disposeComposition()
                activity.pause().stop().destroy()
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test fun `source window exposes initial top and functional scroll handle in light dark and short layouts`() {
        for ((width, height, font, dark) in listOf(
            Layout(360, 640, 1f), Layout(360, 640, 1f, true),
            Layout(280, 640, 2f), Layout(640, 280, 1f),
        )) {
            Fixture(width, height, font, dark).use { fixture ->
                val content = (1..500).joinToString("\n") { "<p>网页源码 $it</p>" }
                fixture.mount {
                    WebSessionPageSourceEditor(
                        state = WebSessionPageSourceState(sessionId = "fixture", documentToken = "fixture", pageTitle = "测试网页", pageUrl = "https://example.test", baselineContent = content, content = content),
                        onRequestBack = {}, onOpenAiDialogue = {}, onBufferChanged = {}, onCopy = {}, onReload = {}, onApply = {},
                        onKeepAndClose = {}, onDiscardAndClose = {}, onDismissExitPrompt = {},
                    )
                }
                fixture.screenshot("source")
                fun handle() = fixture.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("源码右侧快速滚动") == true }
                    ?: error("Missing source handle at $width x $height / $font: " + fixture.nodes().joinToString { it.config.toString() })
                assertEquals(0f, handle().config[SemanticsProperties.ProgressBarRangeInfo].current, .001f)
                assertTrue(handle().boundsInRoot.height > 0)
                fixture.screenshot("source")
                assertTrue(requireNotNull(handle().config.getOrNull(SemanticsActions.SetProgress)?.action)(1f))
                repeat(4) { fixture.frame() }
                assertEquals(1f, handle().config[SemanticsProperties.ProgressBarRangeInfo].current, .001f)
                if (height >= 640) {
                    fixture.click(fixture.nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("查找") == true })
                    assertEquals(1, fixture.nodes().count { it.config.getOrNull(SemanticsProperties.EditableText) != null })
                    fixture.click(fixture.nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("替换") == true })
                    val fields = fixture.nodes().filter { it.config.getOrNull(SemanticsProperties.EditableText) != null }
                    assertEquals(2, fields.size)
                    fields.forEach { assertTrue("Search field squeezed at $width / $font", it.boundsInRoot.width >= 40f) }
                    fixture.screenshot("source-search")
                }
            }
        }
    }

    @Test fun `bookmark form validates URL and saves only after correction`() {
        Fixture(360, 640, 1f, false).use { fixture ->
            var saved: WebSessionBookmarkDraft? = null
            fixture.mount {
                WebSessionBookmarkEditorDialog("加书签", WebSessionBrowserMenuTone.ADD_BOOKMARK,
                    WebSessionBookmarkDraft("", "", "", null), emptyList(), {}, { saved = it })
            }
            fun disabled() = generateSequence(fixture.text("保存")) { it.parent }.any { it.config.contains(SemanticsProperties.Disabled) }
            assertTrue(disabled())
            val setText = generateSequence(fixture.text("网址")) { it.parent }
                .mapNotNull { it.config.getOrNull(SemanticsActions.SetText)?.action }.first()
            assertTrue(setText(AnnotatedString("javascript:alert(1)")))
            repeat(4) { fixture.frame() }
            assertTrue(disabled())
            assertNotNull(fixture.text("请输入有效的 HTTP 或 HTTPS 网址"))
            assertTrue(setText(AnnotatedString("https://example.test/page")))
            repeat(4) { fixture.frame() }
            assertFalse(disabled())
            fixture.screenshot("add-bookmark")
            fixture.click(fixture.text("保存"))
            assertEquals("https://example.test/page", saved?.url)
        }
    }

    @Test fun `duplicate folder labels keep distinct selection identities`() {
        Fixture(280, 320, 2f, false).use { fixture ->
            var selected = -1
            fixture.mount { WebSessionBookmarkOptionsDialog("移动书签", listOf("同名文件夹", "同名文件夹"), {}, { selected = it }) }
            val options = fixture.nodes().filter { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "同名文件夹" } == true }
            assertEquals(2, options.size)
            fixture.click(options[1])
            assertEquals(1, selected)
            fixture.screenshot("folder-options")
        }
    }

    @Test fun `bookmark confirmation stays reachable in short and large text windows`() {
        for (layout in listOf(Layout(280, 420, 2f), Layout(640, 280, 1f))) {
            Fixture(layout.width, layout.height, layout.font, false).use { fixture ->
                fixture.mount {
                    WebSessionBookmarkEditorDialog("加书签", WebSessionBrowserMenuTone.ADD_BOOKMARK,
                        WebSessionBookmarkDraft("示例网站", "https://example.test", "", null), emptyList(), {}, {})
                }
                compose.onNodeWithText("保存").assertIsDisplayed()
                val save = fixture.text("保存")
                assertTrue(save.boundsInRoot.bottom <= layout.height)
                fixture.screenshot("add-bookmark-compact")
            }
        }
    }

    @Test fun `bookmark editor keeps the draft until persistence succeeds`() {
        val firstWrite = CompletableDeferred<Unit>()
        val submitted = mutableListOf<WebSessionBookmarkDraft>()
        val draft = WebSessionBookmarkDraft("待保存", "https://example.test", "", null)
        var dismissals = 0
        Fixture(360, 640, 1f, false).use { fixture ->
            fixture.mount {
                WebSessionBookmarkEditorDialog(
                    title = "加书签",
                    tone = WebSessionBrowserMenuTone.ADD_BOOKMARK,
                    initialDraft = draft,
                    folderOptions = emptyList(),
                    onDismiss = { dismissals++ },
                    onConfirm = {
                        submitted += it
                        if (submitted.size == 1) firstWrite.await()
                    },
                )
            }
            fixture.click(fixture.text("保存"))
            assertEquals(listOf(draft), submitted)
            assertEquals(0, dismissals)
            assertTrue(generateSequence(fixture.text("取消")) { it.parent }.any {
                it.config.getOrNull(SemanticsProperties.Disabled) != null
            })
            firstWrite.completeExceptionally(java.io.IOException("offline test failure"))
            repeat(4) { fixture.frame() }
            assertEquals(0, dismissals)
            fixture.text("操作失败，请重试。")
            fixture.click(fixture.text("保存"))
            assertEquals(listOf(draft, draft), submitted)
            assertEquals(1, dismissals)
        }
    }

    @Test fun `bookmark text import preserves multiline draft on failure and waits for success`() {
        val firstWrite = CompletableDeferred<Unit>()
        val submitted = mutableListOf<String>()
        val draft = "{\n  \"bookmarks\": []\n}"
        var dismissals = 0
        Fixture(280, 420, 2f, false).use { fixture ->
            fixture.mount {
                WebSessionBookmarkTextDialog(
                    title = "书签导入",
                    initialValue = draft,
                    confirmText = "导入",
                    multiline = true,
                    onDismiss = { dismissals++ },
                    onConfirm = {
                        submitted += it
                        if (submitted.size == 1) firstWrite.await()
                        null
                    },
                )
            }
            fixture.click(fixture.text("导入"))
            assertEquals(listOf(draft), submitted)
            assertEquals(0, dismissals)
            assertTrue(generateSequence(fixture.text("取消")) { it.parent }.any {
                it.config.getOrNull(SemanticsProperties.Disabled) != null
            })
            firstWrite.completeExceptionally(java.io.IOException("offline test failure"))
            repeat(4) { fixture.frame() }
            assertEquals(0, dismissals)
            fixture.text("操作失败，请重试。")
            fixture.click(fixture.text("导入"))
            assertEquals(listOf(draft, draft), submitted)
            assertEquals(1, dismissals)
        }
    }

    @Test fun `missing destination cannot silently save a draft at root`() {
        Fixture(360, 640, 1f, false).use { fixture ->
            val options = androidx.compose.runtime.mutableStateOf(listOf(WebSessionBookmarkFolderOption(17L, "工作", 0)))
            val draft = WebSessionBookmarkDraft("示例", "https://example.test/", "", 17L)
            fixture.mount {
                WebSessionBookmarkEditorDialog(
                    "编辑书签", WebSessionBrowserMenuTone.BOOKMARKS, draft, options.value, {}, {},
                )
            }
            options.value = emptyList()
            repeat(4) { fixture.frame() }
            fixture.text("原文件夹已不存在，请重新选择")
            assertTrue(generateSequence(fixture.text("保存")) { it.parent }.any {
                it.config.contains(SemanticsProperties.Disabled)
            })
        }
    }

    @Test fun `typed destination survives a folder list refresh`() {
        Fixture(360, 640, 1f, false).use { fixture ->
            val options = androidx.compose.runtime.mutableStateOf(emptyList<WebSessionBookmarkFolderOption>())
            var submitted: WebSessionBookmarkDraft? = null
            val draft = WebSessionBookmarkDraft("示例", "https://example.test/", "", null)
            fixture.mount {
                WebSessionBookmarkEditorDialog(
                    "编辑书签", WebSessionBrowserMenuTone.BOOKMARKS, draft, options.value, {}, { submitted = it },
                )
            }
            val set = generateSequence(fixture.text("书签文件夹")) { it.parent }
                .mapNotNull { it.config.getOrNull(SemanticsActions.SetText)?.action }.first()
            assertTrue(set(AnnotatedString("我的新目录")))
            options.value = listOf(WebSessionBookmarkFolderOption(5L, "其他目录", 0))
            repeat(4) { fixture.frame() }
            fixture.click(fixture.text("保存"))
            assertEquals("我的新目录", submitted?.newFolderTitle)
            assertNull(submitted?.folderId)
        }
    }

    @Test fun `stale destructive confirmation stays visible and reports changed rows`() {
        Fixture(360, 520, 1f, true).use { fixture ->
            var dismissed = false
            val write = CompletableDeferred<Unit>()
            fixture.mount {
                WebSessionBookmarkConfirmDialog(
                    "删除文件夹", "确定移除文件夹和两条书签吗？", { dismissed = true }, { write.await() },
                )
            }
            fixture.click(fixture.text("确认删除"))
            assertFalse(dismissed)
            write.completeExceptionally(IllegalStateException("changed"))
            repeat(4) { fixture.frame() }
            fixture.text("书签已变化，请取消后重新选择")
            assertFalse(dismissed)
            fixture.click(fixture.text("取消"))
            assertTrue(dismissed)
        }
    }

    @Test fun `unreadable collection cannot be exported as an empty backup`() {
        Fixture(360, 520, 1f, false).use { fixture ->
            fixture.mount {
                WebSessionBookmarkSheet(BookmarkReadState.Unreadable, true, {}, {}, { _, _ -> })
            }
            fixture.text("无法读取书签，原数据已保留。请检查备份和存储状态。")
            assertFalse(fixture.nodes().any { it.config.contains(SemanticsActions.OnClick) })
        }
    }

    @Test fun `main drawer contents retain readable headings and controls in light dark and large text`() {
        val contents: List<Pair<String, @Composable () -> Unit>> = listOf(
            "bookmarks" to {
                WebSessionBookmarkSheet(
                    bookmarkState = BookmarkReadState.Ready(
                        WebSessionBookmarkCollection(
                            folders = listOf(WebSessionBookmarkFolder(1, "学习资料", createdAt = 1)),
                            bookmarks = emptyList(),
                        ),
                    ),
                    systemBackEnabled = true,
                    onMutation = {}, onOpenBookmark = {}, onOpenBookmarkInTab = { _, _ -> },
                )
            },
            "history" to {
                WebSessionHistorySheet(emptyList(), emptyList(), true, { true }, {}, {}, {})
            },
            "media" to { WebSessionMediaCandidateSheet(emptyList(), { true }, { true }, {}) },
            "diagnostics" to { WebSessionBrowserDiagnosticSheet(emptyList(), BrowserDiagnosticRetention(), null, {}) },
        )
        for ((name, content) in contents) for (layout in listOf(Layout(360, 520, 1f), Layout(360, 520, 1f, true), Layout(280, 640, 2f))) {
            Fixture(layout.width, layout.height, layout.font, layout.dark).use { fixture ->
                fixture.mount(content)
                assertTrue("No heading for $name", fixture.nodes().any {
                    it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.isNotBlank() } == true
                })
                val filters = fixture.nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) != null }
                if (name == "history" || name == "diagnostics") assertTrue("Missing selected state for $name", filters.any { it.config[SemanticsProperties.Selected] })
                fixture.screenshot(name)
            }
        }
    }
}
