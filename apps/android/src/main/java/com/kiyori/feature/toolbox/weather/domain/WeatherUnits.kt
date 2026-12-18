package com.kiyori.feature.toolbox.weather.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object WeatherUnits {

    fun formatTemperature(
        celsius: Double,
        unit: TemperatureUnit,
        withUnit: Boolean = true,
    ): String {
        val converted = if (unit == TemperatureUnit.FAHRENHEIT) celsius * 9.0 / 5.0 + 32.0 else celsius
        val rounded = converted.roundToInt()
        return if (withUnit) "$rounded${unit.symbol}" else "$rounded°"
    }

    fun formatTemperatureDelta(celsiusDelta: Double, unit: TemperatureUnit): String {
        val converted = if (unit == TemperatureUnit.FAHRENHEIT) celsiusDelta * 9.0 / 5.0 else celsiusDelta
        val rounded = converted.roundToInt()
        return if (rounded > 0) "+${rounded}°" else "${rounded}°"
    }

    fun formatWindSpeed(kmh: Double, unit: WindSpeedUnit): String =
        when (unit) {
            WindSpeedUnit.KMH -> "${kmh.roundToInt()} km/h"
            WindSpeedUnit.MS -> String.format(Locale.US, "%.1f m/s", kmh / 3.6)
            WindSpeedUnit.BEAUFORT -> "${kmhToBeaufort(kmh)}级"
        }

    fun kmhToBeaufort(kmh: Double): Int =
        when {
            kmh < 1.0 -> 0
            kmh < 6.0 -> 1
            kmh < 12.0 -> 2
            kmh < 20.0 -> 3
            kmh < 29.0 -> 4
            kmh < 39.0 -> 5
            kmh < 50.0 -> 6
            kmh < 62.0 -> 7
            kmh < 75.0 -> 8
            kmh < 89.0 -> 9
            kmh < 103.0 -> 10
            kmh < 118.0 -> 11
            else -> 12
        }

    fun beaufortLabelZh(scale: Int): String =
        when (scale.coerceIn(0, 12)) {
            0 -> "无风"
            1 -> "软风"
            2 -> "轻风"
            3 -> "微风"
            4 -> "和风"
            5 -> "清风"
            6 -> "强风"
            7 -> "疾风"
            8 -> "大风"
            9 -> "烈风"
            10 -> "狂风"
            11 -> "暴风"
            else -> "飓风"
        }

    fun compassDirectionZh(degrees: Int?): String {
        if (degrees == null) return "微风"
        val normalized = ((degrees % 360) + 360) % 360
        val directions = arrayOf(
            "北风", "东北偏北风", "东北风", "东北偏东风",
            "东风", "东南偏东风", "东南风", "东南偏南风",
            "南风", "西南偏南风", "西南风", "西南偏西风",
            "西风", "西北偏西风", "西北风", "西北偏北风",
        )
        val index = ((normalized + 11.25) / 22.5).toInt() % 16
        return directions[index]
    }

    fun shortCompassZh(degrees: Int?): String {
        if (degrees == null) return "--"
        val normalized = ((degrees % 360) + 360) % 360
        val directions = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
        val index = ((normalized + 22.5) / 45.0).toInt() % 8
        return "${directions[index]}风"
    }

    fun formatPressure(hpa: Double, unit: PressureUnit): String =
        when (unit) {
            PressureUnit.HPA -> "${hpa.roundToInt()} hPa"
            PressureUnit.MMHG -> "${(hpa * 0.75006168).roundToInt()} mmHg"
        }

    fun pressureContextZh(hpa: Double): String =
        when {
            hpa >= 1025.0 -> "高气压 · 天气稳定"
            hpa >= 1008.0 -> "气压正常"
            hpa >= 995.0 -> "气压偏低 · 易多云雨"
            else -> "低气压 · 注意天气变化"
        }

    fun formatVisibility(km: Double): String =
        when {
            km >= 10.0 -> "${km.roundToInt()} km"
            km >= 1.0 -> String.format(Locale.US, "%.1f km", km)
            else -> "${(km * 1000).roundToInt()} m"
        }

    fun visibilityContextZh(km: Double): String =
        when {
            km >= 15.0 -> "极佳 · 视野通透"
            km >= 10.0 -> "良好 · 清晰可见"
            km >= 4.0 -> "一般 · 轻度薄雾"
            km >= 1.0 -> "较差 · 注意行车"
            else -> "很差 · 浓雾预警"
        }

    fun uvLevelZh(uv: Double): String =
        when {
            uv < 3.0 -> "弱"
            uv < 6.0 -> "中等"
            uv < 8.0 -> "较强"
            uv < 11.0 -> "很强"
            else -> "极强"
        }

    fun uvAdviceZh(uv: Double): String =
        when {
            uv < 3.0 -> "无需特别防晒，可安心户外活动"
            uv < 6.0 -> "外出建议涂抹 SPF15+ 防晒霜并佩戴太阳镜"
            uv < 8.0 -> "中午前后减少暴晒，建议 SPF30+ 与遮阳帽"
            uv < 11.0 -> "尽量避开 10:00–16:00 直晒，做好全面防晒"
            else -> "紫外线极强，避免长时间户外停留"
        }

    fun humidityContextZh(humidityPercent: Int): String =
        when {
            humidityPercent < 30 -> "空气偏干燥，注意补水保湿"
            humidityPercent <= 65 -> "体感舒适宜人"
            humidityPercent <= 80 -> "空气偏湿润"
            else -> "空气潮湿闷热"
        }

    fun aqiCategoryFromUsAqi(aqi: Int): Pair<String, Int> =
        when {
            aqi <= 50 -> "优" to 1
            aqi <= 100 -> "良" to 2
            aqi <= 150 -> "轻度污染" to 3
            aqi <= 200 -> "中度污染" to 4
            aqi <= 300 -> "重度污染" to 5
            else -> "严重污染" to 6
        }

    fun aqiAdviceFromLevel(level: Int): Pair<String, String> =
        when (level.coerceIn(1, 6)) {
            1 -> "空气清新，各类人群可正常户外活动。" to "敏感人群可自由进行户外锻炼。"
            2 -> "空气质量可接受，极少数异常敏感人群应减少户外活动。" to "哮喘或心肺敏感人群适度控制运动强度。"
            3 -> "轻度污染，建议减少长时间高强度户外锻炼。" to "儿童、老年人及呼吸道敏感人群减少外出。"
            4 -> "中度污染，户外活动建议佩戴防护口罩。" to "敏感人群避免户外运动，室内开启空气净化。"
            5 -> "重度污染，尽量减少外出并关闭门窗。" to "敏感人群停留在室内，避免体力消耗。"
            else -> "严重污染，避免一切户外活动。" to "请全程留在室内并做好空气过滤防护。"
        }

    fun moonPhaseLabelZh(raw: String?): String {
        val key = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            key.isEmpty() -> ""
            key.contains("new") -> "新月"
            key.contains("waxing-crescent") || key.contains("waxing crescent") -> "蛾眉月"
            key.contains("first-quarter") || key.contains("first quarter") -> "上弦月"
            key.contains("waxing-gibbous") || key.contains("waxing gibbous") -> "盈凸月"
            key.contains("full") -> "满月"
            key.contains("waning-gibbous") || key.contains("waning gibbous") -> "亏凸月"
            key.contains("last-quarter") || key.contains("third-quarter") || key.contains("last quarter") -> "下弦月"
            key.contains("waning-crescent") || key.contains("waning crescent") -> "残月"
            else -> raw?.trim().orEmpty()
        }
    }

    /** 从 ISO 时间字符串（如 2026-12-18T07:30+08:00 或 2026-12-18T07:30）提取 HH:mm。 */
    fun extractHourMinute(iso: String?): String {
        if (iso.isNullOrBlank()) return "--:--"
        val tIndex = iso.indexOf('T')
        if (tIndex >= 0 && iso.length >= tIndex + 6) {
            return iso.substring(tIndex + 1, tIndex + 6)
        }
        return if (iso.length >= 5) iso.takeLast(5) else iso
    }

    /** 从 ISO 时间字符串提取小时（0..23）。 */
    fun extractHourOfDay(iso: String?): Int? {
        val hhmm = extractHourMinute(iso)
        return hhmm.substringBefore(':').toIntOrNull()?.takeIf { it in 0..23 }
    }

    /** 从 HH:mm 计算当日分钟数（0..1439）。 */
    fun minutesOfDay(isoOrHhMm: String?): Int? {
        val hhmm = extractHourMinute(isoOrHhMm)
        val parts = hhmm.split(':')
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatDailyDayLabel(dateStr: String, index: Int): String {
        if (index == 0) return "今天"
        if (index == 1) return "明天"
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateStr.take(10))
        }.getOrNull() ?: return dateStr.takeLast(5)
        val cal = Calendar.getInstance().apply { time = parsed }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "周一"
            Calendar.TUESDAY -> "周二"
            Calendar.WEDNESDAY -> "周三"
            Calendar.THURSDAY -> "周四"
            Calendar.FRIDAY -> "周五"
            Calendar.SATURDAY -> "周六"
            Calendar.SUNDAY -> "周日"
            else -> dateStr.takeLast(5)
        }
    }

    fun formatShortDate(dateStr: String): String {
        val clean = dateStr.take(10)
        return if (clean.length == 10 && clean[4] == '-' && clean[7] == '-') {
            "${clean.substring(5, 7)}/${clean.substring(8, 10)}"
        } else {
            clean.takeLast(5)
        }
    }

    fun formatUpdatedLabel(epochMillis: Long, nowEpochMillis: Long = System.currentTimeMillis()): String {
        if (epochMillis <= 0L) return "尚未更新"
        val diffMs = (nowEpochMillis - epochMillis).coerceAtLeast(0L)
        val diffMin = diffMs / 60_000L
        return when {
            diffMin < 1L -> "刚刚更新"
            diffMin < 60L -> "${diffMin} 分钟前"
            diffMin < 24L * 60L -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMillis)) + " 更新"
            else -> SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(epochMillis))
        }
    }

    fun distanceKmBetween(a: WeatherCoordinates, b: WeatherCoordinates): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val sinLat = sin(dLat / 2.0)
        val sinLon = sin(dLon / 2.0)
        val h = sinLat * sinLat +
            cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sinLon * sinLon
        return 2.0 * earthRadiusKm * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    /** 基于日出/日落或当前小时估算是否白天。 */
    fun inferIsDay(
        timeIso: String?,
        sunriseIso: String? = null,
        sunsetIso: String? = null,
    ): Boolean {
        val currentMin = minutesOfDay(timeIso) ?: Calendar.getInstance().let {
            it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
        }
        val riseMin = minutesOfDay(sunriseIso) ?: (6 * 60)
        val setMin = minutesOfDay(sunsetIso) ?: (18 * 60 + 30)
        return currentMin in riseMin until setMin
    }
}
