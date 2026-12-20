package com.kiyori.feature.toolbox.weather.domain

import kotlin.math.abs

const val WEATHER_BUNDLE_SCHEMA_VERSION = 2
const val WEATHER_FRESH_CACHE_MAX_AGE_MILLIS = 30L * 60L * 1_000L
const val WEATHER_DISPLAY_STALE_AGE_MILLIS = 6L * 60L * 60L * 1_000L
const val WEATHER_LAST_KNOWN_LOCATION_MAX_AGE_MILLIS = 30L * 60L * 1_000L
const val WEATHER_STALE_LOCATION_MAX_AGE_MILLIS = 24L * 60L * 60L * 1_000L
const val WEATHER_AUTO_LOCATION_ID = "auto:current_location"
const val WEATHER_MIN_VALID_TEMP_C = -100.0
const val WEATHER_MAX_VALID_TEMP_C = 70.0

data class WeatherCoordinates(
    val latitude: Double,
    val longitude: Double,
) {
    fun isValid(): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
}

/**
 * 统一城市/位置实体：支持自动定位与多城市列表。
 */
data class WeatherLocation(
    val id: String,
    val name: String,
    val admin: String = "",
    val country: String = "",
    val latitude: Double,
    val longitude: Double,
    val timezone: String = "",
    val isCurrentLocation: Boolean = false,
    val qweatherLocationId: String? = null,
) {
    val coordinates: WeatherCoordinates
        get() = WeatherCoordinates(latitude, longitude)

    val displaySubtitle: String
        get() = listOf(admin, country)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != name && it != "${name}市" && name != "${it}市" }
            .distinct()
            .joinToString(" · ")

    fun isSamePlaceAs(other: WeatherLocation): Boolean {
        if (isCurrentLocation && other.isCurrentLocation) return true
        if (id == other.id) return true
        if (!qweatherLocationId.isNullOrBlank() && qweatherLocationId == other.qweatherLocationId) return true
        return abs(latitude - other.latitude) < 0.05 && abs(longitude - other.longitude) < 0.05
    }

    companion object {
        fun manualId(latitude: Double, longitude: Double, qweatherLocationId: String? = null): String =
            if (!qweatherLocationId.isNullOrBlank()) {
                "qw:$qweatherLocationId"
            } else {
                val latKey = (latitude * 100.0).toInt()
                val lonKey = (longitude * 100.0).toInt()
                "geo:${latKey}_${lonKey}"
            }
    }
}

data class CurrentWeather(
    val temperatureC: Double,
    val feelsLikeC: Double? = null,
    val condition: WeatherCondition,
    val conditionText: String = condition.defaultLabelZh,
    val isDay: Boolean = true,
    val humidityPercent: Int? = null,
    val windSpeedKmh: Double? = null,
    val windGustKmh: Double? = null,
    val windDirectionDegrees: Int? = null,
    val windScale: Int? = null,
    val pressureHpa: Double? = null,
    val visibilityKm: Double? = null,
    val cloudCoverPercent: Int? = null,
    val dewPointC: Double? = null,
    val uvIndex: Double? = null,
    val precipitationMm: Double? = null,
    val observedTimeIso: String? = null,
)

data class MinutelyPoint(
    val timeIso: String,
    val precipMmPerHour: Double,
    val type: String = "rain",
)

data class MinutelyPrecipitation(
    val summary: String,
    val points: List<MinutelyPoint>,
    val updatedTimeIso: String? = null,
) {
    val hasPrecipitation: Boolean
        get() = points.any { it.precipMmPerHour > 0.0 }
}

data class HourlyForecastItem(
    val timeIso: String,
    val temperatureC: Double,
    val feelsLikeC: Double? = null,
    val condition: WeatherCondition,
    val conditionText: String = condition.defaultLabelZh,
    val isDay: Boolean = true,
    val precipProbabilityPercent: Int? = null,
    val precipMm: Double? = null,
    val windSpeedKmh: Double? = null,
    val windDirectionDegrees: Int? = null,
    val humidityPercent: Int? = null,
    val uvIndex: Double? = null,
    val pressureHpa: Double? = null,
)

data class AstroInfo(
    val sunriseIso: String? = null,
    val sunsetIso: String? = null,
    val moonriseIso: String? = null,
    val moonsetIso: String? = null,
    val moonPhase: String? = null,
)

data class DailyForecastItem(
    val date: String,
    val dayCondition: WeatherCondition,
    val dayConditionText: String = dayCondition.defaultLabelZh,
    val nightCondition: WeatherCondition? = null,
    val nightConditionText: String? = null,
    val tempMaxC: Double,
    val tempMinC: Double,
    val precipProbabilityPercent: Int? = null,
    val precipMm: Double? = null,
    val windSpeedKmh: Double? = null,
    val windDirectionDegrees: Int? = null,
    val humidityPercent: Int? = null,
    val uvIndexMax: Double? = null,
    val astro: AstroInfo? = null,
)

