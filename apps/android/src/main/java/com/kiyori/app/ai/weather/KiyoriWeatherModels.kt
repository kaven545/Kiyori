package com.kiyori.app.ai.weather

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.EOFException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val KIYORI_WEATHER_SNAPSHOT_SCHEMA_VERSION = 1
internal const val KIYORI_WEATHER_SNAPSHOT_MAX_AGE_MILLIS = 6L * 60L * 60L * 1_000L
internal const val KIYORI_WEATHER_LAST_KNOWN_MAX_AGE_MILLIS = 30L * 60L * 1_000L
internal const val KIYORI_WEATHER_STALE_LOCATION_MAX_AGE_MILLIS = 24L * 60L * 60L * 1_000L
private const val KIYORI_WEATHER_MIN_TEMPERATURE_CELSIUS = -100.0
private const val KIYORI_WEATHER_MAX_TEMPERATURE_CELSIUS = 70.0

internal enum class KiyoriWeatherLocationMode {
    AUTO,
    MANUAL,
}

internal data class KiyoriWeatherCityPreset(
    val name: String,
    val admin: String = "",
    val country: String = "",
    val latitude: Double,
    val longitude: Double,
) {
    val displaySubtitle: String
        get() = listOf(admin, country).filter { it.isNotBlank() && it != name }.joinToString(" · ")
}

internal data class KiyoriWeatherDailyItem(
    val date: String,
    val visual: KiyoriWeatherVisual,
    val tempMaxCelsius: Double,
    val tempMinCelsius: Double,
)

internal data class KiyoriWeatherDetails(
    val feelsLikeCelsius: Double? = null,
    val humidityPercent: Int? = null,
    val windSpeedKmh: Double? = null,
    val todayHighCelsius: Double? = null,
    val todayLowCelsius: Double? = null,
    val daily: List<KiyoriWeatherDailyItem> = emptyList(),
    val sourceName: String = "Open-Meteo",
    val locationSource: String = "",
)

internal data class KiyoriWeatherConfig(
    val mode: KiyoriWeatherLocationMode = KiyoriWeatherLocationMode.AUTO,
    val manualCity: KiyoriWeatherCityPreset? = null,
    val savedCities: List<KiyoriWeatherCityPreset> = emptyList(),
    val useFahrenheit: Boolean = false,
)

internal data class KiyoriWeatherDiagnostics(
    val lastAttemptAtMillis: Long = 0L,
    val lastSuccessAtMillis: Long = 0L,
    val locationSource: String = "",
    val weatherSource: String = "",
    val lastErrorDetail: String? = null,
)

internal sealed interface KiyoriWeatherState {
    data object PermissionRequired : KiyoriWeatherState

    data object PermissionDenied : KiyoriWeatherState

    data object Loading : KiyoriWeatherState

    data class Available(
        val city: String,
        val temperatureCelsius: Double,
        val visual: KiyoriWeatherVisual,
        val observedAtEpochMillis: Long,
        val isRefreshing: Boolean,
        val details: KiyoriWeatherDetails? = null,
        val isManualLocation: Boolean = false,
        val isStale: Boolean = false,
    ) : KiyoriWeatherState

    data class Unavailable(val reason: KiyoriWeatherFailure) : KiyoriWeatherState
}

internal enum class KiyoriWeatherFailure {
    LOCATION_DISABLED,
    LOCATION_UNAVAILABLE,
    CITY_UNAVAILABLE,
    NETWORK_UNAVAILABLE,
    INVALID_RESPONSE,
}

internal enum class KiyoriWeatherVisual {
    CLEAR,
    PARTLY_CLOUDY,
    OVERCAST,
    FOG,
    DRIZZLE,
    RAIN,
    SNOW,
    THUNDERSTORM,
}

internal data class KiyoriCurrentWeather(
    val temperatureCelsius: Double,
    val visual: KiyoriWeatherVisual,
    val details: KiyoriWeatherDetails? = null,
)

internal data class KiyoriWeatherSnapshot(
    val city: String,
    val temperatureCelsius: Double,
    val visual: KiyoriWeatherVisual,
    val observedAtEpochMillis: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val details: KiyoriWeatherDetails? = null,
    val isManualLocation: Boolean = false,
)

internal data class KiyoriWeatherCoordinates(
    val latitude: Double,
    val longitude: Double,
)

internal data class KiyoriWeatherLocationCandidate(
    val provider: String,
    val coordinates: KiyoriWeatherCoordinates,
    val observedAtEpochMillis: Long,
)

internal data class KiyoriIpLocationResult(
    val coordinates: KiyoriWeatherCoordinates,
    val city: String?,
    val source: String,
)

