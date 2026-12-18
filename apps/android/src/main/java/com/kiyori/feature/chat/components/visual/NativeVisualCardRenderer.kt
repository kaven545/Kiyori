package com.kiyori.feature.chat.components.visual

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerParseOutcome
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerParser
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerSpec
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualBody
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import kotlinx.coroutines.delay

/**
 * Injectable code-block visual renderer capability.
 * Only provided by AI chat message surfaces; generic Markdown outside AI chat keeps null
 * so arbitrary user/documentation Markdown never activates `kiyori-viz`.
 */
fun interface CodeBlockVisualRenderer {
    @Composable
    fun Render(
        nodeKey: String,
        rawJson: String,
        isClosed: Boolean,
        enableDialogs: Boolean,
        modifier: Modifier,
    )
}

val LocalCodeBlockVisualRenderer = compositionLocalOf<CodeBlockVisualRenderer?> { null }

/**
 * Default AI chat visual renderer implementation respecting the global visualAnswersEnabled flag.
 */
@Composable
fun rememberAiChatVisualBlockRenderer(visualAnswersEnabled: Boolean): CodeBlockVisualRenderer {
    return remember(visualAnswersEnabled) {
        CodeBlockVisualRenderer { nodeKey, rawJson, isClosed, enableDialogs, modifier ->
            KiyoriVisualAnswerBlock(
                nodeKey = nodeKey,
                rawJson = rawJson,
                isClosed = isClosed,
                visualAnswersEnabled = visualAnswersEnabled,
                enableDialogs = enableDialogs,
                modifier = modifier,
            )
        }
    }
}

private enum class VisualViewMode { VISUAL, DATA, SUMMARY }

