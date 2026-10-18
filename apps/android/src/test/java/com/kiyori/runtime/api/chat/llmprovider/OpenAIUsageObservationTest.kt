package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OpenAIUsageObservationTest {
    @Test fun switchedModelsAndProtocolsKeepIndependentReportedDetailCoverage() {
        val accumulator = ProviderUsageAccumulator()
        accumulator.record("gpt-chat", ProviderUsageSnapshot("OPENAI_GENERIC:gpt-6.1-sol",
            com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            100, 20, 80, 0, 20, 12, ProviderCacheMetricState.REPORTED, ProviderUsageSource.PROVIDER,
            reasoningTokensReported = true, cacheWriteTokensReported = true))
        accumulator.record("deepseek-responses", ProviderUsageSnapshot("DEEPSEEK:deepseek-flash",
            com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_RESPONSES,
            200, 200, 0, 0, 10, 0, ProviderCacheMetricState.NOT_REPORTED, ProviderUsageSource.PROVIDER))
        accumulator.record("anthropic", ProviderUsageSnapshot("DEEPSEEK:deepseek-flash",
            com.ai.assistance.operit.data.model.ApiProtocol.ANTHROPIC_MESSAGES,
            100, 20, 60, 20, 5, 0, ProviderCacheMetricState.REPORTED, ProviderUsageSource.PROVIDER,
            cacheWriteTokensReported = true))
        val total = accumulator.aggregate()
        assertEquals(3, total.requestCount)
        assertEquals(400L, total.providerTotalInputTokens)
        assertEquals(35L, total.providerOutputTokens)
        assertEquals(435L, total.providerTotalTokens)
        assertEquals(12L, total.providerReasoningTokens)
        assertEquals(1, total.providerReasoningMetricRequestCount)
        assertEquals(2, total.providerCacheWriteMetricRequestCount)
        assertEquals(0.7, total.cacheHitRate!!, 0.000001)
    }
    @Test fun emptyAlternateProtocolDetailsAndWriteOnlyDoNotInventCacheReadOrHideReasoning() {
        val sample = OpenAIResponsesPayloadAdapter.parseUsageCounts(JSONObject("""{"input_tokens":100,
            "input_tokens_details":{},"prompt_tokens_details":{"cached_tokens":60,"cache_write_tokens":20},
            "output_tokens":15,"output_tokens_details":{"reasoning_tokens":12},
            "completion_tokens_details":{"reasoning_tokens":0}}"""))!!
        assertEquals(60, sample.cachedInputTokens)
        assertEquals(20, sample.cacheWriteTokens)
        assertEquals(20, sample.actualInputTokens)
        assertEquals(12, sample.reasoningTokens)
        val writeOnly = OpenAIResponsesPayloadAdapter.parseUsageCounts(JSONObject("""{"input_tokens":100,
            "input_tokens_details":{"cache_write_tokens":20},"output_tokens":15}"""))!!
        assertEquals(ProviderCacheMetricState.NOT_REPORTED, writeOnly.cacheMetricState)
        assertTrue(writeOnly.cacheWriteTokensReported)
    }

    @Test fun deepSeekAllProtocolsShareMappingAndOffRemovesStaleEffort() {
        for (responses in listOf(false, true)) {
            val p = ModelCapabilityResolver.resolve(
                if (responses) com.ai.assistance.operit.data.model.ApiProviderType.OPENAI_RESPONSES_GENERIC
                else com.ai.assistance.operit.data.model.ApiProviderType.OPENAI_GENERIC,
                "deepseek-v4.1-flash", "https://relay.example/v1/responses")
            assertEquals(listOf("low", "high", "max", "max", "max"), (1..5).map {
                ModelRequestCompiler.compile(p, UserExecutionIntent(true, it)).reasoningEffort!!.wireValue
            })
            assertEquals("none", ModelRequestCompiler.compile(p, UserExecutionIntent(false, 5)).reasoningEffort!!.wireValue)
        }
        val request = JSONObject("""{"reasoning_effort":"xhigh"}""")
        DeepSeekModelContract.applyChatReasoning(request, true, 2)
        assertEquals("high", request.getString("reasoning_effort"))
        DeepSeekModelContract.applyChatReasoning(request, false, 2)
        assertFalse(request.has("reasoning_effort"))
        assertEquals("disabled", request.getJSONObject("thinking").getString("type"))
    }
    @Test fun splitCumulativeUsagePreservesEveryFieldAndDoesNotAddSnapshots() {
        for (responses in listOf(false, true)) {
            val observation = OpenAIUsageObservation()
            val input = if (responses) "input_tokens" else "prompt_tokens"
            val output = if (responses) "output_tokens" else "completion_tokens"
            val inputDetails = if (responses) "input_tokens_details" else "prompt_tokens_details"
            val outputDetails = if (responses) "output_tokens_details" else "completion_tokens_details"
            observation.observe(JSONObject().put(input, 100).put(inputDetails, JSONObject().put("cached_tokens", 80)))
            observation.observe(JSONObject().put(output, 20).put(outputDetails, JSONObject().put("reasoning_tokens", 12)))
            val terminal = observation.observe(JSONObject().put(output, 25).put(inputDetails, JSONObject.NULL))!!
            assertEquals(100, terminal.totalInputTokens)
            assertEquals(80, terminal.cachedInputTokens)
            assertEquals(25, terminal.outputTokens)
            assertEquals(12, terminal.reasoningTokens)
            assertTrue(terminal.outputTokensReported)
            assertTrue(terminal.reasoningTokensReported)
            assertEquals(terminal, observation.observe(JSONObject()))
            observation.clear()
            assertNull(observation.observe(JSONObject().put(output, 10)))
        }
    }

    @Test fun invalidNewMetricCannotKeepOldReportedHitAndResetPreventsCrossRequestLeak() {
        val observation = OpenAIUsageObservation()
        observation.observe(JSONObject("""{"prompt_tokens":100,"prompt_cache_hit_tokens":80,"completion_tokens":20}"""))
        val invalid = observation.observe(JSONObject("""{"prompt_cache_hit_tokens":"invalid"}"""))!!
        assertEquals(ProviderCacheMetricState.INVALID, invalid.cacheMetricState)
        observation.clear()
        val next = observation.observe(JSONObject("""{"prompt_tokens":12,"completion_tokens":3}"""))!!
        assertEquals(0, next.cachedInputTokens)
        assertEquals(0, next.reasoningTokens)
        assertEquals(ProviderCacheMetricState.NOT_REPORTED, next.cacheMetricState)
    }
}
