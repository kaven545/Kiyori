package com.kiyori.capability.engines

import java.util.concurrent.ConcurrentHashMap

/**
 * Lifecycle state of a cross-runtime delegated task (separate from mailbox delivery state, Chapter 09.5).
 */
enum class DelegatedTaskState {
    DRAFTED,
    AWAITING_MUTUAL_APPROVAL,
    QUEUED,
    RUNNING,
    AWAITING_INPUT,
    COMPLETED,
    FAILED,
    CANCELLED,
    UNCERTAIN,
}

/**
 * Scope of context explicitly approved to cross into a delegated task (never full raw history by default).
 */
enum class DelegationContextScope {
    SELECTED_SNAPSHOT,
    POST_INVITATION_ONLY,
    EMPTY_TASK_ONLY,
}

/**
 * Host-issued delegation ticket bounding permissions, cost, depth, and expiry (Chapter 09.5 / F17 / B10-08..B10-11).
 * Models supply ONLY task intent; host owns recipient account, budget, and intersection of permissions.
 */
data class DelegationTicket(
    val taskId: String,
    val parentTaskId: String?,
    val requesterChatId: String,
    val recipientEngineId: EngineId,
    val recipientChatId: String,
    val scope: DelegationContextScope = DelegationContextScope.SELECTED_SNAPSHOT,
    val purpose: String,
    val allowedActions: Set<WorkspacePermissionAction> = setOf(WorkspacePermissionAction.READ),
    val parentAllowedActions: Set<WorkspacePermissionAction> = setOf(WorkspacePermissionAction.READ),
    val parentDeniedActions: Set<WorkspacePermissionAction> = emptySet(),
    val authorizedArtifactRefs: Set<String> = emptySet(),
    val expiresAtMillis: Long,
    val maxTurns: Int = 1,
    val maxHostCalls: Int = 3,
    val maxBytes: Long = 256 * 1024L,
    val maxElapsedMillis: Long = 60_000L,
    val maxCostCents: Long = 0L,
    val depth: Int = 1,
    val maxDepth: Int = 1,
    val policyEpoch: Long = 1L,
    val grantEpoch: Long = 1L,
    val idempotencyKey: String,
    val explicitlyAuthorizedByUser: Boolean = false,
    val mockOnly: Boolean = true,
) {
    val effectiveActions: Set<WorkspacePermissionAction>
        get() = allowedActions.intersect(parentAllowedActions) - parentDeniedActions
}

/**
 * Mailbox message exchanged across sessions with strict inbound idempotency by [messageId] (B10-09).
 */
data class DelegationMailboxEvent(
    val messageId: String,
    val taskId: String,
    val fromRef: String,
    val toRef: String,
    val sequence: Long,
    val replyTo: String? = null,
    val kind: String, // "INVITE" | "TASK_RESULT" | "CANCEL"
    val safeSummary: String,
    val authorizedArtifactRefs: Set<String> = emptySet(),
    val expiresAtMillis: Long,
)

sealed interface DelegationAdmissionResult {
    data class AdmittedMockOnly(
        val ticket: DelegationTicket,
        val effectiveActions: Set<WorkspacePermissionAction>,
    ) : DelegationAdmissionResult

    data class MustRunAsyncAfterParentTurn(val safeReason: String) : DelegationAdmissionResult

    data class Rejected(val code: String, val safeMessage: String) : DelegationAdmissionResult
}

data class MailboxDeliveryReceipt(
    val messageId: String,
    val deduplicated: Boolean,
    val taskId: String,
)

/**
 * Offline contract & safety boundary evaluator for cross-runtime delegation (Chapter 09.5 / B10-08..B10-11).
 *
 * Guarantees:
 * - Rejects real external execution in this release (`mockOnly` required, `B10-08`).
 * - Rejects unauthorized subagents or expired tickets before starting any process (`B10-08`).
 * - Enforces permission intersection (parent ∩ child - parentDenied); blocks unauthorized writes (`B10-11`).
 * - Rejects recursive depth > `maxDepth` and cross-session call-graph cycles `A -> B -> A` (`B10-10`).
 * - Detects single-channel capacity deadlock when parent holds the sole runtime slot and cannot suspend,
 *   returning [DelegationAdmissionResult.MustRunAsyncAfterParentTurn] instead of deadlocking (`B10-10`).
 * - Deduplicates repeated mailbox messages by `messageId` so retries never launch a second task (`B10-09`).
 */
