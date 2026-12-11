package com.kiyori.feature.toolbox.screens.performance

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.performance.monitor.CpuClusterInfo
import com.kiyori.runtime.performance.monitor.FrameHistogramBucket
import com.kiyori.runtime.performance.monitor.MemorySnapshot
import com.kiyori.runtime.performance.monitor.MonitorCore
import com.kiyori.runtime.performance.monitor.ThermalCategory
import com.kiyori.runtime.performance.monitor.ThermalSensorReading
import com.kiyori.ui.components.KiyoriStatusBadge
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 240° 仪表盘弧形进度指示器，自动遵守 Kiyori 减弱动效与语义色规范。
 */
@Composable
internal fun RadialTelemetryGauge(
    progress: Float?,
    valueText: String,
    unitText: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    strokeWidth: Dp = 7.dp,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "telemetryGaugeProgress",
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)
            val startAngle = 150f
            val totalSweep = 240f

            drawArc(
                color = trackColor,
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (progress != null && animatedProgress > 0.005f) {
                drawArc(
                    color = accentColor,
                    startAngle = startAngle,
                    sweepAngle = totalSweep * animatedProgress,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (unitText.isNotEmpty()) {
                Text(
                    text = unitText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 轻量级微折线图，适用于紧凑卡片与悬浮窗 HUD。
 */
@Composable
internal fun MiniSparkline(
    values: List<Double?>,
    accentColor: Color,
    modifier: Modifier = Modifier,
    minimumPeak: Double = 10.0,
) {
    val finite = values.filterNotNull().filter { it.isFinite() }
    val minVal = finite.minOrNull()?.coerceAtMost(0.0) ?: 0.0
    val maxVal = maxOf(minimumPeak, finite.maxOrNull() ?: minimumPeak)
    val range = (maxVal - minVal).coerceAtLeast(1e-3)

    Canvas(modifier = modifier) {
        if (values.size < 2 || finite.isEmpty()) return@Canvas
        val step = size.width / (values.size - 1).coerceAtLeast(1)
        val strokePx = 1.8.dp.toPx()

        var segPath: Path? = null
        var areaPath: Path? = null
        var segStartX = 0f
        var lastX = 0f

        fun flushSegment() {
            val line = segPath ?: return
            val fill = areaPath
            if (fill != null) {
                fill.lineTo(lastX, size.height)
                fill.lineTo(segStartX, size.height)
                fill.close()
                drawPath(
                    path = fill,
                    brush = Brush.verticalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.28f), accentColor.copy(alpha = 0.0f)),
                    ),
                )
            }
            drawPath(
                path = line,
                color = accentColor,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            segPath = null
            areaPath = null
        }

        values.forEachIndexed { idx, value ->
            if (value == null || !value.isFinite()) {
                flushSegment()
            } else {
                val x = idx * step
                val norm = ((value - minVal) / range).coerceIn(0.0, 1.0).toFloat()
                val y = size.height * (1f - norm)
                if (segPath == null) {
                    segPath = Path().apply { moveTo(x, y) }
                    areaPath = Path().apply { moveTo(x, y) }
                    segStartX = x
                } else {
                    segPath?.lineTo(x, y)
                    areaPath?.lineTo(x, y)
                }
                lastX = x
            }
        }
        flushSegment()
    }
}

/**
 * 企业级交互式趋势图：
 * - 渐变填充 + 平滑折线，严格保留 null 间断不伪造连续数据；
 * - 支持横向触摸拖拽探针（Scrubbing Crosshair），实时查看任意时间点数值；
 * - 自动渲染 Y 轴刻度、可选参考阈值虚线、以及最低/平均/最高统计胶囊。
 */
@Composable
internal fun InteractiveTelemetryChart(
    values: List<Double?>,
    unit: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    timestampsMs: List<Long?> = emptyList(),
    minimumPeak: Double = 1.0,
    allowNegative: Boolean = false,
    referenceLine: Double? = null,
    height: Dp = 156.dp,
) {
    val finite = remember(values) { values.filterNotNull().filter { it.isFinite() } }
    val minData = finite.minOrNull() ?: 0.0
    val maxData = finite.maxOrNull() ?: minimumPeak
    val chartMin = if (allowNegative) minOf(0.0, minData * 1.1) else 0.0
    val chartMax = maxOf(
        minimumPeak,
        if (maxData > 0.0) maxData * 1.12 else minimumPeak,
        referenceLine ?: 0.0,
    )
    val chartRange = (chartMax - chartMin).coerceAtLeast(1e-3)

    var inspectedIndex by remember(values.size) { mutableStateOf<Int?>(null) }

    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val refColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
    val crosshairColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val surfaceColor = MaterialTheme.colorScheme.surface

    val summaryText = if (finite.isEmpty()) {
        "暂无有效采样趋势"
    } else {
        String.format(
            androidx.compose.ui.platform.LocalConfiguration.current.locales[0],
            "最低 %.1f · 平均 %.1f · 最高 %.1f %s",
            finite.min(),
            finite.average(),
            finite.max(),
            unit,
        )
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 顶部统计摘要或当前触摸探针值
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val activeIdx = inspectedIndex?.takeIf { it in values.indices }
            if (activeIdx != null) {
                val activeVal = values[activeIdx]
                val ts = timestampsMs.getOrNull(activeIdx)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KiyoriStatusBadge(
                        label = "${monitorNumber(activeVal)} $unit",
                        containerColor = accentColor.copy(alpha = 0.16f),
                        contentColor = accentColor,
                    )
                    if (ts != null) {
                        Text(
                            text = "偏移 ${formatDurationClock(ts)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = if (activeIdx != null) "松开恢复" else "拖动查看明细",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }

        // 刻度 + 画布
        Box(modifier = Modifier.fillMaxWidth().height(height)) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .semantics { contentDescription = summaryText }
                    .pointerInput(values.size) {
                        detectTapGestures(
                            onPress = { offset ->
                                if (values.isNotEmpty() && size.width > 0) {
                                    val idx = ((offset.x / size.width) * (values.size - 1))
                                        .roundToInt().coerceIn(0, values.lastIndex)
                                    inspectedIndex = idx
                                }
                                tryAwaitRelease()
                                inspectedIndex = null
                            },
                        )
                    }
                    .pointerInput(values.size) {
                        detectHorizontalDragGestures(
                            onDragEnd = { inspectedIndex = null },
                            onDragCancel = { inspectedIndex = null },
                            onHorizontalDrag = { change, _ ->
                                if (values.isNotEmpty() && size.width > 0) {
                                    val idx = ((change.position.x / size.width) * (values.size - 1))
                                        .roundToInt().coerceIn(0, values.lastIndex)
                                    inspectedIndex = idx
                                }
                            },
                        )
                    },
            ) {
                val topPad = 8.dp.toPx()
                val bottomPad = 8.dp.toPx()
                val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                // 水平网格线
                for (i in 0..3) {
                    val y = topPad + plotHeight * i / 3f
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 0.75.dp.toPx(),
                        pathEffect = if (i in 1..2) dashEffect else null,
                    )
                }

                // 可选参考阈值线（如 60 FPS / 42 °C）
                if (referenceLine != null && referenceLine in chartMin..chartMax) {
                    val refY = topPad + plotHeight * (1f - ((referenceLine - chartMin) / chartRange).toFloat())
                    drawLine(
                        color = refColor,
                        start = Offset(0f, refY),
                        end = Offset(size.width, refY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                }

                if (values.isEmpty()) return@Canvas

                val step = size.width / (values.size - 1).coerceAtLeast(1)
                fun yFor(v: Double): Float {
                    val norm = ((v - chartMin) / chartRange).coerceIn(0.0, 1.0).toFloat()
                    return topPad + plotHeight * (1f - norm)
                }

                var segLine: Path? = null
                var segArea: Path? = null
                var segStartX = 0f
                var lastX = 0f
                var singlePoint: Offset? = null
                var segPoints = 0

                fun flush() {
                    val line = segLine ?: return
                    if (segPoints == 1 && singlePoint != null) {
                        drawCircle(accentColor, radius = 3.dp.toPx(), center = singlePoint!!)
                    } else {
                        segArea?.let { area ->
                            area.lineTo(lastX, topPad + plotHeight)
                            area.lineTo(segStartX, topPad + plotHeight)
                            area.close()
                            drawPath(
                                path = area,
                                brush = Brush.verticalGradient(
                                    colors = listOf(accentColor.copy(alpha = 0.24f), accentColor.copy(alpha = 0.01f)),
                                    startY = topPad,
                                    endY = topPad + plotHeight,
                                ),
                            )
                        }
                        drawPath(
                            path = line,
                            color = accentColor,
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    segLine = null
                    segArea = null
                    singlePoint = null
                    segPoints = 0
                }

                values.forEachIndexed { idx, v ->
                    if (v == null || !v.isFinite()) {
                        flush()
                    } else {
                        val x = idx * step
                        val y = yFor(v)
                        if (segLine == null) {
                            segLine = Path().apply { moveTo(x, y) }
                            segArea = Path().apply { moveTo(x, y) }
                            segStartX = x
                            singlePoint = Offset(x, y)
                        } else {
                            segLine?.lineTo(x, y)
                            segArea?.lineTo(x, y)
                        }
                        lastX = x
                        segPoints++
                    }
                }
                flush()

                // 触摸探针十字准线与高亮点
                val probeIdx = inspectedIndex?.takeIf { it in values.indices }
                if (probeIdx != null) {
                    val px = probeIdx * step
                    drawLine(
                        color = crosshairColor,
                        start = Offset(px, topPad),
                        end = Offset(px, topPad + plotHeight),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                    val pv = values[probeIdx]
                    if (pv != null && pv.isFinite()) {
                        val py = yFor(pv)
                        drawCircle(accentColor.copy(alpha = 0.22f), radius = 9.dp.toPx(), center = Offset(px, py))
                        drawCircle(surfaceColor, radius = 5.dp.toPx(), center = Offset(px, py))
                        drawCircle(accentColor, radius = 3.5.dp.toPx(), center = Offset(px, py))
                    }
                }
            }

            // 左上/左下简洁刻度标注
            Text(
                text = "${monitorNumber(chartMax, 0)} $unit",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.TopStart).padding(top = 2.dp, start = 2.dp),
            )
            Text(
                text = "${monitorNumber(chartMin, 0)} $unit",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 2.dp, start = 2.dp),
            )
        }
    }
}

/**
 * Scene 风格 CPU 集群与核心实时频率/负载矩阵。
 */
@Composable
internal fun CpuClusterMatrix(
    clusters: List<CpuClusterInfo>,
    cores: List<MonitorCore>,
    modifier: Modifier = Modifier,
) {
    if (cores.isEmpty()) {
        Text(
            text = "等待核心拓扑与频率采样…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val coreById = remember(cores) { cores.associateBy { it.id } }
    val clusterList = remember(clusters, cores) {
        if (clusters.isNotEmpty()) clusters
        else listOf(CpuClusterInfo(0, "CPU 核心", cores.map { it.id }))
    }
    val reducedMotion = rememberKiyoriReducedMotion()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        clusterList.forEachIndexed { clusterIndex, cluster ->
            val tone = when {
                clusterList.size >= 3 && clusterIndex == clusterList.lastIndex -> KiyoriSemanticTone.RED
                clusterIndex > 0 -> KiyoriSemanticTone.ORANGE
                else -> KiyoriSemanticTone.BLUE
            }
            val colors = performanceToneColors(tone)

            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(width = 4.dp, height = 16.dp)
                                    .clip(KiyoriUiShapes.pill)
                                    .background(colors.icon),
                            )
                            Text(
                                text = "${cluster.label} · CPU ${cluster.coreIds.first()}" +
                                    if (cluster.coreIds.size > 1) "–${cluster.coreIds.last()}" else "",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            cluster.governor?.let { gov ->
                                KiyoriStatusBadge(
                                    label = gov,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            cluster.maxMhz?.let { max ->
                                Text(
                                    text = "上限 ${formatFrequency(max)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 每行两列核心卡片，清晰呈现实时频率与负载条
                    cluster.coreIds.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { coreId ->
                                val core = coreById[coreId]
                                if (core != null) {
                                    CpuCoreCell(
                                        core = core,
                                        accentColor = colors.icon,
                                        reducedMotion = reducedMotion,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CpuCoreCell(
    core: MonitorCore,
    accentColor: Color,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val offline = core.online == false
    val loadFraction = ((core.load.value ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    val freqFraction = if (core.mhz.value != null && core.maxMhz != null && core.maxMhz > 0.0) {
        (core.mhz.value / core.maxMhz).toFloat().coerceIn(0f, 1f)
    } else {
        loadFraction
    }
    val animBar by animateFloatAsState(
        targetValue = if (offline) 0f else loadFraction,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "coreLoadBar",
    )
    val animFreq by animateFloatAsState(
        targetValue = if (offline) 0f else freqFraction,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "coreFreqBar",
    )

    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CPU ${core.id}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (offline) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (offline) "离线" else "${monitorNumber(core.load.value, 0)}%",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.SemiBold,
                    color = if (offline) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f) else accentColor,
                )
            }
            // 双轨条：上轨负载、下轨频率比例
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(KiyoriUiShapes.pill)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animBar)
                        .fillMaxHeight()
                        .clip(KiyoriUiShapes.pill)
                        .background(accentColor),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (offline) "休眠" else formatFrequency(core.mhz.value),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!offline && core.maxMhz != null && core.mhz.value != null) {
                    Text(
                        text = "${(animFreq * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
        }
    }
}

/**
 * 内存分段占比条（已用 + 缓存 + 缓冲区 + 可用，外加 Swap/ZRAM 指标）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryBreakdownVisualizer(
    memory: MemorySnapshot,
    modifier: Modifier = Modifier,
) {
    val total = memory.totalMiB.coerceAtLeast(1.0)
    val usedRatio = (memory.usedMiB / total).toFloat().coerceIn(0f, 1f)
    val cachedRatio = ((memory.cachedMiB ?: 0.0) / total).toFloat().coerceIn(0f, 1f - usedRatio)
    val cyan = performanceToneColors(KiyoriSemanticTone.CYAN).icon
    val blue = performanceToneColors(KiyoriSemanticTone.BLUE).icon
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column {
                Text(
                    text = formatMemorySize(memory.usedMiB),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "总容量 ${formatMemorySize(memory.totalMiB)} · 可用 ${formatMemorySize(memory.availableMiB)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            KiyoriStatusBadge(
                label = "${monitorNumber(memory.usedPercent, 1)}% 已用",
                containerColor = performanceToneColors(KiyoriSemanticTone.CYAN).container,
                contentColor = cyan,
            )
        }

        // 分段进度条
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(KiyoriUiShapes.pill),
        ) {
            drawRoundRect(color = track, cornerRadius = CornerRadius(size.height / 2f, size.height / 2f))
            val usedW = size.width * usedRatio
            val cachedW = size.width * cachedRatio
            if (usedW > 0f) {
                drawRect(color = cyan, topLeft = Offset.Zero, size = Size(usedW, size.height))
            }
            if (cachedW > 0f) {
                drawRect(color = blue.copy(alpha = 0.55f), topLeft = Offset(usedW, 0f), size = Size(cachedW, size.height))
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LegendDot("活跃已用 ${formatMemorySize(memory.usedMiB)}", cyan)
            memory.cachedMiB?.let { LegendDot("页面缓存 ${formatMemorySize(it)}", blue.copy(alpha = 0.7f)) }
            LegendDot("剩余可用 ${formatMemorySize(memory.availableMiB)}", track)
            val swapTotal = memory.swapTotalMiB
            val swapUsed = memory.swapUsedMiB
            if (swapTotal != null && swapTotal > 1.0 && swapUsed != null) {
                LegendDot(
                    "Swap/ZRAM ${formatMemorySize(swapUsed)} / ${formatMemorySize(swapTotal)}",
                    performanceToneColors(KiyoriSemanticTone.PURPLE).icon,
                )
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(KiyoriUiShapes.pill).background(color))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 帧时间分布直方图：直观展示流畅帧、边缘帧与卡顿帧比例。
 */
@Composable
internal fun FrameTimeHistogramView(
    buckets: List<FrameHistogramBucket>,
    modifier: Modifier = Modifier,
) {
    if (buckets.isEmpty()) {
        Text(
            text = "采集到有效帧时间后将展示分布直方图。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val green = performanceToneColors(KiyoriSemanticTone.GREEN).icon
    val cyan = performanceToneColors(KiyoriSemanticTone.CYAN).icon
    val orange = performanceToneColors(KiyoriSemanticTone.ORANGE).icon
    val red = performanceToneColors(KiyoriSemanticTone.RED).icon

    val maxRatio = buckets.maxOfOrNull { it.ratio }?.coerceAtLeast(0.05f) ?: 1f

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(92.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEach { bucket ->
                val barColor = when (bucket.tier) {
                    0 -> green
                    1 -> cyan
                    2 -> orange
                    else -> red
                }
                val barFraction = (bucket.ratio / maxRatio).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        text = if (bucket.count > 0) "${(bucket.ratio * 100f).roundToInt()}%" else "0%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (bucket.count > 0) barColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .weight(1f),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(barFraction.coerceAtLeast(if (bucket.count > 0) 0.08f else 0.03f))
                                .clip(KiyoriUiShapes.extraSmall)
                                .background(
                                    if (bucket.count > 0) barColor.copy(alpha = 0.85f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                ),
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            buckets.forEach { bucket ->
                Text(
                    text = bucket.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * 热区传感器温度网格。
 */
@Composable
internal fun ThermalZoneGrid(
    thermals: List<ThermalSensorReading>,
    modifier: Modifier = Modifier,
) {
    if (thermals.isEmpty()) {
        Text(
            text = "当前权限未发现可读的热区传感器节点（普通模式依赖系统公开策略，特权模式可读取完整 thermal_zone）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        thermals.take(8).chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { sensor ->
                    val colors = thermalToneForCelsius(sensor.celsius)
                    val heatFraction = ((sensor.celsius - 20.0) / 70.0).toFloat().coerceIn(0.05f, 1f)
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = sensor.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${monitorNumber(sensor.celsius)}°C",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                                    fontWeight = FontWeight.Bold,
                                    color = colors.icon,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(KiyoriUiShapes.pill)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(heatFraction)
                                        .fillMaxHeight()
                                        .clip(KiyoriUiShapes.pill)
                                        .background(colors.icon),
                                )
                            }
                            Text(
                                text = "zone${sensor.zoneId} · ${sensor.rawType}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
