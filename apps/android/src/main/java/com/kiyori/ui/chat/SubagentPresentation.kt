package com.kiyori.ui.chat

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLineageNode
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames
import java.util.Locale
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
    val permissionProfile: SubagentPermissionProfile? = null,
    val requestedPermissionProfile: SubagentPermissionProfile? = null,
    val restrictionReasons: List<String> = emptyList(),
    val workspaceCheck: String? = null,
    val stopReason: String? = null,
    val missingCapability: String? = null,
    val consumedSteps: Int = 0,
    val totalTokens: Long = 0L,
    val activeMs: Long = 0L,
    val approvalWaitMs: Long = 0L,
)

/**
 * 聚合器在错误详情前追加 Step error，消息格式化器再包裹 error 标签。
 * 仅接受续发冲突和已知停止原因的结构化末行，普通错误仍由通用渲染器完整显示。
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
    val stop = (payload.opt("stop_reason") as? String)?.takeIf { it in setOf(
        "missing_workspace", "required_capability_unavailable", "sandbox_violation",
        "max_steps", "max_tokens", "timeout",
        "circuit_breaker_repeated_call", "circuit_breaker_permission_denied", "circuit_breaker_repeated_error",
    ) }
    // 缺工作区或必需能力不可用在创建前返回，没有子会话可跳转。
    val id = (payload.opt("subagent_id") as? String)?.takeIf { it.isNotBlank() }
        ?: if (!isSuccess && (stop == "missing_workspace" || stop == "required_capability_unavailable") &&
            toolName != SubagentToolNames.MESSAGE
        ) "" else return null
    val reason = if (isSuccess) null else {
        val error = (payload.opt("error") as? String)?.takeIf { it.isNotBlank() } ?: return null
        val prefix = detail.removeSuffix(json).trimEnd()
        if (prefix.isNotEmpty() && prefix != error && prefix != "Step error: $error" &&
            prefix != "$error\n\nStep error: $error"
        ) return null
        when {
            stop != null && payload.optString("status") == SubagentRunStatus.FAILED.wire -> null
            toolName == SubagentToolNames.MESSAGE ->
                SubagentBusyReason.entries.firstOrNull { it.wire == payload.opt("busy_reason") } ?: return null
            else -> return null
        }
    }
    val turnUsage = payload.optJSONObject("turn_usage")
    val usage = turnUsage ?: payload.optJSONObject("usage") ?: payload
    val inputTok = usage.optLong("input_tokens", 0L).coerceAtLeast(0L)
    val outputTok = usage.optLong("output_tokens", 0L).coerceAtLeast(0L)
    val totalTok = (if (turnUsage != null) {
        turnUsage.optLong("total_tokens", inputTok + outputTok)
    } else {
        payload.optLong("total_tokens", inputTok + outputTok)
    }).coerceAtLeast(0L)
    val restrictions = payload.optJSONArray("restriction_reasons")?.let { values ->
        (0 until values.length()).mapNotNull { (values.opt(it) as? String)?.takeIf(String::isNotBlank) }
    }.orEmpty()
    val effectiveProfileRaw = (payload.opt("effective_permission_profile") as? String)?.takeIf { it.isNotBlank() }
        ?: (payload.opt("permission_profile") as? String)?.takeIf { it.isNotBlank() }
    return SubagentToolCardData(
        subagentId = id,
        task = (payload.opt("task") as? String)?.takeIf { it.isNotBlank() },
        status = SubagentRunStatus.parse(payload.optString("status")),
        mode = (payload.opt("mode") as? String)?.let { SubagentMode.parse(it) },
        durationMs = payload.optLong("duration_ms", 0L).coerceAtLeast(0L),
        summary = (payload.opt("summary") as? String)?.takeIf { it.isNotBlank() }
            ?: (payload.opt("error") as? String)?.takeIf { it.isNotBlank() },
        busyReason = reason,
        permissionProfile = effectiveProfileRaw?.let { SubagentPermissionProfile.parse(it) },
        requestedPermissionProfile = (payload.opt("requested_permission_profile") as? String)
            ?.takeIf { it.isNotBlank() }
            ?.let { SubagentPermissionProfile.parse(it) },
        restrictionReasons = restrictions,
        workspaceCheck = (payload.opt("workspace_check") as? String)?.takeIf { it.isNotBlank() },
        stopReason = stop,
        missingCapability = payload.optJSONArray("missing_capability")?.let { values ->
            (0 until values.length()).mapNotNull { values.opt(it) as? String }.joinToString(", ").ifBlank { null }
        } ?: (payload.opt("missing_capability") as? String)?.takeIf { it.isNotBlank() },
        consumedSteps = payload.optInt("consumed_steps", 0).coerceAtLeast(0),
        totalTokens = totalTok,
        activeMs = payload.optLong("active_ms", 0L).coerceAtLeast(0L),
        approvalWaitMs = payload.optLong("approval_wait_ms", 0L).coerceAtLeast(0L),
    )
}

@Composable
internal fun subagentPermissionLabel(profile: SubagentPermissionProfile): String =
    stringResource(when (profile) {
        SubagentPermissionProfile.NO_TOOLS -> R.string.subagent_perm_no_tools
        SubagentPermissionProfile.READ_ONLY -> R.string.subagent_perm_read_only
        SubagentPermissionProfile.WORKSPACE_WRITE -> R.string.subagent_perm_workspace_write
        SubagentPermissionProfile.FULL -> R.string.subagent_perm_full
    })

internal fun subagentPermissionTone(profile: SubagentPermissionProfile): KiyoriSemanticTone = when (profile) {
    SubagentPermissionProfile.NO_TOOLS -> KiyoriSemanticTone.PURPLE
    SubagentPermissionProfile.READ_ONLY -> KiyoriSemanticTone.BLUE
    SubagentPermissionProfile.WORKSPACE_WRITE -> KiyoriSemanticTone.GREEN
    SubagentPermissionProfile.FULL -> KiyoriSemanticTone.ORANGE
}

internal fun formatDurationCompact(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return when {
        mins >= 60L -> String.format(Locale.US, "%dh%02dm", mins / 60L, mins % 60L)
        mins > 0L -> String.format(Locale.US, "%dm%02ds", mins, secs)
        else -> "${secs}s"
    }
}

internal fun formatCompactTokens(tokens: Long): String {
    return when {
        tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM tok", tokens / 1_000_000.0)
        tokens >= 1_000L -> String.format(Locale.US, "%.1fK tok", tokens / 1_000.0)
        else -> "$tokens tok"
    }
}
