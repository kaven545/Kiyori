package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DeepSeekOutputLimitTest {
    @Test fun currentThinkingModelsUsePublishedLimitOnlyWhenUserHasNotSetOne() {
        for (model in listOf("deepseek-flash", "deepseek-v4-pro", "gateway/deepseek-v4-flash")) {
            for (responses in listOf(false, true)) {
                val field = if (responses) "max_output_tokens" else "max_tokens"
                val request = JSONObject()
                DeepSeekModelContract.applyThinkingOutputLimit(request, model, true, responses)
                assertEquals(393216, request.getInt(field))
                request.put(field, 8192)
                DeepSeekModelContract.applyThinkingOutputLimit(request, model, true, responses)
                assertEquals(8192, request.getInt(field))
            }
        }
    }

    @Test fun unknownAndLegacyModelsAndNonThinkingKeepTheirOwnContract() {
        for (model in listOf("deepseek-reasoner", "deepseek-chat", "custom-model", "gpt-example")) {
            val request = JSONObject()
            DeepSeekModelContract.applyThinkingOutputLimit(request, model, true, false)
            assertEquals(0, request.length())
        }
        val request = JSONObject()
        DeepSeekModelContract.applyThinkingOutputLimit(request, "deepseek-flash", false, false)
        assertEquals(0, request.length())
    }

    @Test fun lengthIsTypedFailureAndNeverSuccessfulCompletion() {
        val error = runCatching {
            OpenAIResponseTerminalPolicy.requireComplete(JSONObject().put("choices",
                JSONArray().put(JSONObject().put("finish_reason", "length"))), responses = false)
        }.exceptionOrNull()
        assertTrue(error is ModelOutputLimitException)
        assertTrue(IllegalStateException("wrapper", error).isModelOutputLimit())
        assertFalse(IllegalStateException("length in ordinary text").isModelOutputLimit())
    }
}
