package com.kiyori.feature.toolbox.weather.data.provider

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.domain.AirPollutant
import com.kiyori.feature.toolbox.weather.domain.AirQualityInfo
import com.kiyori.feature.toolbox.weather.domain.AstroInfo
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.WeatherAttribution
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherCoordinates
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.isValidWeatherTemperature
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 免费主源：Open-Meteo 全家桶（Forecast + CAMS Air Quality + Geocoding）。
 * - 零配置、免 API Key、非商业免费（需保留 CC BY 4.0 归属）；
 * - 并行拉取实况/逐小时/多日预报与空气质量，AQI 缺失值严格保持 null 不伪造为 0。
 */
internal class OpenMeteoProvider(
    private val httpClient: OkHttpClient = WeatherHttpClient.client,
    private val forecastBaseUrl: String = FORECAST_URL,
    private val airQualityBaseUrl: String = AIR_QUALITY_URL,
    private val geocodingBaseUrl: String = GEOCODING_URL,
) : WeatherProvider {

    override val id: String = PROVIDER_ID
    override val displayName: String = "Open-Meteo"
    override val providerUrl: String = "https://open-meteo.com/"
    override val licenseNotice: String = "Weather data by Open-Meteo.com & CAMS (CC BY 4.0)"
    override val capabilities: Set<WeatherCapability> = setOf(
        WeatherCapability.CURRENT,
        WeatherCapability.HOURLY,
        WeatherCapability.DAILY,
        WeatherCapability.AIR_QUALITY,
        WeatherCapability.GEOCODING,
    )

    override suspend fun fetchBundle(
        location: WeatherLocation,
        locationSourceLabel: String,
        hourlyHours: Int,
        dailyDays: Int,
    ): WeatherBundle = coroutineScope {
        val clampedDays = dailyDays.coerceIn(1, 16)
        val clampedHours = hourlyHours.coerceIn(1, 168)

        val forecastDeferred = async {
            fetchForecastJson(location.latitude, location.longitude, clampedDays)
        }
        val aqiDeferred = async {
            runCatching { fetchAirQualityJson(location.latitude, location.longitude) }
        }

        val forecastJson = forecastDeferred.await()
        val parsedForecast = parseForecast(
            json = forecastJson,
            baseLocation = location,
            maxHours = clampedHours,
        )

        val aqiResult = aqiDeferred.await()
        val airQuality = aqiResult.getOrNull()?.let { parseAirQuality(it) }
        val sectionSources = linkedMapOf("forecast" to "Open-Meteo")
        val sectionWarnings = linkedMapOf<String, String>()
        if (airQuality != null) {
            sectionSources["airQuality"] = "Open-Meteo CAMS"
        } else if (aqiResult.isFailure) {
            sectionWarnings["airQuality"] = "空气质量暂不可用"
        }

        WeatherBundle(
            location = parsedForecast.location,
            current = parsedForecast.current,
            minutely = null,
            hourly = parsedForecast.hourly,
            daily = parsedForecast.daily,
            airQuality = airQuality,
            alerts = emptyList(),
            lifeIndices = emptyList(),
            attribution = WeatherAttribution(
                primaryProviderId = id,
                primaryProviderName = displayName,
                providerUrl = providerUrl,
                licenseNotice = licenseNotice,
                locationSource = locationSourceLabel,
                sectionSources = sectionSources,
                sectionWarnings = sectionWarnings,
            ),
            fetchedAtEpochMillis = System.currentTimeMillis(),
        )
    }

    suspend fun fetchAirQualityOnly(location: WeatherLocation): AirQualityInfo? {
        val json = fetchAirQualityJson(location.latitude, location.longitude)
        return parseAirQuality(json)
    }

    override suspend fun searchCities(
        query: String,
        adminFilter: String?,
        limit: Int,
    ): List<WeatherLocation> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val url = geocodingBaseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("name", trimmed)
            .addQueryParameter("count", limit.coerceIn(1, 20).toString())
            .addQueryParameter("language", Locale.getDefault().language.ifBlank { "zh" })
            .addQueryParameter("format", "json")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Connection", "close")
            .get()
            .build()
        val resp = WeatherHttpClient.executeGet(req, httpClient)
        if (!resp.isSuccessful || resp.body.isBlank()) return emptyList()
        val all = parseGeocodingResults(resp.body)
        val filter = adminFilter?.trim().orEmpty()
        return if (filter.isEmpty()) {
            all
        } else {
            all.filter {
                it.admin.contains(filter, ignoreCase = true) ||
                    it.country.contains(filter, ignoreCase = true)
            }.ifEmpty { all }
        }
    }

    private suspend fun fetchForecastJson(
        latitude: Double,
        longitude: Double,
        days: Int,
    ): String {
        val url = forecastBaseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("latitude", String.format(Locale.US, "%.4f", latitude))
            .addQueryParameter("longitude", String.format(Locale.US, "%.4f", longitude))
            .addQueryParameter(
                "current",
                "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m",
            )
            .addQueryParameter(
                "hourly",
                "temperature_2m,relative_humidity_2m,dew_point_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,surface_pressure,visibility,wind_speed_10m,wind_direction_10m,uv_index,is_day",
            )
            .addQueryParameter(
                "daily",
                "weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_sum,precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant",
            )
            .addQueryParameter("forecast_days", days.toString())
            .addQueryParameter("timezone", "auto")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Connection", "close")
            .get()
            .build()
        val response = WeatherHttpClient.executeGet(request, httpClient)
        if (!response.isSuccessful) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.NETWORK_UNAVAILABLE,
                message = "Open-Meteo HTTP ${response.code}",
                httpStatus = response.code,
            )
        }
        if (response.body.isBlank()) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.INVALID_RESPONSE,
                message = "Open-Meteo 返回空响应",
            )
        }
        return response.body
    }

    private suspend fun fetchAirQualityJson(
        latitude: Double,
        longitude: Double,
    ): String {
        val url = airQualityBaseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("latitude", String.format(Locale.US, "%.4f", latitude))
            .addQueryParameter("longitude", String.format(Locale.US, "%.4f", longitude))
            .addQueryParameter(
                "current",
                "us_aqi,european_aqi,pm2_5,pm10,carbon_monoxide,nitrogen_dioxide,sulphur_dioxide,ozone",
            )
            .addQueryParameter("timezone", "auto")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Connection", "close")
            .get()
            .build()
        val response = WeatherHttpClient.executeGet(request, httpClient)
        if (!response.isSuccessful || response.body.isBlank()) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.NETWORK_UNAVAILABLE,
                message = "Open-Meteo AQI HTTP ${response.code}",
                httpStatus = response.code,
            )
        }
        return response.body
    }

    internal data class ParsedOpenMeteoForecast(
        val location: WeatherLocation,
        val current: CurrentWeather,
        val hourly: List<HourlyForecastItem>,
        val daily: List<DailyForecastItem>,
    )

    companion object {
        const val PROVIDER_ID = "open_meteo"
        private const val FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
        private const val AIR_QUALITY_URL = "https://air-quality-api.open-meteo.com/v1/air-quality"
        private const val GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"

        internal fun parseForecast(
            json: String,
            baseLocation: WeatherLocation,
            maxHours: Int = 48,
        ): ParsedOpenMeteoForecast = try {
            val root = JsonParser.parseString(json).asJsonObject
            val currentUnits = root.getAsJsonObject("current_units")
            val tempUnit = currentUnits?.get("temperature_2m")?.asString
            if (tempUnit != null && tempUnit != "\u00B0C") {
                throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "Open-Meteo 返回了非摄氏温度单位：$tempUnit",
                )
            }
            val currentObj = root.getAsJsonObject("current")
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "Open-Meteo 响应缺少 current 字段",
                )
            val tempC = currentObj.doubleOrNull("temperature_2m")
                ?.takeIf(::isValidWeatherTemperature)
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "Open-Meteo 温度值无效",
                )
            val weatherCode = currentObj.intOrNull("weather_code")
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "Open-Meteo 缺少 weather_code",
                )
            val condition = WeatherCondition.fromWmoCode(weatherCode)
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "不支持的 Open-Meteo WMO 代码：$weatherCode",
                )
            val currentTimeIso = currentObj.stringOrNull("time")
            val isDay = currentObj.intOrNull("is_day")?.let { it == 1 } ?: true
            val windSpeed = currentObj.doubleOrNull("wind_speed_10m")?.takeIf { it >= 0.0 }
            val tz = root.stringOrNull("timezone").orEmpty()

            val hourlyAll = parseHourly(root.getAsJsonObject("hourly"), currentTimeIso, maxHours)
            val matchedCurrentHour = hourlyAll.firstOrNull()
            val dailyList = parseDaily(root.getAsJsonObject("daily"))

            val current = CurrentWeather(
                temperatureC = tempC,
                feelsLikeC = currentObj.doubleOrNull("apparent_temperature")?.takeIf(::isValidWeatherTemperature),
                condition = condition,
                conditionText = condition.defaultLabelZh,
                isDay = isDay,
                humidityPercent = currentObj.intOrNull("relative_humidity_2m")?.takeIf { it in 0..100 },
                windSpeedKmh = windSpeed,
                windGustKmh = currentObj.doubleOrNull("wind_gusts_10m")?.takeIf { it >= 0.0 },
                windDirectionDegrees = currentObj.intOrNull("wind_direction_10m")?.takeIf { it in 0..360 },
                windScale = windSpeed?.let { WeatherUnits.kmhToBeaufort(it) },
                pressureHpa = currentObj.doubleOrNull("surface_pressure")?.takeIf { it in 800.0..1100.0 },
                visibilityKm = matchedCurrentHour?.let { null } ?: extractCurrentVisibilityKm(root.getAsJsonObject("hourly"), currentTimeIso),
                cloudCoverPercent = currentObj.intOrNull("cloud_cover")?.takeIf { it in 0..100 },
                dewPointC = extractCurrentDewPointC(root.getAsJsonObject("hourly"), currentTimeIso),
                uvIndex = matchedCurrentHour?.uvIndex,
                precipitationMm = currentObj.doubleOrNull("precipitation")?.takeIf { it >= 0.0 },
                observedTimeIso = currentTimeIso,
            )

            ParsedOpenMeteoForecast(
                location = baseLocation.copy(timezone = tz.ifBlank { baseLocation.timezone }),
                current = current,
                hourly = hourlyAll,
                daily = dailyList,
            )
        } catch (error: WeatherProviderException) {
            throw error
        } catch (error: RuntimeException) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.INVALID_RESPONSE,
                message = "解析 Open-Meteo 响应失败：${error.message.orEmpty()}",
                cause = error,
            )
        }

        private fun findCurrentHourIndex(times: JsonArray, currentTimeIso: String?): Int {
            if (currentTimeIso.isNullOrBlank()) return 0
            val hourPrefix = currentTimeIso.take(13) // yyyy-MM-ddTHH
            for (i in 0 until times.size()) {
                val t = times[i]?.asString.orEmpty()
                if (t.startsWith(hourPrefix) || t >= hourPrefix) {
                    return i
                }
            }
            return 0
        }

        private fun extractCurrentVisibilityKm(hourlyObj: JsonObject?, currentTimeIso: String?): Double? {
            if (hourlyObj == null) return null
            val times = hourlyObj.getAsJsonArray("time") ?: return null
            val vis = hourlyObj.getAsJsonArray("visibility") ?: return null
            val idx = findCurrentHourIndex(times, currentTimeIso)
            val meters = vis.doubleAtOrNull(idx) ?: return null
            return if (meters >= 0.0) meters / 1000.0 else null
        }

        private fun extractCurrentDewPointC(hourlyObj: JsonObject?, currentTimeIso: String?): Double? {
            if (hourlyObj == null) return null
            val times = hourlyObj.getAsJsonArray("time") ?: return null
            val dews = hourlyObj.getAsJsonArray("dew_point_2m") ?: return null
            val idx = findCurrentHourIndex(times, currentTimeIso)
            return dews.doubleAtOrNull(idx)?.takeIf(::isValidWeatherTemperature)
        }

        private fun parseHourly(
            hourlyObj: JsonObject?,
            currentTimeIso: String?,
            maxHours: Int,
        ): List<HourlyForecastItem> {
            if (hourlyObj == null) return emptyList()
            val times = hourlyObj.getAsJsonArray("time") ?: return emptyList()
            val temps = hourlyObj.getAsJsonArray("temperature_2m") ?: return emptyList()
            val codes = hourlyObj.getAsJsonArray("weather_code") ?: return emptyList()
            val feels = hourlyObj.getAsJsonArray("apparent_temperature")
            val humidities = hourlyObj.getAsJsonArray("relative_humidity_2m")
            val precipProbs = hourlyObj.getAsJsonArray("precipitation_probability")
            val precips = hourlyObj.getAsJsonArray("precipitation")
            val winds = hourlyObj.getAsJsonArray("wind_speed_10m")
            val windDirs = hourlyObj.getAsJsonArray("wind_direction_10m")
            val uvs = hourlyObj.getAsJsonArray("uv_index")
            val pressures = hourlyObj.getAsJsonArray("surface_pressure")
            val isDays = hourlyObj.getAsJsonArray("is_day")

            val startIdx = findCurrentHourIndex(times, currentTimeIso)
            val total = minOf(times.size(), temps.size(), codes.size())
            val endIdx = (startIdx + maxHours).coerceAtMost(total)
            val result = ArrayList<HourlyForecastItem>((endIdx - startIdx).coerceAtLeast(0))
            for (i in startIdx until endIdx) {
                val timeIso = times.stringAtOrNull(i) ?: continue
                val temp = temps.doubleAtOrNull(i)?.takeIf(::isValidWeatherTemperature) ?: continue
                val code = codes.intAtOrNull(i) ?: continue
                val cond = WeatherCondition.fromWmoCode(code) ?: WeatherCondition.PARTLY_CLOUDY
                result.add(
                    HourlyForecastItem(
                        timeIso = timeIso,
                        temperatureC = temp,
                        feelsLikeC = feels?.doubleAtOrNull(i)?.takeIf(::isValidWeatherTemperature),
                        condition = cond,
                        conditionText = cond.defaultLabelZh,
                        isDay = isDays?.intAtOrNull(i)?.let { it == 1 } ?: WeatherUnits.inferIsDay(timeIso),
                        precipProbabilityPercent = precipProbs?.intAtOrNull(i)?.coerceIn(0, 100),
                        precipMm = precips?.doubleAtOrNull(i)?.takeIf { it >= 0.0 },
                        windSpeedKmh = winds?.doubleAtOrNull(i)?.takeIf { it >= 0.0 },
                        windDirectionDegrees = windDirs?.intAtOrNull(i)?.takeIf { it in 0..360 },
                        humidityPercent = humidities?.intAtOrNull(i)?.takeIf { it in 0..100 },
                        uvIndex = uvs?.doubleAtOrNull(i)?.takeIf { it >= 0.0 },
                        pressureHpa = pressures?.doubleAtOrNull(i)?.takeIf { it in 800.0..1100.0 },
                    ),
                )
            }
            return result
        }

        private fun parseDaily(dailyObj: JsonObject?): List<DailyForecastItem> {
            if (dailyObj == null) return emptyList()
            val dates = dailyObj.getAsJsonArray("time") ?: return emptyList()
            val codes = dailyObj.getAsJsonArray("weather_code") ?: return emptyList()
            val maxTemps = dailyObj.getAsJsonArray("temperature_2m_max") ?: return emptyList()
            val minTemps = dailyObj.getAsJsonArray("temperature_2m_min") ?: return emptyList()
            val sunrises = dailyObj.getAsJsonArray("sunrise")
            val sunsets = dailyObj.getAsJsonArray("sunset")
            val uvMax = dailyObj.getAsJsonArray("uv_index_max")
            val precipSums = dailyObj.getAsJsonArray("precipitation_sum")
            val precipProbs = dailyObj.getAsJsonArray("precipitation_probability_max")
            val windMax = dailyObj.getAsJsonArray("wind_speed_10m_max")
            val windDirs = dailyObj.getAsJsonArray("wind_direction_10m_dominant")

            val count = minOf(dates.size(), codes.size(), maxTemps.size(), minTemps.size())
            val result = ArrayList<DailyForecastItem>(count)
            for (i in 0 until count) {
                val date = dates.stringAtOrNull(i) ?: continue
                val maxT = maxTemps.doubleAtOrNull(i)?.takeIf(::isValidWeatherTemperature) ?: continue
                val minT = minTemps.doubleAtOrNull(i)?.takeIf(::isValidWeatherTemperature) ?: continue
                val cond = codes.intAtOrNull(i)?.let { WeatherCondition.fromWmoCode(it) }
                    ?: WeatherCondition.PARTLY_CLOUDY
                val rise = sunrises?.stringAtOrNull(i)
                val set = sunsets?.stringAtOrNull(i)
                result.add(
                    DailyForecastItem(
                        date = date,
                        dayCondition = cond,
                        dayConditionText = cond.defaultLabelZh,
                        tempMaxC = maxT,
                        tempMinC = minT,
                        precipProbabilityPercent = precipProbs?.intAtOrNull(i)?.coerceIn(0, 100),
                        precipMm = precipSums?.doubleAtOrNull(i)?.takeIf { it >= 0.0 },
                        windSpeedKmh = windMax?.doubleAtOrNull(i)?.takeIf { it >= 0.0 },
                        windDirectionDegrees = windDirs?.intAtOrNull(i)?.takeIf { it in 0..360 },
                        uvIndexMax = uvMax?.doubleAtOrNull(i)?.takeIf { it >= 0.0 },
                        astro = if (rise != null || set != null) AstroInfo(sunriseIso = rise, sunsetIso = set) else null,
                    ),
                )
            }
            return result
        }

        /** 解析 Open-Meteo CAMS 空气质量：缺失字段严格保持 null，严禁映射为 0。 */
        internal fun parseAirQuality(json: String): AirQualityInfo? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            val current = root.getAsJsonObject("current") ?: return null
            val usAqi = current.intOrNull("us_aqi")
            val euAqi = current.intOrNull("european_aqi")
            val chosenAqi = usAqi ?: euAqi ?: return null
            val standardCode = if (usAqi != null) "us-epa" else "eu-eaqi"
            val standardName = if (usAqi != null) "US AQI" else "EU AQI"
            val (category, level) = WeatherUnits.aqiCategoryFromUsAqi(chosenAqi)
            val (generalAdvice, sensitiveAdvice) = WeatherUnits.aqiAdviceFromLevel(level)

            val pollutants = buildList {
                current.doubleOrNull("pm2_5")?.takeIf { it >= 0.0 }?.let {
                    add(AirPollutant("pm2p5", "PM2.5", it, "μg/m³"))
                }
                current.doubleOrNull("pm10")?.takeIf { it >= 0.0 }?.let {
                    add(AirPollutant("pm10", "PM10", it, "μg/m³"))
                }
                current.doubleOrNull("ozone")?.takeIf { it >= 0.0 }?.let {
                    add(AirPollutant("o3", "O₃", it, "μg/m³"))
                }
                current.doubleOrNull("nitrogen_dioxide")?.takeIf { it >= 0.0 }?.let {
                    add(AirPollutant("no2", "NO₂", it, "μg/m³"))
                }
                current.doubleOrNull("sulphur_dioxide")?.takeIf { it >= 0.0 }?.let {
                    add(AirPollutant("so2", "SO₂", it, "μg/m³"))
                }
                current.doubleOrNull("carbon_monoxide")?.takeIf { it >= 0.0 }?.let {
                    // Open-Meteo CO 单位为 μg/m³，转换为 mg/m³ 方便阅读
                    add(AirPollutant("co", "CO", it / 1000.0, "mg/m³"))
                }
            }
            val primaryPollutant = pollutants
                .filter { it.code == "pm2p5" || it.code == "pm10" || it.code == "o3" || it.code == "no2" }
                .maxByOrNull { it.value }
                ?.takeIf { level >= 2 }
                ?.name

            AirQualityInfo(
                aqi = chosenAqi,
                standardCode = standardCode,
                standardName = standardName,
                category = category,
                level = level,
                primaryPollutant = primaryPollutant,
                healthEffect = generalAdvice,
                generalAdvice = generalAdvice,
                sensitiveAdvice = sensitiveAdvice,
                pollutants = pollutants,
                sourceName = "Open-Meteo CAMS",
            )
        }.getOrNull()

        internal fun parseGeocodingResults(json: String): List<WeatherLocation> = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            val results = root.getAsJsonArray("results") ?: return emptyList()
            results.mapNotNull { elem ->
                val obj = elem.asJsonObject
                val name = obj.stringOrNull("name").orEmpty()
                val lat = obj.doubleOrNull("latitude") ?: return@mapNotNull null
                val lon = obj.doubleOrNull("longitude") ?: return@mapNotNull null
                if (name.isBlank() || !WeatherCoordinates(lat, lon).isValid()) return@mapNotNull null
                WeatherLocation(
                    id = WeatherLocation.manualId(lat, lon),
                    name = name,
                    admin = obj.stringOrNull("admin1").orEmpty(),
                    country = obj.stringOrNull("country").orEmpty(),
                    latitude = lat,
                    longitude = lon,
                    timezone = obj.stringOrNull("timezone").orEmpty(),
                    isCurrentLocation = false,
                )
            }
        }.getOrDefault(emptyList())
    }
}

internal fun JsonObject.stringOrNull(key: String): String? =
    get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject.doubleOrNull(key: String): Double? =
    runCatching {
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble?.takeIf { it.isFinite() }
    }.getOrNull()

internal fun JsonObject.intOrNull(key: String): Int? =
    runCatching {
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble?.takeIf { it.isFinite() }?.toInt()
    }.getOrNull()

internal fun JsonArray.stringAtOrNull(index: Int): String? =
    if (index in 0 until size()) {
        get(index)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
    } else null

internal fun JsonArray.doubleAtOrNull(index: Int): Double? =
    if (index in 0 until size()) {
        runCatching {
            get(index)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble?.takeIf { it.isFinite() }
        }.getOrNull()
    } else null

internal fun JsonArray.intAtOrNull(index: Int): Int? =
    if (index in 0 until size()) {
        runCatching {
            get(index)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble?.takeIf { it.isFinite() }?.toInt()
        }.getOrNull()
    } else null
