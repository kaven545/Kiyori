package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.MessageProviderStateEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionStatus
import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.kiyori.platform.util.stream.MessageFailureDiagnosticSource
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal data class OpenAIResponsesStreamEvent(
    val type: String,
    val sequenceNumber: Long,
    val remoteResponseId: String,
    val payloadJson: String,
)

internal class OpenAIResponsesExecutionState private constructor(
    val localExecutionId: String,
    val chatId: String,
    val messageTimestamp: Long,
    val variantIndex: Int,
    val provider: String,
    val modelName: String,
    val createdAt: Long,
    private val outputItems: MutableMap<Int, JSONObject>,
    initialRemoteResponseId: String?,
    initialLastAppliedSequence: Long,
    initialStatus: ProviderExecutionStatus,
    initialTerminalEventType: String?,
    initialUsageJson: String?,
    initialLastErrorCode: String?,
    initialLastErrorMessage: String?,
) {
    private val commitMutex = Mutex()
    var remoteResponseId: String? = initialRemoteResponseId
        private set
    var lastAppliedSequence: Long = initialLastAppliedSequence
        private set
    var status: ProviderExecutionStatus = initialStatus
        private set
    var terminalEventType: String? = initialTerminalEventType
        private set
    var usageJson: String? = initialUsageJson
        private set
    var lastErrorCode: String? = initialLastErrorCode
        private set
    var lastErrorMessage: String? = initialLastErrorMessage
        private set
    val isTerminal: Boolean
        get() =
            status == ProviderExecutionStatus.COMPLETED ||
                status == ProviderExecutionStatus.FAILED ||
                status == ProviderExecutionStatus.INCOMPLETE ||
                status == ProviderExecutionStatus.CANCELLED ||
                status == ProviderExecutionStatus.EXPIRED

    /**
     * 先在隔离候选投影上编译，再等待唯一 Room writer 成功。数据库失败/unknown/取消时，
     * 当前已提交游标和 output 保持原状；下一次必须读取该 writer 的实际提交事实。
     * 新事件被 writer 判为 Duplicate 时对齐已存事实但不再次发布正文/工具。
     */
    suspend fun commitEvent(
        payload: JSONObject,
        append: suspend (OpenAIResponsesStreamEvent, OpenAIResponsesExecutionState) -> ProviderEventAppendOutcome,
    ): Boolean = commitMutex.withLock {
        val event = parseEvent(payload)
        val previousSequence = lastAppliedSequence
        val candidate = OpenAIResponsesExecutionState(
            localExecutionId, chatId, messageTimestamp, variantIndex, provider, modelName, createdAt,
            // 未修改的 item 共享只读引用；写入路径对受影响 item 复制，避免每个 delta 深拷贝整组。
            outputItems.toMutableMap(),
            remoteResponseId, lastAppliedSequence, status, terminalEventType, usageJson, lastErrorCode, lastErrorMessage,
        )
        if (event.sequenceNumber > previousSequence) candidate.applyNewEvent(event, payload)
        val outcome = append(event, candidate)
        val committed = outcome.event
        val payloadSha256 = MessageDigest.getInstance("SHA-256").digest(event.payloadJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        require(committed.localExecutionId == localExecutionId && committed.remoteResponseId == event.remoteResponseId &&
            committed.sequenceNumber == event.sequenceNumber && committed.eventType == event.type &&
            committed.payloadJson == event.payloadJson && committed.payloadSha256 == payloadSha256) {
            "Responses writer returned a different committed event"
        }
        require(event.sequenceNumber > previousSequence || outcome is ProviderEventAppendOutcome.Duplicate) {
            "Responses writer appended an already committed sequence"
        }
        require(lastAppliedSequence == previousSequence) { "Responses projection changed while commit was pending" }
        if (event.sequenceNumber > previousSequence) {
            outputItems.clear()
            outputItems.putAll(candidate.outputItems)
            remoteResponseId = candidate.remoteResponseId
            lastAppliedSequence = candidate.lastAppliedSequence
            status = candidate.status
            terminalEventType = candidate.terminalEventType
            usageJson = candidate.usageJson
            lastErrorCode = candidate.lastErrorCode
            lastErrorMessage = candidate.lastErrorMessage
        }
        outcome is ProviderEventAppendOutcome.Appended
    }

    fun parseEvent(payload: JSONObject): OpenAIResponsesStreamEvent {
        val type = payload.optString("type", "").trim()
        if (type.isEmpty()) {
            throw OpenAIResponsesProtocolException("Responses stream event has no type")
        }
        if (!payload.has("sequence_number") || payload.isNull("sequence_number")) {
            throw OpenAIResponsesProtocolException(
                "Responses stream event $type has no sequence_number"
            )
        }
        // optLong 会截断小数并把超范围值饱和为 Long；游标不能接受这种伪造整数。
        val rawSequence = payload.opt("sequence_number")
        val sequenceNumber = if (rawSequence is Number) {
            try { rawSequence.toString().toBigDecimalOrNull()?.longValueExact() ?: Long.MIN_VALUE }
            catch (_: ArithmeticException) { Long.MIN_VALUE }
        } else Long.MIN_VALUE
        if (sequenceNumber < 0L) {
            throw OpenAIResponsesProtocolException(
                "Responses stream event $type has invalid sequence_number=$sequenceNumber"
            )
        }

        val responseObject = payload.optJSONObject("response")
        val eventResponseId =
            responseObject
                ?.optString("id", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: payload.optString("response_id", "").trim().takeIf { it.isNotEmpty() }
                ?: remoteResponseId
                ?: throw OpenAIResponsesProtocolException(
                    "Responses stream event $type arrived before a response ID was established"
                )

        if (remoteResponseId != null && remoteResponseId != eventResponseId) {
            throw OpenAIResponsesProtocolException(
                "Responses stream switched from $remoteResponseId to $eventResponseId"
            )
        }

        return OpenAIResponsesStreamEvent(
            type = type,
            sequenceNumber = sequenceNumber,
            remoteResponseId = eventResponseId,
            payloadJson = payload.toString(),
        )
    }

    fun applyNewEvent(
        event: OpenAIResponsesStreamEvent,
        payload: JSONObject,
    ) {
        val expectedSequence =
            ProviderExecutionEntity.expectedNextSequence(lastAppliedSequence)
        if (!ProviderExecutionEntity.acceptsNextSequence(lastAppliedSequence, event.sequenceNumber)) {
            throw OpenAIResponsesProtocolException(
                "Responses event sequence gap: expected $expectedSequence, " +
                    "received ${event.sequenceNumber}"
            )
        }
        if (remoteResponseId != null && remoteResponseId != event.remoteResponseId) {
            throw OpenAIResponsesProtocolException(
                "Responses stream switched from $remoteResponseId to ${event.remoteResponseId}"
            )
        }

        remoteResponseId = event.remoteResponseId
        applyOutputState(event.type, payload)
        applyLifecycle(event.type, payload)
        lastAppliedSequence = event.sequenceNumber
    }

    fun toMessageProviderState(updatedAt: Long): MessageProviderStateEntity =
        MessageProviderStateEntity(
            chatId = chatId,
            messageTimestamp = messageTimestamp,
            variantIndex = variantIndex,
            latestExecutionId = localExecutionId,
            provider = provider,
            modelName = modelName,
            remoteResponseId = remoteResponseId,
            status = status.name,
            lastAppliedSequence = lastAppliedSequence,
            terminalEventType = terminalEventType,
            outputItemsJson = outputItemsJson(),
            functionCallOutputsJson = "[]",
            usageJson = usageJson,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private fun applyOutputState(
        eventType: String,
        payload: JSONObject,
    ) {
        val responseObject = payload.optJSONObject("response")
        val responseOutput = responseObject?.optJSONArray("output")
        if (responseOutput != null) {
            replaceOutputItems(responseOutput)
        }

        when (eventType) {
            "response.output_item.added",
            "response.output_item.done",
            -> {
                val outputIndex = payload.optInt("output_index", -1)
                val item = payload.optJSONObject("item")
                if (outputIndex >= 0 && item != null) {
                    outputItems[outputIndex] = JSONObject(item.toString())
                }
            }

            "response.function_call_arguments.delta" -> {
                val outputIndex = payload.optInt("output_index", -1)
                if (outputIndex < 0) {
                    return
                }
                val item = outputItems[outputIndex]?.let { JSONObject(it.toString()) } ?: JSONObject().apply {
                    put("type", "function_call")
                    payload.optString("item_id", "").takeIf { it.isNotBlank() }?.let {
                        put("id", it)
                    }
                    payload.optString("call_id", "").takeIf { it.isNotBlank() }?.let {
                        put("call_id", it)
                    }
                    payload.optString("name", "").takeIf { it.isNotBlank() }?.let {
                        put("name", it)
                    }
                    put("arguments", "")
                }
                val existingArguments = item.optString("arguments", "")
                val delta = payload.optString("delta", "")
                if (delta.isNotEmpty()) {
                    item.put("arguments", mergeArguments(existingArguments, delta))
                }
                outputItems[outputIndex] = item
            }

            "response.function_call_arguments.done" -> {
                val outputIndex = payload.optInt("output_index", -1)
                if (outputIndex < 0) {
                    return
                }
                val arguments = payload.optString("arguments", "")
                if (arguments.isNotEmpty()) {
                    val item = outputItems[outputIndex]?.let { JSONObject(it.toString()) } ?: JSONObject().apply {
                        put("type", "function_call")
                    }
                    item.put("arguments", arguments)
                    payload.optString("call_id", "").takeIf { it.isNotBlank() }?.let {
                        item.put("call_id", it)
                    }
                    payload.optString("name", "").takeIf { it.isNotBlank() }?.let {
                        item.put("name", it)
                    }
                    outputItems[outputIndex] = item
                }
            }
        }
    }

    private fun applyLifecycle(
        eventType: String,
        payload: JSONObject,
    ) {
        val responseObject = payload.optJSONObject("response")
        usageJson = responseObject?.optJSONObject("usage")?.toString() ?: usageJson

        when (eventType) {
            "response.created" -> {
                status =
                    when (responseObject?.optString("status", "")?.trim()) {
                        "queued" -> ProviderExecutionStatus.QUEUED
                        else -> ProviderExecutionStatus.IN_PROGRESS
                    }
            }

            "response.queued" -> status = ProviderExecutionStatus.QUEUED
            "response.in_progress" -> status = ProviderExecutionStatus.IN_PROGRESS
            "response.completed" -> {
                status = ProviderExecutionStatus.COMPLETED
                terminalEventType = eventType
            }

            "response.failed",
            "response.error",
            "error",
            -> {
                status = ProviderExecutionStatus.FAILED
                terminalEventType = eventType
                captureError(payload)
            }

            "response.incomplete" -> {
                status = ProviderExecutionStatus.INCOMPLETE
                terminalEventType = eventType
                captureError(payload)
            }

            "response.cancelled" -> {
                status = ProviderExecutionStatus.CANCELLED
                terminalEventType = eventType
                captureError(payload)
            }
        }
    }

    private fun captureError(payload: JSONObject) {
        val responseObject = payload.optJSONObject("response")
        val error =
            payload.optJSONObject("error")
                ?: responseObject?.optJSONObject("error")
                ?: responseObject?.optJSONObject("incomplete_details")
        lastErrorCode =
            error?.opt("code")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: responseObject?.optString("status", "")?.trim()?.takeIf { it.isNotEmpty() }
        lastErrorMessage =
            error?.optString("message", "")?.trim()?.takeIf { it.isNotEmpty() }
                ?: error?.optString("reason", "")?.trim()?.takeIf { it.isNotEmpty() }
                ?: responseObject?.optString("status", "")?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun replaceOutputItems(output: JSONArray) {
        outputItems.clear()
        for (index in 0 until output.length()) {
            val item = output.optJSONObject(index) ?: continue
            outputItems[index] = JSONObject(item.toString())
        }
    }

    private fun outputItemsJson(): String {
        val output = JSONArray()
        outputItems.toSortedMap().values.forEach { item ->
            output.put(JSONObject(item.toString()))
        }
        return output.toString()
    }

    private fun mergeArguments(existing: String, incoming: String): String {
        // sequence 已在 applyNewEvent 验证；delta 是追加片段，重复文本也可能是合法参数。
        // 以前缀猜测快照会让 Room 恢复内容偏离实时工具解析器，导致中断后参数丢失。
        return existing + incoming
    }

    companion object {
        fun create(
            requestContext: ProviderRequestContext,
            provider: String,
            modelName: String,
            createdAt: Long,
        ): OpenAIResponsesExecutionState =
            OpenAIResponsesExecutionState(
                localExecutionId = requestContext.localExecutionId,
                chatId = requestContext.chatId,
                messageTimestamp = requestContext.messageTimestamp,
                variantIndex = requestContext.variantIndex,
                provider = provider,
                modelName = modelName,
                createdAt = createdAt,
                outputItems = mutableMapOf(),
                initialRemoteResponseId = null,
                initialLastAppliedSequence = ProviderExecutionEntity.NO_APPLIED_SEQUENCE,
                initialStatus = ProviderExecutionStatus.SUBMITTING,
                initialTerminalEventType = null,
                initialUsageJson = null,
                initialLastErrorCode = null,
                initialLastErrorMessage = null,
            )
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
