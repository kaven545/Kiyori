package com.kiyori.feature.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

internal data class WeatherCardData(
    val city: String,
    val condition: String?,
    val temperatureC: Double?,
    val todayHighC: Double?,
    val todayLowC: Double?,
    val humidityPercent: Int?,
    val windSummary: String?,
    val rainSummary: String?,
    val aqiLabel: String?,
    val alertCount: Int?,
    val alertHeadline: String?,
    val providerName: String?,
    val fetchedAtEpochMillis: Long?,
    val summaryZh: String?,
    val partial: Boolean,
    val failedSections: List<String>,
)

internal object WeatherToolResultParser {
    private val SUPPORTED_TOOLS =
        setOf(
            "daily_life:search_weather",
            "qweather:get_current",
            "qweather:get_full_weather_report",
            "qweather:get_weather_alerts",
            "qweather:get_air_quality",
        )

    fun parse(toolName: String, resultContent: String): WeatherCardData? {
        val normalized = toolName.trim().lowercase(Locale.ROOT)
        if (normalized !in SUPPORTED_TOOLS) return null
        val trimmed = resultContent.trim()
        if (!trimmed.startsWith("{")) return null
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        if (root.has("success") && !root.optBoolean("success", true)) return null

        val data = root.optJSONObject("data") ?: root
        val locationObj = data.optJSONObject("location")
        val city =
            locationObj?.optString("name", "")?.trim()?.ifEmpty { null }
                ?: root.optString("location", "").trim().ifEmpty { null }
                ?: return null

        val currentObj = data.optJSONObject("current")
            ?: data.optJSONObject("sections")?.optJSONObject("current")?.optJSONObject("weather")
            ?: data.optJSONObject("sections")?.optJSONObject("current")

        val condition =
            currentObj?.optString("condition", "")?.trim()?.ifEmpty { null }
                ?: currentObj?.optJSONObject("condition")?.optString("text", "")?.trim()?.ifEmpty { null }
                ?: currentObj?.optString("text", "")?.trim()?.ifEmpty { null }

        val tempC = extractDouble(currentObj, "tempC", "temperatureC", "temp")
            ?: extractDouble(currentObj?.optJSONObject("temperature"), "value")
        val highC = extractDouble(data, "todayHighC")
        val lowC = extractDouble(data, "todayLowC")
        val humidity = extractInt(currentObj, "humidityPercent", "humidity")
        val windDir = currentObj?.optString("windDirection", "")?.trim().orEmpty()
        val windScale = currentObj?.optString("windScale", "")?.trim().orEmpty()
        val windKmh = extractDouble(currentObj, "windSpeedKmh")
        val windSummary =
            listOfNotNull(
                windDir.ifEmpty { null },
                windScale.ifEmpty { null } ?: windKmh?.let { "${it.toInt()} km/h" },
            ).joinToString(" ").ifEmpty { null }

        val rainSummary =
            data.optString("rainSummaryZh", "").trim().ifEmpty { null }
                ?: root.optString("rain_summary", "").trim().ifEmpty { null }

        val aqiObj = data.optJSONObject("airQuality")
            ?: data.optJSONObject("sections")?.optJSONObject("airQuality")
        val aqiLabel =
            aqiObj?.let { aq ->
                val aqiVal = aq.optString("aqi", "").trim().ifEmpty {
                    if (aq.has("aqi") && !aq.isNull("aqi")) aq.optInt("aqi", -1).takeIf { it >= 0 }?.toString() else null
                }
                val cat = aq.optString("category", "").trim().ifEmpty { null }
                listOfNotNull(aqiVal?.let { "AQI $it" }, cat).joinToString(" · ").ifEmpty { null }
            }

        val alertsArr = data.optJSONArray("alerts")
            ?: data.optJSONObject("sections")?.optJSONObject("alerts")?.optJSONArray("alerts")
        val alertCount =
            when {
                alertsArr != null -> alertsArr.length()
                data.has("count") && normalized == "qweather:get_weather_alerts" -> data.optInt("count", 0)
                data.optBoolean("noActiveAlerts", false) -> 0
                else -> null
            }
        val alertHeadline =
            alertsArr?.optJSONObject(0)?.let { first ->
                first.optString("headline", "").trim().ifEmpty {
                    first.optString("title", "").trim().ifEmpty {
                        first.optString("event", "").trim()
                    }
                }.ifEmpty { null }
            }

        val providerObj = data.optJSONObject("provider") ?: root.optJSONObject("provider")
        val providerName =
            providerObj?.optString("name", "")?.trim()?.ifEmpty { null }
                ?: providerObj?.optString("displayName", "")?.trim()?.ifEmpty { null }
                ?: providerObj?.optString("id", "")?.trim()?.ifEmpty { null }

        val fetchedAt =
            data.optLong("fetchedAtEpochMillis", -1L).takeIf { it > 0L }
                ?: root.optLong("fetchedAtEpochMillis", -1L).takeIf { it > 0L }

        val summaryZh =
            data.optString("summaryZh", "").trim().ifEmpty { null }
                ?: root.optString("weather_info", "").trim().ifEmpty { null }

        val failuresObj = data.optJSONObject("failures") ?: root.optJSONObject("failures")
        val failedSections =
            buildList {
                failuresObj?.keys()?.forEach { key ->
                    val v = failuresObj.optString(key, "").trim()
                    if (v.isNotEmpty()) add(key)
                }
            }
        val partial =
            data.optBoolean("partial", false) ||
                root.optBoolean("partial", false) ||
                failedSections.isNotEmpty()

        // Require at least one meaningful weather signal so generic/malformed objects fall back safely.
        if (tempC == null && condition == null && summaryZh == null && aqiLabel == null && alertCount == null) {
            return null
        }

        return WeatherCardData(
            city = city,
            condition = condition,
            temperatureC = tempC,
            todayHighC = highC,
            todayLowC = lowC,
            humidityPercent = humidity,
            windSummary = windSummary,
            rainSummary = rainSummary,
            aqiLabel = aqiLabel,
            alertCount = alertCount,
            alertHeadline = alertHeadline,
            providerName = providerName,
            fetchedAtEpochMillis = fetchedAt,
            summaryZh = summaryZh,
            partial = partial,
            failedSections = failedSections,
        )
    }

