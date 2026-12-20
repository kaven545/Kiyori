package com.kiyori.feature.chat.components.part

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.extensions.plugins.visualanswer.ToolPreview
import com.kiyori.ui.common.markdown.PooledImageRenderer

/**
 * Bounded LRU store preserving manual expand/collapse state across dynamic-to-static
 * stream handover and node rebuilds (fixes B04).
 */
internal object TraceGroupExpansionStore {
    private const val MAX_ENTRIES = 160
    private val lock = Any()
    private val overrides =
        object : LinkedHashMap<String, Boolean>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
                return size > MAX_ENTRIES
            }
        }

    fun get(key: String): Boolean? = synchronized(lock) { overrides[key] }

    fun put(key: String, expanded: Boolean) {
        synchronized(lock) {
            overrides[key] = expanded
        }
    }
}

/**
 * L0 Process Summary Pill shown at the head of a grouped think/tool execution trace.
 */
@Composable
internal fun ExecutionTraceSummaryPill(
    summary: ExecutionTraceSummary,
    isLiveStreaming: Boolean,
    expanded: Boolean,
    rotationDegrees: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val successColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val isActive = isLiveStreaming || summary.runningCount > 0

    val headlineText =
        buildTraceSummaryHeadline(
            summary = summary,
            isActive = isActive,
        )

    val expandSemantic =
        stringResource(if (expanded) R.string.common_collapse else R.string.common_expand)
    val completedSuccessCount =
        (summary.toolCallCount - summary.runningCount - summary.failedCount - summary.unknownCount)
            .coerceAtLeast(0)
    val hasFailures = summary.failedCount + summary.checkFailures > 0
    val showCounterPills = summary.toolCallCount >= 2 || (isActive && summary.toolCallCount > 0)

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(KiyoriUiShapes.control)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "$headlineText, $expandSemantic" },
        shape = KiyoriUiShapes.control,
        color =
            when {
                hasFailures && !isActive -> colorScheme.errorContainer.copy(alpha = 0.14f)
                isActive -> colorScheme.primaryContainer.copy(alpha = 0.16f)
                else -> colorScheme.surfaceContainerLowest
            },
        border =
            BorderStroke(
                width = 0.75.dp,
                color =
                    when {
                        hasFailures -> colorScheme.error.copy(alpha = 0.35f)
                        isActive -> colorScheme.primary.copy(alpha = 0.35f)
                        else -> colorScheme.outlineVariant.copy(alpha = 0.32f)
                    },
            ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                isActive -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = colorScheme.primary,
                    )
                }
                hasFailures -> {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }
                summary.unknownCount + summary.reviewCount > 0 -> {
                    Icon(
                        imageVector = Icons.Outlined.HelpOutline,
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
                summary.toolCallCount > 0 || summary.orphanResultCount > 0 -> {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = successColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                else -> {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            AnimatedContent(
                targetState = headlineText,
                transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
                modifier = Modifier.weight(1f),
                label = "traceSummaryHeadline",
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color =
                        if (hasFailures && !isActive) {
                            colorScheme.error
                        } else {
                            colorScheme.onSurface.copy(alpha = 0.86f)
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (showCounterPills || (!isActive && summary.totalDurationMs > 0L)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (showCounterPills && completedSuccessCount > 0) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = successColor.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "✓ $completedSuccessCount",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = successColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (showCounterPills && summary.failedCount > 0) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = colorScheme.errorContainer.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = "! ${summary.failedCount}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (!isActive && summary.totalDurationMs > 0L) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = formatToolDuration(summary.totalDurationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier =
                    Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = rotationDegrees() },
            )
        }
    }
}

@Composable
private fun buildTraceSummaryHeadline(
    summary: ExecutionTraceSummary,
    isActive: Boolean,
): String {
    if (isActive && !summary.activeStepTitle.isNullOrBlank()) {
        val title = summary.activeMemoryTitle?.let { stringResource(it) } ?: summary.activeStepTitle
        return stringResource(R.string.trace_summary_active_step, title)
    }
    val base =
        when {
            summary.toolCallCount > 0 && summary.hasThinking ->
                stringResource(R.string.thinking_tools_group_title_with_count, summary.toolCallCount)
            summary.toolCallCount > 0 ->
                stringResource(R.string.tools_group_title_with_count, summary.toolCallCount)
            summary.orphanResultCount > 0 ->
                stringResource(R.string.trace_summary_orphan_results, summary.orphanResultCount)
            summary.hasThinking ->
                stringResource(R.string.thinking_process)
            else ->
                stringResource(R.string.trace_summary_default)
        }
    val failures = if (summary.failedCount > 0) stringResource(R.string.trace_summary_failed_suffix, summary.failedCount) else null
    val checks = if (summary.checkFailures > 0) stringResource(R.string.trace_smoke_failures, summary.checkFailures) else null
    val review = if (summary.reviewCount > 0) stringResource(R.string.trace_smoke_review, summary.reviewCount) else null
    val unknown = if (summary.unknownCount > 0) stringResource(R.string.trace_summary_unknown_suffix, summary.unknownCount) else null
    return listOfNotNull(base, failures, checks, review, unknown).joinToString(" · ")
}

/**
 * L1 Unified Paired Tool Step Card merging `<tool>` and `<tool_result>` into a single calm,
 * inspectable timeline card (fixes BUG-07 & A06).
 */
@Composable
internal fun PairedToolStepCard(
    step: ExecutionTraceEntry.PairedToolStep,
    enableDialogs: Boolean,
    textColor: Color,
    renderSpecializedResult: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val successColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val stepTitle = step.memoryTitleResource()?.let { stringResource(it) } ?: step.localizedTitle
    var showInspector by remember(step.stableKey) { mutableStateOf(false) }

    val indicator = when {
        step.hasConflict -> ToolStepStatus.UNKNOWN
        step.assessment?.failed == true -> ToolStepStatus.FAILED
        step.assessment?.needsReview == true -> ToolStepStatus.UNKNOWN
        else -> step.status
    }
    val note = when {
        step.hasConflict -> stringResource(R.string.trace_smoke_conflict)
        step.linkedByName -> stringResource(R.string.trace_smoke_legacy_link)
        else -> null
    }
    val preview = step.assessment?.label() ?:
        remember(step.resultContent, step.status) {
            val content = step.resultContent.orEmpty().trim()
            if (content.isEmpty()) {
                ""
            } else {
                ToolPreview.compact(content, 110)
            }
        }

    val resultPreviewLine = listOfNotNull(note, preview.takeIf { it.isNotBlank() }).joinToString(" · ")
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.control)
                    .clickable(enabled = enableDialogs, role = Role.Button) {
                        showInspector = true
                    },
            shape = KiyoriUiShapes.control,
            color =
                if (indicator == ToolStepStatus.FAILED) {
                    colorScheme.errorContainer.copy(alpha = 0.22f)
                } else {
                    colorScheme.surfaceContainerLowest
                },
            border =
                BorderStroke(
                    width = 0.75.dp,
                    color =
                        if (indicator == ToolStepStatus.FAILED) {
                            colorScheme.error.copy(alpha = 0.40f)
                        } else {
                            colorScheme.outlineVariant.copy(alpha = 0.45f)
                        },
                ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    when (indicator) {
                        ToolStepStatus.RUNNING -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.6.dp,
                                color = colorScheme.primary,
                            )
                        }
                        ToolStepStatus.SUCCESS -> {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = stringResource(R.string.success),
                                tint = successColor,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        ToolStepStatus.FAILED -> {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = stringResource(R.string.failed),
                                tint = colorScheme.error,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        ToolStepStatus.UNKNOWN -> {
                            Icon(
                                imageVector = Icons.Outlined.HelpOutline,
                                contentDescription = stringResource(R.string.tool_status_unknown),
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }

                    Icon(
                        imageVector = Icons.Outlined.Build,
                        contentDescription = null,
                        tint = colorScheme.primary.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp),
                    )

                    Text(
                        text = if (step.assessment != null) stringResource(R.string.trace_smoke_title) else stepTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (step.conciseParamSummary.isNotBlank()) {
                        Text(
                            text = step.conciseParamSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = textColor.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    step.durationMs?.let { elapsed ->
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = colorScheme.surfaceContainerHigh.copy(alpha = 0.75f),
                        ) {
                            Text(
                                text = formatToolDuration(elapsed),
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }

                    if (enableDialogs) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                if (resultPreviewLine.isNotBlank() && (!step.isSpecializedResult || note != null)) {
                    Text(
                        text = resultPreviewLine,
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (indicator == ToolStepStatus.FAILED) {
                                colorScheme.error
                            } else {
                                colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                            },
                        maxLines = if (step.assessment != null || note != null) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 22.dp),
                    )
                }
            }
        }

        // Specialized rich result card (Search / Weather / Diff / Screen Control / Subagent) mounted ONCE inline
        if (renderSpecializedResult != null) {
            renderSpecializedResult()
        }

        // Render media links returned by tool result directly below step card
        if (step.resultImageIds.isNotEmpty() && renderSpecializedResult == null) {
            step.resultImageIds.forEach { imageId ->
                key(imageId) {
                    PooledImageRenderer(imageId = imageId, enableDialogs = enableDialogs)
                }
            }
        }
    }

    if (showInspector && enableDialogs) {
        val combinedRawXml =
            buildString {
                if (step.rawToolXml.isNotBlank()) appendLine(step.rawToolXml)
                if (!step.rawResultXml.isNullOrBlank()) append(step.rawResultXml)
            }.trim()
        ToolExecutionInspectorDrawer(
            title = stepTitle,
            rawToolName = step.displayToolName,
            status = step.status,
            parsedParams = step.parsedParams,
            rawParamsText = step.rawToolXml,
            resultText = step.resultContent,
            rawXmlText = combinedRawXml,
            durationMs = step.durationMs,
            onDismiss = { showInspector = false },
        )
    }
}

internal fun formatToolDuration(durationMs: Long): String {
    val safe = durationMs.coerceAtLeast(0L)
    return when {
        safe < 1L -> "<1ms"
        safe < 1_000L -> "${safe}ms"
        safe < 60_000L -> String.format(java.util.Locale.US, "%.1fs", safe / 1000.0)
        else -> {
            val minutes = safe / 60_000L
            val seconds = (safe % 60_000L) / 1_000L
            "${minutes}m ${seconds}s"
        }
    }
}
