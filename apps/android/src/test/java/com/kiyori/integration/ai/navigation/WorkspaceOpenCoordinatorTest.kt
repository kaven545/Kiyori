package com.kiyori.integration.ai.navigation

import com.kiyori.capability.engines.WorkspaceAction
import com.kiyori.capability.engines.WorkspaceFileRef
import com.kiyori.capability.engines.WorkspaceOpenRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W05-W06: WorkspaceOpenCoordinator single-consumption, A-then-B race safety, and traversal rejection.
 */
class WorkspaceOpenCoordinatorTest {

    @Test
    fun `newer request B prevents stale owner of request A from clearing pending reveal`() {
        val coordinator = WorkspaceOpenCoordinator()
        val reqA = WorkspaceOpenRequest(
            requestId = "rA",
            ref = WorkspaceFileRef("chat-1", "/workspace", "android", "dir/a.kt"),
            action = WorkspaceAction.REVEAL,
            originKey = "message",
        )
        val resA = coordinator.submit(reqA) as WorkspaceOpenResult.Accepted
        val claimedA = coordinator.tryClaim(resA.requestId, "pane-1")
        assertNotNull(claimedA)
        assertEquals("/workspace/dir", claimedA!!.targetDirectoryPath)
        assertEquals("a.kt", claimedA.highlightFileName)
        assertTrue(coordinator.owns(resA.requestId, "pane-1"))

        val reqB = WorkspaceOpenRequest(
            requestId = "rB",
            ref = WorkspaceFileRef("chat-1", "/workspace", "android", "other/b.kt"),
            action = WorkspaceAction.REVEAL,
            originKey = "changes",
        )
        val resB = coordinator.submit(reqB) as WorkspaceOpenResult.Accepted
        assertFalse(coordinator.owns(resA.requestId, "pane-1"))
        assertFalse("Stale owner A must not clear B", coordinator.releaseIfOwner(resA.requestId, "pane-1"))
        assertNotNull(coordinator.pendingReveal.value)
        assertEquals("b.kt", coordinator.pendingReveal.value!!.highlightFileName)

        assertNotNull(coordinator.tryClaim(resB.requestId, "pane-2"))
        assertTrue(coordinator.releaseIfOwner(resB.requestId, "pane-2"))
        assertNull(coordinator.pendingReveal.value)
    }

    @Test
    fun `rejects path traversal and empty paths cleanly`() {
        val coordinator = WorkspaceOpenCoordinator()
        val traversal = coordinator.submit(
            WorkspaceOpenRequest(
                requestId = "rT",
                ref = WorkspaceFileRef("chat-1", "/workspace", "android", "../secret.txt"),
                action = WorkspaceAction.REVEAL,
                originKey = "test",
            ),
        )
        assertTrue(traversal is WorkspaceOpenResult.Unavailable)
        assertEquals("PATH_TRAVERSAL_REJECTED", (traversal as WorkspaceOpenResult.Unavailable).reason)

        val empty = coordinator.submit(
            WorkspaceOpenRequest(
                requestId = "rE",
                ref = WorkspaceFileRef("chat-1", "", "android", ""),
                action = WorkspaceAction.BROWSE,
                originKey = "test",
            ),
        )
        assertTrue(empty is WorkspaceOpenResult.Unavailable)
    }

    @Test
    fun `preserves leading slash when rootKey is empty and relativePath is absolute or file uri`() {
        val coordinator = WorkspaceOpenCoordinator()
        val absRes = coordinator.submit(
            WorkspaceOpenRequest(
                requestId = "rAbs",
                ref = WorkspaceFileRef(
                    "chat-1",
                    "",
                    "android",
                    "file:///storage/emulated/0/Download/Kiyori/workspace/antigravity_selftest_report_2026-12-24.md",
                ),
                action = WorkspaceAction.REVEAL,
                originKey = "test",
            ),
        )
        assertTrue(absRes is WorkspaceOpenResult.Accepted)
        val pending = coordinator.pendingReveal.value
        assertNotNull(pending)
        assertEquals("/storage/emulated/0/Download/Kiyori/workspace", pending!!.targetDirectoryPath)
        assertEquals("antigravity_selftest_report_2026-12-24.md", pending.highlightFileName)
    }
}
