package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OpenAIResponsesExecutionStateDeltaTest {
    private val states = mutableListOf<OpenAIResponsesExecutionState>()
    @org.junit.After fun closeStates() { states.forEach { it.close() } }
    private fun state() = OpenAIResponsesExecutionState.create(
        requestContext = ProviderRequestContext("execution", "chat", 1L, 0, 0),
        provider = "OPENAI", modelName = "fixture", createdAt = 1L,
    ).also(states::add)

    private fun apply(state: OpenAIResponsesExecutionState, sequence: Long, type: String, configure: (JSONObject) -> Unit = {}) {
        val payload = JSONObject().put("type", type).put("sequence_number", sequence).put("response_id", "response")
        configure(payload)
        kotlinx.coroutines.runBlocking {
            state.commitEvent(payload) { event, _ ->
                com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome.Appended(
                    com.ai.assistance.operit.data.model.ProviderExecutionEventEntity(
                        localExecutionId = "execution", remoteResponseId = event.remoteResponseId,
                        sequenceNumber = event.sequenceNumber, eventType = event.type, payloadJson = event.payloadJson,
                        payloadSha256 = java.security.MessageDigest.getInstance("SHA-256").digest(event.payloadJson.toByteArray(Charsets.UTF_8))
                            .joinToString("") { "%02x".format(it) }, receivedAt = 1L,
                    )
                )
            }
        }
    }

    @Test
    fun repeatedDeltasRemainExactInPersistedRecoverySnapshot() {
        val state = state()
        apply(state, 1, "response.created") { it.put("response", JSONObject().put("id", "response")) }
        apply(state, 2, "response.output_item.added") {
            it.put("output_index", 0).put("item", JSONObject().put("type", "function_call")
                .put("id", "item").put("call_id", "call").put("name", "echo").put("arguments", ""))
        }
        for ((offset, delta) in listOf("{\"text\":\"", "ha", "ha", "\"}").withIndex()) {
            apply(state, offset + 3L, "response.function_call_arguments.delta") {
                it.put("output_index", 0).put("item_id", "item").put("delta", delta)
            }
        }
        val output = org.json.JSONArray(state.toMessageProviderState(2L).outputItemsJson)
        assertEquals("{\"text\":\"haha\"}", output.getJSONObject(0).getString("arguments"))
    }

    @Test
    fun deltaEqualToExistingPrefixIsAppendedAndReplayedSequenceCannotAppendAgain() {
        val state = state()
        apply(state, 1, "response.created") { it.put("response", JSONObject().put("id", "response")) }
        apply(state, 2, "response.output_item.added") {
            it.put("output_index", 0).put("item", JSONObject().put("type", "function_call")
                .put("id", "item").put("call_id", "call").put("name", "echo").put("arguments", ""))
        }
        apply(state, 3, "response.function_call_arguments.delta") { it.put("output_index", 0).put("item_id", "item").put("delta", "a") }
        apply(state, 4, "response.function_call_arguments.delta") { it.put("output_index", 0).put("item_id", "item").put("delta", "a") }
        assertThrows(IllegalStateException::class.java) {
            apply(state, 4, "response.function_call_arguments.delta") { it.put("output_index", 0).put("item_id", "item").put("delta", "a") }
        }
        assertEquals("aa", org.json.JSONArray(state.toMessageProviderState(2L).outputItemsJson).getJSONObject(0).getString("arguments"))
        assertEquals(4L, state.lastAppliedSequence)
    }
}