    private fun extractDouble(obj: JSONObject?, vararg keys: String): Double? {
        if (obj == null) return null
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                val raw = obj.opt(key) ?: continue
                val parsed = when (raw) {
                    is Number -> raw.toDouble()
                    is String -> raw.trim().toDoubleOrNull()
                    else -> null
                }
                if (parsed != null && parsed.isFinite()) return parsed
            }
        }
        return null
    }

    private fun extractInt(obj: JSONObject?, vararg keys: String): Int? {
        if (obj == null) return null
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                val raw = obj.opt(key) ?: continue
                val parsed = when (raw) {
                    is Number -> raw.toInt()
                    is String -> raw.trim().toIntOrNull()
                    else -> null
                }
                if (parsed != null) return parsed
            }
        }
        return null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeatherToolResultDisplay(
    data: WeatherCardData,
    modifier: Modifier = Modifier,
) {
    val appLocale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val isZh = appLocale.language.startsWith("zh", ignoreCase = true)
    val isRainy =
        (data.condition?.contains("雨") == true) ||
            (data.condition?.contains("rain", ignoreCase = true) == true) ||
            (data.rainSummary?.contains("雨") == true && !data.rainSummary.contains("无降雨") && !data.rainSummary.contains("暂无降雨"))
    val accent =
        when {
            (data.alertCount ?: 0) > 0 -> KiyoriSemanticTone.ORANGE.resolveColors()
            isRainy -> KiyoriSemanticTone.BLUE.resolveColors()
            else -> KiyoriSemanticTone.CYAN.resolveColors()
        }

    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = KiyoriUiShapes.control,
                    color = accent.container,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector =
                                when {
                                    (data.alertCount ?: 0) > 0 -> Icons.Outlined.WarningAmber
                                    isRainy -> Icons.Outlined.Umbrella
                                    data.condition?.contains("云") == true || data.condition?.contains("阴") == true -> Icons.Outlined.Cloud
                                    else -> Icons.Outlined.WbSunny
                                },
                            contentDescription = null,
                            tint = accent.icon,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = data.city,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle =
                        if (isZh) {
                            listOfNotNull(
                                data.condition,
                                if (data.todayHighC != null && data.todayLowC != null) {
                                    "${data.todayLowC.toInt()}° / ${data.todayHighC.toInt()}°"
                                } else null,
                            ).joinToString(" · ")
                        } else {
                            listOfNotNull(
                                data.condition,
                                if (data.todayHighC != null && data.todayLowC != null) {
                                    "L ${data.todayLowC.toInt()}° / H ${data.todayHighC.toInt()}°"
                                } else null,
                            ).joinToString(" · ")
                        }
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (data.temperatureC != null) {
                    Surface(shape = KiyoriUiShapes.pill, color = accent.container) {
                        Text(
                            text = "${data.temperatureC.toInt()}°C",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent.icon,
                        )
                    }
                }
            }

            if (isZh && !data.summaryZh.isNullOrBlank()) {
                Text(
                    text = data.summaryZh,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (!data.rainSummary.isNullOrBlank()) {
                Text(
                    text = data.rainSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                data.humidityPercent?.let { hum ->
                    WeatherMetricChip(
                        icon = Icons.Outlined.WaterDrop,
                        text = if (isZh) "湿度 $hum%" else "Humidity $hum%",
                    )
                }
                data.windSummary?.let { wind ->
                    WeatherMetricChip(icon = Icons.Outlined.Air, text = wind)
                }
                data.aqiLabel?.let { aqi ->
                    WeatherMetricChip(icon = Icons.Outlined.Cloud, text = aqi)
                }
                if (data.alertCount != null && data.alertCount > 0) {
                    val warnTone = KiyoriSemanticTone.ORANGE.resolveColors()
                    Surface(shape = KiyoriUiShapes.small, color = warnTone.container) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = warnTone.icon,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text =
                                    data.alertHeadline
                                        ?: if (isZh) "${data.alertCount} 条预警" else "${data.alertCount} alerts",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = warnTone.icon,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (data.partial) {
                    val partialTone = KiyoriSemanticTone.ORANGE.resolveColors()
                    Surface(shape = KiyoriUiShapes.small, color = partialTone.container) {
                        Text(
                            text =
                                if (isZh) {
                                    "部分数据缺失${if (data.failedSections.isNotEmpty()) " (${data.failedSections.joinToString(",")})" else ""}"
                                } else {
                                    "Partial data${if (data.failedSections.isNotEmpty()) " (${data.failedSections.joinToString(",")})" else ""}"
                                },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = partialTone.icon,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            val footerParts = buildList {
                data.providerName?.let { add(it) }
                data.fetchedAtEpochMillis?.let { ts ->
                    val formatted =
                        runCatching {
                            Instant.ofEpochMilli(ts)
                                .atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
                        }.getOrNull()
                    if (formatted != null) {
                        add(if (isZh) "观测更新 $formatted" else "Updated $formatted")
                    }
                }
            }
            if (footerParts.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = footerParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeatherMetricChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
) {
    Surface(
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
