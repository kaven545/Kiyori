package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.api.chat.llmprovider.AnthropicUsagePayloadAdapter
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.feature.chat.components.style.input.common.resolveThinkingTierOptions
import com.kiyori.runtime.api.chat.GenerationSpeedTracker
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderAdaptationHardeningTest {
    @Test
    fun latestGpt6FamilyResolvesOrthogonalCapabilitiesAndTimeouts() {
        for (model in listOf("gpt-6", "gpt-6-sol", "gpt-6.1-terra", "gpt-6.2-astra", "gpt-6.2-sol", "gpt-6.3-astra")) {
            val profile = ModelCapabilityResolver.resolve(
                providerType = ApiProviderType.OPENAI_RESPONSES_GENERIC,
                modelName = model,
                apiEndpoint = "https://pipio.io/v1/responses",
            )
            assertTrue(model, profile.constrainedSampling)
            assertFalse(model, profile.supportsDisabledThinking)
            assertEquals(model, ReasoningReplayCapability.OPENAI_ENCRYPTED_CONTENT, profile.reasoningReplay)
            assertEquals(model, ToolSchemaCapability.STRICT_WHEN_SCHEMA_COMPATIBLE, profile.toolSchema)
            assertEquals(model, ExecutionPersistenceCapability.RESPONSES_AT_MOST_ONCE, profile.executionPersistence)
            assertEquals(model, ToolDiscoveryCapability.EAGER_ONLY, profile.toolDiscovery)
            assertEquals(model, 5, profile.distinctSupportedEfforts.size)
            assertEquals(180L, profile.readTimeoutSecondsFor(true, 1))
            assertEquals(240L, profile.readTimeoutSecondsFor(true, 3))
            assertEquals(360L, profile.readTimeoutSecondsFor(true, 4))
            assertEquals(360L, profile.readTimeoutSecondsFor(true, 5))
        }
    }

    @Test
    fun thinkingTierOptionsMatchRealModelCapabilities() {
        val dsProfile = ModelCapabilityResolver.resolve(
            providerType = ApiProviderType.DEEPSEEK,
            modelName = "deepseek-v4.1-flash-1017",
            apiEndpoint = "https://sekirocloud.shop/v1/chat/completions",
        )
        val dsTiers = resolveThinkingTierOptions(dsProfile)
        assertEquals(
            listOf(ReasoningEffortValue.LOW, ReasoningEffortValue.HIGH, ReasoningEffortValue.MAX),
            dsTiers.map { it.effort },
        )
        assertEquals(listOf(1, 2, 3), dsTiers.map { it.canonicalLevel })

        val gpt4o = ModelCapabilityResolver.resolve(
            providerType = ApiProviderType.OPENAI_GENERIC,
            modelName = "gpt-4o",
            apiEndpoint = "https://relay.example/v1/chat/completions",
        )
        assertTrue(resolveThinkingTierOptions(gpt4o).isEmpty())

        val gpt63 = ModelCapabilityResolver.resolve(
            providerType = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            modelName = "gpt-6.3-astra",
            apiEndpoint = "https://sekirocloud.shop/v1/responses",
        )
        assertEquals(5, resolveThinkingTierOptions(gpt63).size)
    }

    @Test
    fun strictNullableToolSchemaSupportsOptionalParametersArraysAndEnums() {
        val provider = OpenAIResponsesProvider(
            responsesApiEndpoint = "https://pipio.io/v1/responses",
            apiKeyProvider = SingleApiKeyProvider("test-key"),
            modelName = "gpt-6.2-astra",
            client = OkHttpClient(),
            responsesProviderType = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            capabilityProviderType = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            enableToolCall = true,
        )
        val tools = provider.buildToolDefinitions(
            listOf(
                ToolPrompt(
                    name = "search_files",
                    description = "Search workspace files",
                    parametersStructured = listOf(
                        ToolParameterSchema(name = "query", type = "string", description = "Query", required = true),
                        ToolParameterSchema(
                            name = "mode",
                            type = "string",
                            description = "Mode",
                            required = false,
                            enumValues = listOf("regex", "literal"),
                        ),
                        ToolParameterSchema(
                            name = "paths",
                            type = "array",
                            description = "Optional paths",
                            required = false,
                            itemType = "string",
                        ),
                    ),
                )
            )
        )
        val fn = tools.getJSONObject(0).getJSONObject("function")
        assertTrue(fn.getBoolean("strict"))
        val params = fn.getJSONObject("parameters")
        assertFalse(params.getBoolean("additionalProperties"))
        val required = params.getJSONArray("required")
        assertEquals(3, required.length())
        val props = params.getJSONObject("properties")
        assertEquals("string", props.getJSONObject("query").getString("type"))
        val modeType = props.getJSONObject("mode").getJSONArray("type")
        assertEquals("string", modeType.getString(0))
        assertEquals("null", modeType.getString(1))
        val modeEnum = props.getJSONObject("mode").getJSONArray("enum")
        assertEquals("regex", modeEnum.getString(0))
        assertEquals("literal", modeEnum.getString(1))
        assertTrue(modeEnum.isNull(2))
        assertEquals("string", props.getJSONObject("paths").getJSONObject("items").getString("type"))
    }

    @Test
    fun anthropicUsageAdapterParsesDeepSeekThinkingTokens() {
        val parsed = AnthropicUsagePayloadAdapter.parse(
            JSONObject(
                """
                {
                  "input_tokens": 120,
                  "cache_read_input_tokens": 800,
                  "output_tokens": 95,
                  "output_tokens_details": {"thinking_tokens": 64}
                }
                """.trimIndent()
            )
        )
        assertNotNull(parsed)
        assertEquals(120, parsed!!.uncachedInputTokens)
        assertEquals(800, parsed.cachedInputTokens)
        assertEquals(95, parsed.outputTokens)
        assertEquals(64, parsed.reasoningTokens)
        assertEquals(ProviderCacheMetricState.REPORTED, parsed.cacheMetricState)
    }

    @Test
    fun retryPolicyParsesRetryAfterAndRelayDiagnosticHints() {
        assertEquals(5_000L, LlmRetryPolicy.parseRetryAfterMs("5"))
        assertEquals(30_000L, LlmRetryPolicy.parseRetryAfterMs("120"))
        assertEquals(1_000L, LlmRetryPolicy.parseRetryAfterMs("0.1"))
        assertEquals(5_000L, LlmRetryPolicy.nextDelayMs(1, retryAfterMs = 5_000L))
        assertEquals(8_000L, LlmRetryPolicy.nextDelayMs(4, retryAfterMs = 2_000L))
        assertNotNull(LlmRetryPolicy.formatRelayDiagnosticHint(401, "INVALID_API_KEY"))
        assertNotNull(LlmRetryPolicy.formatRelayDiagnosticHint(403, "This group does not allow /v1/messages dispatch"))
        assertNotNull(LlmRetryPolicy.formatRelayDiagnosticHint(400, "Unsupported parameter: background"))
        assertNotNull(LlmRetryPolicy.formatRelayDiagnosticHint(503, "model_not_found no distributor"))
    }

    @Test
    fun modelListMetadataExtractsContextOutputModalitiesEffortsAndEndpoints() {
        val dsOption = ModelListFetcher.parseOpenAiModelMetadata(
            id = "deepseek-flash",
            modelObj = JSONObject(
                """
                {
                  "id": "deepseek-flash",
                  "display_name": "DeepSeek-V4.1-Flash",
                  "context_window": 1048576,
                  "max_output_tokens": 393216,
                  "input_modalities": ["text", "image"],
                  "effort": {"supported_levels": ["low", "high", "max"]}
                }
                """.trimIndent()
            ),
        )
        assertEquals("DeepSeek-V4.1-Flash", dsOption.name)
        assertEquals(1_048_576, dsOption.contextWindow)
        assertEquals(393_216, dsOption.maxOutputTokens)
        assertEquals(listOf("text", "image"), dsOption.inputModalities)
        assertEquals(listOf("low", "high", "max"), dsOption.supportedEfforts)

        val pipioOption = ModelListFetcher.parseOpenAiModelMetadata(
            id = "gpt-6.2-astra",
            modelObj = JSONObject(
                """
                {
                  "id": "gpt-6.2-astra",
                  "supported_endpoint_types": ["openai", "openai-response"]
                }
                """.trimIndent()
            ),
        )
        assertEquals("gpt-6.2-astra", pipioOption.name)
        assertEquals(listOf("openai", "openai-response"), pipioOption.supportedEndpointTypes)
    }

    @Test
    fun pureToolCallStreamingRecordsRealFirstOutputLatencyAndSpeed() {
        var now = 0L
        val tracker = GenerationSpeedTracker(streaming = true) { now }
        now = 1_500L
        assertNull(tracker.onTokens(5))
        now = 3_500L
        val mid = tracker.onTokens(45)
        assertNotNull(mid)
        assertEquals(1_500L, mid!!.firstOutputLatencyMs)
        assertEquals(22.5, mid.tokensPerSecond!!, 0.01)
        tracker.stop()
        val final = tracker.complete(
            ProviderUsageSnapshot(
                providerModel = "OPENAI_RESPONSES_GENERIC:gpt-6.2-astra",
                protocol = ApiProtocol.OPENAI_RESPONSES,
                totalInputTokens = 1000,
                uncachedInputTokens = 200,
                cacheReadTokens = 800,
                cacheWriteTokens = 0,
                outputTokens = 100,
                reasoningTokens = 40,
                cacheMetricState = ProviderCacheMetricState.REPORTED,
                source = ProviderUsageSource.PROVIDER,
            )
        )
        assertNotNull(final)
        assertEquals(50.0, final!!.tokensPerSecond!!, 0.01)
        assertEquals(1_500L, final.firstOutputLatencyMs)
    }

    @Test
    fun responsesCompilerSupportsSessionCacheKeyAndEncryptedReasoningOptOut() {
        val source = JSONObject("""{"messages":[{"role":"system","content":"stable"},{"role":"user","content":"hi"}]}""")
        val defaultA = OpenAIResponsesModelCompiler.compile(
            source = JSONObject(source.toString()),
            provider = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            identity = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            model = "gpt-6.2-astra",
            endpoint = "https://pipio.io/v1/responses",
            intent = UserExecutionIntent(enableThinking = true, thinkingQualityLevel = 3),
            stream = true,
            toolCallEnabled = true,
            sessionCacheKey = "chat-alpha",
            disableEncryptedReasoning = false,
        )
        val defaultB = OpenAIResponsesModelCompiler.compile(
            source = JSONObject(source.toString()),
            provider = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            identity = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            model = "gpt-6.2-astra",
            endpoint = "https://pipio.io/v1/responses",
            intent = UserExecutionIntent(enableThinking = true, thinkingQualityLevel = 3),
            stream = true,
            toolCallEnabled = true,
            sessionCacheKey = "chat-beta",
            disableEncryptedReasoning = true,
        )
        assertEquals("reasoning.encrypted_content", defaultA.getJSONArray("include").getString(0))
        assertFalse(defaultB.has("include"))
        assertTrue(defaultA.getString("prompt_cache_key") != defaultB.getString("prompt_cache_key"))
    }
}
