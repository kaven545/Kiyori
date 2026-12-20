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
