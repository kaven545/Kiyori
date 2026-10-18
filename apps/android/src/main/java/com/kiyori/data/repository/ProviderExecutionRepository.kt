package com.kiyori.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Action
import java.util.UUID
import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.ai.assistance.operit.data.dao.ToolInvocationRegistration
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.MessageProviderStateEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import com.ai.assistance.operit.data.model.ProviderExecutionEventEntity
import com.ai.assistance.operit.data.model.ProviderExecutionStatus
import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import com.ai.assistance.operit.data.model.ToolInvocationStatus
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditPayloadInput
import com.kiyori.data.audit.ConversationAuditRepository
import java.security.MessageDigest
import org.json.JSONObject

/**
 * provider execution、事件游标、消息私有状态和工具账本的唯一写入入口。
 *
 * 该仓储不持有进程内游标；每次判断都读取 Room，进程重建后仍能继续同一远端 response。
 */
class ProviderExecutionRepository private constructor(
    private val database: AppDatabase,
    private val conversationAuditRepository: ConversationAuditRepository,
) {
    private val executionDao = database.providerExecutionDao()
    private val messageStateDao = database.messageProviderStateDao()
    private val toolLedgerDao = database.toolInvocationLedgerDao()

    suspend fun createExecution(
        execution: ProviderExecutionEntity,
        initialMessageState: MessageProviderStateEntity,
    ) {
        require(initialMessageState.latestExecutionId == execution.localExecutionId) {
            "Initial message state must reference ${execution.localExecutionId}"
        }
        require(initialMessageState.chatId == execution.chatId) {
            "Initial message state chatId must match the execution"
        }
        require(initialMessageState.messageTimestamp == execution.messageTimestamp) {
            "Initial message state messageTimestamp must match the execution"
        }
        require(initialMessageState.variantIndex == execution.variantIndex) {
            "Initial message state variantIndex must match the execution"
        }
        require(initialMessageState.provider == execution.provider) {
            "Initial message state provider must match the execution"
        }
        require(initialMessageState.modelName == execution.modelName) {
            "Initial message state modelName must match the execution"
        }
        require(initialMessageState.remoteResponseId == null) {
            "A newly compiled execution cannot already own a remote response"
        }
        require(
            initialMessageState.lastAppliedSequence ==
                ProviderExecutionEntity.NO_APPLIED_SEQUENCE
        ) {
            "A newly compiled execution cannot have an applied provider event"
        }

        conversationAuditRepository.mutateAndAppendEvent(
            ConversationAuditEventRequest(
                chatId = execution.chatId,
                category = "PROVIDER",
                eventType = "PROVIDER_EXECUTION_CREATED",
                actor = "KIYORI",
                summary = "已创建可恢复的 Provider execution",
                messageTimestamp = execution.messageTimestamp,
                variantIndex = execution.variantIndex,
                localExecutionId = execution.localExecutionId,
                completeness =
                    com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.IN_PROGRESS,
                payloads =
                    listOf(
                        ConversationAuditPayloadInput.text(
                            label = "execution",
                            role = "metadata",
                            value =
                                JSONObject()
                                    .put("provider", execution.provider)
                                    .put("modelName", execution.modelName)
                                    .put("transportKind", execution.transportKind)
                                    .put("requestFingerprint", execution.requestFingerprint)
                                    .put("hopOrdinal", execution.hopOrdinal)
                                    .toString(),
                            mediaType = "application/json",
                        )
                    ),
            )
        ) {
            executionDao.insertExecution(execution)
            executionDao.insertMessageProviderState(initialMessageState)
        }
    }

    suspend fun appendEvent(
        localExecutionId: String,
        remoteResponseId: String,
        sequenceNumber: Long,
        eventType: String,
        payloadJson: String,
        nextMessageState: MessageProviderStateEntity,
        terminalEventType: String? = null,
        lastErrorCode: String? = null,
        lastErrorMessage: String? = null,
        completedAt: Long? = null,
        receivedAt: Long = System.currentTimeMillis(),
    ): ProviderEventAppendOutcome {
        require(payloadJson.isNotBlank()) { "Provider event payload must not be blank" }
        val event =
            ProviderExecutionEventEntity(
                localExecutionId = localExecutionId,
                remoteResponseId = remoteResponseId,
                sequenceNumber = sequenceNumber,
                eventType = eventType,
                payloadJson = payloadJson,
                payloadSha256 = sha256(payloadJson),
                receivedAt = receivedAt,
            )
        val status = ProviderExecutionStatus.valueOf(nextMessageState.status)
        return conversationAuditRepository
            .mutateAndAppendEvent(
                ConversationAuditEventRequest(
                    chatId = nextMessageState.chatId,
                    category = "PROVIDER",
                    eventType = "PROVIDER_EVENT_RECEIVED",
                    actor = "PROVIDER",
                    summary = "收到 Provider 语义事件：$eventType",
                    messageTimestamp = nextMessageState.messageTimestamp,
                    variantIndex = nextMessageState.variantIndex,
                    localExecutionId = localExecutionId,
                    providerCallId = remoteResponseId,
                    terminalState = terminalEventType,
                    completeness = auditCompleteness(status),
                    failureCode = lastErrorCode,
                    occurredAt = receivedAt,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "provider_event",
                                role = "provider",
                                value = payloadJson,
                                mediaType = "application/json",
                            )
                        ),
                )
            ) {
                executionDao.appendEventAndAdvance(
                    event = event,
                    nextMessageState = nextMessageState,
                    terminalEventType = terminalEventType,
                    lastErrorCode = lastErrorCode,
                    lastErrorMessage = lastErrorMessage,
                    completedAt = completedAt,
                )
            }
            .value
    }

    suspend fun getExecution(localExecutionId: String): ProviderExecutionEntity? =
        executionDao.getExecution(localExecutionId)

    suspend fun getExecutionByRemoteResponse(
        provider: String,
        remoteResponseId: String,
    ): ProviderExecutionEntity? =
        executionDao.getExecutionByRemoteResponse(provider, remoteResponseId)

    suspend fun getMessageState(
        chatId: String,
        messageTimestamp: Long,
        variantIndex: Int,
    ): MessageProviderStateEntity? =
        messageStateDao.getState(chatId, messageTimestamp, variantIndex)

    suspend fun getMessageStateForExecution(
        localExecutionId: String,
    ): MessageProviderStateEntity? =
        executionDao.getMessageProviderStateForExecution(localExecutionId)

    suspend fun getEvents(
        localExecutionId: String,
    ): List<ProviderExecutionEventEntity> =
        executionDao.getEvents(localExecutionId)

    suspend fun getRecoverableExecutions(): List<ProviderExecutionEntity> =
        executionDao.getExecutionsByStatuses(
            listOf(
                ProviderExecutionStatus.SUBMITTING.name,
                ProviderExecutionStatus.SUBMISSION_UNKNOWN.name,
                ProviderExecutionStatus.QUEUED.name,
                ProviderExecutionStatus.IN_PROGRESS.name,
                ProviderExecutionStatus.DISCONNECTED.name,
                ProviderExecutionStatus.RESUMING.name,
                ProviderExecutionStatus.WAITING_TOOL.name,
                ProviderExecutionStatus.SUBMITTING_TOOL_OUTPUT.name,
                ProviderExecutionStatus.CANCELLING.name,
            )
        )

    suspend fun updateStatus(
        localExecutionId: String,
        status: ProviderExecutionStatus,
        lastErrorCode: String? = null,
        lastErrorMessage: String? = null,
        completedAt: Long? = null,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        val execution =
            requireNotNull(executionDao.getExecution(localExecutionId)) {
                "Provider execution not found: $localExecutionId"
            }
        conversationAuditRepository.mutateAndAppendEvent(
            ConversationAuditEventRequest(
                chatId = execution.chatId,
                category = "PROVIDER",
                eventType = "PROVIDER_STATUS_CHANGED",
                actor = "KIYORI",
                summary = "Provider execution 状态变更为 ${status.name}",
                messageTimestamp = execution.messageTimestamp,
                variantIndex = execution.variantIndex,
                localExecutionId = localExecutionId,
                terminalState =
                    status
                        .takeIf {
                            it == ProviderExecutionStatus.COMPLETED ||
                                it == ProviderExecutionStatus.FAILED ||
                                it == ProviderExecutionStatus.INCOMPLETE ||
                                it == ProviderExecutionStatus.CANCELLED ||
                                it == ProviderExecutionStatus.EXPIRED
                        }
                        ?.name,
                completeness = auditCompleteness(status),
                failureCode = lastErrorCode,
                occurredAt = updatedAt,
                payloads =
                    if (lastErrorMessage.isNullOrBlank()) {
                        emptyList()
                    } else {
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "provider_error",
                                role = "error",
                                value = lastErrorMessage,
                            )
                        )
                    },
            )
        ) {
            val updated =
                executionDao.updateExecutionStatus(
                    localExecutionId = localExecutionId,
                    status = status.name,
                    lastErrorCode = lastErrorCode,
                    lastErrorMessage = lastErrorMessage,
                    updatedAt = updatedAt,
                    completedAt = completedAt,
                )
            if (updated != 1) {
                error("Provider execution not found: $localExecutionId")
            }
            executionDao.updateMessageProviderStateStatus(
                localExecutionId = localExecutionId,
                status = status.name,
                updatedAt = updatedAt,
            )
        }
    }

    suspend fun beginResume(
        localExecutionId: String,
        updatedAt: Long = System.currentTimeMillis(),
    ): ProviderExecutionEntity {
        val execution =
            requireNotNull(executionDao.getExecution(localExecutionId)) {
                "Provider execution not found: $localExecutionId"
            }
        return conversationAuditRepository
            .mutateAndAppendEvent(
                ConversationAuditEventRequest(
                    chatId = execution.chatId,
                    category = "PROVIDER",
                    eventType = "PROVIDER_RESUME_STARTED",
                    actor = "KIYORI",
                    summary = "开始续接同一 Provider response",
                    messageTimestamp = execution.messageTimestamp,
                    variantIndex = execution.variantIndex,
                    localExecutionId = localExecutionId,
                    providerCallId = execution.remoteResponseId,
                    completeness =
                        com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.IN_PROGRESS,
                    occurredAt = updatedAt,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "resume",
                                role = "metadata",
                                value =
                                    JSONObject()
                                        .put("previousStatus", execution.status)
                                        .put("previousResumeCount", execution.resumeCount)
                                        .put("remoteResponseId", execution.remoteResponseId)
                                        .toString(),
                                mediaType = "application/json",
                            )
                        ),
                )
            ) {
                val updated =
                    executionDao.incrementResumeCount(
                        localExecutionId = localExecutionId,
                        status = ProviderExecutionStatus.RESUMING.name,
                        updatedAt = updatedAt,
                    )
                if (updated != 1) {
                    error(
                        "Provider execution $localExecutionId cannot resume before a remote response ID is known"
                    )
                }
                executionDao.updateMessageProviderStateStatus(
                    localExecutionId = localExecutionId,
                    status = ProviderExecutionStatus.RESUMING.name,
                    updatedAt = updatedAt,
                )
                requireNotNull(executionDao.getExecution(localExecutionId))
            }
            .value
    }

    suspend fun registerToolInvocation(
        invocation: ToolInvocationLedgerEntity,
    ): ToolInvocationRegistration = database.withTransaction {
        require(invocation.status == ToolInvocationStatus.PENDING.name && invocation.executionAttempt == 0L &&
            invocation.resultJson == null && invocation.errorMessage == null && invocation.startedAt == null &&
            invocation.completedAt == null) { "TOOL_INVOCATION_INVALID_REQUEST" }
        val execution = requireNotNull(executionDao.getExecution(invocation.localExecutionId))
        require(execution.provider == invocation.provider && execution.remoteResponseId == invocation.remoteResponseId) {
            "TOOL_INVOCATION_IDENTITY_CONFLICT"
        }
        val incoming = invocation.copy(
            resourceIdentity = JSONObject().put("chatId", execution.chatId)
                .put("executionId", execution.localExecutionId).toString(),
            authorizationGeneration = newAuthorizationGeneration(),
        )
        val existing = toolLedgerDao.getInvocation(invocation.provider, invocation.remoteResponseId, invocation.callId)
        // 旧账本保持原主键与结果。只补协调元数据，绝不生成另一份执行事实。
        val hydrated = existing?.let { row ->
            if (row.operationId.isEmpty()) {
                require(row.argumentsSha256 == sha256(row.argumentsJson)) { "TOOL_INVOCATION_INVALID_SNAPSHOT" }
                KiyoriToolInvocationCoordinator.register(row.copy(
                    resourceIdentity = incoming.resourceIdentity,
                    authorizationGeneration = "legacy",
                ), null).invocation.copy(
                    status = row.status, resultJson = row.resultJson, errorMessage = row.errorMessage,
                    executionAttempt = if (row.startedAt == null) 0 else 1,
                )
            } else row
        }
        var candidate = KiyoriToolInvocationCoordinator.register(incoming, hydrated).invocation
        // 进程身份只用于证明旧 owner 已退出；不能把同进程正在运行的任务标成可领取。
        if (existing != null && !candidate.authorizationGeneration.startsWith("$TOOL_OWNER_EPOCH:")) {
            candidate = KiyoriToolInvocationCoordinator.transition(candidate, candidate, Action.RECOVER,
                System.currentTimeMillis()).invocation
            if (candidate.status == ToolInvocationStatus.PENDING.name) {
                candidate = KiyoriToolInvocationCoordinator.transition(candidate, candidate, Action.RENEW_AUTHORIZATION,
                    System.currentTimeMillis(), newAuthorizationGeneration()).invocation
            }
        }
        if (existing == null) {
            check(toolLedgerDao.insertIgnoringDuplicate(candidate) != -1L) { "TOOL_INVOCATION_CLAIM_CONFLICT" }
            ToolInvocationRegistration.Created(candidate)
        } else {
            if (candidate != existing) check(toolLedgerDao.updateCoordinatedInvocation(candidate) == 1)
            ToolInvocationRegistration.Existing(candidate)
        }
    }

    /** callback 来自权限或实际执行 owner，绑定 operation/resource/generation/attempt，不能从正文构造。 */
    internal suspend fun coordinateToolInvocation(
        callback: ToolInvocationLedgerEntity,
        action: Action,
        payload: String? = null,
        now: Long = System.currentTimeMillis(),
    ): KiyoriToolInvocationCoordinator.Receipt = database.withTransaction {
        val current = requireNotNull(toolLedgerDao.getInvocation(callback.provider, callback.remoteResponseId, callback.callId))
        val result = KiyoriToolInvocationCoordinator.transition(current, callback, action, now, payload)
        if (result.invocation != current) {
            // 同一 Room 写事务序列化读取、规则计算与更新；这是唯一 CAS，Rust 不设第二个锁/账本。
            check(toolLedgerDao.updateCoordinatedInvocation(result.invocation) == 1) { "TOOL_INVOCATION_CLAIM_CONFLICT" }
        }
        result
    }

    private fun sha256(value: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

    private fun auditCompleteness(
        status: ProviderExecutionStatus,
    ): com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus =
        when (status) {
            ProviderExecutionStatus.COMPLETED ->
                com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.COMPLETE

            ProviderExecutionStatus.FAILED,
            ProviderExecutionStatus.INCOMPLETE,
            ProviderExecutionStatus.CANCELLED,
            ProviderExecutionStatus.EXPIRED ->
                com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.PARTIAL

            else ->
                com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus.IN_PROGRESS
        }

    companion object {
        private val TOOL_OWNER_EPOCH = UUID.randomUUID().toString()
        private fun newAuthorizationGeneration(): String = "$TOOL_OWNER_EPOCH:${UUID.randomUUID()}"

        fun from(context: Context): ProviderExecutionRepository {
            val applicationContext = context.applicationContext
            return ProviderExecutionRepository(
                database = AppDatabase.getDatabase(applicationContext),
                conversationAuditRepository =
                    ConversationAuditRepository.from(applicationContext),
            )
        }
    }
}
