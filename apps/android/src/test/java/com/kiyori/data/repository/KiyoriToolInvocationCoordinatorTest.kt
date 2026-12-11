package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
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
