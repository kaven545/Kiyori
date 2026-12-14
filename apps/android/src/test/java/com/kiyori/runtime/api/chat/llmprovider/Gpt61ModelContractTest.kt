package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Gpt61ModelContractTest {
    @Test fun sol61UsesFiveDistinctEffortsOnOfficialAndCompatibleEndpoints() {
        for (endpoint in listOf("https://api.openai.com/v1/responses", "https://example.test/v1/responses")) {
            val profile = ModelCapabilityResolver.resolve(ApiProviderType.OPENAI_RESPONSES, "gpt-6.1-sol", endpoint)
            assertEquals(listOf("low", "medium", "high", "xhigh", "max"), (1..5).map {
                ModelRequestCompiler.compile(profile, UserExecutionIntent(true, it)).reasoningEffort?.wireValue
            })
            assertFalse(profile.supportsDisabledThinking)
            assertThrows(IllegalArgumentException::class.java) {
                ModelRequestCompiler.compile(profile, UserExecutionIntent(false, 3))
            }
            assertEquals(ReasoningSummaryCapability.OPENAI_AUTO, profile.reasoningSummary)
            assertEquals(ReasoningReplayCapability.OPENAI_ENCRYPTED_CONTENT, profile.reasoningReplay)
            assertEquals(
                endpoint.contains("api.openai.com"),
                profile.executionPersistence == ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME,
            )
        }
    }

    @Test fun chatRejectsToolsBeforeSubmissionAndUsesCompletionLimit() {
        val profile = ModelCapabilityResolver.resolve(ApiProviderType.OPENAI, "gpt-6.1-sol", "https://example.test/v1/chat/completions")
        val request = JSONObject("""{"max_tokens":8192,"temperature":1,"top_p":0.9}""")
        OpenAIModelRequestConstraints.apply(request, profile)
        assertFalse(request.has("temperature"))
        assertFalse(request.has("max_tokens"))
        assertEquals(8192, request.getInt("max_completion_tokens"))
        assertThrows(IllegalArgumentException::class.java) {
            OpenAIModelRequestConstraints.apply(JSONObject("""{"tools":[{"type":"function"}]}"""), profile)
        }
    }

    @Test fun responsesCacheReadAndWriteEnterProviderStatisticsWithoutDoubleCounting() {
        val parsed = OpenAIResponsesPayloadAdapter.parseUsageCounts(JSONObject("""
            {"input_tokens":12000,"prompt_tokens_details":{},"input_tokens_details":{"cached_tokens":8000,"cache_write_tokens":3000},
             "output_tokens":200,"output_tokens_details":{"reasoning_tokens":150}}
        """.trimIndent()))!!
        val snapshot = ProviderUsageSnapshot(
            providerModel = "OPENAI_RESPONSES:gpt-6.1-sol",
            protocol = com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_RESPONSES,
            totalInputTokens = parsed.totalInputTokens.toLong(), uncachedInputTokens = parsed.actualInputTokens.toLong(),
            cacheReadTokens = parsed.cachedInputTokens.toLong(), cacheWriteTokens = parsed.cacheWriteTokens.toLong(),
            outputTokens = parsed.outputTokens.toLong(), reasoningTokens = parsed.reasoningTokens.toLong(),
            source = ProviderUsageSource.PROVIDER, cacheMetricState = parsed.cacheMetricState,
        )
        val aggregate = snapshot.toProviderUsageAggregate()
        assertEquals(8000.0 / 12000, aggregate.cacheHitRate!!, 0.000001)
        assertEquals(1000L, aggregate.providerUncachedInputTokens)
        assertEquals(3000L, aggregate.providerCacheWriteTokens)
        assertEquals(150L, aggregate.providerReasoningTokens)
    }
}
