package com.kiyori.feature.chat.components.part

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import com.ai.assistance.operit.R
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSubagentIcons
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStepRecord
import com.kiyori.ui.chat.receiptLabel
import com.kiyori.ui.chat.screenObservationLabel
import com.kiyori.ui.chat.timingLabel
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskRecord
import com.kiyori.runtime.tools.agent.session.VirtualDisplayAppCatalog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * 手机自动化终态结果解析模型（纯只读历史数据，绝不重新绑定活跃会话或恢复控制权）。
 */
data class PhoneAutomationResultData(
    val toolName: String,
    val runId: String?,
    val status: String,
    val screen: String,
    val targetApp: String?,
    val intent: String?,
    val conclusion: String,
    val lastVerifiedFact: String?,
    val reasonCode: String?,
    val nextAction: String?,
    val cleanup: String?,
    val stepsExecuted: Int?,
    val maxSteps: Int?,
    val recentTrace: String? = null,
    val roundsUsed: Int? = null,
    val confirmedKeys: String? = null,
    val channel: String? = null,
) {
    val isVerified: Boolean get() = status == "verified"
    val isCancelled: Boolean get() = status == "cancelled"
    val isFailed: Boolean get() = status == "failed"
}

/**
 * 解析 `screen_control_run`、`run_ui_subagent` 与历史 `automatic_ui_base:run_task` 的工具结果文本。
 * 严禁在缺少显式核验状态时按外层 isSuccess 推断为 verified（零伪核验）。
 */