@Composable
fun KiyoriVisualAnswerBlock(
    nodeKey: String,
    rawJson: String,
    isClosed: Boolean,
    visualAnswersEnabled: Boolean,
    enableDialogs: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val context = LocalContext.current

    // 1. Streaming unclosed block -> calm native placeholder (never streams raw JSON!)
    if (!isClosed) {
        Surface(
            modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
            shape = KiyoriUiShapes.card,
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.visual_preparing_chart),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    // 2. Closed block -> validate strictly once per (nodeKey, rawJson)
    val outcome = remember(nodeKey, rawJson) { VisualAnswerParser.parse(rawJson) }

    when (outcome) {
        is VisualAnswerParseOutcome.UnsupportedVersion -> {
            VisualFallbackCard(
                title = stringResource(R.string.visual_unsupported_version_title),
                reason = stringResource(R.string.visual_unsupported_version_desc, outcome.version),
                rawJson = rawJson,
                enableDialogs = enableDialogs,
                modifier = modifier,
            )
        }

        is VisualAnswerParseOutcome.Invalid -> {
            VisualFallbackCard(
                title = stringResource(R.string.visual_invalid_data_title),
                reason = outcome.reason,
                rawJson = rawJson,
                enableDialogs = enableDialogs,
                modifier = modifier,
            )
        }

        is VisualAnswerParseOutcome.Ready -> {
            val spec = outcome.spec
            // Global switch OFF -> show clean read-only text summary without mounting interactive graphics
            if (!visualAnswersEnabled) {
                VisualDisabledSummaryCard(spec = spec, modifier = modifier)
                return
            }

            var viewMode by remember(nodeKey, spec.id) { mutableStateOf(VisualViewMode.VISUAL) }
            var showFullscreen by remember(nodeKey, spec.id) { mutableStateOf(false) }
            var copiedFeedback by remember(nodeKey, spec.id) { mutableStateOf(false) }

            LaunchedEffect(copiedFeedback) {
                if (copiedFeedback) {
                    delay(1500)
                    copiedFeedback = false
                }
            }

            Surface(
                modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header row: title + provenance badge + view switch / copy / fullscreen
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoGraph,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = spec.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    shape = KiyoriUiShapes.pill,
                                    color = colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = spec.basis.zhLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }

                        if (enableDialogs) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        viewMode =
                                            when (viewMode) {
                                                VisualViewMode.VISUAL -> VisualViewMode.DATA
                                                VisualViewMode.DATA -> VisualViewMode.SUMMARY
                                                VisualViewMode.SUMMARY -> VisualViewMode.VISUAL
                                            }
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector =
                                            when (viewMode) {
                                                VisualViewMode.VISUAL -> Icons.Outlined.TableChart
                                                VisualViewMode.DATA -> Icons.Outlined.ViewAgenda
                                                VisualViewMode.SUMMARY -> Icons.Outlined.AutoGraph
                                            },
                                        contentDescription = stringResource(R.string.visual_switch_view),
                                        tint = if (viewMode != VisualViewMode.VISUAL) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val readable =
                                            VisualAnswerTextExtractor.formatVisualFenceAsReadableText(
                                                rawJson = rawJson,
                                                markdownTables = true,
                                            ).ifBlank { "${spec.title}\n${spec.summary}" }
                                        context.copyPlainTextToClipboard("Kiyori visual data", readable)
                                        copiedFeedback = true
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                                        contentDescription = stringResource(R.string.copy),
                                        tint = if (copiedFeedback) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { showFullscreen = true },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Fullscreen,
                                        contentDescription = stringResource(R.string.visual_fullscreen),
                                        tint = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    Box(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                    ) {
                        when (viewMode) {
                            VisualViewMode.VISUAL -> {
                                RenderVisualBody(
                                    nodeKey = nodeKey,
                                    spec = spec,
                                    isFullscreen = false,
                                )
                            }
                            VisualViewMode.DATA -> {
                                val readable =
                                    remember(rawJson) {
                                        VisualAnswerTextExtractor.formatVisualFenceAsReadableText(
                                            rawJson = rawJson,
                                            markdownTables = true,
                                        ).ifBlank { spec.summary }
                                    }
                                SelectionContainer {
                                    Text(
                                        text = readable,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = colorScheme.onSurface,
                                    )
                                }
                            }
                            VisualViewMode.SUMMARY -> {
                                SelectionContainer {
                                    Text(
                                        text = spec.summary.ifBlank { spec.title },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    if (spec.summary.isNotBlank() && viewMode == VisualViewMode.VISUAL && spec.body !is VisualBody.CalloutCard) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                        Text(
                            text = spec.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }

            if (showFullscreen && enableDialogs) {
                Dialog(
                    onDismissRequest = { showFullscreen = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = colorScheme.surface) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = spec.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface,
                                    )
                                    Text(
                                        text = spec.basis.zhLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { showFullscreen = false }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.close),
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RenderVisualBody(
                                    nodeKey = "$nodeKey-fs",
                                    spec = spec,
                                    isFullscreen = true,
                                )
                                if (spec.summary.isNotBlank()) {
                                    Text(
                                        text = spec.summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant,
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
private fun RenderVisualBody(
    nodeKey: String,
    spec: VisualAnswerSpec,
    isFullscreen: Boolean,
) {
    when (val body = spec.body) {
        is VisualBody.MetricsGrid -> MetricsGridView(body)
        is VisualBody.ComparisonMatrix -> ComparisonMatrixView(body)
        is VisualBody.TradeoffCard -> TradeoffCardView(body)
        is VisualBody.ChecklistCard -> ChecklistCardView(nodeKey = "$nodeKey-${spec.id}", body = body)
        is VisualBody.CalloutCard -> CalloutCardView(body)
        is VisualBody.Timeline -> {
            if (body.spans.isNotEmpty()) {
                TimelineSpansChartView(body)
            } else {
                TimelineStepsView(body)
            }
        }
        is VisualBody.BarChart -> InteractiveBarChartView(body, isFullscreen = isFullscreen)
        is VisualBody.LineChart -> InteractiveLineChartView(body, isFullscreen = isFullscreen)
        is VisualBody.PieChart -> InteractivePieChartView(body)
        is VisualBody.ScatterPlot -> InteractiveScatterPlotView(body)
        is VisualBody.Heatmap -> InteractiveHeatmapView(body)
        is VisualBody.Graph -> InteractiveGraphView(body)
        is VisualBody.WeightedMixCalculator -> WeightedMixCalculatorView(body)
        is VisualBody.FormulaCalculator -> FormulaCalculatorView(body)
        is VisualBody.CubeSliceGeometry -> CubeSliceGeometryView(body)
        is VisualBody.GridPathfinder -> GridPathfinderView(body)
    }
}

@Composable
private fun VisualDisabledSummaryCard(
    spec: VisualAnswerSpec,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = KiyoriUiShapes.control,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${spec.title} · ${spec.basis.zhLabel}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurface,
            )
            if (spec.summary.isNotBlank()) {
                Text(
                    text = spec.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.visual_disabled_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun VisualFallbackCard(
    title: String,
    reason: String,
    rawJson: String,
    enableDialogs: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    var showRaw by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = KiyoriUiShapes.control,
        color = colorScheme.errorContainer.copy(alpha = 0.22f),
        border = BorderStroke(0.75.dp, colorScheme.error.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                if (enableDialogs && rawJson.isNotBlank()) {
                    TextButton(onClick = { showRaw = !showRaw }) {
                        Text(
                            text = stringResource(if (showRaw) R.string.common_collapse else R.string.visual_view_declaration),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
            if (showRaw) {
                SelectionContainer {
                    Text(
                        text = rawJson.take(4096),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surface, KiyoriUiShapes.small)
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}

// ========== Structured Native Cards ==========

@Composable
private fun MetricsGridView(body: VisualBody.MetricsGrid) {
    val colorScheme = MaterialTheme.colorScheme
    val positiveColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val rows = body.items.chunked(2)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { item ->
                    val deltaColor =
                        when (item.tone) {
                            "positive", "up", "good" -> positiveColor
                            "negative", "down", "bad" -> colorScheme.error
                            else -> colorScheme.onSurfaceVariant
                        }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                        color = colorScheme.surface,
                        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.value,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!item.delta.isNullOrBlank()) {
                                Surface(
                                    shape = KiyoriUiShapes.pill,
                                    color = deltaColor.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        text = item.delta,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = deltaColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (row.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ComparisonMatrixView(body: VisualBody.ComparisonMatrix) {
    val colorScheme = MaterialTheme.colorScheme
    val hScroll = rememberScrollState()
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .ownAiContentHorizontalGestureOnTouch(
                    owner = horizontalGestureOwner,
                    enabled = hScroll.maxValue > 0,
                )
                .horizontalScroll(hScroll),
        ) {
            // Header Row
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.width(96.dp).padding(vertical = 8.dp, horizontal = 6.dp)) {
                    Text(
                        text = stringResource(R.string.visual_comparison_metric),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                body.columns.forEachIndexed { colIdx, colName ->
                    val isRec = body.recommendedColumn == colIdx
                    Surface(
                        modifier = Modifier.width(116.dp),
                        shape = KiyoriUiShapes.small,
                        color = if (isRec) colorScheme.primaryContainer.copy(alpha = 0.72f) else colorScheme.surface,
                        border =
                            BorderStroke(
                                width = if (isRec) 1.dp else 0.75.dp,
                                color = if (isRec) colorScheme.primary.copy(alpha = 0.55f) else colorScheme.outlineVariant.copy(alpha = 0.45f),
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isRec) {
                                Icon(
                                    imageVector = Icons.Outlined.Star,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = colName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isRec) colorScheme.onPrimaryContainer else colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            body.rows.forEachIndexed { rowIdx, row ->
                Row(
                    modifier = Modifier.padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.width(96.dp).padding(horizontal = 6.dp, vertical = 6.dp)) {
                        Text(
                            text = row.metric,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                    row.values.forEachIndexed { colIdx, cellVal ->
                        val isRec = body.recommendedColumn == colIdx
                        Surface(
                            modifier = Modifier.width(116.dp),
                            shape = KiyoriUiShapes.extraSmall,
                            color =
                                when {
                                    isRec -> colorScheme.primaryContainer.copy(alpha = 0.25f)
                                    rowIdx % 2 == 0 -> colorScheme.surface
                                    else -> colorScheme.surfaceContainerLowest
                                },
                        ) {
                            Text(
                                text = cellVal,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isRec) FontWeight.Medium else FontWeight.Normal,
                                color = colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }

        if (!body.verdict.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = colorScheme.primaryContainer.copy(alpha = 0.45f),
            ) {
                Text(
                    text = body.verdict,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun TradeoffCardView(body: VisualBody.TradeoffCard) {
    val colorScheme = MaterialTheme.colorScheme
    val proColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val conColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.ORANGE)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (body.pros.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = proColor.copy(alpha = 0.10f),
                border = BorderStroke(0.75.dp, proColor.copy(alpha = 0.30f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = proColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.visual_tradeoff_pros),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = proColor,
                        )
                    }
                    body.pros.forEach { pro ->
                        Text(
                            text = "• $pro",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (body.cons.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = conColor.copy(alpha = 0.10f),
                border = BorderStroke(0.75.dp, conColor.copy(alpha = 0.30f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = conColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.visual_tradeoff_cons),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = conColor,
                        )
                    }
                    body.cons.forEach { con ->
                        Text(
                            text = "• $con",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        if (!body.verdict.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = colorScheme.surface,
                border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = body.verdict,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun ChecklistCardView(
    nodeKey: String,
    body: VisualBody.ChecklistCard,
) {
    val colorScheme = MaterialTheme.colorScheme
    val checkedMap = remember(nodeKey) {
        mutableStateMapOf<String, Boolean>().apply {
            body.items.forEach { put(it.id, it.initialChecked) }
        }
    }
    val completed = body.items.count { checkedMap[it.id] == true }
    val progress = if (body.items.isNotEmpty()) completed.toFloat() / body.items.size.toFloat() else 0f

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.visual_checklist_progress, completed, body.items.size),
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${(progress * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.primary,
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
        )
        Spacer(modifier = Modifier.height(2.dp))
        body.items.forEach { item ->
            val isChecked = checkedMap[item.id] == true
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(KiyoriUiShapes.small)
                        .clickable { checkedMap[item.id] = !isChecked }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = isChecked,
                    onCheckedChange = null,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (isChecked) colorScheme.onSurfaceVariant else colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun CalloutCardView(body: VisualBody.CalloutCard) {
    val colorScheme = MaterialTheme.colorScheme
    val (accent, icon) =
        when (body.tone) {
            "success" -> kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN) to Icons.Outlined.CheckCircle
            "warning" -> kiyoriSemanticAccentColor(KiyoriSemanticTone.ORANGE) to Icons.Outlined.WarningAmber
            "tip" -> kiyoriSemanticAccentColor(KiyoriSemanticTone.PURPLE) to Icons.Outlined.Lightbulb
            else -> colorScheme.primary to Icons.Outlined.Info
        }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.08f), KiyoriUiShapes.control)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp).padding(top = 2.dp),
        )
        SelectionContainer {
            Text(
                text = body.body,
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun TimelineStepsView(body: VisualBody.Timeline) {
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val doneColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        body.steps.forEachIndexed { idx, step ->
            var expanded by remember(idx) { mutableStateOf(step.status == "active" || idx == 0) }
            val dotColor =
                when (step.status) {
                    "done", "completed" -> doneColor
                    "active", "current" -> colorScheme.primary
                    else -> colorScheme.outlineVariant
                }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.control)
                    .clickable(enabled = step.detail.isNotBlank()) { expanded = !expanded },
                shape = KiyoriUiShapes.control,
                color = colorScheme.surface,
                border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.size(10.dp).background(dotColor, CircleShape))
                        Surface(
                            shape = KiyoriUiShapes.extraSmall,
                            color = dotColor.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = step.badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = dotColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (step.subtitle.isNotBlank()) {
                        Text(
                            text = step.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 18.dp),
                        )
                    }
                    if (step.detail.isNotBlank()) {
                        AnimatedVisibility(
                            visible = expanded,
                            enter = expandVertically(KiyoriMotion.spatialSpringSpec(reducedMotion)) + fadeIn(),
                            exit = shrinkVertically(KiyoriMotion.spatialSpringSpec(reducedMotion)) + fadeOut(),
                        ) {
                            Text(
                                text = step.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurface.copy(alpha = 0.85f),
                                modifier = Modifier.padding(start = 18.dp, top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