internal class KiyoriWeatherResponseException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

internal fun parseKiyoriCurrentWeather(json: String): KiyoriCurrentWeather =
    try {
        val root = JsonParser.parseString(json).asJsonObject
        val currentUnits = root.getAsJsonObject("current_units")
        if (currentUnits.get("temperature_2m").asString != "\u00B0C") {
            throw KiyoriWeatherResponseException(
                "Open-Meteo returned a non-Celsius temperature unit",
            )
        }
        val current = root.getAsJsonObject("current")
        val temperatureCelsius = current.get("temperature_2m").asDouble
        if (!isValidKiyoriWeatherTemperature(temperatureCelsius)) {
            throw KiyoriWeatherResponseException(
                "Open-Meteo returned an invalid Celsius temperature",
            )
        }
        val visual = mapKiyoriWeatherCode(current.get("weather_code").asInt)
        val feelsLike = current.get("apparent_temperature")?.takeIf { !it.isJsonNull }?.asDouble
            ?.takeIf(::isValidKiyoriWeatherTemperature)
        val humidity = current.get("relative_humidity_2m")?.takeIf { !it.isJsonNull }?.asInt
            ?.takeIf { it in 0..100 }
        val windSpeed = current.get("wind_speed_10m")?.takeIf { !it.isJsonNull }?.asDouble
            ?.takeIf { it.isFinite() && it >= 0.0 }
        val dailyList = parseOpenMeteoDaily(root.getAsJsonObject("daily"))
        val today = dailyList.firstOrNull()
        val details = if (feelsLike != null || humidity != null || windSpeed != null || dailyList.isNotEmpty()) {
            KiyoriWeatherDetails(
                feelsLikeCelsius = feelsLike,
                humidityPercent = humidity,
                windSpeedKmh = windSpeed,
                todayHighCelsius = today?.tempMaxCelsius,
                todayLowCelsius = today?.tempMinCelsius,
                daily = dailyList,
                sourceName = "Open-Meteo",
            )
        } else {
            null
        }
        KiyoriCurrentWeather(
            temperatureCelsius = temperatureCelsius,
            visual = visual,
            details = details,
        )
    } catch (error: KiyoriWeatherResponseException) {
        throw error
    } catch (error: RuntimeException) {
        throw KiyoriWeatherResponseException("Invalid Open-Meteo current-weather response", error)
    }

private fun parseOpenMeteoDaily(daily: JsonObject?): List<KiyoriWeatherDailyItem> {
    if (daily == null) return emptyList()
    val dates = daily.getAsJsonArray("time") ?: return emptyList()
    val codes = daily.getAsJsonArray("weather_code") ?: return emptyList()
    val highs = daily.getAsJsonArray("temperature_2m_max") ?: return emptyList()
    val lows = daily.getAsJsonArray("temperature_2m_min") ?: return emptyList()
    val count = minOf(dates.size(), codes.size(), highs.size(), lows.size(), 5)
    val result = ArrayList<KiyoriWeatherDailyItem>(count)
    for (i in 0 until count) {
        val date = dates[i]?.asString?.takeIf { it.isNotBlank() } ?: continue
        val code = codes[i]?.asInt ?: continue
        val maxTemp = highs[i]?.asDouble ?: continue
        val minTemp = lows[i]?.asDouble ?: continue
        val visual = runCatching { mapKiyoriWeatherCode(code) }.getOrDefault(KiyoriWeatherVisual.PARTLY_CLOUDY)
        if (isValidKiyoriWeatherTemperature(maxTemp) && isValidKiyoriWeatherTemperature(minTemp)) {
            result.add(KiyoriWeatherDailyItem(date, visual, maxTemp, minTemp))
        }
    }
    return result
}

