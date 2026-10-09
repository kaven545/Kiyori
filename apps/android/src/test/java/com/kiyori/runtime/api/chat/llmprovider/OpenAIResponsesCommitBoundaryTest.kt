package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.ai.assistance.operit.data.model.ProviderExecutionEventEntity
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAIResponsesCommitBoundaryTest {
    private fun state() = OpenAIResponsesExecutionState.create(
        ProviderRequestContext("execution", "chat", 1L, 0, 0), "OPENAI", "fixture", 1L,
    )
    private fun payload(sequence: Long, type: String = "response.created") = JSONObject()
        .put("type", type).put("sequence_number", sequence).put("response_id", "r")
    private fun stored(event: OpenAIResponsesStreamEvent) = ProviderExecutionEventEntity(
        localExecutionId = "execution", remoteResponseId = event.remoteResponseId,
        sequenceNumber = event.sequenceNumber, eventType = event.type, payloadJson = event.payloadJson,
        payloadSha256 = MessageDigest.getInstance("SHA-256").digest(event.payloadJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }, receivedAt = 1L,
    )

    @Test
    fun candidateDoesNotAdvanceUntilWriterReturnsAndFailureRetainsCommittedState() = runBlocking {
        val state = state()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val pending = async {
            state.commitEvent(payload(1)) { event, candidate ->
                assertEquals(1L, candidate.lastAppliedSequence)
                assertEquals(-1L, state.lastAppliedSequence)
                entered.complete(Unit)
                release.await()
                ProviderEventAppendOutcome.Appended(stored(event))
            }
        }
        entered.await()
        assertEquals(-1L, state.lastAppliedSequence)
        release.complete(Unit)
        assertTrue(pending.await())
        assertEquals(1L, state.lastAppliedSequence)
        val before = state.toMessageProviderState(2L)
        try {
            state.commitEvent(payload(2, "response.function_call_arguments.delta").put("output_index", 0).put("delta", "secret")) { _, _ ->
                throw IllegalStateException("fixture-write-unknown")
            }
            throw AssertionError("Write failure was ignored")
        } catch (error: IllegalStateException) {
            assertEquals("fixture-write-unknown", error.message)
        }
        assertEquals(before, state.toMessageProviderState(2L))
    }

    @Test
    fun duplicateAndWrongReceiptCannotPublishOrCorruptCommittedCursor() = runBlocking {
        val state = state()
        var saved: ProviderExecutionEventEntity? = null
        assertFalse(state.commitEvent(payload(1)) { event, _ ->
            saved = stored(event)
            ProviderEventAppendOutcome.Duplicate(requireNotNull(saved))
        })
        assertEquals(1L, state.lastAppliedSequence)
        assertFalse(state.commitEvent(payload(1)) { _, _ -> ProviderEventAppendOutcome.Duplicate(requireNotNull(saved)) })
        assertEquals(1L, state.lastAppliedSequence)
        try {
            state.commitEvent(payload(2, "response.in_progress")) { event, _ ->
                ProviderEventAppendOutcome.Appended(stored(event).copy(localExecutionId = "other"))
            }
            throw AssertionError("Wrong receipt was accepted")
        } catch (_: IllegalArgumentException) { }
        assertEquals(1L, state.lastAppliedSequence)
    }

    @Test
    fun cancellationAndFailedTerminalDoNotLeakCandidateState() = runBlocking {
        val state = state()
        state.commitEvent(payload(1)) { event, _ -> ProviderEventAppendOutcome.Appended(stored(event)) }
        try {
            state.commitEvent(payload(2, "response.failed")) { _, candidate ->
                assertTrue(candidate.isTerminal)
                assertFalse(state.isTerminal)
                throw kotlinx.coroutines.CancellationException("fixture-cancel")
            }
            throw AssertionError("Cancellation was ignored")
        } catch (_: kotlinx.coroutines.CancellationException) { }
        assertEquals(1L, state.lastAppliedSequence)
        assertFalse(state.isTerminal)
        assertTrue(state.commitEvent(payload(2, "response.failed")) { event, _ -> ProviderEventAppendOutcome.Appended(stored(event)) })
        assertTrue(state.isTerminal)
        assertEquals(2L, state.lastAppliedSequence)
    }

    @Test
    fun concurrentCommitsSerializeAgainstTheSameCommittedOwner() = runBlocking {
        val state = state()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async {
            state.commitEvent(payload(1)) { event, _ ->
                entered.complete(Unit)
                release.await()
                ProviderEventAppendOutcome.Appended(stored(event))
            }
        }
        entered.await()
        val second = async {
            state.commitEvent(payload(2, "response.in_progress")) { event, candidate ->
                assertEquals(1L, state.lastAppliedSequence)
                assertEquals(2L, candidate.lastAppliedSequence)
                ProviderEventAppendOutcome.Appended(stored(event))
            }
        }
        kotlinx.coroutines.yield()
        assertEquals(-1L, state.lastAppliedSequence)
        release.complete(Unit)
        assertTrue(first.await())
        assertTrue(second.await())
        assertEquals(2L, state.lastAppliedSequence)
    }

    @Test
    fun sequenceCoercionAndWrongPayloadHashCannotAdvanceState() = runBlocking {
        val state = state()
        for (value in listOf<Any>(1.5, "1", java.math.BigDecimal("9223372036854775808"))) {
            try {
                state.parseEvent(payload(1).put("sequence_number", value))
                throw AssertionError("Invalid sequence accepted: $value")
            } catch (_: OpenAIResponsesProtocolException) { }
        }
        try {
            state.commitEvent(payload(1)) { event, _ ->
                ProviderEventAppendOutcome.Appended(stored(event).copy(payloadSha256 = "0".repeat(64)))
            }
            throw AssertionError("Wrong hash accepted")
        } catch (_: IllegalArgumentException) { }
        assertEquals(-1L, state.lastAppliedSequence)
    }

    @Test
    fun failedDeltaOnExistingItemCannotMutateCommittedArguments() = runBlocking {
        val state = state()
        state.commitEvent(payload(1)) { event, _ -> ProviderEventAppendOutcome.Appended(stored(event)) }
        val first = payload(2, "response.function_call_arguments.delta").put("output_index", 0).put("delta", "a")
        state.commitEvent(first) { event, _ -> ProviderEventAppendOutcome.Appended(stored(event)) }
        val before = state.toMessageProviderState(2L)
        try {
            state.commitEvent(payload(3, "response.function_call_arguments.delta").put("output_index", 0).put("delta", "b")) { _, candidate ->
                assertEquals("ab", org.json.JSONArray(candidate.toMessageProviderState(2L).outputItemsJson).getJSONObject(0).getString("arguments"))
                throw IllegalStateException("fixture-write-failed")
            }
            throw AssertionError("Write failure was ignored")
        } catch (_: IllegalStateException) { }
        assertEquals(before, state.toMessageProviderState(2L))
        assertEquals("a", org.json.JSONArray(state.toMessageProviderState(2L).outputItemsJson).getJSONObject(0).getString("arguments"))
    }
}
