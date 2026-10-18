package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.mock

class Gpt61StreamingUsageTest {
    @Test fun realProviderRecordsResponsesTerminalCacheAndReasoningOnce() = runTest {
        Mockito.mockStatic(com.kiyori.platform.logging.KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("""
                    data: {"type":"response.output_text.delta","delta":"OK"}

                    data: {"type":"response.completed","response":{"id":"test-response","status":"completed","output":[{"id":"msg-test","type":"message","role":"assistant","content":[{"type":"output_text","text":"OK"}]}],"usage":{"input_tokens":9122,"input_tokens_details":{"cached_tokens":8960,"cache_write_tokens":0},"output_tokens":27,"output_tokens_details":{"reasoning_tokens":20}}}}

                """.trimIndent() + "\n\n"))
                server.start()
                val provider = FixtureProvider(server.url("/v1/responses").toString())
                assertTrue(provider.requiresThinking)
                val output = StringBuilder()
                provider.sendMessage(mock(), listOf(PromptTurn(PromptTurnKind.USER, "synthetic")),
                    emptyList(), true, true, null, providerRequestContext = null).collect { output.append(it) }
                assertEquals("OK", output.toString())
                val usage = provider.consumeLatestProviderUsageSnapshot()!!
                assertEquals(9122L, usage.totalInputTokens)
                assertEquals(8960L, usage.cacheReadTokens)
                assertEquals(20L, usage.reasoningTokens)
                assertEquals(8960.0 / 9122, usage.toProviderUsageAggregate().cacheHitRate!!, 0.000001)
                assertNull(provider.consumeLatestProviderUsageSnapshot())
                assertEquals(1, server.requestCount)
            }
        }
    }

    private class FixtureProvider(endpoint: String) : OpenAIProvider(
        apiEndpoint = endpoint, apiKeyProvider = SingleApiKeyProvider("synthetic-key"),
        modelName = "gpt-6.1-sol", client = OkHttpClient(),
        providerType = ApiProviderType.OPENAI_RESPONSES_GENERIC, endpointProtocol = ApiProtocol.OPENAI_RESPONSES,
    ) {
        override val useResponsesApi = true
        override val responseExecutionDispatcher = Dispatchers.Unconfined
        override fun createRequestBody(context: Context, chatHistory: List<PromptTurn>,
            modelParameters: List<ModelParameter<*>>, enableThinking: Boolean, stream: Boolean,
            availableTools: List<ToolPrompt>?, preserveThinkInHistory: Boolean): RequestBody =
            """{"model":"gpt-6.1-sol","stream":true,"input":"synthetic","reasoning":{"effort":"high"}}"""
                .toRequestBody("application/json".toMediaType())
    }
}
