package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import android.util.Base64
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.api.chat.llmprovider.safeStringOrEmpty
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.platform.ai.KiyoriResponsesCore
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.ChatUtils
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class OpenAIResponsesProvider(
    private val responsesApiEndpoint: String,
    apiKeyProvider: ApiKeyProvider,
    modelName: String,
    client: OkHttpClient,
    customHeaders: Map<String, String> = emptyMap(),
    private val responsesProviderType: ApiProviderType = ApiProviderType.OPENAI_RESPONSES,
    private val capabilityProviderType: ApiProviderType = ApiProviderType.OPENAI_RESPONSES,
    supportsVision: Boolean = false,
    supportsAudio: Boolean = false,
    supportsVideo: Boolean = false,
    enableToolCall: Boolean = false,
    private val disableEncryptedReasoningReplay: Boolean = false,
    private val accessProfile: AccessProfile = AccessProfile.STANDARD,
) : OpenAIProvider(
    apiEndpoint = responsesApiEndpoint,
    apiKeyProvider = apiKeyProvider,
    modelName = modelName,
    client = client,
    customHeaders = customHeaders,
    providerType = responsesProviderType,
    capabilityProviderType = capabilityProviderType,
    endpointProtocol = ApiProtocol.OPENAI_RESPONSES,
    modelListProtocol = ApiProtocol.OPENAI_RESPONSES,
    supportsVision = supportsVision,
    supportsAudio = supportsAudio,
    supportsVideo = supportsVideo,
    enableToolCall = enableToolCall
), ProviderReplayMetadataConsumer {
    override val consumedReplayMetadataKinds: Set<ProviderReplayMetadataKind> =
        setOf(ProviderReplayMetadataKind.OPENAI_RESPONSES_REASONING)

    override val useResponsesApi: Boolean = true
    override val supportsResponsesStreamResumption: Boolean =
        accessProfile != AccessProfile.CHATGPT_PLAN &&
            modelCapabilityProfile.executionPersistence ==
            ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME

    override fun createRequestBody(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean
    ): RequestBody =
        createRequestBody(
            context = context,
            chatHistory = chatHistory,
            modelParameters = modelParameters,
            enableThinking = enableThinking,
            stream = stream,
            availableTools = availableTools,
            preserveThinkInHistory = preserveThinkInHistory,
            providerRequestContext = null,
        )

    override fun createRequestBody(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean,
        providerRequestContext: ProviderRequestContext?,
    ): RequestBody {
        val quality = RequestThinkingQualityOverride.resolveBlocking(context)
        return createJsonRequestBody(
            ProviderToolCallIdentityContract.canonicalJsonText(
                createRequestJson(
                    context = context,
                    chatHistory = chatHistory,
                    modelParameters = modelParameters,
                    enableThinking = enableThinking,
                    stream = stream,
                    availableTools = availableTools,
                    preserveThinkInHistory = preserveThinkInHistory,
                    thinkingQualityLevel = quality,
                    sessionCacheKey = providerRequestContext?.chatId,
                ).toString()
            )
        )
    }

    internal fun createRequestJson(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        enableThinking: Boolean,
        stream: Boolean,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false,
        thinkingQualityLevel: Int,
        sessionCacheKey: String? = null,
    ): JSONObject {
        val requestChatHistory =
            if (enableThinking && !disableEncryptedReasoningReplay) {
                chatHistory
            } else {
                ChatUtils.stripOpenAiResponsesReasoningMetaTurns(chatHistory)
            }
        val source = createChatRequestObject(
            context,
            requestChatHistory,
            modelParameters,
            stream,
            availableTools,
            preserveThinkInHistory
        )
        // 宿主只装配一次历史和 schema；整个 wire 编译委托共享 Rust，不再逐段重复接线。
        return OpenAIResponsesModelCompiler.compile(
            source = source,
            provider = capabilityProviderType,
            identity = responsesProviderType,
            model = modelName,
            endpoint = responsesApiEndpoint,
            intent = UserExecutionIntent(enableThinking, thinkingQualityLevel),
            stream = stream,
            toolCallEnabled = enableToolCall,
            sessionCacheKey = sessionCacheKey,
            disableEncryptedReasoning = disableEncryptedReasoningReplay,
            accessProfile = accessProfile,
        )
    }

    internal fun isolatedCacheKey(): String? = modelCapabilityProfile.promptCacheNamespace?.let {
        buildPromptCacheKey(JSONArray().put(JSONObject().put("role", "user")), null, it)
    }

    internal fun buildPromptCacheKey(
        messagesArray: JSONArray,
        toolsJson: String?,
        namespace: String,
        sessionCacheKey: String? = null,
    ): String? {
        val tools = toolsJson?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
            when {
                text.startsWith("[") -> JSONArray(text)
                text.startsWith("{") -> JSONObject(text)
                else -> text
            }
        }
        val input = JSONObject()
            .put("messages", messagesArray)
            .put("tools", tools ?: JSONObject.NULL)
            .put("namespace", namespace)
            .put("model", modelName)
            .put("toolCall", enableToolCall)
        if (!sessionCacheKey.isNullOrBlank()) {
            input.put("sessionKey", sessionCacheKey.trim())
        }
        val result = JSONObject(KiyoriResponsesCore.compilePromptCacheKey(input.toString()))
        return if (result.isNull("key")) null else result.getString("key")
    }

}

