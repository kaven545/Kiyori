package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.data.WeatherRepository
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.domain.AirQualityInfo
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.LifeIndex
import com.kiyori.feature.toolbox.weather.domain.MinutelyPrecipitation
import com.kiyori.feature.toolbox.weather.domain.WeatherAlert
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCityPolicy
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * 原生统一天气 AI 工具适配器（注册名 `weather_service`）：
 * - 直接复用唯一状态所有者 [WeatherRepository]，与工具箱「天气」及首页胶囊共用缓存、定位、网络代理与和风凭据；
 * - 未配置和风天气时零配置直走 Open-Meteo / MET Norway，已配置时无感升级为和风官方 v1/v7 全套能力；
 * - 所有数值均已归一化（湿度 0..100%、风速 km/h + m/s + 蒲福风级 + 中文风向、能见度 km），并附简明中文摘要；
 * - 严禁向 AI 暴露任何 API Key 明文。
 */
class StandardWeatherTools(context: Context) {
    private val appContext = context.applicationContext

    suspend fun execute(tool: AITool): ToolResult {
        val repository = WeatherRepository.getInstance(appContext)
        return try {
            val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
            if (raw.length !in 2..16_384) {
                return failure(tool, "INVALID_ARGUMENT: request 必须是有界 JSON 对象")
            }
            val request = try {
                JSONObject(raw)
            } catch (_: Exception) {
                return failure(tool, "INVALID_ARGUMENT: request 必须是合法 JSON 对象")
            }
            val action = request.optString("action").trim()
            if (action.isEmpty()) {
                return failure(tool, "INVALID_ARGUMENT: 缺少 action 参数")
            }

            val payload = withTimeoutOrNull(30_000L) {
                dispatch(action, request, repository)
            } ?: return failure(tool, "TIMEOUT: 天气查询超时，请检查网络连接后重试")

            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(payload.put("schema_version", 2).put("action", action).toString()),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: WeatherProviderException) {
            val safe = WeatherHttpClient.redactSecret(error.message, null)
            failure(tool, "${error.reason.name}: $safe")
        } catch (error: IllegalArgumentException) {
            failure(tool, "INVALID_ARGUMENT: ${error.message.orEmpty()}")
        } catch (error: Exception) {
            val safe = WeatherHttpClient.redactSecret(error.message, null)
            failure(tool, "WEATHER_ERROR: 天气查询失败：$safe")
        }
    }

