package com.kiyori.feature.documents

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentPrintCancellationTest {
    private class Signal {
        var listener: (() -> Unit)? = null
        var cancelled = false
        fun cancel() {
            cancelled = true
            listener?.invoke()
        }
    }

    @Test fun cancelledBeforeDispatchStillClosesDestinationAndDeliversOnlyOnce() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tasks = DocumentPrintTasks(dispatcher, dispatcher)
        val signal = Signal()
        val events = mutableListOf<String>()
        tasks.submit(
            current = { true }, cancelled = { signal.cancelled }, listen = { signal.listener = it },
            cleanup = { events += "close" },
            work = { events += "write" },
        ) {
            assertTrue(it.exceptionOrNull() is CancellationException)
            events += "cancel"
        }
        signal.cancel()
        signal.cancel()
        assertTrue(events.isEmpty())
        runCurrent()
        assertEquals(listOf("close", "cancel"), events)
        assertNull(signal.listener)
        tasks.finish()
    }

    @Test fun finishWaitsForNativeReturnAndClosesQueuedWritesWithoutStartingThem() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tasks = DocumentPrintTasks(dispatcher, dispatcher)
        val native = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        repeat(2) { index ->
            tasks.submit(
                current = { true }, cancelled = { false }, listen = {},
                cleanup = { events += "close$index" },
                work = {
                    events += "start$index"
                    withContext(NonCancellable) {
                        native.await()
                        events += "returned$index"
                    }
                },
            ) {
                assertTrue(it.exceptionOrNull() is CancellationException)
                events += "cancel$index"
            }
        }
        runCurrent()
        tasks.finish()
        tasks.finish()
        runCurrent()
        assertEquals(listOf("start0"), events)
        native.complete(Unit)
        runCurrent()
        assertEquals(listOf("start0", "returned0", "close0", "cancel0", "close1", "cancel1"), events)
    }

    @Test fun afterWriteCancellationRevisionAndCloseFailureCompeteWithSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tasks = DocumentPrintTasks(dispatcher, dispatcher)
        for (case in listOf("ok", "cancel", "changed", "closeFailed", "writeFailed")) {
            val signal = Signal()
            val reported = mutableListOf<Result<Int>>()
            var current = true
            var closes = 0
            tasks.submit(
                current = { current }, cancelled = { signal.cancelled }, listen = { signal.listener = it },
                cleanup = {
                    closes++
                    if (case == "cancel") signal.cancel()
                    if (case == "changed") current = false
                    if (case == "closeFailed") throw IOException("close")
                },
                work = {
                    if (case == "writeFailed") throw IOException("write")
                    3
                },
            ) { reported += it }
            assertTrue(reported.isEmpty())
            runCurrent()
            val result = reported.single()
            assertEquals(1, closes)
            assertNull(signal.listener)
            when (case) {
                "ok" -> assertEquals(3, result.getOrThrow())
                "cancel" -> assertTrue(result.exceptionOrNull() is CancellationException)
                "changed" -> assertTrue(result.exceptionOrNull() is IllegalStateException)
                "closeFailed" -> assertEquals("close", result.exceptionOrNull()?.message)
                else -> assertEquals("write", result.exceptionOrNull()?.message)
            }
        }
        tasks.finish()
    }

    @Test fun requestedPagesAreClippedDeduplicatedAndReportedInOriginalCoordinates() {
        for ((request, expected) in listOf(
            listOf(1..1) to listOf(1..1),
            listOf(2..2, 0..0) to listOf(0..0, 2..2),
            listOf(1..5, 0..1, 1..2) to listOf(0..2),
            listOf(0..Int.MAX_VALUE) to listOf(0..2),
        )) {
            val pages = documentPrintSelectedPages(3, request)
            assertEquals(expected.flatMap { it.toList() }, pages)
            assertEquals(expected, documentPrintRanges(pages))
        }
        assertTrue(runCatching { documentPrintSelectedPages(3, listOf(3..8)) }.isFailure)
        assertTrue(runCatching { documentPrintSelectedPages(3, emptyList()) }.isFailure)
        assertTrue(runCatching { documentPrintRanges(emptyList()) }.isFailure)
    }

    private fun textDocument(chunks: List<String>): WorkspaceDocument = WorkspaceDocument(
        "document", "draft.txt", "draft.txt", null, DocumentKind.TEXT, File("draft.txt"),
        DocumentContent(chunks.map { DocumentSection("", it) }, readOnlyText = true),
    )

    @Test fun physicalTextChunksNeverCreatePrintedParagraphsAndTheEditorWins() {
        val chunks = List(90) { "A".repeat(12_000) }
        val document = textDocument(chunks)
        val lines = documentPrintLines(documentPrintChunks(document)) { _, start, end -> minOf(73, end - start) }
        assertEquals(1_080_000, lines.sumOf { it.length })
        assertEquals(chunks, documentPrintChunks(document).toList())
        val edited = document.copy(content = document.content.copy(readOnlyText = false), text = "edited")
        assertEquals(listOf("edited"), documentPrintChunks(edited).toList())
        assertEquals("A\n\nB", documentPrintChunks(textDocument(listOf("A", "B")).copy(kind = DocumentKind.EPUB)).joinToString(""))
    }

    @Test fun physicalBoundariesKeepCrLfPairsSurrogatesAndTrailingEmptyLines() {
        val raw = "A\r\nB\uD83D\uDE03\n\nC\n"
        val chunks = listOf("A\r", "\nB\uD83D", "\uDE03\n", "\nC\n")
        assertEquals(raw, documentPrintChunks(textDocument(chunks)).joinToString(""))
        fun lines(parts: List<String>) = documentPrintLines(parts.asSequence()) { _, _, _ -> 1 }.toList()
        assertEquals(lines(listOf(raw)), lines(chunks))
        assertEquals(listOf("A", "B", "\uD83D\uDE03", "", "C", ""), lines(chunks))
        var checks = 0
        val cancelled = runCatching {
            documentPrintLines(sequenceOf("abc"), { if (++checks == 2) throw CancellationException() }) { _, _, _ -> 1 }.toList()
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(2, checks)
    }
}
