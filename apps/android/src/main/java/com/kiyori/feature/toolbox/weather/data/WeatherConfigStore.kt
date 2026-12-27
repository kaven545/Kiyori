package com.kiyori.feature.toolbox.weather.data

import android.content.Context
import androidx.core.content.edit
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kiyori.data.preferences.EnvPreferences
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherHostPolicy
import com.kiyori.feature.toolbox.weather.data.provider.doubleOrNull
import com.kiyori.feature.toolbox.weather.data.provider.stringOrNull
import com.kiyori.feature.toolbox.weather.domain.PressureUnit
import com.kiyori.feature.toolbox.weather.domain.QWeatherCredentialStatus
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WeatherConfig
import com.kiyori.feature.toolbox.weather.domain.WeatherCoordinates
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit

/** 只随本次调用持有，不进入状态流、缓存或诊断。 */
internal class QWeatherSnapshot(
    val host: String?,
    val apiKey: String?,
    val defaultCity: String? = null,
    val generation: Long = 0L,
) {
    fun status(): QWeatherCredentialStatus {
        val rawHost = host.orEmpty().trim()
        val normalizedHost = QWeatherHostPolicy.normalizeAndValidateHost(rawHost)
        val rawKey = apiKey.orEmpty().trim()
        return QWeatherCredentialStatus(
            apiHost = normalizedHost ?: rawHost,
            hasApiKey = rawKey.isNotEmpty(),
            maskedKeyPreview = QWeatherHostPolicy.maskApiKey(rawKey),
            defaultCity = defaultCity.orEmpty().trim(),
            hostValid = normalizedHost != null,
        )
    }
}

/**
 * 天气配置存储：
 * - 城市列表、单位与数据源策略存入 `kiyori_weather_v2`；
 * - 和风天气凭据严格委托唯一真相源 `EnvPreferences`（原子读写 QWEATHER_API_HOST / QWEATHER_API_KEY / QWEATHER_DEFAULT_CITY）；
 * - 首次启动自动平滑迁移旧版 `kiyori_home_weather` 中的手动城市、收藏城市与温度单位。
 */
