package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.api.chat.llmprovider.AnthropicStreamErrorException
import com.ai.assistance.operit.api.chat.llmprovider.ClaudeProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ParameterValueType
import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.TextStreamEventType
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ClaudeGeminiProtocolHardeningTest {
    private val history = listOf(PromptTurn(PromptTurnKind.USER, "hello"))

    private fun mockContext(): Context =
        mock<Context>().also { context ->
            whenever(context.getString(any<Int>())).thenReturn("provider error")
            whenever(context.getString(any<Int>(), any())).thenReturn("provider error")
            whenever(context.getString(any<Int>(), any(), any())).thenReturn("provider error")
        }

    private fun claude(
        server: MockWebServer,
        model: String = "claude-sonnet-4-6",
        enableToolCall: Boolean = false,
        providerType: ApiProviderType = ApiProviderType.ANTHROPIC,
        enableClaude1hPromptCache: Boolean = false,
        customHeaders: Map<String, String> = emptyMap(),
        client: OkHttpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
    ): ClaudeProvider =
        ClaudeProvider(
            apiEndpoint = server.url("/v1/messages").toString(),
            apiKeyProvider = SingleApiKeyProvider("test"),
            modelName = model,
            client = client,
            customHeaders = customHeaders,
            providerType = providerType,
            enableToolCall = enableToolCall,
            enableClaude1hPromptCache = enableClaude1hPromptCache,
        ).also { it.executionDispatcher = Dispatchers.Unconfined }

    private fun gemini(
        server: MockWebServer,
        model: String = "gemini-2.5-flash",
        enableGoogleSearch: Boolean = false,
        enableToolCall: Boolean = false,
        client: OkHttpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
    ): GeminiProvider =
        GeminiProvider(
            apiEndpoint = server.url("/v1beta").toString(),
            apiKeyProvider = SingleApiKeyProvider("test"),
            modelName = model,
            client = client,
            providerType = ApiProviderType.GOOGLE,
            enableGoogleSearch = enableGoogleSearch,
            enableToolCall = enableToolCall,
        ).also { it.executionDispatcher = Dispatchers.Unconfined }

    private fun claudeSse(text: String = "answer", stopReason: String = "end_turn"): String {
        val events =
            listOf(
                JSONObject()
                    .put("type", "message_start")
                    .put("message", JSONObject().put("usage", JSONObject().put("input_tokens", 5))),
                JSONObject()
                    .put("type", "content_block_start")
                    .put("index", 0)
                    .put("content_block", JSONObject().put("type", "text").put("text", "")),
                JSONObject()
                    .put("type", "content_block_delta")
                    .put("index", 0)
                    .put(
                        "delta",
                        JSONObject().put("type", "text_delta").put("text", text)
                    ),
                JSONObject().put("type", "content_block_stop").put("index", 0),
                JSONObject()
                    .put("type", "message_delta")
                    .put("delta", JSONObject().put("stop_reason", stopReason))
                    .put("usage", JSONObject().put("output_tokens", 2)),
                JSONObject().put("type", "message_stop"),
            )
        return events.joinToString("") { "data: $it\n\n" }
    }

    private fun toolSchemaTools(): List<ToolPrompt> =
        listOf(
            ToolPrompt(
                name = "zeta",
                description = "Z",
                parametersStructured =
                    listOf(
                        ToolParameterSchema(name = "query", description = "Query", required = true),
                    ),
            ),
            ToolPrompt(
                name = "alpha",
                description = "A",
                parametersStructured =
                    listOf(
                        ToolParameterSchema(
                            name = "mode",
                            type = "string",
                            description = "Mode",
                            required = false,
                            enumValues = listOf("fast", "slow"),
                        ),
                        ToolParameterSchema(
                            name = "paths",
                            type = "array",
                            description = "Paths",
                            required = true,
                            itemType = "integer",
                        ),
                        ToolParameterSchema(
                            name = "depth",
                            type = "integer",
                            description = "Depth",
                            required = false,
                            default = "2",
                        ),
                    ),
            ),
        )

    @Test
    fun claudeSchemaCoversArraysEnumsAndStableOrdering() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val provider =
                ClaudeProvider(
                    "https://api.anthropic.com/v1/messages",
                    SingleApiKeyProvider("test"),
                    "claude-sonnet-4-6",
                    OkHttpClient(),
                    enableToolCall = true,
                )
            val request =
                provider.createRequestJson(
                    context = mockContext(),
                    chatHistory = history,
                    modelParameters = emptyList(),
                    enableThinking = false,
                    stream = true,
                    availableTools = toolSchemaTools(),
                )

            val tools = request.getJSONArray("tools")
            assertEquals(
                listOf("alpha", "zeta"),
                (0 until tools.length()).map { tools.getJSONObject(it).getString("name") },
            )
            val schema = tools.getJSONObject(0).getJSONObject("input_schema")
            val properties = schema.getJSONObject("properties")
            assertEquals(setOf("depth", "mode", "paths"), properties.keys().asSequence().toSet())
            val reversedRequest =
                provider.createRequestJson(
                    context = mockContext(),
                    chatHistory = history,
                    modelParameters = emptyList(),
                    enableThinking = false,
                    stream = true,
                    availableTools =
                        toolSchemaTools().map { tool ->
                            tool.copy(parametersStructured = tool.parametersStructured?.reversed())
                        },
                )
            val reversedProperties =
                reversedRequest
                    .getJSONArray("tools")
                    .getJSONObject(0)
                    .getJSONObject("input_schema")
                    .getJSONObject("properties")
            assertEquals(properties.toString(), reversedProperties.toString())
            assertEquals(
                listOf("paths"),
                schema.getJSONArray("required").let { array ->
                    (0 until array.length()).map { array.getString(it) }
                },
            )
            val paths = properties.getJSONObject("paths")
            assertEquals("array", paths.getString("type"))
            assertEquals("integer", paths.getJSONObject("items").getString("type"))
            val mode = properties.getJSONObject("mode")
            assertEquals(
                listOf("fast", "slow"),
                mode.getJSONArray("enum").let { array ->
                    (0 until array.length()).map { array.getString(it) }
                },
            )
            assertEquals("2", properties.getJSONObject("depth").getString("default"))
        }
    }

    @Test
    fun geminiSchemaCoversArraysEnumsAndStableOrdering() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val provider =
                GeminiProvider(
                    "https://generativelanguage.googleapis.com",
                    SingleApiKeyProvider("test"),
                    "gemini-2.5-flash",
                    OkHttpClient(),
                    enableToolCall = true,
                )
            val request =
                provider.createRequestJson(
                    context = mockContext(),
                    chatHistory = history,
                    modelParameters = emptyList(),
                    enableThinking = false,
                    availableTools = toolSchemaTools(),
                )

            val declarations =
                request
                    .getJSONArray("tools")
                    .getJSONObject(0)
                    .getJSONArray("function_declarations")
            assertEquals(
                listOf("alpha", "zeta"),
                (0 until declarations.length()).map {
                    declarations.getJSONObject(it).getString("name")
                },
            )
            val parameters = declarations.getJSONObject(0).getJSONObject("parameters")
            val properties = parameters.getJSONObject("properties")
            assertEquals(setOf("depth", "mode", "paths"), properties.keys().asSequence().toSet())
            val reversedRequest =
                provider.createRequestJson(
                    context = mockContext(),
                    chatHistory = history,
                    modelParameters = emptyList(),
                    enableThinking = false,
                    availableTools =
                        toolSchemaTools().map { tool ->
                            tool.copy(parametersStructured = tool.parametersStructured?.reversed())
                        },
                )
            val reversedProperties =
                reversedRequest
                    .getJSONArray("tools")
                    .getJSONObject(0)
                    .getJSONArray("function_declarations")
                    .getJSONObject(0)
                    .getJSONObject("parameters")
                    .getJSONObject("properties")
            assertEquals(properties.toString(), reversedProperties.toString())
            assertEquals(
                listOf("paths"),
                parameters.getJSONArray("required").let { array ->
                    (0 until array.length()).map { array.getString(it) }
                },
            )
            assertEquals(
                "integer",
                properties.getJSONObject("paths").getJSONObject("items").getString("type"),
            )
            assertEquals(
                listOf("fast", "slow"),
                properties.getJSONObject("mode").getJSONArray("enum").let { array ->
                    (0 until array.length()).map { array.getString(it) }
                },
            )
        }
    }

    @Test
    fun providersExposeThinkingRequirementForProbes() {
        fun claudeModel(model: String) =
            ClaudeProvider(
                "https://api.anthropic.com/v1/messages",
                SingleApiKeyProvider("test"),
                model,
                OkHttpClient(),
            )

        assertTrue(claudeModel("claude-fable-5").requiresThinking)
        assertTrue(claudeModel("claude-mythos-preview").requiresThinking)
        assertFalse(claudeModel("claude-opus-5").requiresThinking)
        assertFalse(claudeModel("claude-sonnet-4-6").requiresThinking)

        assertTrue(GeminiReasoningCompiler.requiresThinking("gemini-2.5-pro"))
        assertFalse(GeminiReasoningCompiler.requiresThinking("gemini-2.5-flash"))
        assertTrue(GeminiReasoningCompiler.requiresThinking("gemini-3-pro-preview"))
        assertTrue(GeminiReasoningCompiler.requiresThinking("models/gemini-3.8-flash"))
        assertFalse(GeminiReasoningCompiler.requiresThinking("gemini-2.0-flash"))
        assertTrue(
            GeminiProvider(
                "https://example.test",
                SingleApiKeyProvider("test"),
                "gemini-3.1-pro-preview",
                OkHttpClient(),
            ).requiresThinking
        )
    }

    @Test
    fun claudeMaxOutputTokensResolveByModelFamilyAcrossRelays() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            fun maxTokens(model: String): Int =
                ClaudeProvider(
                    "https://relay.example/v1/messages",
                    SingleApiKeyProvider("test"),
                    model,
                    OkHttpClient(),
                    providerType = ApiProviderType.ANTHROPIC_GENERIC,
                ).createRequestJson(
                    context = mockContext(),
                    chatHistory = history,
                    modelParameters = emptyList(),
                    enableThinking = true,
                    stream = true,
                    thinkingQualityLevel = 1,
                ).getInt("max_tokens")

            assertEquals(64_000, maxTokens("claude-opus-5"))
            assertEquals(64_000, maxTokens("claude-sonnet-5"))
            assertEquals(64_000, maxTokens("claude-fable-5"))
            assertEquals(32_000, maxTokens("claude-opus-4-7"))
            assertEquals(32_000, maxTokens("claude-opus-4-1-20250805"))
            assertEquals(32_000, maxTokens("claude-opus-4-20250514"))
            assertEquals(64_000, maxTokens("claude-3-7-sonnet-20250219"))
            assertEquals(8_192, maxTokens("claude-3-5-sonnet-20241022"))
            assertEquals(4_096, maxTokens("custom-model"))
        }
    }

    @Test
    fun claudeLongRequestUpgradeDecisionRespectsExplicitMaxTokens() {
        val provider =
            ClaudeProvider(
                "https://relay.example/v1/messages",
                SingleApiKeyProvider("test"),
                "claude-opus-4-6",
                OkHttpClient(),
                providerType = ApiProviderType.ANTHROPIC_GENERIC,
            )
        val method =
            ClaudeProvider::class.java.getDeclaredMethod(
                "requiresStreamingForRequest",
                List::class.java,
            )
        method.isAccessible = true
        assertTrue(method.invoke(provider, emptyList<ModelParameter<*>>()) as Boolean)
        val capped =
            listOf(
                ModelParameter(
                    id = "max_tokens",
                    name = "max_tokens",
                    apiName = "max_tokens",
                    defaultValue = 4096,
                    currentValue = 4096,
                    isEnabled = true,
                    valueType = ParameterValueType.INT,
                )
            )
        assertFalse(method.invoke(provider, capped) as Boolean)
    }

    @Test
    fun claude1hPromptCacheSendsBetaHeaderAndMergesCustomBeta() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """{"type":"message","stop_reason":"end_turn","content":[{"type":"text","text":"ok"}]}"""
                        )
                )
                server.start()
                val provider =
                    claude(
                        server = server,
                        model = "claude-sonnet-4-6",
                        enableClaude1hPromptCache = true,
                        customHeaders = mapOf("anthropic-beta" to "custom-beta"),
                    )
                val chunks = mutableListOf<String>()
                provider
                    .sendMessage(
                        mockContext(),
                        listOf(
                            PromptTurn(PromptTurnKind.SYSTEM, "system"),
                            PromptTurn(PromptTurnKind.USER, "hi"),
                        ),
                        emptyList(),
                        enableThinking = false,
                        stream = false,
                    )
                    .collect { chunks += it }

                assertEquals("ok", chunks.joinToString(""))
                val request = server.takeRequest()
                assertEquals("extended-cache-ttl-2025-04-11,custom-beta", request.getHeader("anthropic-beta"))
                val body = JSONObject(request.body.readUtf8())
                assertEquals(
                    "1h",
                    body
                        .getJSONArray("system")
                        .getJSONObject(0)
                        .getJSONObject("cache_control")
                        .getString("ttl"),
                )
            }
        }
    }

    @Test
    fun claudeRequestsCarryTraceContextTag() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val captured = AtomicReference<LlmRequestTraceContext?>()
            val client =
                OkHttpClient.Builder()
                    .retryOnConnectionFailure(false)
                    .addInterceptor { chain ->
                        captured.set(chain.request().tag(LlmRequestTraceContext::class.java))
                        chain.proceed(chain.request())
                    }
                    .build()
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody(claudeSse("answer"))
                )
                server.start()
                val provider = claude(server = server, client = client)
                val requestContext = ProviderRequestContext.create("chat-1", 1234L, 0)
                provider
                    .sendMessage(
                        mockContext(),
                        history,
                        emptyList(),
                        false,
                        true,
                        null,
                        providerRequestContext = requestContext,
                    )
                    .collect {}

                val trace = requireNotNull(captured.get())
                assertTrue(trace.requestId.startsWith("llm_1_"))
                assertEquals("ANTHROPIC", trace.provider)
                assertEquals("claude-sonnet-4-6", trace.model)
                assertTrue(trace.stream)
                assertEquals(1, trace.attempt)
                assertFalse(trace.endpointLabel.contains("?"))
                assertEquals(requestContext.localExecutionId, trace.localExecutionId)
                assertNotNull(trace.requestSummary)
            }
        }
    }

    @Test
    fun claudeSseErrorPayloadKeepsTypeMessageAndStatusClassification() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody(
                            "data: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":5}}}\n\n" +
                                "data: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}\n\n"
                        )
                )
                server.start()
                val failure =
                    runCatching {
                        claude(server).sendMessage(mockContext(), history, emptyList(), false, true, null)
                            .collect {}
                    }.exceptionOrNull()

                assertTrue(failure is AnthropicStreamErrorException)
                val error = failure as AnthropicStreamErrorException
                assertEquals("overloaded_error", error.errorType)
                assertEquals(529, error.statusCode)
                assertTrue(error.message.orEmpty().contains("overloaded_error"))
                assertTrue(error.message.orEmpty().contains("Overloaded"))
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test
    fun claudeRateLimitSseErrorRemainsRetryable() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody(
                            "data: {\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"message\":\"Slow down\"}}\n\n"
                        )
                )
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody(claudeSse("retried"))
                )
                server.start()
                var retries = 0
                val chunks = mutableListOf<String>()
                claude(server)
                    .sendMessage(
                        mockContext(),
                        history,
                        emptyList(),
                        false,
                        true,
                        null,
                        onNonFatalError = { retries++ },
                    )
                    .collect { chunks += it }

                assertEquals("retried", chunks.joinToString(""))
                assertEquals(1, retries)
                assertEquals(2, server.requestCount)
            }
        }
    }

    @Test
    fun claudeTruncatedToolJsonIsNotPublishedBeforeTerminal() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val body =
                    listOf(
                        JSONObject()
                            .put("type", "message_start")
                            .put("message", JSONObject().put("usage", JSONObject().put("input_tokens", 5))),
                        JSONObject()
                            .put("type", "content_block_start")
                            .put("index", 0)
                            .put(
                                "content_block",
                                JSONObject()
                                    .put("type", "tool_use")
                                    .put("id", "toolu_1")
                                    .put("name", "read_file")
                                    .put("input", JSONObject()),
                            ),
                        JSONObject()
                            .put("type", "content_block_delta")
                            .put("index", 0)
                            .put(
                                "delta",
                                JSONObject()
                                    .put("type", "input_json_delta")
                                    .put("partial_json", "{\"path\":\"one."),
                            ),
                    ).joinToString("") { "data: $it\n\n" }
                server.enqueue(
                    MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body)
                )
                server.start()
                val chunks = mutableListOf<String>()
                val provider = claude(server, enableToolCall = true)
                val response = provider.sendMessage(mockContext(), history, emptyList(), false, true, null)
                val failure = runCatching { response.collect { chunks += it } }.exceptionOrNull()

                assertTrue(failure is AnthropicProtocolException)
                assertTrue(chunks.joinToString("").isEmpty())
                assertFalse(chunks.joinToString("").contains("<tool_"))
                assertTrue(
                    (response as TextStreamEventCarrier).eventChannel.replayCache
                        .none { it.eventType == TextStreamEventType.ROLLBACK }
                )
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test
    fun claudeCompleteToolStreamPublishesFullToolXmlAtTerminal() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val body =
                    listOf(
                        JSONObject()
                            .put("type", "message_start")
                            .put("message", JSONObject().put("usage", JSONObject().put("input_tokens", 5))),
                        JSONObject()
                            .put("type", "content_block_start")
                            .put("index", 0)
                            .put(
                                "content_block",
                                JSONObject()
                                    .put("type", "tool_use")
                                    .put("id", "toolu_1")
                                    .put("name", "read_file")
                                    .put("input", JSONObject()),
                            ),
                        JSONObject()
                            .put("type", "content_block_delta")
                            .put("index", 0)
                            .put(
                                "delta",
                                JSONObject()
                                    .put("type", "input_json_delta")
                                    .put("partial_json", "{\"path\":"),
                            ),
                        JSONObject()
                            .put("type", "content_block_delta")
                            .put("index", 0)
                            .put(
                                "delta",
                                JSONObject()
                                    .put("type", "input_json_delta")
                                    .put("partial_json", "\"a.txt\"}"),
                            ),
                        JSONObject().put("type", "content_block_stop").put("index", 0),
                        JSONObject()
                            .put("type", "message_delta")
                            .put("delta", JSONObject().put("stop_reason", "tool_use"))
                            .put("usage", JSONObject().put("output_tokens", 2)),
                        JSONObject().put("type", "message_stop"),
                    ).joinToString("") { "data: $it\n\n" }
                server.enqueue(
                    MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body)
                )
                server.start()
                val chunks = mutableListOf<String>()
                claude(server, enableToolCall = true)
                    .sendMessage(mockContext(), history, emptyList(), false, true, null)
                    .collect { chunks += it }

                val output = chunks.joinToString("")
                assertTrue(output.contains("read_file"))
                assertTrue(output.contains("provider_call_id=\"toolu_1\""))
                assertTrue(output.contains("a.txt"))
                assertTrue(output.contains("</tool_"))
            }
        }
    }

    @Test
    fun claudeCancellationKeepsPartialContentWithoutRollback() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody(claudeSse("partial"))
                )
                server.start()
                val provider = claude(server)
                val response = provider.sendMessage(mockContext(), history, emptyList(), false, true, null)
                val chunks = mutableListOf<String>()
                val failure =
                    runCatching {
                        response.collect { chunk ->
                            chunks += chunk
                            if (chunk == "partial") provider.cancelStreaming()
                        }
                    }.exceptionOrNull()

                assertTrue(failure is CancellationException)
                assertTrue(chunks.contains("partial"))
                assertTrue(
                    (response as TextStreamEventCarrier).eventChannel.replayCache
                        .none { it.eventType == TextStreamEventType.ROLLBACK }
                )
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test
    fun geminiPureGroundingTailPacketKeepsSources() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val first =
                    JSONObject()
                        .put(
                            "candidates",
                            JSONArray().put(
                                JSONObject().put(
                                    "content",
                                    JSONObject().put(
                                        "parts",
                                        JSONArray().put(JSONObject().put("text", "answer")),
                                    ),
                                )
                            ),
                        )
                val tail =
                    JSONObject()
                        .put(
                            "candidates",
                            JSONArray().put(
                                JSONObject()
                                    .put("finishReason", "STOP")
                                    .put(
                                        "groundingMetadata",
                                        JSONObject()
                                            .put("webSearchQueries", JSONArray().put("query"))
                                            .put(
                                                "groundingChunks",
                                                JSONArray().put(
                                                    JSONObject().put(
                                                        "web",
                                                        JSONObject()
                                                            .put("uri", "https://example.com")
                                                            .put("title", "Example"),
                                                    )
                                                ),
                                            ),
                                    ),
                            ),
                        )
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody("data: $first\n\ndata: $tail\n\n")
                )
                server.start()
                val chunks = mutableListOf<String>()
                gemini(server, enableGoogleSearch = true)
                    .sendMessage(mockContext(), history, emptyList(), false, true, null)
                    .collect { chunks += it }

                val output = chunks.joinToString("")
                assertTrue(output.contains("answer"))
                assertTrue(output.contains("<search>"))
                assertTrue(output.contains("[Example](https://example.com)"))
            }
        }
    }

    @Test
    fun geminiToolNameIsXmlEscaped() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val rawName = "a&\"b"
                val payload =
                    JSONObject()
                        .put(
                            "candidates",
                            JSONArray().put(
                                JSONObject()
                                    .put(
                                        "content",
                                        JSONObject().put(
                                            "parts",
                                            JSONArray().put(
                                                JSONObject().put(
                                                    "functionCall",
                                                    JSONObject()
                                                        .put("name", rawName)
                                                        .put("args", JSONObject()),
                                                )
                                            ),
                                        ),
                                    )
                                    .put("finishReason", "STOP"),
                            ),
                        )
                server.enqueue(MockResponse().setBody("data: $payload\n\n"))
                server.start()
                val chunks = mutableListOf<String>()
                gemini(server, enableToolCall = true)
                    .sendMessage(mockContext(), history, emptyList(), false, true, null)
                    .collect { chunks += it }

                assertTrue(chunks.joinToString("").contains("a&amp;&quot;b"))
            }
        }
    }

    @Test
    fun geminiCancellationKeepsPartialContentWithoutRollback() = runTest {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            MockWebServer().use { server ->
                val first =
                    JSONObject()
                        .put(
                            "candidates",
                            JSONArray().put(
                                JSONObject().put(
                                    "content",
                                    JSONObject().put(
                                        "parts",
                                        JSONArray().put(JSONObject().put("text", "partial")),
                                    ),
                                )
                            ),
                        )
                val second =
                    JSONObject()
                        .put(
                            "candidates",
                            JSONArray().put(
                                JSONObject()
                                    .put(
                                        "content",
                                        JSONObject().put(
                                            "parts",
                                            JSONArray().put(JSONObject().put("text", "second")),
                                        ),
                                    )
                                    .put("finishReason", "STOP"),
                            ),
                        )
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody("data: $first\n\ndata: $second\n\n")
                )
                server.start()
                val provider = gemini(server)
                val response = provider.sendMessage(mockContext(), history, emptyList(), false, true, null)
                val chunks = mutableListOf<String>()
                val failure =
                    runCatching {
                        response.collect { chunk ->
                            chunks += chunk
                            if (chunk == "partial") provider.cancelStreaming()
                        }
                    }.exceptionOrNull()

                assertTrue(failure is CancellationException)
                assertTrue(chunks.contains("partial"))
                assertTrue(
                    (response as TextStreamEventCarrier).eventChannel.replayCache
                        .none { it.eventType == TextStreamEventType.ROLLBACK }
                )
                assertEquals(1, server.requestCount)
            }
        }
    }
}