fun parsePhoneAutomationToolResult(
    toolName: String,
    isSuccess: Boolean,
    rawContent: String,
): PhoneAutomationResultData? {
    val normalizedTool = toolName.trim().lowercase()
    val isAutomationTool = normalizedTool == "screen_control_run" ||
        normalizedTool == "run_ui_subagent" ||
        normalizedTool == "automatic_ui_base:run_task" ||
        normalizedTool.endsWith(":run_task") && rawContent.contains("automation", ignoreCase = true)
    if (!isAutomationTool) return null

    val trimmed = rawContent.trim()
    if (trimmed.isEmpty()) return null

    fun normalizeExplicitStatus(
        rawStatus: String?,
        confirmedKeys: String? = null,
        envelopeOk: Boolean = true,
    ): String {
        // A partial transcript, an enclosing failure, or an absent status cannot turn green.
        val progress = confirmedKeys?.let { Regex("""([0-9]{1,3})/([0-9]{1,3})""").matchEntire(it)?.groupValues }
        val complete = confirmedKeys == null || (progress != null && progress[1] == progress[2] && progress[1].toInt() > 0)
        return when (rawStatus?.trim()?.lowercase()) {
            "verified" -> if (isSuccess && envelopeOk && complete) "verified" else "unverified"
            "cancelled", "canceled" -> "cancelled"
            "failed" -> "failed"
            "unverified" -> "unverified"
            else -> "unverified"
        }
    }

    // 1. 优先尝试 JSON 负载（automatic_ui_base:run_task 默认输出 JSON）
    if (trimmed.startsWith("{")) {
        runCatching {
            val root = JSONObject(trimmed)
            val data = root.optJSONObject("data")
            val envelopeOk = (!root.has("success") || root.optBoolean("success", false)) &&
                (data?.has("success") != true || data.optBoolean("success", false)) &&
                listOf(root.optString("status"), data?.optString("status")).none {
                    it?.lowercase() in setOf("failed", "unverified", "cancelled", "canceled", "error")
                }
            val summary = data?.optJSONObject("automationSummary") ?: root.optJSONObject("automationSummary")
            if (summary != null) {
                val status = normalizeExplicitStatus(
                    summary.optString("status"), summary.optString("confirmedKeys").takeIf { it.isNotBlank() }, envelopeOk,
                )
                return PhoneAutomationResultData(
                    toolName = toolName,
                    runId = summary.optString("runId").takeIf { it.isNotBlank() } ?: data?.optString("runId")?.takeIf { it.isNotBlank() },
                    status = status,
                    screen = summary.optString("screen").ifBlank { "手机屏幕" },
                    targetApp = summary.optString("targetApp").takeIf { it.isNotBlank() },
                    intent = summary.optString("intent").takeIf { it.isNotBlank() },
                    conclusion = summary.optString("conclusion").ifBlank { root.optString("message").ifBlank { trimmed.take(200) } },
                    lastVerifiedFact = summary.optString("lastVerifiedFact").takeIf { it.isNotBlank() },
                    reasonCode = summary.optString("reasonCode").takeIf { it.isNotBlank() },
                    nextAction = summary.optString("nextAction").takeIf { it.isNotBlank() },
                    cleanup = summary.optString("cleanup").takeIf { it.isNotBlank() },
                    roundsUsed = summary.optString("roundsUsed").toIntOrNull(),
                    stepsExecuted = summary.optString("stepsExecuted").toIntOrNull() ?: data?.optInt("steps", -1)?.takeIf { it >= 0 },
                    maxSteps = summary.optString("maxSteps").toIntOrNull(),
                    recentTrace = summary.optString("recentTrace").takeIf { it.isNotBlank() },
                    confirmedKeys = summary.optString("confirmedKeys").takeIf { it.isNotBlank() },
                    channel = summary.optString("channel").takeIf { it.isNotBlank() },
                )
            }
            val msg = root.optString("message").ifBlank { root.optString("error") }
            if (msg.isNotBlank()) {
                val explicitStatus = root.optString("status").takeIf { it.isNotBlank() }
                    ?: extractInlineStatus(msg)
                val agentId = data?.optString("agentId").orEmpty()
                val displayId = if (data != null && data.has("displayId") && !data.isNull("displayId")) data.optInt("displayId") else null
                val screen = if (agentId.isBlank() || agentId == "default") "主屏" else "独立虚拟屏 ($agentId${displayId?.let { ", #$it" }.orEmpty()})"
                return PhoneAutomationResultData(
                    toolName = toolName,
                    runId = data?.optString("runId")?.takeIf { it.isNotBlank() },
                    status = normalizeExplicitStatus(explicitStatus, extractKeyValue(msg, "已确认按键："), envelopeOk),
                    screen = screen,
                    targetApp = null,
                    intent = null,
                    conclusion = extractKeyValue(msg, "结论：") ?: extractKeyValue(msg, "Final message:") ?: msg.take(220),
                    lastVerifiedFact = extractKeyValue(msg, "可见依据："),
                    reasonCode = extractKeyValue(msg, "原因码："),
                    nextAction = extractKeyValue(msg, "建议下一步："),
                    cleanup = extractKeyValue(msg, "清理状态："),
                    stepsExecuted = data?.optInt("steps", -1)?.takeIf { it >= 0 },
                    maxSteps = null,
                    recentTrace = extractKeyValue(msg, "最近轨迹："),
                    confirmedKeys = extractKeyValue(msg, "已确认按键："),
                    channel = extractKeyValue(msg, "观察通道："),
                )
            }
        }
    }

    // 2. 解析 AutomationExecutionResult.toString() 或紧凑纯文本格式
    val summaryBlock = parseIndentedSection(trimmed, "Automation Summary:")
    if (summaryBlock.isNotEmpty()) {
        val status = normalizeExplicitStatus(
            summaryBlock["status"], summaryBlock["confirmedKeys"],
            !extractKeyValue(trimmed, "Execution Status:").equals("Failure", ignoreCase = true),
        )
        return PhoneAutomationResultData(
            toolName = toolName,
            runId = summaryBlock["runId"] ?: extractKeyValue(trimmed, "RunId:"),
            status = status,
            screen = summaryBlock["screen"] ?: "手机屏幕",
            targetApp = summaryBlock["targetApp"],
            confirmedKeys = summaryBlock["confirmedKeys"],
            channel = summaryBlock["channel"],
            intent = summaryBlock["intent"],
            conclusion = summaryBlock["conclusion"] ?: extractKeyValue(trimmed, "结论：") ?: extractKeyValue(trimmed, "Error Message:") ?: trimmed.take(200),
            lastVerifiedFact = summaryBlock["lastVerifiedFact"],
            reasonCode = summaryBlock["reasonCode"],
            nextAction = summaryBlock["nextAction"],
            cleanup = summaryBlock["cleanup"],
            roundsUsed = summaryBlock["roundsUsed"]?.toIntOrNull() ?: extractKeyValue(trimmed, "Execution Steps:")?.toIntOrNull(),
            stepsExecuted = summaryBlock["stepsExecuted"]?.toIntOrNull(),
            maxSteps = summaryBlock["maxSteps"]?.toIntOrNull(),
            recentTrace = summaryBlock["recentTrace"] ?: extractKeyValue(trimmed, "最近轨迹："),
        )
    }

    // 3. 兼容旧版纯文本摘要（仅当文本中明确写明状态为 verified/cancelled/failed 时才采信，缺省统一为 unverified）
    val finalMsg = extractKeyValue(trimmed, "结论：")
        ?: extractKeyValue(trimmed, "Final message:")
        ?: extractKeyValue(trimmed, "Error Message:")
        ?: trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.take(220)
        ?: return null
    val stepsMatch = Regex("""(?:Steps executed:|步数：)\s*(\d+)\s*/\s*(\d+)""").find(trimmed)
    val explicitTextStatus = if (trimmed.startsWith("{")) null else extractInlineStatus(trimmed)
    val keys = extractKeyValue(trimmed, "已确认按键：")
    val acceptedActions = Regex("""已执行动作：([0-9]+)""").find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
    return PhoneAutomationResultData(
        toolName = toolName,
        runId = extractKeyValue(trimmed, "RunId:"),
        status = normalizeExplicitStatus(explicitTextStatus, keys),
        confirmedKeys = keys,
        channel = extractKeyValue(trimmed, "观察通道："),
        screen = extractKeyValue(trimmed, "屏幕：") ?: extractKeyValue(trimmed, "Screen:") ?: "手机屏幕",
        targetApp = extractKeyValue(trimmed, "目标应用："),
        intent = extractKeyValue(trimmed, "任务：") ?: extractKeyValue(trimmed, "Intent:"),
        conclusion = finalMsg,
        lastVerifiedFact = extractKeyValue(trimmed, "可见依据："),
        reasonCode = extractKeyValue(trimmed, "原因码："),
        nextAction = extractKeyValue(trimmed, "建议下一步："),
        cleanup = extractKeyValue(trimmed, "清理状态："),
        stepsExecuted = acceptedActions ?: stepsMatch?.groupValues?.getOrNull(1)?.toIntOrNull(),
        roundsUsed = if (acceptedActions != null) stepsMatch?.groupValues?.getOrNull(1)?.toIntOrNull() else null,
        maxSteps = stepsMatch?.groupValues?.getOrNull(2)?.toIntOrNull(),
        recentTrace = extractKeyValue(trimmed, "最近轨迹："),
    )
}

