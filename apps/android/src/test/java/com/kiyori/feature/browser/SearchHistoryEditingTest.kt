package com.kiyori.feature.browser

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionSearchRecord
import com.kiyori.capability.browser.presentation.KiyoriBrowserSearchSource
import com.kiyori.feature.toolbox.music.MusicSearchHistoryEditor
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.browser.browser.WebSessionIncognitoAvailability
import com.kiyori.runtime.browser.browser.WebSessionProfile
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import com.kiyori.ui.components.KiyoriRenderedLayout
import com.kiyori.ui.components.renderKiyoriLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchHistoryEditingTest {
    // 同毫秒的两条记录共用时间 ID，选择第一条不应影响第二条。
    private val first = WebSessionSearchRecord(10L, "First", "first", 10L)
    private val second = WebSessionSearchRecord(10L, "Second", "second", 10L)

    private fun KiyoriRenderedLayout.find(label: String) = nodes().firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
    }

    private fun KiyoriRenderedLayout.press(label: String) {
        val target = requireNotNull(find(label)) { "Missing: $label" }.boundsInRoot
        val action = nodes().filter { it.config.contains(SemanticsActions.OnClick) &&
            !it.config.contains(SemanticsProperties.Disabled) && it.boundsInRoot.contains(target.center) }
            .minByOrNull { it.boundsInRoot.width * it.boundsInRoot.height }
        val bounds = requireNotNull(action) { "Unreachable: $label" }.boundsInRoot
        assertTrue("$label: $bounds", bounds.width >= 48f && bounds.height >= 48f)
        tap(bounds.center.x, bounds.center.y)
    }

    private fun KiyoriRenderedLayout.back() {
        (view.context as ComponentActivity).onBackPressedDispatcher.onBackPressed()
        settle()
    }

    @Composable
    private fun Browser(
        records: List<WebSessionSearchRecord>,
        draft: String = "",
        onChange: (String) -> Unit = {},
        onDelete: suspend (Set<WebSessionSearchRecord>) -> Unit,
    ) {
        WebSessionBrowserSearchScreen(
            currentUrl = "", currentTitle = "", searchEngine = WebSessionSearchEngine.DEFAULT,
            searchHistory = records, draft = draft, isEnginePanelVisible = false,
            onDraftChange = onChange, onEnginePanelVisibleChange = {}, onBack = { fail("Left search") },
            systemBackEnabled = true, onSubmit = {}, onSelectEngine = {},
            onOpenSearchRecord = { fail("Opened a search while editing") },
            onDeleteSearchRecords = onDelete, onClearSearchHistory = { fail("Unexpected clear all") },
            onCopyCurrentUrl = {}, onOpenCurrentUrl = {}, onEditCurrentUrl = {},
            selectedProfile = WebSessionProfile.NORMAL, incognitoAvailability = WebSessionIncognitoAvailability.AVAILABLE,
            onToggleProfile = {}, profileFeedback = null,
        )
    }

    @Test fun concurrentHistoryAppendAndReplacementSurviveDeletionOfTheOldSnapshot() = runBlocking {
        withTimeout(10_000L) {
            val store = WebSessionHistoryStore.getInstance(org.robolectric.RuntimeEnvironment.getApplication())
            suspend fun add(term: String, url: String) = store.addSearchHistory(term, url,
                WebSessionSearchEngine.DEFAULT.id, KiyoriBrowserSearchSource.BROWSER_HOME)
            add("First", "one")
            add("Second", "two")
            val selected = store.searchHistoryFlow.first().toSet()
            assertEquals(2, selected.size)
            add("Third", "three")
            add("Second", "replacement")
            store.deleteSearchHistory(selected)
            assertEquals(listOf("replacement", "three"), store.searchHistoryFlow.first().map { it.targetUrl })
            store.clearSearchHistory()
            assertTrue(store.searchHistoryFlow.first().isEmpty())
        }
    }

    @Test fun browserEditorKeepsFocusNameAndSeparateClearActionAtLargeFontInRtl() {
        var query by mutableStateOf("abc")
        renderKiyoriLayout(280, font = 2f, height = 480) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Browser(emptyList(), query, { query = it }) { fail() }
            }
        }.use { page ->
            val name = page.view.resources.getString(R.string.web_session_search_placeholder)
            fun field() = page.nodes().single { it.config.contains(SemanticsActions.SetText) }
            assertEquals(listOf(name), field().config[SemanticsProperties.ContentDescription])
            assertTrue(field().boundsInRoot.width >= 48f)
            page.capture("history-browser-editor-rtl")
            page.press(page.view.resources.getString(R.string.web_session_clear_search))
            assertEquals("", query)
            assertEquals(listOf(name), field().config[SemanticsProperties.ContentDescription])
        }
    }

    @Test fun narrowTranslatedHeaderKeepsDistinctSelectionAndActionLabels() {
        for ((locale, width) in listOf("zh-rCN" to 240, "zh-rCN" to 280, "es" to 280, "pt-rBR" to 280)) {
            val events = mutableListOf<Set<WebSessionSearchRecord>>()
            renderKiyoriLayout(width, font = 2f, height = 700, locale = locale) {
                Browser(listOf(first, second)) { events += it }
            }.use { page ->
                val strings = page.view.resources
                val title = strings.getString(R.string.web_session_search_history)
                if (locale == "zh-rCN") assertEquals("搜索历史", title)
                if (locale == "es") assertEquals("Historial de búsquedas", title)
                if (locale == "pt-rBR") assertEquals("Limpar", strings.getString(R.string.clear_action))
                page.press(strings.getString(R.string.web_session_edit_search_history))
                assertNotNull(page.find(strings.getString(R.string.web_session_search_history_edit_hint)))
                page.capture("history-edit-$locale-$width")
                val actions = page.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                actions.forEach { action ->
                    val bounds = action.boundsInRoot
                    assertTrue("$locale button: $bounds", bounds.width >= 48f && bounds.height >= 48f)
                    assertFalse(actions.any { it != action && it.boundsInRoot.overlaps(bounds) })
                }
                val deletes = actions.filter { it.config.getOrNull(SemanticsActions.OnClick)?.label ==
                    strings.getString(R.string.web_session_delete_search_history_item) }
                assertEquals(2, deletes.size)
                val firstPosition = requireNotNull(page.find("First")).boundsInRoot
                page.press("Second")
                assertEquals("Hint height changed in $locale", firstPosition, page.find("First")?.boundsInRoot)
                assertNotNull(page.find(strings.getString(R.string.web_session_search_pending_delete, 1)))
                page.capture("history-selected-$locale-$width")
                page.press(strings.getString(R.string.done))
                assertEquals(listOf(setOf(second)), events)
            }
        }
    }

    @Test fun browserStagesUntilDoneAndBackRestoresEveryTag() {
        val commits = mutableListOf<Set<WebSessionSearchRecord>>()
        var history by mutableStateOf(listOf(first, second))
        renderKiyoriLayout(280, font = 2f, height = 640) {
            Browser(history) { commits += it }
        }.use { page ->
            val edit = page.view.resources.getString(R.string.web_session_edit_search_history)
            page.press(edit)
            page.capture("history-browser-large")
            page.press("First")
            assertNull(page.find("First"))
            assertNotNull(page.find("Second"))
            assertNotNull(page.find(page.view.resources.getString(R.string.web_session_search_pending_delete, 1)))
            assertTrue(commits.isEmpty())
            page.back()
            assertNotNull(page.find("First"))
            assertTrue(commits.isEmpty())
            page.press(edit)
            page.press("First")
            page.press("Second")
            history = listOf(first, second.copy(createdAt = 11L))
            page.settle()
            page.press(page.view.resources.getString(R.string.done))
            assertEquals(listOf(setOf(first)), commits)
        }
    }

    @Test fun failedWriteKeepsSelectionAndAllowsOneExplicitRetry() {
        var attempts = 0
        val finish = CompletableDeferred<Unit>()
        renderKiyoriLayout(360, dark = true, height = 520) {
            Browser(listOf(first, second)) {
                attempts++
                assertEquals(setOf(first, second), it)
                if (attempts == 1) error("private query")
                finish.await()
            }
        }.use { page ->
            val done = page.view.resources.getString(R.string.done)
            page.press(page.view.resources.getString(R.string.web_session_edit_search_history))
            page.press("First")
            page.press("Second")
            page.press(done)
            assertEquals(1, attempts)
            assertNotNull(page.find(page.view.resources.getString(R.string.kiyori_settings_operation_failed)))
            page.capture("history-save-failure")
            assertNull(page.find("private query"))
            assertNull(page.find("First"))
            page.press(done)
            assertEquals(2, attempts)
            assertNull(page.find(done))
            page.back()
            finish.complete(Unit)
            page.settle()
            assertNotNull(page.find(page.view.resources.getString(R.string.web_session_edit_search_history)))
            assertEquals(2, attempts)
        }
    }

    @Test fun musicCancelsLocallyAndOnlyCommitsTheFinalSelection() {
        val commits = mutableListOf<Set<String>>()
        renderKiyoriLayout(280, font = 2f, dark = true, height = 520) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                MusicSearchHistoryEditor(
                    searches = listOf("First", "Second"), incognito = false, active = true, canEdit = true,
                    onIncognitoChange = {}, onSearch = { fail("Opened a song while editing") },
                    onRemove = { commits += it }, onClear = { fail("Cleared saved history") },
                )
            }
        }.use { page ->
            val edit = page.view.resources.getString(R.string.web_session_edit_search_history)
            page.press(edit)
            page.capture("history-music-large")
            page.press("First")
            assertNull(page.find("First"))
            assertTrue(commits.isEmpty())
            page.back()
            assertNotNull(page.find("First"))
            page.press(edit)
            page.press("Second")
            assertTrue(commits.isEmpty())
            page.press(page.view.resources.getString(R.string.done))
            assertEquals(listOf(setOf("Second")), commits)
        }
    }
}
