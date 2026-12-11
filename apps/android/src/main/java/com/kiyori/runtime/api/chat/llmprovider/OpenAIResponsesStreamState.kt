package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.MessageProviderStateEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEventEntity
import com.ai.assistance.operit.data.model.ProviderExecutionStatus
import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.kiyori.platform.ai.KiyoriCommittedResponsesStream
import com.kiyori.platform.util.stream.MessageFailureDiagnosticSource
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class OpenAIResponsesStreamEvent(
    val type: String,
    val sequenceNumber: Long,
    val remoteResponseId: String,
    val payloadJson: String,
)

internal data class OpenAIResponsesCommittedEvent(val appended: Boolean, val projection: JSONObject)

/** Rust 持有投影规则与候选生命周期；本类只绑定宿主身份、只读 DTO 和原 Room writer。 */
internal class OpenAIResponsesExecutionState private constructor(
    val localExecutionId: String,
    val chatId: String,
    val messageTimestamp: Long,
    val variantIndex: Int,
    val provider: String,
    val modelName: String,
    val createdAt: Long,
    private val stream: KiyoriCommittedResponsesStream?,
    private var snapshot: JSONObject,
) : AutoCloseable {
    private val commitMutex = Mutex()
    val remoteResponseId: String? get() = optionalText("remoteResponseId")
    val lastAppliedSequence: Long get() = snapshot.getLong("lastAppliedSequence")
    val status: ProviderExecutionStatus get() = ProviderExecutionStatus.valueOf(snapshot.getString("status"))
    val terminalEventType: String? get() = optionalText("terminalEventType")
    val usageJson: String? get() = if (snapshot.isNull("usage")) null else snapshot.getJSONObject("usage").toString()
    val lastErrorCode: String? get() = optionalText("lastErrorCode")
    val lastErrorMessage: String? get() = optionalText("lastErrorMessage")
    val isTerminal: Boolean get() = snapshot.getBoolean("isTerminal")

    private fun optionalText(key: String): String? = if (snapshot.isNull(key)) null else snapshot.getString(key)

    suspend fun commitEvent(
        payload: JSONObject,
        append: suspend (OpenAIResponsesStreamEvent, OpenAIResponsesExecutionState) -> ProviderEventAppendOutcome,
    ): Boolean = commitProjectedEvent(payload, append).appended

    suspend fun commitProjectedEvent(
        payload: JSONObject,
        append: suspend (OpenAIResponsesStreamEvent, OpenAIResponsesExecutionState) -> ProviderEventAppendOutcome,
    ): OpenAIResponsesCommittedEvent = commitRawEvent(payload.toString(), append)

    /** 传入 SSE 拼接后的 data 原文；写失败、取消或结果未知时只能从唯一 writer 的账本重建。 */
    suspend fun commitRawEvent(
        raw: String,
        append: suspend (OpenAIResponsesStreamEvent, OpenAIResponsesExecutionState) -> ProviderEventAppendOutcome,
    ): OpenAIResponsesCommittedEvent = commitMutex.withLock {
        val stream = checkNotNull(stream) { "A pending message snapshot cannot own a provider stream" }
        try {
            val prepared = try { stream.prepare(raw) } catch (error: IllegalStateException) {
                throw OpenAIResponsesProtocolException(error.message ?: "RESPONSES_INVALID_EVENT")
            }
            val event = OpenAIResponsesStreamEvent(
                prepared.getString("eventType"), prepared.getLong("sequenceNumber"),
                prepared.getString("responseId"), raw,
            )
            val candidate = OpenAIResponsesExecutionState(
                localExecutionId, chatId, messageTimestamp, variantIndex, provider, modelName, createdAt,
                null, prepared.getJSONObject("messageState"),
            )
            val outcome = append(event, candidate)
            val committed = outcome.event
            require(committed.localExecutionId == localExecutionId && committed.remoteResponseId == event.remoteResponseId &&
                committed.sequenceNumber == event.sequenceNumber && committed.eventType == event.type &&
                committed.payloadJson == raw && committed.payloadSha256 == prepared.getString("payloadSha256")) {
                "Responses writer returned a different committed event"
            }
            // 确认只取 writer 返回的原始事实；待写快照与 prepare 身份不能冒充提交回执。
            val projection = stream.confirm(receipt(committed).put("duplicate", outcome is ProviderEventAppendOutcome.Duplicate))
            snapshot = candidate.snapshot
            OpenAIResponsesCommittedEvent(outcome is ProviderEventAppendOutcome.Appended, projection)
        } catch (failure: Throwable) {
            stream.close()
            throw failure
        }
    }

    fun finishCommittedStream() = checkNotNull(stream).finish()
    override fun close() { stream?.close() }

    fun toMessageProviderState(updatedAt: Long): MessageProviderStateEntity = MessageProviderStateEntity(
        chatId = chatId, messageTimestamp = messageTimestamp, variantIndex = variantIndex,
        latestExecutionId = localExecutionId, provider = provider, modelName = modelName,
        remoteResponseId = remoteResponseId, status = status.name, lastAppliedSequence = lastAppliedSequence,
        terminalEventType = terminalEventType, outputItemsJson = snapshot.getJSONArray("outputItems").toString(),
        functionCallOutputsJson = "[]", usageJson = usageJson, createdAt = createdAt, updatedAt = updatedAt,
    )

    companion object {
        // 与 CommittedResponsesStream.prepare 的单条原文预算一致，不限制其他端点。
        const val MAX_EVENT_BYTES = 4 * 1024 * 1024

        private fun receipt(event: ProviderExecutionEventEntity): JSONObject = JSONObject()
            .put("localExecutionId", event.localExecutionId).put("responseId", event.remoteResponseId)
            .put("sequenceNumber", event.sequenceNumber).put("eventType", event.eventType)
            .put("payloadSha256", event.payloadSha256)

        fun create(requestContext: ProviderRequestContext, provider: String, modelName: String, createdAt: Long): OpenAIResponsesExecutionState {
            val stream = KiyoriCommittedResponsesStream(requestContext.localExecutionId)
            return try {
                OpenAIResponsesExecutionState(requestContext.localExecutionId, requestContext.chatId,
                    requestContext.messageTimestamp, requestContext.variantIndex, provider, modelName, createdAt,
                    stream, stream.snapshot())
            } catch (failure: Throwable) { stream.close(); throw failure }
        }

        /** 原事件及回执均取自 Room；重放只重建投影，不发送请求、发布旧正文或重新执行工具。 */
        fun restore(execution: ProviderExecutionEntity, events: List<ProviderExecutionEventEntity>): OpenAIResponsesExecutionState {
            require(execution.remoteResponseId != null && execution.lastAppliedSequence >= 0) {
                "Responses recovery requires an established response and committed cursor"
            }
            val state = create(ProviderRequestContext(execution.localExecutionId, execution.chatId,
                execution.messageTimestamp, execution.variantIndex, execution.hopOrdinal),
                execution.provider, execution.modelName, execution.createdAt)
            return try {
                val stream = checkNotNull(state.stream)
                for (event in events) {
                    stream.replayEvent(event.payloadJson, receipt(event))
                }
                state.snapshot = stream.snapshot()
                require(state.remoteResponseId == execution.remoteResponseId && state.lastAppliedSequence == execution.lastAppliedSequence) {
                    "Responses recovered ledger does not match the execution cursor"
                }
                state
            } catch (failure: Throwable) { state.close(); throw failure }
        }
    }
}

