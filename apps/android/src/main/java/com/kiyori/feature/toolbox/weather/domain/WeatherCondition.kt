package com.kiyori.feature.toolbox.weather.domain

import java.util.Locale

/**
 * 统一精细天气状态（覆盖 20 种主流气象场景），供全屏天气 UI、首页胶囊、矢量图标与 AI 摘要共享。
 */
enum class WeatherCondition(
    val defaultLabelZh: String,
    val shortLabelZh: String,
    val category: WeatherVisualCategory,
) {
    CLEAR("晴", "晴", WeatherVisualCategory.CLEAR),
    PARTLY_CLOUDY("少云", "多云", WeatherVisualCategory.PARTLY_CLOUDY),
    MOSTLY_CLOUDY("多云", "多云", WeatherVisualCategory.PARTLY_CLOUDY),
    OVERCAST("阴", "阴", WeatherVisualCategory.OVERCAST),
    FOG("雾", "雾", WeatherVisualCategory.FOG),
    HAZE("霾", "霾", WeatherVisualCategory.HAZE),
    SAND_DUST("沙尘", "沙尘", WeatherVisualCategory.HAZE),
    DRIZZLE("毛毛雨", "小雨", WeatherVisualCategory.RAIN),
    LIGHT_RAIN("小雨", "小雨", WeatherVisualCategory.RAIN),
    MODERATE_RAIN("中雨", "中雨", WeatherVisualCategory.RAIN),
    HEAVY_RAIN("大雨", "大雨", WeatherVisualCategory.HEAVY_RAIN),
    SHOWERS("阵雨", "阵雨", WeatherVisualCategory.RAIN),
    FREEZING_RAIN("冻雨", "冻雨", WeatherVisualCategory.SLEET),
    SLEET("雨夹雪", "雨夹雪", WeatherVisualCategory.SLEET),
    LIGHT_SNOW("小雪", "小雪", WeatherVisualCategory.SNOW),
    MODERATE_SNOW("中雪", "中雪", WeatherVisualCategory.SNOW),
    HEAVY_SNOW("大雪", "大雪", WeatherVisualCategory.SNOW),
    THUNDERSTORM("雷阵雨", "雷雨", WeatherVisualCategory.THUNDERSTORM),
    THUNDERSTORM_HAIL("雷暴冰雹", "冰雹", WeatherVisualCategory.THUNDERSTORM),
    WINDY("大风", "大风", WeatherVisualCategory.WINDY),
    ;

    val isPrecipitation: Boolean
        get() = category == WeatherVisualCategory.RAIN ||
            category == WeatherVisualCategory.HEAVY_RAIN ||
            category == WeatherVisualCategory.SLEET ||
            category == WeatherVisualCategory.SNOW ||
            category == WeatherVisualCategory.THUNDERSTORM

    companion object {
        fun fromNameOrNull(name: String?): WeatherCondition? =
            name?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                entries.firstOrNull { it.name == raw }
            }

        /** Open-Meteo WMO Weather interpretation codes (WW) 映射。 */
        fun fromWmoCode(code: Int): WeatherCondition? =
            when (code) {
                0 -> CLEAR
                1 -> PARTLY_CLOUDY
                2 -> MOSTLY_CLOUDY
                3 -> OVERCAST
                45, 48 -> FOG
                51, 53, 55 -> DRIZZLE
                56, 57 -> FREEZING_RAIN
                61 -> LIGHT_RAIN
                63 -> MODERATE_RAIN
                65 -> HEAVY_RAIN
                66, 67 -> FREEZING_RAIN
                71 -> LIGHT_SNOW
                73 -> MODERATE_SNOW
                75, 77 -> HEAVY_SNOW
                80 -> SHOWERS
                81 -> MODERATE_RAIN
                82 -> HEAVY_RAIN
                85 -> LIGHT_SNOW
                86 -> HEAVY_SNOW
                95 -> THUNDERSTORM
                96, 99 -> THUNDERSTORM_HAIL
                else -> null
            }

        /** 和风天气官方天气代码（100–999）映射。 */
        fun fromQWeatherCode(code: String?): WeatherCondition {
            val numeric = code?.trim()?.toIntOrNull() ?: return PARTLY_CLOUDY
            return when (numeric) {
                100, 150 -> CLEAR
                101, 151 -> MOSTLY_CLOUDY
                102, 103, 152, 153 -> PARTLY_CLOUDY
                104 -> OVERCAST
                300, 301, 350, 351 -> SHOWERS
                302, 303 -> THUNDERSTORM
                304 -> THUNDERSTORM_HAIL
                305, 309 -> LIGHT_RAIN
                306, 314, 399 -> MODERATE_RAIN
                307, 308, 310, 311, 312, 315, 316, 317, 318 -> HEAVY_RAIN
                313 -> FREEZING_RAIN
                400, 407, 457 -> LIGHT_SNOW
                401, 408, 499 -> MODERATE_SNOW
                402, 403, 409, 410 -> HEAVY_SNOW
                404, 405, 406, 456 -> SLEET
                500, 501, 509, 510, 514, 515 -> FOG
                502, 511, 512, 513 -> HAZE
                503, 504, 507, 508 -> SAND_DUST
                else -> if (numeric in 300..399) MODERATE_RAIN
                else if (numeric in 400..499) LIGHT_SNOW
                else if (numeric in 500..599) FOG
                else PARTLY_CLOUDY
            }
        }

        /** MET Norway Locationforecast 2.0 symbol_code 映射。 */
        fun fromMetNorwaySymbol(symbolCode: String?): WeatherCondition {
            val base = symbolCode?.trim()?.lowercase(Locale.ROOT)
                ?.removeSuffix("_day")
                ?.removeSuffix("_night")
                ?.removeSuffix("_polartwilight")
                ?: return PARTLY_CLOUDY
            return when {
                base.contains("thunder") -> THUNDERSTORM
                base.contains("sleet") -> SLEET
                base.contains("heavysnow") -> HEAVY_SNOW
                base.contains("lightsnow") -> LIGHT_SNOW
                base.contains("snow") -> MODERATE_SNOW
                base.contains("heavyrain") -> HEAVY_RAIN
                base.contains("lightrain") -> LIGHT_RAIN
                base.contains("rainshowers") -> SHOWERS
                base.contains("rain") -> MODERATE_RAIN
                base == "fog" -> FOG
                base == "clearsky" -> CLEAR
                base == "fair" -> PARTLY_CLOUDY
                base == "partlycloudy" -> MOSTLY_CLOUDY
                base == "cloudy" -> OVERCAST
                else -> PARTLY_CLOUDY
            }
        }

        /** 兼容旧版 8 枚举快照名称的迁移映射。 */
        fun fromLegacyVisualName(name: String?): WeatherCondition? =
            when (name?.trim()?.uppercase(Locale.ROOT)) {
                "CLEAR" -> CLEAR
                "PARTLY_CLOUDY" -> PARTLY_CLOUDY
                "OVERCAST" -> OVERCAST
                "FOG" -> FOG
                "DRIZZLE" -> DRIZZLE
                "RAIN" -> MODERATE_RAIN
                "SNOW" -> MODERATE_SNOW
                "THUNDERSTORM" -> THUNDERSTORM
                else -> fromNameOrNull(name)
            }
    }
}

enum class WeatherVisualCategory {
    CLEAR,
    PARTLY_CLOUDY,
    OVERCAST,
    FOG,
    HAZE,
    RAIN,
    HEAVY_RAIN,
    SLEET,
    SNOW,
    THUNDERSTORM,
    WINDY,
}
