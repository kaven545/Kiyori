package com.kiyori.feature.chat.components.visual

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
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
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartLegendRow(
    names: List<String>,
    palette: List<Color>,
    hiddenSeries: Set<Int> = emptySet(),
    onToggleSeries: ((Int) -> Unit)? = null,
) {
    val editorial = rememberVisualEditorialPalette()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        names.forEachIndexed { idx, name ->
            val hidden = idx in hiddenSeries
            val color = palette[idx % palette.size]
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .clip(KiyoriUiShapes.pill)
                        .then(
                            if (onToggleSeries != null) Modifier.heightIn(min = 48.dp).semantics { selected = !hidden }.clickable { onToggleSeries(idx) }
                            else Modifier,
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(if (hidden) color.copy(alpha = 0.25f) else color, CircleShape),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = name,
                    textDecoration = if (hidden) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                    style = MaterialTheme.typography.labelMedium,
                    color =
                        if (hidden) editorial.mutedForeground else editorial.foreground,
                )
            }
        }
    }
}

// ========== 1. Interactive Bar Chart (Editorial Codex Aesthetic) ==========

@Composable
internal fun InteractiveBarChartView(
    body: VisualBody.BarChart,
    isFullscreen: Boolean,
) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    var selectedIdx by LocalVisualSession.current.selected

    val allVals = remember(body) { body.series.flatMap { it.values } }
    val maxVal = remember(allVals) { max(allVals.maxOrNull() ?: 0.0, 0.0) }
    val minVal = remember(allVals) { min(allVals.minOrNull() ?: 0.0, 0.0) }

    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""

    val safeSelected = selectedIdx.coerceIn(0, (body.labels.size - 1).coerceAtLeast(0))
    val trailingSummary =
        body.series.joinToString(" · ") { s ->
            val prefix = if (body.series.size > 1) "${s.name} " else ""
            "$prefix${VisualAnswerParser.formatCompactNumber(s.values[safeSelected])}$unitSuffix"
        }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EditorialReadoutRow(
            leading = body.labels.getOrNull(safeSelected).orEmpty(),
            trailing = trailingSummary,
        )
        if (body.series.size > 1) {
            ChartLegendRow(names = body.series.map { it.name }, palette = editorial.series)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val first = safeSelected / 12 * 12
            val visible = body.labels.drop(first).take(12)
            VisualPagination(first, visible.size, body.labels.size, first / 12, body.labels.lastIndex / 12) {
                selectedIdx = it * 12
            }
            visible.forEachIndexed { index, label ->
                val idx = first + index
                val isSelected = idx == safeSelected
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(EditorialTileShape)
                        .background(if (isSelected) editorial.primaryBlueSoft.copy(alpha = 0.45f) else Color.Transparent)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedIdx = idx
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) editorial.foreground else editorial.mutedForeground,
                    )
                    body.series.forEachIndexed { sIdx, series ->
                        val value = series.values[idx]
                        val barColor = editorial.series[sIdx % editorial.series.size]
                        val zeroFraction = plotFraction(0.0, minVal, maxVal)
                        val valFraction = plotFraction(value, minVal, maxVal)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Canvas(
                                modifier = Modifier.weight(1f).height(if (isFullscreen) 14.dp else 11.dp),
                            ) {
                                val r = size.height / 2f
                                drawRoundRect(
                                    color = editorial.softTile,
                                    cornerRadius = CornerRadius(r, r),
                                )
                                val startX = min(zeroFraction, valFraction) * size.width
                                val barW = abs(valFraction - zeroFraction) * size.width
                                drawRoundRect(
                                    color = if (isSelected) barColor else barColor.copy(alpha = 0.85f),
                                    topLeft = Offset(startX, 0f),
                                    size = Size(barW.coerceAtMost(size.width - startX), size.height),
                                    cornerRadius = CornerRadius(r, r),
                                )
                                if (minVal < 0.0 && maxVal > 0.0) {
                                    val zx = zeroFraction * size.width
                                    drawLine(
                                        color = editorial.strongBorder,
                                        start = Offset(zx, 0f),
                                        end = Offset(zx, size.height),
                                        strokeWidth = 1.5.dp.toPx(),
                                    )
                                }
                            }
                            Text(
                                text = "${VisualAnswerParser.formatCompactNumber(value)}$unitSuffix",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = editorial.foreground,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ========== 2. Interactive Multi-Series Line Chart (Finger-Scrubbing Cursor + Soft Gradient) ==========

@Composable
internal fun InteractiveLineChartView(
    body: VisualBody.LineChart,
    isFullscreen: Boolean,
) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    var selectedIdx by LocalVisualSession.current.selected
    val hiddenSeries = LocalVisualSession.current.hidden
    val axis = remember(body) { VisualXAxis(body.xLabels.size, body.xNumeric) }

    val (minY, maxY) = remember(body, hiddenSeries.toList()) {
        val values = body.series.filterIndexed { index, _ -> index !in hiddenSeries }.flatMap { it.values.filterNotNull() }
        (values.minOrNull() ?: 0.0) to (values.maxOrNull() ?: 1.0)
    }
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""
    val xUnitSuffix = if (body.xUnit.isNotEmpty()) " ${body.xUnit}" else ""

    val safeIdx = selectedIdx.coerceIn(0, body.xLabels.lastIndex.coerceAtLeast(0))
    val trailingReadout =
        body.series.mapIndexedNotNull { sIdx, s ->
            if (sIdx in hiddenSeries) null
            else {
                val v = s.values.getOrNull(safeIdx)
                val vStr = if (v == null) "缺失" else "${VisualAnswerParser.formatCompactNumber(v)}$unitSuffix"
                if (body.series.size > 1) "${s.name} $vStr" else vStr
            }
        }.joinToString(" · ")

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EditorialReadoutRow(
            leading = "${body.xLabels.getOrNull(safeIdx).orEmpty()}$xUnitSuffix",
            trailing = trailingReadout,
        )
        if (body.series.size > 1) {
            ChartLegendRow(
                names = body.series.map { it.name },
                palette = editorial.series,
                hiddenSeries = hiddenSeries.toSet(),
                onToggleSeries = { idx ->
                    if (idx in hiddenSeries) hiddenSeries.remove(idx)
                    else if (hiddenSeries.size < body.series.size - 1) hiddenSeries.add(idx)
                },
            )
        }
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(if (isFullscreen) 260.dp else 196.dp)
                    .clip(EditorialInnerCardShape)
                    .background(editorial.card.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 16.dp)
                    .ownAiContentHorizontalGestureOnTouch(owner = horizontalGestureOwner, enabled = true)
                    .testTag("visual-line")
                    .semantics {
                        stateDescription = "${body.xLabels[safeIdx]} $trailingReadout"
                        if (body.xLabels.size > 1) {
                            progressBarRangeInfo = ProgressBarRangeInfo(safeIdx.toFloat(), 0f..body.xLabels.lastIndex.toFloat(), body.xLabels.size - 2)
                            setProgress {
                                selectedIdx = it.roundToInt().coerceIn(body.xLabels.indices)
                                true
                            }
                        }
                    }
                    .visualDrag(body) { position, _, bounds ->
                        val next = axis.nearest(position.x / bounds.width.coerceAtLeast(1))
                        if (next != selectedIdx) {
                            if (body.xLabels.size <= 24) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedIdx = next
                        }
                    },
        ) {
            val w = size.width
            val h = size.height
            val n = body.xLabels.size

            // Crisp hairline grid
            for (g in 0..3) {
                val gy = h * g / 3f
                drawLine(
                    color = editorial.hairlineBorder,
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            fun xForIndex(i: Int): Float = axis[i] * w

            fun yForVal(v: Double): Float {
                val norm = plotFraction(v, minY, maxY)
                return h - norm * h
            }

            // Vertical scrub cursor hairline
            val cursorX = xForIndex(safeIdx)
            drawLine(
                color = editorial.foreground.copy(alpha = 0.22f),
                start = Offset(cursorX, 0f),
                end = Offset(cursorX, h),
                strokeWidth = 1.25.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
            )

            // Soft area fill for single-series line chart
            val visibleSeriesIndices = body.series.indices.filter { it !in hiddenSeries }
            if (visibleSeriesIndices.size == 1) {
                val onlyIdx = visibleSeriesIndices.first()
                val s = body.series[onlyIdx]
                val lineColor = editorial.series[onlyIdx % editorial.series.size]
                var segment = mutableListOf<Offset>()
                fun flushArea() {
                    if (segment.size >= 2) {
                        val area = Path().apply {
                            moveTo(segment.first().x, h)
                            segment.forEach { lineTo(it.x, it.y) }
                            lineTo(segment.last().x, h)
                            close()
                        }
                        drawPath(
                            path = area,
                            brush = Brush.verticalGradient(
                                colors = listOf(lineColor.copy(alpha = 0.20f), lineColor.copy(alpha = 0.0f)),
                                startY = 0f,
                                endY = h,
                            ),
                        )
                    }
                    segment = mutableListOf()
                }
                s.values.forEachIndexed { i, v ->
                    if (v == null) flushArea() else segment += Offset(xForIndex(i), yForVal(v))
                }
                flushArea()
            }

            // Draw each visible series (null breaks the line — zero fake interpolation!)
            body.series.forEachIndexed { sIdx, s ->
                if (sIdx in hiddenSeries) return@forEachIndexed
                val lineColor = editorial.series[sIdx % editorial.series.size]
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
                                strokeWidth = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        if (i == safeIdx) {
                            drawCircle(color = editorial.canvas, radius = 6.dp.toPx(), center = pt)
                            drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = pt)
                        } else if (n <= 18) {
                            drawCircle(color = lineColor, radius = 2.6.dp.toPx(), center = pt)
                        }
                        prevPoint = pt
                    }
                }
            }
        }
        if (body.xLabels.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${body.xLabels.first()}$xUnitSuffix",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = editorial.mutedForeground,
                )
                Text(
                    text = "滑动查值",
                    style = MaterialTheme.typography.labelSmall,
                    color = editorial.mutedForeground,
                )
                Text(
                    text = "${body.xLabels.last()}$xUnitSuffix",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = editorial.mutedForeground,
                )
            }
        }
    }
}

