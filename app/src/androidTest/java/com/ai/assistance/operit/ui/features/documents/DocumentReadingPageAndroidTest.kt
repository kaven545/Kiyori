package com.ai.assistance.operit.ui.features.documents

import android.content.ContextWrapper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 需要真实图形管线：验证动画结束后的列表位置，而不是只验证页边界缓存。 */
@RunWith(AndroidJUnit4::class)
class DocumentReadingPageAndroidTest {
    @get:Rule val rule = createComposeRule()

    @Test fun repeatedForwardBackwardTurnsAndMenuTogglesKeepExactPageAnchors() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "reader-page-test-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) { override fun getNoBackupFilesDir() = root }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val workspace = DocumentWorkspace(context, scope = scope)
        val sections = (0..3).map { chapter -> DocumentSection("第 ${chapter + 1} 章",
            (0..100).joinToString("\n") { "第 $it 段：风吹过树林，书页轻轻翻动，检查往返后的每一行文字。" }) }
        val document = WorkspaceDocument("page-test", "test.txt", "test", null, DocumentKind.TEXT,
            File(root, "test.txt"), DocumentContent(sections, readOnlyText = true))
        lateinit var scroll: LazyListState
        var chrome by mutableStateOf(false)
        try {
            rule.runOnIdle { workspace.prepareSettings() }
            rule.waitUntil(10_000) { workspace.settingsReady }
            rule.setContent {
                MaterialTheme {
                    scroll = rememberLazyListState()
                    DocumentViewerScaffold(chrome, topBar = { Spacer(Modifier.height(56.dp)) },
                        bottomBar = { Spacer(Modifier.height(128.dp)) }, hideStatusBar = true, hideNavigationBar = true) { _, _ ->
                        DocumentReadingCanvas(workspace, document, sections, 0, scroll, DocumentSearch(""), false,
                            null, null, workspace.editorPreferences.novel.colors(), {}, { _, _ -> }, { chrome = !chrome }, {},
                            null, 0, PaddingValues(0.dp), modifier = Modifier.testTag("reader"))
                    }
                }
            }
            fun position() = DocumentReadingPageAnchor(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
            for (mode in listOf(0, 1, 2, 4)) {
                rule.runOnIdle { workspace.updateEditorPreferences(workspace.editorPreferences.copy(
                    novel = workspace.editorPreferences.novel.copy(pageAnimation = mode))) }
                rule.waitForIdle()
                val initial = rule.runOnIdle { position() }
                fun swipe(forward: Boolean) {
                    rule.onNodeWithTag("reader").performTouchInput {
                        val left = Offset(width * .15f, height * .5f)
                        val right = Offset(width * .85f, height * .5f)
                        swipe(if (forward) right else left, if (forward) left else right, 400)
                    }
                    rule.waitForIdle()
                }
                swipe(true)
                val next = rule.runOnIdle { position() }
                assertNotEquals("mode=$mode must advance", initial, next)
                repeat(5) {
                    swipe(false)
                    rule.runOnIdle { assertEquals("mode=$mode previous", initial, position()); chrome = !chrome }
                    rule.waitForIdle()
                    rule.runOnIdle { assertEquals(initial, position()) }
                    swipe(true)
                    rule.runOnIdle { assertEquals("mode=$mode next", next, position()) }
                }
            }
        } finally { rule.runOnIdle { scope.cancel() }; root.deleteRecursively() }
    }
}
