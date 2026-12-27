package com.kiyori.feature.toolbox.weather.data.provider

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.QWeatherSnapshot
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.data.weatherResult
import kotlinx.coroutines.CancellationException
import com.kiyori.feature.toolbox.weather.domain.AirPollutant
import com.kiyori.feature.toolbox.weather.domain.AirQualityInfo
import com.kiyori.feature.toolbox.weather.domain.AlertSeverity
import com.kiyori.feature.toolbox.weather.domain.AstroInfo
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.LifeIndex
import com.kiyori.feature.toolbox.weather.domain.MinutelyPoint
import com.kiyori.feature.toolbox.weather.domain.MinutelyPrecipitation
import com.kiyori.feature.toolbox.weather.domain.WeatherPrecipitation
import com.kiyori.feature.toolbox.weather.domain.QWeatherConnectivityResult
import com.kiyori.feature.toolbox.weather.domain.WeatherAlert
import com.kiyori.feature.toolbox.weather.domain.WeatherAttribution
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherCoordinates
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherTimeline
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.isValidWeatherTemperature
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 原生 Kotlin 和风天气（QWeather）官方引擎：
 * - 强制官方专属 HTTPS Host 白名单（*.qweatherapi.com），API Key 仅经 X-QW-Api-Key Header 发送；
 * - 优先使用新一代 v1 接口（current / hourly / daily 1-10d / airquality / weatheralert），
 *   配合 v7 独有能力（生活指数 / 中国 2 小时分钟降水 / 可选 11-30 日预报）；
 * - 严禁调用已禁用的热带气旋、海洋、太阳辐射接口。
 */
