package com.ai.assistance.operit.api.chat.llmprovider

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config


import com.kiyori.runtime.api.chat.llmprovider.SingleApiKeyProvider
import com.kiyori.runtime.api.chat.llmprovider.LlmRequestTraceContext
import android.content.Context
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.TextStreamEventType
import com.kiyori.platform.util.stream.TextStreamRevisionTracker
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.util.concurrent.atomic.AtomicInteger

/**
 * Regression coverage for issue #1375.
 *
 * Kiyori 只重试有传输证据的提交前失败；已提交的断流保留部分文本并报错。
 * 安全重试仍必须发布生产者原始坐标，不能从当前可见缓冲区反推回滚起点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ProviderRetryRollbackTest {
    @Test
    fun `an interrupted submitted response keeps partial output and never resubmits`() = runTest {
        val attempts = AtomicInteger(0)
        val provider = providerFor(attempts) { abortedStream(ABORTED_FIRST_TEXT) }
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val response = send(provider)
            val partial = StringBuilder()
            try {
                response.collect { partial.append(it) }
                org.junit.Assert.fail("A response without a terminal event must fail")
            } catch (error: java.io.IOException) {
                assertTrue(generateSequence<Throwable>(error) { it.cause }
                    .any { it.message?.contains("AI_CHAT_TERMINAL_MISSING") == true })
            }
            assertEquals(1, attempts.get())
            assertEquals(ABORTED_FIRST_TEXT, partial.toString())
            assertTrue((response as TextStreamEventCarrier).eventChannel.replayCache
                .none { it.eventType == TextStreamEventType.ROLLBACK })
        }
    }

    @Test
    fun `safe retries before submission publish absolute rollback offsets`() = runTest {
        val attempts = AtomicInteger(0)
        val provider = providerFor(attempts, preSubmissionFailures = 2) { attempt ->
            if (attempt <= 2) throw java.io.IOException("connection failed before submission")
            SUCCESSFUL_STREAM
        }
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val response = send(provider)
            val tracker = collect(response)
            assertEquals(SUCCESSFUL_TEXT, tracker.currentContent().toString())
            val events = (response as TextStreamEventCarrier).eventChannel.replayCache
            val rollbacks = events.filter { it.eventType == TextStreamEventType.ROLLBACK }
            assertEquals(2, rollbacks.size)
            assertTrue(rollbacks.all { it.contentLength == 0 && it.discardedLength == 0 })
            assertEquals(3, attempts.get())
        }
    }

    private fun providerFor(
        attempts: AtomicInteger,
        preSubmissionFailures: Int = 0,
        streamForAttempt: (Int) -> String
    ): OpenAIProvider {
        val client =
            OkHttpClient.Builder()
                .addInterceptor(
                    Interceptor { chain ->
                        val attempt = attempts.incrementAndGet()
                        if (attempt <= preSubmissionFailures) {
                            // 与生产 EventListener 一样标记连接失败；单靠异常文字无法证明未提交。
                            val trace = requireNotNull(chain.request().tag(LlmRequestTraceContext::class.java))
                            trace.state.markConnecting("DIRECT", "IPv4")
                            trace.state.markConnectionFailed()
                        }
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "text/event-stream")
                            .body(
                                streamForAttempt(attempt)
                                    .toResponseBody("text/event-stream".toMediaType())
                            )
                            .build()
                    }
                )
                .build()
        // 拦截器直接给出响应。沿用收集协程的测试时钟推进退避，仍走真实重试与回滚策略。
        return object : OpenAIProvider(
            apiEndpoint = "https://example.test/v1/chat/completions",
            apiKeyProvider = SingleApiKeyProvider("test-key"),
            modelName = "gpt-test",
            client = client,
            providerType = ApiProviderType.OPENAI
        ) {
            override val responseExecutionDispatcher = kotlinx.coroutines.Dispatchers.Unconfined
        }
    }

    private suspend fun send(provider: OpenAIProvider): Stream<String> {
        val context = mock<Context>()
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.getString(any<Int>())).thenReturn("status")
        whenever(context.getString(any<Int>(), any())).thenReturn("status")
        return provider.sendMessage(
            context = context,
            chatHistory = listOf(PromptTurn(PromptTurnKind.USER, "Hi")),
            modelParameters = emptyList(),
            enableThinking = false,
            stream = true,
            availableTools = null,
            preserveThinkInHistory = false,
            onTokensUpdated = { _, _, _ -> },
            onNonFatalError = {},
            enableRetry = true
        )
    }

    private suspend fun collect(response: Stream<String>): TextStreamRevisionTracker {
        val tracker = TextStreamRevisionTracker()
        response.collect { chunk -> tracker.append(chunk) }
        (response as TextStreamEventCarrier).eventChannel.replayCache.forEach { event ->
            when (event.eventType) {
                TextStreamEventType.SAVEPOINT -> tracker.savepoint(event.id, event.contentLength)
                TextStreamEventType.ROLLBACK ->
                    tracker.rollback(event.id, event.contentLength, event.discardedLength)
            }
        }
        return tracker
    }

    companion object {
        private const val ABORTED_FIRST_TEXT = "<tool_L6Gi"

        private const val SUCCESSFUL_TEXT =
            "<tool_AB12 name=\"get_notifications\"><param name=\"filter\">qq</param></tool_AB12>"

        private val SUCCESSFUL_STREAM =
            """
            data: {"choices":[{"delta":{"content":"<tool_AB12 name=\"get_notifications\">"},"finish_reason":null}]}

            data: {"choices":[{"delta":{"content":"<param name=\"filter\">qq</param>"},"finish_reason":null}]}

            data: {"choices":[{"delta":{"content":"</tool_AB12>"},"finish_reason":null}]}

            data: {"choices":[{"delta":{},"finish_reason":"stop"}]}

            data: [DONE]

            """.trimIndent()

        private fun abortedStream(text: String): String =
            """
            data: {"choices":[{"delta":{"content":"$text"},"finish_reason":null}]}

            """.trimIndent()
    }
}
