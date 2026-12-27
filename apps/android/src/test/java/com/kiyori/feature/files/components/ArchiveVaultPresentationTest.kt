package com.kiyori.feature.files.components

import com.kiyori.data.preferences.ArchivePasswordRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArchiveVaultPresentationTest {
    private val record = ArchivePasswordRecord(
        id = "fixture-id",
        label = "fixture-label",
        password = "fixture-input",
        match = "fixture-match",
        note = "fixture-note",
    )
    private val details = listOf(record.label, record.password, record.match, record.note, "fixture-error")

    private class FakeVault {
        val calls = mutableListOf<String>()
        var rows = emptyList<ArchivePasswordRecord>()
        var writeFailure: Exception? = null
        var readFailure: Exception? = null
        var deletion: Set<String>? = null

        val actions = ArchiveVaultActions(
            save = { record ->
                calls += "save"
                writeFailure?.let { throw it }
                rows = listOf(record)
            },
            read = {
                calls += "read"
                readFailure?.let { throw it }
                rows
            },
            deleteMany = { ids ->
                calls += "deleteMany"
                deletion = ids
                writeFailure?.let { throw it }
                rows = rows.filterNot { it.id in ids }
                rows
            },
        )
    }

    @Test fun committedSaveWithFailedRefreshCanOnlyBeReadAgain() = runBlocking {
        val fake = FakeVault()
        fake.readFailure = IllegalStateException(details.joinToString())
        val result = fake.actions.saveAndRefresh(record) { fake.calls += "closeEditor" }
        assertSame(VaultSaveResult.SavedNeedsRefresh, result)
        assertEquals(listOf("save", "closeEditor", "read"), fake.calls)
        val message = VaultSaveResult.SavedNeedsRefresh.message
        assertTrue(message.contains("已加密保存") && message.contains("刷新失败"))
        assertTrue(details.none { it in message })
        assertNull(fake.actions.reload())
        fake.readFailure = null
        assertEquals(listOf(record), fake.actions.reload())
        assertEquals(listOf("save", "closeEditor", "read", "read", "read"), fake.calls)
    }

    @Test fun rejectedSaveKeepsTheEditorAndSkipsRefresh() = runBlocking {
        val fake = FakeVault()
        fake.writeFailure = IllegalStateException(details.joinToString())
        val result = fake.actions.saveAndRefresh(record) { fake.calls += "closeEditor" }
        assertSame(VaultSaveResult.WriteFailed, result)
        assertEquals(listOf("save"), fake.calls)
        val message = VaultSaveResult.WriteFailed.message
        assertTrue(message.contains("保存失败"))
        assertTrue(details.none { it in message })
    }

    @Test fun successfulSavePublishesTheOwnersCurrentList() = runBlocking {
        val fake = FakeVault()
        val other = record.copy(id = "another-id")
        val result = fake.actions.saveAndRefresh(record) {
            fake.rows = listOf(other, record)
        }
        assertEquals(listOf(other, record), (result as VaultSaveResult.Saved).records)
        assertEquals(listOf("save", "read"), fake.calls)
    }

    @Test fun singleDeleteUsesOneAtomicResultEvenWhenTheListBecomesEmpty() = runBlocking {
        val fake = FakeVault()
        val other = record.copy(id = "another-id")
        fake.rows = listOf(record, other)
        fake.readFailure = IllegalStateException()
        assertEquals(listOf(other), fake.actions.deleteOne(record.id))
        assertEquals(setOf(record.id), fake.deletion)
        assertEquals(listOf("deleteMany"), fake.calls)
        assertEquals(emptyList<ArchivePasswordRecord>(), fake.actions.deleteOne(other.id))
        assertEquals(listOf("deleteMany", "deleteMany"), fake.calls)
    }

    @Test fun failedDeleteIsDistinctFromAnEmptyListAndDoesNotRetry() = runBlocking {
        val fake = FakeVault()
        fake.rows = listOf(record)
        fake.writeFailure = IllegalStateException(details.joinToString())
        assertNull(fake.actions.deleteOne(record.id))
        assertEquals(listOf(record), fake.rows)
        assertEquals(listOf("deleteMany"), fake.calls)
    }

    @Test fun cancellationDuringEitherStepPropagatesWithoutResubmitting() = runBlocking {
        for (duringRead in listOf(false, true)) {
            val fake = FakeVault()
            val cancelled = CancellationException("fixture")
            if (duringRead) fake.readFailure = cancelled else fake.writeFailure = cancelled
            try {
                fake.actions.saveAndRefresh(record) { fake.calls += "closeEditor" }
                fail("Cancellation was swallowed")
            } catch (_: CancellationException) {
                val expected = if (duringRead) listOf("save", "closeEditor", "read") else listOf("save")
                assertEquals(expected, fake.calls)
            }
        }
    }
}
