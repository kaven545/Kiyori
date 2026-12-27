package com.ai.assistance.llama



class LlamaSession private constructor(sessionPtr: Long) {

    data class Config(
        val nThreads: Int = 4,
        val nCtx: Int = 2048,
        val nBatch: Int = 512,
        val nUBatch: Int = 512,
        val nGpuLayers: Int = 0,
        val useMmap: Boolean = false,
        val flashAttention: Boolean = false,
        val kvUnified: Boolean = true,
        val offloadKqv: Boolean = false
    )

    companion object {
        fun isAvailable(): Boolean = runCatching { LlamaNative.nativeIsAvailable() }.getOrDefault(false)

        fun getUnavailableReason(): String = runCatching { LlamaNative.nativeGetUnavailableReason() }
            .getOrDefault("llama.cpp backend unavailable")

        fun create(
            pathModel: String,
            config: Config
        ): LlamaSession? {
            if (!isAvailable()) return null
            val ptr = LlamaNative.nativeCreateSession(
                pathModel = pathModel,
                nThreads = config.nThreads,
                nCtx = config.nCtx,
                nBatch = config.nBatch,
                nUBatch = config.nUBatch,
                nGpuLayers = config.nGpuLayers,
                useMmap = config.useMmap,
                flashAttention = config.flashAttention,
                kvUnified = config.kvUnified,
                offloadKqv = config.offloadKqv
            )
            if (ptr == 0L) return null
            return LlamaSession(ptr)
        }
    }

    private val calls = LlamaSessionCalls(
        sessionPtr,
        cancelNative = { LlamaNative.nativeCancel(it) },
        releaseNative = { LlamaNative.nativeReleaseSession(it) }
    )

    fun countTokens(text: String): Int = calls.withActiveCall { ptr ->
        LlamaNative.nativeCountTokens(ptr, text)
    }

    fun generateStream(prompt: String, maxTokens: Int, onToken: (String) -> Boolean): Boolean =
        calls.generate { ptr, cancelled ->
            val emitToken = onToken
            !cancelled() && LlamaNative.nativeGenerateStream(
                ptr,
                prompt,
                maxTokens,
                object : LlamaNative.GenerationCallback {
                    override fun onToken(token: String): Boolean =
                        !cancelled() && emitToken(token) && !cancelled()
                }
            )
        }

    fun applyStructuredChatTemplate(
        messagesJson: String,
        toolsJson: String?,
        addAssistant: Boolean
    ): String? = calls.withActiveCall { ptr ->
        LlamaNative.nativeApplyStructuredChatTemplate(
            ptr,
            messagesJson,
            toolsJson,
            addAssistant
        )
    }

    fun clearToolCallGrammar(): Boolean = calls.withActiveCall { ptr ->
        LlamaNative.nativeClearToolCallGrammar(ptr)
    }

    fun parseToolCallResponse(content: String): String? = calls.withActiveCall { ptr ->
        LlamaNative.nativeParseToolCallResponse(ptr, content)
    }

    fun applyChatTemplate(
        roles: List<String>,
        contents: List<String>,
        addAssistant: Boolean
    ): String? = calls.withActiveCall { ptr ->
        LlamaNative.nativeApplyChatTemplate(
            ptr,
            roles.toTypedArray(),
            contents.toTypedArray(),
            addAssistant
        )
    }

    fun setSamplingParams(
        temperature: Float,
        topP: Float,
        topK: Int,
        repetitionPenalty: Float,
        frequencyPenalty: Float,
        presencePenalty: Float,
        penaltyLastN: Int = 64
    ): Boolean = calls.withActiveCall { ptr ->
        LlamaNative.nativeSetSamplingParams(
            ptr,
            temperature,
            topP,
            topK,
            repetitionPenalty,
            frequencyPenalty,
            presencePenalty,
            penaltyLastN
        )
    }

    fun cancel() = calls.cancel()

    fun release() = calls.release()
}

/** One model operation at a time. Cancellation and close never wait for the model lock. */
internal class LlamaSessionCalls(
    private var handle: Long,
    private val cancelNative: (Long) -> Unit,
    private val releaseNative: (Long) -> Unit
) {
    private class Generation {
        @Volatile var cancelled = false
    }

    private val model = Any()
    private val lifecycle = Any()
    @Volatile private var closing = false
    private var activeCalls = 0
    private var generation: Generation? = null

    fun <T> withActiveCall(block: (Long) -> T): T = withActiveCall(null, block)

    fun generate(block: (Long, () -> Boolean) -> Boolean): Boolean {
        // Cancellation can race JNI entry, where native code resets the previous request's flag.
        val current = Generation()
        val success = withActiveCall(current) { ptr -> block(ptr) { current.cancelled } }
        return success && !current.cancelled
    }

    private fun <T> withActiveCall(current: Generation?, block: (Long) -> T): T {
        check(!closing) { "LlamaSession has been released" }
        check(!Thread.holdsLock(model)) { "Cannot re-enter the llama model from its callback" }
        return synchronized(model) {
            val ptr = synchronized(lifecycle) {
                check(!closing && handle != 0L) { "LlamaSession has been released" }
                activeCalls++
                generation = current
                handle
            }
            var firstFailure: Throwable? = null
            try {
                block(ptr)
            } catch (failure: Throwable) {
                firstFailure = failure
                throw failure
            } finally {
                val retired = synchronized(lifecycle) {
                    generation = null
                    activeCalls--
                    takeClosedHandle()
                }
                if (retired != 0L) {
                    try {
                        releaseNative(retired)
                    } catch (cleanup: Throwable) {
                        val original = firstFailure ?: throw cleanup
                        if (original !== cleanup) original.addSuppressed(cleanup)
                    }
                }
            }
        }
    }

    fun cancel() {
        synchronized(lifecycle) {
            if (!closing) cancelGeneration()
        }
    }

    fun release() {
        val retired = synchronized(lifecycle) {
            if (closing) return
            closing = true
            cancelGeneration()
            takeClosedHandle()
        }
        if (retired != 0L) releaseNative(retired)
    }

    // Called under lifecycle. The native operation only sets an atomic flag.
    private fun cancelGeneration() {
        val current = generation ?: return
        if (current.cancelled) return
        current.cancelled = true
        cancelNative(handle)
    }

    private fun takeClosedHandle(): Long {
        if (!closing || activeCalls != 0) return 0L
        return handle.also { handle = 0L }
    }
}
