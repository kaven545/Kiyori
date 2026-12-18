package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.data.model.AITool
import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt

/**
 * 权限层与子智能体运行时之间的窄桥。
 *
 * 权限系统位于 feature 层，运行时插件不能反向导入它；由插件注册回调，权限系统只在
 * 工具需要 ASK 或判断子智能体免审策略时查询。
 */
object SubagentPermissionBridge {
    @Volatile
    var backgroundApprovalHandler:
        (suspend (tool: AITool, operationDescription: String) -> SubagentApprovalDecision?)? = null

    @Volatile
    var foregroundApprovalPause: (() -> (() -> Unit)?)? = null

    /**
     * 针对当前托管子智能体评估“是否可跳过 ASK 弹窗”：
     * - 返回 `true`：在安全前提下允许免审通过（如 `ASK_WRITES_ONLY` 下的只读工具，且用户开启只读豁免）；
     * - 返回 `false`：直接拒绝；
     * - 返回 `null`：沿用正常 `ToolPermissionSystem` 决策（含 `backgroundApprovalHandler`）。
     */
    @Volatile
    var approvalOverrideHandler: (suspend (tool: AITool) -> Boolean?)? = null

    /**
     * ACT-09：在 `MessageProcessingDelegate.submitUserMessage` 原子准入回执建立后，
     * 于发送 IO 协程离开 slot 锁后、首步模型/工具执行前通知子智能体协调器挂载预算护栏（禁止在 slot 锁内或主线程回调）。
     */
    @Volatile
    var onChatTurnAdmitted: ((chatId: String, receipt: ChatTurnSubmissionReceipt) -> Unit)? = null
}