/** 备源 wttr.in JSON 解析：在 Open-Meteo 遇国内网络/TLS 抖动时自动无缝兜底。 */
internal fun parseWttrInCurrentWeather(json: String): KiyoriCurrentWeather =
    try {
        val root = JsonParser.parseString(json).asJsonObject
        val currentCondition = root.getAsJsonArray("current_condition")
            ?.firstOrNull()?.asJsonObject
            ?: throw KiyoriWeatherResponseException("Missing wttr.in current_condition")
        val tempC = currentCondition.get("temp_C")?.asString?.toDoubleOrNull()
            ?: throw KiyoriWeatherResponseException("Invalid wttr.in temperature")
        if (!isValidKiyoriWeatherTemperature(tempC)) {
            throw KiyoriWeatherResponseException("Out-of-range wttr.in temperature")
        }
        val wwoCode = currentCondition.get("weatherCode")?.asString?.toIntOrNull() ?: 116
        val visual = mapWwoWeatherCode(wwoCode)
        val feelsLike = currentCondition.get("FeelsLikeC")?.asString?.toDoubleOrNull()
            ?.takeIf(::isValidKiyoriWeatherTemperature)
        val humidity = currentCondition.get("humidity")?.asString?.toIntOrNull()?.takeIf { it in 0..100 }
        val wind = currentCondition.get("windspeedKmph")?.asString?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        val daily = mutableListOf<KiyoriWeatherDailyItem>()
        root.getAsJsonArray("weather")?.take(5)?.forEach { elem ->
            val day = elem.asJsonObject
            val date = day.get("date")?.asString.orEmpty()
            val maxT = day.get("maxtempC")?.asString?.toDoubleOrNull()
            val minT = day.get("mintempC")?.asString?.toDoubleOrNull()
            val midCode = day.getAsJsonArray("hourly")?.getOrNull(4)?.asJsonObject
                ?.get("weatherCode")?.asString?.toIntOrNull() ?: wwoCode
            if (date.isNotBlank() && maxT != null && minT != null) {
                daily.add(KiyoriWeatherDailyItem(date, mapWwoWeatherCode(midCode), maxT, minT))
            }
        }
        val today = daily.firstOrNull()
        KiyoriCurrentWeather(
            temperatureCelsius = tempC,
            visual = visual,
            details = KiyoriWeatherDetails(
                feelsLikeCelsius = feelsLike,
                humidityPercent = humidity,
                windSpeedKmh = wind,
                todayHighCelsius = today?.tempMaxCelsius,
                todayLowCelsius = today?.tempMinCelsius,
                daily = daily,
                sourceName = "wttr.in",
            ),
        )
    } catch (error: KiyoriWeatherResponseException) {
        throw error
    } catch (error: RuntimeException) {
        throw KiyoriWeatherResponseException("Invalid wttr.in response", error)
    }

private fun JsonArray.getOrNull(index: Int) = if (index in 0 until size()) get(index) else null

internal fun mapWwoWeatherCode(wwoCode: Int): KiyoriWeatherVisual =
    when (wwoCode) {
        113 -> KiyoriWeatherVisual.CLEAR
        116 -> KiyoriWeatherVisual.PARTLY_CLOUDY
        119, 122 -> KiyoriWeatherVisual.OVERCAST
        143, 248, 260 -> KiyoriWeatherVisual.FOG
        176, 263, 266, 281, 284, 293, 296 -> KiyoriWeatherVisual.DRIZZLE
        299, 302, 305, 308, 311, 314, 353, 356, 359 -> KiyoriWeatherVisual.RAIN
        179, 182, 185, 227, 230, 317, 320, 323, 326, 329, 332, 335, 338, 350, 362, 365, 368, 371, 374, 377 -> KiyoriWeatherVisual.SNOW
        200, 386, 389, 392, 395 -> KiyoriWeatherVisual.THUNDERSTORM
        else -> KiyoriWeatherVisual.PARTLY_CLOUDY
    }

internal fun parseBigDataCloudCity(json: String): String? =
    runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        val locality = root.get("city")?.asString?.takeIf { it.isNotBlank() }
            ?: root.get("locality")?.asString?.takeIf { it.isNotBlank() }
        val principal = root.get("principalSubdivision")?.asString?.takeIf { it.isNotBlank() }
        resolveKiyoriWeatherCityName(locality, null, principal)
    }.getOrNull()

internal fun parseGeoJsIpLocation(json: String): KiyoriIpLocationResult? =
    runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        val lat = root.get("latitude")?.asString?.toDoubleOrNull() ?: return null
        val lon = root.get("longitude")?.asString?.toDoubleOrNull() ?: return null
        val coords = KiyoriWeatherCoordinates(lat, lon)
        if (!isValidKiyoriWeatherCoordinates(coords)) return null
        val city = resolveKiyoriWeatherCityName(
            root.get("city")?.asString,
            null,
            root.get("region")?.asString,
        )
        KiyoriIpLocationResult(coords, city, "IP 粗定位 (GeoJS)")
    }.getOrNull()

internal fun parseIpWhoIsLocation(json: String): KiyoriIpLocationResult? =
    runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        if (root.get("success")?.asBoolean == false) return null
        val lat = root.get("latitude")?.asDouble ?: return null
        val lon = root.get("longitude")?.asDouble ?: return null
        val coords = KiyoriWeatherCoordinates(lat, lon)
        if (!isValidKiyoriWeatherCoordinates(coords)) return null
        val city = resolveKiyoriWeatherCityName(
            root.get("city")?.asString,
            null,
            root.get("region")?.asString,
        )
        KiyoriIpLocationResult(coords, city, "IP 粗定位 (ipwho.is)")
    }.getOrNull()