/** 配置仍归 Android，规则与 Flutter 共用；不传递凭据、不发送 HTTP、不创建另一份模型状态。 */
internal object OpenAIResponsesModelCompiler {
    fun compile(
        source: JSONObject,
        provider: ApiProviderType,
        identity: ApiProviderType,
        model: String,
        endpoint: String,
        intent: UserExecutionIntent,
        stream: Boolean,
        toolCallEnabled: Boolean,
        sessionCacheKey: String? = null,
        disableEncryptedReasoning: Boolean = false,
        accessProfile: AccessProfile = AccessProfile.STANDARD,
    ): JSONObject {
        val contract = when (provider) {
            ApiProviderType.OPENAI_RESPONSES -> "openai"
            ApiProviderType.OPENAI_RESPONSES_GENERIC -> "compatible"
            else -> error("Responses compiler requires a Responses provider contract")
        }
        val configuration = JSONObject()
            .put("providerContract", contract)
            .put("deepseekIdentity", identity == ApiProviderType.DEEPSEEK)
            .put("model", model).put("endpoint", endpoint)
            .put("enableThinking", intent.enableThinking)
            .put("thinkingQualityLevel", intent.thinkingQualityLevel)
            .put("stream", stream).put("toolCallEnabled", toolCallEnabled)
        if (!sessionCacheKey.isNullOrBlank()) {
            configuration.put("sessionCacheKey", sessionCacheKey.trim())
        }
        if (disableEncryptedReasoning) {
            configuration.put("disableEncryptedReasoning", true)
        }
        if (accessProfile != AccessProfile.STANDARD) {
            configuration.put("accessProfile", accessProfile.wireValue)
        }
        return OpenAIResponsesPayloadAdapter.compileWithHistoryErrors {
            try {
                KiyoriResponsesCore.compileModelRequest(source.toString(), configuration.toString())
            } catch (error: IllegalStateException) {
                if (error.message == "MODEL_REQUEST_THINKING_REQUIRED") {
                    throw IllegalArgumentException("$model 不支持关闭思考（none）；请开启思考并选择 low 至 max。", error)
                }
                throw error
            }
        }
    }
}

internal object OpenAIResponsesRequestFeatureCompiler {
    fun apply(
        requestJson: JSONObject,
        compiledRequest: CompiledModelRequest,
        stream: Boolean,
    ) {
        val snapshot = JSONObject().put("request", requestJson)
            .put("reasoningEffort", compiledRequest.reasoningEffort?.wireValue ?: JSONObject.NULL)
            .put("reasoningSummaryEnabled", compiledRequest.reasoningSummaryEnabled)
            .put("encryptedReasoningEnabled", compiledRequest.encryptedReasoningContentEnabled)
            .put("background", compiledRequest.background).put("store", compiledRequest.store ?: JSONObject.NULL)
            .put("stream", stream).put("modelFamily", compiledRequest.profile.modelFamily)
            .put("official", compiledRequest.profile.providerContractAuthority == ProviderContractAuthority.OPENAI_OFFICIAL)
        // 只在整个 Rust 编译成功后更新调用者对象，失败不能留下半组 feature。
        val result = JSONObject(KiyoriResponsesCore.applyRequestFeatures(snapshot.toString()))
        requestJson.keys().asSequence().toList().forEach(requestJson::remove)
        result.keys().forEach { key -> requestJson.put(key, result.get(key)) }
    }
}

