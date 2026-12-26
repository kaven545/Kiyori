package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor

private val TRACE_HORIZONTAL_PADDING = 14.dp
private val TRACE_ORDINAL_BASE_WIDTH = 24.dp
private val TRACE_ROW_GAP = 8.dp
private val TRACE_STATUS_ICON_SIZE = 15.dp

/**
 * The chat owns vertical gestures. Rotating three bounded rows avoids a second vertical
 * scroll target and never composes rich XML in the main conversation.
 */
@Composable
internal fun ExecutionTracePanel(
    timeline: ExecutionTimeline?,
    expanded: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
    onDetails: (() -> Unit)?,
    traceOnly: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val lineHeight = 28.dp * scale
    val ordinalWidth = TRACE_ORDINAL_BASE_WIDTH * scale
    val detailLabel = stringResource(R.string.execution_timeline_details)
    val hasFailures = (timeline?.failures?.size ?: 0) > 0
    val dividerColor = colors.outlineVariant.copy(alpha = 0.36f)
    val railColor = colors.outlineVariant.copy(alpha = 0.55f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = com.kiyori.design.theme.kiyoriMistBackdropColors().cardFill,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (hasFailures) {
                colors.error.copy(alpha = 0.30f)
            } else {
                colors.outlineVariant.copy(alpha = 0.32f)
            },
        ),
    ) {
        Column {
            TraceSummaryBar(timeline, expanded, onToggle, onDetails)
            if (traceOnly && timeline != null) {
                Text("暂无回答正文", modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (expanded) {
                val rows = timeline?.preview.orEmpty()
                val open = if (onDetails != null) {
                    Modifier.clickable(role = Role.Button, onClickLabel = detailLabel, onClick = onDetails)
                } else {
                    Modifier
                }
                Column(Modifier.fillMaxWidth().then(open)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(lineHeight * TRACE_PREVIEW_ROWS)
                            .drawBehind {
                                // Hairline divider drawn in draw phase adds 0 px to layout height.
                                val stroke = 0.5.dp.toPx()
                                drawLine(
                                    color = dividerColor,
                                    start = Offset(0f, stroke * 0.5f),
                                    end = Offset(size.width, stroke * 0.5f),
                                    strokeWidth = stroke,
                                )
                                // Connect visible preview steps with a subtle segmented vertical timeline rail.
                                if (rows.size >= 2) {
                                    val rowH = lineHeight.toPx()
                                    val iconCenterX =
                                        TRACE_HORIZONTAL_PADDING.toPx() +
                                            ordinalWidth.toPx() +
                                            TRACE_ROW_GAP.toPx() +
                                            TRACE_STATUS_ICON_SIZE.toPx() * 0.5f
                                    val iconClearance = TRACE_STATUS_ICON_SIZE.toPx() * 0.5f + 2.dp.toPx()
                                    val railWidth = 1.dp.toPx()
                                    for (i in 0 until rows.lastIndex) {
                                        val startY = (i + 0.5f) * rowH + iconClearance
                                        val endY = (i + 1.5f) * rowH - iconClearance
                                        if (endY > startY) {
                                            drawLine(
                                                color = railColor,
                                                start = Offset(iconCenterX, startY),
                                                end = Offset(iconCenterX, endY),
                                                strokeWidth = railWidth,
                                            )
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = TRACE_HORIZONTAL_PADDING),
                    ) {
                        rows.forEach { entry ->
                            TracePreviewRow(
                                entry = entry,
                                ordinalWidth = ordinalWidth,
                                modifier = Modifier.height(lineHeight),
                            )
                        }
                        if (rows.size < TRACE_PREVIEW_ROWS) {
                            if (timeline == null && rows.isEmpty()) {
                                Box(
                                    Modifier.fillMaxWidth().height(lineHeight),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        stringResource(R.string.loading),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (TRACE_PREVIEW_ROWS > 1) {
                                    Spacer(Modifier.fillMaxWidth().height(lineHeight * (TRACE_PREVIEW_ROWS - 1)))
                                }
                            } else {
                                Spacer(
                                    Modifier.fillMaxWidth().height(lineHeight * (TRACE_PREVIEW_ROWS - rows.size)),
                                )
                            }
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp * scale)
                            .drawBehind {
                                val stroke = 0.5.dp.toPx()
                                drawLine(
                                    color = dividerColor,
                                    start = Offset(0f, stroke * 0.5f),
                                    end = Offset(size.width, stroke * 0.5f),
                                    strokeWidth = stroke,
                                )
                            }
                            .padding(horizontal = TRACE_HORIZONTAL_PADDING),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val summary = timeline?.summary
                        val stats = buildList {
                            if (timeline != null && timeline.successCount > 0) {
                                add(stringResource(R.string.execution_timeline_success, timeline.successCount))
                            }
                            if (summary != null && summary.runningCount > 0) {
                                add(stringResource(R.string.execution_timeline_running_count, summary.runningCount))
                            }
                            if (timeline != null && timeline.pendingCount > 0) {
                                add(stringResource(R.string.execution_timeline_pending_count, timeline.pendingCount))
                            }
                            if (summary != null && summary.totalDurationMs > 0) {
                                add(stringResource(R.string.execution_timeline_duration, formatToolDuration(summary.totalDurationMs)))
                            }
                        }
                        Text(
                            text = stats.joinToString(" · "),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (onDetails != null) {
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = colors.primaryContainer.copy(alpha = 0.42f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = detailLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        null,
                                        Modifier.size(16.dp),
                                        tint = colors.primary,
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

@Composable
internal fun TraceSummaryBar(
    timeline: ExecutionTimeline?,
    expanded: Boolean,
    onToggle: (() -> Unit)?,
    onDetails: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val heading = if (timeline == null) {
        stringResource(R.string.execution_timeline_title)
    } else {
        val calls = timeline.toolSteps
        val summary = timeline.summary
        when {
            calls == 0 -> stringResource(R.string.thinking_process)
            timeline.failures.isNotEmpty() -> "工具调用异常 · 共 $calls 次"
            timeline.pendingCount > 0 -> "结果待确认 · 共 $calls 次"
            summary.runningCount > 0 -> "工具执行中 · 共 $calls 次"
            else -> (if (summary.hasThinking) "思考 · " else "") + "$calls 次工具调用" +
                if (summary.totalDurationMs > 0) " · ${formatToolDuration(summary.totalDurationMs)}" else ""
        }
    }
    val action = stringResource(if (expanded) R.string.common_collapse else R.string.common_expand)
    val toggle = if (onToggle == null) Modifier else {
        Modifier.clickable(role = Role.Button, onClickLabel = action, onClick = onToggle)
    }
    val pending = timeline?.pendingCount ?: 0
    val failures = timeline?.failures?.size ?: 0
    val state = stringResource(
        if (expanded) R.string.execution_timeline_expanded else R.string.execution_timeline_collapsed,
    )
    Row(
        Modifier.fillMaxWidth().height(52.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).height(48.dp * scale).then(toggle)
                .semantics(mergeDescendants = true) { stateDescription = state }
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (onToggle != null) {
                Icon(
                    if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    null,
                    Modifier.size(18.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
            Text(
                heading,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (failures > 0) {
                val label = stringResource(R.string.trace_page_failed_only, failures)
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = colors.errorContainer.copy(alpha = 0.72f),
                ) {
                    Row(
                        Modifier.clearAndSetSemantics { contentDescription = label }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(14.dp), tint = colors.onErrorContainer)
                        Text(
                            text = failures.toString(),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onErrorContainer,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (pending > 0) {
                Icon(
                    Icons.AutoMirrored.Outlined.HelpOutline,
                    stringResource(R.string.execution_timeline_review),
                    Modifier.size(16.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
            if (!expanded && timeline != null && timeline.summary.runningCount > 0) {
                Icon(
                    Icons.Outlined.Schedule,
                    stringResource(R.string.execution_timeline_running_count, timeline.summary.runningCount),
                    Modifier.size(16.dp),
                    tint = colors.primary,
                )
            }
        }
        if (!expanded && onDetails != null) {
            IconButton(onClick = onDetails) {
                Icon(
                    Icons.AutoMirrored.Outlined.ListAlt,
                    stringResource(R.string.execution_timeline_details),
                    Modifier.size(20.dp),
                    tint = colors.primary,
                )
            }
        }
    }
}

@Composable
private fun TracePreviewRow(
    entry: TracePreviewItem,
    ordinalWidth: Dp,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val status = entry.status
    val label = when {
        entry.title == null -> stringResource(R.string.thinking_process)
        entry.smoke -> stringResource(R.string.trace_smoke_title)
        else -> entry.memoryTitle?.let { stringResource(it) } ?: entry.title
    }
    val description = when (status) {
        ToolStepStatus.RUNNING -> stringResource(R.string.execution_timeline_running)
        ToolStepStatus.SUCCESS -> stringResource(R.string.success)
        ToolStepStatus.FAILED -> stringResource(R.string.failed)
        ToolStepStatus.UNKNOWN -> stringResource(R.string.tool_status_unknown)
        null -> null
    }
    val icon = when (status) {
        ToolStepStatus.RUNNING -> Icons.Outlined.Schedule
        ToolStepStatus.SUCCESS -> Icons.Outlined.CheckCircle
        ToolStepStatus.FAILED -> Icons.Outlined.ErrorOutline
        ToolStepStatus.UNKNOWN -> Icons.AutoMirrored.Outlined.HelpOutline
        null -> Icons.Outlined.AutoAwesome
    }
    val tint = when (status) {
        ToolStepStatus.RUNNING -> colors.primary
        ToolStepStatus.SUCCESS -> kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
        ToolStepStatus.FAILED -> colors.error
        else -> colors.onSurfaceVariant
    }
    val titleColor = when (status) {
        ToolStepStatus.RUNNING -> colors.primary
        ToolStepStatus.FAILED -> colors.error
        ToolStepStatus.UNKNOWN -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    val fileColor = if (status == ToolStepStatus.FAILED) {
        colors.error.copy(alpha = 0.78f)
    } else {
        colors.onSurfaceVariant
    }
    val displayTitle = buildAnnotatedString {
        withStyle(
            SpanStyle(
                color = titleColor,
                fontWeight = if (status == ToolStepStatus.RUNNING || status == ToolStepStatus.FAILED) {
                    FontWeight.Medium
                } else {
                    FontWeight.Normal
                },
            ),
        ) {
            append(label)
        }
        if (entry.fileName != null) {
            withStyle(SpanStyle(color = fileColor)) {
                append(" · ")
                append(entry.fileName)
            }
        }
    }

    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TRACE_ROW_GAP),
    ) {
        Text(
            text = entry.ordinal.toString(),
            modifier = Modifier.width(ordinalWidth),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant.copy(alpha = 0.78f),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        Icon(icon, description, Modifier.size(TRACE_STATUS_ICON_SIZE), tint = tint)
        Text(
            text = displayTitle,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val trailing = when {
            status == ToolStepStatus.RUNNING -> description
            entry.durationMs != null -> formatToolDuration(entry.durationMs)
            else -> null
        }
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (status == ToolStepStatus.RUNNING) colors.primary else colors.onSurfaceVariant,
                fontWeight = if (status == ToolStepStatus.RUNNING) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