internal fun parseOpenMeteoGeocodingResults(json: String): List<KiyoriWeatherCityPreset> =
    runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        val results = root.getAsJsonArray("results") ?: return emptyList()
        results.mapNotNull { elem ->
            val obj = elem.asJsonObject
            val name = obj.get("name")?.asString?.trim().orEmpty()
            val lat = obj.get("latitude")?.asDouble ?: return@mapNotNull null
            val lon = obj.get("longitude")?.asDouble ?: return@mapNotNull null
            val coords = KiyoriWeatherCoordinates(lat, lon)
            if (name.isBlank() || !isValidKiyoriWeatherCoordinates(coords)) return@mapNotNull null
            KiyoriWeatherCityPreset(
                name = name,
                admin = obj.get("admin1")?.asString?.trim().orEmpty(),
                country = obj.get("country")?.asString?.trim().orEmpty(),
                latitude = lat,
                longitude = lon,
            )
        }
    }.getOrDefault(emptyList())

internal fun mapKiyoriWeatherCode(weatherCode: Int): KiyoriWeatherVisual =
    when (weatherCode) {
        0 -> KiyoriWeatherVisual.CLEAR
        1, 2 -> KiyoriWeatherVisual.PARTLY_CLOUDY
        3 -> KiyoriWeatherVisual.OVERCAST
        45, 48 -> KiyoriWeatherVisual.FOG
        51, 53, 55, 56, 57 -> KiyoriWeatherVisual.DRIZZLE
        61, 63, 65, 66, 67, 80, 81, 82 -> KiyoriWeatherVisual.RAIN
        71, 73, 75, 77, 85, 86 -> KiyoriWeatherVisual.SNOW
        95, 96, 99 -> KiyoriWeatherVisual.THUNDERSTORM
        else -> throw KiyoriWeatherResponseException(
            "Unsupported Open-Meteo weather code: $weatherCode",
        )
    }

internal fun kiyoriWeatherVisualLabel(visual: KiyoriWeatherVisual): String =
    when (visual) {
        KiyoriWeatherVisual.CLEAR -> "晴朗"
        KiyoriWeatherVisual.PARTLY_CLOUDY -> "多云"
        KiyoriWeatherVisual.OVERCAST -> "阴天"
        KiyoriWeatherVisual.FOG -> "雾"
        KiyoriWeatherVisual.DRIZZLE -> "毛毛雨"
        KiyoriWeatherVisual.RAIN -> "降雨"
        KiyoriWeatherVisual.SNOW -> "降雪"
        KiyoriWeatherVisual.THUNDERSTORM -> "雷暴"
    }

internal fun formatKiyoriTemperature(celsius: Double, useFahrenheit: Boolean, withUnit: Boolean = true): String {
    val value = if (useFahrenheit) celsius * 9.0 / 5.0 + 32.0 else celsius
    val rounded = value.roundToInt()
    return if (withUnit) {
        if (useFahrenheit) "${rounded}°F" else "${rounded}°C"
    } else {
        "${rounded}°"
    }
}

internal fun distanceKmBetween(a: KiyoriWeatherCoordinates, b: KiyoriWeatherCoordinates): Double {
    val r = 6371.0
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val sinLat = sin(dLat / 2.0)
    val sinLon = sin(dLon / 2.0)
    val h = sinLat * sinLat + cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sinLon * sinLon
    return 2.0 * r * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
}

internal fun findNearestOfflineCity(
    coordinates: KiyoriWeatherCoordinates,
    maxDistanceKm: Double = 60.0,
): KiyoriWeatherCityPreset? =
    KIYORI_OFFLINE_CITIES
        .map { city -> city to distanceKmBetween(coordinates, KiyoriWeatherCoordinates(city.latitude, city.longitude)) }
        .filter { it.second <= maxDistanceKm }
        .minByOrNull { it.second }
        ?.first

internal fun searchOfflineCities(query: String): List<KiyoriWeatherCityPreset> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return KIYORI_OFFLINE_CITIES.take(12)
    return KIYORI_OFFLINE_CITIES.filter { city ->
        city.name.lowercase().contains(q) ||
            city.admin.lowercase().contains(q) ||
            city.country.lowercase().contains(q)
    }
}

