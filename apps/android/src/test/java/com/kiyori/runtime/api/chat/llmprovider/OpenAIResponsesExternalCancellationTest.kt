package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.ai.assistance.operit.data.model.MessageProviderStateEntity
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEventEntity
import com.ai.assistance.operit.data.model.ProviderExecutionStatus
import com.ai.assistance.operit.data.model.ToolPrompt
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class OpenAIResponsesExternalCancellationTest {
    @Test
    fun externallyCancelledResumableResponsesFinalizesRemoteAndLocalCancellation() = runBlocking {
        // 只隔离 JVM 不提供的 Android 日志输出，保留实际日志门面与脱敏链。
        Mockito.mockStatic(android.util.Log::class.java).use {
            MockWebServer().use { server ->
                server.start()
                val firstBody =
                    "data: {\"type\":\"response.created\",\"sequence_number\":0,\"response\":{\"id\":\"resp_cancel\",\"status\":\"in_progress\"}}\n\n" +
                        "data: {\"type\":\"response.output_text.delta\",\"sequence_number\":1,\"item_id\":\"message\",\"output_index\":0,\"content_index\":0,\"delta\":\"hold\"}\n\n"
                server.enqueue(
                    MockResponse()
                        .setHeader("Content-Type", "text/event-stream")
                        .setBody(firstBody)
                )
                server.enqueue(
                    MockResponse().setBody("{\"id\":\"resp_cancel\",\"status\":\"cancelled\"}")
                )
                val persistence = RecordingPersistence()
                val provider =
                    ResumableProvider(server.url("/v1/responses").toString(), persistence)
                val context = createContext()
                val received = StringBuilder()
                var failure: Throwable? = null
                val job =
                    launch {
                        try {
                            provider
                                .sendMessage(
                                    context = context,
                                    chatHistory = listOf(PromptTurn(PromptTurnKind.USER, "hold stream")),
                                    modelParameters = emptyList(),
                                    enableThinking = false,
                                    stream = true,
                                    availableTools = null,
                                    preserveThinkInHistory = false,
                                    providerRequestContext = requestContext("external-cancel"),
                                    onTokensUpdated = { _, _, _ -> },
                                    onNonFatalError = {},
                                    enableRetry = true,
                                )
                                .collect { received.append(it) }
                        } catch (error: Throwable) {
                            failure = error
                        }
                    }

                persistence.awaitBlockedAppend()
                job.cancelAndJoin()

                val requests = buildList {
                    while (true) {
                        val request = server.takeRequest(2, TimeUnit.SECONDS) ?: break
                        add(request)
                    }
                }
                assertEquals(2, requests.size)
                assertEquals("/v1/responses", requests[0].path)
                assertEquals("/v1/responses/resp_cancel/cancel", requests[1].path)
                assertEquals(
                    listOf(
                        ProviderExecutionStatus.CANCELLING,
                        ProviderExecutionStatus.CANCELLED,
                    ),
                    persistence.statuses.toList(),
                )
                assertTrue("Cancellation must be rethrown, got $failure", failure is CancellationException)
            }
        }
    }

    private fun requestContext(localExecutionId: String): ProviderRequestContext =
        ProviderRequestContext(
            localExecutionId = localExecutionId,
            chatId = "chat-cancel",
            messageTimestamp = 1L,
            variantIndex = 0,
            hopOrdinal = 0,
        )

    private fun createContext(): Context {
        val context = mock<Context>()
        whenever(context.getString(any())).thenReturn("request cancelled")
        whenever(context.getString(any(), any(), any())).thenReturn("request failed")
        return context
    }

    private class RecordingPersistence : OpenAIResponsesExecutionPersistence {
        val statuses: MutableList<ProviderExecutionStatus> =
            Collections.synchronizedList(mutableListOf<ProviderExecutionStatus>())
        private val blocked = CompletableDeferred<Unit>()
        private var blockedOnce = false

        suspend fun awaitBlockedAppend() {
            blocked.await()
        }

        override suspend fun createExecution(
            execution: ProviderExecutionEntity,
            initialMessageState: MessageProviderStateEntity,
        ) {}

        override suspend fun appendEvent(
            localExecutionId: String,
            remoteResponseId: String,
            sequenceNumber: Long,
            eventType: String,
            payloadJson: String,
            nextMessageState: MessageProviderStateEntity,
            terminalEventType: String?,
            lastErrorCode: String?,
            lastErrorMessage: String?,
            completedAt: Long?,
            receivedAt: Long,
        ): ProviderEventAppendOutcome {
            if (!blockedOnce && eventType == "response.output_text.delta") {
                blockedOnce = true
                blocked.complete(Unit)
                awaitCancellation()
            }
            val sha256 =
                MessageDigest.getInstance("SHA-256")
                    .digest(payloadJson.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
            return ProviderEventAppendOutcome.Appended(
                ProviderExecutionEventEntity(
                    localExecutionId = localExecutionId,
                    remoteResponseId = remoteResponseId,
                    sequenceNumber = sequenceNumber,
                    eventType = eventType,
                    payloadJson = payloadJson,
                    payloadSha256 = sha256,
                    receivedAt = receivedAt.coerceAtLeast(1L),
                )
            )
        }

        override suspend fun updateStatus(
            localExecutionId: String,
            status: ProviderExecutionStatus,
            lastErrorCode: String?,
            lastErrorMessage: String?,
            completedAt: Long?,
            updatedAt: Long,
        ) {
            statuses.add(status)
        }

        override suspend fun beginResume(
            localExecutionId: String,
            updatedAt: Long,
        ): ProviderExecutionEntity = error("Resume is not used by this cancellation test")
    }

    private class ResumableProvider(
        endpoint: String,
        private val persistence: OpenAIResponsesExecutionPersistence,
    ) : OpenAIProvider(
        apiEndpoint = endpoint,
        apiKeyProvider = SingleApiKeyProvider("local-test-key"),
        modelName = "gpt-5.6-sol",
        client =
            OkHttpClient.Builder()
                .retryOnConnectionFailure(false)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .build(),
        providerType = com.ai.assistance.operit.data.model.ApiProviderType.OPENAI_RESPONSES,
        endpointProtocol = com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_RESPONSES,
    ) {
        override val useResponsesApi: Boolean = true
        override val supportsResponsesStreamResumption: Boolean = true
        override val responseExecutionDispatcher = Dispatchers.Unconfined

        internal override fun createResponsesExecutionPersistence(
            context: Context,
        ): OpenAIResponsesExecutionPersistence = persistence

        override fun createRequestBody(
            context: Context,
            chatHistory: List<PromptTurn>,
            modelParameters: List<ModelParameter<*>>,
            enableThinking: Boolean,
            stream: Boolean,
            availableTools: List<ToolPrompt>?,
            preserveThinkInHistory: Boolean,
        ): RequestBody =
            "{\"model\":\"gpt-5.6-sol\",\"stream\":true}"
                .toRequestBody("application/json".toMediaType())
    }
}
