package com.kiyori.feature.settings.screens

import com.kiyori.data.audit.ConversationAuditStorageSummary
import com.kiyori.data.repository.ChatImportResult
import com.kiyori.feature.settings.components.ChatHistoryOperation
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ChatImportOutcome61Test {
    private val summary = ConversationAuditStorageSummary(2, 0, 10L, null, 0L)

    @Test
    fun refreshFailureKeepsTheReceiptAndNeverReimports() = runTest {
        var attempts = 0
        val receipt = ChatImportResult(1, 2, 3)
        val result = importChatsAndRefreshSummary(
            importChats = { attempts++; receipt },
            refresh = { throw IOException("refresh") },
        )
        assertSame(receipt, result.result)
        assertEquals(ChatHistoryOperation.IMPORTED, result.operation)
        assertNull(result.summary)
        assertEquals(1, attempts)
    }

    @Test
    fun allSkippedDoesNotReportACommit() = runTest {
        val outcome = importChatsAndRefreshSummary({ ChatImportResult(0, 0, 2) }) { summary }
        assertEquals(ChatHistoryOperation.FAILED, outcome.operation)
        assertEquals(2, outcome.result.skipped)
        assertSame(summary, outcome.summary)
    }

    @Test
    fun laterRecordFailureCannotInventCountsOrReplayTheFirst() = runTest {
        val failure = IOException("second record")
        var saved = 0
        var reads = 0
        val error = runCatching {
            importChatsAndRefreshSummary({ saved++; throw failure }) { reads++; summary }
        }.exceptionOrNull()
        assertSame(failure, error)
        assertEquals(1, saved)
        assertEquals(0, reads)
    }

    @Test
    fun cancellationPropagatesFromEitherStage() = runTest {
        val cancel = CancellationException()
        val importError = runCatching {
            importChatsAndRefreshSummary({ throw cancel }) { error("unexpected refresh") }
        }.exceptionOrNull()
        val refreshError = runCatching {
            importChatsAndRefreshSummary({ ChatImportResult(1, 0, 0) }) { throw cancel }
        }.exceptionOrNull()
        assertSame(cancel, importError)
        assertSame(cancel, refreshError)
    }
}