object OpenAIResponsesPayloadAdapter {

    data class UsageCounts(
        val totalInputTokens: Int,
        val actualInputTokens: Int,
        val cachedInputTokens: Int,
        val outputTokens: Int,
        val cacheMetricState: ProviderCacheMetricState,
        val cacheWriteTokens: Int = 0,
        val reasoningTokens: Int = 0,
        val outputTokensReported: Boolean = true,
        val reasoningTokensReported: Boolean = false,
        val cacheWriteTokensReported: Boolean = false,
    )

    data class ParsedResponseOutput(
        val textChunks: List<String>,
        val reasoningChunks: List<String>,
        val reasoningMetadataTags: List<String>,
        val reasoningObserved: Boolean,
        val toolCalls: JSONArray,
        val usage: UsageCounts?
    )

    fun parseUsageCounts(usage: JSONObject?): UsageCounts? {
        usage ?: return null
        return decodeUsageProjection(JSONObject(KiyoriResponsesCore.projectUsage(usage.toString())))
    }

    /** 只解码共享核心的固定 DTO；缺失与无效值的判断均由 Rust 完成。 */
    internal fun decodeUsageProjection(result: JSONObject): UsageCounts? {
        val value = result.optJSONObject("usage") ?: return null
        return UsageCounts(
            totalInputTokens = value.getInt("totalInputTokens"),
            actualInputTokens = value.getInt("actualInputTokens"),
            cachedInputTokens = value.getInt("cachedInputTokens"),
            cacheWriteTokens = value.getInt("cacheWriteTokens"),
            outputTokens = value.getInt("outputTokens"),
            reasoningTokens = value.getInt("reasoningTokens"),
            cacheMetricState = ProviderCacheMetricState.valueOf(value.getString("cacheMetricState")),
            outputTokensReported = value.getBoolean("outputTokensReported"),
            reasoningTokensReported = value.getBoolean("reasoningTokensReported"),
            cacheWriteTokensReported = value.getBoolean("cacheWriteTokensReported"),
        )
    }

    /** 真实 Android 请求与 Dart 复用 Rust；失败由 JNI 明确抛出，绝不重走旧转换。 */
    fun toResponsesRequest(chatStyleRequest: JSONObject, plainReasoningReplay: Boolean = false): JSONObject {
        return compileWithHistoryErrors {
            KiyoriResponsesCore.compileRequest(chatStyleRequest.toString(), plainReasoningReplay)
        }
    }

    internal fun compileWithHistoryErrors(compile: () -> String): JSONObject {
        val compiled = try {
            compile()
        } catch (error: IllegalStateException) {
            // 上层根据该异常类型决定工具历史错误的展示与处理；共享机器码不能抹掉原异常合同。
            if (error.message == "RESPONSES_HISTORY_TOOL_IDENTITY_CONFLICT" ||
                error.message == "RESPONSES_HISTORY_TOOL_OUTPUT_CONFLICT") {
                throw OpenAIResponsesProtocolException(requireNotNull(error.message)).also { it.initCause(error) }
            }
            val violation = when (error.message) {
                "MISSING_TOOL_RESULT" -> ProviderToolHistoryViolation.MISSING_TOOL_RESULT
                "TOOL_RESULT_WITHOUT_CALL" -> ProviderToolHistoryViolation.TOOL_RESULT_WITHOUT_CALL
                "TOOL_CALL_WITHOUT_PAYLOAD" -> ProviderToolHistoryViolation.TOOL_CALL_WITHOUT_PAYLOAD
                else -> throw error
            }
            throw ProviderToolHistoryProtocolException(violation, requireNotNull(error.message)).also {
                it.initCause(error)
            }
        }
        return JSONObject(compiled)
    }

