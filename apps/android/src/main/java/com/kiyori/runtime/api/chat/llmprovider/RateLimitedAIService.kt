package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.withEventChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore

internal suspend fun <T> withRequestAdmission(
    rateLimiter: SlidingWindowRateLimiter?,
    concurrency: Semaphore?,
    collect: suspend () -> T,
): T {
    while (true) {
        // 先由原 FIFO 信号量预约并发。等到窗口再开时需要重新排队，不能提前扣除分钟额度。
        concurrency?.acquire()
        val waitMs = try {
            currentCoroutineContext().ensureActive()
            val remaining = rateLimiter?.tryAcquire() ?: 0L
            if (remaining == 0L) return collect()
            remaining
        } finally {
            // 只释放已取得的许可。窗口未开时先释放再等待，收集开始后的取消不退款。
            concurrency?.release()
        }
        delay(waitMs)
    }
}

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
            withRequestAdmission(rateLimiter, concurrencySemaphore) {
                delegateStream.collect { chunk ->
                    emit(chunk)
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
