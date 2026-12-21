package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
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

    val indicator = step.indicator()
    val note = when {
        step.hasConflict -> stringResource(R.string.trace_smoke_conflict)
        step.linkedByName -> stringResource(R.string.trace_smoke_legacy_link)
        else -> null
    }
    val preview = step.assessment?.label() ?:
        remember(step.resultContent, step.isSpecializedResult, note) {
            val content = step.resultContent.orEmpty()
            if (content.isEmpty() || (step.isSpecializedResult && note == null)) {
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
                            if (!enableDialogs || rememberKiyoriReducedMotion()) {
                                Icon(
                                    Icons.Outlined.Schedule,
                                    stringResource(R.string.execution_timeline_running),
                                    Modifier.size(15.dp),
                                    tint = colorScheme.primary,
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.6.dp,
                                    color = colorScheme.primary,
                                )
                            }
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
                                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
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
        val combinedRawXml = remember(step.rawToolXml, step.rawResultXml) {
            buildString {
                if (step.rawToolXml.isNotBlank()) appendLine(step.rawToolXml)
                if (!step.rawResultXml.isNullOrBlank()) append(step.rawResultXml)
            }.trim()
        }
        ToolExecutionInspectorDrawer(
            title = stepTitle,
            rawToolName = step.displayToolName,
            status = if (step.hasConflict) ToolStepStatus.UNKNOWN else step.status,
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
