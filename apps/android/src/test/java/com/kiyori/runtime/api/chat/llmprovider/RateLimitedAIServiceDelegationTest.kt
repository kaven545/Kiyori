package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ModelOption
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.platform.util.stream.MutableSharedStream
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.TextStreamEvent
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.TextStreamEventType
import com.kiyori.platform.util.stream.withEventChannel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock

class RateLimitedAIServiceDelegationTest {
    @Test
    fun decoratorForwardsUsageReplayMetadataCapabilitiesAndRevisionEvents() = runBlocking {
        val service = CapableFakeService()
        val decorated = RateLimitedAIService(service, rateLimiter = null, concurrencySemaphore = null)

        val replayConsumer = decorated as? ProviderReplayMetadataConsumer
        val usageReporter = decorated as? ProviderUsageReporting
        assertTrue(replayConsumer != null)
        assertTrue(usageReporter != null)
        assertEquals(
            setOf(ProviderReplayMetadataKind.OPENAI_RESPONSES_REASONING),
            replayConsumer!!.consumedReplayMetadataKinds,
        )
        assertSame(service.snapshot, usageReporter!!.consumeLatestProviderUsageSnapshot())
        assertNull(decorated.consumeLatestProviderUsageSnapshot())

        val response = decorated.sendMessage(mockContext(), emptyList(), emptyList(), false, true, null)
        val output = StringBuilder()
        response.collect { output.append(it) }
        assertEquals("hello", output.toString())
        val carrier = response as? TextStreamEventCarrier
        assertTrue(carrier != null)
        assertSame(service.eventChannel, carrier!!.eventChannel)
        assertEquals(
            listOf(TextStreamEventType.SAVEPOINT, TextStreamEventType.ROLLBACK),
            carrier.eventChannel.replayCache.map { it.eventType },
        )
    }

    private fun mockContext(): Context =
        mock()

    private class CapableFakeService :
        AIService,
        ProviderUsageReporting,
        ProviderReplayMetadataConsumer {
        val snapshot =
            ProviderUsageSnapshot(
                providerModel = "OPENAI_RESPONSES:fake",
                protocol = ApiProtocol.OPENAI_RESPONSES,
                totalInputTokens = 10,
                uncachedInputTokens = 10,
                cacheReadTokens = 0,
                cacheWriteTokens = 0,
                outputTokens = 2,
                reasoningTokens = 0,
                cacheMetricState = ProviderCacheMetricState.NOT_REPORTED,
                source = ProviderUsageSource.PROVIDER,
            )
        val eventChannel = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        private var consumptionCount = 0

        override val consumedReplayMetadataKinds: Set<ProviderReplayMetadataKind> =
            setOf(ProviderReplayMetadataKind.OPENAI_RESPONSES_REASONING)

        override fun consumeLatestProviderUsageSnapshot(): ProviderUsageSnapshot? =
            if (consumptionCount++ == 0) snapshot else null

        override val inputTokenCount: Int = 0
        override val cachedInputTokenCount: Int = 0
        override val outputTokenCount: Int = 0
        override val providerModel: String = "OPENAI_RESPONSES:fake"

        override fun resetTokenCounts() {}

        override fun cancelStreaming() {}

        override suspend fun getModelsList(context: Context): Result<List<ModelOption>> =
            Result.success(emptyList())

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
            enableRetry: Boolean,
        ): Stream<String> =
            com.kiyori.platform.util.stream.stream {
                eventChannel.emit(
                    TextStreamEvent(
                        eventType = TextStreamEventType.SAVEPOINT,
                        id = "attempt",
                        contentLength = 0,
                    )
                )
                emit("hello")
                eventChannel.emit(
                    TextStreamEvent(
                        eventType = TextStreamEventType.ROLLBACK,
                        id = "attempt",
                        contentLength = 0,
                        discardedLength = 0,
                    )
                )
            }.withEventChannel(eventChannel)

        override suspend fun testConnection(context: Context): Result<String> =
            Result.success("ok")

        override suspend fun calculateInputTokens(
            chatHistory: List<PromptTurn>,
            availableTools: List<ToolPrompt>?,
        ): Int = 0
    }
}
