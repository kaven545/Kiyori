package com.kiyori.feature.chat.components.visual

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticAccentColor
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.extensions.plugins.visualanswer.SafeMathExpressionEvaluator
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerGeometryEngine
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerParser
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualBody
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

@Composable
private fun rememberVisualPalette(): List<Color> {
    return listOf(
        kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE),
        kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN),
        kiyoriSemanticAccentColor(KiyoriSemanticTone.ORANGE),
        kiyoriSemanticAccentColor(KiyoriSemanticTone.PURPLE),
        kiyoriSemanticAccentColor(KiyoriSemanticTone.CYAN),
        kiyoriSemanticAccentColor(KiyoriSemanticTone.RED),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartLegendRow(
    names: List<String>,
    palette: List<Color>,
    hiddenSeries: Set<Int> = emptySet(),
    onToggleSeries: ((Int) -> Unit)? = null,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        names.forEachIndexed { idx, name ->
            val hidden = idx in hiddenSeries
            val color = palette[idx % palette.size]
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .clip(KiyoriUiShapes.extraSmall)
                        .then(
                            if (onToggleSeries != null) Modifier.clickable { onToggleSeries(idx) }
                            else Modifier,
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(if (hidden) color.copy(alpha = 0.25f) else color, CircleShape),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (hidden) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PinnedReadoutStrip(text: String) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.small,
        color = colorScheme.surface,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

// ========== 1. Interactive Bar Chart ==========

@Composable
internal fun InteractiveBarChartView(
    body: VisualBody.BarChart,
    isFullscreen: Boolean,
) {
    val palette = rememberVisualPalette()
    val colorScheme = MaterialTheme.colorScheme
    var selectedIdx by remember(body) { mutableIntStateOf(0) }

    val allVals = remember(body) { body.series.flatMap { it.values } }
    val maxVal = remember(allVals) { max(allVals.maxOrNull() ?: 0.0, 0.0) }
    val minVal = remember(allVals) { min(allVals.minOrNull() ?: 0.0, 0.0) }
    val span = (maxVal - minVal).takeIf { it > 1e-9 } ?: 1.0
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""

    val safeSelected = selectedIdx.coerceIn(0, (body.labels.size - 1).coerceAtLeast(0))
    val readout =
        buildString {
            append(body.labels.getOrNull(safeSelected).orEmpty())
            body.series.forEach { s ->
                append(" · ${s.name}: ${VisualAnswerParser.formatCompactNumber(s.values[safeSelected])}$unitSuffix")
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PinnedReadoutStrip(readout)
        if (body.series.size > 1) {
            ChartLegendRow(names = body.series.map { it.name }, palette = palette)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            body.labels.forEachIndexed { idx, label ->
                val isSelected = idx == safeSelected
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.small)
                        .clickable { selectedIdx = idx },
                    shape = KiyoriUiShapes.small,
                    color = if (isSelected) colorScheme.primaryContainer.copy(alpha = 0.22f) else Color.Transparent,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = colorScheme.onSurface,
                        )
                        body.series.forEachIndexed { sIdx, series ->
                            val value = series.values[idx]
                            val barColor = palette[sIdx % palette.size]
                            val zeroFraction = ((0.0 - minVal) / span).toFloat().coerceIn(0f, 1f)
                            val valFraction = ((value - minVal) / span).toFloat().coerceIn(0f, 1f)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Canvas(
                                    modifier = Modifier.weight(1f).height(if (isFullscreen) 14.dp else 10.dp),
                                ) {
                                    // Track
                                    drawRoundRect(
                                        color = colorScheme.surfaceContainerHighest,
                                        cornerRadius = CornerRadius(6f, 6f),
                                    )
                                    val startX = min(zeroFraction, valFraction) * size.width
                                    val barW = (abs(valFraction - zeroFraction) * size.width).coerceAtLeast(4f)
                                    drawRoundRect(
                                        color = barColor,
                                        topLeft = Offset(startX, 0f),
                                        size = Size(barW, size.height),
                                        cornerRadius = CornerRadius(6f, 6f),
                                    )
                                    if (minVal < 0.0 && maxVal > 0.0) {
                                        val zx = zeroFraction * size.width
                                        drawLine(
                                            color = colorScheme.outline,
                                            start = Offset(zx, 0f),
                                            end = Offset(zx, size.height),
                                            strokeWidth = 2f,
                                        )
                                    }
                                }
                                Text(
                                    text = "${VisualAnswerParser.formatCompactNumber(value)}$unitSuffix",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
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

// ========== 2. Interactive Multi-Series Line Chart ==========

@Composable
internal fun InteractiveLineChartView(
    body: VisualBody.LineChart,
    isFullscreen: Boolean,
) {
    val palette = rememberVisualPalette()
    val colorScheme = MaterialTheme.colorScheme
    var selectedIdx by remember(body) { mutableIntStateOf(body.xLabels.lastIndex.coerceAtLeast(0)) }
    val hiddenSeries = remember(body) { mutableStateListOf<Int>() }

    val visibleValues =
        body.series.mapIndexedNotNull { idx, s -> if (idx in hiddenSeries) null else s }
            .flatMap { it.values.filterNotNull() }
    val minY = visibleValues.minOrNull() ?: 0.0
    val maxY = visibleValues.maxOrNull() ?: 1.0
    val ySpan = (maxY - minY).takeIf { it > 1e-9 } ?: 1.0
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""
    val xUnitSuffix = if (body.xUnit.isNotEmpty()) " ${body.xUnit}" else ""

    val safeIdx = selectedIdx.coerceIn(0, body.xLabels.lastIndex.coerceAtLeast(0))
    val readout =
        buildString {
            append("${body.xLabels.getOrNull(safeIdx).orEmpty()}$xUnitSuffix")
            body.series.forEachIndexed { sIdx, s ->
                if (sIdx !in hiddenSeries) {
                    val v = s.values.getOrNull(safeIdx)
                    val vStr = if (v == null) "缺失" else "${VisualAnswerParser.formatCompactNumber(v)}$unitSuffix"
                    append(" · ${s.name}: $vStr")
                }
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinnedReadoutStrip(readout)
        ChartLegendRow(
            names = body.series.map { it.name },
            palette = palette,
            hiddenSeries = hiddenSeries.toSet(),
            onToggleSeries = { idx ->
                if (idx in hiddenSeries) hiddenSeries.remove(idx)
                else if (hiddenSeries.size < body.series.size - 1) hiddenSeries.add(idx)
            },
        )
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(if (isFullscreen) 260.dp else 190.dp)
                    .background(colorScheme.surface, KiyoriUiShapes.small)
                    .padding(12.dp)
                    .pointerInput(body) {
                        detectTapGestures { offset ->
                            val count = body.xLabels.size
                            if (count <= 1) {
                                selectedIdx = 0
                            } else {
                                val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                selectedIdx = round(frac * (count - 1)).toInt().coerceIn(0, count - 1)
                            }
                        }
                    },
        ) {
            val w = size.width
            val h = size.height
            val n = body.xLabels.size

            // Horizontal guide lines
            for (g in 0..3) {
                val gy = h * g / 3f
                drawLine(
                    color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 1f,
                )
            }

            fun xForIndex(i: Int): Float {
                if (n <= 1) return w * 0.5f
                val xn = body.xNumeric
                return if (xn != null) {
                    val minX = xn.first()
                    val spanX = (xn.last() - minX).takeIf { it > 1e-9 } ?: 1.0
                    ((xn[i] - minX) / spanX * w).toFloat()
                } else {
                    i.toFloat() / (n - 1).toFloat() * w
                }
            }

            fun yForVal(v: Double): Float {
                val norm = ((v - minY) / ySpan).toFloat().coerceIn(0f, 1f)
                return h - norm * h
            }

            // Selected vertical cursor line
            val cursorX = xForIndex(safeIdx)
            drawLine(
                color = colorScheme.primary.copy(alpha = 0.35f),
                start = Offset(cursorX, 0f),
                end = Offset(cursorX, h),
                strokeWidth = 2f,
            )

            // Draw each visible series (null breaks the line — no fake interpolation!)
            body.series.forEachIndexed { sIdx, s ->
                if (sIdx in hiddenSeries) return@forEachIndexed
                val lineColor = palette[sIdx % palette.size]
                var prevPoint: Offset? = null
                s.values.forEachIndexed { i, v ->
                    if (v == null) {
                        prevPoint = null
                    } else {
                        val pt = Offset(xForIndex(i), yForVal(v))
                        prevPoint?.let { prev ->
                            drawLine(
                                color = lineColor,
                                start = prev,
                                end = pt,
                                strokeWidth = 5f,
                                cap = StrokeCap.Round,
                            )
                        }
                        drawCircle(
                            color = lineColor,
                            radius = if (i == safeIdx) 8f else 4.5f,
                            center = pt,
                        )
                        prevPoint = pt
                    }
                }
            }
        }
        // Accessible step navigation row
        if (body.xLabels.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${body.xLabels.first()}$xUnitSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = safeIdx > 0,
                        onClick = { selectedIdx = (safeIdx - 1).coerceAtLeast(0) },
                    ) { Text("‹") }
                    TextButton(
                        enabled = safeIdx < body.xLabels.lastIndex,
                        onClick = { selectedIdx = (safeIdx + 1).coerceAtMost(body.xLabels.lastIndex) },
                    ) { Text("›") }
                }
                Text(
                    text = "${body.xLabels.last()}$xUnitSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ========== 3. Interactive Donut / Pie Chart ==========

@Composable
internal fun InteractivePieChartView(body: VisualBody.PieChart) {
    val palette = rememberVisualPalette()
    val colorScheme = MaterialTheme.colorScheme
    var selectedIdx by remember(body) { mutableIntStateOf(0) }
    val total = remember(body) { body.slices.sumOf { it.value }.coerceAtLeast(1e-9) }
    val safeIdx = selectedIdx.coerceIn(0, body.slices.lastIndex)
    val selected = body.slices[safeIdx]
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""
    val pct = selected.value / total * 100.0

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PinnedReadoutStrip(
            "${selected.label}: ${VisualAnswerParser.formatCompactNumber(selected.value)}$unitSuffix (${String.format(Locale.US, "%.1f", pct)}%)",
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier.size(148.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(140.dp)) {
                    var startAngle = -90f
                    val stroke = Stroke(width = if (body.isDonut) 28.dp.toPx() else size.minDimension / 2f)
                    body.slices.forEachIndexed { idx, slice ->
                        val sweep = (slice.value / total * 360.0).toFloat()
                        val sliceColor = palette[idx % palette.size]
                        if (body.isDonut) {
                            drawArc(
                                color = if (idx == safeIdx) sliceColor else sliceColor.copy(alpha = 0.72f),
                                startAngle = startAngle,
                                sweepAngle = (sweep - 1.5f).coerceAtLeast(1f),
                                useCenter = false,
                                style = stroke,
                            )
                        } else {
                            drawArc(
                                color = if (idx == safeIdx) sliceColor else sliceColor.copy(alpha = 0.72f),
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = true,
                            )
                        }
                        startAngle += sweep
                    }
                }
                if (body.isDonut) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = VisualAnswerParser.formatCompactNumber(total),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                        )
                        if (body.unit.isNotEmpty()) {
                            Text(
                                text = body.unit,
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                body.slices.forEachIndexed { idx, slice ->
                    val isSel = idx == safeIdx
                    val p = slice.value / total * 100.0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.extraSmall)
                            .background(if (isSel) colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
                            .clickable { selectedIdx = idx }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(modifier = Modifier.size(9.dp).background(palette[idx % palette.size], CircleShape))
                        Text(
                            text = slice.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.0f", p)}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ========== 4. Interactive Scatter Plot ==========

@Composable
internal fun InteractiveScatterPlotView(body: VisualBody.ScatterPlot) {
    val colorScheme = MaterialTheme.colorScheme
    val dotColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
    var selectedIdx by remember(body) { mutableIntStateOf(0) }

    val minX = body.points.minOf { it.x }
    val maxX = body.points.maxOf { it.x }
    val minY = body.points.minOf { it.y }
    val maxY = body.points.maxOf { it.y }
    val spanX = (maxX - minX).takeIf { it > 1e-9 } ?: 1.0
    val spanY = (maxY - minY).takeIf { it > 1e-9 } ?: 1.0

    val safeIdx = selectedIdx.coerceIn(0, body.points.lastIndex)
    val pt = body.points[safeIdx]
    val xUnit = if (body.xUnit.isNotEmpty()) " ${body.xUnit}" else ""
    val yUnit = if (body.yUnit.isNotEmpty()) " ${body.yUnit}" else ""

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinnedReadoutStrip(
            "${pt.label}: (${VisualAnswerParser.formatCompactNumber(pt.x)}$xUnit, ${VisualAnswerParser.formatCompactNumber(pt.y)}$yUnit)",
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .background(colorScheme.surface, KiyoriUiShapes.small)
                .padding(14.dp)
                .pointerInput(body) {
                    detectTapGestures { tap ->
                        var bestIdx = 0
                        var bestDist = Float.MAX_VALUE
                        body.points.forEachIndexed { idx, p ->
                            val px = ((p.x - minX) / spanX * size.width).toFloat()
                            val py = size.height - ((p.y - minY) / spanY * size.height).toFloat()
                            val d = (tap.x - px) * (tap.x - px) + (tap.y - py) * (tap.y - py)
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = idx
                            }
                        }
                        selectedIdx = bestIdx
                    }
                },
        ) {
            for (g in 0..2) {
                val gy = size.height * g / 2f
                drawLine(colorScheme.outlineVariant.copy(alpha = 0.4f), Offset(0f, gy), Offset(size.width, gy), 1f)
            }
            body.points.forEachIndexed { idx, p ->
                val px = ((p.x - minX) / spanX * size.width).toFloat()
                val py = size.height - ((p.y - minY) / spanY * size.height).toFloat()
                val isSel = idx == safeIdx
                drawCircle(
                    color = if (isSel) colorScheme.primary else dotColor.copy(alpha = 0.72f),
                    radius = if (isSel) 9f else 6f,
                    center = Offset(px, py),
                )
            }
        }
    }
}

// ========== 5. Interactive Heatmap ==========

@Composable
internal fun InteractiveHeatmapView(body: VisualBody.Heatmap) {
    val colorScheme = MaterialTheme.colorScheme
    val heatColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.RED)
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    val hScroll = rememberScrollState()
    var selRow by remember(body) { mutableIntStateOf(0) }
    var selCol by remember(body) { mutableIntStateOf(0) }

    val nonNulls = remember(body) { body.values.flatten().filterNotNull() }
    val minV = nonNulls.minOrNull() ?: 0.0
    val maxV = nonNulls.maxOrNull() ?: 1.0
    val span = (maxV - minV).takeIf { it > 1e-9 } ?: 1.0
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""

    val safeR = selRow.coerceIn(0, body.rows.lastIndex)
    val safeC = selCol.coerceIn(0, body.columns.lastIndex)
    val cellVal = body.values[safeR][safeC]
    val valStr = if (cellVal == null) "缺失" else "${VisualAnswerParser.formatCompactNumber(cellVal)}$unitSuffix"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinnedReadoutStrip("${body.rows[safeR]} × ${body.columns[safeC]}: $valStr")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .ownAiContentHorizontalGestureOnTouch(
                    owner = horizontalGestureOwner,
                    enabled = hScroll.maxValue > 0,
                )
                .horizontalScroll(hScroll),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(modifier = Modifier.width(64.dp))
                body.columns.forEach { col ->
                    Box(modifier = Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = col,
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            body.rows.forEachIndexed { r, rowLabel ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = rowLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(64.dp),
                    )
                    body.columns.indices.forEach { c ->
                        val v = body.values[r][c]
                        val isSel = r == safeR && c == safeC
                        val norm = if (v != null) ((v - minV) / span).toFloat().coerceIn(0.08f, 1f) else 0f
                        val bg =
                            if (v == null) colorScheme.surfaceContainerHighest
                            else heatColor.copy(alpha = 0.14f + norm * 0.72f)
                        Box(
                            modifier = Modifier
                                .size(width = 56.dp, height = 38.dp)
                                .clip(KiyoriUiShapes.extraSmall)
                                .background(bg)
                                .border(
                                    width = if (isSel) 1.5.dp else 0.5.dp,
                                    color = if (isSel) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    shape = KiyoriUiShapes.extraSmall,
                                )
                                .clickable {
                                    selRow = r
                                    selCol = c
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (v == null) "—" else VisualAnswerParser.formatCompactNumber(v),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ========== 6. Parallel Gantt Timeline Spans ==========

@Composable
internal fun TimelineSpansChartView(body: VisualBody.Timeline) {
    val palette = rememberVisualPalette()
    val colorScheme = MaterialTheme.colorScheme
    var selectedIdx by remember(body) { mutableIntStateOf(0) }

    val maxEnd = remember(body) { body.spans.maxOfOrNull { it.start + it.duration }?.coerceAtLeast(1.0) ?: 1.0 }
    val safeIdx = selectedIdx.coerceIn(0, body.spans.lastIndex)
    val sel = body.spans[safeIdx]
    val unit = if (body.unit.isNotEmpty()) " ${body.unit}" else ""

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinnedReadoutStrip(
            "${sel.label}${sel.lane?.let { " [$it]" }.orEmpty()} · 起点 ${VisualAnswerParser.formatCompactNumber(sel.start)}$unit · 时长 ${VisualAnswerParser.formatCompactNumber(sel.duration)}$unit",
        )
        body.spans.forEachIndexed { idx, span ->
            val color = palette[idx % palette.size]
            val isSel = idx == safeIdx
            val startFrac = (span.start / maxEnd).toFloat().coerceIn(0f, 1f)
            val widthFrac = (span.duration / maxEnd).toFloat().coerceIn(0.02f, 1f - startFrac)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KiyoriUiShapes.small)
                    .background(if (isSel) colorScheme.primaryContainer.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable { selectedIdx = idx }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = span.lane?.let { "$it · ${span.label}" } ?: span.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = "${VisualAnswerParser.formatCompactNumber(span.duration)}$unit",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
                    drawRoundRect(colorScheme.surfaceContainerHighest, cornerRadius = CornerRadius(5f, 5f))
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(startFrac * size.width, 0f),
                        size = Size((widthFrac * size.width).coerceAtLeast(6f), size.height),
                        cornerRadius = CornerRadius(5f, 5f),
                    )
                }
            }
        }
    }
}

// ========== 7. Deterministic Relationship Graph ==========

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InteractiveGraphView(body: VisualBody.Graph) {
    val colorScheme = MaterialTheme.colorScheme
    val accent = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
    var selectedNodeId by remember(body) { mutableStateOf(body.nodes.first().id) }

    val connectedEdges = remember(body, selectedNodeId) {
        body.edges.filter { it.from == selectedNodeId || it.to == selectedNodeId }
    }
    val neighborIds = remember(connectedEdges, selectedNodeId) {
        connectedEdges.flatMap { listOf(it.from, it.to) }.toSet() + selectedNodeId
    }
    val selectedNode = body.nodes.firstOrNull { it.id == selectedNodeId }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinnedReadoutStrip(
            "${selectedNode?.label ?: selectedNodeId} · 直连关系 ${connectedEdges.size} 条",
        )
        // Deterministic circular layout (bounded, zero infinite force loops)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .background(colorScheme.surface, KiyoriUiShapes.small)
                .padding(16.dp)
                .pointerInput(body) {
                    detectTapGestures { tap ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val r = min(cx, cy) * 0.72f
                        val n = body.nodes.size.coerceAtLeast(1)
                        var bestId = selectedNodeId
                        var bestDist = Float.MAX_VALUE
                        body.nodes.forEachIndexed { idx, node ->
                            val angle = 2.0 * PI * idx / n - PI / 2.0
                            val nx = cx + (r * cos(angle)).toFloat()
                            val ny = cy + (r * sin(angle)).toFloat()
                            val d = (tap.x - nx) * (tap.x - nx) + (tap.y - ny) * (tap.y - ny)
                            if (d < bestDist) {
                                bestDist = d
                                bestId = node.id
                            }
                        }
                        selectedNodeId = bestId
                    }
                },
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = min(cx, cy) * 0.72f
            val n = body.nodes.size.coerceAtLeast(1)
            val positions =
                body.nodes.mapIndexed { idx, node ->
                    val angle = 2.0 * PI * idx / n - PI / 2.0
                    node.id to Offset(cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat())
                }.toMap()

            body.edges.forEach { edge ->
                val a = positions[edge.from] ?: return@forEach
                val b = positions[edge.to] ?: return@forEach
                val highlighted = edge.from == selectedNodeId || edge.to == selectedNodeId
                drawLine(
                    color = if (highlighted) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.55f),
                    start = a,
                    end = b,
                    strokeWidth = if (highlighted) 4.5f else 2f,
                )
            }
            body.nodes.forEach { node ->
                val pos = positions[node.id] ?: return@forEach
                val isSel = node.id == selectedNodeId
                val isNeighbor = node.id in neighborIds
                drawCircle(
                    color =
                        when {
                            isSel -> colorScheme.primary
                            isNeighbor -> accent
                            else -> colorScheme.outlineVariant
                        },
                    radius = if (isSel) 15f else 10f,
                    center = pos,
                )
            }
        }
        // Accessible selectable chips + relation list
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            body.nodes.forEach { node ->
                FilterChip(
                    selected = node.id == selectedNodeId,
                    onClick = { selectedNodeId = node.id },
                    label = { Text(node.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        if (connectedEdges.isNotEmpty()) {
            val nodeLabels = remember(body) { body.nodes.associate { it.id to it.label } }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                connectedEdges.take(8).forEach { e ->
                    val arrow = if (e.directed) "→" else "↔"
                    val labelPart = if (e.label.isNotBlank()) "（${e.label}）" else ""
                    Text(
                        text = "• ${nodeLabels[e.from] ?: e.from} $arrow ${nodeLabels[e.to] ?: e.to}$labelPart",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ========== 8A. Native Weighted Thermal Mix Calculator (weighted_mix_v1) ==========

@Composable
internal fun WeightedMixCalculatorView(body: VisualBody.WeightedMixCalculator) {
    val colorScheme = MaterialTheme.colorScheme
    var coldMl by remember(body) { mutableDoubleStateOf(body.coldMl) }
    var hotMl by remember(body) { mutableDoubleStateOf(body.hotMl) }
    var coldC by remember(body) { mutableDoubleStateOf(body.coldC) }
    var hotC by remember(body) { mutableDoubleStateOf(body.hotC) }

    val isModified =
        abs(coldMl - body.coldMl) > 0.5 ||
            abs(hotMl - body.hotMl) > 0.5 ||
            abs(coldC - body.coldC) > 0.1 ||
            abs(hotC - body.hotC) > 0.1

    val res = VisualAnswerGeometryEngine.computeWeightedMix(coldMl, hotMl, coldC, hotC)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = KiyoriUiShapes.control,
                color = colorScheme.surface,
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("混合总水量", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
                    Text(
                        text = "${VisualAnswerParser.formatCompactNumber(res.totalMl)} mL",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.primary,
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = KiyoriUiShapes.control,
                color = colorScheme.surface,
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (isModified) "混合终温 · 已调整" else "混合终温",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${String.format(Locale.US, "%.1f", res.finalTempC)} °C",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.primary,
                    )
                }
            }
        }

        CalculatorSliderRow("冷水体积", coldMl, 10.0, 1000.0, "mL") { coldMl = round(it / 10.0) * 10.0 }
        CalculatorSliderRow("热水体积", hotMl, 10.0, 1000.0, "mL") { hotMl = round(it / 10.0) * 10.0 }
        CalculatorSliderRow("冷水温度", coldC, 0.0, 100.0, "°C") { coldC = round(it) }
        CalculatorSliderRow("热水温度", hotC, 0.0, 100.0, "°C") { hotC = round(it) }

        if (isModified) {
            TextButton(
                onClick = {
                    coldMl = body.coldMl
                    hotMl = body.hotMl
                    coldC = body.coldC
                    hotC = body.hotC
                },
            ) {
                Text(stringResource(R.string.visual_reset_initial))
            }
        }
    }
}

// ========== 8B. Native Formula Calculator (Zero-JS SafeMathExpressionEvaluator) ==========

@Composable
internal fun FormulaCalculatorView(body: VisualBody.FormulaCalculator) {
    val colorScheme = MaterialTheme.colorScheme
    val values = remember(body) {
        mutableStateMapOf<String, Double>().apply {
            body.inputs.forEach { put(it.id, it.defaultValue) }
        }
    }
    val isModified = body.inputs.any { abs((values[it.id] ?: it.defaultValue) - it.defaultValue) > 1e-6 }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Live computed output KPI cards
        val varMap = body.inputs.associate { it.id to (values[it.id] ?: it.defaultValue) }
        body.outputs.chunked(2).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { out ->
                    val eval = SafeMathExpressionEvaluator.evaluate(out.expr, varMap)
                    val display =
                        eval.fold(
                            onSuccess = { v ->
                                val formatted = String.format(Locale.US, "%.${out.decimals}f", v)
                                if (out.unit.isNotEmpty()) "$formatted ${out.unit}" else formatted
                            },
                            onFailure = { "—" },
                        )
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                        color = colorScheme.surface,
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = if (isModified) "${out.label} · 已调整" else out.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = display,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary,
                            )
                        }
                    }
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }

        body.inputs.forEach { input ->
            val current = values[input.id] ?: input.defaultValue
            CalculatorSliderRow(
                label = input.label,
                value = current,
                min = input.min,
                max = input.max,
                unit = input.unit,
            ) { raw ->
                val snapped = input.min + round((raw - input.min) / input.step) * input.step
                values[input.id] = snapped.coerceIn(input.min, input.max)
            }
        }

        if (isModified) {
            TextButton(
                onClick = {
                    body.inputs.forEach { values[it.id] = it.defaultValue }
                },
            ) {
                Text(stringResource(R.string.visual_reset_initial))
            }
        }
    }
}

@Composable
private fun CalculatorSliderRow(
    label: String,
    value: Double,
    min: Double,
    max: Double,
    unit: String,
    onValueChange: (Double) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = colorScheme.onSurface)
            Text(
                text = "${VisualAnswerParser.formatCompactNumber(value)} $unit".trim(),
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.primary,
            )
        }
        Slider(
            value = value.toFloat().coerceIn(min.toFloat(), max.toFloat()),
            onValueChange = { onValueChange(it.toDouble()) },
            valueRange = min.toFloat()..max.toFloat(),
        )
    }
}

// ========== 9. Interactive 3D Cube Slicing Geometry (cube_slice_v1) ==========

@Composable
internal fun CubeSliceGeometryView(body: VisualBody.CubeSliceGeometry) {
    val colorScheme = MaterialTheme.colorScheme
    val sliceColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
    var normalMode by remember(body) { mutableStateOf(body.normalMode) }
    var offset by remember(body) { mutableDoubleStateOf(body.offset) }
    var yawDeg by remember(body) { mutableDoubleStateOf(body.yawDeg) }

    val result = remember(body.edgeCm, normalMode, offset) {
        VisualAnswerGeometryEngine.computeCubeSlice(
            edgeCm = body.edgeCm,
            normalMode = normalMode,
            offsetRatio = offset,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PinnedReadoutStrip(
            "截面：${result.shapeLabel} · 面积 ${String.format(Locale.US, "%.2f", result.areaCm2)} cm²（棱长 ${VisualAnswerParser.formatCompactNumber(body.edgeCm)} cm）",
        )

        // Synchronized 3D wireframe + 2D true cross-section view
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Left: 3D wireframe with slicing polygon
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(170.dp)
                    .background(colorScheme.surface, KiyoriUiShapes.small)
                    .padding(10.dp),
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val scale = (min(size.width, size.height) * 0.44f) / body.edgeCm.toFloat().coerceAtLeast(0.1f)
                val verts = VisualAnswerGeometryEngine.scaledCubeVertices(body.edgeCm)
                val projected = verts.map { p ->
                    val q = VisualAnswerGeometryEngine.project3dPoint(p, yawDeg)
                    Offset(cx + (q.x * scale).toFloat(), cy + (q.y * scale).toFloat())
                }
                VisualAnswerGeometryEngine.cubeEdges.forEach { (i0, i1) ->
                    drawLine(
                        color = colorScheme.outlineVariant,
                        start = projected[i0],
                        end = projected[i1],
                        strokeWidth = 2.5f,
                    )
                }
                if (result.vertices3d.size >= 3) {
                    val path = Path()
                    result.vertices3d.forEachIndexed { idx, p ->
                        val q = VisualAnswerGeometryEngine.project3dPoint(p, yawDeg)
                        val pt = Offset(cx + (q.x * scale).toFloat(), cy + (q.y * scale).toFloat())
                        if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    path.close()
                    drawPath(path, color = sliceColor.copy(alpha = 0.28f))
                    drawPath(path, color = sliceColor, style = Stroke(width = 4f))
                }
            }

            // Right: 2D true cross-section shape
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(170.dp)
                    .background(colorScheme.surface, KiyoriUiShapes.small)
                    .padding(10.dp),
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = (body.edgeCm * sqrt(3.0) * 0.5).toFloat().coerceAtLeast(0.1f)
                val scale = (min(size.width, size.height) * 0.42f) / maxR
                if (result.vertices2d.size >= 3) {
                    val path = Path()
                    result.vertices2d.forEachIndexed { idx, p ->
                        val pt = Offset(cx + (p.x * scale).toFloat(), cy - (p.y * scale).toFloat())
                        if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    path.close()
                    drawPath(path, color = sliceColor.copy(alpha = 0.28f))
                    drawPath(path, color = sliceColor, style = Stroke(width = 4f))
                }
            }
        }

        // Normal direction chips
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VisualAnswerGeometryEngine.CubeNormalMode.entries.forEach { mode ->
                val label =
                    when (mode) {
                        VisualAnswerGeometryEngine.CubeNormalMode.FACE -> "平行面"
                        VisualAnswerGeometryEngine.CubeNormalMode.DIAGONAL -> "面对角"
                        VisualAnswerGeometryEngine.CubeNormalMode.BODY -> "体对角"
                    }
                FilterChip(
                    selected = normalMode == mode,
                    onClick = { normalMode = mode },
                    label = { Text(label) },
                )
            }
        }

        CalculatorSliderRow("切面偏移", offset, -1.0, 1.0, "") { offset = round(it * 20.0) / 20.0 }
        CalculatorSliderRow("旋转视角", yawDeg, -180.0, 180.0, "°") { yawDeg = round(it) }
    }
}

// ========== 10. Interactive BFS Grid Pathfinder (shortest_path_v1) ==========

@Composable
internal fun GridPathfinderView(body: VisualBody.GridPathfinder) {
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val startColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.GREEN)
    val pathColor = kiyoriSemanticAccentColor(KiyoriSemanticTone.BLUE)
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    val hScroll = rememberScrollState()

    var walls by remember(body) { mutableStateOf(body.walls) }
    val bfs = remember(body.rows, body.cols, body.start, body.end, walls) {
        VisualAnswerGeometryEngine.computeGridShortestPath(
            rows = body.rows,
            cols = body.cols,
            start = body.start,
            end = body.end,
            walls = walls,
        )
    }
    var visibleVisitedCount by remember(bfs) { mutableIntStateOf(bfs.visitedOrder.size) }
    var isPlaying by remember(bfs) { mutableStateOf(false) }

    LaunchedEffect(isPlaying, bfs) {
        if (!isPlaying) return@LaunchedEffect
        if (reducedMotion) {
            visibleVisitedCount = bfs.visitedOrder.size
            isPlaying = false
            return@LaunchedEffect
        }
        visibleVisitedCount = 0
        for (step in 1..bfs.visitedOrder.size) {
            delay(65)
            visibleVisitedCount = step
        }
        isPlaying = false
    }

    val shownVisited = remember(bfs, visibleVisitedCount) {
        bfs.visitedOrder.take(visibleVisitedCount).toSet()
    }
    val showPath = visibleVisitedCount >= bfs.visitedOrder.size && bfs.reachable
    val pathSet = remember(bfs) { bfs.shortestPath.toSet() }

    val statusText =
        when {
            !bfs.reachable -> "不可达（请点击障碍格移除阻挡）"
            showPath -> "最短路径：${bfs.distanceSteps} 步 · 访问 ${bfs.visitedOrder.size} 格（点击空格可编辑障碍）"
            else -> "BFS 探索中：$visibleVisitedCount / ${bfs.visitedOrder.size}"
        }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinnedReadoutStrip(statusText)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .ownAiContentHorizontalGestureOnTouch(
                    owner = horizontalGestureOwner,
                    enabled = hScroll.maxValue > 0,
                )
                .horizontalScroll(hScroll),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for (r in 0 until body.rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (c in 0 until body.cols) {
                        val cell = VisualAnswerGeometryEngine.GridCell(r, c)
                        val isStart = cell == body.start
                        val isEnd = cell == body.end
                        val isWall = cell in walls
                        val isPath = showPath && cell in pathSet && !isStart && !isEnd
                        val isVisited = cell in shownVisited && !isStart && !isEnd && !isPath

                        val bg =
                            when {
                                isStart -> startColor
                                isEnd -> colorScheme.error
                                isWall -> colorScheme.onSurface.copy(alpha = 0.78f)
                                isPath -> pathColor
                                isVisited -> pathColor.copy(alpha = 0.20f)
                                else -> colorScheme.surface
                            }

                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(KiyoriUiShapes.extraSmall)
                                .background(bg)
                                .border(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.5f), KiyoriUiShapes.extraSmall)
                                .clickable(enabled = !isStart && !isEnd) {
                                    isPlaying = false
                                    walls = if (isWall) walls - cell else walls + cell
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isStart -> Text("S", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                                isEnd -> Text("E", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                                isPath -> Box(modifier = Modifier.size(6.dp).background(Color.White, CircleShape))
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { isPlaying = !isPlaying },
                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
            ) {
                Text(stringResource(if (isPlaying) R.string.visual_grid_stop else R.string.visual_grid_play))
            }
            OutlinedButton(
                onClick = {
                    isPlaying = false
                    visibleVisitedCount = (visibleVisitedCount + 1).coerceAtMost(bfs.visitedOrder.size)
                },
                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
            ) {
                Text(stringResource(R.string.visual_grid_step))
            }
            TextButton(
                onClick = {
                    isPlaying = false
                    walls = body.walls
                    visibleVisitedCount = bfs.visitedOrder.size
                },
            ) {
                Text(stringResource(R.string.visual_reset_initial))
            }
        }
    }
}