    private suspend fun dispatch(
        action: String,
        input: JSONObject,
        repository: WeatherRepository,
    ): JSONObject {
        val city = input.optString("city").trim().takeIf { it.isNotEmpty() }
        val forceRefresh = input.optBoolean("force_refresh", false)

        return when (action) {
            "status", "capabilities" -> buildStatus(repository)

            "search_city" -> {
                val query = input.optString("query").trim()
                require(query.isNotEmpty()) { "query 必须是非空字符串" }
                val adm = input.optString("adm").trim().takeIf { it.isNotEmpty() }
                val limit = input.weatherInteger("limit", 10, 1..20)
                val matches = repository.searchCities(query, adm).take(limit)
                JSONObject()
                    .put("query", query)
                    .put("count", matches.size)
                    .put("locations", JSONArray(matches.map(::locationToJson)))
                    .put("provider", providerMeta(repository))
            }

            "current" -> {
                val bundle = repository.fetchBundleForAi(city, forceRefresh = forceRefresh, hourlyHours = 24, dailyDays = 3)
                JSONObject()
                    .put("location", locationToJson(bundle.location))
                    .put("current", currentToJson(bundle.current))
                    .put("todayHighC", bundle.todayHighC ?: JSONObject.NULL)
                    .put("todayLowC", bundle.todayLowC ?: JSONObject.NULL)
                    .put("summaryZh", buildCurrentSummaryZh(bundle))
                    .put("provider", bundleProviderJson(bundle))
                    .put("fetchedAtEpochMillis", bundle.fetchedAtEpochMillis)
            }

            "hourly" -> {
                val hours = input.weatherInteger("hours", 24, 1..240)
                val (loc, items) = repository.fetchHourlyForAi(city, hours)
                JSONObject()
                    .put("location", locationToJson(loc))
                    .put("requestedHours", hours)
                    .put("returnedHours", items.size)
                    .put("rainSummaryZh", buildHourlyRainSummaryZh(items.take(24)))
                    .put("hours", JSONArray(items.map(::hourlyToJson)))
                    .put("provider", providerMeta(repository))
            }

            "daily", "forecast" -> {
                val days = input.weatherInteger("days", 7, 1..30)
                val (loc, items, apiVer) = repository.fetchDailyForAi(city, days)
                JSONObject()
                    .put("location", locationToJson(loc))
                    .put("requestedDays", days)
                    .put("returnedDays", items.size)
                    .put("apiVersion", apiVer)
                    .apply {
                        if (apiVer == "v7") {
                            put("deprecation", "和风城市天气 v7 接口将于 2027-06-01 停服；v1 每日预报最多 10 日。")
                        }
                    }
                    .put("days", JSONArray(items.map(::dailyToJson)))
                    .put("provider", providerMeta(repository))
            }

            "air_quality" -> {
                val period = input.optString("period", "current").trim().lowercase(Locale.ROOT)
                require(period in setOf("current", "hourly", "daily")) { "period 只能是 current、hourly 或 daily" }
                val (loc, parsed, rawObj) = repository.fetchAirQualityForAi(city, period)
                JSONObject()
                    .put("location", locationToJson(loc))
                    .put("period", period)
                    .apply {
                        if (parsed != null) put("airQuality", airQualityToJson(parsed))
                        else if (rawObj != null) put("airQuality", JSONObject(rawObj.toString()))
                        else put("airQuality", JSONObject.NULL)
                    }
                    .put("provider", providerMeta(repository))
            }

            "alerts" -> {
                val (loc, alerts) = repository.fetchAlertsForAi(city)
                JSONObject()
                    .put("location", locationToJson(loc))
                    .put("available", true)
                    .put("noActiveAlerts", alerts.isEmpty())
                    .put("count", alerts.size)
                    .put("alerts", JSONArray(alerts.map(::alertToJson)))
                    .put("provider", providerMeta(repository))
            }

            "indices" -> {
                val days = input.weatherInteger("days", 1, 1..3)
                require(days == 1 || days == 3) { "days 只能是 1 或 3" }
                val typesRaw = input.optString("types", "1,2,3,5,8,9").trim().ifEmpty { "1,2,3,5,8,9" }
                val types = validateIndexTypes(typesRaw)
                val (loc, items) = repository.fetchIndicesForAi(city, days, types)
                JSONObject()
                    .put("location", locationToJson(loc))
                    .put("days", days)
                    .put("types", types)
                    .put("indices", JSONArray(items.map(::indexToJson)))
                    .put("provider", providerMeta(repository))
            }

            "minutely" -> {
                val (loc, minutely) = repository.fetchMinutelyForAi(city)
                JSONObject()
                    .put("location", locationToJson(loc))
                    .put("minutely", minutelyToJson(minutely))
                    .put("provider", providerMeta(repository))
            }

            "full_report" -> {
                val days = input.weatherInteger("days", 5, 1..10)
                val hours = input.weatherInteger("hours", 24, 1..48)
                val bundle = repository.fetchBundleForAi(
                    cityInput = city,
                    forceRefresh = forceRefresh,
                    hourlyHours = hours,
                    dailyDays = days,
                )
                buildFullReportJson(bundle, days, hours)
            }

            "manage_cities" -> handleManageCities(input, repository)

            "test" -> {
                val status = repository.getQWeatherStatusSnapshot()
                val qwResult = if (status.isReady) repository.testQWeatherConnection() else null
                JSONObject()
                    .put("sourceMode", repository.workspaceState.value.config.sourceMode.name)
                    .put("qweatherConfigured", status.isReady)
                    .put("qweatherHost", status.apiHost.ifBlank { JSONObject.NULL })
                    .put("qweatherHostValid", status.hostValid)
                    .put("qweatherKeyConfigured", status.hasApiKey)
                    .put("freeSourceReady", true)
                    .apply {
                        if (qwResult != null) {
                            put("qweatherTest", JSONObject()
                                .put("success", qwResult.success)
                                .put("latencyMs", qwResult.latencyMs)
                                .put("city", qwResult.cityName ?: JSONObject.NULL)
                                .put("temperatureC", qwResult.temperatureC ?: JSONObject.NULL)
                                .put("conditionText", qwResult.conditionText ?: JSONObject.NULL)
                                .put("message", qwResult.message))
                        } else {
                            put("message", "未配置和风天气凭据；当前免费气象源（Open-Meteo + MET Norway）开箱即用，也可在「工具箱 → 天气 → 设置」中配置和风专属 Host 与 Key。")
                        }
                    }
            }

            else -> throw IllegalArgumentException("未知天气操作：$action")
        }
    }