private val summaryStatus = Regex(
    """^(?:屏幕：[^\r\n]*?·\s*步数：\d+/\d+(?:\s*·\s*已执行动作：\d+)?\s*·\s*状态：|状态：|status\s*[:=]\s*)(verified|unverified|cancelled|canceled|failed)$""",
    RegexOption.IGNORE_CASE,
)

private fun extractInlineStatus(text: String): String? =
    text.lineSequence().mapNotNull { summaryStatus.matchEntire(it.trim())?.groupValues?.get(1) }.singleOrNull()

private fun extractKeyValue(text: String, prefix: String): String? {
    return text.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith(prefix) }
        ?.removePrefix(prefix)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

private fun parseIndentedSection(text: String, header: String): Map<String, String> {
    val lines = text.lines()
    val sections = lines.indices.filter { lines[it].trim() == header }
    if (sections.isEmpty()) return emptyMap()
    val startIdx = sections.singleOrNull() ?: return mapOf("status" to "unverified")
    val result = linkedMapOf<String, String>()
    for (i in (startIdx + 1) until lines.size) {
        val line = lines[i]
        if (line.isBlank() || !line.startsWith("  ")) break
        val sep = line.indexOf(':')
        if (sep > 0) {
            val k = line.substring(0, sep).trim()
            val v = line.substring(sep + 1).trim()
            if (k == "status" && k in result) result[k] = "unverified"
            else if (k.isNotEmpty() && v.isNotEmpty()) result[k] = v
        }
    }
    return result
}

private enum class ResultDetailTab(val label: String) {
    STEPS("操作步骤"),
    EVIDENCE("核验依据"),
}

private fun stripInlineTraceFromConclusion(raw: String): String {
    val idxCn = raw.indexOf("（最近轨迹：")
    val idxAscii = raw.indexOf("(最近轨迹：")
    val cut = listOf(idxCn, idxAscii).filter { it > 0 }.minOrNull()
    return if (cut != null) raw.substring(0, cut).trim() else raw.trim()
}

