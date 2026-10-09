package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OpenAIResponsesExecutionStateDeltaTest {
    private fun state() = OpenAIResponsesExecutionState.create(
        requestContext = ProviderRequestContext("execution", "chat", 1L, 0, 0),
        provider = "OPENAI", modelName = "fixture", createdAt = 1L,
    )

    private fun apply(state: OpenAIResponsesExecutionState, sequence: Long, type: String, configure: (JSONObject) -> Unit = {}) {
        val payload = JSONObject().put("type", type).put("sequence_number", sequence).put("response_id", "response")
        configure(payload)
        state.applyNewEvent(state.parseEvent(payload), payload)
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
        apply(state, 2, "response.function_call_arguments.delta") { it.put("output_index", 0).put("delta", "a") }
        apply(state, 3, "response.function_call_arguments.delta") { it.put("output_index", 0).put("delta", "a") }
        assertThrows(OpenAIResponsesProtocolException::class.java) {
            apply(state, 3, "response.function_call_arguments.delta") { it.put("output_index", 0).put("delta", "a") }
        }
        assertEquals("aa", org.json.JSONArray(state.toMessageProviderState(2L).outputItemsJson).getJSONObject(0).getString("arguments"))
        assertEquals(3L, state.lastAppliedSequence)
    }
}