internal class QWeatherProvider(
    private val snapshot: () -> QWeatherSnapshot,
    private val httpClient: OkHttpClient = WeatherHttpClient.client,
) : WeatherProvider {

    override val id: String = PROVIDER_ID
    override val displayName: String = "和风天气"
    override val providerUrl: String = "https://www.qweather.com"
    override val licenseNotice: String = "气象数据由和风天气（QWeather）提供"
    override val capabilities: Set<WeatherCapability> = setOf(
        WeatherCapability.CURRENT,
        WeatherCapability.HOURLY,
        WeatherCapability.DAILY,
        WeatherCapability.AIR_QUALITY,
        WeatherCapability.ALERTS,
        WeatherCapability.MINUTELY,
        WeatherCapability.LIFE_INDICES,
        WeatherCapability.GEOCODING,
    )

    fun isConfigured(): Boolean = snapshot().status().isReady

    private fun requireCredentials(): Pair<String, String> {
        val config = snapshot()
        val baseUrl = QWeatherHostPolicy.requireOfficialBaseUrl(config.host)
        val apiKey = config.apiKey?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                message = "未配置 QWEATHER_API_KEY",
            )
        }
        return baseUrl to apiKey
    }

    override suspend fun fetchBundle(
        location: WeatherLocation,
        locationSourceLabel: String,
        hourlyHours: Int,
        dailyDays: Int,
    ): WeatherBundle = coroutineScope {
        val (baseUrl, apiKey) = requireCredentials()

        val resolvedLoc = if (location.qweatherLocationId.isNullOrBlank()) {
            weatherResult { reverseLookupCity(baseUrl, apiKey, location.latitude, location.longitude) }
                .getOrNull()
                ?.let { geo ->
                    location.copy(
                        qweatherLocationId = geo.qweatherLocationId,
                        admin = location.admin.ifBlank { geo.admin },
                        country = location.country.ifBlank { geo.country },
                        timezone = location.timezone.ifBlank { geo.timezone },
                    )
                } ?: location
        } else {
            location
        }

        val coordPath = formatCoordPath(resolvedLoc.latitude, resolvedLoc.longitude)
        val coordQuery = formatCoordQuery(resolvedLoc.latitude, resolvedLoc.longitude)

        val currentDeferred = async {
            fetchJson(baseUrl, apiKey, "/weather/v1/current/$coordPath", mapOf("localTime" to "true", "lang" to "zh"))
        }
        val hourlyDeferred = async {
            weatherResult {
                fetchJson(
                    baseUrl,
                    apiKey,
                    "/weather/v1/hourly/$coordPath",
                    mapOf("hours" to hourlyHours.coerceIn(1, 240).toString(), "localTime" to "true", "lang" to "zh"),
                )
            }
        }
        val dailyDeferred = async {
            weatherResult {
                fetchJson(
                    baseUrl,
                    apiKey,
                    "/weather/v1/daily/$coordPath",
                    mapOf("days" to dailyDays.coerceIn(1, 10).toString(), "localTime" to "true", "lang" to "zh"),
                )
            }
        }
        val aqiDeferred = async {
            weatherResult {
                fetchJson(baseUrl, apiKey, "/airquality/v1/current/$coordPath", mapOf("lang" to "zh"))
            }
        }
        val alertsDeferred = async {
            weatherResult {
                fetchJson(baseUrl, apiKey, "/weatheralert/v1/current/$coordPath", mapOf("localTime" to "true", "lang" to "zh"))
            }
        }
        val minutelyDeferred = async {
            weatherResult {
                fetchJson(baseUrl, apiKey, "/v7/minutely/5m", mapOf("location" to coordQuery, "lang" to "zh"))
            }
        }
        val indicesDeferred = async {
            val locId = resolvedLoc.qweatherLocationId
            if (locId.isNullOrBlank()) {
                Result.success(null)
            } else {
                weatherResult {
                    fetchJson(
                        baseUrl,
                        apiKey,
                        "/v7/indices/1d",
                        mapOf("location" to locId, "type" to DEFAULT_INDICES_TYPES, "lang" to "zh"),
                    )
                }
            }
        }

        val currentRoot = currentDeferred.await()
        val sectionSources = linkedMapOf("current" to displayName)
        val sectionWarnings = linkedMapOf<String, String>()

        // 解析也属于可选分区。单个结构损坏不应使实况和其他并行请求一起失效。
        fun <T> section(key: String, result: Result<JsonObject?>, parse: (JsonObject) -> T?): T? {
            val parsed = weatherResult { result.getOrThrow()?.let(parse) }
            val value = parsed.getOrNull()
            if (parsed.isFailure) sectionWarnings[key] = safeMessage(parsed.exceptionOrNull(), apiKey)
            else if (value != null) sectionSources[key] = displayName
            else if (result.getOrNull() != null) sectionWarnings[key] = "该分区暂无有效数据"
            return value
        }

        val dailyList = section("daily", dailyDeferred.await()) { parseDailyV1(it).ifEmpty { null } }.orEmpty()
        val validTime = currentRoot.stringOrNull("validTime")
        val todayAstro = dailyList.firstOrNull { WeatherTimeline.dayOffset(it.date, validTime) == 0 }?.astro
        val current = parseCurrentV1(currentRoot, todayAstro)
        val hourlyList = section("hourly", hourlyDeferred.await()) {
            parseHourlyV1(it, todayAstro, dailyList.associateBy { day -> day.date }).ifEmpty { null }
        }.orEmpty()
        val airQuality = section("airQuality", aqiDeferred.await(), ::parseAirQualityV1)
        val alerts = section("alerts", alertsDeferred.await(), ::parseAlertsV1).orEmpty()
        val minutely = section("minutely", minutelyDeferred.await(), ::parseMinutelyV7)
        val indices = section("indices", indicesDeferred.await()) { parseIndicesV7(it).ifEmpty { null } }.orEmpty()

        WeatherBundle(
            location = resolvedLoc,
            current = current,
            minutely = minutely,
            hourly = hourlyList,
            daily = dailyList,
            airQuality = airQuality,
            alerts = alerts,
            lifeIndices = indices,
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

    override suspend fun searchCities(
        query: String,
        adminFilter: String?,
        limit: Int,
    ): List<WeatherLocation> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val (baseUrl, apiKey) = requireCredentials()
        val params = linkedMapOf(
            "location" to trimmed,
            "number" to limit.coerceIn(1, 20).toString(),
            "lang" to "zh",
        )
        if (!adminFilter.isNullOrBlank()) {
            params["adm"] = adminFilter.trim()
        }
        val root = fetchJson(baseUrl, apiKey, "/geo/v2/city/lookup", params)
        return parseGeoLookup(root)
    }

    suspend fun reverseLookup(latitude: Double, longitude: Double): WeatherLocation? {
        val (baseUrl, apiKey) = requireCredentials()
        return reverseLookupCity(baseUrl, apiKey, latitude, longitude)
    }

    /** 供 AI 工具按需拉取 1..30 日预报（1..10 日强制 v1，11..30 日使用将于 2027-06-01 停服的 v7）。 */
    suspend fun fetchDailyForAi(
        location: WeatherLocation,
        days: Int,
    ): Pair<List<DailyForecastItem>, String> {
        val (baseUrl, apiKey) = requireCredentials()
        val clamped = days.coerceIn(1, 30)
        if (clamped <= 10) {
            val coordPath = formatCoordPath(location.latitude, location.longitude)
            val root = fetchJson(
                baseUrl,
                apiKey,
                "/weather/v1/daily/$coordPath",
                mapOf("days" to clamped.toString(), "localTime" to "true", "lang" to "zh"),
            )
            return parseDailyV1(root) to "v1"
        }
        val locId = location.qweatherLocationId
            ?: reverseLookupCity(baseUrl, apiKey, location.latitude, location.longitude)?.qweatherLocationId
            ?: formatCoordQuery(location.latitude, location.longitude)
        val tier = if (clamped <= 15) 15 else 30
        val root = fetchJson(
            baseUrl,
            apiKey,
            "/v7/weather/${tier}d",
            mapOf("location" to locId, "lang" to "zh"),
        )
        return parseDailyV7(root).take(clamped) to "v7"
    }

    /** 供 AI 工具按需拉取 1..240 小时逐小时预报。 */
    suspend fun fetchHourlyForAi(
        location: WeatherLocation,
        hours: Int,
    ): List<HourlyForecastItem> {
        val (baseUrl, apiKey) = requireCredentials()
        val coordPath = formatCoordPath(location.latitude, location.longitude)
        val root = fetchJson(
            baseUrl,
            apiKey,
            "/weather/v1/hourly/$coordPath",
            mapOf("hours" to hours.coerceIn(1, 240).toString(), "localTime" to "true", "lang" to "zh"),
        )
        return parseHourlyV1(root, null)
    }

    /** 供 AI 工具按需拉取 current / hourly / daily 空气质量原始对象。 */
    suspend fun fetchAirQualityRaw(
        location: WeatherLocation,
        period: String,
    ): JsonObject {
        val (baseUrl, apiKey) = requireCredentials()
        val normalizedPeriod = period.lowercase(Locale.ROOT)
        require(normalizedPeriod in setOf("current", "hourly", "daily")) {
            "period 只能是 current、hourly 或 daily"
        }
        val coordPath = formatCoordPath(location.latitude, location.longitude)
        return fetchJson(baseUrl, apiKey, "/airquality/v1/$normalizedPeriod/$coordPath", mapOf("lang" to "zh"))
    }

    /** 供 AI 工具按需拉取预警。 */
    suspend fun fetchAlertsForAi(location: WeatherLocation): List<WeatherAlert> {
        val (baseUrl, apiKey) = requireCredentials()
        val coordPath = formatCoordPath(location.latitude, location.longitude)
        val root = fetchJson(
            baseUrl,
            apiKey,
            "/weatheralert/v1/current/$coordPath",
            mapOf("localTime" to "true", "lang" to "zh"),
        )
        return parseAlertsV1(root)
    }

    /** 供 AI 工具按需拉取 1 或 3 日指定类型生活指数。 */
    suspend fun fetchIndicesForAi(
        location: WeatherLocation,
        days: Int,
        types: String,
    ): List<LifeIndex> {
        val (baseUrl, apiKey) = requireCredentials()
        val locId = location.qweatherLocationId
            ?: reverseLookupCity(baseUrl, apiKey, location.latitude, location.longitude)?.qweatherLocationId
            ?: throw WeatherProviderException(
                WeatherFailureReason.INVALID_RESPONSE,
                "无法解析城市的和风 Location ID，无法查询生活指数",
            )
        val root = fetchJson(
            baseUrl,
            apiKey,
            "/v7/indices/${days}d",
            mapOf("location" to locId, "type" to types, "lang" to "zh"),
        )
        return parseIndicesV7(root)
    }

    /** 供 AI 工具按需拉取中国 2 小时分钟降水。 */
    suspend fun fetchMinutelyForAi(location: WeatherLocation): MinutelyPrecipitation {
        val (baseUrl, apiKey) = requireCredentials()
        val coordQuery = formatCoordQuery(location.latitude, location.longitude)
        val root = fetchJson(
            baseUrl,
            apiKey,
            "/v7/minutely/5m",
            mapOf("location" to coordQuery, "lang" to "zh"),
        )
        return parseMinutelyV7(root)
            ?: throw WeatherProviderException(
                WeatherFailureReason.INVALID_RESPONSE,
                "和风天气分钟降水返回空数据",
            )
    }

    /** 一键连通性测试（复刻并升级原 qweather.ts test 诊断逻辑，全程脱敏）。 */
    suspend fun testConnectivity(
        overrideHost: String? = null,
        overrideKey: String? = null,
    ): QWeatherConnectivityResult {
        val started = System.currentTimeMillis()
        val config = if (overrideHost == null || overrideKey == null) snapshot() else null
        val hostCandidate = overrideHost ?: config?.host
        val keyCandidate = (overrideKey ?: config?.apiKey)?.trim().orEmpty()
        val normalizedHost = QWeatherHostPolicy.normalizeAndValidateHost(hostCandidate)
            ?: return QWeatherConnectivityResult(
                success = false,
                apiHost = hostCandidate.orEmpty(),
                latencyMs = System.currentTimeMillis() - started,
                message = "API Host 必须是和风天气官方专属 HTTPS 主机（*.qweatherapi.com）",
            )
        if (keyCandidate.isEmpty()) {
            return QWeatherConnectivityResult(
                success = false,
                apiHost = normalizedHost,
                latencyMs = System.currentTimeMillis() - started,
                message = "请先填写和风天气 API Key",
            )
        }
        val baseUrl = "https://$normalizedHost"
        return try {
            val geoRoot = fetchJson(baseUrl, keyCandidate, "/geo/v2/city/lookup", mapOf("location" to "101010100", "lang" to "zh"))
            val beijing = parseGeoLookup(geoRoot).firstOrNull()
                ?: return QWeatherConnectivityResult(
                    success = false,
                    apiHost = normalizedHost,
                    latencyMs = System.currentTimeMillis() - started,
                    message = "城市搜索未返回北京（101010100）",
                )
            val coordPath = formatCoordPath(beijing.latitude, beijing.longitude)
            val currentRoot = fetchJson(baseUrl, keyCandidate, "/weather/v1/current/$coordPath", mapOf("localTime" to "true", "lang" to "zh"))
            val current = parseCurrentV1(currentRoot, null)
            val latency = System.currentTimeMillis() - started
            QWeatherConnectivityResult(
                success = true,
                apiHost = normalizedHost,
                latencyMs = latency,
                cityName = beijing.name,
                temperatureC = current.temperatureC,
                conditionText = current.conditionText,
                message = "连接成功 · ${beijing.name} ${current.conditionText} ${current.temperatureC.roundToInt()}°C（${latency}ms）",
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            QWeatherConnectivityResult(
                success = false,
                apiHost = normalizedHost,
                latencyMs = System.currentTimeMillis() - started,
                message = safeMessage(error, keyCandidate),
            )
        }
    }

    private suspend fun reverseLookupCity(
        baseUrl: String,
        apiKey: String,
        latitude: Double,
        longitude: Double,
    ): WeatherLocation? {
        val root = fetchJson(
            baseUrl,
            apiKey,
            "/geo/v2/city/lookup",
            mapOf("location" to formatCoordQuery(latitude, longitude), "number" to "1", "lang" to "zh"),
        )
        return parseGeoLookup(root).firstOrNull()
    }

    private suspend fun fetchJson(
        baseUrl: String,
        apiKey: String,
        path: String,
        params: Map<String, String>,
    ): JsonObject {
        val urlBuilder = (baseUrl + path).toHttpUrl().newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("X-QW-Api-Key", apiKey)
            .header("Accept", "application/json")
            .header("Connection", "close")
            .get()
            .build()
        val response = try {
            WeatherHttpClient.executeGet(request, httpClient)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.NETWORK_UNAVAILABLE,
                message = "和风天气请求异常（$path）：${WeatherHttpClient.redactSecret(error.message, apiKey)}",
                cause = error,
            )
        }
        if (!response.isSuccessful) {
            val reason = when (response.code) {
                401, 403 -> WeatherFailureReason.QWEATHER_AUTH_FAILED
                else -> WeatherFailureReason.NETWORK_UNAVAILABLE
            }
            val hint = when (response.code) {
                401 -> "API Key 无效或未启用"
                403 -> "无权限访问或配额已耗尽"
                404 -> "该区域暂不支持此数据"
                429 -> "请求过于频繁，请稍后重试"
                else -> "服务响应异常"
            }
            throw WeatherProviderException(
                reason = reason,
                message = "和风天气 HTTP ${response.code}（$hint，$path）",
                httpStatus = response.code,
            )
        }
        val parsed = try {
            JsonParser.parseString(response.body)
        } catch (error: RuntimeException) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.INVALID_RESPONSE,
                message = "和风天气返回非 JSON 响应（$path）",
                cause = error,
            )
        }
        if (!parsed.isJsonObject) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.INVALID_RESPONSE,
                message = "和风天气返回无效对象（$path）",
            )
        }
        val root = parsed.asJsonObject
        val code = root.stringOrNull("code")
        if (code != null && code != "200") {
            val reason = if (code == "401" || code == "403") {
                WeatherFailureReason.QWEATHER_AUTH_FAILED
            } else {
                WeatherFailureReason.INVALID_RESPONSE
            }
            throw WeatherProviderException(
                reason = reason,
                message = "和风天气业务码 $code（$path）",
            )
        }
        return root
    }

    private fun safeMessage(error: Throwable?, secret: String): String =
        WeatherHttpClient.redactSecret(error?.message, secret)

    companion object {
        const val PROVIDER_ID = "qweather"
        const val DEFAULT_INDICES_TYPES = "1,2,3,5,8,9,10,16"

        internal fun formatCoordPath(lat: Double, lon: Double): String =
            String.format(Locale.US, "%.2f/%.2f", lat, lon)

        internal fun formatCoordQuery(lat: Double, lon: Double): String =
            String.format(Locale.US, "%.2f,%.2f", lon, lat)

        internal fun parseGeoLookup(root: JsonObject): List<WeatherLocation> {
            val arr = root.getAsJsonArray("location") ?: return emptyList()
            return arr.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val id = obj.stringOrNull("id") ?: return@mapNotNull null
                val name = obj.stringOrNull("name") ?: return@mapNotNull null
                val lat = obj.stringOrNull("lat")?.toDoubleOrNull() ?: obj.doubleOrNull("lat") ?: return@mapNotNull null
                val lon = obj.stringOrNull("lon")?.toDoubleOrNull() ?: obj.doubleOrNull("lon") ?: return@mapNotNull null
                if (!WeatherCoordinates(lat, lon).isValid()) return@mapNotNull null
                val adm1 = obj.stringOrNull("adm1").orEmpty()
                val adm2 = obj.stringOrNull("adm2").orEmpty()
                val admin = listOf(adm2, adm1).filter { it.isNotBlank() && it != name }.distinct().joinToString(" · ")
                WeatherLocation(
                    id = WeatherLocation.manualId(lat, lon, id),
                    name = name,
                    admin = admin,
                    country = obj.stringOrNull("country").orEmpty(),
                    latitude = lat,
                    longitude = lon,
                    timezone = obj.stringOrNull("tz").orEmpty(),
                    isCurrentLocation = false,
                    qweatherLocationId = id,
                )
            }
        }

        internal fun parseCurrentV1(root: JsonObject, todayAstro: AstroInfo?): CurrentWeather {
            val tempC = root.getAsJsonObject("temperature")?.doubleOrNull("value")
                ?.takeIf(::isValidWeatherTemperature)
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "和风天气实时响应缺少有效温度",
                )
            val condObj = root.getAsJsonObject("condition")
            val condCode = condObj?.stringOrNull("code")
            val cond = WeatherCondition.fromQWeatherCode(condCode)
            val condText = condObj?.stringOrNull("text").orEmpty().ifBlank { cond.defaultLabelZh }
            val validTime = root.stringOrNull("validTime")
            val isDay = WeatherUnits.inferIsDay(validTime, todayAstro?.sunriseIso, todayAstro?.sunsetIso)

            val windObj = root.getAsJsonObject("wind")
            val windSpeedKmh = parseSpeedKmh(windObj?.getAsJsonObject("speed"))
            val windGustKmh = parseSpeedKmh(root.getAsJsonObject("windGust"))
            val windDir = windObj?.getAsJsonObject("direction")?.intOrNull("degree")
            val windScale = windObj?.intOrNull("scale") ?: windSpeedKmh?.let { WeatherUnits.kmhToBeaufort(it) }

            return CurrentWeather(
                temperatureC = tempC,
                feelsLikeC = root.getAsJsonObject("feelsLike")?.doubleOrNull("value")?.takeIf(::isValidWeatherTemperature),
                condition = cond,
                conditionText = condText,
                isDay = isDay,
                humidityPercent = parsePercentFractionOrWhole(root.doubleOrNull("humidity")),
                windSpeedKmh = windSpeedKmh,
                windGustKmh = windGustKmh,
                windDirectionDegrees = windDir?.takeIf { it in 0..360 },
                windScale = windScale,
                pressureHpa = root.getAsJsonObject("pressure")?.doubleOrNull("value")?.takeIf { it in 800.0..1100.0 },
                visibilityKm = parseVisibilityKm(root.getAsJsonObject("visibility")),
                cloudCoverPercent = parsePercentFractionOrWhole(root.doubleOrNull("cloudCover")),
                dewPointC = root.getAsJsonObject("dewPoint")?.doubleOrNull("value")?.takeIf(::isValidWeatherTemperature),
                uvIndex = root.doubleOrNull("uvIndex")?.takeIf { it >= 0.0 },
                precipitationMm = root.getAsJsonObject("precipitation")?.getAsJsonObject("amount")?.doubleOrNull("value")?.takeIf { it >= 0.0 },
                observedTimeIso = validTime,
            )
        }

        internal fun parseHourlyV1(
            root: JsonObject,
            todayAstro: AstroInfo?,
            days: Map<String, DailyForecastItem> = emptyMap(),
        ): List<HourlyForecastItem> {
            val hours = root.getAsJsonArray("hours") ?: return emptyList()
            return hours.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val timeIso = obj.stringOrNull("forecastTime") ?: return@mapNotNull null
                val date = WeatherTimeline.hour(timeIso)?.toLocalDate()?.toString() ?: return@mapNotNull null
                val astro = if (days.isEmpty()) todayAstro else days[date]?.astro
                val tempC = obj.getAsJsonObject("temperature")?.doubleOrNull("value")
                    ?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                val condObj = obj.getAsJsonObject("condition")
                val cond = WeatherCondition.fromQWeatherCode(condObj?.stringOrNull("code"))
                val condText = condObj?.stringOrNull("text").orEmpty().ifBlank { cond.defaultLabelZh }
                val precipObj = obj.getAsJsonObject("precipitation")
                val windObj = obj.getAsJsonObject("wind")
                HourlyForecastItem(
                    timeIso = timeIso,
                    temperatureC = tempC,
                    feelsLikeC = obj.getAsJsonObject("feelsLike")?.doubleOrNull("value")?.takeIf(::isValidWeatherTemperature),
                    condition = cond,
                    conditionText = condText,
                    isDay = WeatherUnits.inferIsDay(timeIso, astro?.sunriseIso, astro?.sunsetIso),
                    precipProbabilityPercent = parsePercentFractionOrWhole(precipObj?.doubleOrNull("probability")),
                    precipMm = precipObj?.getAsJsonObject("amount")?.doubleOrNull("value")?.takeIf { it >= 0.0 },
                    windSpeedKmh = parseSpeedKmh(windObj?.getAsJsonObject("speed")),
                    windDirectionDegrees = windObj?.getAsJsonObject("direction")?.intOrNull("degree")?.takeIf { it in 0..360 },
                    humidityPercent = parsePercentFractionOrWhole(obj.doubleOrNull("humidity")),
                    uvIndex = obj.doubleOrNull("uvIndex")?.takeIf { it >= 0.0 },
                    pressureHpa = obj.getAsJsonObject("pressure")?.doubleOrNull("value")?.takeIf { it in 800.0..1100.0 },
                )
            }
        }

        internal fun parseDailyV1(root: JsonObject): List<DailyForecastItem> {
            val days = root.getAsJsonArray("days") ?: return emptyList()
            return days.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val startTime = obj.stringOrNull("forecastStartTime") ?: return@mapNotNull null
                val date = startTime.take(10)
                val maxT = obj.getAsJsonObject("temperatureMax")?.doubleOrNull("value")
                    ?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                val minT = obj.getAsJsonObject("temperatureMin")?.doubleOrNull("value")
                    ?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                if (minT > maxT || WeatherTimeline.date(date) == null) return@mapNotNull null
                val dayObj = obj.getAsJsonObject("daytime")
                val nightObj = obj.getAsJsonObject("nighttime")
                val dayCondObj = dayObj?.getAsJsonObject("condition")
                val nightCondObj = nightObj?.getAsJsonObject("condition")
                val dayCond = WeatherCondition.fromQWeatherCode(dayCondObj?.stringOrNull("code"))
                val nightCond = nightCondObj?.stringOrNull("code")?.let { WeatherCondition.fromQWeatherCode(it) }
                val astroObj = obj.getAsJsonObject("astro")
                val astro = astroObj?.let {
                    AstroInfo(
                        sunriseIso = it.stringOrNull("sunrise"),
                        sunsetIso = it.stringOrNull("sunset"),
                        moonriseIso = it.stringOrNull("moonrise"),
                        moonsetIso = it.stringOrNull("moonset"),
                        moonPhase = it.stringOrNull("moonPhase"),
                    )
                }
                val dayPrecip = dayObj?.getAsJsonObject("precipitation")
                val nightPrecip = nightObj?.getAsJsonObject("precipitation")
                val dayProb = parsePercentFractionOrWhole(dayPrecip?.doubleOrNull("probability"))
                val nightProb = parsePercentFractionOrWhole(nightPrecip?.doubleOrNull("probability"))
                val maxProb = listOfNotNull(dayProb, nightProb).maxOrNull()
                val totalPrecip = listOfNotNull(
                    dayPrecip?.getAsJsonObject("amount")?.doubleOrNull("value"),
                    nightPrecip?.getAsJsonObject("amount")?.doubleOrNull("value"),
                ).takeIf { it.isNotEmpty() }?.sum()
                val dayWind = dayObj?.getAsJsonObject("wind")
                DailyForecastItem(
                    date = date,
                    dayCondition = dayCond,
                    dayConditionText = dayCondObj?.stringOrNull("text").orEmpty().ifBlank { dayCond.defaultLabelZh },
                    nightCondition = nightCond,
                    nightConditionText = nightCondObj?.stringOrNull("text"),
                    tempMaxC = maxT,
                    tempMinC = minT,
                    precipProbabilityPercent = maxProb,
                    precipMm = totalPrecip,
                    windSpeedKmh = parseSpeedKmh(dayWind?.getAsJsonObject("speed")),
                    windDirectionDegrees = dayWind?.getAsJsonObject("direction")?.intOrNull("degree")?.takeIf { it in 0..360 },
                    humidityPercent = parsePercentFractionOrWhole(dayObj?.doubleOrNull("humidity")),
                    uvIndexMax = obj.doubleOrNull("uvIndexMax")?.takeIf { it >= 0.0 },
                    astro = astro,
                )
            }
        }

        internal fun parseDailyV7(root: JsonObject): List<DailyForecastItem> {
            val daily = root.getAsJsonArray("daily") ?: return emptyList()
            return daily.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val date = obj.stringOrNull("fxDate") ?: return@mapNotNull null
                val maxT = obj.stringOrNull("tempMax")?.toDoubleOrNull()?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                val minT = obj.stringOrNull("tempMin")?.toDoubleOrNull()?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                if (minT > maxT || WeatherTimeline.date(date) == null) return@mapNotNull null
                val dayCond = WeatherCondition.fromQWeatherCode(obj.stringOrNull("iconDay"))
                val nightCond = obj.stringOrNull("iconNight")?.let { WeatherCondition.fromQWeatherCode(it) }
                val sunrise = obj.stringOrNull("sunrise")
                val sunset = obj.stringOrNull("sunset")
                DailyForecastItem(
                    date = date,
                    dayCondition = dayCond,
                    dayConditionText = obj.stringOrNull("textDay").orEmpty().ifBlank { dayCond.defaultLabelZh },
                    nightCondition = nightCond,
                    nightConditionText = obj.stringOrNull("textNight"),
                    tempMaxC = maxT,
                    tempMinC = minT,
                    precipMm = obj.stringOrNull("precip")?.toDoubleOrNull()?.takeIf { it >= 0.0 },
                    windSpeedKmh = obj.stringOrNull("windSpeedDay")?.toDoubleOrNull()?.takeIf { it >= 0.0 },
                    windDirectionDegrees = obj.stringOrNull("wind360Day")?.toIntOrNull()?.takeIf { it in 0..360 },
                    humidityPercent = obj.stringOrNull("humidity")?.toIntOrNull()?.takeIf { it in 0..100 },
                    uvIndexMax = obj.stringOrNull("uvIndex")?.toDoubleOrNull()?.takeIf { it >= 0.0 },
                    astro = AstroInfo(
                        sunriseIso = sunrise?.let { "${date}T$it" },
                        sunsetIso = sunset?.let { "${date}T$it" },
                        moonriseIso = obj.stringOrNull("moonrise")?.let { "${date}T$it" },
                        moonsetIso = obj.stringOrNull("moonset")?.let { "${date}T$it" },
                        moonPhase = obj.stringOrNull("moonPhase"),
                    ),
                )
            }
        }

        internal fun parseAirQualityV1(root: JsonObject): AirQualityInfo? {
            val indexes = root.getAsJsonArray("indexes") ?: return null
            if (indexes.size() == 0) return null
            // 优先选择国标 cn-mee，其次 us-epa，否则取首个索引
            val preferred = (0 until indexes.size())
                .mapNotNull { indexes[it]?.takeIf { e -> e.isJsonObject }?.asJsonObject }
                .let { list ->
                    list.firstOrNull { it.stringOrNull("code") == "cn-mee" }
                        ?: list.firstOrNull { it.stringOrNull("code") == "us-epa" }
                        ?: list.firstOrNull()
                } ?: return null
            val aqi = preferred.intOrNull("aqi")
                ?: preferred.stringOrNull("aqiDisplay")?.toIntOrNull()
                ?: return null
            val level = preferred.stringOrNull("level")?.toIntOrNull()
                ?: preferred.intOrNull("level")
            val primaryPollutantObj = preferred.get("primaryPollutant")?.takeIf { it.isJsonObject }?.asJsonObject
            val primaryPollutant = primaryPollutantObj?.stringOrNull("name")
                ?: primaryPollutantObj?.stringOrNull("code")
            val healthObj = preferred.getAsJsonObject("health")
            val adviceObj = healthObj?.getAsJsonObject("advice")

            val pollutants = root.getAsJsonArray("pollutants")?.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val code = obj.stringOrNull("code") ?: return@mapNotNull null
                val name = obj.stringOrNull("name") ?: code.uppercase(Locale.ROOT)
                val conc = obj.getAsJsonObject("concentration") ?: return@mapNotNull null
                val value = conc.doubleOrNull("value") ?: return@mapNotNull null
                val unit = conc.stringOrNull("unit").orEmpty()
                AirPollutant(code = code, name = name, value = value, unit = unit)
            }.orEmpty()

            val stations = root.getAsJsonArray("stations")?.mapNotNull { elem ->
                elem.takeIf { it.isJsonObject }?.asJsonObject?.stringOrNull("name")
            }.orEmpty()

            return AirQualityInfo(
                aqi = aqi,
                standardCode = preferred.stringOrNull("code").orEmpty().ifBlank { "cn-mee" },
                standardName = preferred.stringOrNull("name").orEmpty().ifBlank { "AQI" },
                category = preferred.stringOrNull("category").orEmpty().ifBlank {
                    WeatherUnits.aqiCategoryFromUsAqi(aqi).first
                },
                level = level,
                primaryPollutant = primaryPollutant,
                healthEffect = healthObj?.stringOrNull("effect"),
                generalAdvice = adviceObj?.stringOrNull("generalPopulation"),
                sensitiveAdvice = adviceObj?.stringOrNull("sensitivePopulation"),
                pollutants = pollutants,
                stationNames = stations,
                sourceName = "和风天气",
            )
        }

        internal fun parseAlertsV1(root: JsonObject): List<WeatherAlert> {
            val alerts = root.get("alerts")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw WeatherProviderException(WeatherFailureReason.INVALID_RESPONSE, "预警响应缺少有效列表")
            val parsed = alerts.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val headline = obj.stringOrNull("headline")
                    ?: obj.stringOrNull("title")
                    ?: obj.get("eventType")?.takeIf { it.isJsonObject }?.asJsonObject?.stringOrNull("name")
                    ?: return@mapNotNull null
                val colorCode = obj.get("color")?.takeIf { it.isJsonObject }?.asJsonObject?.stringOrNull("code").orEmpty()
                val severityRaw = obj.stringOrNull("severity")
                WeatherAlert(
                    id = obj.stringOrNull("id").orEmpty().ifBlank { headline.hashCode().toString() },
                    title = headline,
                    eventType = obj.get("eventType")?.takeIf { it.isJsonObject }?.asJsonObject?.stringOrNull("name").orEmpty(),
                    severity = AlertSeverity.parse(severityRaw, colorCode),
                    colorCode = colorCode,
                    senderName = obj.stringOrNull("senderName").orEmpty(),
                    issuedTimeIso = obj.stringOrNull("issuedTime"),
                    effectiveTimeIso = obj.stringOrNull("effectiveTime"),
                    expireTimeIso = obj.stringOrNull("expireTime"),
                    description = obj.stringOrNull("description").orEmpty(),
                    instruction = obj.stringOrNull("instruction"),
                )
            }
            if (alerts.size() > 0 && parsed.isEmpty()) {
                throw WeatherProviderException(WeatherFailureReason.INVALID_RESPONSE, "预警列表无法解析")
            }
            return parsed
        }

        internal fun parseIndicesV7(root: JsonObject): List<LifeIndex> {
            val daily = root.getAsJsonArray("daily") ?: return emptyList()
            return daily.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val typeId = obj.stringOrNull("type") ?: return@mapNotNull null
                val name = obj.stringOrNull("name") ?: return@mapNotNull null
                LifeIndex(
                    typeId = typeId,
                    name = name,
                    level = obj.stringOrNull("level").orEmpty(),
                    category = obj.stringOrNull("category").orEmpty(),
                    text = obj.stringOrNull("text").orEmpty(),
                    date = obj.stringOrNull("date").orEmpty(),
                )
            }
        }

        internal fun parseMinutelyV7(root: JsonObject): MinutelyPrecipitation? {
            val arr = root.getAsJsonArray("minutely") ?: return null
            val points = arr.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val fxTime = obj.stringOrNull("fxTime") ?: return@mapNotNull null
                val precip = obj.doubleOrNull("precip")?.takeIf { it >= 0.0 } ?: return@mapNotNull null
                MinutelyPoint(
                    timeIso = fxTime,
                    precipMmPerHour = precip,
                    type = obj.stringOrNull("type").orEmpty().ifBlank { "rain" },
                )
            }
            return WeatherPrecipitation.forecast(root.stringOrNull("summary"), points, root.stringOrNull("updateTime"))
        }

        /** 和风 v1 的 humidity / cloudCover / probability 为 0..1 小数，同时兼容 0..100 百分数。 */
        internal fun parsePercentFractionOrWhole(raw: Double?): Int? {
            if (raw == null || !raw.isFinite() || raw !in 0.0..100.0) return null
            val pct = if (raw <= 1.0) (raw * 100.0).roundToInt() else raw.roundToInt()
            return pct.coerceIn(0, 100)
        }

        internal fun parseSpeedKmh(speedObj: JsonObject?): Double? {
            if (speedObj == null) return null
            val value = speedObj.doubleOrNull("value")?.takeIf { it >= 0.0 } ?: return null
            val unit = speedObj.stringOrNull("unit").orEmpty().lowercase(Locale.ROOT)
            return when {
                unit.contains("m/s") -> value * 3.6
                unit.contains("km/h") || unit.contains("kph") -> value
                unit.contains("mph") -> value * 1.609344
                else -> value * 3.6 // 和风 v1 默认 m/s
            }
        }

        internal fun parseVisibilityKm(visObj: JsonObject?): Double? {
            if (visObj == null) return null
            val value = visObj.doubleOrNull("value")?.takeIf { it >= 0.0 } ?: return null
            val unit = visObj.stringOrNull("unit").orEmpty().lowercase(Locale.ROOT)
            return when {
                unit == "km" -> value
                unit == "m" -> value / 1000.0
                value > 200.0 -> value / 1000.0
                else -> value
            }
        }
    }
}
