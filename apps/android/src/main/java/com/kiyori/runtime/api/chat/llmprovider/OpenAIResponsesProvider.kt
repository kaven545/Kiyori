package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import android.util.Base64
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.ai.KiyoriResponsesCore
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.ChatUtils
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject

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
    enableToolCall: Boolean = false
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
    ): RequestBody {
        val requestChatHistory =
            if (enableThinking) {
                chatHistory
            } else {
                ChatUtils.stripOpenAiResponsesReasoningMetaTurns(chatHistory)
            }
        val baseRequestBodyJson = super.createRequestBodyInternal(
            context,
            requestChatHistory,
            modelParameters,
            stream,
            availableTools,
            preserveThinkInHistory
        )
        val jsonObject = JSONObject(baseRequestBodyJson)

        val compiledRequest = compileModelRequest(context, enableThinking)
        AppLogger.d(
            "OpenAIResponsesProvider",
            "Responses capability profile=${compiledRequest.profile.profileId}, " +
                "contractAuthority=${compiledRequest.profile.providerContractAuthority}, " +
                "executionPersistence=${compiledRequest.profile.executionPersistence}",
        )
        compiledRequest.reasoningEffort?.let { effort ->
            AppLogger.d(
                "OpenAIResponsesProvider",
                "Responses reasoning.effort=${effort.wireValue}, " +
                    "profile=${compiledRequest.profile.profileId}",
            )
        }
        OpenAIResponsesRequestFeatureCompiler.apply(
            requestJson = jsonObject,
            compiledRequest = compiledRequest,
            stream = stream,
        )
        OpenAIPromptCachePolicy.markStablePrefix(jsonObject, compiledRequest.profile)
        DeepSeekModelContract.applyThinkingOutputLimit(jsonObject, modelName, enableThinking, responses = true)

        return createJsonRequestBody(jsonObject.toString())
    }

    override fun customizeFinalRequestObject(
        requestObject: JSONObject,
        messagesArray: JSONArray,
        toolsJson: String?
    ) {
        val sourceTools = requestObject.optJSONArray("tools")
        if (sourceTools != null) {
            val toolCompilation =
                OpenAIResponsesToolSearchCompiler.compile(
                    sourceTools = sourceTools,
                    enabled =
                        modelCapabilityProfile.toolDiscovery ==
                            ToolDiscoveryCapability.OPENAI_TOOL_SEARCH,
                )
            requestObject.put("tools", toolCompilation.tools)
            if (toolCompilation.toolSearchAdded) {
                AppLogger.d(
                    "OpenAIResponsesProvider",
                    "Responses tool_search enabled; deferredFunctions=" +
                        toolCompilation.deferredFunctionCount,
                )
            }
        }

        if (modelCapabilityProfile.promptCache != PromptCacheCapability.OPENAI_PROMPT_CACHE_KEY) {
            return
        }

        if (requestObject.has("prompt_cache_key")) {
            return
        }

        val promptCacheKey =
            buildPromptCacheKey(
                messagesArray = messagesArray,
                toolsJson =
                    requestObject.optJSONArray("tools")?.toString()
                        ?: toolsJson,
                namespace = requireNotNull(modelCapabilityProfile.promptCacheNamespace),
            ) ?: return
        requestObject.put("prompt_cache_key", promptCacheKey)
        AppLogger.d("AIService", "Responses API自动附加prompt_cache_key: $promptCacheKey")
    }

    internal fun buildPromptCacheKey(
        messagesArray: JSONArray,
        toolsJson: String?,
        namespace: String,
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
        val result = JSONObject(KiyoriResponsesCore.compilePromptCacheKey(input.toString()))
        return if (result.isNull("key")) null else result.getString("key")
    }

}

internal object OpenAIResponsesRequestFeatureCompiler {
    fun apply(
        requestJson: JSONObject,
        compiledRequest: CompiledModelRequest,
        stream: Boolean,
    ) {
        OpenAIModelRequestConstraints.apply(requestJson, compiledRequest.profile)
        applyReasoning(
            requestJson = requestJson,
            compiledRequest = compiledRequest,
        )
        if (stream && compiledRequest.background) {
            // Background 执行使服务端推理与单条 HTTP/2 流解耦；store=false 保持请求语义，
            // OpenAI 仍会在可续接窗口内临时保存该 response 的传输状态。
            requestJson.put("background", true)
            requestJson.put("store", requireNotNull(compiledRequest.store))
        }
    }