private fun humanizeReasonCode(code: String?): String? {
    val c = code?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
    return when (c) {
        "IME_OCCLUDED" -> "软键盘遮挡了目标位置 ($c)"
        "IME_POLICY_UNAVAILABLE" -> "无法隔离小窗软键盘 ($c)"
        "NO_EDITABLE_NODE" -> "未找到可安全输入的文本框 ($c)"
        "KEYPAD_SEQUENCE_MISMATCH" -> "按键与目标算式不一致 ($c)"
        "LOOP_DETECTED" -> "检测到重复循环，已自动停止 ($c)"
        "USER_STOPPED" -> "用户主动停止 ($c)"
        "USER_MOVED_TO_MAIN" -> "已移回主屏接管 ($c)"
        "BUDGET_EXHAUSTED" -> "已达单次最大步数上限 ($c)"
        "SESSION_LOST" -> "小窗虚拟屏连接中断 ($c)"
        "OUTCOME_UNKNOWN", "OUTCOME_UNKNOWN_UNRESOLVED" -> "上一步操作结果待确认 ($c)"
        "CONTROL_EPOCH_DESYNC" -> "控制权代次失配，已保护性停止 ($c)"
        "TAKE_OVER_REQUESTED" -> "需要人工接管确认 ($c)"
        "COMPLETION_UNVERIFIED" -> "最终画面未满足完成核验条件 ($c)"
        else -> c
    }
}

private fun resolveAppDisplayLabelFromPackage(context: Context, packageOrName: String?): String? {
    val raw = packageOrName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!raw.contains('.')) return raw
    return runCatching {
        val info = context.packageManager.getApplicationInfo(raw, 0)
        context.packageManager.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
    }.getOrNull() ?: raw
}

/**
 * 对话消息流内的手机自动化终态结果卡片（纯只读）：
 * - 解析真实应用图标与名称（不再直接暴露裸包名如 `com.hihonor.calculator`）；
 * - 采用清透白/暗表层与克制的语义状态徽标（已核验完成 / 已停止 / 未确认完成 / 执行失败）；
 * - 精炼展示结论与可见依据，将技术标识、轨迹与完整步骤收纳进统一的底部双标签详情抽屉。
 */
