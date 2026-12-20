package com.kiyori.feature.toolbox.weather.data

import android.content.Context
import androidx.core.content.edit
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.provider.doubleOrNull
import com.kiyori.feature.toolbox.weather.data.provider.intOrNull
import com.kiyori.feature.toolbox.weather.data.provider.stringOrNull
import com.kiyori.feature.toolbox.weather.domain.AirPollutant
import com.kiyori.feature.toolbox.weather.domain.AirQualityInfo
import com.kiyori.feature.toolbox.weather.domain.AlertSeverity
import com.kiyori.feature.toolbox.weather.domain.AstroInfo
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.LifeIndex
import com.kiyori.feature.toolbox.weather.domain.MinutelyPoint
import com.kiyori.feature.toolbox.weather.domain.WeatherPrecipitation
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WEATHER_BUNDLE_SCHEMA_VERSION
import com.kiyori.feature.toolbox.weather.domain.WeatherAlert
import com.kiyori.feature.toolbox.weather.domain.WeatherAttribution
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherHomeSummary
import com.kiyori.feature.toolbox.weather.domain.isValidWeatherTemperature

/**
 * 天气缓存存储：
 * - 按 slotId 持久化完整 `WeatherBundle` JSON（含小时/多日/AQI/预警/指数/分钟降水）；
 * - 单独存储极轻量的 `home_summary` JSON，保障软件首页冷启动 <2ms 首帧展示左上角天气胶囊；
 * - 兼容读取旧版 `kiyori_home_weather` 的 `latest_success` 快照，升级无闪白。
 */
