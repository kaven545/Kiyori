package com.kiyori.feature.toolbox

import com.kiyori.data.preferences.ToolboxVisibilityChange
import com.kiyori.data.preferences.updatedHiddenTools
import com.kiyori.data.preferences.movedToolIds
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolboxOrderTest {
    @Test fun hiddenSlotsStayInPlaceThroughDragAndRestore() {
        val order = listOf("a", "offline", "c", "d")
        val hidden = updatedHiddenTools(setOf("offline"), setOf("c"), visible = false)
        val moved = moveToolboxItem(order.filterNot(hidden::contains), "d", ToolboxMove.FIRST)
        val stored = mergeToolboxVisibleOrder(order, moved)
        assertEquals(listOf("d", "offline", "c", "a"), stored)
        val restored = updatedHiddenTools(hidden, setOf("c"), visible = true)
        assertEquals(listOf("d", "c", "a"), stored.filterNot(restored::contains))
    }

    @Test fun repeatedPartialBatchesPreserveUnrelatedIds() {
        val previous = setOf("a", "offline")
        val ids = setOf("a", "c")
        val hidden = updatedHiddenTools(previous, ids, false)
        assertEquals(setOf("a", "offline", "c"), updatedHiddenTools(hidden, ids, false))
        assertEquals(setOf("offline"), updatedHiddenTools(hidden, ids, true))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidBatchIsRejected() {
        updatedHiddenTools(emptySet(), setOf("x", " "), false)
    }

    @Test fun dragDoesNotResurrectRemovedMemberOrMoveConcurrentAddition() {
        val stored = listOf("a", "new", "offline", "b")
        assertEquals(listOf("b", "new", "offline", "a"),
            reorderToolboxMembers(stored, listOf("b", "removed", "a")))
        assertEquals(emptyList<String>(), reorderToolboxMembers(emptyList(), listOf("b", "a")))
    }

    @Test fun moveKeepsSelectionOrderAndExcludesExistingAndUnavailableMembers() {
        val members = mapOf("x" to "A", "y" to "B", "z" to "C")
        val selection = linkedSetOf("z", "y", "removed", "x")
        assertEquals(listOf("z", "x"), movedToolIds(selection, members, "B").toList())
        assertEquals(emptySet<String>(), movedToolIds(setOf("x"), members, "A"))
    }

    @Test fun staleDragAndBoundaryMovesAreNoOps() {
        val ids = listOf("a", "b")
        assertEquals(ids, moveToolboxItem(ids, "b", "gone"))
        assertEquals(ids, moveToolboxItem(ids, "a", ToolboxMove.PREVIOUS))
        assertEquals(ids, moveToolboxItem(ids, "b", ToolboxMove.NEXT))
    }

    @Test fun undoOnlyTouchesActualBatchChanges() {
        val before = setOf("offline", "a")
        val after = updatedHiddenTools(before, setOf("a", "b"), false)
        val change = ToolboxVisibilityChange.between(before, after, false)
        assertEquals(setOf("b"), change.affected)
        assertEquals(before + "new", change.undo(after + "new"))
        assertEquals(setOf("offline"), change.undo(setOf("offline")))
        val show = ToolboxVisibilityChange.between(after, before, true)
        assertEquals(setOf("b", "other"), show.undo(setOf("other")))
    }
}
