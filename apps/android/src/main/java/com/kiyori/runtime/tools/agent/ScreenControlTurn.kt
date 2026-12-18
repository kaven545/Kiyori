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
        if (unsafe || agentId in closedTargets || sequenceOwner != null) {
            return "TURN_CLOSED: 本轮已停止或已执行按键任务，仅允许查看，不得重放或宣称未核验的操作成功。"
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
    internal fun finish(agentId: String, verified: Boolean, reason: String?) {
        if (!active.remove(agentId)) return
        if (sequenceOwner == agentId) unverifiedSequence = !verified
        if (!verified) {
            closedTargets += agentId
            unsafe = unsafe || sequenceOwner != null || reason?.startsWith("OUTCOME_UNKNOWN") == true ||
                reason?.startsWith("SENSITIVE_") == true || reason in setOf(
                    "TAKE_OVER_REQUESTED", "user_stopped", "USER_STOPPED", "CONTROL_EPOCH_DESYNC", "UNHANDLED_EXCEPTION",
                )
        }
    }

    @Synchronized
    internal fun closeAfterUncertainAction() {
        unsafe = true
    }

    @Synchronized
    internal fun blocksDirectInput(): Boolean = unsafe || sequenceOwner != null || original.sequence != null || original.mode != null ||
        original.conflict || readOnly || closedTargets.isNotEmpty()
}