    private fun applyReasoning(
        requestJson: JSONObject,
        compiledRequest: CompiledModelRequest,
    ) {
        val effort = compiledRequest.reasoningEffort ?: return
        val reasoningObject = requestJson.optJSONObject("reasoning")
        if (
            reasoningObject == null &&
                requestJson.has("reasoning") &&
                !requestJson.isNull("reasoning")
        ) {
            error("Responses reasoning must be a JSON object")
        }

        val finalReasoningObject = reasoningObject ?: JSONObject()
        finalReasoningObject.put("effort", effort.wireValue)
        if (
            compiledRequest.reasoningSummaryEnabled &&
                !finalReasoningObject.has("summary")
        ) {
            finalReasoningObject.put("summary", "auto")
        }

        requestJson.put("reasoning", finalReasoningObject)
        if (compiledRequest.encryptedReasoningContentEnabled) {
            ensureEncryptedReasoningContentIncluded(requestJson)
        }
    }

    private fun ensureEncryptedReasoningContentIncluded(requestJson: JSONObject) {
        val includeArray = requestJson.optJSONArray("include") ?: JSONArray().also {
            requestJson.put("include", it)
        }
        for (i in 0 until includeArray.length()) {
            if (includeArray.optString(i, "") == "reasoning.encrypted_content") {
                return
            }
        }
        includeArray.put("reasoning.encrypted_content")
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

    fun mapParameterNameForResponses(apiName: String): String {
        return when (apiName) {
            "max_tokens" -> "max_output_tokens"
            else -> apiName
        }
    }

    fun parseUsageCounts(usage: JSONObject?): UsageCounts? {
        usage ?: return null

        // JSONObject.optInt 会把 null、错类型和越界值伪装成 0 或截断；计量不能据此声称命中。
        fun count(json: JSONObject?, name: String): Int? {
            if (!ProviderUsageNumbers.present(json, name)) return null
            return ProviderUsageNumbers.read(json, name).takeIf { it >= 0 }
        }
        fun present(json: JSONObject?, name: String) = json?.has(name) == true && !json.isNull(name)
        val hit = count(usage, "prompt_cache_hit_tokens")
        val miss = count(usage, "prompt_cache_miss_tokens")
        val inputField = if (present(usage, "prompt_tokens")) "prompt_tokens" else "input_tokens"
        val outputField = if (present(usage, "completion_tokens")) "completion_tokens" else "output_tokens"
        val derivedInput = if (hit != null && miss != null) {
            (hit.toLong() + miss).takeIf { it <= Int.MAX_VALUE }?.toInt()
        } else null

        val rawTotalInputTokens =
            if (present(usage, inputField)) count(usage, inputField) ?: return null
            else derivedInput ?: return null
        val totalInputTokens = rawTotalInputTokens.coerceAtLeast(0)
        val outputTokens =
            if (present(usage, outputField)) count(usage, outputField) ?: return null else 0
        val cachedDetails =
            // 部分中转同时返回两套 details（另一套可能为空）；跟随输入总数的协议字段。
            if (inputField == "input_tokens") {
                usage.optJSONObject("input_tokens_details") ?: usage.optJSONObject("prompt_tokens_details")
            } else {
                usage.optJSONObject("prompt_tokens_details") ?: usage.optJSONObject("input_tokens_details")
            }
        val alternateDetails = usage.optJSONObject(
            if (inputField == "input_tokens") "prompt_tokens_details" else "input_tokens_details"
        )
        fun cacheDetailsFor(key: String): JSONObject? =
            if (present(cachedDetails, key)) cachedDetails else alternateDetails
        val readDetails = cacheDetailsFor("cached_tokens")
        val writeDetails = cacheDetailsFor("cache_write_tokens")
        val hasCacheMetric =
            present(usage, "prompt_cache_hit_tokens") ||
                present(usage, "cached_tokens") ||
                present(readDetails, "cached_tokens")
        val rawCachedInputTokens =
            when {
                present(usage, "prompt_cache_hit_tokens") -> hit ?: -1
                present(readDetails, "cached_tokens") -> count(readDetails, "cached_tokens") ?: -1
                present(usage, "cached_tokens") -> count(usage, "cached_tokens") ?: -1
                else -> 0
            }
        val cachedInputTokens = rawCachedInputTokens.coerceAtLeast(0)
        val boundedCachedInputTokens = cachedInputTokens.coerceAtMost(totalInputTokens)
        val hasCacheWriteMetric = present(writeDetails, "cache_write_tokens")
        val rawCacheWriteTokens = if (hasCacheWriteMetric) count(writeDetails, "cache_write_tokens") ?: -1 else 0
        val cacheWriteTokens = rawCacheWriteTokens.coerceIn(0, totalInputTokens - boundedCachedInputTokens)
        val cacheMetricState =
            when {
                rawTotalInputTokens < 0 ||
                    (present(usage, "prompt_cache_miss_tokens") &&
                        (miss == null || hit == null || hit.toLong() + miss != totalInputTokens.toLong())) ||
                    rawCachedInputTokens < 0 ||
                    rawCachedInputTokens > totalInputTokens ||
                    rawCacheWriteTokens < 0 ||
                    rawCacheWriteTokens.toLong() + rawCachedInputTokens > totalInputTokens ->
                    ProviderCacheMetricState.INVALID
                !hasCacheMetric -> ProviderCacheMetricState.NOT_REPORTED
                else -> ProviderCacheMetricState.REPORTED
            }
        val primaryOutputDetails = usage.optJSONObject(
            if (outputField == "output_tokens") "output_tokens_details" else "completion_tokens_details")
        val alternateOutputDetails = usage.optJSONObject(
            if (outputField == "output_tokens") "completion_tokens_details" else "output_tokens_details")
        val reportedReasoning = count(
            if (present(primaryOutputDetails, "reasoning_tokens")) primaryOutputDetails else alternateOutputDetails,
            "reasoning_tokens")
        val reasoningTokens = reportedReasoning ?: 0

        val hasUsageFields =
            usage.has("prompt_tokens") ||
                usage.has("input_tokens") ||
                usage.has("completion_tokens") ||
                usage.has("output_tokens") ||
                hasCacheMetric || hasCacheWriteMetric

        return if (hasUsageFields) {
            UsageCounts(
                totalInputTokens = totalInputTokens,
                actualInputTokens = totalInputTokens - boundedCachedInputTokens - cacheWriteTokens,
                cachedInputTokens = boundedCachedInputTokens,
                cacheWriteTokens = cacheWriteTokens,
                outputTokens = outputTokens,
                cacheMetricState = cacheMetricState,
                // 推理是输出的子集；矛盾字段不能截成输出总数后冒充真实推理用量。
                reasoningTokens = reasoningTokens.takeIf { it <= outputTokens } ?: 0,
                outputTokensReported = present(usage, outputField),
                reasoningTokensReported = reportedReasoning != null && reportedReasoning <= outputTokens,
                cacheWriteTokensReported = hasCacheWriteMetric && cacheMetricState != ProviderCacheMetricState.INVALID,
            )
        } else {
            null
        }
    }

    /** 真实 Android 请求与 Dart 复用 Rust；失败由 JNI 明确抛出，绝不重走旧转换。 */
    fun toResponsesRequest(chatStyleRequest: JSONObject, plainReasoningReplay: Boolean = false): JSONObject {
        val compiled = try {
            KiyoriResponsesCore.compileRequest(chatStyleRequest.toString(), plainReasoningReplay)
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
                                        val text = part.optString("text", "")
                                        if (text.isNotEmpty()) {
                                            textChunks.add(text)
                                        }
                                    }

                                    "reasoning_text" -> {
                                        val text = part.optString("text", "")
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
                                val text = summaryPart.optString("text", "")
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
                                    val text = part.optString("text")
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

        val id = item.optString("id", "").trim()
        val encryptedContent = item.optString("encrypted_content", "").trim()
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
        val name = item.optString("name", "")
        if (name.isEmpty()) return null

        val arguments = item.optString("arguments", "{}").ifBlank { "{}" }
        val callId = item.optString("call_id", item.optString("id", ""))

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