    private fun buildStatus(repository: WeatherRepository): JSONObject {
        val state = repository.workspaceState.value
        val qw = repository.getQWeatherStatusSnapshot()
        val activeBundle = state.activeSlot?.bundle
        return JSONObject()
            .put("sourceMode", state.config.sourceMode.name)
            .put("temperatureUnit", state.config.temperatureUnit.symbol)
            .put("qweatherConfigured", qw.isReady)
            .put("qweatherHost", qw.apiHost.ifBlank { JSONObject.NULL })
            .put("defaultCity", qw.defaultCity.ifBlank { JSONObject.NULL })
            .put("useAutoLocation", state.config.useAutoLocation)
            .put("activeSlotId", state.activeSlotId ?: JSONObject.NULL)
            .put("savedCities", JSONArray(state.config.savedCities.map(::locationToJson)))
            .put("cachedPrimarySummary", activeBundle?.let(::buildCurrentSummaryZh) ?: JSONObject.NULL)
            .put("supportedActions", JSONArray(listOf(
                "status", "search_city", "current", "hourly", "daily",
                "air_quality", "alerts", "indices", "minutely",
                "full_report", "manage_cities", "test",
            )))
    }

    private suspend fun handleManageCities(
        input: JSONObject,
        repository: WeatherRepository,
    ): JSONObject {
        val command = input.optString("command", "list").trim().lowercase(Locale.ROOT)
        val state = repository.workspaceState.value
        return when (command) {
            "list" -> JSONObject()
                .put("useAutoLocation", state.config.useAutoLocation)
                .put("activeSlotId", state.activeSlotId ?: JSONObject.NULL)
                .put("savedCities", JSONArray(state.config.savedCities.map(::locationToJson)))

            "add" -> {
                val targetName = input.optString("city").trim()
                require(targetName.isNotEmpty()) { "add 操作需要 city 参数" }
                val loc = repository.resolveLocationForAi(targetName)
                withContext(Dispatchers.Main.immediate) {
                    val before = repository.workspaceState.value.config.savedCities
                    val slotId = repository.addAndSelectCity(loc)
                    val saved = repository.workspaceState.value.config.savedCities.first { it.id == slotId }
                    val created = before.none { it.id == slotId }
                    JSONObject()
                        .put("command", "add")
                        .put("slotId", slotId)
                        .put("created", created)
                        .put("addedCity", locationToJson(saved))
                        .put("message", if (created) "已添加并切换到「${saved.name}」" else "已切换到已保存的「${saved.name}」")
                }
            }

            "select", "remove" -> withContext(Dispatchers.Main.immediate) {
                // 读取最新列表与变更在同一次主线程调度内完成，防止搜索期间列表发生变化。
                val match = WeatherCityPolicy.savedTarget(
                    repository.workspaceState.value.config.savedCities, input.optString("city"),
                )
                val select = command == "select"
                if (select) repository.selectActiveSlot(match.id) else repository.removeCity(match.id)
                JSONObject()
                    .put("command", command)
                    .put(if (select) "selectedCity" else "removedCity", locationToJson(match))
                    .put("message", if (select) "已切换当前天气城市为「${match.name}」" else "已从天气城市列表移除「${match.name}」")
            }

            else -> throw IllegalArgumentException("manage_cities 的 command 只能是 list、add、select 或 remove")
        }
    }

