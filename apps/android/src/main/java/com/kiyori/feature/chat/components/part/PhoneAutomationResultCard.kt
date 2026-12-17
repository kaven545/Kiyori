package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskRecord
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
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

    fun normalizeExplicitStatus(rawStatus: String?): String {
        return when (rawStatus?.trim()?.lowercase()) {
            "verified" -> "verified"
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
            val v2 = data?.optJSONObject("automationV2") ?: root.optJSONObject("automationV2")
            if (v2 != null) {
                val status = normalizeExplicitStatus(v2.optString("status"))
                return PhoneAutomationResultData(
                    toolName = toolName,
                    runId = v2.optString("runId").takeIf { it.isNotBlank() } ?: data?.optString("runId")?.takeIf { it.isNotBlank() },
                    status = status,
                    screen = v2.optString("screen").ifBlank { "手机屏幕" },
                    targetApp = v2.optString("targetApp").takeIf { it.isNotBlank() },
                    intent = v2.optString("intent").takeIf { it.isNotBlank() },
                    conclusion = v2.optString("conclusion").ifBlank { root.optString("message").ifBlank { trimmed.take(200) } },
                    lastVerifiedFact = v2.optString("lastVerifiedFact").takeIf { it.isNotBlank() },
                    reasonCode = v2.optString("reasonCode").takeIf { it.isNotBlank() },
                    nextAction = v2.optString("nextAction").takeIf { it.isNotBlank() },
                    cleanup = v2.optString("cleanup").takeIf { it.isNotBlank() },
                    stepsExecuted = v2.optString("stepsExecuted").toIntOrNull() ?: data?.optInt("steps", -1)?.takeIf { it >= 0 },
                    maxSteps = v2.optString("maxSteps").toIntOrNull(),
                    recentTrace = v2.optString("recentTrace").takeIf { it.isNotBlank() },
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
                    status = normalizeExplicitStatus(explicitStatus),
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
                )
            }
        }
    }

    // 2. 解析 AutomationExecutionResult.toString() 或紧凑纯文本格式
    val v2Block = parseIndentedSection(trimmed, "Automation V2:")
    if (v2Block.isNotEmpty()) {
        val status = normalizeExplicitStatus(v2Block["status"])
        return PhoneAutomationResultData(
            toolName = toolName,
            runId = v2Block["runId"] ?: extractKeyValue(trimmed, "RunId:"),
            status = status,
            screen = v2Block["screen"] ?: "手机屏幕",
            targetApp = v2Block["targetApp"],
            intent = v2Block["intent"],
            conclusion = v2Block["conclusion"] ?: extractKeyValue(trimmed, "结论：") ?: extractKeyValue(trimmed, "Error Message:") ?: trimmed.take(200),
            lastVerifiedFact = v2Block["lastVerifiedFact"],
            reasonCode = v2Block["reasonCode"],
            nextAction = v2Block["nextAction"],
            cleanup = v2Block["cleanup"],
            stepsExecuted = v2Block["stepsExecuted"]?.toIntOrNull(),
            maxSteps = v2Block["maxSteps"]?.toIntOrNull(),
            recentTrace = v2Block["recentTrace"] ?: extractKeyValue(trimmed, "最近轨迹："),
        )
    }

    // 3. 兼容旧版纯文本摘要（仅当文本中明确写明状态为 verified/cancelled/failed 时才采信，缺省统一为 unverified）
    val finalMsg = extractKeyValue(trimmed, "结论：")
        ?: extractKeyValue(trimmed, "Final message:")
        ?: extractKeyValue(trimmed, "Error Message:")
        ?: trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.take(220)
        ?: return null
    val stepsMatch = Regex("""(?:Steps executed:|步数：)\s*(\d+)\s*/\s*(\d+)""").find(trimmed)
    val explicitTextStatus = extractInlineStatus(trimmed)
    return PhoneAutomationResultData(
        toolName = toolName,
        runId = extractKeyValue(trimmed, "RunId:"),
        status = normalizeExplicitStatus(explicitTextStatus),
        screen = extractKeyValue(trimmed, "屏幕：") ?: extractKeyValue(trimmed, "Screen:") ?: "手机屏幕",
        targetApp = extractKeyValue(trimmed, "目标应用："),
        intent = extractKeyValue(trimmed, "任务：") ?: extractKeyValue(trimmed, "Intent:"),
        conclusion = finalMsg,
        lastVerifiedFact = extractKeyValue(trimmed, "可见依据："),
        reasonCode = extractKeyValue(trimmed, "原因码："),
        nextAction = extractKeyValue(trimmed, "建议下一步："),
        cleanup = extractKeyValue(trimmed, "清理状态："),
        stepsExecuted = stepsMatch?.groupValues?.getOrNull(1)?.toIntOrNull(),
        maxSteps = stepsMatch?.groupValues?.getOrNull(2)?.toIntOrNull(),
        recentTrace = extractKeyValue(trimmed, "最近轨迹："),
    )
}

private fun extractInlineStatus(text: String): String? {
    val match = Regex("""(?:状态：|status\s*[:=]\s*)(verified|unverified|cancelled|canceled|failed)\b""", RegexOption.IGNORE_CASE)
        .find(text)
    return match?.groupValues?.getOrNull(1)
}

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
    val startIdx = lines.indexOfFirst { it.trim() == header }
    if (startIdx < 0) return emptyMap()
    val result = linkedMapOf<String, String>()
    for (i in (startIdx + 1) until lines.size) {
        val line = lines[i]
        if (line.isBlank() || !line.startsWith("  ")) break
        val sep = line.indexOf(':')
        if (sep > 0) {
            val k = line.substring(0, sep).trim()
            val v = line.substring(sep + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) result[k] = v
        }
    }
    return result
}