@Composable
fun PhoneAutomationResultCard(
    data: PhoneAutomationResultData,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val tokens = rememberKiyoriUiTokens()
    val isDark = colors.surface.luminance() < 0.5f

    var openDrawerTab by remember(data.runId) { mutableStateOf<ResultDetailTab?>(null) }
    var copiedFeedback by remember(data.runId) { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1_500L)
            copiedFeedback = false
        }
    }

    // 按 runId 与抽屉开启触发重新查询历史记录，避免首次组合时日志刚落盘导致按钮缺失
    val historyRecord: PhoneAutomationTaskRecord? = remember(data.runId, openDrawerTab) {
        data.runId?.let { id ->
            runCatching { PhoneAutomationTaskLogStore.getInstance(context).findTask(id) }.getOrNull()
        }
    }

    val (statusLabel, statusIcon, badgeBg, badgeFg) = when {
        data.isVerified -> Quad(
            stringResource(R.string.screen_control_verified),
            Icons.Filled.CheckCircle,
            tokens.colors.successContainer,
            tokens.colors.success,
        )
        data.isCancelled -> Quad(
            stringResource(R.string.screen_control_stopped),
            Icons.Filled.Cancel,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )
        data.isFailed -> Quad(
            stringResource(R.string.screen_control_failed),
            Icons.Filled.ErrorOutline,
            colors.errorContainer,
            colors.onErrorContainer,
        )
        else -> Quad(
            stringResource(R.string.screen_control_unverified),
            Icons.Filled.WarningAmber,
            tokens.colors.warningContainer,
            tokens.colors.warning,
        )
    }

    val isHostedResult = data.screen.contains("虚拟") || data.screen.contains("小窗") || data.screen.contains("virtual", ignoreCase = true)
    val modeShort = stringResource(if (isHostedResult) R.string.screen_control_window else R.string.screen_control_primary)
    val appPkg = data.targetApp?.takeIf { it.contains('.') }
    val resolvedAppTitle = remember(data.targetApp) {
        resolveAppDisplayLabelFromPackage(context, data.targetApp) ?: "AI 控屏"
    }
    val appIconBmp = remember(appPkg) {
        appPkg?.let { VirtualDisplayAppCatalog.loadAppIconBitmap(context, it, 96) }
    }
    val cleanConclusion = remember(data.conclusion) {
        stripInlineTraceFromConclusion(data.conclusion)
    }
    val traceSegments = remember(data.recentTrace) {
        data.recentTrace?.split(" -> ")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    }
    val stepCountForBadge = historyRecord?.steps?.size?.takeIf { it > 0 } ?: traceSegments.size

    val cardBorderColor = when {
        data.isVerified -> tokens.colors.success.copy(alpha = if (isDark) 0.34f else 0.28f)
        data.isFailed -> colors.error.copy(alpha = 0.28f)
        else -> colors.outlineVariant.copy(alpha = 0.72f)
    }

    fun copySummaryToClipboard() {
        val text = if (historyRecord != null) {
            PhoneAutomationTaskLogStore.getInstance(context).formatRecordForCopy(historyRecord)
        } else {
            buildString {
                appendLine("AI 控屏结果 · $resolvedAppTitle ($statusLabel)")
                appendLine("方式：$modeShort")
                if (!data.intent.isNullOrBlank()) appendLine("目标：${data.intent}")
                appendLine("结论：$cleanConclusion")
                if (!data.lastVerifiedFact.isNullOrBlank()) appendLine("依据：${data.lastVerifiedFact}")
                if (!data.recentTrace.isNullOrBlank()) appendLine("轨迹：${data.recentTrace}")
            }.trim()
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("AI 控屏结果", text))
        copiedFeedback = true
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLowest,
        tonalElevation = if (isDark) 1.dp else 0.dp,
        shadowElevation = if (isDark) 0.dp else 1.dp,
        border = BorderStroke(0.85.dp, cardBorderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (appIconBmp != null) {
                        Image(appIconBmp, null, Modifier.fillMaxSize())
                    } else {
                        Icon(KiyoriSubagentIcons.ScreenControl, null, Modifier.size(22.dp), tint = colors.primary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(resolvedAppTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(shape = KiyoriUiShapes.small, color = badgeBg) {
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(statusIcon, null, Modifier.size(16.dp), tint = badgeFg)
                                Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = badgeFg)
                            }
                        }
                        Text(modeShort, modifier = Modifier.padding(vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                IconButton(onClick = ::copySummaryToClipboard) {
                    Icon(if (copiedFeedback) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        stringResource(if (copiedFeedback) R.string.screen_control_copied else R.string.screen_control_copy),
                        tint = if (copiedFeedback) tokens.colors.success else colors.onSurfaceVariant)
                }
            }
            val metrics = listOfNotNull(
                data.channel?.let { screenObservationLabel(it) },
                data.roundsUsed?.let { if (data.maxSteps != null) stringResource(R.string.screen_control_rounds, it, data.maxSteps) else stringResource(R.string.screen_control_round_count, it) },
                data.stepsExecuted?.let { stringResource(R.string.screen_control_actions, it) },
            )
            if (metrics.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    metrics.forEachIndexed { index, metric ->
                        if (index > 0) {
                            Text("·", style = MaterialTheme.typography.labelMedium, color = colors.outlineVariant)
                        }
                        Text(metric, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
            data.confirmedKeys?.let { keys ->
                val done = keys.substringBefore('/').toIntOrNull()
                val total = keys.substringAfter('/', "").toIntOrNull()
                if (total != null && total > 0 && done != null && done in 0..total) {
                    val progressTint = if (data.isVerified) tokens.colors.success else tokens.colors.warning
                    val progressTrack = if (data.isVerified) {
                        tokens.colors.successContainer.copy(alpha = if (isDark) 0.5f else 0.7f)
                    } else {
                        tokens.colors.warningContainer.copy(alpha = if (isDark) 0.5f else 0.7f)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.screen_control_keys, keys), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface)
                        LinearProgressIndicator(
                            progress = { done.toFloat() / total },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(KiyoriUiShapes.pill),
                            color = progressTint,
                            trackColor = progressTrack,
                            strokeCap = StrokeCap.Round,
                            drawStopIndicator = {},
                        )
                    }
                }
            }

            // 2. 简洁结论正文
            Text(
                text = cleanConclusion,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            // 3. 可见依据高亮条（左竖色条 + 柔和语义底色）
            if (!data.lastVerifiedFact.isNullOrBlank()) {
                val accent = if (data.isVerified) tokens.colors.success else colors.primary
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = if (isDark) 0.14f else 0.08f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(accent),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.screen_control_visible_fact),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = accent,
                            )
                            Text(
                                text = data.lastVerifiedFact,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (!data.nextAction.isNullOrBlank() && !data.isVerified) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = data.nextAction,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = { openDrawerTab = ResultDetailTab.EVIDENCE }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.screen_control_evidence))
                }
                if (stepCountForBadge > 0) {
                    FilledTonalButton(
                        onClick = { openDrawerTab = ResultDetailTab.STEPS },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        if (LocalDensity.current.fontScale <= 1.2f) {
                            Icon(Icons.AutoMirrored.Filled.FormatListBulleted, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.screen_control_steps, stepCountForBadge))
                    }
                }
            }
        }
    }

    val activeTab = openDrawerTab
    if (activeTab != null) {
        PhoneAutomationResultDetailDrawer(
            data = data,
            historyRecord = historyRecord,
            resolvedAppTitle = resolvedAppTitle,
            appIconBmp = appIconBmp,
            statusLabel = statusLabel,
            statusIcon = statusIcon,
            badgeBg = badgeBg,
            badgeFg = badgeFg,
            initialTab = activeTab,
            onCopyReport = ::copySummaryToClipboard,
            copiedFeedback = copiedFeedback,
            onDismiss = { openDrawerTab = null },
        )
    }
}

