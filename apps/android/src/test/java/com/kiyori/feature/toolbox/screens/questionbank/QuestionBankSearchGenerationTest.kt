package com.kiyori.feature.toolbox.screens.questionbank

import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace.SearchInput
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace.SearchRequests
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuestionBankSearchGenerationTest {
    private fun result(id: String) = QuestionItem(
        questionId = id, occurrenceId = 1L, versionId = id,
        canonicalType = "choice", rawType = "choice", typeLabel = "单选", typeOrder = 1,
        questionYear = null, sourceCode = "", stem = id, options = emptyList(),
        answer = null, normalizedAnswer = null, point = null, explanation = null,
    )

    @Test fun oldSuccessOrErrorCannotReplaceTheNewerResult() = runTest {
        for (fails in listOf(false, true)) {
            val state = MutableStateFlow(QuestionBankUiState())
            val release = CompletableDeferred<Unit>()
            val calls = mutableListOf<String>()
            val searches = SearchRequests(this, state) { input ->
                calls += input.query
                if (input.query == "A") withContext(NonCancellable) {
                    release.await()
                    if (fails) error("旧失败")
                }
                listOf(result(input.query))
            }
            searches.submit("A")
            runCurrent()
            searches.submit("B")
            runCurrent()
            val accepted = state.value
            release.complete(Unit)
            runCurrent()
            assertEquals(listOf("A", "B"), calls)
            assertEquals("B", accepted.searchLastQuery)
            assertEquals(listOf(result("B")), accepted.searchResults)
            assertFalse(accepted.searchLoading)
            assertNull(accepted.bannerMessage)
            assertEquals(accepted, state.value)
        }
    }

    @Test fun repeatedImeSubmitOfSameTextKeepsSecondBusyUntilItsOwnCompletion() = runTest {
        val state = MutableStateFlow(QuestionBankUiState(searchQuery = "同词"))
        val gates = List(2) { CompletableDeferred<Unit>() }
        var count = 0
        val searches = SearchRequests(this, state) {
            val request = count++
            withContext(NonCancellable) { gates[request].await() }
            listOf(result(request.toString()))
        }
        searches.submit()
        runCurrent()
        searches.submit()
        runCurrent()
        gates[0].complete(Unit)
        runCurrent()
        val waiting = state.value
        gates[1].complete(Unit)
        runCurrent()
        assertTrue(waiting.searchLoading)
        assertTrue(waiting.searchResults.isEmpty())
        assertFalse(state.value.searchLoading)
        assertEquals(listOf(result("1")), state.value.searchResults)
    }

    @Test fun emptySubmitClearButtonAndCatalogClearRevokeLateResults() = runTest {
        for (action in listOf("empty", "button", "catalog")) {
            val initial = QuestionBankUiState(
                searchLastQuery = "曾提交", searchResults = listOf(result("曾提交")), bannerMessage = "其他提示",
            )
            val state = MutableStateFlow(initial)
            val release = CompletableDeferred<Unit>()
            val searches = SearchRequests(this, state) {
                withContext(NonCancellable) { release.await() }
                listOf(result("迟到"))
            }
            searches.submit("在途")
            runCurrent()
            when (action) {
                "empty" -> searches.submit("   ")
                "button" -> searches.edit("")
                else -> searches.invalidate(clearResults = true)
            }
            val cleared = state.value
            searches.onQuestionChanged(1L)
            release.complete(Unit)
            runCurrent()
            assertFalse(cleared.searchLoading)
            assertEquals("", cleared.searchLastQuery)
            assertTrue(cleared.searchResults.isEmpty())
            assertEquals(if (action == "catalog") "在途" else "", cleared.searchQuery)
            assertEquals("其他提示", cleared.bannerMessage)
            assertEquals(cleared, state.value)
        }
    }

    @Test fun submissionFreezesModeFieldsTypesAndQueryBeforeDispatch() = runTest {
        val fields = mutableSetOf(SearchField.ANSWER)
        val types = mutableSetOf("单选")
        val state = MutableStateFlow(QuestionBankUiState(
            searchQuery = "  术语  ", searchMode = SearchMode.HYBRID, searchFields = fields,
            displayFields = setOf(SearchField.STEM), selectedQuestionTypes = types,
            vectorStatus = VectorIndexStatus(ready = true),
        ))
        val received = mutableListOf<SearchInput>()
        val searches = SearchRequests(this, state) { input ->
            received += input
            listOf(result(input.query))
        }
        searches.submit()
        fields.clear()
        types.clear()
        state.value = state.value.copy(searchMode = SearchMode.KEYWORD, displayFields = SearchField.ALL)
        searches.edit("还在输入")
        runCurrent()
        searches.onQuestionChanged(1L)
        runCurrent()
        assertEquals(2, received.size)
        val input = received.first()
        assertEquals(input, received.last())
        assertEquals("术语", input.query)
        assertEquals(setOf(SearchField.ANSWER), input.searchFields)
        assertEquals(setOf("单选"), input.selectedQuestionTypes)
        assertTrue(input.vectorReady)
        assertFalse(input.needSolution)
        assertEquals(SearchMode.HYBRID, state.value.searchUsedMode)
        assertEquals("还在输入", state.value.searchQuery)
    }

    @Test fun changedOrDeletedOccurrenceCannotReappearWhileAnotherQueryIsPending() = runTest {
        val edited = result("旧版")
        val deleted = result("被删").copy(occurrenceId = 2L)
        val retained = result("对照").copy(occurrenceId = 3L)
        val previous = listOf(edited, deleted, retained)
        val state = MutableStateFlow(QuestionBankUiState(searchLastQuery = "A", searchResults = previous))
        val release = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val searches = SearchRequests(this, state) { input ->
            calls += input.query
            when {
                calls.size == 1 -> withContext(NonCancellable) { release.await(); previous }
                input.query == "B" -> listOf(retained)
                else -> listOf(result("新库"))
            }
        }
        searches.submit("B")
        runCurrent()
        searches.onQuestionChanged(1L)
        searches.onQuestionChanged(2L)
        assertEquals(listOf(retained), state.value.searchResults)
        assertTrue(state.value.searchLoading)
        runCurrent()
        assertEquals(listOf("B", "B"), calls)
        assertFalse(state.value.searchLoading)
        release.complete(Unit)
        runCurrent()
        assertEquals("B", state.value.searchLastQuery)
        assertEquals(listOf(retained), state.value.searchResults)
        searches.submit("C")
        runCurrent()
        assertEquals(listOf(result("新库")), state.value.searchResults)
    }

    @Test fun sharedQuestionKeepsTheCanonicalVersionAfterEditingItsFirstSource() = runTest {
        val sources = listOf(1L, 2L).map { id ->
            QuestionSourceRef(
                collectionId = "题集$id", relativePath = "$id", displayPath = "$id", exam = "",
                collectionKind = "", subject = "", title = "", year = null, occurrenceId = id,
            )
        }
        val canonical = result("共享题").copy(
            versionId = "规范版本", sources = sources, sourceCount = 2, versionCount = 2,
        )
        val editedSource = canonical.copy(versionId = "位置新版")
        val stale = canonical.copy(versionCount = 1)
        val release = CompletableDeferred<Unit>()
        val received = mutableListOf<SearchInput>()
        val state = MutableStateFlow(QuestionBankUiState(searchMode = SearchMode.SEMANTIC))
        val searches = SearchRequests(this, state) { input ->
            received += input
            if (received.size == 1) {
                withContext(NonCancellable) { release.await() }
                listOf(stale)
            } else listOf(canonical)
        }
        searches.submit("共享题")
        runCurrent()
        searches.edit("  共享题  ")
        state.value = state.value.copy(searchMode = SearchMode.KEYWORD)
        searches.onQuestionChanged(editedSource.occurrenceId)
        runCurrent()
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("共享题", "共享题"), received.map { it.query })
        assertEquals(listOf(canonical), state.value.searchResults)
        assertEquals(SearchMode.SEMANTIC, state.value.searchUsedMode)
        assertEquals("  共享题  ", state.value.searchQuery)
        assertFalse(state.value.searchLoading)
    }

    @Test fun cancellationClearsBusyWithoutReportingFailureAndCurrentErrorIsVisible() = runTest {
        val state = MutableStateFlow(QuestionBankUiState())
        val searches = SearchRequests(this, state) { input ->
            if (input.query == "取消") throw CancellationException("取消")
            error("当前失败")
        }
        searches.submit("取消")
        runCurrent()
        searches.onQuestionChanged(1L)
        assertFalse(state.value.searchLoading)
        assertNull(state.value.bannerMessage)
        searches.submit("失败")
        runCurrent()
        searches.onQuestionChanged(1L)
        assertFalse(state.value.searchLoading)
        assertEquals("搜题失败：当前失败", state.value.bannerMessage)
    }
}