data class AirPollutant(
    val code: String,
    val name: String,
    val value: Double,
    val unit: String,
)

data class AirQualityInfo(
    val aqi: Int,
    val standardCode: String,
    val standardName: String,
    val category: String,
    val level: Int? = null,
    val primaryPollutant: String? = null,
    val healthEffect: String? = null,
    val generalAdvice: String? = null,
    val sensitiveAdvice: String? = null,
    val pollutants: List<AirPollutant> = emptyList(),
    val stationNames: List<String> = emptyList(),
    val sourceName: String = "",
)

enum class AlertSeverity(val rank: Int, val labelZh: String) {
    EXTREME(4, "红色预警"),
    SEVERE(3, "橙色预警"),
    MODERATE(2, "黄色预警"),
    MINOR(1, "蓝色预警"),
    UNKNOWN(0, "气象预警"),
    ;

    companion object {
        fun parse(severity: String?, colorCode: String?): AlertSeverity {
            val color = colorCode?.trim()?.lowercase().orEmpty()
            when {
                color == "red" || color.contains("红") -> return EXTREME
                color == "orange" || color.contains("橙") -> return SEVERE
                color == "yellow" || color.contains("黄") -> return MODERATE
                color == "blue" || color.contains("蓝") -> return MINOR
            }
            val sev = severity?.trim()?.lowercase().orEmpty()
            return when {
                sev.contains("extreme") -> EXTREME
                sev.contains("severe") -> SEVERE
                sev.contains("moderate") -> MODERATE
                sev.contains("minor") -> MINOR
                else -> UNKNOWN
            }
        }
    }
}

data class WeatherAlert(
    val id: String,
    val title: String,
    val eventType: String = "",
    val severity: AlertSeverity = AlertSeverity.UNKNOWN,
    val colorCode: String = "",
    val senderName: String = "",
    val issuedTimeIso: String? = null,
    val effectiveTimeIso: String? = null,
    val expireTimeIso: String? = null,
    val description: String = "",
    val instruction: String? = null,
)

data class LifeIndex(
    val typeId: String,
    val name: String,
    val level: String,
    val category: String,
    val text: String,
    val date: String = "",
)

data class WeatherAttribution(
    val primaryProviderId: String,
    val primaryProviderName: String,
    val providerUrl: String,
    val licenseNotice: String,
    val locationSource: String = "",
    val sectionSources: Map<String, String> = emptyMap(),
    val sectionWarnings: Map<String, String> = emptyMap(),
)

/**
 * 单城市完整气象数据包（WeatherRepository 缓存与 UI/AI 共享的唯一事实结构）。
 */
data class WeatherBundle(
    val location: WeatherLocation,
    val current: CurrentWeather,
    val minutely: MinutelyPrecipitation? = null,
    val hourly: List<HourlyForecastItem> = emptyList(),
    val daily: List<DailyForecastItem> = emptyList(),
    val airQuality: AirQualityInfo? = null,
    val alerts: List<WeatherAlert> = emptyList(),
    val lifeIndices: List<LifeIndex> = emptyList(),
    val attribution: WeatherAttribution,
    val fetchedAtEpochMillis: Long,
) {
    fun dayAtOffset(offset: Int): DailyForecastItem? =
        daily.firstOrNull { WeatherTimeline.dayOffset(it.date, current.observedTimeIso) == offset }

    val todayHighC: Double?
        get() = dayAtOffset(0)?.tempMaxC

    val todayLowC: Double?
        get() = dayAtOffset(0)?.tempMinC

    /** 无数据源或请求失败时，空列表不能证明没有预警。 */
    val alertsAvailable: Boolean
        get() = alerts.isNotEmpty() ||
            ("alerts" in attribution.sectionSources && "alerts" !in attribution.sectionWarnings)

    val highestAlertSeverity: AlertSeverity?
        get() = alerts.maxByOrNull { it.severity.rank }?.severity

    fun isStale(nowEpochMillis: Long, maxAgeMillis: Long = WEATHER_DISPLAY_STALE_AGE_MILLIS): Boolean =
        fetchedAtEpochMillis <= 0 || fetchedAtEpochMillis > nowEpochMillis || nowEpochMillis - fetchedAtEpochMillis > maxAgeMillis
}

enum class WeatherSourceMode(val titleZh: String, val subtitleZh: String) {
    SMART_AUTO("智能优先", "已配置和风时优先和风天气，否则自动使用免费气象源"),
    FREE_ONLY("纯免费源", "始终使用 Open-Meteo / MET Norway，不消耗和风额度"),
    QWEATHER_ONLY("仅和风天气", "强制使用和风专属 API（需配置 Host 与 Key）"),
}

