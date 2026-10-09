package com.kiyori.runtime.api.chat.llmprovider

import com.google.gson.JsonParser
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 与 Rust include_str! 消费同一份正式夹具；Robolectric 提供原 Android Base64 实现。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ResponsesRequestSharedParityTest {
    @Test
    fun originalAdapterMatchesSharedWireFixturesWithoutMutatingHistory() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "toolchains.json").isFile }
        val fixtures = JSONObject(File(root, "tools/cross_platform/test/responses_request_parity.json").readText(Charsets.UTF_8))
            .getJSONArray("cases")
        var checked = 0
        for (index in 0 until fixtures.length()) {
            val case = fixtures.getJSONObject(index)
            if (!case.getBoolean("kotlin")) continue
            val source = case.getJSONObject("source")
            val original = source.toString()
            if (case.has("error")) {
                assertThrows(case.getString("name"), Exception::class.java) {
                    OpenAIResponsesPayloadAdapter.toResponsesRequest(source, case.getBoolean("plain"))
                }
            } else {
                val actual = OpenAIResponsesPayloadAdapter.toResponsesRequest(source, case.getBoolean("plain"))
                assertEquals(case.getString("name"), JsonParser.parseString(case.getJSONObject("expected").toString()),
                    JsonParser.parseString(actual.toString()))
            }
            assertEquals("Source mutated: ${case.getString("name")}", original, source.toString())
            checked++
        }
        assertEquals("Shared parity case coverage changed", 26, checked)
    }

    @Test
    fun originalHttpPolicyMatchesUnknownRejectionAndSameResponseFixtures() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "toolchains.json").isFile }
        val cases = JSONObject(File(root, "tools/cross_platform/test/responses_request_parity.json").readText(Charsets.UTF_8))
            .getJSONArray("http_status_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val status = case.getInt("status")
            fun normalize(value: String) = value.replace("_", "").lowercase()
            assertEquals("Submission status $status", normalize(case.getString("submission")),
                normalize(OpenAIResponsesHttpFailurePolicy.classifySubmission(status).name))
            assertEquals("Resume status $status", normalize(case.getString("resume")),
                normalize(OpenAIResponsesHttpFailurePolicy.classifyResume(status).name))
        }
        assertEquals(15, cases.length())
    }

    @Test
    fun originalToolDiscoveryMatchesSharedThresholdAndEagerToolFixtures() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "toolchains.json").isFile }
        val cases = JSONObject(File(root, "tools/cross_platform/test/responses_request_parity.json").readText(Charsets.UTF_8))
            .getJSONArray("tool_discovery_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val source = case.getJSONArray("source")
            val original = source.toString()
            val result = OpenAIResponsesToolSearchCompiler.compile(source,case.getBoolean("enabled"))
            assertEquals(case.getString("name"), JsonParser.parseString(case.getJSONArray("expected").toString()),
                JsonParser.parseString(result.tools.toString()))
            assertEquals(case.getInt("deferred_count"),result.deferredFunctionCount)
            assertEquals(case.getBoolean("search_added"),result.toolSearchAdded)
            assertEquals(original,source.toString())
        }
        assertEquals(4,cases.length())
    }

    @Test
    fun originalIntentCompilerMatchesSharedQualityAndDisabledThinkingMatrix() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { File(it, "toolchains.json").isFile }
        val cases = JSONObject(File(root, "tools/cross_platform/test/responses_request_parity.json").readText(Charsets.UTF_8))
            .getJSONArray("model_intent_cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val mapping = case.getJSONArray("mapping").let { values ->
                (0 until values.length()).map { item -> ReasoningEffortValue.entries.first { it.wireValue == values.getString(item) } }
            }
            val profile = ModelCapabilityProfile(
                profileId="shared-parity",modelFamily="fixture",providerContractAuthority=ProviderContractAuthority.OPENAI_OFFICIAL,
                reasoningWireFormat=ReasoningWireFormat.RESPONSES,supportedReasoningEfforts=mapping.toSet(),
                qualityLevelToReasoningEffort=mapping,reasoningSummary=ReasoningSummaryCapability.OPENAI_AUTO,
                reasoningReplay=ReasoningReplayCapability.OPENAI_ENCRYPTED_CONTENT,
                executionPersistence=ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME,
                promptCache=PromptCacheCapability.OPENAI_PROMPT_CACHE_KEY,promptCacheNamespace="kiyori-test",
                toolSchema=ToolSchemaCapability.STRICT_WHEN_SCHEMA_COMPATIBLE,toolDiscovery=ToolDiscoveryCapability.OPENAI_TOOL_SEARCH,
                supportsDisabledThinking=case.getBoolean("disabled_allowed"),
            )
            val intent = UserExecutionIntent(case.getBoolean("enabled"),case.getInt("quality"))
            if (case.getBoolean("error")) {
                assertThrows(IllegalArgumentException::class.java) { ModelRequestCompiler.compile(profile,intent) }
            } else {
                val result=ModelRequestCompiler.compile(profile,intent)
                assertEquals(if(case.isNull("effort")) null else case.getString("effort"),result.reasoningEffort?.wireValue)
                assertEquals(case.getBoolean("summary"),result.reasoningSummaryEnabled)
                assertEquals(case.getBoolean("encrypted"),result.encryptedReasoningContentEnabled)
                assertEquals(false,result.store)
                assertEquals(true,result.background)
                assertEquals(true,result.toolSearchEnabled)
            }
        }
        assertEquals(60,cases.length())
    }
}