// ========== 3. Interactive Donut / Pie Chart (Direct Slice Tap Hit-Testing) ==========

@Composable
internal fun InteractivePieChartView(body: VisualBody.PieChart) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    var selectedIdx by LocalVisualSession.current.selected
    val total = remember(body) { body.slices.sumOf { it.value } }
    val safeIdx = selectedIdx.coerceIn(0, body.slices.lastIndex)
    val selected = body.slices[safeIdx]
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""
    val pct = selected.value / total * 100.0

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EditorialReadoutRow(
            leading = selected.label,
            trailing = "${VisualAnswerParser.formatCompactNumber(selected.value)}$unitSuffix (${String.format(Locale.US, "%.1f", pct)}%)",
        )
        @Composable fun Plot() {
            Box(
                modifier = Modifier.size(148.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier =
                        Modifier
                            .size(140.dp)
                            .pointerInput(body, total) {
                                detectTapGestures { tap ->
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val dx = tap.x - cx
                                    val dy = tap.y - cy
                                    val dist = sqrt(dx * dx + dy * dy)
                                    val radius = min(cx, cy)
                                    if (dist <= radius && (!body.isDonut || dist >= radius - 24.dp.toPx())) {
                                        var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0
                                        if (deg < 0.0) deg += 360.0
                                        var acc = 0.0
                                        for (i in body.slices.indices) {
                                            val sweep = body.slices[i].value / total * 360.0
                                            if (deg >= acc && deg < acc + sweep) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                selectedIdx = i
                                                break
                                            }
                                            acc += sweep
                                        }
                                    }
                                }
                            },
                ) {
                    var startAngle = -90f
                    val ringWidth = 24.dp.toPx()
                    val inset = ringWidth / 2f
                    val arcSize = Size(size.width - ringWidth, size.height - ringWidth)
                    body.slices.forEachIndexed { idx, slice ->
                        val sweep = (slice.value / total * 360.0).toFloat()
                        val sliceColor = editorial.series[idx % editorial.series.size]
                        val isSel = idx == safeIdx
                        if (body.isDonut) {
                            drawArc(
                                color = if (isSel) sliceColor else sliceColor.copy(alpha = 0.65f),
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = ringWidth, cap = StrokeCap.Butt),
                            )
                        } else {
                            drawArc(
                                color = if (isSel) sliceColor else sliceColor.copy(alpha = 0.65f),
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
                            text = "${String.format(Locale.US, "%.0f", pct)}%",
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = editorial.foreground,
                        )
                        Text(
                            text = selected.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = editorial.mutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                    }
                }
            }
        }
        @Composable fun Legend(modifier: Modifier) {
            Column(
                modifier = modifier,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                body.slices.forEachIndexed { idx, slice ->
                    val isSel = idx == safeIdx
                    val p = slice.value / total * 100.0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(EditorialTileShape)
                            .background(if (isSel) editorial.primaryBlueSoft else Color.Transparent)
                            .heightIn(min = 48.dp)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedIdx = idx
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.size(9.dp).background(editorial.series[idx % editorial.series.size], CircleShape))
                        Text(
                            text = slice.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            color = editorial.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.0f", p)}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = editorial.mutedForeground,
                        )
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 164.dp + 140.dp * LocalDensity.current.fontScale || body.slices.size > 5) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Plot()
                    Legend(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Plot()
                    Legend(Modifier.weight(1f))
                }
            }
        }
    }
}

// ========== 4. Interactive Scatter Plot ==========

