package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEventEntity
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAIResponsesCommitBoundaryTest {
    private val states = mutableListOf<OpenAIResponsesExecutionState>()
    @org.junit.After fun closeStates() { states.forEach { it.close() } }
    private fun state() = OpenAIResponsesExecutionState.create(
        ProviderRequestContext("execution", "chat", 1L, 0, 0), "OPENAI", "fixture", 1L,
    ).also(states::add)
    private fun payload(sequence: Long, type: String = "response.created") = JSONObject()
        .put("type", type).put("sequence_number", sequence).put("response_id", "r")
        .put("response", JSONObject().put("id", "r"))
    private fun stored(event: OpenAIResponsesStreamEvent) = ProviderExecutionEventEntity(
        localExecutionId = "execution", remoteResponseId = event.remoteResponseId,
        sequenceNumber = event.sequenceNumber, eventType = event.type, payloadJson = event.payloadJson,
        payloadSha256 = MessageDigest.getInstance("SHA-256").digest(event.payloadJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }, receivedAt = 1L,
    )

    @Test
    fun committedCountsMatchWriterSnapshotAndDoNotRepeatOnDuplicates() = runBlocking {
        val live = state()
        val created = """{"type":"response.created","sequence_number":1,"response":{"id":"r","usage":{"input_tokens":80,"input_tokens_details":{"cached_tokens":41}}}}"""
        val progress = """{"type":"response.in_progress","sequence_number":2,"response":{"id":"r","usage":{"output_tokens":9}}}"""
        val failed = """{"type":"response.failed","sequence_number":3,"response":{"id":"r","usage":{"output_tokens":11}}}"""
        lateinit var saved: ProviderExecutionEventEntity
        suspend fun commit(raw: String) = live.commitRawEvent(raw) { event, candidate ->
            assertEquals(80, JSONObject(requireNotNull(candidate.usageJson)).getInt("input_tokens"))
            saved = stored(event)
            ProviderEventAppendOutcome.Appended(saved)
        }.projection
        assertEquals(41, commit(created).getJSONObject("usage").getInt("cachedInputTokens"))
        assertEquals(9, commit(progress).getJSONObject("usage").getInt("outputTokens"))
        val duplicate = live.commitRawEvent(progress) { _, _ -> ProviderEventAppendOutcome.Duplicate(saved) }
        assertFalse(duplicate.projection.has("usage"))
        val terminal = commit(failed)
        assertTrue(terminal.getBoolean("generationFailed"))
        val counts = terminal.getJSONObject("usage")
        assertEquals(41, counts.getInt("cachedInputTokens"))
        assertEquals(80, counts.getInt("totalInputTokens"))
        assertEquals(11, counts.getInt("outputTokens"))
        assertEquals(11, JSONObject(requireNotNull(live.usageJson)).getInt("output_tokens"))
    }

    @Test
    fun badWireBytesCannotAdvanceTheLastConfirmedSequence() = runBlocking {
        val created = payload(1).toString()
        val terminal = payload(2, "response.completed").toString()
        val bytes = "data: $created\r\n\r\ndata: $terminal".toByteArray() +
            byteArrayOf(0xff.toByte()) + "\n\n".toByteArray()
        val live = state()
        var writes = 0
        ServerSentEventReader.strictUtf8(bytes.inputStream()).use { stream ->
            val reader = ServerSentEventReader(stream, OpenAIResponsesExecutionState.MAX_EVENT_BYTES)
            try {
                while (true) {
                    val raw = reader.readData() ?: throw AssertionError("Malformed terminal reached EOF")
                    live.commitRawEvent(raw) { event, _ ->
                        writes++
                        assertEquals(created, event.payloadJson)
                        ProviderEventAppendOutcome.Appended(stored(event))
                    }
                }
            } catch (_: java.nio.charset.CharacterCodingException) {
                assertEquals(1, writes)
                assertEquals(1L, live.lastAppliedSequence)
                assertFalse(live.isTerminal)
            }
        }
    }

    @Test
    fun sseLimitAndNativeLimitAgreeOnExactPayloadAndFirstExtraByte() = runBlocking {
        val body = """{"type":"response.created","sequence_number":1,"response":{"id":"r"},"note":"中😀"}"""
        val limit = OpenAIResponsesExecutionState.MAX_EVENT_BYTES
        val exact = body + " ".repeat(limit - body.toByteArray(Charsets.UTF_8).size)
        val reader = ServerSentEventReader("data: $exact\n\ndata: $exact \n\n".reader().buffered(), limit)
        val raw = requireNotNull(reader.readData())
        assertTrue(state().commitRawEvent(raw) { event, _ ->
            ProviderEventAppendOutcome.Appended(stored(event))
        }.appended)
        assertThrows(ServerSentEventLimitException::class.java) { reader.readData() }
        try {
            state().commitRawEvent("$raw ") { _, _ -> throw AssertionError("Oversized event reached writer") }
            throw AssertionError("Native limit did not match reader limit")
        } catch (_: OpenAIResponsesProtocolException) { }
    }

    @Test
    fun writerBindsTheJoinedSseDataBeforeJsonNormalization() = runBlocking {
        val first = """ {"type":"response.created", "sequence_number":1, """
        val last = """  "response":{"id":"r","metadata":{"trace":"中😀","value":1.200e+2}}}  """
        val reader = ServerSentEventReader("data: $first\r\ndata: $last\r\n\r\n".reader().buffered(3))
        val raw = requireNotNull(reader.readData())
        assertEquals("$first\n$last", raw)
        val live = state()
        lateinit var saved: ProviderExecutionEventEntity
        val result = live.commitRawEvent(raw) { event, _ ->
            assertEquals(raw, event.payloadJson)
            saved = stored(event)
            ProviderEventAppendOutcome.Appended(saved)
        }
        assertTrue(result.appended)
        try {
            live.commitRawEvent(raw.trim()) { _, _ -> ProviderEventAppendOutcome.Duplicate(saved) }
            throw AssertionError("A different representation matched the original receipt")
        } catch (_: IllegalArgumentException) { }
        assertEquals(1L, live.lastAppliedSequence)
    }

    @Test
    fun decimalSequenceCannotBecomeAnIntegerBeforeProtocolValidation() = runBlocking {
        val raw = """{"type":"response.created","sequence_number":1.0,"response":{"id":"r"}}"""
        try {
            state().commitRawEvent(raw) { _, _ -> throw AssertionError("Decimal sequence reached writer") }
            throw AssertionError("Decimal sequence accepted")
        } catch (_: OpenAIResponsesProtocolException) { }
    }

    @Test
    fun recoveryValidatesEveryReceiptAndChecksFinalCursorBeforeContinuing() = runBlocking {
        val history = mutableListOf<ProviderExecutionEventEntity>()
        val live = state()
        for (sequence in 0L..64L) {
            val raw = if (sequence == 0L) payload(sequence) else {
                payload(sequence, "response.output_text.delta")
                    .put("item_id", "m").put("output_index", 0).put("content_index", 0).put("delta", "中😀")
            }
            live.commitEvent(raw) { event, _ ->
                ProviderEventAppendOutcome.Appended(stored(event).also(history::add))
            }
        }
        val execution = ProviderExecutionEntity(
            localExecutionId = "execution", chatId = "chat", messageTimestamp = 1L,
            variantIndex = 0, hopOrdinal = 0, provider = "OPENAI", modelName = "fixture",
            transportKind = "RESPONSES", requestFingerprint = "fixture", status = "IN_PROGRESS",
            remoteResponseId = "r", lastAppliedSequence = 64L, createdAt = 1L, updatedAt = 2L,
        )
        val corrupt = history.toMutableList()
        corrupt[32] = corrupt[32].copy(payloadSha256 = "0".repeat(64))
        assertThrows(IllegalStateException::class.java) {
            OpenAIResponsesExecutionState.restore(execution, corrupt)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenAIResponsesExecutionState.restore(execution, history.dropLast(1))
        }
        OpenAIResponsesExecutionState.restore(execution, history).use { restored ->
            assertEquals(live.toMessageProviderState(2L), restored.toMessageProviderState(2L))
            val next = payload(65, "response.output_text.delta")
                .put("item_id", "m").put("output_index", 0).put("content_index", 0).put("delta", "next")
            val result = restored.commitProjectedEvent(next) { event, _ ->
                ProviderEventAppendOutcome.Appended(stored(event))
            }
            assertEquals("next", result.projection.getJSONObject("update").getString("textDelta"))
        }
    }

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
            state.commitEvent(payload(2, "response.output_text.delta").put("output_index", 0).put("item_id", "m").put("content_index", 0).put("delta", "secret")) { _, _ ->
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
        try {
            state.commitEvent(payload(2, "response.failed")) { _, _ -> throw AssertionError("Closed stream reached writer") }
            throw AssertionError("Cancelled candidate was retried")
        } catch (_: OpenAIResponsesProtocolException) { }
        val recovered = state()
        recovered.commitEvent(payload(1)) { event, _ -> ProviderEventAppendOutcome.Duplicate(stored(event)) }
        assertTrue(recovered.commitEvent(payload(2, "response.failed")) { event, _ -> ProviderEventAppendOutcome.Appended(stored(event)) })
        assertTrue(recovered.isTerminal)
        assertEquals(2L, recovered.lastAppliedSequence)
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
                state().commitEvent(payload(1).put("sequence_number", value)) { _, _ -> throw AssertionError("Malformed event reached writer") }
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
        state.commitEvent(payload(2, "response.output_item.added").put("output_index", 0).put("item", JSONObject()
            .put("type", "function_call").put("id", "item").put("call_id", "call").put("name", "echo").put("arguments", ""))) {
            event, _ -> ProviderEventAppendOutcome.Appended(stored(event))
        }
        val first = payload(3, "response.function_call_arguments.delta").put("output_index", 0).put("item_id", "item").put("delta", "a")
        state.commitEvent(first) { event, _ -> ProviderEventAppendOutcome.Appended(stored(event)) }
        val before = state.toMessageProviderState(2L)
        try {
            state.commitEvent(payload(4, "response.function_call_arguments.delta").put("output_index", 0).put("item_id", "item").put("delta", "b")) { _, candidate ->
                assertEquals("ab", org.json.JSONArray(candidate.toMessageProviderState(2L).outputItemsJson).getJSONObject(0).getString("arguments"))
                throw IllegalStateException("fixture-write-failed")
            }
            throw AssertionError("Write failure was ignored")
        } catch (_: IllegalStateException) { }
        assertEquals(before, state.toMessageProviderState(2L))
        assertEquals("a", org.json.JSONArray(state.toMessageProviderState(2L).outputItemsJson).getJSONObject(0).getString("arguments"))
    }
}