internal class OpenAIResponsesProtocolException(message: String) :
    IllegalStateException(message)

internal class OpenAIResponsesMissingTerminalException(message: String) : IOException(message)

/** 服务端已明确返回失败终态，与未收到终态的断流分开，不能改写为提交未知。 */
internal class OpenAIResponsesTerminalException(
    val eventType: String,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

internal class OpenAIResponsesTransportInterruptedException(
    val responseId: String,
    val lastAppliedSequence: Long,
    cause: IOException,
) : IOException(
    "Responses stream interrupted for $responseId after sequence $lastAppliedSequence",
    cause,
)

internal class OpenAIResponsesSubmissionUnknownException(
    val localExecutionId: String?,
    cause: IOException,
    val transportDiagnostics: LlmTransportDiagnostics? = null,
    val responseId: String? = null,
) : IOException(
    buildSubmissionUnknownMessage(
        localExecutionId = localExecutionId,
        cause = cause,
        transportDiagnostics = transportDiagnostics,
        responseId = responseId,
    ),
    cause,
), MessageFailureDiagnosticSource {
    // 仅用于解释已观察到的状态，不赋予兼容端点 GET 续接或重新 POST 的能力。
    val responseStarted: Boolean
        get() = responseId != null || (transportDiagnostics?.responseBodyStarted == true &&
            transportDiagnostics.responseStatusCode in 200..299)

    override val messageFailureExecutionId: String?
        get() = localExecutionId

    override val messageFailureDiagnosticCode: String
        get() =
            transportDiagnostics?.diagnosticCode
                ?: "OPENAI_RESPONSES_SUBMISSION_UNKNOWN"

    override val messageFailurePhase: String
        get() =
            transportDiagnostics?.stage?.name
                ?: "SUBMISSION_UNKNOWN"
}

private fun buildSubmissionUnknownMessage(
    localExecutionId: String?,
    cause: IOException,
    transportDiagnostics: LlmTransportDiagnostics?,
    responseId: String?,
): String {
    val executionText =
        localExecutionId
            ?.takeIf { it.isNotBlank() }
            ?.let { " for local execution $it" }
            .orEmpty()
    val diagnosticText =
        transportDiagnostics
            ?.let { " [${it.diagnosticCode}, stage=${it.stage.name}]" }
            .orEmpty()
    val stateText = if (responseId != null) {
        "Responses stream interrupted before completion for response ${LlmLogPrivacy.sanitizeDiagnostic(responseId, 192)}"
    } else {
        "Responses submission state is unknown"
    }
    return "$stateText$executionText$diagnosticText: " +
        (cause.message?.take(512) ?: "transport failure")
}

internal class OpenAIResponsesEventProcessingException(
    message: String,
    cause: Throwable,
) : IOException(message, cause)