@Composable
private fun PhoneAutomationResultDetailDrawer(
    data: PhoneAutomationResultData,
    historyRecord: PhoneAutomationTaskRecord?,
    resolvedAppTitle: String,
    appIconBmp: androidx.compose.ui.graphics.ImageBitmap?,
    statusLabel: String,
    statusIcon: ImageVector,
    badgeBg: Color,
    badgeFg: Color,
    initialTab: ResultDetailTab,
    onCopyReport: () -> Unit,
    copiedFeedback: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = rememberKiyoriUiTokens()
    var selectedTab by rememberSaveable(data.runId, initialTab) { mutableStateOf(initialTab) }

    val recordedSteps = historyRecord?.steps.orEmpty()
    val traceSegments = remember(data.recentTrace) {
        data.recentTrace?.split(" -> ")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    }
    val stepBadgeCount = recordedSteps.size.takeIf { it > 0 } ?: traceSegments.size

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.66f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = resolvedAppTitle,
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
            headerAction = {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = badgeBg,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(statusIcon, contentDescription = null, tint = badgeFg, modifier = Modifier.size(12.dp))
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFg,
                        )
                    }
                }
            },
        ) {
            // 固定头部：应用概览 + 分段标签栏（操作步骤 | 核验依据）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.primaryContainer.copy(alpha = 0.48f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (appIconBmp != null) {
                            Image(bitmap = appIconBmp, contentDescription = null, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(
                                imageVector = KiyoriSubagentIcons.ScreenControl,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    Text(
                        text = buildString {
                            append(data.screen)
                            if (data.roundsUsed != null) {
                                append(" · ${data.roundsUsed}")
                                data.maxSteps?.let { append("/$it") }
                                append(" 轮")
                                data.stepsExecuted?.let { append(" · $it 次动作") }
                            } else if (data.stepsExecuted != null) {
                                append(" · ")
                                append(data.stepsExecuted)
                                if (data.maxSteps != null) append("/${data.maxSteps}")
                                append(" 步")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        ResultDetailTab.entries.forEach { tab ->
                            val active = tab == selectedTab
                            val tabLabel = if (tab == ResultDetailTab.STEPS && stepBadgeCount > 0) {
                                "${tab.label} ($stepBadgeCount)"
                            } else tab.label
                            Surface(
                                onClick = { selectedTab = tab },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) colors.surfaceContainerLowest else Color.Transparent,
                                shadowElevation = if (active) 1.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = tabLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) colors.onSurface else colors.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))

            // 动态填充剩余高度区域
            when (selectedTab) {
                ResultDetailTab.STEPS -> {
                    if (recordedSteps.isEmpty() && traceSegments.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "本次任务没有保存逐步明细记录",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    } else if (recordedSteps.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            itemsIndexed(
                                items = recordedSteps,
                                key = { _, step -> "${step.number}_${step.timestampMs}" },
                            ) { index, step ->
                                HistoryStepTimelineRow(
                                    step = step,
                                    isLast = index == recordedSteps.lastIndex,
                                    successColor = tokens.colors.success,
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(traceSegments) { idx, seg ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surfaceContainerLow,
                                    border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primary,
                                        )
                                        Text(
                                            text = seg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ResultDetailTab.EVIDENCE -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!data.lastVerifiedFact.isNullOrBlank()) {
                            item(key = "verified_fact_block") {
                                ResultSectionCard(
                                    title = stringResource(R.string.screen_control_visible_fact),
                                    body = data.lastVerifiedFact,
                                    accent = if (data.isVerified) tokens.colors.success else colors.primary,
                                )
                            }
                        }
                        item(key = "conclusion_block") {
                            ResultSectionCard(
                                title = "执行结论",
                                body = stripInlineTraceFromConclusion(data.conclusion),
                            )
                        }
                        if (!data.intent.isNullOrBlank()) {
                            item(key = "intent_block") {
                                ResultSectionCard(
                                    title = "任务目标",
                                    body = data.intent,
                                )
                            }
                        }
                        item(key = "meta_table") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainerLow,
                                border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    EvidenceKeyValueRow("核验状态", statusLabel)
                                    EvidenceKeyValueRow("执行屏幕", data.screen)
                                    if (!data.targetApp.isNullOrBlank()) {
                                        EvidenceKeyValueRow("目标应用", "$resolvedAppTitle (${data.targetApp})")
                                    }
                                    humanizeReasonCode(data.reasonCode)?.let {
                                        EvidenceKeyValueRow("原因说明", it)
                                    }
                                    if (!data.cleanup.isNullOrBlank()) {
                                        EvidenceKeyValueRow("环境清理", data.cleanup)
                                    }
                                    if (!data.runId.isNullOrBlank()) {
                                        EvidenceKeyValueRow("任务编号", data.runId.take(12))
                                    }
                                }
                            }
                        }
                        if (traceSegments.isNotEmpty()) {
                            item(key = "trace_chips") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.surfaceContainerLow,
                                    border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "最近动作轨迹",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurfaceVariant,
                                        )
                                        traceSegments.forEach { seg ->
                                            Text(
                                                text = "• $seg",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurface,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 固定底栏：复制完整报告 + 关闭
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = onCopyReport,
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, colors.outlineVariant.copy(alpha = 0.65f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (copiedFeedback) Icons.Filled.Check else Icons.Filled.ContentCopy,
                            contentDescription = null,
                            tint = if (copiedFeedback) tokens.colors.success else colors.onSurface,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (copiedFeedback) "已复制完整报告" else "复制完整报告",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (copiedFeedback) tokens.colors.success else colors.onSurface,
                        )
                    }
                }
                TextButton(
                    onClick = dismissDrawer,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text("关闭", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun HistoryStepTimelineRow(
    step: PhoneAutomationTaskStepRecord,
    isLast: Boolean,
    successColor: Color,
) {
    val colors = MaterialTheme.colorScheme
    val (tint, icon) = when (step.receipt) {
        ReceiptStatus.EFFECT_OBSERVED -> successColor to Icons.Filled.CheckCircle
        ReceiptStatus.ACCEPTED -> colors.primary to Icons.Filled.HourglassTop
        ReceiptStatus.OUTCOME_UNKNOWN, ReceiptStatus.NO_EFFECT -> colors.tertiary to Icons.Filled.WarningAmber
        null -> colors.onSurfaceVariant to Icons.Filled.Info
        else -> colors.error to Icons.Filled.ErrorOutline
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(20.dp),
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .padding(vertical = 3.dp)
                        .background(colors.outlineVariant.copy(alpha = 0.65f)),
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceContainerLow,
            border = BorderStroke(0.7.dp, colors.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 2.dp else 10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${step.number}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                    )
                    Text(text = step.title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                        modifier = Modifier.weight(1f))
                }
                Text(step.receiptLabel() + " · " + step.action, style = MaterialTheme.typography.labelMedium, color = tint)
                Text(step.timingLabel(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                if (step.message.isNotBlank()) {
                    Text(
                        text = step.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultSectionCard(
    title: String,
    body: String,
    accent: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent?.copy(alpha = 0.08f) ?: colors.surfaceContainerLow,
        border = BorderStroke(0.7.dp, accent?.copy(alpha = 0.28f) ?: colors.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent ?: colors.onSurfaceVariant,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
private fun EvidenceKeyValueRow(
    key: String,
    value: String,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