/**
 * 对话消息流内的手机自动化终态结果卡片（纯只读）：
 * - 清晰区分「已核验完成」「未确认完成」「已停止」「执行失败」；
 * - 展示目标应用、屏幕类型、执行步数、结论与可见依据；
 * - 提供「查看依据」详情弹窗与「查看步骤」只读历史步骤抽屉，绝不复活实时控制栏。
 */
@Composable
fun PhoneAutomationResultCard(
    data: PhoneAutomationResultData,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var showEvidenceDialog by remember { mutableStateOf(false) }
    var showStepsDrawer by remember { mutableStateOf(false) }

    // 按 runId 与抽屉开启触发重新查询历史记录，避免首次组合时日志刚落盘导致按钮缺失
    val historyRecord: PhoneAutomationTaskRecord? = remember(data.runId, showStepsDrawer, showEvidenceDialog) {
        data.runId?.let { id ->
            runCatching { PhoneAutomationTaskLogStore.getInstance(context).findTask(id) }.getOrNull()
        }
    }

    val (statusLabel, statusIcon, badgeBg, badgeFg) = when {
        data.isVerified -> Quad(
            "已核验完成",
            Icons.Filled.CheckCircle,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )
        data.isCancelled -> Quad(
            "已停止",
            Icons.Filled.Cancel,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )
        data.isFailed -> Quad(
            "执行失败",
            Icons.Filled.ErrorOutline,
            colors.errorContainer,
            colors.onErrorContainer,
        )
        else -> Quad(
            "未确认完成",
            Icons.Filled.WarningAmber,
            colors.tertiaryContainer,
            colors.onTertiaryContainer,
        )
    }

    val isHostedResult = data.screen.contains("虚拟") || data.screen.contains("小窗") || data.screen.contains("virtual", ignoreCase = true)
    val modeBadgeText = if (isHostedResult) "小窗接管" else "主屏接管"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLow,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 顶部状态与模式徽标行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Smartphone,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = data.targetApp?.takeIf { it.isNotBlank() } ?: "AI 控屏 · $modeBadgeText",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = colors.surfaceContainerHighest,
                ) {
                    Text(
                        text = modeBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = badgeBg,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = badgeFg,
                        )
                    }
                }
            }

            // 副标题：屏幕 + 步数
            val metaText = buildString {
                append(data.screen)
                if (data.stepsExecuted != null) {
                    append(" · ")
                    append(data.stepsExecuted)
                    if (data.maxSteps != null) append("/${data.maxSteps}")
                    append(" 步")
                }
            }
            Text(
                text = metaText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // 结论正文
            Text(
                text = data.conclusion,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )

            // 可见依据（若存在）
            if (!data.lastVerifiedFact.isNullOrBlank()) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = colors.surfaceContainerHighest.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "可见依据：${data.lastVerifiedFact}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            if (!data.nextAction.isNullOrBlank() && !data.isVerified) {
                Text(
                    text = data.nextAction,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 底部只读查看入口
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { showEvidenceDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("查看依据", style = MaterialTheme.typography.labelMedium)
                }
                if (historyRecord != null && historyRecord.steps.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(
                        onClick = { showStepsDrawer = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Filled.FormatListBulleted, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("查看步骤 (${historyRecord.steps.size})", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }

    if (showEvidenceDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showEvidenceDialog = false },
            title = { Text("手机自动化核验依据") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("状态：$statusLabel", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text("屏幕：${data.screen}", style = MaterialTheme.typography.bodySmall)
                    if (!data.targetApp.isNullOrBlank()) {
                        Text("目标应用：${data.targetApp}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!data.intent.isNullOrBlank()) {
                        Text("任务目标：${data.intent}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("执行结论：${data.conclusion}", style = MaterialTheme.typography.bodySmall)
                    if (!data.lastVerifiedFact.isNullOrBlank()) {
                        Text("可见证据：${data.lastVerifiedFact}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!data.reasonCode.isNullOrBlank()) {
                        Text("原因码：${data.reasonCode}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!data.recentTrace.isNullOrBlank()) {
                        Text("最近轨迹：${data.recentTrace}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!data.cleanup.isNullOrBlank()) {
                        Text("清理状态：${data.cleanup}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEvidenceDialog = false }) {
                    Text("关闭")
                }
            },
        )
    }

    if (showStepsDrawer && historyRecord != null) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { showStepsDrawer = false },
            partialVisibleFraction = 0.6f,
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "执行步骤记录（只读）",
                onClose = dismissDrawer,
                scrollableContent = false,
                compact = true,
                showScrollHandle = false,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${historyRecord.targetApp ?: "AI 控屏"} · 共 ${historyRecord.steps.size} 条记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HorizontalDivider(color = colors.outlineVariant)
                }
                if (historyRecord.steps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                    ) {
                        Text(
                            text = "暂无步骤记录",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(historyRecord.steps, key = { "${it.number}_${it.timestampMs}" }) { step ->
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = colors.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "第 ${step.number} 步 · ${step.title} (${step.action})",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    if (step.message.isNotBlank()) {
                                        Text(
                                            text = step.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
