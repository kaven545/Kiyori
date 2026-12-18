package com.kiyori.integration.externalchat

import android.content.Context
import com.ai.assistance.operit.core.tools.ChatListResultData
import com.ai.assistance.operit.core.tools.MessageSendResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.integrations.externalchat.ExternalChatRequest
import com.ai.assistance.operit.integrations.externalchat.ExternalChatResult
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatTrace
import com.kiyori.runtime.tools.builtin.standard.MessageSendStreamSession
import com.kiyori.runtime.tools.builtin.standard.MessageSendStreamStartResult
import com.kiyori.runtime.tools.builtin.standard.StandardChatManagerTool
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class ExternalChatStreamingSession(
    val requestId: String,
    val message: String,
    val chatId: String,
    val responseStreamSession: MessageSendStreamSession,
    private val cleanupAction: () -> Unit
) {
    private val cleanedUp = AtomicBoolean(false)

    fun cleanup() {
        if (cleanedUp.compareAndSet(false, true)) {
            cleanupAction()
        }
    }
}

sealed class ExternalChatStreamingStartResult {
    data class Started(val session: ExternalChatStreamingSession) : ExternalChatStreamingStartResult()

    data class Failed(val result: ExternalChatResult) : ExternalChatStreamingStartResult()
}

class ExternalChatRequestExecutor(context: Context) {

    private val appContext = context.applicationContext

    suspend fun execute(request: ExternalChatRequest): ExternalChatResult {
        return try {
            when (val preparation = prepareRequest(request)) {
                is PreparationResult.Failed -> preparation.result
                is PreparationResult.Ready -> {
                    try {
                        val sendResult = preparation.chatTool.sendMessageToAI(preparation.sendTool)
                        toExternalChatResult(
                            requestId = preparation.requestId,
                            sendResult = sendResult,
                            returnToolStatus = preparation.returnToolStatus
                        )
                    } finally {
                        preparation.cleanup()
                    }
                }
            }
        } catch (e: CancellationException) {
            // EXT-07：严格向上传播协程取消，不吞成普通错误。
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to execute external chat request", e)
            ExternalChatResult(
                requestId = request.requestId?.trim()?.takeIf { it.isNotBlank() },
                success = false,
                error = e.message ?: "Unknown error"
            )
        }
    }