    private fun buildFullReportJson(
        bundle: WeatherBundle,
        days: Int,
        hours: Int,
    ): JSONObject {
        val sections = JSONObject()
            .put("current", currentToJson(bundle.current))
            .put("hourly", JSONArray(bundle.hourly.take(hours).map(::hourlyToJson)))
            .put("daily", JSONArray(bundle.daily.take(days).map(::dailyToJson)))
            .put("alerts", JSONObject()
                .put("available", bundle.alertsAvailable)
                .put("noActiveAlerts", if (bundle.alertsAvailable) bundle.alerts.isEmpty() else JSONObject.NULL)
                .put("items", JSONArray(bundle.alerts.map(::alertToJson))))

        bundle.airQuality?.let { sections.put("airQuality", airQualityToJson(it)) }
        bundle.minutely?.let { sections.put("minutely", minutelyToJson(it)) }
        if (bundle.lifeIndices.isNotEmpty()) {
            sections.put("indices", JSONArray(bundle.lifeIndices.map(::indexToJson)))
        }

        val failures = JSONObject()
        bundle.attribution.sectionWarnings.forEach { (k, v) -> failures.put(k, v) }

        return JSONObject()
            .put("location", locationToJson(bundle.location))
            .put("summaryZh", buildFullBriefingZh(bundle))
            .put("rainSummaryZh", bundle.minutely?.summary ?: buildHourlyRainSummaryZh(bundle.hourly.take(24)))
            .put("sections", sections)
            .put("failures", failures)
            .put("partial", bundle.attribution.sectionWarnings.isNotEmpty())
            .put("provider", bundleProviderJson(bundle))
            .put("fetchedAtEpochMillis", bundle.fetchedAtEpochMillis)
            .put("notice", "预警以发布机构原文为准；部分扩展字段取决于当前生效数据源与地区覆盖。")
    }

    private fun buildCurrentSummaryZh(bundle: WeatherBundle): String {
        val c = bundle.current
        return buildString {
            append("${bundle.location.name}当前${c.conditionText}，气温 ${c.temperatureC.roundToInt()}°C")
            c.feelsLikeC?.let { append("（体感 ${it.roundToInt()}°C）") }
            val low = bundle.todayLowC
            val high = bundle.todayHighC
            if (low != null && high != null) {
                append("，今日 ${low.roundToInt()}°C ~ ${high.roundToInt()}°C")
            }
            c.humidityPercent?.let { append("，湿度 $it%") }
            c.windSpeedKmh?.let {
                val scale = c.windScale ?: WeatherUnits.kmhToBeaufort(it)
                append("，${WeatherUnits.shortCompassZh(c.windDirectionDegrees)} ${scale}级")
            }
            bundle.airQuality?.let { append("，空气质量${it.category}（AQI ${it.aqi}）") }
        }
    }

    private fun buildFullBriefingZh(bundle: WeatherBundle): String = buildString {
        append(buildCurrentSummaryZh(bundle))
        if (bundle.alerts.isNotEmpty()) {
            append("；【有效预警】${bundle.alerts.joinToString("、") { it.title }}")
        }
        bundle.minutely?.summary?.takeIf { it.isNotBlank() }?.let {
            append("；未来 2 小时：$it")
        }
        val tomorrow = bundle.dayAtOffset(1)
        if (tomorrow != null) {
            append("；明天${tomorrow.dayConditionText} ${tomorrow.tempMinC.roundToInt()}°C ~ ${tomorrow.tempMaxC.roundToInt()}°C")
        }
    }

    private fun buildHourlyRainSummaryZh(hours: List<HourlyForecastItem>): String {
        if (hours.isEmpty()) return "暂无逐小时预报，无法判断降水"
        val rainy = hours.filter { (it.precipProbabilityPercent ?: 0) >= 30 || (it.precipMm ?: 0.0) > 0.1 || it.condition.isPrecipitation }
        if (rainy.isEmpty()) {
            if (hours.any { it.precipProbabilityPercent == null && it.precipMm == null }) {
                return "部分时段缺少降水数据，无法确认整个时段是否有雨"
            }
            return "已有预报时段暂无明显降水"
        }
        val first = rainy.first()
        val maxProb = rainy.mapNotNull { it.precipProbabilityPercent }.maxOrNull()
        return buildString {
            append("${WeatherUnits.formatShortDate(first.timeIso)} ${WeatherUnits.extractHourMinute(first.timeIso)} 前后可能有降水")
            if (maxProb != null) append("（最高降水概率 $maxProb%）")
            append("，建议提前关注或携带雨具")
        }
    }

    private fun validateIndexTypes(raw: String): String {
        val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        require(parts.isNotEmpty()) { "types 不能为空" }
        val validRegex = Regex("^(?:0|[1-9]|1[0-6])$")
        require(parts.all { validRegex.matches(it) } && !(parts.contains("0") && parts.size > 1)) {
            "types 应为官方编号 0–16 的逗号列表；0 不可与其他编号并用"
        }
        return parts.distinct().joinToString(",")
    }