internal val KIYORI_OFFLINE_CITIES: List<KiyoriWeatherCityPreset> = listOf(
    KiyoriWeatherCityPreset("北京市", "北京", "中国", 39.9042, 116.4074),
    KiyoriWeatherCityPreset("上海市", "上海", "中国", 31.2304, 121.4737),
    KiyoriWeatherCityPreset("广州市", "广东", "中国", 23.1291, 113.2644),
    KiyoriWeatherCityPreset("深圳市", "广东", "中国", 22.5431, 114.0579),
    KiyoriWeatherCityPreset("杭州市", "浙江", "中国", 30.2741, 120.1551),
    KiyoriWeatherCityPreset("成都市", "四川", "中国", 30.5728, 104.0668),
    KiyoriWeatherCityPreset("武汉市", "湖北", "中国", 30.5928, 114.3055),
    KiyoriWeatherCityPreset("南京市", "江苏", "中国", 32.0603, 118.7969),
    KiyoriWeatherCityPreset("西安市", "陕西", "中国", 34.3416, 108.9398),
    KiyoriWeatherCityPreset("重庆市", "重庆", "中国", 29.5630, 106.5516),
    KiyoriWeatherCityPreset("苏州市", "江苏", "中国", 31.2990, 120.5853),
    KiyoriWeatherCityPreset("天津市", "天津", "中国", 39.0842, 117.2009),
    KiyoriWeatherCityPreset("长沙市", "湖南", "中国", 28.2282, 112.9388),
    KiyoriWeatherCityPreset("郑州市", "河南", "中国", 34.7466, 113.6253),
    KiyoriWeatherCityPreset("青岛市", "山东", "中国", 36.0671, 120.3826),
    KiyoriWeatherCityPreset("济南市", "山东", "中国", 36.6512, 117.1201),
    KiyoriWeatherCityPreset("合肥市", "安徽", "中国", 31.8206, 117.2272),
    KiyoriWeatherCityPreset("福州市", "福建", "中国", 26.0745, 119.2965),
    KiyoriWeatherCityPreset("厦门市", "福建", "中国", 24.4798, 118.0894),
    KiyoriWeatherCityPreset("昆明市", "云南", "中国", 25.0389, 102.7183),
    KiyoriWeatherCityPreset("沈阳市", "辽宁", "中国", 41.8057, 123.4315),
    KiyoriWeatherCityPreset("大连市", "辽宁", "中国", 38.9140, 121.6147),
    KiyoriWeatherCityPreset("哈尔滨市", "黑龙江", "中国", 45.8038, 126.5350),
    KiyoriWeatherCityPreset("长春市", "吉林", "中国", 43.8171, 125.3235),
    KiyoriWeatherCityPreset("宁波市", "浙江", "中国", 29.8683, 121.5440),
    KiyoriWeatherCityPreset("无锡市", "江苏", "中国", 31.4912, 120.3119),
    KiyoriWeatherCityPreset("佛山市", "广东", "中国", 23.0215, 113.1214),
    KiyoriWeatherCityPreset("东莞市", "广东", "中国", 23.0207, 113.7518),
    KiyoriWeatherCityPreset("珠海市", "广东", "中国", 22.2710, 113.5767),
    KiyoriWeatherCityPreset("南宁市", "广西", "中国", 22.8170, 108.3665),
    KiyoriWeatherCityPreset("贵阳市", "贵州", "中国", 26.6470, 106.6302),
    KiyoriWeatherCityPreset("南昌市", "江西", "中国", 28.6820, 115.8579),
    KiyoriWeatherCityPreset("太原市", "山西", "中国", 37.8706, 112.5489),
    KiyoriWeatherCityPreset("石家庄市", "河北", "中国", 38.0428, 114.5149),
    KiyoriWeatherCityPreset("兰州市", "甘肃", "中国", 36.0611, 103.8343),
    KiyoriWeatherCityPreset("乌鲁木齐市", "新疆", "中国", 43.8256, 87.6168),
    KiyoriWeatherCityPreset("海口市", "海南", "中国", 20.0440, 110.1999),
    KiyoriWeatherCityPreset("三亚市", "海南", "中国", 18.2528, 109.5119),
    KiyoriWeatherCityPreset("拉萨市", "西藏", "中国", 29.6500, 91.1000),
    KiyoriWeatherCityPreset("香港", "香港", "中国", 22.3193, 114.1694),
    KiyoriWeatherCityPreset("澳门", "澳门", "中国", 22.1987, 113.5439),
    KiyoriWeatherCityPreset("台北市", "台湾", "中国", 25.0330, 121.5654),
    KiyoriWeatherCityPreset("东京", "东京都", "日本", 35.6762, 139.6503),
    KiyoriWeatherCityPreset("新加坡", "", "新加坡", 1.3521, 103.8198),
    KiyoriWeatherCityPreset("伦敦", "英格兰", "英国", 51.5072, -0.1276),
    KiyoriWeatherCityPreset("纽约", "纽约州", "美国", 40.7128, -74.0060),
)

