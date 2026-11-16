package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.platform.util.stream.MessageFailureDiagnosticSource
import java.io.IOException

/**
 * Carries the real Chat Completions hop identity through the message failure boundary.
 *
 * Chat Completions has no response-id resume contract. Once the request body may have left the
 * process, the original IOException must remain the cause and the message layer must not create a
 * second POST. The wrapper only adds bounded local diagnostics so audit projection can associate
 * the failure with the last tool follow-up instead of the first hop of the turn.
 */
internal class OpenAIChatTransportFailure(
    val localExecutionId: String?,
    val transportDiagnostics: LlmTransportDiagnostics?,
    cause: IOException,
) : IOException(
    cause.message ?: "OpenAI Chat transport failed",
    cause,
), MessageFailureDiagnosticSource {
    // 以实际提交边界分类；响应头 EOF 不能被提示成输出长度不足或可安全重试。
    val userFailureKind: ChatTransportFailureKind
        get() = when {
            transportDiagnostics?.responseHeadersReceived == true ||
                transportDiagnostics?.responseBodyStarted == true -> ChatTransportFailureKind.RESPONSE_INTERRUPTED
            transportDiagnostics?.requestBodyStarted == true ||
                (transportDiagnostics?.requestBodyBytes ?: -1L) >= 0L -> ChatTransportFailureKind.SUBMISSION_UNKNOWN
            else -> ChatTransportFailureKind.CONNECTION_FAILED
        }

    override val messageFailureExecutionId: String?
        get() = localExecutionId

    override val messageFailureDiagnosticCode: String
        get() = transportDiagnostics?.diagnosticCode ?: "OPENAI_CHAT_TRANSPORT_FAILURE"

    override val messageFailurePhase: String
        get() = transportDiagnostics?.stage?.name ?: "TRANSPORT"
}

internal enum class ChatTransportFailureKind {
    CONNECTION_FAILED,
    SUBMISSION_UNKNOWN,
    RESPONSE_INTERRUPTED,
}