    private fun providerMeta(repository: WeatherRepository): JSONObject {
        val qw = repository.isQWeatherReady() &&
            repository.workspaceState.value.config.sourceMode != com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode.FREE_ONLY
        return JSONObject()
            .put("name", if (qw) "和风天气" else "Open-Meteo / MET Norway")
            .put("url", if (qw) "https://www.qweather.com" else "https://open-meteo.com/")
            .put("sourceMode", repository.workspaceState.value.config.sourceMode.name)
    }

    private fun bundleProviderJson(bundle: WeatherBundle): JSONObject =
        JSONObject()
            .put("id", bundle.attribution.primaryProviderId)
            .put("name", bundle.attribution.primaryProviderName)
            .put("url", bundle.attribution.providerUrl)
            .put("license", bundle.attribution.licenseNotice)
            .put("locationSource", bundle.attribution.locationSource)

    private fun locationToJson(loc: WeatherLocation): JSONObject =
        JSONObject()
            .put("id", loc.qweatherLocationId ?: loc.id)
            .put("slotId", loc.id)
            .put("name", loc.name)
            .put("admin", loc.admin)
            .put("country", loc.country)
            .put("latitude", loc.latitude)
            .put("longitude", loc.longitude)
            .put("timezone", loc.timezone)
            .put("isCurrentLocation", loc.isCurrentLocation)

    private fun currentToJson(c: CurrentWeather): JSONObject =
        JSONObject()
            .put("condition", c.condition.name)
            .put("conditionText", c.conditionText)
            .put("isDay", c.isDay)
            .put("temperatureC", c.temperatureC)
            .put("feelsLikeC", c.feelsLikeC ?: JSONObject.NULL)
            .put("humidityPercent", c.humidityPercent ?: JSONObject.NULL)
            .put("windSpeedKmh", c.windSpeedKmh ?: JSONObject.NULL)
            .put("windSpeedMs", c.windSpeedKmh?.let { (it / 3.6 * 10).roundToInt() / 10.0 } ?: JSONObject.NULL)
            .put("windScale", c.windScale ?: JSONObject.NULL)
            .put("windDirectionDegrees", c.windDirectionDegrees ?: JSONObject.NULL)
            .put("windDirectionZh", WeatherUnits.compassDirectionZh(c.windDirectionDegrees))
            .put("windGustKmh", c.windGustKmh ?: JSONObject.NULL)
            .put("pressureHpa", c.pressureHpa ?: JSONObject.NULL)
            .put("visibilityKm", c.visibilityKm ?: JSONObject.NULL)
            .put("cloudCoverPercent", c.cloudCoverPercent ?: JSONObject.NULL)
            .put("dewPointC", c.dewPointC ?: JSONObject.NULL)
            .put("uvIndex", c.uvIndex ?: JSONObject.NULL)
            .put("uvLevelZh", c.uvIndex?.let { WeatherUnits.uvLevelZh(it) } ?: JSONObject.NULL)
            .put("precipitationMm", c.precipitationMm ?: JSONObject.NULL)
            .put("observedTime", c.observedTimeIso ?: JSONObject.NULL)

    private fun hourlyToJson(h: HourlyForecastItem): JSONObject =
        JSONObject()
            .put("time", h.timeIso)
            .put("condition", h.conditionText)
            .put("temperatureC", h.temperatureC)
            .put("feelsLikeC", h.feelsLikeC ?: JSONObject.NULL)
            .put("precipProbabilityPercent", h.precipProbabilityPercent ?: JSONObject.NULL)
            .put("precipMm", h.precipMm ?: JSONObject.NULL)
            .put("windSpeedKmh", h.windSpeedKmh ?: JSONObject.NULL)
            .put("humidityPercent", h.humidityPercent ?: JSONObject.NULL)
            .put("uvIndex", h.uvIndex ?: JSONObject.NULL)