internal fun KiyoriWeatherState.beginRefresh(): KiyoriWeatherState =
    when (this) {
        is KiyoriWeatherState.Available -> copy(isRefreshing = true)
        else -> KiyoriWeatherState.Loading
    }

internal fun KiyoriWeatherState.finishRefreshFailure(
    reason: KiyoriWeatherFailure,
): KiyoriWeatherState =
    when (this) {
        is KiyoriWeatherState.Available -> copy(isRefreshing = false)
        else -> KiyoriWeatherState.Unavailable(reason)
    }

internal fun KiyoriWeatherSnapshot.toAvailableState(
    isRefreshing: Boolean,
    isStale: Boolean = false,
): KiyoriWeatherState.Available =
    KiyoriWeatherState.Available(
        city = city,
        temperatureCelsius = temperatureCelsius,
        visual = visual,
        observedAtEpochMillis = observedAtEpochMillis,
        isRefreshing = isRefreshing,
        details = details,
        isManualLocation = isManualLocation,
        isStale = isStale,
    )

internal fun encodeKiyoriWeatherSnapshot(snapshot: KiyoriWeatherSnapshot): String {
    require(snapshot.city.isNotBlank()) { "Weather snapshot city cannot be blank." }
    require(isValidKiyoriWeatherTemperature(snapshot.temperatureCelsius)) {
        "Weather snapshot temperature is invalid."
    }
    require(snapshot.observedAtEpochMillis > 0L) {
        "Weather snapshot observation time must be positive."
    }
    return JsonObject()
        .apply {
            addProperty("schemaVersion", KIYORI_WEATHER_SNAPSHOT_SCHEMA_VERSION)
            addProperty("city", snapshot.city.trim())
            addProperty("temperatureCelsius", snapshot.temperatureCelsius)
            addProperty("visual", snapshot.visual.name)
            addProperty("observedAtEpochMillis", snapshot.observedAtEpochMillis)
            snapshot.latitude?.let { addProperty("latitude", it) }
            snapshot.longitude?.let { addProperty("longitude", it) }
            addProperty("isManualLocation", snapshot.isManualLocation)
            snapshot.details?.let { details ->
                add("details", JsonObject().apply {
                    details.feelsLikeCelsius?.let { addProperty("feelsLikeCelsius", it) }
                    details.humidityPercent?.let { addProperty("humidityPercent", it) }
                    details.windSpeedKmh?.let { addProperty("windSpeedKmh", it) }
                    details.todayHighCelsius?.let { addProperty("todayHighCelsius", it) }
                    details.todayLowCelsius?.let { addProperty("todayLowCelsius", it) }
                    addProperty("sourceName", details.sourceName)
                    addProperty("locationSource", details.locationSource)
                    if (details.daily.isNotEmpty()) {
                        add("daily", JsonArray().apply {
                            details.daily.forEach { d ->
                                add(JsonObject().apply {
                                    addProperty("date", d.date)
                                    addProperty("visual", d.visual.name)
                                    addProperty("max", d.tempMaxCelsius)
                                    addProperty("min", d.tempMinCelsius)
                                })
                            }
                        })
                    }
                })
            }
        }
        .toString()
}

internal fun decodeKiyoriWeatherSnapshot(
    json: String,
    nowEpochMillis: Long,
    maxAgeMillis: Long = KIYORI_WEATHER_SNAPSHOT_MAX_AGE_MILLIS,
): KiyoriWeatherSnapshot? {
    if (json.isBlank() || nowEpochMillis <= 0L || maxAgeMillis <= 0L) {
        return null
    }
    val snapshot = decodeKiyoriWeatherSnapshotRaw(json, nowEpochMillis) ?: return null
    if (nowEpochMillis - snapshot.observedAtEpochMillis > maxAgeMillis) {
        return null
    }
    return snapshot
}

/** 允许读取超过 6 小时的旧缓存，在网络波动期间用于降级展示而不闪白。 */
internal fun decodeKiyoriWeatherSnapshotAllowStale(
    json: String,
    nowEpochMillis: Long,
): KiyoriWeatherSnapshot? {
    if (json.isBlank() || nowEpochMillis <= 0L) return null
    return decodeKiyoriWeatherSnapshotRaw(json, nowEpochMillis)
}

