package com.kiyori.feature.toolbox.weather.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.TipsAndUpdates
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.weather.domain.AirQualityInfo
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.LifeIndex
import com.kiyori.feature.toolbox.weather.domain.PressureUnit
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WeatherAlert
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherTimeline
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 气象灾害预警置顶横幅：按蓝/黄/橙/红级别着色，点击弹出官方预警原文弹窗。
 */
@Composable
internal fun WeatherAlertsBannerCard(
    alerts: List<WeatherAlert>,
    modifier: Modifier = Modifier,
) {
    if (alerts.isEmpty()) return
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var inspectingAlert by remember(alerts) { mutableStateOf<WeatherAlert?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        alerts.forEach { alert ->
            val container = WeatherPalette.alertContainerColor(alert.severity, isDark)
            val accent = WeatherPalette.alertAccentColor(alert.severity, isDark)
            Surface(
                onClick = { inspectingAlert = alert },
                shape = KiyoriUiShapes.card,
                color = container,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = alert.severity.labelZh,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = alert.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(
                            alert.senderName.takeIf { it.isNotBlank() },
                            alert.effectiveTimeIso?.let { "生效 ${WeatherUnits.extractHourMinute(it)}" },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = "详情",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = accent,
                    )
                }
            }
        }
    }

    inspectingAlert?.let { alert ->
        KiyoriAlertDialog(
            onDismissRequest = { inspectingAlert = null },
            title = {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val infoLine = buildString {
                        if (alert.senderName.isNotBlank()) append("发布机构：${alert.senderName}\n")
                        if (!alert.effectiveTimeIso.isNullOrBlank()) append("生效时间：${alert.effectiveTimeIso}\n")
                        if (!alert.expireTimeIso.isNullOrBlank()) append("失效时间：${alert.expireTimeIso}")
                    }.trim()
                    if (infoLine.isNotBlank()) {
                        Text(
                            text = infoLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (alert.description.isNotBlank()) {
                        Text(
                            text = alert.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    alert.instruction?.takeIf { it.isNotBlank() }?.let { inst ->
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "防御指南",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = inst,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton(text = "知道了", onClick = { inspectingAlert = null })
            },
        )
    }
}

/**
 * 未来 7–10 日预报卡（带归一化相对温差渐变胶囊条，点击单日可展开昼夜详情与天文信息）。
 */
@Composable
internal fun DailyForecastCard(
    daily: List<DailyForecastItem>,
    observedTimeIso: String?,
    currentTempC: Double?,
    temperatureUnit: TemperatureUnit,
    windSpeedUnit: WindSpeedUnit,
    modifier: Modifier = Modifier,
) {
    if (daily.isEmpty()) return
    val offsets = remember(daily, observedTimeIso) {
        daily.map { WeatherTimeline.dayOffset(it.date, observedTimeIso) }
    }
    val weekMin = remember(daily) { daily.minOf { it.tempMinC } }
    val weekMax = remember(daily) { daily.maxOf { it.tempMaxC } }
    var expandedIndex by remember(daily) { mutableIntStateOf(-1) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "未来 ${daily.size} 日预报",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(4.dp))

            daily.forEachIndexed { index, item ->
                val expanded = expandedIndex == index
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expandedIndex = if (expanded) -1 else index }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.width(48.dp)) {
                            Text(
                                text = WeatherUnits.formatDailyDayLabel(item.date, offsets[index] ?: -1),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (offsets[index] == 0) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                            )
                            Text(
                                text = WeatherUnits.formatShortDate(item.date),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }

                        Row(
                            modifier = Modifier.width(66.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            WeatherConditionIcon(
                                condition = item.dayCondition,
                                isDay = true,
                                modifier = Modifier.size(24.dp),
                            )
                            val prob = item.precipProbabilityPercent
                            if (prob != null && prob > 0) {
                                Text(
                                    text = "$prob%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF0284C7),
                                    fontWeight = FontWeight.Medium,
                                )
                            } else {
                                Text(
                                    text = item.dayConditionText.take(2),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                )
                            }
                        }

                        Text(
                            text = WeatherUnits.formatTemperature(item.tempMinC, temperatureUnit, withUnit = false),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(34.dp),
                        )

                        DailyTemperatureRangeBar(
                            dayMinC = item.tempMinC,
                            dayMaxC = item.tempMaxC,
                            weekMinC = weekMin,
                            weekMaxC = weekMax,
                            currentTempC = if (offsets[index] == 0) currentTempC else null,
                            modifier = Modifier.weight(1f),
                        )

                        Text(
                            text = WeatherUnits.formatTemperature(item.tempMaxC, temperatureUnit, withUnit = false),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.width(34.dp),
                        )

                        Icon(
                            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }

                    AnimatedVisibility(visible = expanded) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val condSummary = buildString {
                                    append("白天：${item.dayConditionText}")
                                    item.nightConditionText?.takeIf { it.isNotBlank() }?.let {
                                        append("  ·  夜间：$it")
                                    }
                                }
                                Text(
                                    text = condSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                )
                                val detailLine = buildList {
                                    item.windSpeedKmh?.let {
                                        add("风速 ${WeatherUnits.shortCompassZh(item.windDirectionDegrees)} ${WeatherUnits.formatWindSpeed(it, windSpeedUnit)}")
                                    }
                                    item.humidityPercent?.let { add("湿度 $it%") }
                                    item.uvIndexMax?.let { add("紫外线 ${it.roundToInt()}（${WeatherUnits.uvLevelZh(it)}）") }
                                    item.precipMm?.takeIf { it > 0.05 }?.let {
                                        add(String.format(Locale.US, "降水量 %.1f mm", it))
                                    }
                                }.joinToString(" · ")
                                if (detailLine.isNotBlank()) {
                                    Text(
                                        text = detailLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                item.astro?.let { astro ->
                                    val astroLine = buildList {
                                        astro.sunriseIso?.let { add("日出 ${WeatherUnits.extractHourMinute(it)}") }
                                        astro.sunsetIso?.let { add("日落 ${WeatherUnits.extractHourMinute(it)}") }
                                        WeatherUnits.moonPhaseLabelZh(astro.moonPhase).takeIf { it.isNotBlank() }?.let {
                                            add("月相 $it")
                                        }
                                    }.joinToString(" · ")
                                    if (astroLine.isNotBlank()) {
                                        Text(
                                            text = astroLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (index < daily.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
            }
        }
    }
}

/**
 * 空气质量（AQI）全景卡：含数值、标准、6 段色谱条、主要污染物、各污染物浓度网格与健康建议。
 */
@Composable
internal fun AirQualityCard(
    airQuality: AirQualityInfo,
    modifier: Modifier = Modifier,
) {
    val aqiTint = WeatherPalette.aqiColor(airQuality.aqi)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.HealthAndSafety,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = aqiTint,
                    )
                    Text(
                        text = "空气质量",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = aqiTint.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = airQuality.standardName.ifBlank { "AQI" },
                        style = MaterialTheme.typography.labelSmall,
                        color = aqiTint,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = airQuality.aqi.toString(),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = aqiTint,
                )
                Column(modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(
                        text = airQuality.category,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    airQuality.primaryPollutant?.takeIf { it.isNotBlank() }?.let { primary ->
                        Text(
                            text = "首要污染物：$primary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            AqiGradientBar(aqi = airQuality.aqi)

            val advice = airQuality.generalAdvice ?: airQuality.healthEffect
            if (!advice.isNullOrBlank()) {
                Text(
                    text = advice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (airQuality.pollutants.isNotEmpty()) {
                val rows = airQuality.pollutants.take(6).chunked(3)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { p ->
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = KiyoriUiShapes.control,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = p.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                        val formatted = if (p.value >= 10.0) {
                                            p.value.roundToInt().toString()
                                        } else {
                                            String.format(Locale.US, "%.1f", p.value)
                                        }
                                        Text(
                                            text = "$formatted ${p.unit}".trim(),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2 列等宽气象细节 Bento 网格（体感/紫外线/风向罗盘/湿度云量/气压能见度/日出日落弧线）。
 */
@Composable
internal fun WeatherMetricsBentoGrid(
    bundle: WeatherBundle,
    temperatureUnit: TemperatureUnit,
    windSpeedUnit: WindSpeedUnit,
    pressureUnit: PressureUnit,
    modifier: Modifier = Modifier,
) {
    val current = bundle.current
    val todayAstro = bundle.dayAtOffset(0)?.astro

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: 体感温度 & 紫外线
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BentoMetricCard(
                title = "体感温度",
                icon = Icons.Outlined.Thermostat,
                modifier = Modifier.weight(1f),
            ) {
                val feels = current.feelsLikeC ?: current.temperatureC
                Text(
                    text = WeatherUnits.formatTemperature(feels, temperatureUnit),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                val diff = feels - current.temperatureC
                val cue = when {
                    diff <= -2.0 -> "风寒使体感偏冷"
                    diff >= 2.0 -> "湿热使体感偏暖"
                    else -> "与实测气温相近"
                }
                Text(
                    text = buildString {
                        append(cue)
                        current.dewPointC?.let {
                            append("\n露点 ${WeatherUnits.formatTemperature(it, temperatureUnit)}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            BentoMetricCard(
                title = "紫外线指数",
                icon = Icons.Outlined.WbSunny,
                modifier = Modifier.weight(1f),
            ) {
                val uv = current.uvIndex
                if (uv != null) {
                    val uvTint = WeatherPalette.uvColor(uv)
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = uv.roundToInt().toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = uvTint,
                        )
                        Text(
                            text = WeatherUnits.uvLevelZh(uv),
                            style = MaterialTheme.typography.labelLarge,
                            color = uvTint,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Text(
                        text = WeatherUnits.uvAdviceZh(uv),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text("--", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("暂无紫外线数据", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Row 2: 风向风速罗盘 & 湿度云量
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BentoMetricCard(
                title = "风向与风速",
                icon = Icons.Outlined.Air,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val speed = current.windSpeedKmh
                        Text(
                            text = speed?.let { WeatherUnits.formatWindSpeed(it, windSpeedUnit) } ?: "--",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        val scale = current.windScale ?: speed?.let { WeatherUnits.kmhToBeaufort(it) }
                        Text(
                            text = buildString {
                                append(WeatherUnits.compassDirectionZh(current.windDirectionDegrees))
                                if (scale != null) append("\n${scale}级 · ${WeatherUnits.beaufortLabelZh(scale)}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    WindCompassGauge(directionDegrees = current.windDirectionDegrees)
                }
            }

            BentoMetricCard(
                title = "湿度与云量",
                icon = Icons.Outlined.WaterDrop,
                modifier = Modifier.weight(1f),
            ) {
                val hum = current.humidityPercent
                Text(
                    text = hum?.let { "$it%" } ?: "--",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (hum != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(KiyoriUiShapes.pill)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((hum / 100f).coerceIn(0.05f, 1f))
                                .height(5.dp)
                                .clip(KiyoriUiShapes.pill)
                                .background(Color(0xFF38BDF8)),
                        )
                    }
                }
                Text(
                    text = buildString {
                        hum?.let { append(WeatherUnits.humidityContextZh(it)) }
                        current.cloudCoverPercent?.let {
                            if (isNotEmpty()) append("\n")
                            append("云量 $it%")
                        }
                    }.ifBlank { "暂无湿度数据" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Row 3: 气压 & 能见度
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BentoMetricCard(
                title = "气压",
                icon = Icons.Outlined.Compress,
                modifier = Modifier.weight(1f),
            ) {
                val p = current.pressureHpa
                Text(
                    text = p?.let { WeatherUnits.formatPressure(it, pressureUnit) } ?: "--",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = p?.let { WeatherUnits.pressureContextZh(it) } ?: "暂无气压数据",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            BentoMetricCard(
                title = "能见度",
                icon = Icons.Outlined.Visibility,
                modifier = Modifier.weight(1f),
            ) {
                val vis = current.visibilityKm
                Text(
                    text = vis?.let { WeatherUnits.formatVisibility(it) } ?: "--",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = vis?.let { WeatherUnits.visibilityContextZh(it) } ?: "暂无能见度数据",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Row 4: 日出日落与月相（全宽卡片，完整呈现金色太阳轨迹弧）
        if (todayAstro?.sunriseIso != null || todayAstro?.sunsetIso != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WbTwilight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Color(0xFFF59E0B),
                            )
                            Text(
                                text = "日出日落",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val moon = WeatherUnits.moonPhaseLabelZh(todayAstro.moonPhase)
                        if (moon.isNotBlank()) {
                            Text(
                                text = "月相 · $moon",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    SolarArcGauge(
                        sunriseIso = todayAstro.sunriseIso,
                        sunsetIso = todayAstro.sunsetIso,
                        currentTimeIso = current.observedTimeIso,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("日出", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = WeatherUnits.extractHourMinute(todayAstro.sunriseIso),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val riseMin = WeatherUnits.minutesOfDay(todayAstro.sunriseIso)
                        val setMin = WeatherUnits.minutesOfDay(todayAstro.sunsetIso)
                        if (riseMin != null && setMin != null && setMin > riseMin) {
                            val dur = setMin - riseMin
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("日照时长", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "${dur / 60}小时${dur % 60}分",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("日落", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = WeatherUnits.extractHourMinute(todayAstro.sunsetIso),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoMetricCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            content()
        }
    }
}

/**
 * 生活指数交互卡（和风天气提供）：紧凑网格胶囊，点击任意项展示完整生活建议。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LifeIndicesCard(
    indices: List<LifeIndex>,
    modifier: Modifier = Modifier,
) {
    if (indices.isEmpty()) return
    var selectedTypeId by remember(indices) { mutableStateOf(indices.firstOrNull()?.typeId) }
    val selected = indices.firstOrNull { it.typeId == selectedTypeId } ?: indices.first()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.TipsAndUpdates,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "生活指数",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                indices.forEach { item ->
                    val isSelected = item.typeId == selected.typeId
                    Surface(
                        onClick = { selectedTypeId = item.typeId },
                        shape = KiyoriUiShapes.control,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.dp else 0.5.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = item.name.removeSuffix("指数"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = item.category.ifBlank { item.level },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            if (selected.text.isNotBlank()) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${selected.name} · ${selected.category}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = selected.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 底部数据归属与透明诊断栏（包含 CC BY 4.0 / 和风署名与部分区块失败提示）。
 */
@Composable
internal fun WeatherAttributionFooter(
    bundle: WeatherBundle,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val attr = bundle.attribution
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (attr.sectionWarnings.isNotEmpty()) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = "部分扩展数据暂缺：${attr.sectionWarnings.entries.joinToString("；") { "${it.key}(${it.value})" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = buildString {
                        append("数据源：${attr.primaryProviderName}")
                        if (attr.locationSource.isNotBlank()) append(" · ${attr.locationSource}")
                        append(" · ${WeatherUnits.formatUpdatedLabel(bundle.fetchedAtEpochMillis)}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (attr.licenseNotice.isNotBlank()) {
                    Text(
                        text = attr.licenseNotice,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
            TextButton(
                onClick = onOpenSettings,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(Icons.Outlined.Settings, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("数据源设置", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
