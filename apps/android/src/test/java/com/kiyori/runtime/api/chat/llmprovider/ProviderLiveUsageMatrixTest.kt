package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import android.util.Base64
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIChatRequestFeatureCompiler
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.*
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.mock

/** 显式环境 opt-in；常规测试不联网，凭据只从测试进程环境读取且从不落盘。 */
class ProviderLiveUsageMatrixTest {
    @Test fun syntheticContinuousConversationThroughRealProvider() {
        val config = System.getenv("KIYORI_LIVE_USAGE_TARGETS")
        assumeTrue("Live provider matrix requires explicit credentials", !config.isNullOrBlank())
        val targets = JSONArray(config)
        val report = File(requireNotNull(System.getenv("KIYORI_LIVE_USAGE_REPORT")))
        requireNotNull(report.parentFile).mkdirs()
        report.writeText("", Charsets.UTF_8)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0 until targets.length()).map { index ->
                pool.submit {
                    Mockito.mockStatic(KiyoriLogger::class.java).use {
                        // Android stub 的 Base64 返回 null；必须提供真实 JVM 编解码，
                        // 否则 encrypted reasoning 会在测试宿主中制造伪协议失败。
                        Mockito.mockStatic(Base64::class.java).use { base64 ->
                            base64.`when`<String> { Base64.encodeToString(Mockito.any(ByteArray::class.java), Mockito.anyInt()) }
                                .thenAnswer { java.util.Base64.getEncoder().encodeToString(it.getArgument<ByteArray>(0)) }
                            base64.`when`<ByteArray> { Base64.decode(Mockito.anyString(), Mockito.anyInt()) }
                                .thenAnswer { java.util.Base64.getMimeDecoder().decode(it.getArgument<String>(0)) }
                            runTarget(targets.getJSONObject(index)) { record ->
                                synchronized(report) { report.appendText(record.toString() + "\n", Charsets.UTF_8) }
                            }
                        }
                    }
                }
            }
            tasks.forEach { it.get(30, TimeUnit.MINUTES) }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun runTarget(target: JSONObject, record: (JSONObject) -> Unit) = runBlocking {
        val model = target.getString("model")
        val deepseek = DeepSeekModelContract.applies(ApiProviderType.OPENAI_GENERIC, model)
        val selectedProtocols = target.optJSONArray("protocols")?.let { values ->
            (0 until values.length()).map { values.getString(it) == "responses" }
        } ?: listOf(false, true)
        for (responses in selectedProtocols) {
            val endpoint = target.getString("base").trimEnd('/') +
                if (responses) "/v1/responses" else "/v1/chat/completions"
            val fixture = LiveProvider(endpoint, target.getString("key"), model, responses, deepseek)
            try {
                val history = mutableListOf(PromptTurn(PromptTurnKind.SYSTEM,
                    "Synthetic usage verification. Return only the requested number. " +
                        (1..300).joinToString("\n") { "Reference row $it: blue green orange violet stable context." }))
                val aggregate = ProviderUsageAccumulator()
                val configuredLevels = target.optJSONArray("levels")
                val levels = configuredLevels?.let { values -> (0 until values.length()).map { values.getInt(it) } }
                    ?: listOf(0, 1, 2, 3, 4, 5)
                for (level in levels) {
                    fixture.quality = level.coerceAtLeast(1)
                    val enabled = level > 0
                    if (!enabled && fixture.requiresThinking) {
                        val rejected = runCatching {
                            ModelRequestCompiler.compile(fixture.profile, UserExecutionIntent(false, 1))
                        }.isFailure
                        assertTrue(rejected)
                        record(JSONObject().put("target", target.getString("label"))
                            .put("protocol", if (responses) "responses" else "chat")
                            .put("level", level).put("status", "client_rejected_none"))
                        continue
                    }
                    for (round in 1..2) {
                        val row = JSONObject().put("target", target.getString("label"))
                            .put("model", model).put("protocol", if (responses) "responses" else "chat")
                            .put("level", level).put("round", round)
                        val input = history + PromptTurn(PromptTurnKind.USER,
                            "${target.optString("prompt_tag")} What is ${level + 17} + $round? Only the number.")
                        fixture.httpStatus = 0
                        fixture.rawUsage = null
                        val started = System.nanoTime()
                        val output = StringBuilder()
                        val failure = runCatching {
                            fixture.sendMessage(testContext(), input, emptyList(), enabled, true, null,
                                preserveThinkInHistory = deepseek, enableRetry = false)
                                .collect { output.append(it) }
                        }.exceptionOrNull()
                        val usage = fixture.consumeLatestProviderUsageSnapshot()
                        row.put("duration_ms", (System.nanoTime() - started) / 1_000_000)
                            .put("http_status", fixture.httpStatus)
                            .put("effort", fixture.effort)
                            .put("cache_route_key", fixture.cacheRouteKeyApplied)
                        fixture.serverModel?.let { row.put("reported_model", it) }
                        fixture.serverError?.let { row.put("server_error", it) }
                        if (failure != null) {
                            // 异常正文可能包含网关请求片段；报告仅保留类型及 HTTP 状态。
                            row.put("status", "failed").put("error_type", failure.javaClass.simpleName)
                            val causes = generateSequence(failure) { it.cause }.take(5).joinToString(" <- ") {
                                it.javaClass.simpleName + ": " + it.message.orEmpty()
                            }
                            row.put("error_detail", causes.replace(Regex("sk-[A-Za-z0-9_-]+"), "[redacted]").take(800))
                        } else {
                            row.put("status", "completed")
                            assertTrue(output.isNotBlank())
                        }
                        if (usage != null) {
                            assertEquals(usage.outputTokens.toInt(), fixture.outputTokenCount)
                            assertEquals(usage.totalInputTokens.toInt(), fixture.inputTokenCount)
                            val wire = fixture.rawUsage
                            if (wire != null) {
                                val parsed = OpenAIResponsesPayloadAdapter.parseUsageCounts(wire)!!
                                assertEquals(parsed.totalInputTokens.toLong(), usage.totalInputTokens)
                                assertEquals(parsed.cachedInputTokens.toLong(), usage.cacheReadTokens)
                                assertEquals(parsed.outputTokens.toLong(), usage.outputTokens)
                                assertEquals(parsed.reasoningTokens.toLong(), usage.reasoningTokens)
                            }
                            aggregate.record("$level-$round", usage)
                            row.put("input", usage.totalInputTokens).put("cache_read", usage.cacheReadTokens)
                                .put("cache_write", usage.cacheWriteTokens).put("output", usage.outputTokens)
                                .put("reasoning", usage.reasoningTokens).put("cache_state", usage.cacheMetricState.name)
                                .put("reasoning_reported", usage.reasoningTokensReported)
                                .put("write_reported", usage.cacheWriteTokensReported)
                                .put("cumulative_input", aggregate.aggregate().providerTotalInputTokens)
                                .put("cumulative_cache_rate", aggregate.aggregate().cacheHitRate ?: JSONObject.NULL)
                        } else row.put("usage", "unavailable")
                        assertNull(fixture.consumeLatestProviderUsageSnapshot())
                        record(row)
                        if (failure != null) break // 失败没有成功的历史，不能自动补发同一 POST。
                        history.clear()
                        history.addAll(input)
                        history.add(PromptTurn(PromptTurnKind.ASSISTANT, output.toString()))
                    }
                }
            } finally {
                fixture.closeClient()
            }
        }
    }

