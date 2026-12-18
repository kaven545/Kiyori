package com.kiyori.feature.toolbox.weather.data.provider

import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import java.util.Locale

enum class WeatherCapability {
    CURRENT,
    HOURLY,
    DAILY,
    AIR_QUALITY,
    ALERTS,
    MINUTELY,
    LIFE_INDICES,
    GEOCODING,
}

interface WeatherProvider {
    val id: String
    val displayName: String
    val providerUrl: String
    val licenseNotice: String
    val capabilities: Set<WeatherCapability>

    suspend fun fetchBundle(
        location: WeatherLocation,
        locationSourceLabel: String = "",
        hourlyHours: Int = 48,
        dailyDays: Int = 10,
    ): WeatherBundle

    suspend fun searchCities(
        query: String,
        adminFilter: String? = null,
        limit: Int = 10,
    ): List<WeatherLocation> = emptyList()
}

class WeatherProviderException(
    val reason: WeatherFailureReason,
    message: String,
    val httpStatus: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * 和风天气官方专属主机安全白名单校验与脱敏工具。
 * 强制仅允许 `*.qweatherapi.com` HTTPS 主机，防止误配置将 X-QW-Api-Key 发往第三方代理或明文 HTTP。
 */
object QWeatherHostPolicy {
    private val OFFICIAL_HOST_REGEX =
        Regex("^[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.qweatherapi\\.com$")

    fun normalizeAndValidateHost(rawHost: String?): String? {
        val trimmed = rawHost?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", ignoreCase = true)) return null
        val withoutScheme = trimmed
            .replace(Regex("^https://", RegexOption.IGNORE_CASE), "")
            .trimEnd('/')
            .lowercase(Locale.ROOT)
        if (!OFFICIAL_HOST_REGEX.matches(withoutScheme)) return null
        return withoutScheme
    }

    fun requireOfficialBaseUrl(rawHost: String?): String {
        val host = normalizeAndValidateHost(rawHost)
            ?: throw WeatherProviderException(
                reason = WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                message = "QWEATHER_API_HOST 必须是和风天气官方专属 HTTPS 主机（*.qweatherapi.com）",
            )
        return "https://$host"
    }

    fun maskApiKey(rawKey: String?): String {
        val key = rawKey?.trim().orEmpty()
        return when {
            key.isEmpty() -> ""
            key.length <= 8 -> "••••••••"
            else -> "${key.take(4)}••••${key.takeLast(4)}"
        }
    }
}
