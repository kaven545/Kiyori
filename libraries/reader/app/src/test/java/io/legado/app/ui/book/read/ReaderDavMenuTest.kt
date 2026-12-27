package io.legado.app.ui.book.read

import io.legado.app.R
import io.legado.app.data.entities.BookProgress
import io.legado.app.domain.gateway.ProgressReadResult
import io.legado.app.domain.gateway.ReadingProgressPull
import io.legado.app.domain.model.ReadingProgress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderDavMenuTest {
    private val local = BookProgress("甲", "乙", 3, 4, 99, "本地")
    private fun found(index: Int, offset: Int = 4) =
        ProgressReadResult.Found(ReadingProgress("甲", "乙", index, offset, 1, "远端"))

    private inner class Fixture(private val result: ProgressReadResult) : ReadingProgressPull {
        var reads = 0
        var activeBook = true
        var activeAccount = true
        var valid = true
        var onRead: () -> Unit = {}
        val prompts = mutableListOf<BookProgress>()
        val applied = mutableListOf<BookProgress>()
        val messages = mutableListOf<Int>()
        val request = MenuProgressPull(
            local, this, currentBook = { activeBook }, validTarget = { valid },
            showConfirmation = { progress, _ -> prompts.add(progress) },
            navigate = { applied.add(it) }, toast = { messages.add(it) },
        )

        override fun isCurrent() = activeAccount
        override suspend fun read(): ProgressReadResult {
            reads++
            onRead()
            return result
        }
    }

    @Test
    fun aheadAppliesOnceEvenWithOlderTimeAndEqualPositionDoesNotWrite() = runBlocking {
        val ahead = Fixture(found(5))
        ahead.request.pull()
        assertEquals(1, ahead.reads)
        assertEquals(BookProgress("甲", "乙", 5, 4, 1, "远端"), ahead.applied.single())
        assertTrue(ahead.prompts.isEmpty())
        assertEquals(listOf(R.string.sync_book_progress_success), ahead.messages)

        val equal = Fixture(found(3))
        equal.request.pull()
        assertEquals(1, equal.reads)
        assertTrue(equal.applied.isEmpty() && equal.prompts.isEmpty())
    }

    @Test
    fun behindBindsRemotePayloadToOneConfirmationAndCancelDropsIt() = runBlocking {
        val behind = Fixture(found(2))
        behind.request.pull()
        val candidate = behind.prompts.single()
        assertEquals(BookProgress("甲", "乙", 2, 4, 1, "远端"), candidate)
        behind.request.confirm(candidate.copy())
        assertTrue(behind.applied.isEmpty())
        behind.request.confirm(candidate)
        behind.request.confirm(candidate)
        assertEquals(1, behind.reads)
        assertEquals(listOf(candidate), behind.applied)
        assertEquals(listOf(R.string.sync_book_progress_success), behind.messages)

        val cancelled = Fixture(found(3, 2))
        cancelled.request.pull()
        cancelled.request.dismiss()
        cancelled.request.confirm(cancelled.prompts.single())
        assertTrue(cancelled.applied.isEmpty() && cancelled.messages.isEmpty())
    }

    @Test
    fun staleReadsAndConfirmationsAreSilentAndInvalidTargetsStayLocal() = runBlocking {
        val switched = Fixture(found(5))
        switched.onRead = { switched.activeBook = false }
        switched.request.pull()
        assertTrue(switched.applied.isEmpty() && switched.prompts.isEmpty() && switched.messages.isEmpty())

        val old = Fixture(found(2))
        old.request.pull()
        old.activeAccount = false
        old.request.confirm(old.prompts.single())
        assertTrue(old.applied.isEmpty() && old.messages.isEmpty())

        val changed = Fixture(found(2))
        changed.request.pull()
        changed.valid = false
        changed.request.confirm(changed.prompts.single())
        assertTrue(changed.applied.isEmpty())
        assertEquals(listOf(R.string.download_error), changed.messages)
    }

    @Test
    fun missingAndFailedHaveDistinctReceiptsAndNeitherNavigates() = runBlocking {
        for ((result, message) in listOf(
            ProgressReadResult.Absent to R.string.not_available,
            ProgressReadResult.Failed to R.string.download_error,
        )) {
            val fixture = Fixture(result)
            fixture.request.pull()
            assertEquals(1, fixture.reads)
            assertEquals(listOf(message), fixture.messages)
            assertTrue(fixture.applied.isEmpty() && fixture.prompts.isEmpty())
        }
    }
}