@Composable
internal fun InteractiveScatterPlotView(body: VisualBody.ScatterPlot) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    var selectedIdx by LocalVisualSession.current.selected

    val positions = remember(body) {
        val minX = body.points.minOf { it.x }
        val maxX = body.points.maxOf { it.x }
        val minY = body.points.minOf { it.y }
        val maxY = body.points.maxOf { it.y }
        body.points.map { Offset(plotFraction(it.x, minX, maxX), 1f - plotFraction(it.y, minY, maxY)) }
    }

    val safeIdx = selectedIdx.coerceIn(0, body.points.lastIndex)
    val pt = body.points[safeIdx]
    val xUnit = if (body.xUnit.isNotEmpty()) " ${body.xUnit}" else ""
    val yUnit = if (body.yUnit.isNotEmpty()) " ${body.yUnit}" else ""

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EditorialReadoutRow(
            leading = pt.label,
            trailing = "(${VisualAnswerParser.formatCompactNumber(pt.x)}$xUnit, ${VisualAnswerParser.formatCompactNumber(pt.y)}$yUnit)",
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .clip(EditorialInnerCardShape)
                .background(editorial.card.copy(alpha = 0.55f))
                .padding(16.dp)
                .testTag("visual-scatter")
                .visualDrag(body, free = LocalVisualSession.current.fullScreen) { tap, _, bounds ->
                    val closest = positions.indices.minBy { i ->
                        val dx = tap.x - positions[i].x * bounds.width
                        val dy = tap.y - positions[i].y * bounds.height
                        dx * dx + dy * dy
                    }
                    if (selectedIdx != closest) {
                        if (positions.size <= 24) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedIdx = closest
                    }
                },
        ) {
            for (g in 0..3) {
                val gy = size.height * g / 3f
                drawLine(editorial.hairlineBorder, Offset(0f, gy), Offset(size.width, gy), 1.dp.toPx())
            }
            positions.forEachIndexed { idx, point ->
                val px = point.x * size.width
                val py = point.y * size.height
                val isSel = idx == safeIdx
                if (isSel) {
                    drawCircle(
                        color = editorial.primaryBlue.copy(alpha = 0.22f),
                        radius = 12.dp.toPx(),
                        center = Offset(px, py),
                    )
                }
                drawCircle(
                    color = if (isSel) editorial.primaryBlue else editorial.primaryBlue.copy(alpha = 0.62f),
                    radius = if (isSel) 5.5.dp.toPx() else 4.dp.toPx(),
                    center = Offset(px, py),
                )
            }
        }
    }
}

// ========== 5. Interactive Data Heatmap ==========

