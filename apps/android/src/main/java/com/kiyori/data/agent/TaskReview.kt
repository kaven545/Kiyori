package com.kiyori.data.agent

import com.ai.assistance.operit.data.model.MessageEntity
import com.kiyori.data.audit.ConversationAuditRedactor

internal data class TaskReview(
    val reportedInput: Long?,
    val reportedOutput: Long?,
    val suggestion: PlanSuggestion?,
    val verification: TaskVerification = TaskVerification.MANUAL,
    val reviewInput: String? = null,
    // 仅在用户核验页面按需读取，不能进入检查点或诊断日志。
    val reply: String = "",
) {
    companion object {
        // 预览和实际发送共用同一份完整输入。过长、携带内联资源或已知凭据的内容不委派。
        fun reviewInput(plan: TaskCheckpoint, reply: String): String? {
            val attempt = plan.attempts.lastOrNull() ?: return null
            if (plan.policy != null || attempt.advice != null || attempt.evidence == null ||
                reply.isBlank() || reply.length > 4000) return null
            val step = plan.next ?: return null
            val fields = listOf(plan.goal, plan.criteria, step.text, reply)
            if (fields.any { '<' in it || '>' in it || "data:" in it || "![" in it ||
                    ConversationAuditRedactor.redactText(it).replacementCount != 0 }) return null
            return org.json.JSONObject().put("goal", plan.goal).put("criteria", plan.criteria)
                .put("step", step.text).put("reply", reply).toString()
        }

        fun from(message: MessageEntity, plan: TaskCheckpoint): TaskReview {
            val complete = message.providerRequestCount > 0 &&
                message.providerUsageRequestCount == message.providerRequestCount
            return TaskReview(
                message.providerTotalInputTokens.takeIf { complete },
                message.providerOutputTokens.takeIf { complete },
                PlanSuggestion.parse(message.content, plan),
            )
        }
    }
}

/** 只提议替换当前步骤之后的文本。没有任务身份、完成标记、环境、权限或预算字段。 */
internal data class PlanSuggestion(val reason: String, val pending: List<String>) {
    companion object {
        private const val START = "```kiyori-plan"

        fun parse(content: String, plan: TaskCheckpoint): PlanSuggestion? {
            val current = plan.steps.indexOfFirst { it.acceptedRun == null }
            if (current < 0 || current >= plan.steps.lastIndex) return null
            val start = content.indexOf(START)
            if (start < 0 || start != content.lastIndexOf(START) ||
                (start > 0 && content[start - 1] != '\n') || content.length - start > 3000
            ) return null
            val lines = content.substring(start).trimEnd().lines()
            if (lines.size !in 4..14 || lines.first() != START || lines.last() != "```") return null
            val body = lines.drop(1).dropLast(1).map { it.trim() }
            if (body.any { line ->
                    line.isBlank() || "```" in line || line.any { it.isISOControl() || it in "<>" }
                } || body.first().length > 240 ||
                ConversationAuditRedactor.redactText(body.joinToString("\n")).replacementCount != 0
            ) return null
            val pending = body.drop(1)
            val fixed = plan.steps.take(current + 1).map { it.text }
            if (pending.size + fixed.size > 12 || pending.any { it in fixed } ||
                pending == plan.steps.drop(current + 1).map { it.text } ||
                !TaskDraft(plan.goal, plan.criteria, pending.joinToString("\n")).valid
            ) return null
            return PlanSuggestion(body.first(), pending)
        }
    }
}
