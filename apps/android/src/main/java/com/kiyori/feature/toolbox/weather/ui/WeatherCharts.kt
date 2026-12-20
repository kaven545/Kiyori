package com.kiyori.feature.toolbox.weather.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.MinutelyPrecipitation
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WeatherPrecipitation
import com.kiyori.feature.toolbox.weather.domain.WeatherTimeline
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class HourlyChartMetric(val labelZh: String) {
    TEMPERATURE("温度"),
    PRECIPITATION("降水"),
    WIND("风速"),
    UV("紫外线"),
}

/**
 * 24 小时交互式多维预报卡：
 * - 支持切换「温度曲线 / 降水概率 / 风速 / 紫外线」；
 * - 平滑三阶贝塞尔曲线 + 温度渐变色 + 点击任意小时展开精细指标条。
 */
@Composable
internal fun HourlyForecastChartCard(
    hourly: List<HourlyForecastItem>,
    observedTimeIso: String?,
    temperatureUnit: TemperatureUnit,
    windSpeedUnit: WindSpeedUnit,
    modifier: Modifier = Modifier,
) {
    val visibleHours = remember(hourly) { hourly.take(24) }
    if (visibleHours.isEmpty()) return

    var activeMetric by remember { mutableStateOf(HourlyChartMetric.TEMPERATURE) }
    var selectedIndex by remember(visibleHours) { mutableIntStateOf(-1) }
    val observationIndex = remember(visibleHours, observedTimeIso) {
        visibleHours.indexOfFirst { WeatherTimeline.sameHour(it.timeIso, observedTimeIso) }
    }
    val scrollState = rememberScrollState()
    val columnWidth = 64.dp

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 标题与维度切换胶囊
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "逐小时预报",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HourlyChartMetric.entries.forEach { metric ->
                        val selected = metric == activeMetric
                        Surface(
                            onClick = { activeMetric = metric },
                            modifier = Modifier.semantics { this.selected = selected },
                            shape = KiyoriUiShapes.pill,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                        ) {
                            Text(
                                text = metric.labelZh,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // 横向滚动曲线 + 小时列
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = 12.dp),
            ) {
                val totalWidth = columnWidth * visibleHours.size
                val values = remember(visibleHours, activeMetric) {
                    visibleHours.map { item ->
                        when (activeMetric) {
                            HourlyChartMetric.TEMPERATURE -> item.temperatureC
                            HourlyChartMetric.PRECIPITATION -> item.precipProbabilityPercent?.toDouble()
                            HourlyChartMetric.WIND -> item.windSpeedKmh
                            HourlyChartMetric.UV -> item.uvIndex
                        }
                    }
                }
                val minVal = remember(values, activeMetric) {
                    when (activeMetric) {
                        HourlyChartMetric.TEMPERATURE -> (values.filterNotNull().minOrNull() ?: 0.0) - 2.0
                        else -> 0.0
                    }
                }
                val maxVal = remember(values, activeMetric) {
                    when (activeMetric) {
                        HourlyChartMetric.TEMPERATURE -> (values.filterNotNull().maxOrNull() ?: 25.0) + 2.0
                        HourlyChartMetric.PRECIPITATION -> 100.0
                        HourlyChartMetric.WIND -> ((values.filterNotNull().maxOrNull() ?: 20.0) * 1.2).coerceAtLeast(15.0)
                        HourlyChartMetric.UV -> ((values.filterNotNull().maxOrNull() ?: 8.0) + 1.0).coerceAtLeast(11.0)
                    }
                }

                Column(modifier = Modifier.width(totalWidth)) {
                    // 顶部时间 + 天气图标 + 数值行
                    Row(modifier = Modifier.fillMaxWidth()) {
                        visibleHours.forEachIndexed { idx, item ->
                            val isSelected = idx == selectedIndex
                            Column(
                                modifier = Modifier
                                    .width(columnWidth)
                                    .clip(KiyoriUiShapes.control)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        else Color.Transparent,
                                    )
                                    .semantics { selected = isSelected }
                                    .clickable {
                                        selectedIndex = if (selectedIndex == idx) -1 else idx
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (idx == observationIndex) "现在" else WeatherUnits.extractHourMinute(item.timeIso),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (idx == observationIndex || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (idx == observationIndex || isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                )
                                WeatherConditionIcon(
                                    condition = item.condition,
                                    isDay = item.isDay,
                                    modifier = Modifier.size(24.dp),
                                )
                                val valueLabel = when (activeMetric) {
                                    HourlyChartMetric.TEMPERATURE ->
                                        WeatherUnits.formatTemperature(item.temperatureC, temperatureUnit, withUnit = false)
                                    HourlyChartMetric.PRECIPITATION ->
                                        item.precipProbabilityPercent?.let { "$it%" } ?: "--"
                                    HourlyChartMetric.WIND ->
                                        item.windSpeedKmh?.let { WeatherUnits.formatWindSpeed(it, windSpeedUnit) } ?: "--"
                                    HourlyChartMetric.UV ->
                                        item.uvIndex?.roundToInt()?.toString() ?: "--"
                                }
                                Text(
                                    text = valueLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // Canvas 平滑曲线 / 柱状图
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
                    val outlineColor = MaterialTheme.colorScheme.outlineVariant
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp),
                    ) {
                        val stepX = size.width / visibleHours.size.coerceAtLeast(1)
                        val padTop = 10.dp.toPx()
                        val padBottom = 10.dp.toPx()
                        val usableHeight = (size.height - padTop - padBottom).coerceAtLeast(1f)
                        val span = (maxVal - minVal).coerceAtLeast(1.0)

                        if (activeMetric == HourlyChartMetric.TEMPERATURE) {
                            val points = visibleHours.mapIndexed { i, item ->
                                val v = item.temperatureC
                                val x = stepX * i + stepX / 2f
                                val ratio = ((v - minVal) / span).toFloat().coerceIn(0f, 1f)
                                val y = padTop + usableHeight * (1f - ratio)
                                Offset(x, y)
                            }
                            if (points.size >= 2) {
                                val curvePath = Path().apply {
                                    moveTo(points.first().x, points.first().y)
                                    for (i in 0 until points.lastIndex) {
                                        val p0 = points[i]
                                        val p1 = points[i + 1]
                                        val midX = (p0.x + p1.x) / 2f
                                        cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                                    }
                                }
                                val fillPath = Path().apply {
                                    addPath(curvePath)
                                    lineTo(points.last().x, size.height)
                                    lineTo(points.first().x, size.height)
                                    close()
                                }
                                val gradientStops = visibleHours.map { WeatherPalette.temperatureColor(it.temperatureC) }
                                drawPath(
                                    path = fillPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(primaryColor.copy(alpha = 0.22f), Color.Transparent),
                                        startY = padTop,
                                        endY = size.height,
                                    ),
                                )
                                drawPath(
                                    path = curvePath,
                                    brush = Brush.horizontalGradient(colors = gradientStops),
                                    style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round),
                                )
                                points.forEachIndexed { idx, pt ->
                                    val dotColor = gradientStops[idx]
                                    val radius = if (idx == selectedIndex || idx == observationIndex) 4.5.dp.toPx() else 2.8.dp.toPx()
                                    drawCircle(color = surfaceColor, radius = radius + 1.5.dp.toPx(), center = pt)
                                    drawCircle(color = dotColor, radius = radius, center = pt)
                                }
                            }
                        } else {
                            // 柱状图（降水概率 / 风速 / 紫外线）
                            drawLine(
                                color = outlineColor.copy(alpha = 0.4f),
                                start = Offset(0f, size.height - padBottom),
                                end = Offset(size.width, size.height - padBottom),
                                strokeWidth = 1.dp.toPx(),
                            )
                            val barWidth = (stepX * 0.36f).coerceAtLeast(8.dp.toPx())
                            values.forEachIndexed { idx, v ->
                                if (v == null || v <= 0.0) return@forEachIndexed
                                val ratio = ((v - minVal) / span).toFloat().coerceIn(0f, 1f)
                                val barHeight = (usableHeight * ratio).coerceAtLeast(2.dp.toPx())
                                val cx = stepX * idx + stepX / 2f
                                val barColor = when (activeMetric) {
                                    HourlyChartMetric.PRECIPITATION -> Color(0xFF38BDF8)
                                    HourlyChartMetric.WIND -> Color(0xFF2DD4BF)
                                    HourlyChartMetric.UV -> WeatherPalette.uvColor(v)
                                    HourlyChartMetric.TEMPERATURE -> primaryColor
                                }
                                drawRoundRect(
                                    color = if (idx == selectedIndex) barColor else barColor.copy(alpha = 0.78f),
                                    topLeft = Offset(cx - barWidth / 2f, size.height - padBottom - barHeight),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                )
                            }
                        }
                    }

                    // 底部降水概率微标（温度模式下额外展示，方便一眼看哪小时会下雨）
                    if (activeMetric == HourlyChartMetric.TEMPERATURE) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            visibleHours.forEach { item ->
                                val prob = item.precipProbabilityPercent
                                Box(
                                    modifier = Modifier.width(columnWidth),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (prob != null && prob > 0) {
                                        Text(
                                            text = "💧$prob%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF0284C7),
                                            maxLines = 1,
                                        )
                                    } else {
                                        Text(
                                            text = item.conditionText.take(2),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 选中某小时后的精细提示条
            AnimatedVisibility(visible = selectedIndex in visibleHours.indices) {
                val chosen = visibleHours.getOrNull(selectedIndex)
                if (chosen != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${WeatherUnits.extractHourMinute(chosen.timeIso)} · ${chosen.conditionText}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = buildString {
                                        chosen.feelsLikeC?.let {
                                            append("体感 ${WeatherUnits.formatTemperature(it, temperatureUnit)}")
                                        }
                                        chosen.humidityPercent?.let {
                                            if (isNotEmpty()) append(" · ")
                                            append("湿度 $it%")
                                        }
                                        chosen.windSpeedKmh?.let {
                                            if (isNotEmpty()) append(" · ")
                                            append("${WeatherUnits.shortCompassZh(chosen.windDirectionDegrees)} ${WeatherUnits.formatWindSpeed(it, windSpeedUnit)}")
                                        }
                                    }.ifBlank { "点击其他时段可切换查看详情" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = WeatherUnits.formatTemperature(chosen.temperatureC, temperatureUnit),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 未来 2 小时分钟级降水卡（5 分钟粒度强度柱状图 + 自然语言节奏摘要）。
 */
@Composable
internal fun MinutelyPrecipitationCard(
    minutely: MinutelyPrecipitation,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.WaterDrop,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Color(0xFF0284C7),
                )
                Text(
                    text = "分钟降水预报",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = minutely.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            val chart = remember(minutely.points) { WeatherPrecipitation.chart(minutely.points) }
            if (chart != null && minutely.hasPrecipitation) {
                val maxPrecip = chart.peak.precipMmPerHour.coerceAtLeast(1.5)
                val spacing = remember(chart) {
                    chart.samples.zipWithNext { a, b -> b.position - a.position }.minOrNull() ?: 1f
                }
                val guideColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(66.dp)
                        .semantics { contentDescription = chart.description },
                ) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    listOf(0.33f, 0.66f, 1f).forEach { frac ->
                        val y = size.height * (1f - frac)
                        drawLine(
                            color = guideColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = if (frac < 1f) dash else null,
                        )
                    }
                    val barW = (size.width * spacing * 0.62f).coerceIn(1f, 12.dp.toPx())
                    chart.samples.forEach { sample ->
                        val p = sample.point
                        if (p.precipMmPerHour <= 0.0) return@forEach
                        val ratio = (p.precipMmPerHour / maxPrecip).toFloat().coerceIn(0f, 1f)
                        val barH = (size.height * ratio).coerceAtLeast(2.dp.toPx())
                        val x = sample.position * (size.width - barW).coerceAtLeast(0f)
                        val color = if (p.type.equals("snow", ignoreCase = true)) {
                            Color(0xFF93C5FD)
                        } else {
                            Color(0xFF0EA5E9)
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }
                if (chart.samples.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            chart.start,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "跨度 ${chart.spanMinutes} 分钟",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            chart.end,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = chart.peakLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 未来多日相对温差范围胶囊条（归一化至整周最低/最高温，支持今日当前温度标点）。
 */
@Composable
internal fun DailyTemperatureRangeBar(
    dayMinC: Double,
    dayMaxC: Double,
    weekMinC: Double,
    weekMaxC: Double,
    currentTempC: Double? = null,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val dotBorder = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        modifier = modifier
            .height(6.dp)
            .fillMaxWidth(),
    ) {
        val span = (weekMaxC - weekMinC).coerceAtLeast(1.0)
        val startFrac = ((dayMinC - weekMinC) / span).toFloat().coerceIn(0f, 0.96f)
        val endFrac = ((dayMaxC - weekMinC) / span).toFloat().coerceIn(startFrac + 0.04f, 1f)
        val radius = CornerRadius(size.height / 2f, size.height / 2f)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = radius,
        )
        val barLeft = size.width * startFrac
        val barWidth = (size.width * (endFrac - startFrac)).coerceAtLeast(size.height)
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    WeatherPalette.temperatureColor(dayMinC),
                    WeatherPalette.temperatureColor((dayMinC + dayMaxC) / 2.0),
                    WeatherPalette.temperatureColor(dayMaxC),
                ),
                startX = barLeft,
                endX = barLeft + barWidth,
            ),
            topLeft = Offset(barLeft, 0f),
            size = Size(barWidth, size.height),
            cornerRadius = radius,
        )
        if (currentTempC != null) {
            val curFrac = ((currentTempC - weekMinC) / span).toFloat().coerceIn(startFrac, endFrac)
            val cx = size.width * curFrac
            val cy = size.height / 2f
            drawCircle(color = dotBorder, radius = size.height * 0.85f, center = Offset(cx, cy))
            drawCircle(color = Color.White, radius = size.height * 0.55f, center = Offset(cx, cy))
        }
    }
}

/**
 * AQI 6 段色谱进度条 + 定位游标。
 */
@Composable
internal fun AqiGradientBar(
    aqi: Int,
    modifier: Modifier = Modifier,
) {
    val indicatorBorder = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val barHeight = 6.dp.toPx()
        val top = (size.height - barHeight) / 2f
        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFF16A34A),
                    Color(0xFFEAB308),
                    Color(0xFFF97316),
                    Color(0xFFEF4444),
                    Color(0xFF9333EA),
                    Color(0xFF881337),
                ),
            ),
            topLeft = Offset(0f, top),
            size = Size(size.width, barHeight),
            cornerRadius = radius,
        )
        val fraction = (aqi / 300f).coerceIn(0.02f, 0.98f)
        val cx = size.width * fraction
        val cy = size.height / 2f
        drawCircle(color = indicatorBorder, radius = 5.5.dp.toPx(), center = Offset(cx, cy))
        drawCircle(color = WeatherPalette.aqiColor(aqi), radius = 3.8.dp.toPx(), center = Offset(cx, cy))
    }
}

/**
 * 极简风向罗盘指针表盘。
 */
@Composable
internal fun WindCompassGauge(
    directionDegrees: Int?,
    modifier: Modifier = Modifier,
) {
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.size(56.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension / 2f - 4.dp.toPx()
        drawCircle(
            color = ringColor.copy(alpha = 0.55f),
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5.dp.toPx()),
        )
        // 8 个主刻度
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val inner = if (i % 2 == 0) r - 5.dp.toPx() else r - 3.dp.toPx()
            drawLine(
                color = if (i == 0) accent else ringColor,
                start = Offset(cx + cos(angle - PI / 2).toFloat() * inner, cy + sin(angle - PI / 2).toFloat() * inner),
                end = Offset(cx + cos(angle - PI / 2).toFloat() * r, cy + sin(angle - PI / 2).toFloat() * r),
                strokeWidth = if (i % 2 == 0) 1.6.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        val deg = (directionDegrees ?: 0).toDouble()
        val rad = Math.toRadians(deg - 90.0)
        val tip = Offset(cx + cos(rad).toFloat() * (r * 0.65f), cy + sin(rad).toFloat() * (r * 0.65f))
        val tail = Offset(cx - cos(rad).toFloat() * (r * 0.42f), cy - sin(rad).toFloat() * (r * 0.42f))
        drawLine(
            color = accent,
            start = tail,
            end = tip,
            strokeWidth = 2.4.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(color = accent, radius = 3.2.dp.toPx(), center = tip)
        drawCircle(color = ringColor, radius = 2.2.dp.toPx(), center = Offset(cx, cy))
    }
}

/**
 * 日出日落金色太阳轨迹弧线。
 */
@Composable
internal fun SolarArcGauge(
    sunriseIso: String?,
    sunsetIso: String?,
    currentTimeIso: String?,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val riseMin = WeatherUnits.minutesOfDay(sunriseIso)
    val setMin = WeatherUnits.minutesOfDay(sunsetIso)
    val curMin = WeatherUnits.minutesOfDay(currentTimeIso)
    val progress = if (riseMin != null && setMin != null && setMin > riseMin && curMin != null) {
        ((curMin - riseMin).toFloat() / (setMin - riseMin).toFloat()).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    val isSunUp = riseMin != null && setMin != null && curMin != null && curMin in riseMin..setMin

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp),
    ) {
        val padH = 12.dp.toPx()
        val baselineY = size.height - 8.dp.toPx()
        val arcW = (size.width - padH * 2f).coerceAtLeast(10f)
        val arcH = (baselineY - 8.dp.toPx()).coerceAtLeast(10f)

        // 地平线虚线
        drawLine(
            color = trackColor,
            start = Offset(padH * 0.5f, baselineY),
            end = Offset(size.width - padH * 0.5f, baselineY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
        )

        // 太阳轨迹曲线（正弦半拱）
        val fullArc = Path()
        val steps = 36
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = padH + arcW * t
            val y = baselineY - sin(t * PI).toFloat() * arcH
            if (i == 0) fullArc.moveTo(x, y) else fullArc.lineTo(x, y)
        }
        drawPath(
            path = fullArc,
            color = trackColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )

        if (progress > 0f) {
            val activeArc = Path()
            val activeSteps = (steps * progress).roundToInt().coerceAtLeast(1)
            for (i in 0..activeSteps) {
                val t = (i.toFloat() / steps).coerceAtMost(progress)
                val x = padH + arcW * t
                val y = baselineY - sin(t * PI).toFloat() * arcH
                if (i == 0) activeArc.moveTo(x, y) else activeArc.lineTo(x, y)
            }
            drawPath(
                path = activeArc,
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFFF59E0B), Color(0xFFFDE047), Color(0xFFFB923C)),
                ),
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        // 当前太阳位置光点
        if (isSunUp) {
            val sunX = padH + arcW * progress
            val sunY = baselineY - sin(progress * PI).toFloat() * arcH
            drawCircle(color = Color(0x55FBBF24), radius = 8.dp.toPx(), center = Offset(sunX, sunY))
            drawCircle(color = Color(0xFFF59E0B), radius = 4.2.dp.toPx(), center = Offset(sunX, sunY))
        }
    }
}