@Composable
internal fun InteractiveHeatmapView(body: VisualBody.Heatmap) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    val hScroll = rememberScrollState()
    var selRow by LocalVisualSession.current.selected
    var selCol by LocalVisualSession.current.column

    val nonNulls = remember(body) { body.values.flatten().filterNotNull() }
    val minV = nonNulls.minOrNull() ?: 0.0
    val maxV = nonNulls.maxOrNull() ?: 1.0

    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""

    val safeR = selRow.coerceIn(0, body.rows.lastIndex)
    val safeC = selCol.coerceIn(0, body.columns.lastIndex)
    val cellVal = body.values[safeR][safeC]
    val valStr = if (cellVal == null) "缺失" else "${VisualAnswerParser.formatCompactNumber(cellVal)}$unitSuffix"

    val lightHeatStart = if (editorial.isDark) Color(0xFF1F2735) else Color(0xFFF6F8FB)
    val lightHeatEnd = if (editorial.isDark) Color(0xFF3385E6) else Color(0xFF9AC9FF)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // live coordinate & value readout (`第 3 行 · 第 3 列` | `0 次`)
        EditorialReadoutRow(
            leading = "${body.rows[safeR]} · ${body.columns[safeC]}",
            trailing = valStr,
        )

        val fitsResponsively = body.columns.size <= 6
        if (fitsResponsively) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                body.rows.forEachIndexed { r, _ ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        body.columns.indices.forEach { c ->
                            val v = body.values[r][c]
                            val isSel = r == safeR && c == safeC
                            val norm = if (v != null) plotFraction(v, minV, maxV) else 0f
                            val bg = if (v == null) editorial.softTile else lerp(lightHeatStart, lightHeatEnd, norm)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(EditorialTileShape)
                                    .background(bg)
                                    .border(
                                        width = if (isSel) 1.75.dp else 0.75.dp,
                                        color = if (isSel) editorial.primaryBlue else editorial.hairlineBorder,
                                        shape = EditorialTileShape,
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selRow = r
                                        selCol = c
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (v == null) "—" else VisualAnswerParser.formatCompactNumber(v),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = editorial.foreground,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .ownAiContentHorizontalGestureOnTouch(
                        owner = horizontalGestureOwner,
                        enabled = true,
                    )
                    .horizontalScroll(hScroll),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Spacer(modifier = Modifier.width(56.dp))
                    body.columns.forEach { col ->
                        Box(modifier = Modifier.width(52.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = col,
                                style = MaterialTheme.typography.labelSmall,
                                color = editorial.mutedForeground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                body.rows.forEachIndexed { r, rowLabel ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = rowLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = editorial.mutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(56.dp),
                        )
                        body.columns.indices.forEach { c ->
                            val v = body.values[r][c]
                            val isSel = r == safeR && c == safeC
                            val norm = if (v != null) plotFraction(v, minV, maxV) else 0f
                            val bg = if (v == null) editorial.softTile else lerp(lightHeatStart, lightHeatEnd, norm)
                            Box(
                                modifier = Modifier
                                    .size(width = 52.dp, height = 38.dp)
                                    .clip(EditorialTileShape)
                                    .background(bg)
                                    .border(
                                        width = if (isSel) 1.75.dp else 0.75.dp,
                                        color = if (isSel) editorial.primaryBlue else editorial.hairlineBorder,
                                        shape = EditorialTileShape,
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selRow = r
                                        selCol = c
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (v == null) "—" else VisualAnswerParser.formatCompactNumber(v),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = editorial.foreground,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // centered continuous gradient legend bar (`0 次 [gradient] 20 次`)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${VisualAnswerParser.formatCompactNumber(minV)}$unitSuffix",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = editorial.mutedForeground,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(8.dp)
                    .clip(KiyoriUiShapes.pill)
                    .background(Brush.horizontalGradient(listOf(lightHeatStart, lightHeatEnd))),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "${VisualAnswerParser.formatCompactNumber(maxV)}$unitSuffix",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = editorial.mutedForeground,
            )
        }
    }
}

// ========== 6. Serial vs Parallel Timeline Gantt + Live Slider ==========

@Composable
internal fun TimelineSpansChartView(body: VisualBody.Timeline) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    val unitSuffix = if (body.unit.isNotEmpty()) " ${body.unit}" else ""

    val session = LocalVisualSession.current
    var selectedIndex by session.taskIndex
    val selected = body.spans.getOrNull(selectedIndex) ?: return
    var adjustedDuration by session.duration
    val minDur = 0.0
    val maxDur = timelineMaxDuration(selected.duration)
    val durations = session.timelineDurations()
    val computedLanes = remember(body, durations) {
        body.adjusted(durations).spans.withIndex()
            .groupBy { it.value.lane }
            .map { (name, spans) ->
                Triple(name ?: "执行轨道", spans, spans.maxOf { it.value.start + it.value.duration })
            }
    }

    val globalMaxEnd = remember(computedLanes) {
        val raw = computedLanes.maxOfOrNull { it.third } ?: 1.0
        val step =
            when {
                raw <= 20 -> 5.0
                raw <= 60 -> 15.0
                raw <= 200 -> 50.0
                else -> 100.0
            }
        val rounded = ceil(raw / step) * step
        if (rounded.isFinite()) rounded.coerceAtLeast(1.0) else raw
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        computedLanes.forEachIndexed { laneIdx, (laneName, spans, laneTotal) ->
            val barColor = editorial.series[laneIdx % editorial.series.size]
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = laneName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = editorial.foreground,
                    )
                    Text(
                        text = "${VisualAnswerParser.formatCompactNumber(laneTotal)}$unitSuffix",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = editorial.foreground,
                    )
                }

                spans.forEach { (index, span) ->
                    val isSelected = index == selectedIndex
                    val startFrac = (span.start / globalMaxEnd).toFloat().coerceIn(0f, 1f)
                    val widthFrac = (span.duration / globalMaxEnd).toFloat().coerceIn(0f, 1f - startFrac)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(EditorialTileShape)
                            .background(if (isSelected) editorial.card.copy(alpha = 0.7f) else Color.Transparent)
                            .semantics {
                                this.selected = isSelected
                                stateDescription = "$laneName · ${VisualAnswerParser.formatCompactNumber(span.duration)}$unitSuffix"
                            }
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedIndex = index
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = span.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) editorial.foreground else editorial.mutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(74.dp),
                        )
                        Canvas(modifier = Modifier.weight(1f).height(14.dp)) {
                            val r = 5.dp.toPx()
                            drawRoundRect(
                                color = editorial.softTile.copy(alpha = 0.55f),
                                cornerRadius = CornerRadius(r, r),
                            )
                            val barLeft = startFrac * size.width
                            val barWidth = widthFrac * size.width
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(barLeft, 0f),
                                size = Size(barWidth.coerceAtMost(size.width - barLeft), size.height),
                                cornerRadius = CornerRadius(r, r),
                            )
                        }
                        Text(
                            text = "${VisualAnswerParser.formatCompactNumber(span.duration)}$unitSuffix",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = editorial.foreground,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(52.dp),
                        )
                    }
                }
            }
        }

        // Shared bottom time axis  0  15  30  45  60`)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (body.unit.isNotEmpty()) "时间 (${body.unit})" else "时间",
                style = MaterialTheme.typography.labelSmall,
                color = editorial.mutedForeground,
                modifier = Modifier.width(74.dp),
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (tick in 0..4) {
                    val v = globalMaxEnd * (tick / 4.0)
                    Text(
                        text = VisualAnswerParser.formatCompactNumber(v),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = editorial.mutedForeground,
                    )
                }
            }
            Spacer(modifier = Modifier.width(52.dp))
        }

        // Interactive bottleneck duration slider (recomputes serial vs parallel savings live!)
        KiyoriEditorialSlider(
            label = listOfNotNull(selected.lane, "${selected.label}耗时").joinToString(" · "),
            valueText = "${VisualAnswerParser.formatCompactNumber(adjustedDuration)}$unitSuffix",
            value = adjustedDuration,
            min = minDur,
            max = maxDur,
            onValueChange = {
                adjustedDuration = (if (it < 1e12) round(it * 100) / 100 else it).coerceIn(minDur, maxDur)
            },
        )
        if (body.spans.indices.any { durations[it] != body.spans[it].duration }) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = session::resetTimeline) {
                    Text(stringResource(R.string.visual_reset_initial))
                }
            }
        }

        // Live comparison insight if 2 lanes exist (e.g., Serial vs Parallel)
        if (computedLanes.size >= 2) {
            val firstTotal = computedLanes[0].third
            val secondTotal = computedLanes[1].third
            val saved = abs(firstTotal - secondTotal)
            if (saved > 0.01) {
                Text(
                    text = "${if (firstTotal < secondTotal) computedLanes[0].first else computedLanes[1].first} 提前 ${VisualAnswerParser.formatCompactNumber(saved)}$unitSuffix 完成",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Medium,
                    color = editorial.foreground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// ========== 7. Knowledge Graph / Relationship Network ==========

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InteractiveGraphView(body: VisualBody.Graph) {
    val editorial = rememberVisualEditorialPalette()
    val haptic = LocalHapticFeedback.current
    var selectedNodeId by LocalVisualSession.current.node

    val connectedEdges = remember(body, selectedNodeId) {
        body.edges.filter { it.from == selectedNodeId || it.to == selectedNodeId }
    }
    val neighborIds = remember(connectedEdges, selectedNodeId) {
        connectedEdges.flatMap { listOf(it.from, it.to) }.toSet() + selectedNodeId
    }
    val selectedNode = body.nodes.firstOrNull { it.id == selectedNodeId }

    // Map distinct edge types/labels to solid blue / dashed orange / dotted red
    val edgeTypeCatalog = remember(body) {
        val labels = body.edges.map { it.label.ifBlank { it.style.ifBlank { "关联" } } }.distinct()
        labels.mapIndexed { idx, label ->
            val explicit = body.edges.firstOrNull { (it.label.ifBlank { it.style.ifBlank { "关联" } }) == label }?.style.orEmpty()
            val kindIdx =
                when (explicit) {
                    "solid" -> 0
                    "dashed" -> 1
                    "dotted" -> 2
                    else -> idx % 3
                }
            label to kindIdx
        }
    }
    val edgeTypeMap = remember(edgeTypeCatalog) { edgeTypeCatalog.toMap() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Measure the layout against the actual message width. Never stack hit regions on top of each other.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val linear = body.nodes.size > 7 || maxWidth < 300.dp * scale || body.nodes.any { it.label.length > 4 }
            if (linear) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    body.nodes.forEach { node ->
                        EditorialPillButton(node.label, node.id == selectedNodeId, {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedNodeId = node.id
                        }, modifier = Modifier.semantics { selected = node.id == selectedNodeId }, useBlueAccent = true)
                    }
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Direct pill-node stage (Canvas semantic edges + clickable rounded-pill labels on top!)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp * scale),
                ) {
                    val density = LocalDensity.current
                    val widthPx = with(density) { maxWidth.toPx() }
                    val heightPx = with(density) { maxHeight.toPx() }
                    val cx = widthPx / 2f
                    val cy = heightPx / 2f
                    val rx = widthPx * 0.34f
                    val ry = (heightPx * 0.36f).coerceAtLeast(64f)

                    val nodePositions = remember(body, widthPx, heightPx) {
                        val n = body.nodes.size
                        if (n <= 1) {
                            body.nodes.associate { it.id to Offset(cx, cy) }
                        } else if (n in 5..7) {
                            // Place highest-degree node in center
                            val degrees = body.nodes.associate { node ->
                                node.id to body.edges.count { it.from == node.id || it.to == node.id }
                            }
                            val hub = body.nodes.maxByOrNull { degrees[it.id] ?: 0 } ?: body.nodes.first()
                            val outer = body.nodes.filter { it.id != hub.id }
                            buildMap {
                                put(hub.id, Offset(cx, cy))
                                outer.forEachIndexed { idx, node ->
                                    val angle = 2.0 * PI * idx / outer.size - PI / 2.0
                                    put(node.id, Offset(cx + (rx * cos(angle)).toFloat(), cy + (ry * sin(angle)).toFloat()))
                                }
                            }
                        } else {
                            body.nodes.mapIndexed { idx, node ->
                                val angle = 2.0 * PI * idx / n - PI / 2.0
                                node.id to Offset(cx + (rx * cos(angle)).toFloat(), cy + (ry * sin(angle)).toFloat())
                            }.toMap()
                        }
                    }

                    // Semantic edge layer
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        body.edges.forEach { edge ->
                            val a = nodePositions[edge.from] ?: return@forEach
                            val b = nodePositions[edge.to] ?: return@forEach
                            val isHighlighted = edge.from == selectedNodeId || edge.to == selectedNodeId
                            val key = edge.label.ifBlank { edge.style.ifBlank { "关联" } }
                            val styleIdx = edgeTypeMap[key] ?: 0
                            val baseColor =
                                when (styleIdx) {
                                    1 -> editorial.orange
                                    2 -> editorial.red
                                    else -> editorial.primaryBlue
                                }
                            val pathEffect =
                                when (styleIdx) {
                                    1 -> PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                    2 -> PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f)
                                    else -> null
                                }
                            drawLine(
                                color = baseColor.copy(alpha = if (isHighlighted) 0.92f else 0.20f),
                                start = a,
                                end = b,
                                strokeWidth = if (isHighlighted) 2.25.dp.toPx() else 1.5.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = pathEffect,
                            )
                        }
                    }

                    // Crisp pill-shaped interactive nodes with labels directly on canvas!
                    body.nodes.forEach { node ->
                        val center = nodePositions[node.id] ?: Offset(cx, cy)
                        val isSelected = node.id == selectedNodeId
                        val isNeighbor = node.id in neighborIds
                        var pillSize by remember(node.id) { mutableStateOf(IntSize.Zero) }
                        val nodeAlpha by animateFloatAsState(
                            targetValue = if (isSelected || isNeighbor) 1f else 0.34f,
                            animationSpec = KiyoriMotion.fastEffectsSpec(false),
                            label = "graphNodeAlpha",
                        )
                        Surface(
                            modifier =
                                Modifier
                                    .widthIn(max = maxWidth * .31f)
                                    .onSizeChanged { pillSize = it }
                                    .offset {
                                        IntOffset(
                                            x = (center.x - pillSize.width / 2f).roundToInt(),
                                            y = (center.y - pillSize.height / 2f).roundToInt(),
                                        )
                                    }
                                    .alpha(nodeAlpha)
                                    .clip(EditorialTileShape)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedNodeId = node.id
                                    },
                            shape = EditorialTileShape,
                            color = if (isSelected) editorial.primaryBlue else editorial.canvas,
                            border =
                                if (isSelected) null
                                else BorderStroke(0.9.dp, editorial.strongBorder),
                            shadowElevation = if (isSelected) 2.dp else 0.dp,
                        ) {
                            Text(
                                text = node.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) editorial.onPrimaryBlue else editorial.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }

                // Centered semantic line legend (`━━ 盟约   ┄┄ 商路   ··· 冲突`)
                if (edgeTypeCatalog.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        edgeTypeCatalog.take(6).forEach { (label, styleIdx) ->
                            val color =
                                when (styleIdx) {
                                    1 -> editorial.orange
                                    2 -> editorial.red
                                    else -> editorial.primaryBlue
                                }
                            EditorialLegendChip(
                                color = color,
                                label = label,
                                lineStyle = true,
                                dashed = styleIdx == 1,
                                dotted = styleIdx == 2,
                            )
                        }
                    }
                }
            }
        }

        // Selected node summary & direct relations
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${selectedNode?.label ?: selectedNodeId} · ${connectedEdges.size} 条直接关系",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = editorial.foreground,
            )
            if (connectedEdges.isNotEmpty()) {
                val nodeLabels = remember(body) { body.nodes.associate { it.id to it.label } }
                val groupedText =
                    connectedEdges
                        .groupBy { it.label.ifBlank { "关联" } }
                        .entries
                        .joinToString("   ") { (rel, edges) ->
                            val targets =
                                edges.map { e ->
                                    val otherId = if (e.from == selectedNodeId) e.to else e.from
                                    nodeLabels[otherId] ?: otherId
                                }.distinct().joinToString("、")
                            "$rel：$targets"
                        }
                Text(
                    text = groupedText,
                    style = MaterialTheme.typography.bodySmall,
                    color = editorial.mutedForeground,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ========== 8A. Physics Water Mixing Lab with 3 Drawn Glass Beakers ==========

@Composable
internal fun WeightedMixCalculatorView(body: VisualBody.WeightedMixCalculator) {
    val editorial = rememberVisualEditorialPalette()
    var coldMl by LocalVisualSession.current.coldMl
    var hotMl by LocalVisualSession.current.hotMl
    var coldC by LocalVisualSession.current.coldC
    var hotC by LocalVisualSession.current.hotC

    val isModified =
        abs(coldMl - body.coldMl) > 0.5 ||
            abs(hotMl - body.hotMl) > 0.5 ||
            abs(coldC - body.coldC) > 0.1 ||
            abs(hotC - body.hotC) > 0.1

    val res = VisualAnswerGeometryEngine.computeWeightedMix(coldMl, hotMl, coldC, hotC)
    val hotRatioPct = (hotMl / res.totalMl.coerceAtLeast(1.0) * 100.0)

    fun colorForTemp(tempC: Double): Color {
        val t = (tempC / 100.0).toFloat().coerceIn(0f, 1f)
        val icyBlue = Color(0xFF4BA3FF)
        val lukewarm = Color(0xFF9EA8C8)
        val warmOrange = Color(0xFFF3883B)
        return if (t < 0.5f) {
            lerp(icyBlue, lukewarm, t * 2f)
        } else {
            lerp(lukewarm, warmOrange, (t - 0.5f) * 2f)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 3-Beaker Visual Stage (`冷水 + 热水 = 混合后`)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BeakerUnit(
                title = "冷水",
                tempC = coldC,
                volumeMl = coldMl,
                maxCapacityMl = 1000.0,
                liquidColor = colorForTemp(coldC),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "+",
                style = MaterialTheme.typography.titleMedium,
                color = editorial.mutedForeground,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            BeakerUnit(
                title = "热水",
                tempC = hotC,
                volumeMl = hotMl,
                maxCapacityMl = 1000.0,
                liquidColor = colorForTemp(hotC),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "=",
                style = MaterialTheme.typography.titleMedium,
                color = editorial.mutedForeground,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            BeakerUnit(
                title = "混合后",
                tempC = res.finalTempC,
                volumeMl = res.totalMl,
                maxCapacityMl = 1000.0,
                liquidColor = colorForTemp(res.finalTempC),
                modifier = Modifier.weight(1f),
            )
        }

        // 2×2 compact slider grid (`冷水量 | 热水量` / `冷水温度 | 热水温度`)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            KiyoriEditorialSlider(
                label = "冷水量",
                valueText = "${VisualAnswerParser.formatCompactNumber(coldMl)} mL",
                value = coldMl,
                min = 10.0,
                max = 1000.0,
                compact = true,
                onValueChange = { coldMl = round(it / 10.0) * 10.0 },
                modifier = Modifier.weight(1f),
            )
            KiyoriEditorialSlider(
                label = "热水量",
                valueText = "${VisualAnswerParser.formatCompactNumber(hotMl)} mL",
                value = hotMl,
                min = 10.0,
                max = 1000.0,
                compact = true,
                onValueChange = { hotMl = round(it / 10.0) * 10.0 },
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            KiyoriEditorialSlider(
                label = "冷水温度",
                valueText = "${VisualAnswerParser.formatCompactNumber(coldC)} °C",
                value = coldC,
                min = 0.0,
                max = 100.0,
                compact = true,
                onValueChange = { coldC = round(it) },
                modifier = Modifier.weight(1f),
            )
            KiyoriEditorialSlider(
                label = "热水温度",
                valueText = "${VisualAnswerParser.formatCompactNumber(hotC)} °C",
                value = hotC,
                min = 0.0,
                max = 100.0,
                compact = true,
                onValueChange = { hotC = round(it) },
                modifier = Modifier.weight(1f),
            )
        }

        // centered summary (`混合水温 29.2 °C，热水占比 27.8%`)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "混合水温 ${String.format(Locale.US, "%.1f", res.finalTempC)} °C，热水占比 ${String.format(Locale.US, "%.1f", hotRatioPct)}%",
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = editorial.foreground,
                textAlign = TextAlign.Center,
            )
            if (isModified) {
                TextButton(
                    onClick = {
                        coldMl = body.coldMl
                        hotMl = body.hotMl
                        coldC = body.coldC
                        hotC = body.hotC
                    },
                ) {
                    Text(stringResource(R.string.visual_reset_initial), color = editorial.primaryBlue)
                }
            }
        }
    }
}

@Composable
private fun BeakerUnit(
    title: String,
    tempC: Double,
    volumeMl: Double,
    maxCapacityMl: Double,
    liquidColor: Color,
    modifier: Modifier = Modifier,
) {
    val editorial = rememberVisualEditorialPalette()
    val fillFrac by animateFloatAsState(
        targetValue = (volumeMl / maxCapacityMl).toFloat().coerceIn(0.04f, 0.96f),
        animationSpec = KiyoriMotion.fastEffectsSpec(false),
        label = "beakerFill",
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = editorial.foreground,
        )

        Canvas(
            modifier = Modifier.width(68.dp).height(112.dp),
        ) {
            val strokePx = 1.6.dp.toPx()
            val inset = 4.dp.toPx()
            val left = inset
            val right = size.width - inset
            val top = 4.dp.toPx()
            val bottom = size.height - inset
            val beakerW = right - left
            val beakerH = bottom - top
            val cornerR = 12.dp.toPx()

            val glassPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(left, top, right, bottom),
                        topLeft = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        topRight = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        bottomLeft = CornerRadius(cornerR, cornerR),
                        bottomRight = CornerRadius(cornerR, cornerR),
                    )
                )
            }

            // Glass interior fill
            drawPath(path = glassPath, color = editorial.card.copy(alpha = 0.55f))

            // Clipped liquid inside beaker
            clipPath(glassPath) {
                val liquidH = beakerH * fillFrac
                val liquidTop = bottom - liquidH
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(liquidColor.copy(alpha = 0.72f), liquidColor.copy(alpha = 0.92f)),
                        startY = liquidTop,
                        endY = bottom,
                    ),
                    topLeft = Offset(left, liquidTop),
                    size = Size(beakerW, liquidH),
                )
                // Crisp meniscus line at liquid surface
                drawLine(
                    color = liquidColor,
                    start = Offset(left, liquidTop),
                    end = Offset(right, liquidTop),
                    strokeWidth = 2.dp.toPx(),
                )
            }

            // Graduation tick marks on left wall
            for (t in 1..3) {
                val ty = bottom - beakerH * (t / 4f)
                drawLine(
                    color = editorial.mutedForeground.copy(alpha = 0.40f),
                    start = Offset(left + 4.dp.toPx(), ty),
                    end = Offset(left + 12.dp.toPx(), ty),
                    strokeWidth = 1.1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Beaker glass U-outline (open top rim + rounded bottom)
            val outlinePath = Path().apply {
                moveTo(left - 2.dp.toPx(), top)
                lineTo(left, top)
                lineTo(left, bottom - cornerR)
                quadraticTo(left, bottom, left + cornerR, bottom)
                lineTo(right - cornerR, bottom)
                quadraticTo(right, bottom, right, bottom - cornerR)
                lineTo(right, top)
                lineTo(right + 2.dp.toPx(), top)
            }
            drawPath(
                path = outlinePath,
                color = editorial.strongBorder.copy(alpha = 0.75f),
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${String.format(Locale.US, "%.1f", tempC).removeSuffix(".0")} °C",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = editorial.foreground,
            )
            Text(
                text = "${VisualAnswerParser.formatCompactNumber(volumeMl)} mL",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = editorial.mutedForeground,
            )
        }
    }
}

