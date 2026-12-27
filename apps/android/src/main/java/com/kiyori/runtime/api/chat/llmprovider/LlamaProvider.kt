package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.llama.LlamaSession
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelOption
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.OperitPaths
import com.kiyori.platform.util.exceptions.UserCancellationException
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.StreamCollector
import com.kiyori.platform.util.stream.stream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class LlamaProvider(
    private val context: Context,
    private val modelName: String,
    private val sessionConfig: LlamaSession.Config,
    private val providerType: ApiProviderType = ApiProviderType.LLAMA_CPP,
    private val enableToolCall: Boolean = false
) : AIService {

    companion object {
        private const val TAG = "LlamaProvider"

        fun getModelsDir(): File {
            return OperitPaths.llamaModelsDir()
        }

        fun getModelFile(_context: Context, modelName: String): File {
            return File(getModelsDir(), modelName)
        }
    }

    private var _inputTokenCount: Int = 0
    private var _outputTokenCount: Int = 0
    private var _cachedInputTokenCount: Int = 0

    private val requests = LlamaRequestOwner(
        create = { LlamaSession.create(getModelFile(context, modelName).absolutePath, sessionConfig) },
        cancel = LlamaSession::cancel,
        release = LlamaSession::release,
    )

    override val inputTokenCount: Int
        get() = _inputTokenCount

    override val cachedInputTokenCount: Int
        get() = _cachedInputTokenCount

    override val outputTokenCount: Int
        get() = _outputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun resetTokenCounts() {
        _inputTokenCount = 0
        _outputTokenCount = 0
        _cachedInputTokenCount = 0
    }

    private fun logLargeString(prefix: String, message: String) {
        AppLogger.d(TAG, "$prefix${LlmLogPrivacy.summarizeText(message).format()}")
    }

    private fun logFinalOutput(content: CharSequence, prefix: String = "Final llama.cpp output: ") {
        logLargeString(prefix, content.toString())
    }

    override fun cancelStreaming() = requests.cancelStreaming()

    override fun release() = requests.closeSession()

    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        return ModelListFetcher.getLlamaLocalModels(context)
    }

    override suspend fun testConnection(context: Context): Result<String> = withContext(Dispatchers.IO) {
        if (!LlamaSession.isAvailable()) {
            return@withContext Result.failure(Exception(LlamaSession.getUnavailableReason()))
        }

        val modelFile = getModelFile(context, modelName)
        if (!modelFile.exists()) {
            return@withContext Result.failure(Exception(context.getString(R.string.llama_error_model_file_not_exist, modelFile.absolutePath)))
        }

        val testSession = LlamaSession.create(
            pathModel = modelFile.absolutePath,
            config = sessionConfig
        ) ?: return@withContext Result.failure(Exception(context.getString(R.string.llama_error_create_session_failed)))

        testSession.release()
        Result.success("llama.cpp backend is available (native ready).")
    }

    override suspend fun calculateInputTokens(
        chatHistory: List<PromptTurn>,
        availableTools: List<ToolPrompt>?
    ): Int {
        return withContext(Dispatchers.IO) {
            // 估算沿用会话不可用时的 0，不能从正在生成的回调重入并改写模板。
            requests.withRequest(onBusy = { 0 }) { epoch ->
                val s = requests.sessionFor(epoch) ?: return@withRequest 0

                val prompt = if (shouldUseToolCall(availableTools)) {
                    val messagesJson = StructuredToolCallBridge.buildMessagesJson(
                        history = chatHistory,
                        preserveThinkInHistory = false
                    )
                    val toolsJson = StructuredToolCallBridge.buildToolsJson(availableTools)
                    s.applyStructuredChatTemplate(messagesJson, toolsJson, true)
                } else {
                    val (roles, contents) = buildPlainPromptMessages(
                        chatHistory = chatHistory,
                        preserveThinkInHistory = false
                    )
                    s.applyChatTemplate(roles, contents, true)
                } ?: return@withRequest 0

                s.countTokens(prompt)
            }
        }
    }

    override suspend fun sendMessage(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean,
        providerRequestContext: ProviderRequestContext?,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit,
        onNonFatalError: suspend (error: String) -> Unit,
        enableRetry: Boolean
    ): Stream<String> = modelStream { requestEpoch ->
        fun cancelled() = requests.cancelled(requestEpoch)
        // 当前 llama.cpp 会话只编码文本，不能把媒体池标签当成模型已经感知的内容。
        chatHistory.forEach { MediaLinkParser.requireAvailableInput(it.content, image = false, audio = false, video = false) }

        if (!LlamaSession.isAvailable()) {
            throw java.io.IOException("${context.getString(R.string.llama_error_prefix)}: ${LlamaSession.getUnavailableReason()}")
        }

        val modelFile = getModelFile(context, modelName)
        if (!modelFile.exists()) {
            throw java.io.IOException(context.getString(R.string.llama_error_model_file_not_exist, modelFile.absolutePath))
        }

        val s = withContext(Dispatchers.IO) {
            requests.sessionFor(requestEpoch)
        }
        if (s == null) {
            throw java.io.IOException(context.getString(R.string.llama_error_session_create_failed))
        }

        val effectiveEnableToolCall = shouldUseToolCall(availableTools)

        if (effectiveEnableToolCall) {
            AppLogger.d(TAG, "llama.cpp Tool Call转换已启用，tools=${availableTools?.size ?: 0}")
        }

        val prompt = withContext(Dispatchers.IO) {
            if (effectiveEnableToolCall) {
                val messagesJson = StructuredToolCallBridge.buildMessagesJson(
                    history = chatHistory,
                    preserveThinkInHistory = preserveThinkInHistory
                )
                val toolsJson = StructuredToolCallBridge.buildToolsJson(availableTools)
                s.applyStructuredChatTemplate(messagesJson, toolsJson, true)
            } else {
                val (roles, contents) = buildPlainPromptMessages(
                    chatHistory = chatHistory,
                    preserveThinkInHistory = preserveThinkInHistory
                )
                s.applyChatTemplate(roles, contents, true)
            }
        }
        if (prompt.isNullOrBlank()) {
            throw java.io.IOException(context.getString(R.string.llama_error_chat_template_failed))
        }

        AppLogger.d(
            TAG,
            "Final prompt summary: ${LlmLogPrivacy.summarizeText(prompt).format()}"
        )

        val temperature = modelParameters
            .firstOrNull { it.id == "temperature" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 1.0f
        val topP = modelParameters
            .firstOrNull { it.id == "top_p" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 1.0f
        val topK = modelParameters
            .firstOrNull { it.id == "top_k" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toInt() }
            ?: 0
        val repetitionPenalty = modelParameters
            .firstOrNull { it.id == "repetition_penalty" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 1.0f
        val frequencyPenalty = modelParameters
            .firstOrNull { it.id == "frequency_penalty" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 0.0f
        val presencePenalty = modelParameters
            .firstOrNull { it.id == "presence_penalty" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 0.0f

        withContext(Dispatchers.IO) {
            requests.checkActive(requestEpoch)
            check(
                s.setSamplingParams(
                    temperature = temperature,
                    topP = topP,
                    topK = topK,
                    repetitionPenalty = repetitionPenalty,
                    frequencyPenalty = frequencyPenalty,
                    presencePenalty = presencePenalty,
                    penaltyLastN = 64
                )
            ) { "Could not set llama.cpp sampling parameters" }

            if (!effectiveEnableToolCall) {
                check(s.clearToolCallGrammar()) { "Could not clear llama.cpp tool grammar" }
            }
        }

        requests.checkActive(requestEpoch)
        _inputTokenCount = s.countTokens(prompt)
        requests.checkActive(requestEpoch)
        _outputTokenCount = 0
        onTokensUpdated(_inputTokenCount, 0, 0)

        val requestedMaxNewTokens = modelParameters
            .find { it.name == "max_tokens" }
            ?.let { (it.currentValue as? Number)?.toInt() }
            ?: -1

        AppLogger.d(
            TAG,
            "开始llama.cpp推理，history=${chatHistory.size}, threads=${sessionConfig.nThreads}, n_ctx=${sessionConfig.nCtx}, n_batch=${sessionConfig.nBatch}, n_ubatch=${sessionConfig.nUBatch}, gpu_layers=${sessionConfig.nGpuLayers}, mmap=${sessionConfig.useMmap}"
        )

        var outputTokenCount = 0
        val toolCallOutputBuffer = StringBuilder()
        val finalOutputBuffer = StringBuilder()

        val success = withContext(Dispatchers.IO) {
            !cancelled() && s.generateStream(prompt, requestedMaxNewTokens) { token ->
                if (cancelled()) {
                    false
                } else {
                    outputTokenCount += 1
                    _outputTokenCount = outputTokenCount

                    if (effectiveEnableToolCall) {
                        toolCallOutputBuffer.append(token)
                    } else {
                        finalOutputBuffer.append(token)
                        if (stream) runBlocking { emit(token) }
                    }

                    if (cancelled()) return@generateStream false
                    runBlocking {
                        onTokensUpdated(_inputTokenCount, 0, _outputTokenCount)
                    }

                    !cancelled()
                }
            }
        }

        // 验证推理成功后才解析/发布工具，避免取消或失败的半截参数产生副作用。
        ProviderGenerationTerminalPolicy.requireLocalSuccess("llama.cpp", success, cancelled())
        if (effectiveEnableToolCall) {
            val normalizedPayload = withContext(Dispatchers.IO) {
                s.parseToolCallResponse(toolCallOutputBuffer.toString())
            }
            val converted = StructuredToolCallBridge.convertToolCallPayloadToXml(
                normalizedPayload ?: toolCallOutputBuffer.toString()
            )
            ProviderGenerationTerminalPolicy.requireLocalSuccess("llama.cpp", success, cancelled())
            if (converted.isNotBlank()) {
                finalOutputBuffer.append(converted)
                emit(converted)
            }
        }

        if (!effectiveEnableToolCall && !stream && finalOutputBuffer.isNotEmpty()) {
            emit(finalOutputBuffer.toString())
        }

        AppLogger.i(TAG, "llama.cpp推理完成，输出token数: $_outputTokenCount")
        logFinalOutput(finalOutputBuffer, "Final llama.cpp output summary: ")
    }

    private fun shouldUseToolCall(availableTools: List<ToolPrompt>?): Boolean {
        return enableToolCall && !availableTools.isNullOrEmpty()
    }

    private fun buildPlainPromptMessages(
        chatHistory: List<PromptTurn>,
        preserveThinkInHistory: Boolean
    ): Pair<List<String>, List<String>> {
        val normalizedHistory =
            chatHistory.map { turn ->
                val role =
                    when (turn.kind) {
                        PromptTurnKind.SYSTEM -> "system"
                        PromptTurnKind.USER,
                        PromptTurnKind.SUMMARY,
                        PromptTurnKind.TOOL_RESULT -> "user"
                        PromptTurnKind.ASSISTANT,
                        PromptTurnKind.TOOL_CALL -> "assistant"
                    }
                val content =
                    if (!preserveThinkInHistory && turn.kind == PromptTurnKind.ASSISTANT) {
                        ChatUtils.removeThinkingContent(turn.content)
                    } else {
                        turn.content
                    }
                role to content
            }
        val roles = ArrayList<String>(normalizedHistory.size)
        val contents = ArrayList<String>(normalizedHistory.size)

        for ((role, content) in normalizedHistory) {
            roles.add(role)
            contents.add(content)
        }

        return roles to contents
    }

    private fun modelStream(block: suspend StreamCollector<String>.(Long) -> Unit): Stream<String> = stream {
        requests.withRequest { epoch -> block(epoch) }
    }
}

// 模板会改变同一会话的语法和解析器。回调可能在另一线程请求计数，不能排队等自己。
internal class LlamaRequestOwner<S : Any>(
    private val create: () -> S?,
    private val cancel: (S) -> Unit,
    private val release: (S) -> Unit,
) {
    private val lock = Any()
    @Volatile private var epoch = 0L
    private var active = false
    private var retiring = false
    private var session: S? = null

    suspend fun <T> withRequest(
        onBusy: () -> T = { error("llama.cpp session is busy") },
        block: suspend (Long) -> T,
    ): T {
        val current = synchronized(lock) {
            if (active) return@synchronized null
            active = true
            ++epoch
        } ?: return onBusy()
        var failure: Throwable? = null
        try {
            val result = block(current)
            checkActive(current)
            return result
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            val retired = synchronized(lock) {
                active = false
                if (retiring) detach() else null
            }
            if (retired != null) {
                try {
                    release(retired)
                } catch (cleanup: Throwable) {
                    val first = failure ?: throw cleanup
                    if (first !== cleanup) first.addSuppressed(cleanup)
                }
            }
        }
    }

    fun sessionFor(current: Long): S? = synchronized(lock) {
        checkActive(current)
        check(active)
        session ?: create().also { session = it }
    }

    fun cancelled(current: Long): Boolean = current != epoch

    fun checkActive(current: Long) {
        if (cancelled(current)) throw UserCancellationException("llama.cpp generation cancelled")
    }

    fun cancelStreaming() {
        synchronized(lock) {
            epoch++
            session?.let(cancel)
        }
    }

    fun closeSession() {
        val retired = synchronized(lock) {
            if (retiring) return
            epoch++
            if (active) {
                retiring = true
                session?.let(cancel)
                return
            }
            detach()
        }
        retired?.let(release)
    }

    private fun detach(): S? {
        retiring = false
        return session.also { session = null }
    }
}
