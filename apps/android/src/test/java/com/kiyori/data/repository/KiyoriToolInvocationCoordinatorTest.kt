package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import com.kiyori.data.audit.ConversationAuditHasher
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Action
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Decision
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** 使用生产 Kotlin 协调器和原始 JNI；事务提交与并发串行化由 Room 集成测试另验。 */
class KiyoriToolInvocationCoordinatorTest {
    private val coordinator = KiyoriToolInvocationCoordinator

    private fun request(arguments: String = """{"b":2,"a":9007199254740993}""") =
        ToolInvocationLedgerEntity(
            provider = "OPENAI", remoteResponseId = "r", callId = "call", localExecutionId = "turn",
            toolName = "echo", argumentsJson = arguments,
            argumentsSha256 = MessageDigest.getInstance("SHA-256").digest(arguments.toByteArray())
                .joinToString("") { "%02x".format(it) },
            status = "PENDING", resourceIdentity = "resource", authorizationGeneration = "owner:1",
            createdAt = 100L, updatedAt = 100L,
        )

    private fun pending() = coordinator.register(request(), null).invocation

    @Test fun hostHasherMatchesCanonicalJniReceiptsAndAcceptsLegacyArgumentBytes() {
        val incoming = request("""{ "z":"中😀", "a":9007199254740993 }""")
        assertEquals(incoming.argumentsSha256, ConversationAuditHasher.sha256(incoming.argumentsJson))
        val canonical = coordinator.register(incoming, null).invocation
        assertEquals(ConversationAuditHasher.sha256(canonical.argumentsJson), canonical.argumentsSha256)
        val legacy = canonical.copy(argumentsJson = incoming.argumentsJson, argumentsSha256 = incoming.argumentsSha256)
        assertEquals(canonical, coordinator.register(incoming, legacy).invocation)
        assertThrows(IllegalStateException::class.java) {
            coordinator.register(incoming, legacy.copy(argumentsSha256 = canonical.argumentsSha256))
        }
    }

    @Test fun clockRollbackCannotPutCompletionBeforeExecutionOrExecutionBeforeApproval() {
        val row = pending()
        val approved = coordinator.transition(row, row, Action.APPROVE, 210L).invocation
        val running = coordinator.transition(approved, approved, Action.CLAIM, 180L).invocation
        val completed = coordinator.transition(running, running, Action.COMPLETE, 120L, "42").invocation
        assertEquals(approved.updatedAt, running.startedAt)
        assertEquals(running.startedAt, completed.completedAt)
        assertEquals(completed.updatedAt, completed.completedAt)
        assertEquals(completed, coordinator.transition(completed, running, Action.COMPLETE, 500L, "42").invocation)
        val cancelling = coordinator.transition(running, running, Action.REQUEST_CANCEL, 250L).invocation
        val cancelled = coordinator.transition(cancelling, running, Action.CONFIRM_CANCELLED, 90L).invocation
        assertEquals(250L, cancelled.completedAt)
        assertEquals(210L, cancelled.startedAt)
        assertEquals(250L, cancelled.updatedAt)
        assertEquals(210L, coordinator.transition(approved, approved, Action.DENY, 1L).invocation.completedAt)
    }

    @Test fun inspectionOfAnOlderNoncanonicalRowPreservesItsCompletionTime() {
        val row = pending()
        val approved = coordinator.transition(row, row, Action.APPROVE, 110L).invocation
        val running = coordinator.transition(approved, approved, Action.CLAIM, 120L).invocation
        val done = coordinator.transition(running, running, Action.COMPLETE, 130L, "42").invocation
        val incoming = request()
        val old = done.copy(argumentsJson = incoming.argumentsJson, argumentsSha256 = incoming.argumentsSha256)
        val inspected = coordinator.transition(old, old, Action.INSPECT, 300L).invocation
        assertEquals(done.argumentsJson, inspected.argumentsJson)
        assertEquals(130L, inspected.completedAt)
        assertEquals(120L, inspected.startedAt)
    }

    @Test fun callbackCannotSubstituteExecutionToolOrArgumentsUnderTheSameOperation() {
        val current = pending()
        val other = coordinator.register(request("""{"a":9007199254740992,"b":2}"""), null).invocation
        assertEquals(current.operationId, other.operationId)
        for (callback in listOf(
            current.copy(localExecutionId = "different"),
            current.copy(toolName = "different"),
            current.copy(argumentsSha256 = other.argumentsSha256),
            current.copy(argumentsJson = other.argumentsJson),
            other,
        )) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                coordinator.transition(current, callback, Action.APPROVE, 110L)
            }
            assertEquals("TOOL_INVOCATION_IDENTITY_CONFLICT", error.message)
        }
    }

    @Test fun equivalentRegistrationAndRepeatedClaimNeverGiveTwoOwners() {
        val row = pending()
        val equivalent = coordinator.register(request("""{ "a":9007199254740993, "b":2 }"""), row)
        assertEquals(row, equivalent.invocation)
        val approved = coordinator.transition(row, equivalent.invocation, Action.APPROVE, 110L).invocation
        val claimed = coordinator.transition(approved, approved, Action.CLAIM, 120L)
        assertEquals(Decision.EXECUTE, claimed.decision)
        val running = claimed.invocation
        assertEquals(1L, running.executionAttempt)
        val duplicate = coordinator.transition(running, approved, Action.CLAIM, 130L)
        assertEquals(Decision.ALREADY_RUNNING, duplicate.decision)
        assertEquals(running, duplicate.invocation)
        val unknown = coordinator.transition(running, running, Action.RECOVER, 140L).invocation
        assertThrows(IllegalStateException::class.java) {
            coordinator.transition(unknown, running.copy(authorizationGeneration = "other"), Action.COMPLETE, 150L, "42")
        }
        val done = coordinator.transition(unknown, running, Action.COMPLETE, 150L, "42")
        assertEquals(Decision.REUSE, done.decision)
        assertEquals("42", done.invocation.resultJson)
        assertEquals(done, coordinator.transition(done.invocation, running, Action.COMPLETE, 160L, "42"))
    }
}