// ========== 8B. Native Formula Calculator (Zero-JS SafeMathExpressionEvaluator) ==========

@Composable
internal fun FormulaCalculatorView(body: VisualBody.FormulaCalculator) {
    val editorial = rememberVisualEditorialPalette()
    val values = LocalVisualSession.current.inputs
    val isModified = body.inputs.any { (values[it.id] ?: it.defaultValue) != it.defaultValue }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val varMap = body.inputs.associate { it.id to (values[it.id] ?: it.defaultValue) }
        body.outputs.chunked(2).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        shape = EditorialInnerCardShape,
                        color = editorial.card,
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = out.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = editorial.mutedForeground,
                            )
                            Text(
                                text = display,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = editorial.foreground,
                            )
                        }
                    }
                }
            }
        }

        body.inputs.forEach { input ->
            val current = values[input.id] ?: input.defaultValue
            KiyoriEditorialSlider(
                label = input.label,
                valueText = "${VisualAnswerParser.formatCompactNumber(current)} ${input.unit}".trim(),
                value = current,
                min = input.min,
                max = input.max,
                step = input.step,
                onValueChange = { values[input.id] = it },
            )
        }

        if (isModified) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(
                    onClick = { body.inputs.forEach { values[it.id] = it.defaultValue } },
                ) {
                    Text(stringResource(R.string.visual_reset_initial), color = editorial.primaryBlue)
                }
            }
        }
    }
}

