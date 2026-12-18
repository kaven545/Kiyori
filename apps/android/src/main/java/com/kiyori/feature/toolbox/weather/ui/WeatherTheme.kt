package com.kiyori.feature.toolbox.weather.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.kiyori.feature.toolbox.weather.domain.AlertSeverity
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherVisualCategory

@Immutable
internal data class WeatherSkyPalette(
    val topColor: Color,
    val middleColor: Color,
    val bottomColor: Color,
    val accentColor: Color,
    val onSkyPrimary: Color,
    val onSkySecondary: Color,
    val heroPillContainer: Color,
)

/**
 * 动态大气天空配色：根据天气类别与昼夜状态呈现细腻梯度，
 * 顶部文本固定为高对比度浅色以确保 Hero 区在任何深浅主题下均超过 4.5:1 对比度。
 */
internal object WeatherPalette {

    fun skyPalette(
        condition: WeatherCondition,
        isDay: Boolean,
        isDarkTheme: Boolean,
    ): WeatherSkyPalette {
        val bottomFade = if (isDarkTheme) Color(0xFF101318) else Color(0xFFF3F6FA)
        return when (condition.category) {
            WeatherVisualCategory.CLEAR -> if (isDay) {
                WeatherSkyPalette(
                    topColor = Color(0xFF1565C0),
                    middleColor = Color(0xFF3E8EE6),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFFFD54F),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFE3F2FD),
                    heroPillContainer = Color(0x33FFFFFF),
                )
            } else {
                WeatherSkyPalette(
                    topColor = Color(0xFF0A142E),
                    middleColor = Color(0xFF1B2F5C),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFF90CAF9),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFCBD5E1),
                    heroPillContainer = Color(0x2BFFFFFF),
                )
            }

            WeatherVisualCategory.PARTLY_CLOUDY -> if (isDay) {
                WeatherSkyPalette(
                    topColor = Color(0xFF2563A6),
                    middleColor = Color(0xFF5A95CF),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFFFCA28),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFE5EFFA),
                    heroPillContainer = Color(0x33FFFFFF),
                )
            } else {
                WeatherSkyPalette(
                    topColor = Color(0xFF111C38),
                    middleColor = Color(0xFF283B63),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFF94A3B8),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFCBD5E1),
                    heroPillContainer = Color(0x2BFFFFFF),
                )
            }

            WeatherVisualCategory.OVERCAST -> if (isDay) {
                WeatherSkyPalette(
                    topColor = Color(0xFF475B70),
                    middleColor = Color(0xFF6B8196),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFCBD5E1),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFE2E8F0),
                    heroPillContainer = Color(0x30FFFFFF),
                )
            } else {
                WeatherSkyPalette(
                    topColor = Color(0xFF1C2533),
                    middleColor = Color(0xFF334155),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFF94A3B8),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFCBD5E1),
                    heroPillContainer = Color(0x29FFFFFF),
                )
            }

            WeatherVisualCategory.RAIN,
            WeatherVisualCategory.HEAVY_RAIN,
            -> if (isDay) {
                WeatherSkyPalette(
                    topColor = Color(0xFF2B4666),
                    middleColor = Color(0xFF4A6B8C),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFF7DD3FC),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFDBEAFE),
                    heroPillContainer = Color(0x30FFFFFF),
                )
            } else {
                WeatherSkyPalette(
                    topColor = Color(0xFF0F1D30),
                    middleColor = Color(0xFF1E3A5F),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFF60A5FA),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFBFDBFE),
                    heroPillContainer = Color(0x29FFFFFF),
                )
            }

            WeatherVisualCategory.THUNDERSTORM -> WeatherSkyPalette(
                topColor = Color(0xFF1E1B3A),
                middleColor = Color(0xFF3B336B),
                bottomColor = bottomFade,
                accentColor = Color(0xFFFDE047),
                onSkyPrimary = Color.White,
                onSkySecondary = Color(0xFFE0E7FF),
                heroPillContainer = Color(0x2EFFFFFF),
            )

            WeatherVisualCategory.SNOW,
            WeatherVisualCategory.SLEET,
            -> if (isDay) {
                WeatherSkyPalette(
                    topColor = Color(0xFF3A6082),
                    middleColor = Color(0xFF6D93B5),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFE0F2FE),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFF0F9FF),
                    heroPillContainer = Color(0x33FFFFFF),
                )
            } else {
                WeatherSkyPalette(
                    topColor = Color(0xFF16273D),
                    middleColor = Color(0xFF2D4969),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFBAE6FD),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFE0F2FE),
                    heroPillContainer = Color(0x2BFFFFFF),
                )
            }

            WeatherVisualCategory.FOG,
            WeatherVisualCategory.HAZE,
            -> if (isDay) {
                WeatherSkyPalette(
                    topColor = Color(0xFF5B6470),
                    middleColor = Color(0xFF818B99),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFE5E7EB),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFF1F5F9),
                    heroPillContainer = Color(0x30FFFFFF),
                )
            } else {
                WeatherSkyPalette(
                    topColor = Color(0xFF222730),
                    middleColor = Color(0xFF3B4252),
                    bottomColor = bottomFade,
                    accentColor = Color(0xFFCBD5E1),
                    onSkyPrimary = Color.White,
                    onSkySecondary = Color(0xFFE2E8F0),
                    heroPillContainer = Color(0x29FFFFFF),
                )
            }

            WeatherVisualCategory.WINDY -> WeatherSkyPalette(
                topColor = Color(0xFF1E5E7A),
                middleColor = Color(0xFF448BA8),
                bottomColor = bottomFade,
                accentColor = Color(0xFFA5F3FC),
                onSkyPrimary = Color.White,
                onSkySecondary = Color(0xFFE0F7FA),
                heroPillContainer = Color(0x30FFFFFF),
            )
        }
    }

    /** 温度语义色（平滑用于逐小时温度曲线与多日温差胶囊条）。 */
    fun temperatureColor(tempC: Double): Color =
        when {
            tempC <= -10.0 -> Color(0xFF3B82F6)
            tempC <= 0.0 -> Color(0xFF38BDF8)
            tempC <= 10.0 -> Color(0xFF22D3EE)
            tempC <= 18.0 -> Color(0xFF34D399)
            tempC <= 26.0 -> Color(0xFFFBBF24)
            tempC <= 33.0 -> Color(0xFFF97316)
            else -> Color(0xFFEF4444)
        }

    /** AQI 6 级语义色。 */
    fun aqiColor(aqi: Int): Color =
        when {
            aqi <= 50 -> Color(0xFF16A34A)
            aqi <= 100 -> Color(0xFFCA8A04)
            aqi <= 150 -> Color(0xFFEA580C)
            aqi <= 200 -> Color(0xFFDC2626)
            aqi <= 300 -> Color(0xFF9333EA)
            else -> Color(0xFF881337)
        }

    fun uvColor(uv: Double): Color =
        when {
            uv < 3.0 -> Color(0xFF22C55E)
            uv < 6.0 -> Color(0xFFEAB308)
            uv < 8.0 -> Color(0xFFF97316)
            uv < 11.0 -> Color(0xFFEF4444)
            else -> Color(0xFFA855F7)
        }

    fun alertContainerColor(severity: AlertSeverity, isDark: Boolean): Color =
        when (severity) {
            AlertSeverity.EXTREME -> if (isDark) Color(0xFF5C171B) else Color(0xFFFEE2E2)
            AlertSeverity.SEVERE -> if (isDark) Color(0xFF5C280E) else Color(0xFFFFEDD5)
            AlertSeverity.MODERATE -> if (isDark) Color(0xFF4D3B09) else Color(0xFFFEF9C3)
            AlertSeverity.MINOR -> if (isDark) Color(0xFF123254) else Color(0xFFDBEAFE)
            AlertSeverity.UNKNOWN -> if (isDark) Color(0xFF332D41) else Color(0xFFE8DEF8)
        }

    fun alertAccentColor(severity: AlertSeverity, isDark: Boolean): Color =
        when (severity) {
            AlertSeverity.EXTREME -> if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
            AlertSeverity.SEVERE -> if (isDark) Color(0xFFFDBA74) else Color(0xFFC2410C)
            AlertSeverity.MODERATE -> if (isDark) Color(0xFFFDE047) else Color(0xFFA16207)
            AlertSeverity.MINOR -> if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
            AlertSeverity.UNKNOWN -> if (isDark) Color(0xFFD0BCFF) else Color(0xFF6750A4)
        }
}