enum class TemperatureUnit(val symbol: String, val labelZh: String) {
    CELSIUS("°C", "摄氏度 (°C)"),
    FAHRENHEIT("°F", "华氏度 (°F)"),
}

enum class WindSpeedUnit(val labelZh: String) {
    KMH("km/h"),
    MS("m/s"),
    BEAUFORT("蒲福风级"),
}

enum class PressureUnit(val labelZh: String) {
    HPA("hPa"),
    MMHG("mmHg"),
}

data class WeatherConfig(
    val useAutoLocation: Boolean = true,
    val savedCities: List<WeatherLocation> = emptyList(),
    val activeCityId: String? = null,
    val sourceMode: WeatherSourceMode = WeatherSourceMode.SMART_AUTO,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val windSpeedUnit: WindSpeedUnit = WindSpeedUnit.KMH,
    val pressureUnit: PressureUnit = PressureUnit.HPA,
) {
    /** 供多城市 Pager 渲染的完整槽位列表（自动定位启用时排在第一位）。 */
    fun citySlotIds(): List<String> = buildList {
        if (useAutoLocation) add(WEATHER_AUTO_LOCATION_ID)
        savedCities.forEach { city ->
            if (city.id != WEATHER_AUTO_LOCATION_ID && city.id !in this) {
                add(city.id)
            }
        }
    }
}

data class QWeatherCredentialStatus(
    val apiHost: String = "",
    val hasApiKey: Boolean = false,
    val maskedKeyPreview: String = "",
    val defaultCity: String = "",
    val hostValid: Boolean = false,
) {
    val isReady: Boolean
        get() = hostValid && hasApiKey
}

data class WeatherDiagnostics(
    val lastAttemptAtMillis: Long = 0L,
    val lastSuccessAtMillis: Long = 0L,
    val locationSource: String = "",
    val activeProviderName: String = "",
    val lastErrorDetail: String? = null,
)

enum class WeatherFailureReason {
    PERMISSION_REQUIRED,
    PERMISSION_DENIED,
    LOCATION_DISABLED,
    LOCATION_UNAVAILABLE,
    QWEATHER_NOT_CONFIGURED,
    QWEATHER_AUTH_FAILED,
    NETWORK_UNAVAILABLE,
    INVALID_RESPONSE,
}

/** 首页左上角胶囊消费的轻量摘要状态，冷启动从快速缓存直接构造。 */
sealed interface WeatherHomeSummary {
    data object PermissionRequired : WeatherHomeSummary
    data object PermissionDenied : WeatherHomeSummary
    data object Loading : WeatherHomeSummary
    data class Available(
        val cityId: String,
        val cityName: String,
        val temperatureC: Double,
        val condition: WeatherCondition,
        val conditionText: String,
        val isDay: Boolean,
        val observedAtEpochMillis: Long,
        val isRefreshing: Boolean,
        val isStale: Boolean,
        val isCurrentLocation: Boolean,
        val highestAlertSeverity: AlertSeverity? = null,
        val aqiValue: Int? = null,
        val aqiCategory: String? = null,
        val providerId: String? = null,
    ) : WeatherHomeSummary
    data class Unavailable(val reason: WeatherFailureReason, val message: String) : WeatherHomeSummary
}

data class CityWeatherSlotState(
    val slotId: String,
    val location: WeatherLocation?,
    val bundle: WeatherBundle? = null,
    val isLoading: Boolean = false,
    val errorReason: WeatherFailureReason? = null,
    val errorMessage: String? = null,
    val isStale: Boolean = false,
)

data class WeatherWorkspaceState(
    val config: WeatherConfig = WeatherConfig(),
    val qweatherStatus: QWeatherCredentialStatus = QWeatherCredentialStatus(),
    val slots: List<CityWeatherSlotState> = emptyList(),
    val activeSlotId: String? = null,
    val hasLocationPermission: Boolean = false,
    val diagnostics: WeatherDiagnostics = WeatherDiagnostics(),
) {
    val activeSlot: CityWeatherSlotState?
        get() = slots.firstOrNull { it.slotId == activeSlotId } ?: slots.firstOrNull()
}

data class QWeatherConnectivityResult(
    val success: Boolean,
    val apiHost: String,
    val latencyMs: Long,
    val cityName: String? = null,
    val temperatureC: Double? = null,
    val conditionText: String? = null,
    val message: String,
)

internal fun isValidWeatherTemperature(tempC: Double): Boolean =
    tempC.isFinite() && tempC in WEATHER_MIN_VALID_TEMP_C..WEATHER_MAX_VALID_TEMP_C
