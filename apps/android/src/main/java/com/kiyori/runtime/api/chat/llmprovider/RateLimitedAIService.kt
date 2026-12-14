package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.withEventChannel
import kotlinx.coroutines.sync.Semaphore

class RateLimitedAIService(
    private val delegate: AIService,
    private val rateLimiter: SlidingWindowRateLimiter?,
    private val concurrencySemaphore: Semaphore?
) : AIService by delegate, ProviderUsageReporting, ProviderReplayMetadataConsumer {

    /**
     * 装饰器必须转发真实协议消费能力：请求准备阶段按该集合保留隐藏 replay 元数据，
     * 消息收尾阶段按 [ProviderUsageReporting] 读取真实 usage；只转发 AIService 会让限流/并发
     * 配置下的会话丢失 provider 私有状态。
     */
    override val consumedReplayMetadataKinds: Set<ProviderReplayMetadataKind>
        get() = (delegate as? ProviderReplayMetadataConsumer)?.consumedReplayMetadataKinds ?: emptySet()

    override fun consumeLatestProviderUsageSnapshot(): ProviderUsageSnapshot? =
        (delegate as? ProviderUsageReporting)?.consumeLatestProviderUsageSnapshot()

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
    ): Stream<String> {
        // Provider.sendMessage only builds its lazy stream and revision-event channel; the network
        // request still starts on collection after the rate limiter and semaphore are acquired.
        // Keeping the delegate stream lets the decorator return its real event channel instead of a
        // parallel relay, so SAVEPOINT/ROLLBACK ordering and replay stay owned by the provider.
        val delegateStream = delegate.sendMessage(
            context = context,
            chatHistory = chatHistory,
            modelParameters = modelParameters,
            enableThinking = enableThinking,
            stream = stream,
            availableTools = availableTools,
            preserveThinkInHistory = preserveThinkInHistory,
            providerRequestContext = providerRequestContext,
            onTokensUpdated = onTokensUpdated,
            onNonFatalError = onNonFatalError,
            enableRetry = enableRetry
        )
        val limitedStream = com.kiyori.platform.util.stream.stream {
            var semaphoreAcquired = false
            try {
                rateLimiter?.acquire()
                concurrencySemaphore?.acquire()
                semaphoreAcquired = true

                delegateStream.collect { chunk ->
                    emit(chunk)
                }
            } finally {
                // 等待信号量时被取消不能释放从未取得的许可，否则会放大并发额度。
                if (semaphoreAcquired) {
                    concurrencySemaphore?.release()
                }
            }
        }
        return if (delegateStream is TextStreamEventCarrier) {
            limitedStream.withEventChannel(delegateStream.eventChannel)
        } else {
            limitedStream
        }
    }
}
