package com.kiyori.capability.weather

internal data class WeatherToolOutcome(
    val success: Boolean,
    val payload: String = "",
    val error: String? = null,
)

internal fun interface WeatherToolPort {
    suspend fun execute(rawRequest: String): WeatherToolOutcome
}

/** 拒绝小数截断、整数溢出以及非法类型回落到默认值。 */
internal fun requireWeatherInteger(key: String, raw: Any?, range: IntRange): Int {
    val value = when (raw) {
        is Number -> raw.toString().toBigDecimalOrNull()?.stripTrailingZeros()
        is String -> raw.trim().toIntOrNull()?.toBigDecimal()
        else -> null
    }
    require(
        value != null && value.scale() <= 0 &&
            value >= range.first.toBigDecimal() && value <= range.last.toBigDecimal(),
    ) { "$key 必须是 ${range.first}–${range.last} 的整数" }
    return value.toInt()
}
