package com.kiyori.runtime.tools.agent

import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy

/**
 * Lives on one MessageExecutionContext across provider hops. Never reconstruct the source
 * from the latest chat row (a concurrent send may already have replaced it), or tool arguments.
 * No prompt body, screen content or persistent chat-wide lock is retained.
 */
class ScreenControlTurn internal constructor(val id: String, message: String) {
    private val original = KeypadSequence.parse(message)
    private val readOnly = PhoneActionPolicy.isReadOnlyIntent(message)
    private val active = mutableSetOf<String>()
    private val closedTargets = mutableSetOf<String>()
    private val targetAttempts = mutableMapOf<String, Int>()
    private var sequenceOwner: String? = null
    private var unsafe = false
    @Volatile internal var unverifiedSequence = false
        private set

    @Synchronized
    internal fun admit(intent: String, agentId: String): String? {
        val requested = KeypadSequence.parse(intent, calculatorContext = original.sequence != null || original.mode != null)
        if (original.conflictsWith(requested)) {
            return "KEYPAD_CONFLICT: 原始按键、清零或设置与本次目标不一致或有歧义，未发送输入。"
        }
        if (readOnly && !PhoneActionPolicy.isReadOnlyIntent(intent)) return "READ_ONLY: 原始请求仅允许查看。"
        if (sequenceOwner != null) {
            return "TURN_CLOSED: 本轮已执行按键任务，仅允许查看，不得重放或宣称未核验的操作成功。"
        }
        if (unsafe) {
            return "TURN_CLOSED: 本轮控屏已因安全确认、用户停止或结果未知而锁定，仅允许只读查看或交还用户。"
        }
        if (agentId in closedTargets) {
            return "TURN_CLOSED: 本轮在该目标屏的重试次数已达上限，请只读核对当前状态或向用户说明阻塞原因。"
        }
        if (requested.sequence != null && active.isNotEmpty() || !active.add(agentId)) {
            return "TURN_BUSY: 当前控屏任务尚未结束。"
        }
        if (requested.sequence != null) {
            sequenceOwner = agentId
            unverifiedSequence = true
        }
        return null
    }

    @Synchronized
    internal fun finish(
        agentId: String,
        verified: Boolean,
        reason: String?,
        executedActions: Int = 1,
    ) {
        if (!active.remove(agentId)) return
        val outcomeUncertain = reason?.startsWith("OUTCOME_UNKNOWN") == true
        val touchedScreen = executedActions > 0 || outcomeUncertain
        val isKeypadRun = sequenceOwner == agentId
        if (isKeypadRun) {
            if (verified) {
                unverifiedSequence = false
            } else if (!touchedScreen) {
                // Failed before dispatching any action (e.g., virtual display open/handshake error).
                // Do not masquerade as an unverified keypad submission.
                unverifiedSequence = false
                sequenceOwner = null
            } else {
                unverifiedSequence = true
            }
        }
        if (!verified) {
            val hardLockReason = (isKeypadRun && touchedScreen) || outcomeUncertain ||
                reason?.startsWith("SENSITIVE_") == true || reason in HARD_LOCK_REASONS
            if (hardLockReason) {
                closedTargets += agentId
                unsafe = true
            } else if (touchedScreen) {
                // For ordinary non-keypad navigation runs that stopped cleanly (e.g. LOOP_DETECTED or
                // FAILURE_GUARD_STOPPED with zero uncertain side effects), allow one bounded recovery run
                // in the same turn before closing the target.
                val attempts = (targetAttempts[agentId] ?: 0) + 1
                targetAttempts[agentId] = attempts
                if (attempts >= MAX_NON_KEYPAD_ATTEMPTS_PER_TARGET) {
                    closedTargets += agentId
                }
            } else {
                // Zero-action pre-launch failure (e.g. display setup / transient error): allow bounded retry.
                val attempts = (targetAttempts[agentId] ?: 0) + 1
                targetAttempts[agentId] = attempts
                if (attempts >= MAX_ZERO_ACTION_RETRIES_PER_TARGET) {
                    closedTargets += agentId
                }
            }
        }
    }

    @Synchronized
    internal fun closeAfterUncertainAction() {
        unsafe = true
    }

    @Synchronized
    internal fun blocksDirectInput(): Boolean = unsafe || sequenceOwner != null || original.sequence != null || original.mode != null ||
        original.conflict || readOnly

    private companion object {
        const val MAX_NON_KEYPAD_ATTEMPTS_PER_TARGET = 2
        const val MAX_ZERO_ACTION_RETRIES_PER_TARGET = 3
        val HARD_LOCK_REASONS = setOf(
            "TAKE_OVER_REQUESTED",
            "USER_CONFIRMATION_REQUIRED",
            "user_stopped",
            "USER_STOPPED",
            "CONTROL_EPOCH_DESYNC",
            "UNHANDLED_EXCEPTION",
        )
    }
}
