package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import android.util.Base64
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.*
import com.kiyori.platform.logging.KiyoriLogger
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

class OpenAIProviderUsageStreamingRegressionTest {
    private val history = listOf(PromptTurn(PromptTurnKind.USER, "synthetic"))

    @Test fun malformedDetailBucketsCannotKeepAnEarlierCacheOrReasoningReport() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(sse(
                    """{"choices":[{"delta":{"content":"OK"}}],"usage":{"prompt_tokens":100,"prompt_tokens_details":{"cached_tokens":80},"completion_tokens":5,"completion_tokens_details":{"reasoning_tokens":4}}}""",
                    """{"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens_details":false,"completion_tokens_details":"invalid"}}""", "[DONE]"))
                server.start()
                val provider = Fixture(server.url("/v1/chat/completions").toString(), false)
                provider.sendMessage(mock(), history, emptyList(), false, true, null).collect {}
                val usage = provider.consumeLatestProviderUsageSnapshot()!!
                assertEquals(ProviderCacheMetricState.INVALID, usage.cacheMetricState)
                assertEquals(0L, usage.cacheReadTokens)
                assertEquals(0L, usage.reasoningTokens)
                assertFalse(usage.reasoningTokensReported)
                assertEquals(100L, usage.totalInputTokens)
                assertEquals(5L, usage.outputTokens)
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun encryptedReasoningLifecycleRetainsTerminalUsageAndDoesNotRepeatText() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            Mockito.mockStatic(Base64::class.java).use { base64 ->
                base64.`when`<String> { Base64.encodeToString(Mockito.any(ByteArray::class.java), Mockito.anyInt()) }
                    .thenAnswer { java.util.Base64.getEncoder().encodeToString(it.getArgument<ByteArray>(0)) }
                MockWebServer().use { server ->
                    val item = """{"type":"reasoning","id":"rs-test","content":[{"type":"reasoning_text","text":"Check."}],"summary":[],"encrypted_content":"synthetic-encrypted"}"""
                    server.enqueue(sse(
                        """{"type":"response.output_item.added","output_index":0,"item":{"type":"reasoning","id":"rs-test","content":[],"summary":[]}}""",
                        """{"type":"response.reasoning_text.delta","output_index":0,"content_index":0,"delta":"Check."}""",
                        """{"type":"response.reasoning_text.done","output_index":0,"content_index":0,"text":"Check."}""",
                        """{"type":"response.output_item.done","output_index":0,"item":$item}""",
                        """{"type":"response.output_text.delta","delta":"OK"}""",
                        """{"type":"response.completed","response":{"status":"completed","output":[$item,{"type":"message","role":"assistant","content":[{"type":"output_text","text":"OK"}]}],"usage":{"input_tokens":100,"input_tokens_details":{"cached_tokens":80},"output_tokens":5,"output_tokens_details":{"reasoning_tokens":4}}}}"""))
                    server.start()
                    val provider = Fixture(server.url("/v1/responses").toString(), true)
                    val result = StringBuilder()
                    provider.sendMessage(mock(), history, emptyList(), true, true, null).collect { result.append(it) }
                    assertEquals(1, Regex("Check\\.").findAll(result.toString()).count())
                    assertTrue(result.toString().contains("OK"))
                    assertEquals(80L, provider.consumeLatestProviderUsageSnapshot()!!.cacheReadTokens)
                    assertEquals(5, provider.outputTokenCount)
                    assertEquals(1, server.requestCount)
                }
            }
        }
    }

    @Test fun malformedTerminalInputCannotRetainAnEarlierReportedCacheHit() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(sse(
                    """{"choices":[{"delta":{"content":"OK"}}],"usage":{"prompt_tokens":100,"prompt_cache_hit_tokens":80,"completion_tokens":1}}""",
                    """{"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":"invalid"}}""", "[DONE]"))
                server.start()
                val provider = Fixture(server.url("/v1/chat/completions").toString(), false)
                provider.sendMessage(mock(), history, emptyList(), false, true, null).collect {}
                assertNull(provider.consumeLatestProviderUsageSnapshot())
                assertEquals(0, provider.cachedInputTokenCount)
                assertEquals(0, provider.inputTokenCount)
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun chatSplitUsageAndFinalToolProjectionNeverIncreaseReportedOutput() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(sse(
                    """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call-1","function":{"name":"echo","arguments":"{}"}}]},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":100,"prompt_tokens_details":{"cached_tokens":80},"completion_tokens":5}}""",
                    """{"choices":[],"usage":{"completion_tokens":6,"completion_tokens_details":{"reasoning_tokens":3}}}""",
                    "[DONE]"))
                server.enqueue(sse("""{"choices":[{"delta":{"content":"OK"},"finish_reason":"stop"}]}""", "[DONE]"))
                server.start()
                val provider = Fixture(server.url("/v1/chat/completions").toString(), false, true)
                val output = StringBuilder()
                provider.sendMessage(mock(), history, emptyList(), true, true, null).collect { output.append(it) }
                assertTrue(output.toString().contains("echo"))
                val usage = provider.consumeLatestProviderUsageSnapshot()!!
                assertEquals(100L, usage.totalInputTokens)
                assertEquals(80L, usage.cacheReadTokens)
                assertEquals(6L, usage.outputTokens)
                assertEquals(3L, usage.reasoningTokens)
                assertEquals(6, provider.outputTokenCount)
                provider.sendMessage(mock(), history, emptyList(), false, true, null).collect {}
                assertNull(provider.consumeLatestProviderUsageSnapshot())
                assertEquals(0, provider.cachedInputTokenCount)
                assertEquals(0, provider.inputTokenCount)
                assertEquals(2, server.requestCount)
            }
        }
    }

    @Test fun responsesProgressAndTerminalUsageAreOneObservation() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(sse(
                    """{"type":"response.created","response":{"id":"r","usage":{"input_tokens":80,"input_tokens_details":{"cached_tokens":41}}}}""",
                    """{"type":"response.in_progress","response":{"id":"r","usage":{"output_tokens":9,"output_tokens_details":{"reasoning_tokens":3}}}}""",
                    """{"type":"response.output_text.delta","delta":"OK"}""",
                    """{"type":"response.completed","response":{"id":"r","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"OK"}]}],"usage":{"input_tokens":null,"output_tokens":11}}}""",
                ))
                server.start()
                val provider = Fixture(server.url("/v1/responses").toString(), true)
                val text = StringBuilder()
                provider.sendMessage(mock(), history, emptyList(), true, true, null).collect { text.append(it) }
                assertEquals("OK", text.toString())
                val reported = provider.consumeLatestProviderUsageSnapshot()!!
                assertEquals(80L, reported.totalInputTokens)
                assertEquals(41L, reported.cacheReadTokens)
                assertEquals(11L, reported.outputTokens)
                assertEquals(3L, reported.reasoningTokens)
                assertEquals(11, provider.outputTokenCount)
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun compatibleTopLevelErrorCannotBypassFinalUsage() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(sse(
                    """{"type":"response.queued","response":{"id":"r","usage":{"input_tokens":8}}}""",
                    """{"type":"response.failed","error":{"message":"fixture"},"response":{"id":"r","usage":{"output_tokens":4}}}""",
                ))
                server.start()
                val provider = Fixture(server.url("/v1/responses").toString(), true)
                val context = Mockito.mock(Context::class.java) { call ->
                    if (call.method.name == "getString") "fixture" else Mockito.RETURNS_DEFAULTS.answer(call)
                }
                val failure = runCatching {
                    provider.sendMessage(context, history, emptyList(), true, true, null, enableRetry = false).collect {}
                }.exceptionOrNull()
                assertTrue(failure is OpenAIResponsesTerminalException)
                val reported = provider.consumeLatestProviderUsageSnapshot()!!
                assertEquals(8L, reported.totalInputTokens)
                assertEquals(4L, reported.outputTokens)
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun failedResponsesPreserveRealUsageButDoNotBecomeSuccessful() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(sse("""{"type":"response.failed","response":{"status":"failed","usage":{"input_tokens":100,"input_tokens_details":{"cached_tokens":80},"output_tokens":10,"output_tokens_details":{"reasoning_tokens":8}},"error":{"message":"synthetic failure"}}}"""))
                server.start()
                val provider = Fixture(server.url("/v1/responses").toString(), true)
                val context = Mockito.mock(Context::class.java) { call ->
                    if (call.method.name == "getString") "synthetic failure" else Mockito.RETURNS_DEFAULTS.answer(call)
                }
                val failure = runCatching {
                    provider.sendMessage(context, history, emptyList(), true, true, null, enableRetry = false).collect {}
                }.exceptionOrNull()
                assertNotNull(failure)
                assertFalse(failure is NullPointerException)
                val usage = provider.consumeLatestProviderUsageSnapshot()!!
                assertEquals(100L, usage.totalInputTokens)
                assertEquals(80L, usage.cacheReadTokens)
                assertEquals(8L, usage.reasoningTokens)
                assertEquals(1, server.requestCount)
                provider.resetTokenCounts()
                assertNull(provider.consumeLatestProviderUsageSnapshot())
            }
        }
    }

    private fun sse(vararg events: String) = MockResponse().setHeader("Content-Type", "text/event-stream")
        .setBody(events.joinToString("") { "data: $it\n\n" })

    private class Fixture(endpoint: String, private val responses: Boolean, tools: Boolean = false) : OpenAIProvider(
        endpoint, SingleApiKeyProvider("synthetic-key"), "gpt-5.4", OkHttpClient(),
        providerType = if (responses) ApiProviderType.OPENAI_RESPONSES_GENERIC else ApiProviderType.OPENAI_GENERIC,
        endpointProtocol = if (responses) ApiProtocol.OPENAI_RESPONSES else ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        enableToolCall = tools,
    ) {
        override val useResponsesApi get() = responses
        override val responseExecutionDispatcher = Dispatchers.Unconfined
        override fun createRequestBody(context: Context, chatHistory: List<PromptTurn>,
            modelParameters: List<ModelParameter<*>>, enableThinking: Boolean, stream: Boolean,
            availableTools: List<ToolPrompt>?, preserveThinkInHistory: Boolean): RequestBody =
            """{"model":"gpt-5.4","stream":true}""".toRequestBody("application/json".toMediaType())
    }
}
