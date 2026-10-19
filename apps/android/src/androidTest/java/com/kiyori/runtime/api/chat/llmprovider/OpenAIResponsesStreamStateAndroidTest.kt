package com.kiyori.runtime.api.chat.llmprovider

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.model.ProviderExecutionStatus
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenAIResponsesStreamStateAndroidTest {
    private val states = mutableListOf<OpenAIResponsesExecutionState>()
    @org.junit.After fun closeStates() { states.forEach { it.close() } }
    @Test
    fun createdOutputAndCompleted_advanceOneResponseToTerminalState() {
        val state = newState()

        apply(
            state,
            JSONObject()
                .put("type", "response.created")
                .put("sequence_number", 1)
                .put(
                    "response",
                    JSONObject()
                        .put("id", "resp-1")
                        .put("status", "in_progress"),
                ),
        )
        apply(
            state,
            JSONObject()
                .put("type", "response.output_item.done")
                .put("sequence_number", 2)
                .put("output_index", 0)
                .put(
                    "item",
                    JSONObject()
                        .put("type", "function_call")
                        .put("id", "item-1").put("call_id", "call-1")
                        .put("name", "read_file")
                        .put("arguments", """{"path":"a.txt"}"""),
                ),
        )
        apply(
            state,
            JSONObject()
                .put("type", "response.completed")
                .put("sequence_number", 3)
                .put(
                    "response",
                    JSONObject()
                        .put("id", "resp-1")
                        .put("status", "completed")
                        .put(
                            "output",
                            JSONArray().put(
                                JSONObject()
                                    .put("type", "function_call")
                                    .put("id", "item-1").put("call_id", "call-1")
                                    .put("name", "read_file")
                                    .put("arguments", """{"path":"a.txt"}"""),
                            ),
                        )
                        .put(
                            "usage",
                            JSONObject()
                                .put("input_tokens", 10)
                                .put("output_tokens", 4),
                        ),
                ),
        )

        assertEquals("resp-1", state.remoteResponseId)
        assertEquals(3L, state.lastAppliedSequence)
        assertEquals(ProviderExecutionStatus.COMPLETED, state.status)
        assertTrue(state.isTerminal)
        val persisted = state.toMessageProviderState(updatedAt = 2L)
        assertEquals("call-1", JSONArray(persisted.outputItemsJson).getJSONObject(0).getString("call_id"))
        assertEquals(10, JSONObject(persisted.usageJson!!).getInt("input_tokens"))
    }

    @Test
    fun sequenceGap_isRejectedBeforeCursorMoves() {
        val state = newState()
        apply(
            state,
            JSONObject()
                .put("type", "response.created")
                .put("sequence_number", 1)
                .put("response", JSONObject().put("id", "resp-1")),
        )

        val error =
            runCatching {
                apply(
                    state,
                    JSONObject()
                        .put("type", "response.output_text.delta")
                        .put("sequence_number", 3)
                        .put("delta", "late"),
                )
            }.exceptionOrNull()

        assertTrue(error is OpenAIResponsesProtocolException)
        assertEquals(1L, state.lastAppliedSequence)
        assertFalse(state.isTerminal)
    }

    private fun apply(
        state: OpenAIResponsesExecutionState,
        payload: JSONObject,
    ) {
        if (!payload.has("response") && !payload.has("response_id")) payload.put("response_id", state.remoteResponseId)
        kotlinx.coroutines.runBlocking {
            state.commitEvent(payload) { event, _ ->
                com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome.Appended(
                    com.ai.assistance.operit.data.model.ProviderExecutionEventEntity(
                        localExecutionId = state.localExecutionId, remoteResponseId = event.remoteResponseId,
                        sequenceNumber = event.sequenceNumber, eventType = event.type, payloadJson = event.payloadJson,
                        payloadSha256 = java.security.MessageDigest.getInstance("SHA-256").digest(event.payloadJson.toByteArray(Charsets.UTF_8))
                            .joinToString("") { "%02x".format(it) }, receivedAt = 1L,
                    )
                )
            }
        }
    }

    private fun newState(): OpenAIResponsesExecutionState =
        OpenAIResponsesExecutionState.create(
            requestContext =
                ProviderRequestContext(
                    localExecutionId = "exec-1",
                    chatId = "chat-1",
                    messageTimestamp = 100L,
                    variantIndex = 0,
                    hopOrdinal = 0,
                ),
            provider = "OPENAI_RESPONSES",
            modelName = "gpt-5.6-sol",
            createdAt = 1L,
        ).also(states::add)
}
