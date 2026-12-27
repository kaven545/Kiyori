package io.legado.app.domain.usecase

import io.legado.app.ui.main.bookshelf.runBookshelfImport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportBookshelfShapeTest {
    private val loading = MutableStateFlow<String?>(null)
    private val batch = """[{"name":"A"},{"name":"B"},{"name":"C"}]"""

    @Test
    fun invalidTailIsRejectedBeforeAnyShelfOrSourceAccess() = runBlocking {
        val invalid = listOf(
            "null", "false", "42", "[]", "{}", """{"name":null}""", """{"name":"  "}""",
            """{"name":{"bad":1}}""", """{"name":123}""", """{"name":"A","author":[]}""",
            """{"name":"A","intro":false}""", """{"name":"A","name":"B"}""",
        ).map { """[{"name":"A"},$it]""" } + listOf(
            "{}", "null", """[{"name":"A"}] []""", """[{"name":"A"},]""", """[{'name':'A'}]""",
        )
        for (input in invalid) {
            val report = importBookshelfEntries<Int, String>(
                read = { input },
                exists = { throw AssertionError("unexpected shelf access") },
                sources = { throw AssertionError("unexpected source access") },
                search = { _, _ -> throw AssertionError("unexpected search") },
                save = { throw AssertionError("unexpected write") },
            )
            assertEquals(input, BookshelfImportReport(issue = BookshelfImportIssue.INVALID), report)
        }
    }

    @Test
    fun absentAndEmptyAuthorsShareAnExactKeyAndExistingBooksAreSkipped() = runBlocking {
        val searched = mutableListOf<BookshelfEntry>()
        val saved = mutableListOf<BookshelfEntry>()
        var loads = 0
        val report = importBookshelfEntries<Int, BookshelfEntry>(
            read = {
                """[{"name":"A","intro":null},{"name":"A","author":null},
                    {"name":"A","author":""},{"name":"A","author":"B"},
                    {"name":" A ","extra":{"legacy":true}},{"name":"present"}]"""
            },
            exists = { it.name == "present" },
            sources = { loads++; listOf(1, 2) },
            search = { _, entry -> searched.add(entry); entry },
            save = { saved.add(it) },
        )
        assertEquals(BookshelfImportReport(saved = 3, skipped = 3), report)
        assertEquals(1, loads)
        assertEquals(
            listOf(BookshelfEntry("A", ""), BookshelfEntry("A", "B"), BookshelfEntry(" A ", "")),
            saved,
        )
        assertEquals(saved, searched)
        assertTrue(saved.first().matches("A", ""))
        assertFalse(saved.first().matches("A", "B"))
        assertFalse(saved.first().matches("a", ""))
        assertFalse(saved.last().matches("A", ""))
    }

    @Test
    fun fallbackHitEmptyResultAndFailedSourceRemainDistinct() = runBlocking {
        val saved = mutableListOf<String>()
        val message = runBookshelfImport(loading) {
            importBookshelfEntries<Int, String>(
                read = { batch },
                exists = { false },
                sources = { listOf(1, 2) },
                search = { source, entry ->
                    when {
                        entry.name == "B" -> null
                        source == 1 -> error("private endpoint")
                        entry.name == "A" -> entry.name
                        else -> null
                    }
                },
                save = { saved.add(it) },
            ).also {
                assertEquals(BookshelfImportReport(saved = 1, unmatched = 1, searchFailed = 1), it)
            }
        }
        assertEquals(listOf("A"), saved)
        assertTrue(message.contains("已保存 1 本"))
        assertTrue(message.contains("检索失败 1 本"))
        assertFalse(message.contains("private"))
        assertNull(loading.value)
    }

    @Test
    fun ambiguousWriteStopsWithoutRetryAndReportsOnlyConfirmedBooks() = runBlocking {
        val attempted = mutableListOf<String>()
        val message = runBookshelfImport(loading) {
            importBookshelfEntries<Int, String>(
                read = { batch },
                exists = { false },
                sources = { listOf(1) },
                search = { _, entry -> entry.name },
                save = {
                    attempted.add(it)
                    if (it == "B") error("acknowledgement lost")
                },
            ).also {
                assertEquals(BookshelfImportIssue.SAVE_UNCONFIRMED, it.issue)
                assertEquals(1, it.saved)
                assertEquals(1, it.remaining)
            }
        }
        assertEquals(listOf("A", "B"), attempted)
        assertTrue(message.contains("保存结果未确认"))
        assertFalse(message.contains("acknowledgement"))
        assertNull(loading.value)
    }

    @Test
    fun emptyReadAndSourceFailuresAreSeparateFromMalformedJson() = runBlocking {
        suspend fun inspect(read: suspend () -> String) = importBookshelfEntries<Int, String>(
            read = read,
            exists = { false },
            sources = { emptyList() },
            search = { _, _ -> throw AssertionError("unexpected search") },
            save = { throw AssertionError("unexpected write") },
        )
        assertEquals(BookshelfImportIssue.READ, inspect { error("private uri") }.issue)
        assertEquals(BookshelfImportIssue.EMPTY, inspect { "[]" }.issue)
        assertEquals(BookshelfImportIssue.INVALID, inspect { "[null]" }.issue)
        assertEquals(
            BookshelfImportReport(issue = BookshelfImportIssue.SOURCES, remaining = 3),
            inspect { batch },
        )
    }

    @Test
    fun cancelledSearchReleasesOnlyItsOwnLoadingStateWithoutStartingAnotherImport() = runBlocking {
        val saved = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            runBookshelfImport(loading) {
                importBookshelfEntries<Int, String>(
                    read = { batch },
                    exists = { false },
                    sources = { listOf(1) },
                    search = { _, entry ->
                        if (entry.name == "B") awaitCancellation()
                        entry.name
                    },
                    save = { saved.add(it) },
                )
            }
            throw AssertionError("cancelled import returned a message")
        }
        try {
            assertTrue(job.isActive)
            val busy = runBookshelfImport(loading) { throw AssertionError("duplicate import") }
            assertTrue(busy.contains("重复"))
            assertEquals("导入中...", loading.value)
        } finally {
            job.cancelAndJoin()
        }
        assertEquals(listOf("A"), saved)
        assertNull(loading.value)
    }

    @Test
    fun explicitCancellationIsNeverConvertedToAnOrdinaryFailure() = runBlocking {
        val signal = CancellationException("cancel")
        try {
            runBookshelfImport(loading) {
                importBookshelfEntries<Int, String>(
                    read = { batch },
                    exists = { false },
                    sources = { listOf(1, 2) },
                    search = { _, _ -> throw signal },
                    save = { throw AssertionError("unexpected write") },
                )
            }
            throw AssertionError("cancellation was swallowed")
        } catch (cancelled: CancellationException) {
            assertEquals(signal, cancelled)
        }
        assertNull(loading.value)
    }
}
