package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResponsesToolCallAccumulatorTest {
    private fun item(id: String = "a", args: String = "", name: String = "lookup") =
        JSONObject().put("type", "function_call").put("id", "fc_$id")
            .put("call_id", id).put("name", name).put("arguments", args)

    private fun delta(value: String) = JSONObject().put("delta", value)
    private fun done(value: String) = JSONObject().put("arguments", value)
    private fun args(call: JSONObject) = call.getJSONObject("function").getString("arguments")

    @Test fun interleavedDeltasPreserveRepeatedCharactersAndOutputOrder() {
        val state = ResponsesToolCallAccumulator()
        state.item(3, item("b"))
        state.item(1, item("a"))
        state.arguments(1, delta("{\"text\":\""), false)
        state.arguments(3, delta("{\"number\":12}"), false)
        state.arguments(1, delta("ha"), false)
        state.arguments(1, delta("ha"), false)
        state.arguments(1, delta("\"}"), false)
        val calls = state.complete(null)
        assertEquals(listOf("a", "b"), calls.map { it.getString("id") })
        assertEquals("{\"text\":\"haha\"}", args(calls[0]))
        assertEquals("{\"number\":12}", args(calls[1]))
    }

    @Test fun itemDoneBeforeDeltasDoesNotDoubleAppendFinalArguments() {
        val state = ResponsesToolCallAccumulator()
        val full = "{\"text\":\"haha\"}"
        state.item(2, item(args = full))
        state.arguments(2, done(full), true)
        state.arguments(2, delta("{\"text\":\"ha"), false)
        state.arguments(2, delta("ha\"}"), false)
        assertEquals(full, args(state.complete(JSONArray().put(item(args = full))).single()))
    }

    @Test fun snapshotsCompletePartialDeltasAndAcceptEquivalentFormatting() {
        val state = ResponsesToolCallAccumulator()
        state.arguments(2, delta("{\"value\":"), false)
        state.item(2, item(args = "{\"value\":true}"))
        state.arguments(2, done("{ \"value\" : true }"), true)
        assertEquals(true, JSONObject(args(state.complete(null).single())).getBoolean("value"))
    }

    @Test fun terminalOnlyKeepsOriginalPositionsAndRejectsOmittedObservedCalls() {
        val state = ResponsesToolCallAccumulator()
        val output = JSONArray().put(JSONObject().put("type", "reasoning"))
            .put(item("a", "{}")).put(JSONObject().put("type", "message"))
            .put(item("b", "{}"))
        assertEquals(listOf(1, 3), state.complete(output).map { it.getInt("index") })
        val missing = ResponsesToolCallAccumulator()
        missing.item(1, item("a", "{}"))
        assertThrows(OpenAIResponsesProtocolException::class.java) { missing.complete(JSONArray()) }
    }

    @Test fun identityAndNameConflictsFailBeforeAnyCallIsReturned() {
        for (bad in listOf(item("b"), item(name = "different"), item().put("id", "other"))) {
            val state = ResponsesToolCallAccumulator()
            state.item(1, item())
            assertThrows(OpenAIResponsesProtocolException::class.java) { state.item(1, bad) }
        }
        val duplicate = ResponsesToolCallAccumulator()
        duplicate.item(1, item())
        assertThrows(OpenAIResponsesProtocolException::class.java) { duplicate.item(2, item()) }
        val duplicateTerminal = ResponsesToolCallAccumulator()
        assertThrows(OpenAIResponsesProtocolException::class.java) {
            duplicateTerminal.complete(JSONArray().put(item(args = "{}")).put(item(args = "{}")))
        }
    }

    @Test fun invalidOrMissingArgumentsDoNotBecomeEmptyObject() {
        for (bad in listOf("", "{", "[]", "null", "{} trailing", "{}{}")) {
            val state = ResponsesToolCallAccumulator()
            state.item(0, item("valid", "{}"))
            state.item(1, item("bad", bad))
            assertThrows(OpenAIResponsesProtocolException::class.java) { state.complete(null) }
        }
    }

    @Test fun divergentSnapshotsAndDeltasFailRatherThanCombiningDifferentCalls() {
        val state = ResponsesToolCallAccumulator()
        state.item(1, item(args = "{\"value\":1}"))
        assertThrows(OpenAIResponsesProtocolException::class.java) {
            state.arguments(1, done("{\"value\":2}"), true)
        }
        val deltaState = ResponsesToolCallAccumulator()
        deltaState.item(1, item(args = "{\"value\":1}"))
        deltaState.arguments(1, delta("{\"value\":2}"), false)
        assertThrows(OpenAIResponsesProtocolException::class.java) { deltaState.complete(null) }
    }

    @Test fun missingCallIdentityCannotBorrowItemIdentity() {
        val state = ResponsesToolCallAccumulator()
        state.item(1, item(args = "{}").apply { remove("call_id") })
        assertThrows(OpenAIResponsesProtocolException::class.java) { state.complete(null) }
    }

    @Test fun invalidIndicesAndFieldTypesAreRejected() {
        assertThrows(OpenAIResponsesProtocolException::class.java) {
            ResponsesToolCallAccumulator().item(-1, item())
        }
        assertThrows(OpenAIResponsesProtocolException::class.java) {
            ResponsesToolCallAccumulator().item(0, item().put("arguments", JSONObject()))
        }
    }
}