private fun decodeKiyoriWeatherSnapshotRaw(
    json: String,
    nowEpochMillis: Long,
): KiyoriWeatherSnapshot? =
    try {
        val root = JsonParser.parseString(json).asJsonObject
        if (root.get("schemaVersion")?.asInt != KIYORI_WEATHER_SNAPSHOT_SCHEMA_VERSION) {
            return null
        }
        val city = root.get("city")?.asString?.trim().orEmpty()
        val temperatureCelsius = root.get("temperatureCelsius")?.asDouble ?: return null
        val visualName = root.get("visual")?.asString ?: return null
        val visual =
            try {
                KiyoriWeatherVisual.valueOf(visualName)
            } catch (_: IllegalArgumentException) {
                return null
            }
        val observedAtEpochMillis =
            root.get("observedAtEpochMillis")?.asLong ?: return null
        if (
            city.isBlank() ||
                !isValidKiyoriWeatherTemperature(temperatureCelsius) ||
                observedAtEpochMillis <= 0L ||
                observedAtEpochMillis > nowEpochMillis
        ) {
            return null
        }
        val detailsObj = root.getAsJsonObject("details")
        val details = detailsObj?.let { obj ->
            val daily = obj.getAsJsonArray("daily")?.mapNotNull { elem ->
                val d = elem.asJsonObject
                val date = d.get("date")?.asString.orEmpty()
                val v = runCatching { KiyoriWeatherVisual.valueOf(d.get("visual")?.asString.orEmpty()) }.getOrNull()
                val maxT = d.get("max")?.asDouble
                val minT = d.get("min")?.asDouble
                if (date.isNotBlank() && v != null && maxT != null && minT != null) {
                    KiyoriWeatherDailyItem(date, v, maxT, minT)
                } else null
            }.orEmpty()
            KiyoriWeatherDetails(
                feelsLikeCelsius = obj.get("feelsLikeCelsius")?.takeIf { !it.isJsonNull }?.asDouble,
                humidityPercent = obj.get("humidityPercent")?.takeIf { !it.isJsonNull }?.asInt,
                windSpeedKmh = obj.get("windSpeedKmh")?.takeIf { !it.isJsonNull }?.asDouble,
                todayHighCelsius = obj.get("todayHighCelsius")?.takeIf { !it.isJsonNull }?.asDouble,
                todayLowCelsius = obj.get("todayLowCelsius")?.takeIf { !it.isJsonNull }?.asDouble,
                daily = daily,
                sourceName = obj.get("sourceName")?.asString.orEmpty().ifBlank { "Open-Meteo" },
                locationSource = obj.get("locationSource")?.asString.orEmpty(),
            )
        }
        KiyoriWeatherSnapshot(
            city = city,
            temperatureCelsius = temperatureCelsius,
            visual = visual,
            observedAtEpochMillis = observedAtEpochMillis,
            latitude = root.get("latitude")?.takeIf { !it.isJsonNull }?.asDouble,
            longitude = root.get("longitude")?.takeIf { !it.isJsonNull }?.asDouble,
            details = details,
            isManualLocation = root.get("isManualLocation")?.takeIf { !it.isJsonNull }?.asBoolean == true,
        )
    } catch (_: RuntimeException) {
        null
    }

internal fun encodeKiyoriWeatherConfig(config: KiyoriWeatherConfig): String =
    JsonObject().apply {
        addProperty("mode", config.mode.name)
        addProperty("useFahrenheit", config.useFahrenheit)
        config.manualCity?.let { add("manualCity", encodeCityPreset(it)) }
        add("savedCities", JsonArray().apply { config.savedCities.forEach { add(encodeCityPreset(it)) } })
    }.toString()

internal fun decodeKiyoriWeatherConfig(json: String?): KiyoriWeatherConfig {
    if (json.isNullOrBlank()) return KiyoriWeatherConfig()
    return runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        val mode = runCatching { KiyoriWeatherLocationMode.valueOf(root.get("mode")?.asString.orEmpty()) }
            .getOrDefault(KiyoriWeatherLocationMode.AUTO)
        val useFahrenheit = root.get("useFahrenheit")?.asBoolean == true
        val manualCity = root.getAsJsonObject("manualCity")?.let(::decodeCityPreset)
        val savedCities = root.getAsJsonArray("savedCities")?.mapNotNull { decodeCityPreset(it.asJsonObject) }.orEmpty()
        KiyoriWeatherConfig(
            mode = if (mode == KiyoriWeatherLocationMode.MANUAL && manualCity != null) KiyoriWeatherLocationMode.MANUAL else KiyoriWeatherLocationMode.AUTO,
            manualCity = manualCity,
            savedCities = savedCities,
            useFahrenheit = useFahrenheit,
        )
    }.getOrDefault(KiyoriWeatherConfig())
}

