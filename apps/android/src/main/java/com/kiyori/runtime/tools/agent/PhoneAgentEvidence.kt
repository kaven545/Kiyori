package com.kiyori.runtime.tools.agent

import android.content.Context
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager

/** 复用对话审计 owner；只写执行元数据，不持久化截图、输入文本或屏幕节点正文。 */
internal suspend fun recordPhoneAgentEvidence(context: Context, event: String, summary: String) {
    val chat = ToolExecutionManager.currentToolRuntimeContext()?.callerChatId?.takeIf { it.isNotBlank() } ?: return
    ConversationAuditRepository.from(context).appendEvent(ConversationAuditEventRequest(
        chatId = chat, category = "TOOL", eventType = "UI_AGENT_$event", actor = "KIYORI",
        summary = summary.take(1_000), preserveCompleteness = true,
    ))
}

/** 连续失败不继续消耗模型轮次或重放输入；新观察和不同方案仍受同一个有界失败预算约束。 */
internal class PhoneAgentFailureGuard(private val limit: Int = 3) {
    private var failures = 0
    private var refreshes = 0
    val stopReason: String get() = if (refreshes >= 8) "Screen kept changing across 8 observations"
        else "Stopped after $limit consecutive rejected actions"
    fun record(success: Boolean, refreshRequired: Boolean = false): Boolean {
        if (success) reset()
        else if (refreshRequired) { failures = 0; refreshes++ }
        else { failures++; refreshes = 0 }
        return failures >= limit || refreshes >= 8
    }
    fun reset() { failures = 0; refreshes = 0 }
}
