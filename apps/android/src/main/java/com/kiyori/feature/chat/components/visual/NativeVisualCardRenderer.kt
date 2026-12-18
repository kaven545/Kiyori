package com.kiyori.feature.chat.components.visual

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerParseOutcome
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerParser
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerSpec
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualBasis
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualBody
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.ownAiContentInteractiveSurface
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
    val palette = rememberVisualEditorialPalette()
    val context = LocalContext.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()

    // 1. Streaming unclosed block -> calm editorial placeholder (never streams raw JSON!)
    if (!isClosed) {
        Surface(
            modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
            shape = EditorialCardShape,
            color = palette.card,
            border = BorderStroke(0.75.dp, palette.hairlineBorder),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = palette.primaryBlue,
                )
                Text(
                    text = stringResource(R.string.visual_preparing_chart),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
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

            // Airy OpenAI Codex / ChatGPT editorial container with full gesture isolation from Home Pager!
            Surface(
                modifier =
                    modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .ownAiContentInteractiveSurface(
                            owner = horizontalGestureOwner,
                            enabled = true,
                        ),
                shape = EditorialCardShape,
                color = palette.canvas,
                border = BorderStroke(0.75.dp, palette.hairlineBorder),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Minimal editorial header: crisp title left, unobtrusive monochrome controls right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = spec.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.foreground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        if (enableDialogs) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                IconButton(
                                    onClick = {
                                        viewMode =
                                            when (viewMode) {
                                                VisualViewMode.VISUAL -> VisualViewMode.DATA
                                                VisualViewMode.DATA -> VisualViewMode.SUMMARY
                                                VisualViewMode.SUMMARY -> VisualViewMode.VISUAL
                                            }
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector =
                                            when (viewMode) {
                                                VisualViewMode.VISUAL -> Icons.Outlined.TableChart
                                                VisualViewMode.DATA -> Icons.Outlined.ViewAgenda
                                                VisualViewMode.SUMMARY -> Icons.Outlined.AutoGraph
                                            },
                                        contentDescription = stringResource(R.string.visual_switch_view),
                                        tint = if (viewMode != VisualViewMode.VISUAL) palette.primaryBlue else palette.mutedForeground,
                                        modifier = Modifier.size(17.dp),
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
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                                        contentDescription = stringResource(R.string.copy),
                                        tint = if (copiedFeedback) palette.green else palette.mutedForeground,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { showFullscreen = true },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Fullscreen,
                                        contentDescription = stringResource(R.string.visual_fullscreen),
                                        tint = palette.mutedForeground,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Main interactive visual body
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
                            Surface(
                                shape = EditorialInnerCardShape,
                                color = palette.card,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = readable,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = palette.foreground,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                        }
                        VisualViewMode.SUMMARY -> {
                            Surface(
                                shape = EditorialInnerCardShape,
                                color = palette.card,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = spec.summary.ifBlank { spec.title },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.foreground,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Subtle provenance & summary caption (zero heavy divider clutter)
                    val footerText =
                        remember(spec.summary, spec.basis, viewMode, spec.body) {
                            val showSummary =
                                spec.summary.isNotBlank() &&
                                    viewMode == VisualViewMode.VISUAL &&
                                    spec.body !is VisualBody.CalloutCard
                            val basisNote =
                                if (spec.basis == VisualBasis.SIMULATED || spec.basis == VisualBasis.ILLUSTRATIVE) {
                                    spec.basis.zhLabel
                                } else {
                                    ""
                                }
                            when {
                                showSummary && basisNote.isNotEmpty() -> "$basisNote · ${spec.summary}"
                                showSummary -> spec.summary
                                basisNote.isNotEmpty() -> basisNote
                                else -> ""
                            }
                        }
                    if (footerText.isNotBlank()) {
                        Text(
                            text = footerText,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                            color = palette.mutedForeground,
                        )
                    }
                }
            }

            if (showFullscreen && enableDialogs) {
                Dialog(
                    onDismissRequest = { showFullscreen = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = palette.canvas) {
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
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = spec.basis.zhLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedForeground,
                                    )
                                }
                                IconButton(onClick = { showFullscreen = false }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.close),
                                        tint = palette.foreground,
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.75.dp, color = palette.hairlineBorder)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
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
                                        color = palette.mutedForeground,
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
        is VisualBody.ReviewPrototype -> ReviewPrototypeView(nodeKey = "$nodeKey-${spec.id}", body = body)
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
    val palette = rememberVisualEditorialPalette()
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = EditorialInnerCardShape,
        color = palette.card,
        border = BorderStroke(0.75.dp, palette.hairlineBorder),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${spec.title} · ${spec.basis.zhLabel}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = palette.foreground,
            )
            if (spec.summary.isNotBlank()) {
                Text(
                    text = spec.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedForeground,
                )
            }
            Text(
                text = stringResource(R.string.visual_disabled_hint),
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedForeground.copy(alpha = 0.75f),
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
    val palette = rememberVisualEditorialPalette()
    var showRaw by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = EditorialInnerCardShape,
        color = palette.redSoft,
        border = BorderStroke(0.75.dp, palette.red.copy(alpha = 0.30f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = palette.red,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.red,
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
                color = palette.mutedForeground,
            )
            if (showRaw) {
                SelectionContainer {
                    Text(
                        text = rawJson.take(4096),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.foreground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.canvas, EditorialTileShape)
                            .padding(10.dp),
                    )
                }
            }
        }
    }
}

// ========== Structured Native Cards (OpenAI Codex visualize.css aesthetic) ==========

@Composable
private fun MetricsGridView(body: VisualBody.MetricsGrid) {
    val palette = rememberVisualEditorialPalette()
    val rows = body.items.chunked(2)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { item ->
                    val (deltaFg, deltaBg) =
                        when (item.tone) {
                            "positive", "up", "good" -> palette.green to palette.greenSoft
                            "negative", "down", "bad" -> palette.red to palette.redSoft
                            else -> palette.mutedForeground to palette.softTile
                        }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = EditorialInnerCardShape,
                        color = palette.card,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.mutedForeground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.value,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 21.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!item.delta.isNullOrBlank()) {
                                Surface(
                                    shape = KiyoriUiShapes.pill,
                                    color = deltaBg,
                                ) {
                                    Text(
                                        text = item.delta,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Medium,
                                        color = deltaFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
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
    val palette = rememberVisualEditorialPalette()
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
            // Header Row (clean Codex `.table` hairline style)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.width(96.dp).padding(vertical = 8.dp, horizontal = 4.dp)) {
                    Text(
                        text = stringResource(R.string.visual_comparison_metric),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.mutedForeground,
                    )
                }
                body.columns.forEachIndexed { colIdx, colName ->
                    val isRec = body.recommendedColumn == colIdx
                    Surface(
                        modifier = Modifier.width(120.dp),
                        shape = EditorialTileShape,
                        color = if (isRec) palette.primaryBlueSoft else Color.Transparent,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isRec) {
                                Icon(
                                    imageVector = Icons.Outlined.Star,
                                    contentDescription = null,
                                    tint = palette.primaryBlue,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = colName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isRec) palette.primaryBlue else palette.foreground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.75.dp, color = palette.strongBorder)

            body.rows.forEachIndexed { rowIdx, row ->
                Row(
                    modifier = Modifier.padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.width(96.dp).padding(horizontal = 4.dp, vertical = 4.dp)) {
                        Text(
                            text = row.metric,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = palette.mutedForeground,
                        )
                    }
                    row.values.forEachIndexed { colIdx, cellVal ->
                        val isRec = body.recommendedColumn == colIdx
                        Box(
                            modifier = Modifier
                                .width(120.dp)
                                .clip(EditorialTileShape)
                                .background(if (isRec) palette.primaryBlueSoft.copy(alpha = 0.5f) else Color.Transparent)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = cellVal,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = if (isRec) FontWeight.Medium else FontWeight.Normal,
                                color = palette.foreground,
                            )
                        }
                    }
                }
                if (rowIdx < body.rows.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = palette.hairlineBorder)
                }
            }
        }

        if (!body.verdict.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = EditorialInnerCardShape,
                color = palette.primaryBlueSoft,
            ) {
                Text(
                    text = body.verdict,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = palette.foreground,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/**
 * Interactive UI Prototype / Diff Review card directly modeled after the ChatGPT reference video
 * (00:01–00:02: breadcrumb + status pill, 3-tab segmented switcher, A/B diff rows, live progress
 * counter, and cobalt blue primary CTA button).
 */
@Composable
private fun ReviewPrototypeView(
    nodeKey: String,
    body: VisualBody.ReviewPrototype,
) {
    val palette = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    var selectedTabIndex by remember(nodeKey, body) { mutableIntStateOf(0) }
    val verifiedMap = remember(nodeKey, body) {
        mutableStateMapOf<String, Boolean>().apply {
            body.tabs.forEach { tab ->
                tab.items.forEach { item -> put(item.id, item.initialVerified) }
            }
        }
    }

    val safeTabIdx = selectedTabIndex.coerceIn(0, body.tabs.lastIndex)
    val activeTab = body.tabs[safeTabIdx]
    val allItems = remember(body) { body.tabs.flatMap { it.items } }
    val verifiedCount = allItems.count { verifiedMap[it.id] == true }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (body.breadcrumb.isNotBlank() || body.statusBadge.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (body.breadcrumb.isNotBlank()) {
                    Text(
                        text = body.breadcrumb,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.primaryBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (body.statusBadge.isNotBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = palette.card,
                    ) {
                        Text(
                            text = body.statusBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedForeground,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        // Full-width segmented tabs matching ChatGPT video (`变化 | 相同 | 待确认`)
        if (body.tabs.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                body.tabs.forEachIndexed { idx, tab ->
                    val isSelected = idx == safeTabIdx
                    Surface(
                        modifier =
                            Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(EditorialTileShape)
                                .clickable(role = Role.Tab) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedTabIndex = idx
                                },
                        shape = EditorialTileShape,
                        color = if (isSelected) palette.primaryBlueSoft else palette.card,
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) palette.primaryBlue else palette.mutedForeground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Active tab's review item cards
        if (activeTab.items.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = EditorialInnerCardShape,
                color = palette.card,
            ) {
                Text(
                    text = "当前分组暂无条目",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedForeground,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            activeTab.items.forEach { item ->
                val isVerified = verifiedMap[item.id] == true
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = EditorialInnerCardShape,
                    color = palette.card,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primaryBlue,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text =
                                    when {
                                        isVerified -> "已核对"
                                        item.statusLabel.isNotBlank() -> item.statusLabel
                                        else -> "未核对"
                                    },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isVerified) palette.green else palette.mutedForeground,
                            )
                        }

                        item.entries.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(28.dp),
                                    shape = CircleShape,
                                    color = palette.canvas,
                                    border = BorderStroke(0.75.dp, palette.hairlineBorder),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = entry.badge,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.mutedForeground,
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (entry.source.isNotBlank()) {
                                        Text(
                                            text = entry.source,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedForeground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = entry.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.foreground,
                                    )
                                }
                            }
                        }

                        // Per-item quick toggle footer when multiple items exist in tab
                        if (activeTab.items.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                EditorialPillButton(
                                    text = if (isVerified) "取消核对" else body.actionLabel,
                                    primary = !isVerified,
                                    useBlueAccent = !isVerified,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        verifiedMap[item.id] = !isVerified
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom summary bar matching ChatGPT video (`已核对 2 / 3 项` + solid Cobalt Blue CTA)
        val primaryItem = activeTab.items.firstOrNull()
        val primaryVerified = primaryItem?.let { verifiedMap[it.id] == true } == true
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已核对 $verifiedCount / ${allItems.size} 项",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = palette.mutedForeground,
            )
            if (primaryItem != null && activeTab.items.size == 1) {
                EditorialPillButton(
                    text = if (primaryVerified) "已核对 ✓" else body.actionLabel,
                    primary = !primaryVerified,
                    useBlueAccent = !primaryVerified,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        verifiedMap[primaryItem.id] = !primaryVerified
                    },
                )
            }
        }
    }
}

@Composable
private fun TradeoffCardView(body: VisualBody.TradeoffCard) {
    val palette = rememberVisualEditorialPalette()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (body.pros.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = EditorialInnerCardShape,
                color = palette.greenSoft,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = palette.green,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.visual_tradeoff_pros),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.green,
                        )
                    }
                    body.pros.forEach { pro ->
                        Text(
                            text = "• $pro",
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                            color = palette.foreground,
                        )
                    }
                }
            }
        }
        if (body.cons.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = EditorialInnerCardShape,
                color = palette.orangeSoft,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = palette.orange,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.visual_tradeoff_cons),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.orange,
                        )
                    }
                    body.cons.forEach { con ->
                        Text(
                            text = "• $con",
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                            color = palette.foreground,
                        )
                    }
                }
            }
        }
        if (!body.verdict.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = EditorialInnerCardShape,
                color = palette.card,
            ) {
                Text(
                    text = body.verdict,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = palette.foreground,
                    modifier = Modifier.padding(14.dp),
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
    val palette = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    val checkedMap = remember(nodeKey) {
        mutableStateMapOf<String, Boolean>().apply {
            body.items.forEach { put(it.id, it.initialChecked) }
        }
    }
    val completed = body.items.count { checkedMap[it.id] == true }
    val progress = if (body.items.isNotEmpty()) completed.toFloat() / body.items.size.toFloat() else 0f

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EditorialReadoutRow(
            leading = stringResource(R.string.visual_checklist_progress, completed, body.items.size),
            trailing = "${(progress * 100).toInt()}%",
        )
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
            color = palette.primaryBlue,
            trackColor = palette.softTile,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            body.items.forEach { item ->
                val isChecked = checkedMap[item.id] == true
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(EditorialTileShape)
                            .background(if (isChecked) palette.card.copy(alpha = 0.55f) else Color.Transparent)
                            .clickable(role = Role.Checkbox) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                checkedMap[item.id] = !isChecked
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isChecked) palette.foreground else Color.Transparent)
                                .border(
                                    width = if (isChecked) 0.dp else 1.25.dp,
                                    color = if (isChecked) Color.Transparent else palette.strongBorder,
                                    shape = RoundedCornerShape(6.dp),
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isChecked) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = palette.inkButtonFg,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (isChecked) palette.mutedForeground else palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CalloutCardView(body: VisualBody.CalloutCard) {
    val palette = rememberVisualEditorialPalette()
    val (accent, bg, icon) =
        when (body.tone) {
            "success" -> Triple(palette.green, palette.greenSoft, Icons.Outlined.CheckCircle)
            "warning" -> Triple(palette.orange, palette.orangeSoft, Icons.Outlined.WarningAmber)
            "tip" -> Triple(palette.purple, palette.card, Icons.Outlined.Lightbulb)
            else -> Triple(palette.primaryBlue, palette.primaryBlueSoft, Icons.Outlined.Info)
        }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(EditorialInnerCardShape)
            .background(bg)
            .padding(14.dp),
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
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                color = palette.foreground,
            )
        }
    }
}

@Composable
private fun TimelineStepsView(body: VisualBody.Timeline) {
    val palette = rememberVisualEditorialPalette()
    val reducedMotion = rememberKiyoriReducedMotion()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        body.steps.forEachIndexed { idx, step ->
            var expanded by remember(idx) { mutableStateOf(step.status == "active" || idx == 0) }
            val dotColor =
                when (step.status) {
                    "done", "completed" -> palette.green
                    "active", "current" -> palette.primaryBlue
                    else -> palette.strongBorder
                }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EditorialInnerCardShape)
                    .clickable(enabled = step.detail.isNotBlank()) { expanded = !expanded },
                shape = EditorialInnerCardShape,
                color = palette.card,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.size(9.dp).background(dotColor, CircleShape))
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = dotColor.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = step.badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (step.status == "upcoming") palette.mutedForeground else dotColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.foreground,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (step.subtitle.isNotBlank()) {
                        Text(
                            text = step.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedForeground,
                            modifier = Modifier.padding(start = 17.dp),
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
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                color = palette.foreground.copy(alpha = 0.85f),
                                modifier = Modifier.padding(start = 17.dp, top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
