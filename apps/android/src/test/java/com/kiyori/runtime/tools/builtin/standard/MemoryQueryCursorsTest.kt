package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchSort
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class MemoryQueryCursorsTest {
    private val scope = MemoryQueryCursors.Scope(UUID.randomUUID().toString(), null)
    private val selection = MemoryQueryCursors.Selection(
        "db", null, null, null, setOf("db"), false, false,
        MemoryLibraryPolicy.ArchiveVisibility.ACTIVE_ONLY, null, null, null, null, null,
        0.0, MemorySearchSort.RELEVANCE, MemorySearchConfig(),
    )

    private fun issue(): String {
        val (state, created) = MemoryQueryCursors.acquire(scope, null, selection)
        assertTrue(created)
        state.published = true
        MemoryQueryCursors.release(scope, state)
        return state.id
    }

    @Test fun scopeSettingsAndEvictionAreCheckedBeforeSearch() {
        val id = issue()
        for (other in listOf(scope.copy(caller = "global"), scope.copy(profile = "another"))) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                MemoryQueryCursors.acquire(other, id, selection)
            }
            assertTrue(error.message.orEmpty().contains("SNAPSHOT_EXPIRED"))
        }
        val changed = selection.copy(settings = selection.settings.copy(keywordWeight = 1f))
        val error = assertThrows(IllegalArgumentException::class.java) {
            MemoryQueryCursors.acquire(scope, id, changed)
        }
        assertTrue(error.message.orEmpty().contains("SNAPSHOT_MISMATCH"))
        // Holding a reference across an asynchronous database query protects it from eviction.
        val held = MemoryQueryCursors.acquire(scope, id, selection).first
        repeat(35) { issue() }
        val same = MemoryQueryCursors.acquire(scope, id, selection).first
        assertSame(held, same)
        MemoryQueryCursors.release(scope, same)
        MemoryQueryCursors.release(scope, held)
        repeat(32) { issue() }
        assertThrows(IllegalArgumentException::class.java) {
            MemoryQueryCursors.acquire(scope, id, selection)
        }
    }

    @Test fun failedFirstPageDoesNotAllocateOrEvictHistory() {
        val id = issue()
        repeat(40) {
            val draft = MemoryQueryCursors.acquire(scope, null, selection).first
            MemoryQueryCursors.release(scope, draft)
        }
        val (state, created) = MemoryQueryCursors.acquire(scope, id, selection)
        assertFalse(created)
        MemoryQueryCursors.release(scope, state)
    }

    @Test fun overlappingFailedDrafts() {
        val history = List(32) { issue() }
        for (reverse in listOf(false, true)) {
            val first = MemoryQueryCursors.acquire(scope, null, selection).first
            val second = MemoryQueryCursors.acquire(scope, null, selection).first
            val drafts = if (reverse) listOf(second, first) else listOf(first, second)
            // Both budget failure and cancellation release in finally without publishing.
            for (draft in drafts) {
                MemoryQueryCursors.release(scope, draft)
                assertEquals(0, draft.users)
                assertNull(MemoryQueryCursors.peekSelection(scope, draft.id))
                for (id in history) assertEquals(selection, MemoryQueryCursors.peekSelection(scope, id))
            }
        }
    }

    @Test fun sharedPublicationEvictsOnlyTheOldestIdleHistory() {
        val held = MemoryQueryCursors.acquire(scope, issue(), selection).first
        val idle = List(31) { issue() }
        val draft = MemoryQueryCursors.acquire(scope, null, selection).first
        val named = MemoryQueryCursors.acquire(scope, "shared", selection).first
        val other = MemoryQueryCursors.acquire(scope, "shared", selection.copy(query = "other")).first
        assertSame(named, other)
        MemoryQueryCursors.release(scope, named)
        assertEquals(1, other.users)
        other.published = true
        MemoryQueryCursors.release(scope, other)
        MemoryQueryCursors.release(scope, draft)

        assertNull(MemoryQueryCursors.peekSelection(scope, idle.first()))
        for (id in idle.drop(1)) assertEquals(selection, MemoryQueryCursors.peekSelection(scope, id))
        assertEquals(selection, MemoryQueryCursors.peekSelection(scope, held.id))
        MemoryQueryCursors.release(scope, held)
        val resumed = MemoryQueryCursors.acquire(scope, "shared", selection).first
        assertSame(named, resumed)
        MemoryQueryCursors.release(scope, resumed)
    }

    @Test fun issuedCursorSelectionCanBePeekedForQuerylessResume() {
        val id = issue()
        assertTrue(MemoryQueryCursors.isIssuedCursor(id))
        assertFalse(MemoryQueryCursors.isIssuedCursor("research"))
        assertEquals(selection, MemoryQueryCursors.peekSelection(scope, id))
        assertNull(MemoryQueryCursors.peekSelection(scope.copy(caller = "other"), id))
        assertNull(MemoryQueryCursors.peekSelection(scope, "mq1_nonexistent"))
        assertNull(MemoryQueryCursors.peekSelection(scope, "research"))
    }
}
