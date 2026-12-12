package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import org.json.JSONObject
import com.kiyori.platform.ai.KiyoriResponsesCore

/** JNI 使用已有 JSON string ABI；全部状态/决定在此收窄，JSON 不直接进入权限或 handler。 */
internal object KiyoriToolInvocationCoordinator {
    enum class Decision(val wire: String) {
        AWAIT_AUTHORIZATION("await_authorization"), AUTHORIZED("authorized"), EXECUTE("execute"),
        ALREADY_RUNNING("already_running"), CANCELLING("cancelling"), REUSE("reuse"),
        FAILED("failed"), DENIED("denied"), CANCELLED("cancelled"), UNKNOWN("unknown"),
    }

    enum class Action(val wire: String) {
        INSPECT("inspect"),
        APPROVE("approve"), DENY("deny"), CLAIM("claim"), REQUEST_CANCEL("request_cancel"),
        CONFIRM_CANCELLED("confirm_cancelled"), COMPLETE("complete"), FAIL("fail"),
        UNKNOWN("unknown"), RECOVER("recover"), RENEW_AUTHORIZATION("renew_authorization"),
    }

    data class Receipt(val invocation: ToolInvocationLedgerEntity, val decision: Decision)

    fun register(incoming: ToolInvocationLedgerEntity, existing: ToolInvocationLedgerEntity?): Receipt {
        val input = JSONObject().put("action", "register").put("request", request(incoming))
        if (existing != null) input.put("snapshot", snapshot(existing))
        return decode(KiyoriResponsesCore.coordinateToolInvocation(input.toString()), existing ?: incoming)
    }

    fun transition(current: ToolInvocationLedgerEntity, callback: ToolInvocationLedgerEntity,
        action: Action, now: Long, payload: String? = null): Receipt {
        // 回调必须来自登记后返回的规范化行。operationId 不包含工具名和参数；
        // 状态、时间与结果则可能因并发领取或恢复而变化，交由原状态机判定。
        require(
            current.provider == callback.provider && current.remoteResponseId == callback.remoteResponseId &&
                current.callId == callback.callId && current.localExecutionId == callback.localExecutionId &&
                current.toolName == callback.toolName && current.argumentsSha256 == callback.argumentsSha256 &&
                current.argumentsJson == callback.argumentsJson
        ) { "TOOL_INVOCATION_IDENTITY_CONFLICT" }
        val input = JSONObject().put("action", action.wire).put("snapshot", snapshot(current))
            .put("operationId", callback.operationId).put("resourceIdentity", callback.resourceIdentity)
            .put("generation", callback.authorizationGeneration).put("attempt", callback.executionAttempt)
            .put("payload", payload ?: JSONObject.NULL)
        val result = decode(KiyoriResponsesCore.coordinateToolInvocation(input.toString()), current)
        if (result.invocation == current) return result
        val row = result.invocation
        // 设备墙钟可在授权、执行和回执之间回拨。账本按同一行的已提交时间保持因果顺序。
        val transitionAt = maxOf(now, current.updatedAt, current.startedAt ?: current.createdAt)
        val enteredTerminal = row.status != current.status && when (result.decision) {
            Decision.REUSE, Decision.FAILED, Decision.DENIED, Decision.CANCELLED -> true
            else -> false
        }
        return result.copy(invocation = row.copy(
            updatedAt = transitionAt,
            startedAt = if (result.decision == Decision.EXECUTE) transitionAt else current.startedAt,
            completedAt = if (enteredTerminal) transitionAt else current.completedAt,
        ))
    }

    private fun request(row: ToolInvocationLedgerEntity): JSONObject = JSONObject()
        .put("provider", row.provider).put("responseId", row.remoteResponseId).put("callId", row.callId)
        .put("localExecutionId", row.localExecutionId).put("toolName", row.toolName)
        .put("argumentsJson", row.argumentsJson).put("resourceIdentity", row.resourceIdentity)
        .put("generation", row.authorizationGeneration)

    private fun snapshot(row: ToolInvocationLedgerEntity): JSONObject = request(row)
        .put("operationId", row.operationId).put("argumentsSha256", row.argumentsSha256)
        .put("status", row.status).put("attempt", row.executionAttempt)
        .put("resultJson", row.resultJson ?: JSONObject.NULL).put("error", row.errorMessage ?: JSONObject.NULL)

    private fun decode(source: String, original: ToolInvocationLedgerEntity): Receipt {
        val value = JSONObject(source)
        require(value.getString("provider") == original.provider && value.getString("responseId") == original.remoteResponseId &&
            value.getString("callId") == original.callId && value.getString("localExecutionId") == original.localExecutionId &&
            value.getString("toolName") == original.toolName) { "TOOL_INVOCATION_IDENTITY_CONFLICT" }
        val decision = Decision.entries.singleOrNull { it.wire == value.getString("decision") }
            ?: error("TOOL_INVOCATION_INVALID_DECISION")
        return Receipt(original.copy(
            argumentsJson = value.getString("argumentsJson"), argumentsSha256 = value.getString("argumentsSha256"),
            operationId = value.getString("operationId"), resourceIdentity = value.getString("resourceIdentity"),
            authorizationGeneration = value.getString("generation"), executionAttempt = value.getLong("attempt"),
            status = value.getString("status"),
            resultJson = if (value.isNull("resultJson")) null else value.getString("resultJson"),
            errorMessage = if (value.isNull("error")) null else value.getString("error"),
        ), decision)
    }
}