internal class WeatherCacheStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)

    fun readHomeSummaryFast(nowEpochMillis: Long = System.currentTimeMillis()): WeatherHomeSummary.Available? {
        val raw = prefs.getString(KEY_HOME_SUMMARY, null)
        if (!raw.isNullOrBlank()) {
            decodeHomeSummary(raw, nowEpochMillis)?.let { return it }
        }
        if (raw != null) return null
        val legacyRaw = legacyPrefs.getString(LEGACY_KEY_SNAPSHOT, null)
        if (!legacyRaw.isNullOrBlank()) {
            return decodeLegacyHomeSummary(legacyRaw, nowEpochMillis)
        }
        return null
    }

    fun writeHomeSummaryFast(summary: WeatherHomeSummary.Available?) {
        prefs.edit {
            // 空标记也覆盖旧版摘要，避免删除城市后重启再次显示旧城市。
            putString(KEY_HOME_SUMMARY, summary?.let(::encodeHomeSummary).orEmpty())
        }
    }

    fun readBundle(slotId: String, nowEpochMillis: Long = System.currentTimeMillis()): WeatherBundle? {
        val raw = prefs.getString(bundleKey(slotId), null) ?: return null
        return decodeBundle(raw, nowEpochMillis)
    }

    fun writeEncodedBundle(slotId: String, encoded: String) {
        prefs.edit {
            putString(bundleKey(slotId), encoded)
        }
    }

    fun removeBundle(slotId: String) {
        prefs.edit {
            remove(bundleKey(slotId))
        }
    }

    private fun bundleKey(slotId: String): String = "bundle:$slotId"

    companion object {
        private const val PREFS_NAME = "kiyori_weather_cache_v2"
        private const val KEY_HOME_SUMMARY = "home_summary_v2"
        private const val LEGACY_PREFS_NAME = "kiyori_home_weather"
        private const val LEGACY_KEY_SNAPSHOT = "latest_success"

        internal fun encodeHomeSummary(summary: WeatherHomeSummary.Available): String =
            JsonObject().apply {
                addProperty("schemaVersion", WEATHER_BUNDLE_SCHEMA_VERSION)
                addProperty("cityId", summary.cityId)
                summary.providerId?.let { addProperty("providerId", it) }
                addProperty("cityName", summary.cityName)
                addProperty("temperatureC", summary.temperatureC)
                addProperty("condition", summary.condition.name)
                addProperty("conditionText", summary.conditionText)
                addProperty("isDay", summary.isDay)
                addProperty("observedAtEpochMillis", summary.observedAtEpochMillis)
                addProperty("isCurrentLocation", summary.isCurrentLocation)
                summary.highestAlertSeverity?.let { addProperty("alertSeverity", it.name) }
                summary.aqiValue?.let { addProperty("aqiValue", it) }
                summary.aqiCategory?.let { addProperty("aqiCategory", it) }
            }.toString()

        internal fun decodeHomeSummary(
            json: String,
            nowEpochMillis: Long,
        ): WeatherHomeSummary.Available? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.intOrNull("schemaVersion") != WEATHER_BUNDLE_SCHEMA_VERSION) return null
            val cityName = root.stringOrNull("cityName") ?: return null
            val tempC = root.doubleOrNull("temperatureC")?.takeIf(::isValidWeatherTemperature) ?: return null
            val condition = WeatherCondition.fromNameOrNull(root.stringOrNull("condition")) ?: return null
            val observedAt = root.get("observedAtEpochMillis")?.asLong ?: return null
            if (!WeatherCachePolicy.displayable(observedAt, nowEpochMillis)) return null
            val alertSeverity = root.stringOrNull("alertSeverity")
                ?.let { runCatching { AlertSeverity.valueOf(it) }.getOrNull() }
            WeatherHomeSummary.Available(
                cityId = root.stringOrNull("cityId") ?: WEATHER_AUTO_LOCATION_ID,
                cityName = cityName,
                temperatureC = tempC,
                condition = condition,
                conditionText = root.stringOrNull("conditionText") ?: condition.defaultLabelZh,
                isDay = root.get("isDay")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                observedAtEpochMillis = observedAt,
                isRefreshing = false,
                isStale = !WeatherCachePolicy.fresh(observedAt, nowEpochMillis),
                isCurrentLocation = root.get("isCurrentLocation")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                highestAlertSeverity = alertSeverity,
                aqiValue = root.intOrNull("aqiValue"),
                aqiCategory = root.stringOrNull("aqiCategory"),
                providerId = root.stringOrNull("providerId"),
            )
        }.getOrNull()

        private fun decodeLegacyHomeSummary(
            json: String,
            nowEpochMillis: Long,
        ): WeatherHomeSummary.Available? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.intOrNull("schemaVersion") != 1) return null
            val city = root.stringOrNull("city") ?: return null
            val tempC = root.doubleOrNull("temperatureCelsius")?.takeIf(::isValidWeatherTemperature) ?: return null
            val condition = WeatherCondition.fromLegacyVisualName(root.stringOrNull("visual")) ?: return null
            val observedAt = root.get("observedAtEpochMillis")?.asLong ?: return null
            if (!WeatherCachePolicy.displayable(observedAt, nowEpochMillis)) return null
            val isManual = root.get("isManualLocation")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            WeatherHomeSummary.Available(
                cityId = WEATHER_AUTO_LOCATION_ID,
                cityName = city,
                temperatureC = tempC,
                condition = condition,
                conditionText = condition.defaultLabelZh,
                isDay = true,
                observedAtEpochMillis = observedAt,
                isRefreshing = false,
                isStale = !WeatherCachePolicy.fresh(observedAt, nowEpochMillis),
                isCurrentLocation = !isManual,
            )
        }.getOrNull()

        internal fun encodeBundle(bundle: WeatherBundle): String =
            JsonObject().apply {
                addProperty("schemaVersion", WEATHER_BUNDLE_SCHEMA_VERSION)
                addProperty("fetchedAtEpochMillis", bundle.fetchedAtEpochMillis)
                add("location", WeatherConfigStore.encodeLocation(bundle.location))
                add("current", JsonObject().apply {
                    val c = bundle.current
                    addProperty("temperatureC", c.temperatureC)
                    c.feelsLikeC?.let { addProperty("feelsLikeC", it) }
                    addProperty("condition", c.condition.name)
                    addProperty("conditionText", c.conditionText)
                    addProperty("isDay", c.isDay)
                    c.humidityPercent?.let { addProperty("humidityPercent", it) }
                    c.windSpeedKmh?.let { addProperty("windSpeedKmh", it) }
                    c.windGustKmh?.let { addProperty("windGustKmh", it) }
                    c.windDirectionDegrees?.let { addProperty("windDirectionDegrees", it) }
                    c.windScale?.let { addProperty("windScale", it) }
                    c.pressureHpa?.let { addProperty("pressureHpa", it) }
                    c.visibilityKm?.let { addProperty("visibilityKm", it) }
                    c.cloudCoverPercent?.let { addProperty("cloudCoverPercent", it) }
                    c.dewPointC?.let { addProperty("dewPointC", it) }
                    c.uvIndex?.let { addProperty("uvIndex", it) }
                    c.precipitationMm?.let { addProperty("precipitationMm", it) }
                    c.observedTimeIso?.let { addProperty("observedTimeIso", it) }
                })
                bundle.minutely?.let { m ->
                    add("minutely", JsonObject().apply {
                        addProperty("summary", m.summary)
                        m.updatedTimeIso?.let { addProperty("updatedTimeIso", it) }
                        add("points", JsonArray().apply {
                            m.points.forEach { p ->
                                add(JsonObject().apply {
                                    addProperty("timeIso", p.timeIso)
                                    addProperty("precipMmPerHour", p.precipMmPerHour)
                                    addProperty("type", p.type)
                                })
                            }
                        })
                    })
                }
                add("hourly", JsonArray().apply {
                    bundle.hourly.forEach { h ->
                        add(JsonObject().apply {
                            addProperty("timeIso", h.timeIso)
                            addProperty("temperatureC", h.temperatureC)
                            h.feelsLikeC?.let { addProperty("feelsLikeC", it) }
                            addProperty("condition", h.condition.name)
                            addProperty("conditionText", h.conditionText)
                            addProperty("isDay", h.isDay)
                            h.precipProbabilityPercent?.let { addProperty("precipProbabilityPercent", it) }
                            h.precipMm?.let { addProperty("precipMm", it) }
                            h.windSpeedKmh?.let { addProperty("windSpeedKmh", it) }
                            h.windDirectionDegrees?.let { addProperty("windDirectionDegrees", it) }
                            h.humidityPercent?.let { addProperty("humidityPercent", it) }
                            h.uvIndex?.let { addProperty("uvIndex", it) }
                            h.pressureHpa?.let { addProperty("pressureHpa", it) }
                        })
                    }
                })
                add("daily", JsonArray().apply {
                    bundle.daily.forEach { d ->
                        add(JsonObject().apply {
                            addProperty("date", d.date)
                            addProperty("dayCondition", d.dayCondition.name)
                            addProperty("dayConditionText", d.dayConditionText)
                            d.nightCondition?.let { addProperty("nightCondition", it.name) }
                            d.nightConditionText?.let { addProperty("nightConditionText", it) }
                            addProperty("tempMaxC", d.tempMaxC)
                            addProperty("tempMinC", d.tempMinC)
                            d.precipProbabilityPercent?.let { addProperty("precipProbabilityPercent", it) }
                            d.precipMm?.let { addProperty("precipMm", it) }
                            d.windSpeedKmh?.let { addProperty("windSpeedKmh", it) }
                            d.windDirectionDegrees?.let { addProperty("windDirectionDegrees", it) }
                            d.humidityPercent?.let { addProperty("humidityPercent", it) }
                            d.uvIndexMax?.let { addProperty("uvIndexMax", it) }
                            d.astro?.let { a ->
                                add("astro", JsonObject().apply {
                                    a.sunriseIso?.let { addProperty("sunriseIso", it) }
                                    a.sunsetIso?.let { addProperty("sunsetIso", it) }
                                    a.moonriseIso?.let { addProperty("moonriseIso", it) }
                                    a.moonsetIso?.let { addProperty("moonsetIso", it) }
                                    a.moonPhase?.let { addProperty("moonPhase", it) }
                                })
                            }
                        })
                    }
                })
                bundle.airQuality?.let { aqi ->
                    add("airQuality", JsonObject().apply {
                        addProperty("aqi", aqi.aqi)
                        addProperty("standardCode", aqi.standardCode)
                        addProperty("standardName", aqi.standardName)
                        addProperty("category", aqi.category)
                        aqi.level?.let { addProperty("level", it) }
                        aqi.primaryPollutant?.let { addProperty("primaryPollutant", it) }
                        aqi.healthEffect?.let { addProperty("healthEffect", it) }
                        aqi.generalAdvice?.let { addProperty("generalAdvice", it) }
                        aqi.sensitiveAdvice?.let { addProperty("sensitiveAdvice", it) }
                        addProperty("sourceName", aqi.sourceName)
                        add("pollutants", JsonArray().apply {
                            aqi.pollutants.forEach { p ->
                                add(JsonObject().apply {
                                    addProperty("code", p.code)
                                    addProperty("name", p.name)
                                    addProperty("value", p.value)
                                    addProperty("unit", p.unit)
                                })
                            }
                        })
                        add("stationNames", JsonArray().apply {
                            aqi.stationNames.forEach { add(it) }
                        })
                    })
                }
                add("alerts", JsonArray().apply {
                    bundle.alerts.forEach { a ->
                        add(JsonObject().apply {
                            addProperty("id", a.id)
                            addProperty("title", a.title)
                            addProperty("eventType", a.eventType)
                            addProperty("severity", a.severity.name)
                            addProperty("colorCode", a.colorCode)
                            addProperty("senderName", a.senderName)
                            a.issuedTimeIso?.let { addProperty("issuedTimeIso", it) }
                            a.effectiveTimeIso?.let { addProperty("effectiveTimeIso", it) }
                            a.expireTimeIso?.let { addProperty("expireTimeIso", it) }
                            addProperty("description", a.description)
                            a.instruction?.let { addProperty("instruction", it) }
                        })
                    }
                })
                add("lifeIndices", JsonArray().apply {
                    bundle.lifeIndices.forEach { idx ->
                        add(JsonObject().apply {
                            addProperty("typeId", idx.typeId)
                            addProperty("name", idx.name)
                            addProperty("level", idx.level)
                            addProperty("category", idx.category)
                            addProperty("text", idx.text)
                            addProperty("date", idx.date)
                        })
                    }
                })
                add("attribution", JsonObject().apply {
                    val attr = bundle.attribution
                    addProperty("primaryProviderId", attr.primaryProviderId)
                    addProperty("primaryProviderName", attr.primaryProviderName)
                    addProperty("providerUrl", attr.providerUrl)
                    addProperty("licenseNotice", attr.licenseNotice)
                    addProperty("locationSource", attr.locationSource)
                    add("sectionSources", JsonObject().apply {
                        attr.sectionSources.forEach { (k, v) -> addProperty(k, v) }
                    })
                    add("sectionWarnings", JsonObject().apply {
                        attr.sectionWarnings.forEach { (k, v) -> addProperty(k, v) }
                    })
                })
            }.toString()

        internal fun decodeBundle(
            json: String,
            nowEpochMillis: Long = System.currentTimeMillis(),
        ): WeatherBundle? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.intOrNull("schemaVersion") != WEATHER_BUNDLE_SCHEMA_VERSION) return null
            val fetchedAt = root.get("fetchedAtEpochMillis")?.asLong ?: return null
            if (!WeatherCachePolicy.displayable(fetchedAt, nowEpochMillis)) return null
            val location = root.getAsJsonObject("location")?.let(WeatherConfigStore::decodeLocation) ?: return null
            val cObj = root.getAsJsonObject("current") ?: return null
            val tempC = cObj.doubleOrNull("temperatureC")?.takeIf(::isValidWeatherTemperature) ?: return null
            val cond = WeatherCondition.fromNameOrNull(cObj.stringOrNull("condition")) ?: return null
            val current = CurrentWeather(
                temperatureC = tempC,
                feelsLikeC = cObj.doubleOrNull("feelsLikeC"),
                condition = cond,
                conditionText = cObj.stringOrNull("conditionText") ?: cond.defaultLabelZh,
                isDay = cObj.get("isDay")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                humidityPercent = cObj.intOrNull("humidityPercent"),
                windSpeedKmh = cObj.doubleOrNull("windSpeedKmh"),
                windGustKmh = cObj.doubleOrNull("windGustKmh"),
                windDirectionDegrees = cObj.intOrNull("windDirectionDegrees"),
                windScale = cObj.intOrNull("windScale"),
                pressureHpa = cObj.doubleOrNull("pressureHpa"),
                visibilityKm = cObj.doubleOrNull("visibilityKm"),
                cloudCoverPercent = cObj.intOrNull("cloudCoverPercent"),
                dewPointC = cObj.doubleOrNull("dewPointC"),
                uvIndex = cObj.doubleOrNull("uvIndex"),
                precipitationMm = cObj.doubleOrNull("precipitationMm"),
                observedTimeIso = cObj.stringOrNull("observedTimeIso"),
            )

            val minutely = root.getAsJsonObject("minutely")?.let { m ->
                val points = m.getAsJsonArray("points")?.mapNotNull { elem ->
                    if (!elem.isJsonObject) return@mapNotNull null
                    val p = elem.asJsonObject
                    val t = p.stringOrNull("timeIso") ?: return@mapNotNull null
                    MinutelyPoint(
                        timeIso = t,
                        precipMmPerHour = p.doubleOrNull("precipMmPerHour") ?: return@mapNotNull null,
                        type = p.stringOrNull("type") ?: "rain",
                    )
                }.orEmpty()
                WeatherPrecipitation.forecast(
                    summary = m.stringOrNull("summary"),
                    points = points,
                    updatedTimeIso = m.stringOrNull("updatedTimeIso"),
                )
            }

            val hourly = root.getAsJsonArray("hourly")?.mapNotNull { elem ->
                val h = elem.asJsonObject
                val t = h.stringOrNull("timeIso") ?: return@mapNotNull null
                val temp = h.doubleOrNull("temperatureC")?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                val c = WeatherCondition.fromNameOrNull(h.stringOrNull("condition")) ?: WeatherCondition.PARTLY_CLOUDY
                HourlyForecastItem(
                    timeIso = t,
                    temperatureC = temp,
                    feelsLikeC = h.doubleOrNull("feelsLikeC"),
                    condition = c,
                    conditionText = h.stringOrNull("conditionText") ?: c.defaultLabelZh,
                    isDay = h.get("isDay")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                    precipProbabilityPercent = h.intOrNull("precipProbabilityPercent"),
                    precipMm = h.doubleOrNull("precipMm"),
                    windSpeedKmh = h.doubleOrNull("windSpeedKmh"),
                    windDirectionDegrees = h.intOrNull("windDirectionDegrees"),
                    humidityPercent = h.intOrNull("humidityPercent"),
                    uvIndex = h.doubleOrNull("uvIndex"),
                    pressureHpa = h.doubleOrNull("pressureHpa"),
                )
            }.orEmpty()

            val daily = root.getAsJsonArray("daily")?.mapNotNull { elem ->
                val d = elem.asJsonObject
                val date = d.stringOrNull("date") ?: return@mapNotNull null
                val maxT = d.doubleOrNull("tempMaxC")?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                val minT = d.doubleOrNull("tempMinC")?.takeIf(::isValidWeatherTemperature) ?: return@mapNotNull null
                val dayC = WeatherCondition.fromNameOrNull(d.stringOrNull("dayCondition")) ?: WeatherCondition.PARTLY_CLOUDY
                val nightC = WeatherCondition.fromNameOrNull(d.stringOrNull("nightCondition"))
                val astro = d.getAsJsonObject("astro")?.let { a ->
                    AstroInfo(
                        sunriseIso = a.stringOrNull("sunriseIso"),
                        sunsetIso = a.stringOrNull("sunsetIso"),
                        moonriseIso = a.stringOrNull("moonriseIso"),
                        moonsetIso = a.stringOrNull("moonsetIso"),
                        moonPhase = a.stringOrNull("moonPhase"),
                    )
                }
                DailyForecastItem(
                    date = date,
                    dayCondition = dayC,
                    dayConditionText = d.stringOrNull("dayConditionText") ?: dayC.defaultLabelZh,
                    nightCondition = nightC,
                    nightConditionText = d.stringOrNull("nightConditionText"),
                    tempMaxC = maxT,
                    tempMinC = minT,
                    precipProbabilityPercent = d.intOrNull("precipProbabilityPercent"),
                    precipMm = d.doubleOrNull("precipMm"),
                    windSpeedKmh = d.doubleOrNull("windSpeedKmh"),
                    windDirectionDegrees = d.intOrNull("windDirectionDegrees"),
                    humidityPercent = d.intOrNull("humidityPercent"),
                    uvIndexMax = d.doubleOrNull("uvIndexMax"),
                    astro = astro,
                )
            }.orEmpty()

            val airQuality = root.getAsJsonObject("airQuality")?.let { aqiObj ->
                val aqi = aqiObj.intOrNull("aqi") ?: return@let null
                val pollutants = aqiObj.getAsJsonArray("pollutants")?.mapNotNull { elem ->
                    val p = elem.asJsonObject
                    val code = p.stringOrNull("code") ?: return@mapNotNull null
                    val name = p.stringOrNull("name") ?: code
                    val value = p.doubleOrNull("value") ?: return@mapNotNull null
                    AirPollutant(code, name, value, p.stringOrNull("unit").orEmpty())
                }.orEmpty()
                val stations = aqiObj.getAsJsonArray("stationNames")?.mapNotNull {
                    it.takeIf { e -> e.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
                }.orEmpty()
                AirQualityInfo(
                    aqi = aqi,
                    standardCode = aqiObj.stringOrNull("standardCode").orEmpty(),
                    standardName = aqiObj.stringOrNull("standardName").orEmpty(),
                    category = aqiObj.stringOrNull("category").orEmpty(),
                    level = aqiObj.intOrNull("level"),
                    primaryPollutant = aqiObj.stringOrNull("primaryPollutant"),
                    healthEffect = aqiObj.stringOrNull("healthEffect"),
                    generalAdvice = aqiObj.stringOrNull("generalAdvice"),
                    sensitiveAdvice = aqiObj.stringOrNull("sensitiveAdvice"),
                    pollutants = pollutants,
                    stationNames = stations,
                    sourceName = aqiObj.stringOrNull("sourceName").orEmpty(),
                )
            }

            val alerts = root.getAsJsonArray("alerts")?.mapNotNull { elem ->
                val a = elem.asJsonObject
                val title = a.stringOrNull("title") ?: return@mapNotNull null
                val sev = a.stringOrNull("severity")?.let { runCatching { AlertSeverity.valueOf(it) }.getOrNull() }
                    ?: AlertSeverity.UNKNOWN
                WeatherAlert(
                    id = a.stringOrNull("id") ?: title.hashCode().toString(),
                    title = title,
                    eventType = a.stringOrNull("eventType").orEmpty(),
                    severity = sev,
                    colorCode = a.stringOrNull("colorCode").orEmpty(),
                    senderName = a.stringOrNull("senderName").orEmpty(),
                    issuedTimeIso = a.stringOrNull("issuedTimeIso"),
                    effectiveTimeIso = a.stringOrNull("effectiveTimeIso"),
                    expireTimeIso = a.stringOrNull("expireTimeIso"),
                    description = a.stringOrNull("description").orEmpty(),
                    instruction = a.stringOrNull("instruction"),
                )
            }.orEmpty()

            val indices = root.getAsJsonArray("lifeIndices")?.mapNotNull { elem ->
                val idx = elem.asJsonObject
                val typeId = idx.stringOrNull("typeId") ?: return@mapNotNull null
                val name = idx.stringOrNull("name") ?: return@mapNotNull null
                LifeIndex(
                    typeId = typeId,
                    name = name,
                    level = idx.stringOrNull("level").orEmpty(),
                    category = idx.stringOrNull("category").orEmpty(),
                    text = idx.stringOrNull("text").orEmpty(),
                    date = idx.stringOrNull("date").orEmpty(),
                )
            }.orEmpty()

            val attrObj = root.getAsJsonObject("attribution")
            val sectionSources = linkedMapOf<String, String>()
            attrObj?.getAsJsonObject("sectionSources")?.entrySet()?.forEach { (k, v) ->
                if (v.isJsonPrimitive) sectionSources[k] = v.asString
            }
            val sectionWarnings = linkedMapOf<String, String>()
            attrObj?.getAsJsonObject("sectionWarnings")?.entrySet()?.forEach { (k, v) ->
                if (v.isJsonPrimitive) sectionWarnings[k] = v.asString
            }
            val attribution = WeatherAttribution(
                primaryProviderId = attrObj?.stringOrNull("primaryProviderId") ?: "open_meteo",
                primaryProviderName = attrObj?.stringOrNull("primaryProviderName") ?: "Open-Meteo",
                providerUrl = attrObj?.stringOrNull("providerUrl").orEmpty(),
                licenseNotice = attrObj?.stringOrNull("licenseNotice").orEmpty(),
                locationSource = attrObj?.stringOrNull("locationSource").orEmpty(),
                sectionSources = sectionSources,
                sectionWarnings = sectionWarnings,
            )

            WeatherBundle(
                location = location,
                current = current,
                minutely = minutely,
                hourly = hourly,
                daily = daily,
                airQuality = airQuality,
                alerts = alerts,
                lifeIndices = indices,
                attribution = attribution,
                fetchedAtEpochMillis = fetchedAt,
            )
        }.getOrNull()
    }
}