private fun encodeCityPreset(city: KiyoriWeatherCityPreset): JsonObject =
    JsonObject().apply {
        addProperty("name", city.name)
        addProperty("admin", city.admin)
        addProperty("country", city.country)
        addProperty("latitude", city.latitude)
        addProperty("longitude", city.longitude)
    }

private fun decodeCityPreset(obj: JsonObject): KiyoriWeatherCityPreset? {
    val name = obj.get("name")?.asString?.trim().orEmpty()
    val lat = obj.get("latitude")?.asDouble ?: return null
    val lon = obj.get("longitude")?.asDouble ?: return null
    if (name.isBlank() || !isValidKiyoriWeatherCoordinates(KiyoriWeatherCoordinates(lat, lon))) return null
    return KiyoriWeatherCityPreset(
        name = name,
        admin = obj.get("admin")?.asString?.trim().orEmpty(),
        country = obj.get("country")?.asString?.trim().orEmpty(),
        latitude = lat,
        longitude = lon,
    )
}

internal fun selectRecentKiyoriWeatherLocation(
    candidates: List<KiyoriWeatherLocationCandidate>,
    nowEpochMillis: Long,
    maxAgeMillis: Long = KIYORI_WEATHER_LAST_KNOWN_MAX_AGE_MILLIS,
): KiyoriWeatherLocationCandidate? {
    if (nowEpochMillis <= 0L || maxAgeMillis <= 0L) {
        return null
    }
    return candidates
        .asSequence()
        .filter { candidate ->
            candidate.provider.isNotBlank() &&
                isValidKiyoriWeatherCoordinates(candidate.coordinates) &&
                candidate.observedAtEpochMillis > 0L &&
                candidate.observedAtEpochMillis <= nowEpochMillis &&
                nowEpochMillis - candidate.observedAtEpochMillis <= maxAgeMillis
        }
        .maxByOrNull(KiyoriWeatherLocationCandidate::observedAtEpochMillis)
}

internal fun isValidKiyoriWeatherCoordinates(
    coordinates: KiyoriWeatherCoordinates,
): Boolean =
    coordinates.latitude.isFinite() &&
        coordinates.longitude.isFinite() &&
        coordinates.latitude in -90.0..90.0 &&
        coordinates.longitude in -180.0..180.0

private fun isValidKiyoriWeatherTemperature(temperatureCelsius: Double): Boolean =
    temperatureCelsius.isFinite() &&
        temperatureCelsius in
            KIYORI_WEATHER_MIN_TEMPERATURE_CELSIUS..KIYORI_WEATHER_MAX_TEMPERATURE_CELSIUS

/**
 * 直辖市或部分系统 Geocoder 实现可能仅填写 subAdminArea / adminArea 而留空 locality；
 * 按行政区划粒度从细到粗选择首个有效名称。
 */
internal fun resolveKiyoriWeatherCityName(
    locality: String?,
    subAdminArea: String?,
    adminArea: String?,
): String? =
    listOf(locality, subAdminArea, adminArea)
        .asSequence()
        .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        .firstOrNull()

/**
 * 识别只读天气 GET 请求中可安全重试一次的瞬态传输/TLS 握手关闭故障（如代理热切换、移动网
 * 瞬断或对端提前关闭连接引发的 SSLHandshakeException(EOFException)）。
 * 证书校验或主机名校验失败属于真实安全故障，必须拒绝重试。
 */
internal fun isTransientWeatherNetworkFailure(error: Throwable): Boolean {
    val chain =
        generateSequence(error) { it.cause }
            .take(12)
            .toList()
    if (
        chain.any { cause ->
            cause is CertificateException ||
                cause is CertPathValidatorException ||
                cause is SSLPeerUnverifiedException
        }
    ) {
        return false
    }
    return chain.any { cause ->
        when (cause) {
            is EOFException,
            is SocketException,
            is SocketTimeoutException,
            is InterruptedIOException,
            -> true

            is SSLHandshakeException,
            is SSLException,
            -> {
                val message = cause.message.orEmpty()
                message.contains("connection closed", ignoreCase = true) ||
                    message.contains("connection reset", ignoreCase = true) ||
                    message.contains("broken pipe", ignoreCase = true) ||
                    message.contains("unexpected eof", ignoreCase = true)
            }

            else -> false
        }
    }
}