    fun parseNonStreamingResponse(jsonResponse: JSONObject): ParsedResponseOutput {
        val textChunks = mutableListOf<String>()
        val reasoningChunks = mutableListOf<String>()
        val reasoningMetadataTags = mutableListOf<String>()
        val toolCalls = JSONArray()
        var reasoningObserved = false

        val output = jsonResponse.optJSONArray("output")
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                when (item.optString("type", "")) {
                    "message" -> {
                        val contentArray = item.optJSONArray("content")
                        if (contentArray != null) {
                            for (j in 0 until contentArray.length()) {
                                val part = contentArray.optJSONObject(j) ?: continue
                                when (part.optString("type", "")) {
                                    "output_text", "text" -> {
                                        val text = part.safeStringOrEmpty("text")
                                        if (text.isNotEmpty()) {
                                            textChunks.add(text)
                                        }
                                    }

                                    "refusal" -> {
                                        val refusal = part.safeStringOrEmpty("refusal")
                                        if (refusal.isNotEmpty()) textChunks.add(refusal)
                                    }

                                    "reasoning_text" -> {
                                        val text = part.safeStringOrEmpty("text")
                                        if (text.isNotEmpty()) {
                                            reasoningChunks.add(text)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "reasoning" -> {
                        reasoningObserved = true
                        createReasoningMetadataTag(item)?.let { reasoningMetadataTags.add(it) }
                        val summaryArray = item.optJSONArray("summary")
                        if (summaryArray != null) {
                            for (j in 0 until summaryArray.length()) {
                                val summaryPart = summaryArray.optJSONObject(j) ?: continue
                                val text = summaryPart.safeStringOrEmpty("text")
                                if (text.isNotEmpty()) {
                                    reasoningChunks.add(text)
                                }
                            }
                        }
                        val contentArray = item.optJSONArray("content")
                        if (contentArray != null) {
                            for (j in 0 until contentArray.length()) {
                                val part = contentArray.optJSONObject(j) ?: continue
                                if (part.optString("type") == "reasoning_text") {
                                    val text = part.safeStringOrEmpty("text")
                                    if (text.isNotEmpty()) reasoningChunks.add(text)
                                }
                            }
                        }
                    }

                    "function_call" -> {
                        val toolCall = convertFunctionCallItemToChatToolCall(item)
                        if (toolCall != null) {
                            toolCalls.put(toolCall)
                        }
                    }
                }
            }
        }

        return ParsedResponseOutput(
            textChunks = textChunks,
            reasoningChunks = reasoningChunks,
            reasoningMetadataTags = reasoningMetadataTags,
            reasoningObserved = reasoningObserved,
            toolCalls = toolCalls,
            usage = parseUsageCounts(jsonResponse.optJSONObject("usage"))
        )
    }

    fun createReasoningMetadataTag(item: JSONObject): String? {
        if (item.optString("type", "") != "reasoning") {
            return null
        }

        val id = item.safeStringOrEmpty("id").trim()
        val encryptedContent = item.safeStringOrEmpty("encrypted_content").trim()
        if (id.isEmpty() || encryptedContent.isEmpty()) {
            return null
        }

        val payload = JSONObject().apply {
            put("reasoning_id", id)
            put("encrypted_content", encryptedContent)
            // Responses API 要求重放的 reasoning item 始终携带 summary；空数组是合法值。
            val summaryArray = item.optJSONArray("summary") ?: JSONArray()
            put("summary", JSONArray(summaryArray.toString()))
        }
        val payloadBase64 = Base64.encodeToString(payload.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return ChatMarkupRegex.openAiResponsesReasoningMetaTag(payloadBase64)
    }

    private fun convertFunctionCallItemToChatToolCall(item: JSONObject): JSONObject? {
        val name = item.safeStringOrEmpty("name")
        if (name.isEmpty()) return null

        val arguments = item.safeStringOrEmpty("arguments").ifBlank { "{}" }
        val callId = item.safeStringOrEmpty("call_id").ifEmpty { item.safeStringOrEmpty("id") }

        return JSONObject().apply {
            if (callId.isNotEmpty()) {
                put("id", callId)
            }
            put("type", "function")
            put(
                "function",
                JSONObject().apply {
                    put("name", name)
                    put("arguments", arguments)
                }
            )
        }
    }
}
