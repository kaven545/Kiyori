package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.ConversationTurnGroup
import com.kiyori.data.agent.ConversationTurnStepEntity
import com.kiyori.data.agent.ConversationTurnStepView
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import java.util.Locale

@Composable
internal fun StatisticsSectionCard(content: @Composable ColumnScope.() -> Unit) {
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        shape = KiyoriUiShapes.groupCard,
        color = mistColors.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
internal fun StatisticsCompactRow(label: String, value: String, highlighted: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
internal fun TurnStepLedgerSection(
    turnGroups: List<ConversationTurnGroup>,
    expandedTurns: Set<Int>,
    expandedStepIds: Set<String>,
    showSummaryRow: Boolean,
    showEventSteps: Boolean,
    showContextDelta: Boolean,
    cumulativeContextMode: Boolean,
    onToggleTurn: (Int) -> Unit,
    onToggleStepDetail: (String) -> Unit,
    onToggleSummaryRow: () -> Unit,
    onToggleEventSteps: () -> Unit,
    onToggleContextDelta: () -> Unit,
    onSetCumulativeContext: (Boolean) -> Unit,
    onToggleExpandAll: () -> Unit,
) {
    val allExpanded = turnGroups.isNotEmpty() && expandedTurns.size >= turnGroups.size
    val mistColors = kiyoriMistBackdropColors()
    StatisticsSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "轮次与步骤账本",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (turnGroups.isEmpty()) {
                        "新对话回合将自动记录每轮每步的耗时、缓存命中与工具明细"
                    } else {
                        "${turnGroups.size} 轮 · 共 ${turnGroups.sumOf { it.steps.size }} 步"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (turnGroups.isNotEmpty()) {
                TextButton(
                    onClick = onToggleExpandAll,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                ) {
                    Icon(
                        imageVector = if (allExpanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (allExpanded) "收起全部" else "展开全部",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        if (turnGroups.isEmpty()) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = mistColors.sunkenFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
            ) {
                Text(
                    text = "当前对话暂无单步采样记录（历史对话仅保留上方汇总统计；继续发送消息后将按「第几轮 → 第几步」实时呈现）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LedgerFilterChip("合计行", showSummaryRow, onToggleSummaryRow)
                LedgerFilterChip("事件行", showEventSteps, onToggleEventSteps)
                LedgerFilterChip("上下文 +Δ", showContextDelta, onToggleContextDelta)
                LedgerFilterChip(
                    label = if (cumulativeContextMode) "口径：累计" else "口径：最新",
                    selected = cumulativeContextMode,
                    onClick = { onSetCumulativeContext(!cumulativeContextMode) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DurationLegendItem(Color(0xFF93C5FD), stringResource(R.string.subagent_first_token))
                DurationLegendItem(Color(0xFF3B82F6), stringResource(R.string.subagent_generation))
                DurationLegendItem(Color(0xFFF59E0B), stringResource(R.string.subagent_execution))
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                turnGroups.forEach { group ->
                    val isOpen = group.turnNumber in expandedTurns
                    TurnLedgerCard(
                        group = group,
                        expanded = isOpen,
                        expandedStepIds = expandedStepIds,
                        showContextDelta = showContextDelta,
                        cumulativeContextMode = cumulativeContextMode,
                        onToggleExpand = { onToggleTurn(group.turnNumber) },
                        onToggleStepDetail = onToggleStepDetail,
                    )
                }

                if (showSummaryRow) {
                    TurnLedgerSummaryRow(
                        turnGroups = turnGroups,
                        cumulativeContextMode = cumulativeContextMode,
                    )
                }
            }
        }
    }
}

@Composable
private fun TurnLedgerCard(
    group: ConversationTurnGroup,
    expanded: Boolean,
    expandedStepIds: Set<String>,
    showContextDelta: Boolean,
    cumulativeContextMode: Boolean,
    onToggleExpand: () -> Unit,
    onToggleStepDetail: (String) -> Unit,
) {
    val timeLabel = remember(group.startedAt) {
        java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(java.util.Date(group.startedAt))
    }
    val contextVal = if (cumulativeContextMode) group.cumulativeContextTokens else group.latestContextTokens
    val red = KiyoriSemanticTone.RED.resolveColors()
    val blue = KiyoriSemanticTone.BLUE.resolveColors()
    val mistColors = kiyoriMistBackdropColors()

    Surface(
        shape = KiyoriUiShapes.card,
        color = mistColors.sunkenFill,
        border = BorderStroke(
            width = if (group.failedToolCount > 0) 0.9.dp else KiyoriSurfaceTokens.outlineWidth,
            color = if (group.failedToolCount > 0) red.icon.copy(alpha = 0.45f) else mistColors.cardHairline,
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .clip(KiyoriUiShapes.extraSmall)
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "第 ${group.turnNumber} 轮",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = group.triggerPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (group.failedToolCount > 0 || group.toolCounts.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (group.failedToolCount > 0) {
                        Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.error) {
                            Text(
                                text = "失败 ${group.failedToolCount}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    group.toolCounts.take(6).forEach { (name, count) ->
                        Surface(
                            shape = KiyoriUiShapes.extraSmall,
                            color = blue.container.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = "$name ×$count",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = blue.icon,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (group.toolCounts.size > 6) {
                        Text(
                            text = "其他 ${group.toolCounts.size - 6} 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (group.totalToolChars > 0) {
                        Text(
                            text = "~${formatCompactCountK(group.totalToolChars.toLong())} 字符",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LedgerMiniMetric("上下文", formatCompactCountK(contextVal), Modifier.weight(1f))
                LedgerMiniMetric("输出", formatCompactCountK(group.totalOutputTokens), Modifier.weight(1f))
                LedgerMiniMetric(
                    "缓存命中",
                    group.cacheHitRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—",
                    Modifier.weight(1f),
                )
                LedgerMiniMetric(
                    "速度",
                    group.averageOutputSpeedTokPerSec?.let { String.format(Locale.US, "%.0f/s", it) } ?: "—",
                    Modifier.weight(1f),
                )
            }

            DurationBreakdownBar(
                ttftMs = group.totalFirstTokenLatencyMs ?: 0L,
                modelMs = group.totalModelDurationMs,
                toolMs = group.totalToolDurationMs,
                totalMs = group.totalDurationMs,
            )

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(color = mistColors.rowDivider)
                    group.steps.forEachIndexed { idx, stepView ->
                        TurnStepRowItem(
                            displayStepNumber = idx + 1,
                            stepView = stepView,
                            showContextDelta = showContextDelta,
                            detailExpanded = stepView.entity.stepId in expandedStepIds,
                            onToggleDetail = { onToggleStepDetail(stepView.entity.stepId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnStepRowItem(
    displayStepNumber: Int,
    stepView: ConversationTurnStepView,
    showContextDelta: Boolean,
    detailExpanded: Boolean,
    onToggleDetail: () -> Unit,
) {
    val entity = stepView.entity
    val hasFailure = entity.failedToolCount > 0 || entity.stepType == ConversationTurnStepEntity.STEP_TYPE_ERROR
    val red = KiyoriSemanticTone.RED.resolveColors()
    val green = KiyoriSemanticTone.GREEN.resolveColors()
    val blue = KiyoriSemanticTone.BLUE.resolveColors()
    val mistColors = kiyoriMistBackdropColors()
    val stepTime = remember(entity.startedAt) {
        java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(java.util.Date(entity.startedAt))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .width(2.dp)
                .height(34.dp)
                .clip(CircleShape)
                .background(if (hasFailure) red.icon else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        )
        Surface(
            onClick = onToggleDetail,
            shape = KiyoriUiShapes.small,
            color = if (hasFailure) red.container.copy(alpha = 0.35f) else mistColors.cardFill,
            modifier = Modifier.weight(1f),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "第 $displayStepNumber 步",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasFailure) red.icon else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stepTime,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasFailure) {
                        Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.error) {
                            Text(
                                text = "失败${if (entity.failedToolCount > 0) " ${entity.failedToolCount}" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (detailExpanded) "收起" else "详情",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                val leadTool = stepView.tools.firstOrNull()
                if (leadTool != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = leadTool.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = if (leadTool.success) blue.icon else red.icon,
                        )
                        val extraCount = if (stepView.tools.size > 1) " 等${stepView.tools.size}项" else ""
                        Text(
                            text = "${leadTool.brief.ifBlank { "${leadTool.chars} 字符" }}$extraCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = if (entity.stepType == ConversationTurnStepEntity.STEP_TYPE_COMPACTION) "压缩" else "回答",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = green.icon,
                        )
                        Text(
                            text = entity.answerPreview ?: entity.errorMessage ?: "模型输出完成",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                val ctxText = buildString {
                    append(formatCompactCountK(entity.contextTokens))
                    if (showContextDelta && stepView.contextDeltaTokens != null) {
                        val sign = if (stepView.contextDeltaTokens >= 0L) "+" else ""
                        append(" ($sign${formatCompactCountK(stepView.contextDeltaTokens)})")
                    }
                }
                val metricsLine = buildList {
                    add("文 $ctxText")
                    add("出 ${formatCompactCountK(entity.outputTokens)}")
                    stepView.cacheHitRate?.let { add("缓 ${String.format(Locale.US, "%.0f%%", it * 100.0)}") }
                    entity.firstTokenLatencyMs?.let { add("首 ${formatDurationMsShort(it)}") }
                    entity.outputSpeedTokPerSec?.let { add("${String.format(Locale.US, "%.0f", it)}t/s") }
                    if (entity.toolDurationMs > 0L) add("具 ${formatDurationMsShort(entity.toolDurationMs)}")
                }.joinToString(" · ")
                Text(
                    text = metricsLine,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                DurationBreakdownBar(
                    ttftMs = entity.firstTokenLatencyMs ?: 0L,
                    modelMs = entity.modelDurationMs,
                    toolMs = entity.toolDurationMs,
                    totalMs = entity.totalDurationMs,
                    compact = true,
                )

                AnimatedVisibility(visible = detailExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        HorizontalDivider(color = mistColors.rowDivider)
                        if (!entity.providerModel.isNullOrBlank()) {
                            Text(
                                text = "模型：${entity.providerModel}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (stepView.tools.isNotEmpty()) {
                            stepView.tools.forEach { t ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (t.success) Icons.Outlined.Check else Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (t.success) green.icon else red.icon,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = t.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = t.brief.ifBlank { "${t.chars} 字符" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        if (!entity.errorMessage.isNullOrBlank()) {
                            Text(
                                text = "错误：${entity.errorMessage}",
                                style = MaterialTheme.typography.labelSmall,
                                color = red.icon,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnLedgerSummaryRow(
    turnGroups: List<ConversationTurnGroup>,
    cumulativeContextMode: Boolean,
) {
    val totalSteps = turnGroups.sumOf { it.steps.size }
    val ctx = if (cumulativeContextMode) {
        turnGroups.sumOf { it.cumulativeContextTokens }
    } else {
        turnGroups.lastOrNull()?.latestContextTokens ?: 0L
    }
    val out = turnGroups.sumOf { it.totalOutputTokens }
    val cached = turnGroups.sumOf { it.totalCachedInputTokens }
    val cumCtx = turnGroups.sumOf { it.cumulativeContextTokens }
    val cacheRate = if (cumCtx > 0L) (cached.toDouble() / cumCtx.toDouble()).coerceIn(0.0, 1.0) else null
    val modelMs = turnGroups.sumOf { it.totalModelDurationMs }
    val toolMs = turnGroups.sumOf { it.totalToolDurationMs }
    val totalMs = turnGroups.sumOf { it.totalDurationMs }

    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "合计（${turnGroups.size} 轮 / $totalSteps 步）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = formatDurationMsShort(totalMs),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "上下文 ${formatCompactCountK(ctx)} · 输出 ${formatCompactCountK(out)} · 缓存 ${
                    cacheRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—"
                } · 模型 ${formatDurationMsShort(modelMs)} · 工具 ${formatDurationMsShort(toolMs)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DurationLegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DurationBreakdownBar(
    ttftMs: Long,
    modelMs: Long,
    toolMs: Long,
    totalMs: Long,
    compact: Boolean = false,
) {
    val safeTtft = ttftMs.coerceIn(0L, modelMs.coerceAtLeast(0L))
    val safeGen = (modelMs - safeTtft).coerceAtLeast(0L)
    val safeTool = toolMs.coerceAtLeast(0L)
    val denom = (safeTtft + safeGen + safeTool).coerceAtLeast(1L).toFloat()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(if (compact) 4.dp else 6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (safeTtft > 0L) {
                Box(
                    modifier = Modifier
                        .weight((safeTtft / denom).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(Color(0xFF93C5FD)),
                )
            }
            if (safeGen > 0L) {
                Box(
                    modifier = Modifier
                        .weight((safeGen / denom).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(Color(0xFF3B82F6)),
                )
            }
            if (safeTool > 0L) {
                Box(
                    modifier = Modifier
                        .weight((safeTool / denom).coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(Color(0xFFF59E0B)),
                )
            }
        }
        Text(
            text = formatDurationMsShort(totalMs),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (compact) FontWeight.Normal else FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 48.dp),
        )
    }
}

@Composable
private fun LedgerMiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LedgerFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.pill,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else mistColors.pillFill,
        border = BorderStroke(
            KiyoriSurfaceTokens.outlineWidth,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else mistColors.cardHairline,
        ),
        modifier = Modifier.defaultMinSize(minHeight = 34.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun formatCompactCountK(value: Long): String {
    val absVal = kotlin.math.abs(value)
    return when {
        absVal >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
        absVal >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> value.toString()
    }
}

internal fun formatDurationMsShort(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    return when {
        safe >= 60_000L -> String.format(Locale.US, "%.1f min", safe / 60_000.0)
        safe >= 1_000L -> String.format(Locale.US, "%.2f s", safe / 1_000.0)
        else -> "$safe ms"
    }
}
