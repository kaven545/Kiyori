package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType
import com.google.gson.JsonParser
import com.kiyori.platform.util.ChatMarkupRegex
import java.io.File
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 同一夹具由 Kotlin 原 owner、Rust 和真实 Flutter FFI 消费，不请求供应商网络。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ResponsesCompilerSharedParityTest {
    private fun fixtures(): JSONObject {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "toolchains.json").isFile }
        return JSONObject(File(root, "tools/android/test/responses_compiler_parity.json").readText(Charsets.UTF_8))
    }

    private fun providerType(case: JSONObject): ApiProviderType =
        if (case.getBoolean("generic")) ApiProviderType.OPENAI_RESPONSES_GENERIC else ApiProviderType.OPENAI_RESPONSES

    private fun profile(case: JSONObject): ModelCapabilityProfile = ModelCapabilityResolver.resolve(
        providerType(case), case.getString("model"), case.getString("endpoint"),
        if (case.getBoolean("deepseek")) ApiProviderType.DEEPSEEK else providerType(case),
    )

    private fun provider(model: String, enabled: Boolean) = OpenAIResponsesProvider(
        responsesApiEndpoint = "https://fixture.invalid/v1/responses",
        apiKeyProvider = SingleApiKeyProvider("fixture-no-network"),
        modelName = model, client = OkHttpClient(), enableToolCall = enabled,
    )

    private fun assertJson(name: String, expected: JSONObject, actual: JSONObject) {
        assertEquals(name, JsonParser.parseString(expected.toString()), JsonParser.parseString(actual.toString()))
    }

    @Test
    fun originalCapabilityResolverMatchesSharedModelAndEndpointCases() {
        val cases = fixtures().getJSONArray("profile_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val profile = profile(case)
            val actual = JSONObject()
                .put("profile_id", profile.profileId).put("model_family", profile.modelFamily)
                .put("mapping", JSONArray(profile.qualityLevelToReasoningEffort.map { it.wireValue }))
                .put("official", profile.providerContractAuthority == ProviderContractAuthority.OPENAI_OFFICIAL)
                .put("plain", case.getBoolean("deepseek") || DeepSeekModelContract.applies(providerType(case), case.getString("model")))
                .put("constrained", profile.constrainedSampling)
                .put("disabled", profile.supportsDisabledThinking)
                .put("summary", profile.reasoningSummary == ReasoningSummaryCapability.OPENAI_AUTO)
                .put("replay", profile.reasoningReplay == ReasoningReplayCapability.OPENAI_ENCRYPTED_CONTENT)
                .put("background", profile.executionPersistence == ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME)
                .put("namespace", profile.promptCacheNamespace ?: JSONObject.NULL)
                .put("strict", profile.toolSchema == ToolSchemaCapability.STRICT_WHEN_SCHEMA_COMPATIBLE)
                .put("search", profile.toolDiscovery == ToolDiscoveryCapability.OPENAI_TOOL_SEARCH)
            assertJson(case.getString("name"), case.getJSONObject("expected"), actual)
        }
        assertEquals(50, cases.length())
    }

    @Test
    fun originalProviderCacheKeyMatchesSharedStableAnchors() {
        val cases = fixtures().getJSONArray("cache_key_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val actual = provider(case.getString("model"), case.getBoolean("enabled")).buildPromptCacheKey(
                case.getJSONArray("messages"), case.optJSONArray("tools")?.toString(), case.getString("namespace"),
            )
            assertEquals(case.getString("name"), if (case.isNull("expected")) null else case.getString("expected"), actual)
        }
        assertEquals(8, cases.length())
    }

    @Test
    fun originalRequestComponentsMatchUnifiedCompilerWithoutMutatingHistory() {
        val cases = fixtures().getJSONArray("pipeline_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val original = case.getJSONObject("source").toString()
            val source = JSONObject(original)
            val profile = profile(case)
            val intent = UserExecutionIntent(case.getBoolean("thinking"), case.getInt("quality"))
            if (!case.isNull("error")) {
                assertThrows(case.getString("name"), IllegalArgumentException::class.java) {
                    ModelRequestCompiler.compile(profile, intent)
                }
                continue
            }
            if (!intent.enableThinking) {
                val messages = source.optJSONArray("messages") ?: JSONArray()
                for (messageIndex in 0 until messages.length()) {
                    val message = messages.getJSONObject(messageIndex)
                    when (val content = message.opt("content")) {
                        is String -> message.put("content", ChatMarkupRegex.removeOpenAiResponsesReasoningMeta(content))
                        is JSONArray -> for (partIndex in 0 until content.length()) {
                            val part = content.optJSONObject(partIndex) ?: continue
                            if (part.opt("text") is String) part.put("text", ChatMarkupRegex.removeOpenAiResponsesReasoningMeta(part.getString("text")))
                        }
                    }
                }
            }
            val request = OpenAIResponsesPayloadAdapter.toResponsesRequest(source,
                case.getBoolean("deepseek") || DeepSeekModelContract.applies(providerType(case), case.getString("model")))
            val compiled = ModelRequestCompiler.compile(profile, intent)
            request.optJSONArray("tools")?.let {
                val discovery = OpenAIResponsesToolSearchCompiler.compile(it, compiled.toolSearchEnabled)
                request.put("tools", discovery.tools)
                if (case.has("deferred_count")) {
                    assertEquals(case.getInt("deferred_count"), discovery.deferredFunctionCount)
                    assertEquals(case.getBoolean("search_added"), discovery.toolSearchAdded)
                }
            }
            if (compiled.promptCacheEnabled && !request.has("prompt_cache_key")) {
                provider(case.getString("model"), case.getBoolean("tools_enabled")).buildPromptCacheKey(
                    source.optJSONArray("messages") ?: JSONArray(), request.optJSONArray("tools")?.toString(),
                    requireNotNull(compiled.promptCacheNamespace),
                )?.let { request.put("prompt_cache_key", it) }
            }
            OpenAIResponsesRequestFeatureCompiler.apply(request, compiled, case.getBoolean("stream"))
            OpenAIPromptCachePolicy.markStablePrefix(request, profile)
            DeepSeekModelContract.applyThinkingOutputLimit(request, case.getString("model"), intent.enableThinking, responses = true)
            assertJson(case.getString("name"), case.getJSONObject("expected"), request)
            assertEquals("Source mutated: ${case.getString("name")}", original, case.getJSONObject("source").toString())
        }
        assertEquals(14, cases.length())
    }

    @Test
    fun productionUnifiedJniCompilerMatchesEverySharedPipelineCase() {
        val cases = fixtures().getJSONArray("pipeline_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val source = case.getJSONObject("source")
            val before = source.toString()
            val compile = {
                OpenAIResponsesModelCompiler.compile(
                    source, providerType(case),
                    if (case.getBoolean("deepseek")) ApiProviderType.DEEPSEEK else providerType(case),
                    case.getString("model"), case.getString("endpoint"),
                    UserExecutionIntent(case.getBoolean("thinking"), case.getInt("quality")),
                    case.getBoolean("stream"), case.getBoolean("tools_enabled"),
                )
            }
            if (!case.isNull("error")) {
                assertThrows(case.getString("name"), IllegalArgumentException::class.java) { compile() }
            } else {
                assertJson(case.getString("name"), case.getJSONObject("expected"), compile())
            }
            assertEquals("Source mutated: ${case.getString("name")}", before, source.toString())
        }
    }
}