// ========== 9. Interactive 3D Cube Slicing Geometry ==========

@Composable
internal fun CubeSliceGeometryView(body: VisualBody.CubeSliceGeometry) {
    val editorial = rememberVisualEditorialPalette()
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    var normalMode by LocalVisualSession.current.normal
    var offset by LocalVisualSession.current.offset
    var yawDeg by LocalVisualSession.current.yaw
    var pitchDeg by LocalVisualSession.current.pitch

    val result = remember(body.edgeCm, normalMode, offset) {
        VisualAnswerGeometryEngine.computeCubeSlice(
            edgeCm = body.edgeCm,
            normalMode = normalMode,
            offsetRatio = offset,
        )
    }
    val signedDistCm = remember(body.edgeCm, normalMode, offset) {
        VisualAnswerGeometryEngine.computeCubeSliceDistanceCm(
            edgeCm = body.edgeCm,
            normalMode = normalMode,
            offsetRatio = offset,
        )
    }

    val modes = VisualAnswerGeometryEngine.CubeNormalMode.entries
    val modeLabels = listOf("平行于面", "沿面对角线", "垂直体对角线")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // top segmented pill bar!
        EditorialSegmentedPills(
            options = modeLabels,
            selectedIndex = modes.indexOf(normalMode).coerceAtLeast(0),
            onSelect = { idx -> normalMode = modes[idx] },
        )

        // clean 2-column stage: Left 3D (draggable to rotate!) + Right 2D true cross-section
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1.12f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(178.dp)
                        .ownAiContentHorizontalGestureOnTouch(owner = horizontalGestureOwner, enabled = true)
                        .visualDrag(body, free = LocalVisualSession.current.fullScreen) { _, delta, bounds ->
                            yawDeg = ((yawDeg + delta.x * 180.0 / bounds.width.coerceAtLeast(1)) % 360.0 + 360.0) % 360.0
                            pitchDeg = (pitchDeg + delta.y * 90.0 / bounds.height.coerceAtLeast(1)).coerceIn(-45.0, 60.0)
                        },
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val scale = (min(size.width, size.height) * 0.45f) / body.edgeCm.toFloat().coerceAtLeast(0.1f)
                    val verts = VisualAnswerGeometryEngine.scaledCubeVertices(body.edgeCm)
                    val projected = verts.map { p ->
                        val q = VisualAnswerGeometryEngine.project3dPointWithDepth(p, yawDeg, pitchDeg)
                        Pair(Offset(cx + (q.x * scale).toFloat(), cy + (q.y * scale).toFloat()), q.depth)
                    }
                    // Identify back-most vertex so its 3 incident edges draw cleanly dashed
                    val backVertexIdx = projected.indices.minByOrNull { projected[it].second } ?: -1
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

                    // Draw back dashed edges first
                    VisualAnswerGeometryEngine.cubeEdges.forEach { (i0, i1) ->
                        val isHidden = i0 == backVertexIdx || i1 == backVertexIdx
                        if (isHidden) {
                            drawLine(
                                color = editorial.mutedForeground.copy(alpha = 0.45f),
                                start = projected[i0].first,
                                end = projected[i1].first,
                                strokeWidth = 1.25.dp.toPx(),
                                pathEffect = dashEffect,
                            )
                        }
                    }

                    // Draw translucent Cobalt Blue slice polygon + vertex dots
                    if (result.vertices3d.size >= 3) {
                        val pts = result.vertices3d.map { p ->
                            val q = VisualAnswerGeometryEngine.project3dPointWithDepth(p, yawDeg, pitchDeg)
                            Offset(cx + (q.x * scale).toFloat(), cy + (q.y * scale).toFloat())
                        }
                        val path = Path().apply {
                            pts.forEachIndexed { idx, pt ->
                                if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                            }
                            close()
                        }
                        drawPath(path, color = editorial.primaryBlue.copy(alpha = 0.22f))
                        drawPath(path, color = editorial.primaryBlue, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
                        pts.forEach { pt ->
                            drawCircle(color = editorial.primaryBlue, radius = 3.2.dp.toPx(), center = pt)
                        }
                    }

                    // Draw front solid cube edges cleanly on top
                    VisualAnswerGeometryEngine.cubeEdges.forEach { (i0, i1) ->
                        val isHidden = i0 == backVertexIdx || i1 == backVertexIdx
                        if (!isHidden) {
                            drawLine(
                                color = editorial.foreground.copy(alpha = 0.65f),
                                start = projected[i0].first,
                                end = projected[i1].first,
                                strokeWidth = 1.4.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
                Text(
                    text = "三维视图",
                    style = MaterialTheme.typography.labelSmall,
                    color = editorial.mutedForeground,
                )
            }

            Column(
                modifier = Modifier.weight(0.88f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxWidth().height(178.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = (body.edgeCm * sqrt(3.0) * 0.5).toFloat().coerceAtLeast(0.1f)
                    val scale = (min(size.width, size.height) * 0.42f) / maxR
                    if (result.vertices2d.size >= 3) {
                        val pts = result.vertices2d.map { p ->
                            Offset(cx + (p.x * scale).toFloat(), cy - (p.y * scale).toFloat())
                        }
                        val path = Path().apply {
                            pts.forEachIndexed { idx, pt ->
                                if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                            }
                            close()
                        }
                        drawPath(path, color = editorial.primaryBlue.copy(alpha = 0.22f))
                        drawPath(path, color = editorial.primaryBlue, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
                        pts.forEach { pt ->
                            drawCircle(color = editorial.primaryBlue, radius = 2.8.dp.toPx(), center = pt)
                        }
                    }
                }
                Text(
                    text = "切面正视图",
                    style = MaterialTheme.typography.labelSmall,
                    color = editorial.mutedForeground,
                )
            }
        }

        // centered bold readout (`六边形 · 面积 5.17 cm²`)
        Text(
            text = "${result.shapeLabel} · 面积 ${String.format(Locale.US, "%.2f", result.areaCm2)} cm²",
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = editorial.foreground,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        val distLabel =
            when {
                abs(signedDistCm) < 0.005 -> "中心截面"
                signedDistCm < 0.0 -> "距中心 ${String.format(Locale.US, "%.2f", abs(signedDistCm))} cm（反向）"
                else -> "距中心 ${String.format(Locale.US, "%.2f", signedDistCm)} cm"
            }

        KiyoriEditorialSlider(
            label = "切面位置",
            valueText = distLabel,
            value = offset,
            min = -1.0,
            max = 1.0,
            onValueChange = { offset = round(it * 40.0) / 40.0 },
        )
        KiyoriEditorialSlider(
            label = "观察角度",
            valueText = "${round(yawDeg).toInt()}°",
            value = yawDeg,
            min = 0.0,
            max = 360.0,
            onValueChange = { yawDeg = round(it) },
        )
    }
}

// ========== 10. Interactive BFS Shortest Path Lab ==========

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GridPathfinderView(body: VisualBody.GridPathfinder) {
    val editorial = rememberVisualEditorialPalette()
    val reducedMotion = rememberKiyoriReducedMotion()
    val haptic = LocalHapticFeedback.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()

    var walls by LocalVisualSession.current.walls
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
            delay(55)
            visibleVisitedCount = step
        }
        isPlaying = false
    }

    val shownVisited = remember(bfs, visibleVisitedCount) {
        bfs.visitedOrder.take(visibleVisitedCount).toSet()
    }
    val showPath = visibleVisitedCount >= bfs.visitedOrder.size && bfs.reachable
    val pathSet = remember(bfs) { bfs.shortestPath.toSet() }

    val wallFillColor = if (editorial.isDark) Color(0xFF5A5D66) else Color(0xFF6B7079)
    val exploredColor = if (editorial.isDark) Color(0xFF8C5328) else Color(0xFFF6B586)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // top pill action bar (`播放搜索` solid ink + `还原地图` hairline outline)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EditorialPillButton(
                text = stringResource(if (isPlaying) R.string.visual_grid_stop else R.string.visual_grid_play),
                primary = true,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    isPlaying = !isPlaying
                },
            )
            EditorialPillButton(
                text = stringResource(R.string.visual_reset_initial),
                primary = false,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    isPlaying = false
                    walls = body.walls
                    visibleVisitedCount = bfs.visitedOrder.size
                },
            )
            EditorialPillButton(
                text = stringResource(R.string.visual_grid_step),
                primary = false,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    isPlaying = false
                    visibleVisitedCount =
                        if (visibleVisitedCount >= bfs.visitedOrder.size) 1
                        else (visibleVisitedCount + 1).coerceAtMost(bfs.visitedOrder.size)
                },
            )
        }

        // Unified responsive square-tile grid supporting BOTH tap AND continuous drag wall painting!
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val gapDp = minOf(5.dp, maxWidth / (body.cols * 5))
            val maxW = maxWidth
            val cellSizeDp = ((maxW - gapDp * (body.cols - 1)) / body.cols).coerceIn(1.dp, 46.dp)
            val totalGridWidthDp = cellSizeDp * body.cols + gapDp * (body.cols - 1)
            val totalGridHeightDp = cellSizeDp * body.rows + gapDp * (body.rows - 1)
            val cellPx = with(density) { cellSizeDp.toPx() }
            val gapPx = with(density) { gapDp.toPx() }
            val pitchPx = cellPx + gapPx
            fun cellAt(pos: Offset): VisualAnswerGeometryEngine.GridCell? {
                val col = floor(pos.x / pitchPx).toInt()
                val row = floor(pos.y / pitchPx).toInt()
                if (row !in 0 until body.rows || col !in 0 until body.cols) return null
                val cell = VisualAnswerGeometryEngine.GridCell(row, col)
                return cell.takeUnless { it == body.start || it == body.end }
            }
            val stroke = remember(body) { GridStroke() }

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = totalGridWidthDp, height = totalGridHeightDp)
                        .ownAiContentHorizontalGestureOnTouch(owner = horizontalGestureOwner, enabled = true)
                        .testTag("visual-grid")
                        .visualDrag(body to pitchPx, free = LocalVisualSession.current.fullScreen,
                            onStart = { position ->
                                stroke.before = walls
                                stroke.first = cellAt(position)
                                stroke.add = stroke.first !in walls
                            },
                            onFinish = { committed ->
                                if (!committed) stroke.before?.let { walls = it }
                                stroke.before = null
                            },
                        ) { position, _, _ ->
                            val first = stroke.first ?: return@visualDrag
                            val cell = cellAt(position) ?: return@visualDrag
                            isPlaying = false
                            val next = if (stroke.add) walls + first + cell else walls - first - cell
                            if (next != walls) {
                                walls = next
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cornerR = (cellPx * 0.22f).coerceIn(4f, 10.dp.toPx())
                        for (r in 0 until body.rows) {
                            for (c in 0 until body.cols) {
                                val cell = VisualAnswerGeometryEngine.GridCell(r, c)
                                val isStart = cell == body.start
                                val isEnd = cell == body.end
                                val isWall = cell in walls
                                val isPath = showPath && cell in pathSet && !isStart && !isEnd
                                val isVisited = cell in shownVisited && !isStart && !isEnd && !isPath

                                val left = c * pitchPx
                                val top = r * pitchPx
                                val tileRect = Rect(left, top, left + cellPx, top + cellPx)

                                val fillColor =
                                    when {
                                        isStart || isEnd -> editorial.canvas
                                        isWall -> wallFillColor
                                        isPath -> editorial.primaryBlue
                                        isVisited -> exploredColor
                                        else -> editorial.softTile
                                    }

                                drawRoundRect(
                                    color = fillColor,
                                    topLeft = Offset(left, top),
                                    size = Size(cellPx, cellPx),
                                    cornerRadius = CornerRadius(cornerR, cornerR),
                                )

                                // Diagonal-hatched wall texture (`///`)!
                                if (isWall) {
                                    val tilePath = Path().apply {
                                        addRoundRect(RoundRect(tileRect, CornerRadius(cornerR, cornerR)))
                                    }
                                    clipPath(tilePath) {
                                        val stripeStep = (cellPx * 0.30f).coerceAtLeast(8f)
                                        val stripeColor = Color.White.copy(alpha = 0.28f)
                                        var x = left - cellPx
                                        while (x < left + cellPx * 2f) {
                                            drawLine(
                                                color = stripeColor,
                                                start = Offset(x, top + cellPx),
                                                end = Offset(x + cellPx, top),
                                                strokeWidth = 1.6.dp.toPx(),
                                            )
                                            x += stripeStep
                                        }
                                    }
                                }

                                if (isStart || isEnd) {
                                    drawRoundRect(
                                        color = editorial.strongBorder,
                                        topLeft = Offset(left, top),
                                        size = Size(cellPx, cellPx),
                                        cornerRadius = CornerRadius(cornerR, cornerR),
                                        style = Stroke(width = 1.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }

                    // Crisp centered `起` and `终` labels
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((body.start.col * pitchPx).roundToInt(), (body.start.row * pitchPx).roundToInt()) }
                            .size(cellSizeDp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "起",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = editorial.foreground,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((body.end.col * pitchPx).roundToInt(), (body.end.row * pitchPx).roundToInt()) }
                            .size(cellSizeDp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "终",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = editorial.foreground,
                        )
                    }
                }
            }
        }

        // centered legend (`墙体 · 已搜索 · 最短路径`) + live status
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EditorialLegendChip(color = wallFillColor, label = "墙体", hatched = true)
            EditorialLegendChip(color = exploredColor, label = "已搜索")
            EditorialLegendChip(color = editorial.primaryBlue, label = "最短路径")
        }

        val statusText =
            when {
                !bfs.reachable -> "终点不可达"
                showPath -> "最短路径 ${bfs.distanceSteps} 步 · 共探索 ${bfs.visitedOrder.size} 格"
                else -> "正在搜索：$visibleVisitedCount / ${bfs.visitedOrder.size}"
            }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = if (!bfs.reachable) editorial.foreground else editorial.foreground,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private class GridStroke {
    var before: Set<VisualAnswerGeometryEngine.GridCell>? = null
    var first: VisualAnswerGeometryEngine.GridCell? = null
    var add = true
}
