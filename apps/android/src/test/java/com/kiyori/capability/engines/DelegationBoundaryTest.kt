package com.kiyori.capability.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B10-08 .. B10-11:
 * - Unauthorized subagent cannot launch cross-runtime delegation
 * - Real cross-runtime process execution is blocked (`mockOnly` enforced)
 * - Mailbox deduplicates retries by `messageId` without launching a second task
 * - Detects `A -> B -> A` cycle and single-channel capacity deadlock (routes to async after parent turn)
 * - Enforces permission intersection (blocks unauthorized writes)
 */
class DelegationBoundaryTest {

    private fun baseTicket(
        authorized: Boolean = true,
        mockOnly: Boolean = true,
        recipientChat: String = "chat_b",
        allowed: Set<WorkspacePermissionAction> = setOf(WorkspacePermissionAction.READ),
    ) = DelegationTicket(
        taskId = "task_1",
        parentTaskId = null,
        requesterChatId = "chat_a",
        recipientEngineId = EngineId.CODEX,
        recipientChatId = recipientChat,
        scope = DelegationContextScope.SELECTED_SNAPSHOT,
        purpose = "Review project code",
        allowedActions = allowed,
        parentAllowedActions = setOf(WorkspacePermissionAction.READ),
        expiresAtMillis = 99_999L,
        maxTurns = 1,
        maxHostCalls = 3,
        maxCostCents = 0L,
        depth = 1,
        maxDepth = 1,
        idempotencyKey = "idem_1",
        explicitlyAuthorizedByUser = authorized,
        mockOnly = mockOnly,
    )

    @Test
    fun `B10-08 blocks unauthorized subagent and real external execution`() {
        val guard = DelegationBoundaryGuard(clockMillis = { 1000L })

        val unauth = guard.evaluateAdmission(baseTicket(authorized = false), emptySet())
        assertTrue(unauth is DelegationAdmissionResult.Rejected)
        assertEquals("DELEGATION_UNAUTHORIZED", (unauth as DelegationAdmissionResult.Rejected).code)

        val realExec = guard.evaluateAdmission(baseTicket(authorized = true, mockOnly = false), emptySet())
        assertTrue(realExec is DelegationAdmissionResult.Rejected)
        assertEquals("REAL_CROSS_RUNTIME_DELEGATION_DISABLED", (realExec as DelegationAdmissionResult.Rejected).code)
    }

    @Test
    fun `B10-09 B10-10 B10-11 deduplicates mailbox, blocks cycles and deadlocks, and enforces read-only intersection`() {
        val guard = DelegationBoundaryGuard(clockMillis = { 1000L })

        // B10-09: Mailbox retry deduplication
        val evt = DelegationMailboxEvent(
            messageId = "msg_1",
            taskId = "task_1",
            fromRef = "chat_a",
            toRef = "test_peer",
            sequence = 1L,
            kind = "INVITE",
            safeSummary = "Approved excerpt only",
            expiresAtMillis = 50_000L,
        )
        val first = guard.deliverMailboxEvent(evt).getOrThrow()
        val replay = guard.deliverMailboxEvent(evt).getOrThrow()
        assertFalse(first.deduplicated)
        assertTrue(replay.deduplicated)
        assertEquals("task_1", replay.taskId)

        // B10-10: Cycle A -> B -> A rejected!
        val cycle = guard.evaluateAdmission(
            ticket = baseTicket(recipientChat = "chat_a"),
            ancestorChatIds = setOf("chat_a", "chat_b"),
        )
        assertTrue(cycle is DelegationAdmissionResult.Rejected)
        assertEquals("DELEGATION_CYCLE_DETECTED", (cycle as DelegationAdmissionResult.Rejected).code)

        // B10-10: Single-channel capacity deadlock routed to async instead of deadlocking!
        val deadlock = guard.evaluateAdmission(
            ticket = baseTicket(),
            ancestorChatIds = emptySet(),
            parentHoldsSoleRuntimeCapacity = true,
            parentCanSuspendCapacity = false,
        )
        assertTrue(deadlock is DelegationAdmissionResult.MustRunAsyncAfterParentTurn)

        // B10-11: Child requesting CREATE when parent only allows READ is rejected!
        val writeEscalation = guard.evaluateAdmission(
            ticket = baseTicket(allowed = setOf(WorkspacePermissionAction.READ, WorkspacePermissionAction.CREATE)),
            ancestorChatIds = emptySet(),
            requestedAction = WorkspacePermissionAction.CREATE,
        )
        assertTrue(writeEscalation is DelegationAdmissionResult.Rejected)
        assertEquals("DELEGATION_ACTION_FORBIDDEN", (writeEscalation as DelegationAdmissionResult.Rejected).code)

        // Clean mock-only READ succeeds
        val ok = guard.evaluateAdmission(
            ticket = baseTicket(),
            ancestorChatIds = emptySet(),
            requestedAction = WorkspacePermissionAction.READ,
        )
        assertTrue(ok is DelegationAdmissionResult.AdmittedMockOnly)
    }

    @Test
    fun runtimeProfilesAndCrossRuntimeCollaborationPortUnifyThreeRuntimes() {
        assertEquals("KIYORI", RuntimeProfiles.forEngine(EngineId.KIYORI).auditEventPrefix)
        assertEquals("CODEX", RuntimeProfiles.forEngine(EngineId.CODEX).auditEventPrefix)
        assertEquals("ANTIGRAVITY", RuntimeProfiles.forEngine(EngineId.ANTIGRAVITY).auditEventPrefix)
        assertEquals("antigravity", RuntimeProfiles.forEngine(EngineId.ANTIGRAVITY).auditActor)
        assertEquals(listOf(EngineId.KIYORI, EngineId.CODEX, EngineId.ANTIGRAVITY), RuntimeProfiles.primaryProfiles.map { it.engineId })

        val port = GuardedCrossRuntimeCollaborationPort(DelegationBoundaryGuard { 1_000L })
        assertTrue(port.supportsRoute(EngineId.KIYORI, EngineId.CODEX))
        assertTrue(port.supportsRoute(EngineId.CODEX, EngineId.ANTIGRAVITY))
        assertTrue(port.supportsRoute(EngineId.ANTIGRAVITY, EngineId.KIYORI))

        val envelope = CrossRuntimeCollaborationEnvelope(
            envelopeId = "env-1",
            ticket = baseTicket().copy(recipientEngineId = EngineId.ANTIGRAVITY),
            sender = RuntimePeerAddress(EngineId.CODEX, "chat_a"),
            recipient = RuntimePeerAddress(EngineId.ANTIGRAVITY, "chat_b"),
            promptSummary = "Inspect workspace report",
            workspaceFileRefs = listOf(WorkspaceFileId("w_1", "report.md")),
            createdAtMillis = 1_000L,
        )
        val admitted = port.evaluateEnvelope(
            envelope = envelope,
            ancestorChatIds = emptySet(),
            requestedAction = WorkspacePermissionAction.READ,
        )
        assertTrue(admitted is DelegationAdmissionResult.AdmittedMockOnly)

        val mismatched = port.evaluateEnvelope(
            envelope = envelope.copy(recipient = RuntimePeerAddress(EngineId.CODEX, "chat_b")),
            ancestorChatIds = emptySet(),
            requestedAction = WorkspacePermissionAction.READ,
        )
        assertTrue(mismatched is DelegationAdmissionResult.Rejected)
        assertEquals("DELEGATION_ENVELOPE_MISMATCH", (mismatched as DelegationAdmissionResult.Rejected).code)
    }
}