    private fun dailyToJson(d: DailyForecastItem): JSONObject =
        JSONObject()
            .put("date", d.date)
            .put("dayCondition", d.dayConditionText)
            .put("nightCondition", d.nightConditionText ?: JSONObject.NULL)
            .put("tempMaxC", d.tempMaxC)
            .put("tempMinC", d.tempMinC)
            .put("precipProbabilityPercent", d.precipProbabilityPercent ?: JSONObject.NULL)
            .put("precipMm", d.precipMm ?: JSONObject.NULL)
            .put("windSpeedKmh", d.windSpeedKmh ?: JSONObject.NULL)
            .put("humidityPercent", d.humidityPercent ?: JSONObject.NULL)
            .put("uvIndexMax", d.uvIndexMax ?: JSONObject.NULL)
            .apply {
                d.astro?.let { astro ->
                    put("astro", JSONObject()
                        .put("sunrise", astro.sunriseIso ?: JSONObject.NULL)
                        .put("sunset", astro.sunsetIso ?: JSONObject.NULL)
                        .put("moonrise", astro.moonriseIso ?: JSONObject.NULL)
                        .put("moonset", astro.moonsetIso ?: JSONObject.NULL)
                        .put("moonPhase", WeatherUnits.moonPhaseLabelZh(astro.moonPhase).ifBlank { JSONObject.NULL }))
                }
            }

    private fun airQualityToJson(aqi: AirQualityInfo): JSONObject =
        JSONObject()
            .put("aqi", aqi.aqi)
            .put("standardCode", aqi.standardCode)
            .put("standardName", aqi.standardName)
            .put("category", aqi.category)
            .put("level", aqi.level ?: JSONObject.NULL)
            .put("primaryPollutant", aqi.primaryPollutant ?: JSONObject.NULL)
            .put("healthEffect", aqi.healthEffect ?: JSONObject.NULL)
            .put("generalAdvice", aqi.generalAdvice ?: JSONObject.NULL)
            .put("sensitiveAdvice", aqi.sensitiveAdvice ?: JSONObject.NULL)
            .put("pollutants", JSONArray(aqi.pollutants.map { p ->
                JSONObject().put("code", p.code).put("name", p.name).put("value", p.value).put("unit", p.unit)
            }))
            .put("stations", JSONArray(aqi.stationNames))
            .put("sourceName", aqi.sourceName)

    private fun alertToJson(a: WeatherAlert): JSONObject =
        JSONObject()
            .put("id", a.id)
            .put("title", a.title)
            .put("eventType", a.eventType)
            .put("severity", a.severity.name)
            .put("severityLabelZh", a.severity.labelZh)
            .put("senderName", a.senderName)
            .put("effectiveTime", a.effectiveTimeIso ?: JSONObject.NULL)
            .put("expireTime", a.expireTimeIso ?: JSONObject.NULL)
            .put("description", a.description)
            .put("instruction", a.instruction ?: JSONObject.NULL)

    private fun indexToJson(idx: LifeIndex): JSONObject =
        JSONObject()
            .put("type", idx.typeId)
            .put("name", idx.name)
            .put("level", idx.level)
            .put("category", idx.category)
            .put("text", idx.text)
            .put("date", idx.date)

    private fun minutelyToJson(m: MinutelyPrecipitation): JSONObject =
        JSONObject()
            .put("summary", m.summary)
            .put("hasPrecipitation", if (m.points.isEmpty()) JSONObject.NULL else m.hasPrecipitation)
            .put("pointCount", m.points.size)
            .put("updatedAt", m.updatedTimeIso ?: JSONObject.NULL)
            .put("points", JSONArray(m.points.map { p ->
                JSONObject().put("time", p.timeIso).put("precipMmPerHour", p.precipMmPerHour).put("type", p.type)
            }))

    private fun failure(tool: AITool, errorMessage: String) = ToolResult(
        toolName = tool.name,
        success = false,
        result = StringResultData(""),
        error = errorMessage,
    )
}

private fun JSONObject.weatherInteger(key: String, default: Int, range: IntRange): Int =
    if (has(key) && !isNull(key)) requireWeatherInteger(key, opt(key), range) else default

/** 拒绝小数截断、整数溢出以及非法类型回落到默认值。 */
internal fun requireWeatherInteger(key: String, raw: Any?, range: IntRange): Int {
    val value = when (raw) {
        is Number -> raw.toString().toBigDecimalOrNull()?.stripTrailingZeros()
        is String -> raw.trim().toIntOrNull()?.toBigDecimal()
        else -> null
    }
    require(value != null && value.scale() <= 0 &&
        value >= range.first.toBigDecimal() && value <= range.last.toBigDecimal()
    ) { "$key 必须是 ${range.first}–${range.last} 的整数" }
    return value.toInt()
}