    private class LiveProvider(private val endpoint: String, key: String, model: String,
        private val responses: Boolean, private val deepseek: Boolean,
        private val wire: WireObservation = WireObservation(),
        private val transport: OkHttpClient = buildTransport(wire, deepseek),
    ) : OpenAIProvider(endpoint, SingleApiKeyProvider(key), model, transport,
        providerType = if (deepseek) ApiProviderType.DEEPSEEK else ApiProviderType.OPENAI_GENERIC,
        capabilityProviderType = if (responses) ApiProviderType.OPENAI_RESPONSES_GENERIC else ApiProviderType.OPENAI_GENERIC,
        endpointProtocol = if (responses) ApiProtocol.OPENAI_RESPONSES else ApiProtocol.OPENAI_CHAT_COMPLETIONS) {
        var quality = 1
        var httpStatus: Int
            get() = wire.status
            set(value) { wire.status = value }
        var rawUsage: JSONObject?
            get() = wire.usage
            set(value) {
                wire.usage = value
                if (value == null) { wire.error = null; wire.model = null }
            }
        var effort = ""
        val serverModel get() = wire.model
        val serverError get() = wire.error
        var cacheRouteKeyApplied = false
        val profile get() = modelCapabilityProfile
        override val useResponsesApi get() = responses
        override val responseExecutionDispatcher = Dispatchers.Unconfined

        override fun createRequestBody(context: Context, chatHistory: List<PromptTurn>,
            modelParameters: List<ModelParameter<*>>, enableThinking: Boolean, stream: Boolean,
            availableTools: List<ToolPrompt>?, preserveThinkInHistory: Boolean): RequestBody {
            val messages = JSONArray()
            for (turn in chatHistory) {
                val role = when (turn.kind) {
                    PromptTurnKind.SYSTEM -> "system"
                    PromptTurnKind.ASSISTANT -> "assistant"
                    else -> "user"
                }
                val rawContent = turn.content.replace(Regex("<meta\\b[^>]*(?:/>|>.*?</meta>)", RegexOption.DOT_MATCHES_ALL), "")
                val content = if (deepseek) rawContent else rawContent.replace(
                    Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
                val message = JSONObject().put("role", role).put("content", content)
                if (deepseek && !responses && role == "assistant") {
                    val reasoning = Regex("<think>(.*?)</think>", RegexOption.DOT_MATCHES_ALL)
                    message.put("reasoning_content", reasoning.findAll(content).joinToString("") { it.groupValues[1] })
                    message.put("content", content.replace(reasoning, ""))
                }
                messages.put(message)
            }
            var request = JSONObject().put("model", modelName).put("messages", messages).put("stream", true)
            if (responses) {
                request = OpenAIResponsesPayloadAdapter.toResponsesRequest(request, plainReasoningReplay = deepseek)
                val compiled = ModelRequestCompiler.compile(profile, UserExecutionIntent(enableThinking, quality))
                OpenAIResponsesRequestFeatureCompiler.apply(request, compiled, true)
                if (profile.promptCache == PromptCacheCapability.OPENAI_PROMPT_CACHE_KEY) {
                    val keyCompiler = OpenAIResponsesProvider(endpoint, SingleApiKeyProvider("synthetic-key"),
                        modelName, transport, responsesProviderType = ApiProviderType.OPENAI_RESPONSES_GENERIC)
                    keyCompiler.buildPromptCacheKey(messages, null, requireNotNull(profile.promptCacheNamespace))
                        ?.let { request.put("prompt_cache_key", it) }
                }
                OpenAIPromptCachePolicy.markStablePrefix(request, profile)
                cacheRouteKeyApplied = request.has("prompt_cache_key")
                request.put("max_output_tokens", 2048)
                effort = compiled.reasoningEffort?.wireValue.orEmpty()
            } else if (deepseek) {
                DeepSeekModelContract.applyChatReasoning(request, enableThinking, quality)
                effort = if (enableThinking) DeepSeekReasoningPolicy.effort(quality) else "none"
                request.put("max_tokens", 2048)
            } else {
                val compiled = ModelRequestCompiler.compile(profile, UserExecutionIntent(enableThinking, quality))
                OpenAIChatRequestFeatureCompiler.apply(request, compiled)
                request.put("max_completion_tokens", 2048)
                effort = compiled.reasoningEffort?.wireValue.orEmpty()
            }
            OpenAIPromptCachePolicy.requestChatUsage(request, profile)
            return request.toString().toRequestBody("application/json".toMediaType())
        }

        fun closeClient() {
            transport.connectionPool.evictAll()
            transport.dispatcher.executorService.shutdown()
        }
    }

    private class WireObservation {
        var status = 0
        var usage: JSONObject? = null
        var model: String? = null
        var error: String? = null
    }

    private companion object {
        fun testContext(): Context = Mockito.mock(Context::class.java) { call ->
            if (call.method.name == "getString") "Synthetic provider error"
            else Mockito.RETURNS_DEFAULTS.answer(call)
        }
        fun buildTransport(wire: WireObservation, deepseek: Boolean): OkHttpClient = OkHttpClient.Builder()
            .retryOnConnectionFailure(false).connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS)
            .apply {
                if (deepseek) {
                    protocols(listOf(Protocol.HTTP_1_1))
                    connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
                }
            }
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                wire.status = response.code
                val body = response.body ?: return@addNetworkInterceptor response
                val captured = Buffer()
                val source = object : ForwardingSource(body.source()) {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        val read = super.read(sink, byteCount)
                        if (read > 0 && captured.size + read <= 1_048_576) {
                            sink.copyTo(captured, sink.size - read, read)
                        }
                        return read
                    }

                    override fun close() {
                        try {
                            // 仅合成流驻留内存，关闭时提取 usage 后立刻丢弃正文。
                            val capturedText = captured.readUtf8()
                            fun observe(event: JSONObject) {
                                val value = event.optJSONObject("response") ?: event
                                value.optString("model").takeIf { it.isNotBlank() }?.let { wire.model = it.take(120) }
                                (event.optJSONObject("error") ?: value.optJSONObject("error"))?.let { error ->
                                    wire.error = error.optString("message").replace(
                                        Regex("sk-[A-Za-z0-9_-]+"), "[redacted]").take(400)
                                }
                                if (event.optString("type") == "error") {
                                    wire.error = event.optString("message").replace(
                                        Regex("sk-[A-Za-z0-9_-]+"), "[redacted]").take(400)
                                }
                                (event.optJSONObject("usage") ?: value.optJSONObject("usage"))?.let { wire.usage = it }
                            }
                            runCatching { JSONObject(capturedText) }.getOrNull()?.let(::observe)
                            val reader = ServerSentEventReader(capturedText.reader().buffered())
                            while (true) {
                                val data = reader.readData() ?: break
                                if (data.trim() == "[DONE]") continue
                                val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                                observe(event)
                            }
                        } finally { super.close() }
                    }
                }.buffer()
                response.newBuilder().body(object : ResponseBody() {
                    override fun contentType() = body.contentType()
                    override fun contentLength() = body.contentLength()
                    override fun source(): BufferedSource = source
                }).build()
            }.build()
    }
}