class DelegationBoundaryGuard(
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val deliveredMessages = ConcurrentHashMap<String, MailboxDeliveryReceipt>()

    fun evaluateAdmission(
        ticket: DelegationTicket,
        ancestorChatIds: Set<String>,
        requestedAction: WorkspacePermissionAction? = null,
        parentHoldsSoleRuntimeCapacity: Boolean = false,
        parentCanSuspendCapacity: Boolean = false,
        allowMockExecution: Boolean = true,
    ): DelegationAdmissionResult {
        if (!ticket.explicitlyAuthorizedByUser) {
            return DelegationAdmissionResult.Rejected(
                code = "DELEGATION_UNAUTHORIZED",
                safeMessage = "子智能体未获得跨运行时委派授权，已阻止启动目标引擎。",
            )
        }
        if (clockMillis() > ticket.expiresAtMillis) {
            return DelegationAdmissionResult.Rejected(
                code = "DELEGATION_EXPIRED",
                safeMessage = "委派票据已过期。",
            )
        }
        if (!ticket.mockOnly || !allowMockExecution) {
            return DelegationAdmissionResult.Rejected(
                code = "REAL_CROSS_RUNTIME_DELEGATION_DISABLED",
                safeMessage = "当前版本仅开放离线模拟委派契约，禁止自动启动真实跨运行时付费进程。",
            )
        }
        if (ticket.maxCostCents > 0L) {
            return DelegationAdmissionResult.Rejected(
                code = "UNATTENDED_BILLING_FORBIDDEN",
                safeMessage = "当前离线契约不允许无人值守计费额度。",
            )
        }
        if (ticket.depth > ticket.maxDepth || ticket.maxDepth > 1) {
            return DelegationAdmissionResult.Rejected(
                code = "DELEGATION_DEPTH_EXCEEDED",
                safeMessage = "跨运行时委派深度超出允许上限。",
            )
        }
        // Cycle detection (A -> B -> A or self-callback, B10-10)
        if (ticket.recipientChatId == ticket.requesterChatId || ticket.recipientChatId in ancestorChatIds) {
            return DelegationAdmissionResult.Rejected(
                code = "DELEGATION_CYCLE_DETECTED",
                safeMessage = "检测到跨会话环路调用，已拒绝以防死循环。",
            )
        }
        // Single-channel capacity deadlock detection (B10-10)
        if (parentHoldsSoleRuntimeCapacity && !parentCanSuspendCapacity) {
            return DelegationAdmissionResult.MustRunAsyncAfterParentTurn(
                safeReason = "父会话占用唯一运行时通道且无法挂起，请改为父回合结束后的异步委派，禁止同步互等。",
            )
        }

        val effective = ticket.effectiveActions
        if (requestedAction != null && requestedAction !in effective) {
            return DelegationAdmissionResult.Rejected(
                code = "DELEGATION_ACTION_FORBIDDEN",
                safeMessage = "子任务请求的动作（${requestedAction.name}）超出已批准的最小权限交集。",
            )
        }

        return DelegationAdmissionResult.AdmittedMockOnly(
            ticket = ticket,
            effectiveActions = effective,
        )
    }

    /**
     * Inbound mailbox deduplication by `messageId` (B10-09):
     * re-delivering the same message returns the original receipt without launching a second task.
     */
    fun deliverMailboxEvent(event: DelegationMailboxEvent): Result<MailboxDeliveryReceipt> {
        if (clockMillis() > event.expiresAtMillis) {
            return Result.failure(IllegalStateException("MAILBOX_EVENT_EXPIRED"))
        }
        deliveredMessages[event.messageId]?.let { existing ->
            return Result.success(existing.copy(deduplicated = true))
        }
        val fresh = MailboxDeliveryReceipt(
            messageId = event.messageId,
            deduplicated = false,
            taskId = event.taskId,
        )
        val prev = deliveredMessages.putIfAbsent(event.messageId, fresh)
        return Result.success(prev?.copy(deduplicated = true) ?: fresh)
    }
}
