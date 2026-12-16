package com.kiyori.ui.chat

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLineageNode
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** 各入口共用同一份展示规则。内存阶段只细分活动回合，迟到的阶段事件不能覆盖 Room 终态。 */
internal enum class SubagentUiStatus(@StringRes val label: Int, val tone: KiyoriSemanticTone) {
    AWAITING_APPROVAL(R.string.subagent_status_approval, KiyoriSemanticTone.ORANGE),
    CANCELLING(R.string.subagent_status_cancelling, KiyoriSemanticTone.ORANGE),
    RUNNING(R.string.subagent_status_running, KiyoriSemanticTone.CYAN),
    QUEUED(R.string.subagent_status_queued, KiyoriSemanticTone.PURPLE),
    FAILED(R.string.subagent_status_failed, KiyoriSemanticTone.RED),
    CANCELLED(R.string.subagent_status_cancelled, KiyoriSemanticTone.BLUE),
    COMPLETED(R.string.subagent_status_completed, KiyoriSemanticTone.GREEN),
    IDLE(R.string.subagent_status_ready, KiyoriSemanticTone.BLUE),
}

internal fun subagentUiStatus(
    status: SubagentRunStatus,
    phase: SubagentLivePhase?,
): SubagentUiStatus = when (status) {
    SubagentRunStatus.COMPLETED -> SubagentUiStatus.COMPLETED
    SubagentRunStatus.FAILED -> SubagentUiStatus.FAILED
    SubagentRunStatus.CANCELLED -> SubagentUiStatus.CANCELLED
    SubagentRunStatus.IDLE -> SubagentUiStatus.IDLE
    SubagentRunStatus.RUNNING, SubagentRunStatus.AWAITING_APPROVAL -> when {
        phase == SubagentLivePhase.CANCELLING -> SubagentUiStatus.CANCELLING
        status == SubagentRunStatus.AWAITING_APPROVAL ||
            phase == SubagentLivePhase.AWAITING_APPROVAL -> SubagentUiStatus.AWAITING_APPROVAL
        phase == SubagentLivePhase.QUEUED -> SubagentUiStatus.QUEUED
        else -> SubagentUiStatus.RUNNING
    }
}

internal fun subagentStatusCounts(
    nodes: List<SubagentLineageNode>,
    livePhases: Map<String, SubagentLivePhase>,
): Map<SubagentUiStatus, Int> = nodes.groupingBy {
    subagentUiStatus(it.status, livePhases[it.childChatId])
}.eachCount()

@Composable
internal fun subagentActivitySummary(counts: Map<SubagentUiStatus, Int>, approvals: Int): String {
    val parts = mutableListOf<String>()
    val active = listOf(
        SubagentUiStatus.AWAITING_APPROVAL,
        SubagentUiStatus.CANCELLING,
        SubagentUiStatus.RUNNING,
        SubagentUiStatus.QUEUED,
    )
    for (status in active) {
        val count = counts[status] ?: 0
        val total = if (status == SubagentUiStatus.AWAITING_APPROVAL) maxOf(count, approvals) else count
        if (total > 0) parts += "$total ${stringResource(status.label)}"
    }
    return parts.joinToString(" · ")
}

internal data class SubagentToolCardData(
    val subagentId: String,
    val task: String?,
    val status: SubagentRunStatus,
    val mode: SubagentMode?,
    val durationMs: Long,
    val summary: String?,
    val busyReason: SubagentBusyReason?,
)

/**
 * 聚合器在错误详情前追加 Step error，消息格式化器再包裹 error 标签。
 * 仅接受续发冲突的结构化末行，普通错误仍由通用渲染器完整显示。
 */
internal fun parseSubagentToolCard(
    toolName: String,
    resultContent: String,
    isSuccess: Boolean,
): SubagentToolCardData? {
    if (toolName != SubagentToolNames.SPAWN && toolName != SubagentToolNames.FORK &&
        toolName != SubagentToolNames.MESSAGE
    ) return null
    val body = resultContent.trim()
    val detail = if (isSuccess) {
        body
    } else {
        if (toolName != SubagentToolNames.MESSAGE) return null
        ChatMarkupRegex.errorTag.matchEntire(body)?.groupValues?.get(1)?.trim() ?: return null
    }
    val json = if (isSuccess) detail else detail.substringAfterLast('\n').trim()
    if (!json.startsWith('{') || !json.endsWith('}')) return null
    val payload = try {
        val tokener = JSONTokener(json)
        val obj = tokener.nextValue() as? JSONObject ?: return null
        if (tokener.nextClean() != '\u0000') return null
        obj
    } catch (_: JSONException) {
        return null
    }
    val id = (payload.opt("subagent_id") as? String)?.takeIf { it.isNotBlank() } ?: return null
    val reason = if (isSuccess) null else {
        val error = (payload.opt("error") as? String)?.takeIf { it.isNotBlank() } ?: return null
        val prefix = detail.removeSuffix(json).trimEnd()
        if (prefix.isNotEmpty() && prefix != error && prefix != "Step error: $error" &&
            prefix != "$error\n\nStep error: $error"
        ) return null
        SubagentBusyReason.entries.firstOrNull { it.wire == payload.opt("busy_reason") } ?: return null
    }
    return SubagentToolCardData(
        subagentId = id,
        task = (payload.opt("task") as? String)?.takeIf { it.isNotBlank() },
        status = SubagentRunStatus.parse(payload.optString("status")),
        mode = (payload.opt("mode") as? String)?.let { SubagentMode.parse(it) },
        durationMs = payload.optLong("duration_ms", 0L).coerceAtLeast(0L),
        summary = (payload.opt("summary") as? String)?.takeIf { it.isNotBlank() }
            ?: (payload.opt("error") as? String)?.takeIf { it.isNotBlank() },
        busyReason = reason,
    )
}
