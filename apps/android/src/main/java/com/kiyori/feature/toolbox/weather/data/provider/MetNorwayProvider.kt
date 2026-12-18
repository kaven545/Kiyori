package com.kiyori.feature.toolbox.weather.data.provider

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.WeatherAttribution
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.isValidWeatherTemperature
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 免费高稳备源：MET Norway Locationforecast 2.0 (api.met.no)。
 * - 商业与非商业均免费，免 API Key，仅需规范 User-Agent 标识；
 * - 在 Open-Meteo 网络抖动或不可达时无缝提供全球实况、逐小时与多日预报。
 */
internal class MetNorwayProvider(
    private val httpClient: OkHttpClient = WeatherHttpClient.client,
    private val baseUrl: String = BASE_URL,
) : WeatherProvider {

    override val id: String = PROVIDER_ID
    override val displayName: String = "MET Norway"
    override val providerUrl: String = "https://api.met.no/"
    override val licenseNotice: String = "Weather forecast from MET Norway (NLOD 2.0 / CC BY 4.0)"
    override val capabilities: Set<WeatherCapability> = setOf(
        WeatherCapability.CURRENT,
        WeatherCapability.HOURLY,
        WeatherCapability.DAILY,
    )

    override suspend fun fetchBundle(
        location: WeatherLocation,
        locationSourceLabel: String,
        hourlyHours: Int,
        dailyDays: Int,
    ): WeatherBundle {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("lat", String.format(Locale.US, "%.4f", location.latitude))
            .addQueryParameter("lon", String.format(Locale.US, "%.4f", location.longitude))
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("Connection", "close")
            .get()
            .build()
        val response = WeatherHttpClient.executeGet(request, httpClient)
        if (!response.isSuccessful) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.NETWORK_UNAVAILABLE,
                message = "MET Norway HTTP ${response.code}",
                httpStatus = response.code,
            )
        }
        if (response.body.isBlank()) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.INVALID_RESPONSE,
                message = "MET Norway 返回空响应",
            )
        }
        return parseLocationForecast(
            json = response.body,
            location = location,
            locationSourceLabel = locationSourceLabel,
            maxHours = hourlyHours.coerceIn(1, 72),
            maxDays = dailyDays.coerceIn(1, 9),
        )
    }

    companion object {
        const val PROVIDER_ID = "met_norway"
        private const val BASE_URL = "https://api.met.no/weatherapi/locationforecast/2.0/compact"
        private const val USER_AGENT = "Kiyori-Android/0.1.0 (https://github.com/Kiyori-CN/Kiyori)"

        internal fun parseLocationForecast(
            json: String,
            location: WeatherLocation,
            locationSourceLabel: String = "",
            maxHours: Int = 48,
            maxDays: Int = 9,
            nowEpochMillis: Long = System.currentTimeMillis(),
        ): WeatherBundle = try {
            val root = JsonParser.parseString(json).asJsonObject
            val properties = root.getAsJsonObject("properties")
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "MET Norway 缺少 properties",
                )
            val timeseries = properties.getAsJsonArray("timeseries")
                ?: throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "MET Norway 缺少 timeseries",
                )
            if (timeseries.size() == 0) {
                throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "MET Norway timeseries 为空",
                )
            }

            val localTz = location.timezone.takeIf { it.isNotBlank() }
                ?.let { runCatching { TimeZone.getTimeZone(it) }.getOrNull() }
                ?: TimeZone.getDefault()

            data class Entry(
                val localIso: String,
                val date: String,
                val tempC: Double,
                val humidity: Int?,
                val pressure: Double?,
                val cloudCover: Int?,
                val windKmh: Double?,
                val windDir: Int?,
                val precipMm: Double?,
                val condition: WeatherCondition,
                val isDay: Boolean,
            )

            val entries = ArrayList<Entry>(timeseries.size())
            for (i in 0 until timeseries.size()) {
                val item = timeseries[i].asJsonObject
                val utcTime = item.stringOrNull("time") ?: continue
                val localIso = convertUtcToLocalIso(utcTime, localTz)
                val data = item.getAsJsonObject("data") ?: continue
                val instant = data.getAsJsonObject("instant")?.getAsJsonObject("details") ?: continue
                val tempC = instant.doubleOrNull("air_temperature")
                    ?.takeIf(::isValidWeatherTemperature) ?: continue
                val windMs = instant.doubleOrNull("wind_speed")?.takeIf { it >= 0.0 }
                val windKmh = windMs?.times(3.6)
                val next1 = data.getAsJsonObject("next_1_hours")
                val next6 = data.getAsJsonObject("next_6_hours")
                val next12 = data.getAsJsonObject("next_12_hours")
                val symbolCode = next1?.getAsJsonObject("summary")?.stringOrNull("symbol_code")
                    ?: next6?.getAsJsonObject("summary")?.stringOrNull("symbol_code")
                    ?: next12?.getAsJsonObject("summary")?.stringOrNull("symbol_code")
                val precip = next1?.getAsJsonObject("details")?.doubleOrNull("precipitation_amount")
                    ?: next6?.getAsJsonObject("details")?.doubleOrNull("precipitation_amount")
                val isDay = when {
                    symbolCode?.endsWith("_night") == true -> false
                    symbolCode?.endsWith("_day") == true -> true
                    else -> WeatherUnits.inferIsDay(localIso)
                }
                entries.add(
                    Entry(
                        localIso = localIso,
                        date = localIso.take(10),
                        tempC = tempC,
                        humidity = instant.doubleOrNull("relative_humidity")?.toInt()?.coerceIn(0, 100),
                        pressure = instant.doubleOrNull("air_pressure_at_sea_level")?.takeIf { it in 800.0..1100.0 },
                        cloudCover = instant.doubleOrNull("cloud_area_fraction")?.toInt()?.coerceIn(0, 100),
                        windKmh = windKmh,
                        windDir = instant.doubleOrNull("wind_from_direction")?.toInt()?.let { ((it % 360) + 360) % 360 },
                        precipMm = precip?.takeIf { it >= 0.0 },
                        condition = WeatherCondition.fromMetNorwaySymbol(symbolCode),
                        isDay = isDay,
                    ),
                )
            }
            if (entries.isEmpty()) {
                throw WeatherProviderException(
                    WeatherFailureReason.INVALID_RESPONSE,
                    "MET Norway 未解析出有效气象点",
                )
            }

            val first = entries.first()
            val current = CurrentWeather(
                temperatureC = first.tempC,
                condition = first.condition,
                conditionText = first.condition.defaultLabelZh,
                isDay = first.isDay,
                humidityPercent = first.humidity,
                windSpeedKmh = first.windKmh,
                windDirectionDegrees = first.windDir,
                windScale = first.windKmh?.let { WeatherUnits.kmhToBeaufort(it) },
                pressureHpa = first.pressure,
                cloudCoverPercent = first.cloudCover,
                precipitationMm = first.precipMm,
                observedTimeIso = first.localIso,
            )

            val hourly = entries.take(maxHours).map { e ->
                HourlyForecastItem(
                    timeIso = e.localIso,
                    temperatureC = e.tempC,
                    condition = e.condition,
                    conditionText = e.condition.defaultLabelZh,
                    isDay = e.isDay,
                    precipMm = e.precipMm,
                    windSpeedKmh = e.windKmh,
                    windDirectionDegrees = e.windDir,
                    humidityPercent = e.humidity,
                    pressureHpa = e.pressure,
                )
            }

            val daily = entries.groupBy { it.date }.entries.take(maxDays).map { (date, dayEntries) ->
                val maxT = dayEntries.maxOf { it.tempC }
                val minT = dayEntries.minOf { it.tempC }
                val daytimeEntry = dayEntries.firstOrNull { (WeatherUnits.extractHourOfDay(it.localIso) ?: 12) in 10..15 }
                    ?: dayEntries[dayEntries.size / 2]
                val nightEntry = dayEntries.lastOrNull { (WeatherUnits.extractHourOfDay(it.localIso) ?: 20) >= 19 }
                val totalPrecip = dayEntries.mapNotNull { it.precipMm }.takeIf { it.isNotEmpty() }?.sum()
                DailyForecastItem(
                    date = date,
                    dayCondition = daytimeEntry.condition,
                    dayConditionText = daytimeEntry.condition.defaultLabelZh,
                    nightCondition = nightEntry?.condition,
                    nightConditionText = nightEntry?.condition?.defaultLabelZh,
                    tempMaxC = maxT,
                    tempMinC = minT,
                    precipMm = totalPrecip,
                    windSpeedKmh = dayEntries.mapNotNull { it.windKmh }.maxOrNull(),
                    windDirectionDegrees = daytimeEntry.windDir,
                    humidityPercent = dayEntries.mapNotNull { it.humidity }.takeIf { it.isNotEmpty() }?.average()?.toInt(),
                )
            }

            WeatherBundle(
                location = location,
                current = current,
                minutely = null,
                hourly = hourly,
                daily = daily,
                airQuality = null,
                alerts = emptyList(),
                lifeIndices = emptyList(),
                attribution = WeatherAttribution(
                    primaryProviderId = PROVIDER_ID,
                    primaryProviderName = "MET Norway",
                    providerUrl = "https://api.met.no/",
                    licenseNotice = "Weather forecast from MET Norway (NLOD 2.0 / CC BY 4.0)",
                    locationSource = locationSourceLabel,
                    sectionSources = mapOf("forecast" to "MET Norway"),
                ),
                fetchedAtEpochMillis = nowEpochMillis,
            )
        } catch (error: WeatherProviderException) {
            throw error
        } catch (error: RuntimeException) {
            throw WeatherProviderException(
                reason = WeatherFailureReason.INVALID_RESPONSE,
                message = "解析 MET Norway 响应失败：${error.message.orEmpty()}",
                cause = error,
            )
        }

        private fun convertUtcToLocalIso(utcIso: String, targetTimeZone: TimeZone): String {
            val utcFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed: Date = runCatching { utcFormat.parse(utcIso) }.getOrNull() ?: return utcIso
            val localFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply {
                timeZone = targetTimeZone
            }
            return localFormat.format(parsed)
        }
    }
}