    suspend fun startStreaming(request: ExternalChatRequest): ExternalChatStreamingStartResult {
        return try {
            when (val preparation = prepareRequest(request)) {
                is PreparationResult.Failed -> ExternalChatStreamingStartResult.Failed(preparation.result)
                is PreparationResult.Ready -> {
                    var ownershipTransferred = false
                    try {
                        when (val startResult = preparation.chatTool.startMessageToAIStream(preparation.sendTool)) {
                            is MessageSendStreamStartResult.Failed -> {
                                ExternalChatStreamingStartResult.Failed(
                                    toExternalChatResult(
                                        requestId = preparation.requestId,
                                        sendResult = startResult.result,
                                        returnToolStatus = preparation.returnToolStatus
                                    )
                                )
                            }

                            is MessageSendStreamStartResult.AcceptedOnly -> {
                                ExternalChatStreamingStartResult.Failed(
                                    ExternalChatResult(
                                        requestId = preparation.requestId,
                                        success = false,
                                        chatId = startResult.chatId,
                                        error = "Streaming requires wait_for_response=true"
                                    )
                                )
                            }

                            is MessageSendStreamStartResult.Started -> {
                                ownershipTransferred = true
                                ExternalChatStreamingStartResult.Started(
                                    ExternalChatStreamingSession(
                                        requestId = preparation.resolvedRequestId,
                                        message = preparation.message,
                                        chatId = startResult.session.chatId,
                                        responseStreamSession = startResult.session,
                                        cleanupAction = {
                                            preparation.cleanup()
                                        }
                                    )
                                )
                            }
                        }
                    } finally {
                        if (!ownershipTransferred) {
                            preparation.cleanup()
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to start external chat streaming request", e)
            ExternalChatStreamingStartResult.Failed(
                ExternalChatResult(
                    requestId = request.requestId?.trim()?.takeIf { it.isNotBlank() },
                    success = false,
                    error = e.message ?: "Unknown error"
                )
            )
        }
    }

    private suspend fun prepareRequest(request: ExternalChatRequest): PreparationResult {
        val requestId = request.requestId?.trim()?.takeIf { it.isNotBlank() }
        val resolvedRequestId = requestId ?: UUID.randomUUID().toString()
        val message = request.message?.trim()
        if (message.isNullOrBlank()) {
            return PreparationResult.Failed(
                ExternalChatResult(
                    requestId = requestId,
                    success = false,
                    error = "Missing extra: message"
                )
            )
        }

        val chatTool = StandardChatManagerTool(appContext)
        // EXT-06 / EXT-07：在获取任何服务资源前建立幂等清理句柄，保证准备期任一失败或取消都会对称解绑并按 stopAfter 清理。
        var floatingServiceStarted = false
        val cleanedUp = AtomicBoolean(false)
        val cleanupAction: () -> Unit = {
            if (cleanedUp.compareAndSet(false, true)) {
                runCatching { chatTool.unbindService() }
                    .onFailure { AppLogger.w(TAG, "Failed to unbind chatTool during cleanup: ${it.message}") }
                if (request.stopAfter && floatingServiceStarted) {
                    runCatching {
                        runBlocking {
                            val stopRes = chatTool.stopChatService(AITool(name = "stop_chat_service"))
                            if (!stopRes.success) {
                                AppLogger.w(TAG, "stopChatService failed during cleanup: ${stopRes.error}")
                            }
                        }
                    }.onFailure {
                        AppLogger.w(TAG, "stopChatService threw during cleanup: ${it.message}")
                    }
                }
            }
        }

        AppLogger.d(
            TAG,
            "prepareRequest resolved=${requestId != null} ${ChatTrace.describe(message)}"
        )

        var readyReturned = false
        try {
            // EXT-02 / EXT-07：先在不启动浮窗的前提下完成无服务依赖的目标检查与冻结。
            var resolvedTargetChatId: String? = request.chatId?.trim()?.takeIf { it.isNotBlank() }
            if (!request.createNewChat && resolvedTargetChatId == null && !request.createIfNone) {
                val listResult = chatTool.listChats(AITool(name = "list_chats"))
                val currentChatId = (listResult.result as? ChatListResultData)?.currentChatId
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                if (currentChatId == null) {
                    return PreparationResult.Failed(
                        ExternalChatResult(
                            requestId = requestId,
                            success = false,
                            error = "No current chat and create_if_none=false"
                        )
                    )
                }
                // EXT-02：将检查到的 currentChatId 立即冻结为本次请求的显式 chat_id，禁止后续发送二次漂移或自动新建。
                resolvedTargetChatId = currentChatId
            }

            if (request.showFloating) {
                val params = mutableListOf<ToolParameter>()
                request.initialMode?.trim()?.takeIf { it.isNotBlank() }?.let {
                    params += ToolParameter(name = "initial_mode", value = it)
                }
                if (request.autoExitAfterMs > 0) {
                    params += ToolParameter(name = "timeout_ms", value = request.autoExitAfterMs.toString())
                }
                val startResult = chatTool.startChatService(
                    AITool(
                        name = "start_chat_service",
                        parameters = params
                    )
                )
                if (!startResult.success) {
                    return PreparationResult.Failed(
                        ExternalChatResult(
                            requestId = requestId,
                            success = false,
                            error = startResult.error?.takeIf { it.isNotBlank() }
                                ?: "Failed to start chat service"
                        )
                    )
                }
                floatingServiceStarted = true
            }

            if (request.createNewChat) {
                val params = mutableListOf<ToolParameter>()
                request.group?.trim()?.takeIf { it.isNotBlank() }?.let {
                    params += ToolParameter(name = "group", value = it)
                }
                val createResult = chatTool.createNewChat(
                    AITool(
                        name = "create_new_chat",
                        parameters = params
                    )
                )
                val createdId = (createResult.result as? com.ai.assistance.operit.core.tools.ChatCreationResultData)
                    ?.chatId
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                if (!createResult.success || createdId == null) {
                    return PreparationResult.Failed(
                        ExternalChatResult(
                            requestId = requestId,
                            success = false,
                            error = createResult.error?.takeIf { it.isNotBlank() }
                                ?: "Failed to create new chat"
                        )
                    )
                }
                resolvedTargetChatId = createdId
            }

            val sendParams = mutableListOf(
                ToolParameter(name = "message", value = message)
            )
            resolvedTargetChatId?.let {
                sendParams += ToolParameter(name = "chat_id", value = it)
            }
            if (request.timeoutMs > 0) {
                sendParams += ToolParameter(name = "timeout_ms", value = request.timeoutMs.toString())
            }

            readyReturned = true
            return PreparationResult.Ready(
                requestId = requestId,
                resolvedRequestId = resolvedRequestId,
                message = message,
                returnToolStatus = request.returnToolStatus,
                chatTool = chatTool,
                sendTool = AITool(
                    name = "send_message_to_ai",
                    parameters = sendParams
                ),
                cleanupAction = cleanupAction
            )
        } finally {
            if (!readyReturned) {
                cleanupAction()
            }
        }
    }

    private suspend fun toExternalChatResult(
        requestId: String?,
        sendResult: ToolResult,
        returnToolStatus: Boolean
    ): ExternalChatResult {
        val resultData = sendResult.result as? MessageSendResultData
        return ExternalChatResult(
            requestId = requestId,
            success = sendResult.success,
            chatId = resultData?.chatId?.takeIf { it.isNotBlank() },
            aiResponse = ExternalChatResponseSanitizer.sanitize(resultData?.aiResponse, returnToolStatus),
            error = sendResult.error?.takeIf { it.isNotBlank() }
        )
    }

    private sealed class PreparationResult {
        data class Ready(
            val requestId: String?,
            val resolvedRequestId: String,
            val message: String,
            val returnToolStatus: Boolean,
            val chatTool: StandardChatManagerTool,
            val sendTool: AITool,
            val cleanupAction: () -> Unit
        ) : PreparationResult() {
            fun cleanup() {
                cleanupAction()
            }
        }

        data class Failed(val result: ExternalChatResult) : PreparationResult()
    }

    companion object {
        private const val TAG = "ExternalChatExecutor"
    }
}