internal class WeatherConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    private val envPreferences = EnvPreferences.getInstance(appContext)

    fun loadConfig(): WeatherConfig {
        val raw = prefs.getString(KEY_CONFIG, null)
        if (!raw.isNullOrBlank()) {
            return decodeConfig(raw)
        }
        val migrated = migrateLegacyConfig(legacyPrefs.getString(LEGACY_KEY_CONFIG, null))
        if (migrated != null) {
            saveConfig(migrated)
            return migrated
        }
        return WeatherConfig()
    }

    fun saveConfig(config: WeatherConfig) {
        prefs.edit {
            putString(KEY_CONFIG, encodeConfig(config))
        }
    }

    fun <T> withQWeatherSnapshot(use: (QWeatherSnapshot) -> T): T =
        envPreferences.withEnvSnapshot(QWEATHER_KEYS) { values, generation ->
            use(QWeatherSnapshot(
                values[ENV_QWEATHER_API_HOST], values[ENV_QWEATHER_API_KEY],
                values[ENV_QWEATHER_DEFAULT_CITY], generation,
            ))
        }

    fun readQWeatherSnapshot(): QWeatherSnapshot = withQWeatherSnapshot { it }

    fun readQWeatherStatus(): QWeatherCredentialStatus = readQWeatherSnapshot().status()

    /** 原子提交和风天气配置到 EnvPreferences；若 apiKey 为 null 则保留既有 Key（支持只改 Host/默认城市）。 */
    fun saveQWeatherConfig(
        apiHost: String,
        apiKey: String?,
        defaultCity: String,
    ) {
        val updates = linkedMapOf<String, String>()
        val cleanHost = QWeatherHostPolicy.normalizeAndValidateHost(apiHost) ?: apiHost.trim()
        updates[ENV_QWEATHER_API_HOST] = cleanHost
        if (apiKey != null) {
            updates[ENV_QWEATHER_API_KEY] = apiKey.trim()
        }
        updates[ENV_QWEATHER_DEFAULT_CITY] = defaultCity.trim()
        envPreferences.updateEnvs(updates)
    }

    fun clearQWeatherConfig() {
        envPreferences.updateEnvs(
            mapOf(
                ENV_QWEATHER_API_HOST to "",
                ENV_QWEATHER_API_KEY to "",
                ENV_QWEATHER_DEFAULT_CITY to "",
            ),
        )
    }

    companion object {
        private const val PREFS_NAME = "kiyori_weather_v2"
        private const val KEY_CONFIG = "config_json"
        private const val LEGACY_PREFS_NAME = "kiyori_home_weather"
        private const val LEGACY_KEY_CONFIG = "weather_config"

        const val ENV_QWEATHER_API_HOST = "QWEATHER_API_HOST"
        const val ENV_QWEATHER_API_KEY = "QWEATHER_API_KEY"
        const val ENV_QWEATHER_DEFAULT_CITY = "QWEATHER_DEFAULT_CITY"
        private val QWEATHER_KEYS = setOf(ENV_QWEATHER_API_HOST, ENV_QWEATHER_API_KEY, ENV_QWEATHER_DEFAULT_CITY)

        internal fun encodeConfig(config: WeatherConfig): String =
            JsonObject().apply {
                addProperty("version", 2)
                addProperty("useAutoLocation", config.useAutoLocation)
                config.activeCityId?.let { addProperty("activeCityId", it) }
                addProperty("sourceMode", config.sourceMode.name)
                addProperty("temperatureUnit", config.temperatureUnit.name)
                addProperty("windSpeedUnit", config.windSpeedUnit.name)
                addProperty("pressureUnit", config.pressureUnit.name)
                add("savedCities", JsonArray().apply {
                    config.savedCities.forEach { city -> add(encodeLocation(city)) }
                })
            }.toString()

        internal fun decodeConfig(json: String?): WeatherConfig {
            if (json.isNullOrBlank()) return WeatherConfig()
            return runCatching {
                val root = JsonParser.parseString(json).asJsonObject
                val useAuto = root.get("useAutoLocation")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
                val activeCityId = root.stringOrNull("activeCityId")
                val sourceMode = root.stringOrNull("sourceMode")
                    ?.let { runCatching { WeatherSourceMode.valueOf(it) }.getOrNull() }
                    ?: WeatherSourceMode.SMART_AUTO
                val tempUnit = root.stringOrNull("temperatureUnit")
                    ?.let { runCatching { TemperatureUnit.valueOf(it) }.getOrNull() }
                    ?: TemperatureUnit.CELSIUS
                val windUnit = root.stringOrNull("windSpeedUnit")
                    ?.let { runCatching { WindSpeedUnit.valueOf(it) }.getOrNull() }
                    ?: WindSpeedUnit.KMH
                val pressureUnit = root.stringOrNull("pressureUnit")
                    ?.let { runCatching { PressureUnit.valueOf(it) }.getOrNull() }
                    ?: PressureUnit.HPA
                val cities = root.getAsJsonArray("savedCities")?.mapNotNull { elem ->
                    elem.takeIf { it.isJsonObject }?.asJsonObject?.let(::decodeLocation)
                }.orEmpty().filterNot { it.isCurrentLocation || it.id == WEATHER_AUTO_LOCATION_ID }
                    .distinctBy { it.id }
                WeatherConfig(
                    useAutoLocation = useAuto || cities.isEmpty(),
                    savedCities = cities,
                    activeCityId = activeCityId,
                    sourceMode = sourceMode,
                    temperatureUnit = tempUnit,
                    windSpeedUnit = windUnit,
                    pressureUnit = pressureUnit,
                )
            }.getOrDefault(WeatherConfig())
        }

        internal fun migrateLegacyConfig(legacyJson: String?): WeatherConfig? {
            if (legacyJson.isNullOrBlank()) return null
            return runCatching {
                val root = JsonParser.parseString(legacyJson).asJsonObject
                val mode = root.stringOrNull("mode")
                val useFahrenheit = root.get("useFahrenheit")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                val manualCity = root.getAsJsonObject("manualCity")?.let(::decodeLegacyPreset)
                val saved = root.getAsJsonArray("savedCities")
                    ?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject?.let(::decodeLegacyPreset) }
                    .orEmpty()
                val allCities = buildList {
                    if (manualCity != null) add(manualCity)
                    saved.forEach { city ->
                        if (none { it.isSamePlaceAs(city) }) add(city)
                    }
                }
                val isManual = mode == "MANUAL" && manualCity != null
                WeatherConfig(
                    useAutoLocation = !isManual,
                    savedCities = allCities,
                    activeCityId = if (isManual) manualCity.id else WEATHER_AUTO_LOCATION_ID,
                    temperatureUnit = if (useFahrenheit) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS,
                )
            }.getOrNull()
        }

        private fun decodeLegacyPreset(obj: JsonObject): WeatherLocation? {
            val name = obj.stringOrNull("name") ?: return null
            val lat = obj.doubleOrNull("latitude") ?: return null
            val lon = obj.doubleOrNull("longitude") ?: return null
            if (!WeatherCoordinates(lat, lon).isValid()) return null
            return WeatherLocation(
                id = WeatherLocation.manualId(lat, lon),
                name = name,
                admin = obj.stringOrNull("admin").orEmpty(),
                country = obj.stringOrNull("country").orEmpty(),
                latitude = lat,
                longitude = lon,
                isCurrentLocation = false,
            )
        }

        internal fun encodeLocation(location: WeatherLocation): JsonObject =
            JsonObject().apply {
                addProperty("id", location.id)
                addProperty("name", location.name)
                addProperty("admin", location.admin)
                addProperty("country", location.country)
                addProperty("latitude", location.latitude)
                addProperty("longitude", location.longitude)
                addProperty("timezone", location.timezone)
                addProperty("isCurrentLocation", location.isCurrentLocation)
                location.qweatherLocationId?.let { addProperty("qweatherLocationId", it) }
            }

        internal fun decodeLocation(obj: JsonObject): WeatherLocation? {
            val name = obj.stringOrNull("name") ?: return null
            val lat = obj.doubleOrNull("latitude") ?: return null
            val lon = obj.doubleOrNull("longitude") ?: return null
            if (!WeatherCoordinates(lat, lon).isValid()) return null
            val isCurrent = obj.get("isCurrentLocation")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            val qwId = obj.stringOrNull("qweatherLocationId")
            val id = obj.stringOrNull("id") ?: if (isCurrent) WEATHER_AUTO_LOCATION_ID else WeatherLocation.manualId(lat, lon, qwId)
            return WeatherLocation(
                id = id,
                name = name,
                admin = obj.stringOrNull("admin").orEmpty(),
                country = obj.stringOrNull("country").orEmpty(),
                latitude = lat,
                longitude = lon,
                timezone = obj.stringOrNull("timezone").orEmpty(),
                isCurrentLocation = isCurrent,
                qweatherLocationId = qwId,
            )
        }
    }
}
