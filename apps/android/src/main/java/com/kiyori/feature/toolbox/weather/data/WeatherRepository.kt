package com.kiyori.feature.toolbox.weather.data

import android.content.Context
import com.google.gson.JsonObject
import com.kiyori.feature.toolbox.weather.data.provider.MetNorwayProvider
import com.kiyori.feature.toolbox.weather.data.provider.OpenMeteoProvider
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.domain.AirQualityInfo
import com.kiyori.feature.toolbox.weather.domain.CityWeatherSlotState
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.LifeIndex
import com.kiyori.feature.toolbox.weather.domain.MinutelyPrecipitation
import com.kiyori.feature.toolbox.weather.domain.PressureUnit
import com.kiyori.feature.toolbox.weather.domain.QWeatherConnectivityResult
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WEATHER_DISPLAY_STALE_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WEATHER_FRESH_CACHE_MAX_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WeatherAlert
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherConfig
import com.kiyori.feature.toolbox.weather.domain.WeatherCoordinates
import com.kiyori.feature.toolbox.weather.domain.WeatherDiagnostics
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherHomeSummary
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import com.kiyori.platform.util.AppLogger
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Kiyori 天气唯一状态所有者（Single State Owner）：
 * - 统一驱动首页左上角天气胶囊（[homeSummary]）、工具箱全屏天气应用（[workspaceState]）以及 AI 工具查询接口；
 * - 冷启动仅读轻量 `homeSummary` 快照，零首屏网络阻塞；完整多城市快照按需懒加载与刷新；
 * - 统一多源路由：智能优先（和风已配置优先和风，未配置走 Open-Meteo -> MET Norway）、纯免费源、仅和风天气；
 * - 严格遵守不静默造假原则：和风模式或已配置和风调用失败时显式呈现脱敏失败原因并提供显式切换动作。
 */
class WeatherRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val configStore = WeatherConfigStore(appContext)
    private val cacheStore = WeatherCacheStore(appContext)
    private val locationResolver = WeatherLocationResolver(appContext)
    private val openMeteoProvider = OpenMeteoProvider()
    private val metNorwayProvider = MetNorwayProvider()
    private val qweatherProvider = QWeatherProvider(
        rawHostProvider = { configStore.readQWeatherHost() },
        rawKeyProvider = { configStore.readQWeatherApiKey() },
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshJobs = ConcurrentHashMap<String, Job>()
    private val aiQueryCache = ConcurrentHashMap<String, WeatherBundle>()
    @Volatile
    private var slotsHydratedFromDisk = false

    private val _workspaceState = MutableStateFlow(buildInitialWorkspaceState())
    val workspaceState: StateFlow<WeatherWorkspaceState> = _workspaceState.asStateFlow()

    private val _homeSummary = MutableStateFlow(buildInitialHomeSummary(_workspaceState.value))
    val homeSummary: StateFlow<WeatherHomeSummary> = _homeSummary.asStateFlow()

    private fun buildInitialWorkspaceState(): WeatherWorkspaceState {
        val config = configStore.loadConfig()
        val qwStatus = configStore.readQWeatherStatus()
        val slotIds = config.citySlotIds()
        val activeId = config.activeCityId?.takeIf { it in slotIds } ?: slotIds.firstOrNull()
        val slots = slotIds.map { slotId ->
            val loc = if (slotId == WEATHER_AUTO_LOCATION_ID) null
            else config.savedCities.firstOrNull { it.id == slotId }
            CityWeatherSlotState(slotId = slotId, location = loc)
        }
        return WeatherWorkspaceState(
            config = config.copy(activeCityId = activeId),
            qweatherStatus = qwStatus,
            slots = slots,
            activeSlotId = activeId,
            hasLocationPermission = locationResolver.hasLocationPermission(),
        )
    }

    private fun buildInitialHomeSummary(initial: WeatherWorkspaceState): WeatherHomeSummary {
        val fast = cacheStore.readHomeSummaryFast()
        if (fast != null) return fast
        return when {
            initial.config.savedCities.isNotEmpty() && !initial.config.useAutoLocation -> WeatherHomeSummary.Loading
            initial.hasLocationPermission -> WeatherHomeSummary.Loading
            else -> WeatherHomeSummary.PermissionRequired
        }
    }

    /** 懒加载所有槽位的磁盘缓存（进入全屏天气应用时触发一次，避免拖慢软件首页冷启动）。 */
    fun ensureHydrated() {
        refreshPermissionAndCredentialsSnapshot()
        if (slotsHydratedFromDisk) return
        slotsHydratedFromDisk = true
        scope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val slotIds = _workspaceState.value.slots.map { it.slotId }
            val loaded = slotIds.associateWith { id -> cacheStore.readBundle(id, now) }
            withContext(Dispatchers.Main.immediate) {
                _workspaceState.update { state ->
                    state.copy(
                        slots = state.slots.map { slot ->
                            val cached = loaded[slot.slotId]
                            if (slot.bundle == null && cached != null) {
                                slot.copy(
                                    location = cached.location,
                                    bundle = cached,
                                    isStale = cached.isStale(now),
                                )
                            } else slot
                        },
                    )
                }
                syncHomeSummaryFromPrimary()
            }
        }
    }

    fun refreshPermissionAndCredentialsSnapshot() {
        val perm = locationResolver.hasLocationPermission()
        val qwStatus = configStore.readQWeatherStatus()
        _workspaceState.update { it.copy(hasLocationPermission = perm, qweatherStatus = qwStatus) }
    }

    fun hasLocationPermission(): Boolean = locationResolver.hasLocationPermission()

    fun recordPermissionResult(granted: Boolean) {
        _workspaceState.update { it.copy(hasLocationPermission = granted) }
        if (granted) {
            if (!_workspaceState.value.config.useAutoLocation) {
                setUseAutoLocation(true)
            } else {
                refreshSlot(WEATHER_AUTO_LOCATION_ID, force = true)
            }
        } else {
            val currentHome = _homeSummary.value
            if (currentHome !is WeatherHomeSummary.Available && _workspaceState.value.config.savedCities.isEmpty()) {
                _homeSummary.value = WeatherHomeSummary.PermissionDenied
            }
            _workspaceState.update { state ->
                state.copy(
                    slots = state.slots.map { slot ->
                        if (slot.slotId == WEATHER_AUTO_LOCATION_ID && slot.bundle == null) {
                            slot.copy(
                                isLoading = false,
                                errorReason = WeatherFailureReason.PERMISSION_DENIED,
                                errorMessage = "定位权限未授予，可重新授权或直接搜索添加城市",
                            )
                        } else slot
                    },
                )
            }
        }
    }

    /** 刷新首页/当前主城市（含 30 分钟新鲜缓存防抖）。 */
    fun refreshPrimary(force: Boolean = false) {
        refreshPermissionAndCredentialsSnapshot()
        val state = _workspaceState.value
        val targetSlotId = state.activeSlotId ?: state.slots.firstOrNull()?.slotId ?: return
        refreshSlot(targetSlotId, force = force)
    }

    fun refreshSlot(slotId: String, force: Boolean = false) {
        val state = _workspaceState.value
        val slot = state.slots.firstOrNull { it.slotId == slotId } ?: return
        val existingJob = refreshJobs[slotId]
        if (existingJob?.isActive == true && !force) return
        if (force) existingJob?.cancel()

        val now = System.currentTimeMillis()
        if (!force && slot.bundle != null && now - slot.bundle.fetchedAtEpochMillis < WEATHER_FRESH_CACHE_MAX_AGE_MILLIS) {
            return
        }

        // 未授权自动定位且无任何手动城市：若是首页后台自动刷新则静默保持引导态；主动强制刷新仍尝试 IP 粗定位兜底。
        if (slotId == WEATHER_AUTO_LOCATION_ID && !locationResolver.hasLocationPermission() && !force) {
            val home = _homeSummary.value
            if (home !is WeatherHomeSummary.Available && state.config.savedCities.isEmpty()) {
                _homeSummary.value = WeatherHomeSummary.PermissionRequired
            }
            return
        }

        val job = scope.launch {
            val attemptAt = System.currentTimeMillis()
            // 先尝试读磁盘旧缓存以便在网络刷新中展示
            val diskCached = slot.bundle ?: withContext(Dispatchers.IO) { cacheStore.readBundle(slotId, attemptAt) }
            updateSlot(slotId) { current ->
                current.copy(
                    location = current.location ?: diskCached?.location,
                    bundle = current.bundle ?: diskCached,
                    isLoading = true,
                    errorReason = null,
                    errorMessage = null,
                    isStale = (current.bundle ?: diskCached)?.isStale(attemptAt) ?: false,
                )
            }
            if (isPrimarySlot(slotId)) {
                val cur = _homeSummary.value
                _homeSummary.value = when (cur) {
                    is WeatherHomeSummary.Available -> cur.copy(isRefreshing = true)
                    else -> diskCached?.toHomeSummary(slotId, isRefreshing = true, now = attemptAt)
                        ?: WeatherHomeSummary.Loading
                }
            }
            _workspaceState.update {
                it.copy(diagnostics = it.diagnostics.copy(lastAttemptAtMillis = attemptAt))
            }

            try {
                val resolvedTarget = if (slotId == WEATHER_AUTO_LOCATION_ID) {
                    val autoCoords = locationResolver.resolveAutoCoordinates()
                    val resolvedLoc = locationResolver.resolveCityMetadata(
                        coordinates = autoCoords.coordinates,
                        ipHintCity = autoCoords.hintCity,
                        previousLocation = diskCached?.location,
                        qweatherProvider = qweatherProvider.takeIf { shouldUseQWeather() },
                    )
                    resolvedLoc to autoCoords.sourceLabel
                } else {
                    val manualLoc = slot.location
                        ?: _workspaceState.value.config.savedCities.firstOrNull { it.id == slotId }
                        ?: throw WeatherProviderException(WeatherFailureReason.LOCATION_UNAVAILABLE, "城市配置缺失")
                    manualLoc to "手动城市"
                }

                val bundle = fetchWeatherByRouting(
                    location = resolvedTarget.first,
                    locationSourceLabel = resolvedTarget.second,
                )

                withContext(Dispatchers.IO) {
                    cacheStore.writeBundle(slotId, bundle)
                }
                aiQueryCache[bundle.location.id] = bundle
                aiQueryCache[bundle.location.name] = bundle

                val nowAfter = System.currentTimeMillis()
                updateSlot(slotId) {
                    it.copy(
                        location = bundle.location,
                        bundle = bundle,
                        isLoading = false,
                        errorReason = null,
                        errorMessage = null,
                        isStale = false,
                    )
                }
                // 如果手动城市补齐了 qweatherLocationId / timezone，同步回配置持久化
                if (slotId != WEATHER_AUTO_LOCATION_ID && bundle.location != slot.location) {
                    updateSavedCityMetadata(bundle.location)
                }
                _workspaceState.update { st ->
                    st.copy(
                        diagnostics = WeatherDiagnostics(
                            lastAttemptAtMillis = attemptAt,
                            lastSuccessAtMillis = nowAfter,
                            locationSource = bundle.attribution.locationSource,
                            activeProviderName = bundle.attribution.primaryProviderName,
                            lastErrorDetail = null,
                        ),
                    )
                }
                if (isPrimarySlot(slotId)) {
                    val homeAvail = bundle.toHomeSummary(slotId, isRefreshing = false, now = nowAfter)
                    _homeSummary.value = homeAvail
                    withContext(Dispatchers.IO) { cacheStore.writeHomeSummaryFast(homeAvail) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: WeatherLocationException) {
                handleSlotFailure(slotId, error.reason, error.message ?: "定位失败")
            } catch (error: WeatherProviderException) {
                handleSlotFailure(slotId, error.reason, error.message ?: "天气拉取失败")
            } catch (error: Exception) {
                val safeMsg = WeatherHttpClient.redactSecret(
                    "${error.javaClass.simpleName}: ${error.message.orEmpty()}",
                    configStore.readQWeatherApiKey(),
                )
                AppLogger.w(TAG, "Weather refresh failed for $slotId: $safeMsg")
                handleSlotFailure(slotId, WeatherFailureReason.NETWORK_UNAVAILABLE, "网络请求失败，请检查网络连接后重试")
            }
        }
        refreshJobs[slotId] = job
    }

    private fun handleSlotFailure(
        slotId: String,
        reason: WeatherFailureReason,
        message: String,
    ) {
        val redacted = WeatherHttpClient.redactSecret(message, configStore.readQWeatherApiKey())
        AppLogger.w(TAG, "Weather slot $slotId failure ($reason): $redacted")
        updateSlot(slotId) { current ->
            current.copy(
                isLoading = false,
                errorReason = reason,
                errorMessage = redacted,
            )
        }
        _workspaceState.update {
            it.copy(diagnostics = it.diagnostics.copy(lastErrorDetail = "${reason.name}: $redacted"))
        }
        if (isPrimarySlot(slotId)) {
            val cur = _homeSummary.value
            _homeSummary.value = when (cur) {
                is WeatherHomeSummary.Available -> cur.copy(isRefreshing = false)
                else -> WeatherHomeSummary.Unavailable(reason, redacted)
            }
        }
    }

    private fun shouldUseQWeather(mode: WeatherSourceMode = _workspaceState.value.config.sourceMode): Boolean =
        when (mode) {
            WeatherSourceMode.SMART_AUTO -> qweatherProvider.isConfigured()
            WeatherSourceMode.QWEATHER_ONLY -> true
            WeatherSourceMode.FREE_ONLY -> false
        }

    private suspend fun fetchWeatherByRouting(
        location: WeatherLocation,
        locationSourceLabel: String,
        hourlyHours: Int = 48,
        dailyDays: Int = 10,
    ): WeatherBundle {
        val mode = _workspaceState.value.config.sourceMode
        return when (mode) {
            WeatherSourceMode.QWEATHER_ONLY -> {
                if (!qweatherProvider.isConfigured()) {
                    throw WeatherProviderException(
                        WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                        "当前已锁定「仅和风天气」模式，请先配置官方专属 API Host 与 API Key",
                    )
                }
                qweatherProvider.fetchBundle(location, locationSourceLabel, hourlyHours, dailyDays)
            }
            WeatherSourceMode.SMART_AUTO -> {
                if (qweatherProvider.isConfigured()) {
                    // 已配置和风时走和风官方源；失败显式报错，不静默替换以免掩盖 Key/配额问题
                    qweatherProvider.fetchBundle(location, locationSourceLabel, hourlyHours, dailyDays)
                } else {
                    fetchFreeWeatherWithBackup(location, locationSourceLabel, hourlyHours, dailyDays)
                }
            }
            WeatherSourceMode.FREE_ONLY -> {
                fetchFreeWeatherWithBackup(location, locationSourceLabel, hourlyHours, dailyDays)
            }
        }
    }

    private suspend fun fetchFreeWeatherWithBackup(
        location: WeatherLocation,
        locationSourceLabel: String,
        hourlyHours: Int,
        dailyDays: Int,
    ): WeatherBundle {
        val primaryError = try {
            return openMeteoProvider.fetchBundle(location, locationSourceLabel, hourlyHours, dailyDays)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.w(TAG, "Open-Meteo failed, falling back to MET Norway: ${error.message}")
            error
        }

        return try {
            metNorwayProvider.fetchBundle(location, locationSourceLabel, hourlyHours, dailyDays)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (backupError: Exception) {
            AppLogger.w(TAG, "MET Norway backup also failed: ${backupError.message}")
            when (primaryError) {
                is WeatherProviderException -> throw primaryError
                else -> throw WeatherProviderException(
                    WeatherFailureReason.NETWORK_UNAVAILABLE,
                    "免费气象源暂不可达（Open-Meteo / MET Norway），请检查网络或代理设置",
                    cause = primaryError,
                )
            }
        }
    }

    // ==================== 城市管理 ====================

    suspend fun searchCities(query: String, adminFilter: String? = null): List<WeatherLocation> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()
            val offline = WeatherLocationResolver.searchOfflineCities(trimmed)
            val online = if (shouldUseQWeather()) {
                runCatching { qweatherProvider.searchCities(trimmed, adminFilter, 12) }
                    .getOrElse {
                        runCatching { openMeteoProvider.searchCities(trimmed, adminFilter, 12) }.getOrDefault(emptyList())
                    }
            } else {
                runCatching { openMeteoProvider.searchCities(trimmed, adminFilter, 12) }.getOrDefault(emptyList())
            }
            val merged = LinkedHashMap<String, WeatherLocation>()
            // 若已配置和风，优先让和风结果排前面（带精确 Location ID 与行政区）
            val ordered = if (shouldUseQWeather()) (online + offline) else (offline + online)
            ordered.forEach { loc ->
                val dedupKey = "${loc.name.removeSuffix("市")}|${loc.admin.take(2)}|${(loc.latitude * 10).toInt()}_${(loc.longitude * 10).toInt()}"
                if (dedupKey !in merged) {
                    merged[dedupKey] = loc
                }
            }
            merged.values.take(15)
        }

    fun selectActiveSlot(slotId: String) {
        val state = _workspaceState.value
        if (state.slots.none { it.slotId == slotId }) return
        if (state.activeSlotId == slotId) return
        val nextConfig = state.config.copy(activeCityId = slotId)
        configStore.saveConfig(nextConfig)
        _workspaceState.update { it.copy(config = nextConfig, activeSlotId = slotId) }
        syncHomeSummaryFromPrimary()
        refreshSlot(slotId, force = false)
    }

    fun addAndSelectCity(city: WeatherLocation): String {
        val cleanCity = city.copy(
            id = if (city.id == WEATHER_AUTO_LOCATION_ID) {
                WeatherLocation.manualId(city.latitude, city.longitude, city.qweatherLocationId)
            } else city.id,
            isCurrentLocation = false,
        )
        val state = _workspaceState.value
        val existing = state.config.savedCities.firstOrNull { it.isSamePlaceAs(cleanCity) }
        val targetId = existing?.id ?: cleanCity.id
        val nextCities = if (existing != null) {
            state.config.savedCities
        } else {
            (state.config.savedCities + cleanCity).take(MAX_SAVED_CITIES)
        }
        val nextConfig = state.config.copy(
            savedCities = nextCities,
            activeCityId = targetId,
        )
        applyConfigChange(nextConfig)
        refreshSlot(targetId, force = existing == null)
        return targetId
    }

    fun removeCity(slotId: String) {
        if (slotId == WEATHER_AUTO_LOCATION_ID) {
            setUseAutoLocation(false)
            return
        }
        val state = _workspaceState.value
        val nextCities = state.config.savedCities.filterNot { it.id == slotId }
        val nextAuto = state.config.useAutoLocation || nextCities.isEmpty()
        val nextSlotIds = buildList {
            if (nextAuto) add(WEATHER_AUTO_LOCATION_ID)
            nextCities.forEach { add(it.id) }
        }
        val nextActive = if (state.activeSlotId == slotId) nextSlotIds.firstOrNull() else state.activeSlotId
        val nextConfig = state.config.copy(
            useAutoLocation = nextAuto,
            savedCities = nextCities,
            activeCityId = nextActive,
        )
        refreshJobs.remove(slotId)?.cancel()
        scope.launch(Dispatchers.IO) { cacheStore.removeBundle(slotId) }
        applyConfigChange(nextConfig)
    }

    fun moveSavedCity(fromIndex: Int, toIndex: Int) {
        val cities = _workspaceState.value.config.savedCities.toMutableList()
        if (fromIndex !in cities.indices || toIndex !in cities.indices || fromIndex == toIndex) return
        val item = cities.removeAt(fromIndex)
        cities.add(toIndex, item)
        applyConfigChange(_workspaceState.value.config.copy(savedCities = cities))
    }

    fun setUseAutoLocation(enabled: Boolean) {
        val state = _workspaceState.value
        // 至少保留一个城市槽位（如果没有手动城市则保持自动定位开启）
        if (!enabled && state.config.savedCities.isEmpty()) return
        val nextActive = when {
            enabled -> WEATHER_AUTO_LOCATION_ID
            state.activeSlotId == WEATHER_AUTO_LOCATION_ID -> state.config.savedCities.firstOrNull()?.id
            else -> state.activeSlotId
        }
        val nextConfig = state.config.copy(
            useAutoLocation = enabled,
            activeCityId = nextActive,
        )
        applyConfigChange(nextConfig)
        if (enabled) {
            refreshSlot(WEATHER_AUTO_LOCATION_ID, force = true)
        }
    }

    // ==================== 设置与和风配置 ====================

    fun setSourceMode(mode: WeatherSourceMode) {
        val current = _workspaceState.value.config
        if (current.sourceMode == mode) return
        val next = current.copy(sourceMode = mode)
        configStore.saveConfig(next)
        _workspaceState.update { it.copy(config = next) }
        refreshPrimary(force = true)
    }

    fun setTemperatureUnit(unit: TemperatureUnit) {
        val current = _workspaceState.value.config
        if (current.temperatureUnit == unit) return
        val next = current.copy(temperatureUnit = unit)
        configStore.saveConfig(next)
        _workspaceState.update { it.copy(config = next) }
    }

    fun setWindSpeedUnit(unit: WindSpeedUnit) {
        val current = _workspaceState.value.config
        if (current.windSpeedUnit == unit) return
        val next = current.copy(windSpeedUnit = unit)
        configStore.saveConfig(next)
        _workspaceState.update { it.copy(config = next) }
    }

    fun setPressureUnit(unit: PressureUnit) {
        val current = _workspaceState.value.config
        if (current.pressureUnit == unit) return
        val next = current.copy(pressureUnit = unit)
        configStore.saveConfig(next)
        _workspaceState.update { it.copy(config = next) }
    }

    fun saveQWeatherConfig(
        apiHost: String,
        apiKey: String?,
        defaultCity: String,
    ) {
        configStore.saveQWeatherConfig(apiHost, apiKey, defaultCity)
        val status = configStore.readQWeatherStatus()
        _workspaceState.update { it.copy(qweatherStatus = status) }
        if (status.isReady && _workspaceState.value.config.sourceMode != WeatherSourceMode.FREE_ONLY) {
            refreshPrimary(force = true)
        }
    }

    fun clearQWeatherConfig() {
        configStore.clearQWeatherConfig()
        val status = configStore.readQWeatherStatus()
        _workspaceState.update { st ->
            val nextMode = if (st.config.sourceMode == WeatherSourceMode.QWEATHER_ONLY) {
                WeatherSourceMode.SMART_AUTO
            } else st.config.sourceMode
            val nextConfig = st.config.copy(sourceMode = nextMode)
            configStore.saveConfig(nextConfig)
            st.copy(config = nextConfig, qweatherStatus = status)
        }
        refreshPrimary(force = true)
    }

    suspend fun testQWeatherConnection(
        overrideHost: String? = null,
        overrideKey: String? = null,
    ): QWeatherConnectivityResult = qweatherProvider.testConnectivity(overrideHost, overrideKey)

    // ==================== AI 工具统一入口（复用缓存 + 多源路由） ====================

    fun isQWeatherReady(): Boolean = qweatherProvider.isConfigured()

    fun getQWeatherStatusSnapshot() = configStore.readQWeatherStatus()

    /**
     * AI 工具城市解析：
     * - 显式传入 `city`：支持城市名、和风 Location ID（9位数字）、`lon,lat` 坐标；
     * - 缺省或 `"current"` / `"当前位置"`：优先 `QWEATHER_DEFAULT_CITY` -> 当前天气 App 主城市 -> 自动定位！
     */
    suspend fun resolveLocationForAi(
        cityInput: String?,
        adminFilter: String? = null,
    ): WeatherLocation {
        val raw = cityInput?.trim().orEmpty()
        val effectiveInput = when {
            raw.isNotEmpty() && raw.lowercase() != "current" && raw != "当前位置" && raw != "当前" -> raw
            else -> {
                val envDefault = configStore.readQWeatherDefaultCity()?.trim().orEmpty()
                if (envDefault.isNotEmpty()) envDefault else ""
            }
        }

        if (effectiveInput.isEmpty()) {
            // 直接复用主城市或自动定位
            val active = _workspaceState.value.activeSlot
            active?.bundle?.location?.let { return it }
            active?.location?.let { return it }
            val autoCoords = locationResolver.resolveAutoCoordinates()
            return locationResolver.resolveCityMetadata(
                coordinates = autoCoords.coordinates,
                ipHintCity = autoCoords.hintCity,
                previousLocation = null,
                qweatherProvider = qweatherProvider.takeIf { shouldUseQWeather() },
            )
        }

        // 支持直接传 "lon,lat" 坐标
        parseCoordPair(effectiveInput)?.let { coords ->
            if (shouldUseQWeather()) {
                runCatching { qweatherProvider.reverseLookup(coords.latitude, coords.longitude) }
                    .getOrNull()
                    ?.let { return it }
            }
            return WeatherLocation(
                id = WeatherLocation.manualId(coords.latitude, coords.longitude),
                name = "${String.format(java.util.Locale.US, "%.2f", coords.latitude)},${String.format(java.util.Locale.US, "%.2f", coords.longitude)}",
                latitude = coords.latitude,
                longitude = coords.longitude,
            )
        }

        // 先匹配已保存的城市（零网络开销）
        if (adminFilter.isNullOrBlank()) {
            val savedMatch = _workspaceState.value.slots.mapNotNull { it.bundle?.location ?: it.location }
                .firstOrNull { loc ->
                    loc.name.equals(effectiveInput, ignoreCase = true) ||
                        loc.name.removeSuffix("市").equals(effectiveInput.removeSuffix("市"), ignoreCase = true) ||
                        loc.qweatherLocationId == effectiveInput
                }
            if (savedMatch != null) return savedMatch
        }

        val matches = searchCities(effectiveInput, adminFilter)
        return matches.firstOrNull()
            ?: throw WeatherProviderException(
                WeatherFailureReason.LOCATION_UNAVAILABLE,
                "未找到匹配城市：$effectiveInput（可先调用 search_city 检查候选名称）",
            )
    }

    /** AI 统一获取天气包（优先 0ms 命中新鲜缓存，支持 forceRefresh）。 */
    suspend fun fetchBundleForAi(
        cityInput: String?,
        forceRefresh: Boolean = false,
        hourlyHours: Int = 48,
        dailyDays: Int = 10,
    ): WeatherBundle {
        val location = resolveLocationForAi(cityInput)
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            findFreshCachedBundle(location, now, hourlyHours, dailyDays)?.let { return it }
        }
        val bundle = fetchWeatherByRouting(
            location = location,
            locationSourceLabel = if (location.isCurrentLocation) "自动定位" else "AI 查询",
            hourlyHours = hourlyHours,
            dailyDays = dailyDays,
        )
        aiQueryCache[location.id] = bundle
        aiQueryCache[location.name] = bundle
        return bundle
    }

    suspend fun fetchHourlyForAi(cityInput: String?, hours: Int): Pair<WeatherLocation, List<HourlyForecastItem>> {
        val location = resolveLocationForAi(cityInput)
        if (shouldUseQWeather()) {
            return location to qweatherProvider.fetchHourlyForAi(location, hours)
        }
        val bundle = fetchWeatherByRouting(location, "AI 查询", hourlyHours = hours.coerceAtMost(168), dailyDays = 7)
        return bundle.location to bundle.hourly.take(hours)
    }

    suspend fun fetchDailyForAi(cityInput: String?, days: Int): Triple<WeatherLocation, List<DailyForecastItem>, String> {
        val location = resolveLocationForAi(cityInput)
        if (shouldUseQWeather()) {
            val (items, apiVer) = qweatherProvider.fetchDailyForAi(location, days)
            return Triple(location, items, apiVer)
        }
        val bundle = fetchWeatherByRouting(location, "AI 查询", hourlyHours = 24, dailyDays = days.coerceAtMost(16))
        return Triple(bundle.location, bundle.daily.take(days), bundle.attribution.primaryProviderId)
    }

    suspend fun fetchAirQualityForAi(
        cityInput: String?,
        period: String,
    ): Triple<WeatherLocation, AirQualityInfo?, JsonObject?> {
        val location = resolveLocationForAi(cityInput)
        if (shouldUseQWeather()) {
            val raw = qweatherProvider.fetchAirQualityRaw(location, period)
            val parsed = if (period == "current") QWeatherProvider.parseAirQualityV1(raw) else null
            return Triple(location, parsed, raw)
        }
        if (period != "current") {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "免费气象源仅支持实时空气质量（period=current）；逐小时/多日 AQI 需在天气设置中配置和风天气",
            )
        }
        val aqi = openMeteoProvider.fetchAirQualityOnly(location)
        return Triple(location, aqi, null)
    }

    suspend fun fetchAlertsForAi(cityInput: String?): Pair<WeatherLocation, List<WeatherAlert>> {
        val location = resolveLocationForAi(cityInput)
        if (!shouldUseQWeather()) {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "官方气象灾害预警需配置和风天气（请在「工具箱 → 天气 → 设置」中填写专属 API Host 与 Key）",
            )
        }
        return location to qweatherProvider.fetchAlertsForAi(location)
    }

    suspend fun fetchIndicesForAi(
        cityInput: String?,
        days: Int,
        types: String,
    ): Pair<WeatherLocation, List<LifeIndex>> {
        val location = resolveLocationForAi(cityInput)
        if (!shouldUseQWeather()) {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "生活指数需配置和风天气（请在「工具箱 → 天气 → 设置」中填写专属 API Host 与 Key）",
            )
        }
        return location to qweatherProvider.fetchIndicesForAi(location, days, types)
    }

    suspend fun fetchMinutelyForAi(cityInput: String?): Pair<WeatherLocation, MinutelyPrecipitation> {
        val location = resolveLocationForAi(cityInput)
        if (!shouldUseQWeather()) {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "中国 2 小时分钟级降水需配置和风天气（请在「工具箱 → 天气 → 设置」中填写专属 API Host 与 Key）",
            )
        }
        return location to qweatherProvider.fetchMinutelyForAi(location)
    }

    private fun findFreshCachedBundle(
        location: WeatherLocation,
        now: Long,
        requiredHours: Int,
        requiredDays: Int,
    ): WeatherBundle? {
        val wantQWeather = shouldUseQWeather()
        val candidates = buildList {
            _workspaceState.value.slots.forEach { slot ->
                slot.bundle?.let { add(it) }
            }
            aiQueryCache[location.id]?.let { add(it) }
            aiQueryCache[location.name]?.let { add(it) }
        }
        return candidates.firstOrNull { bundle ->
            bundle.location.isSamePlaceAs(location) &&
                now - bundle.fetchedAtEpochMillis < WEATHER_FRESH_CACHE_MAX_AGE_MILLIS &&
                (!wantQWeather || bundle.attribution.primaryProviderId == QWeatherProvider.PROVIDER_ID) &&
                (bundle.hourly.size >= requiredHours.coerceAtMost(24)) &&
                (bundle.daily.size >= requiredDays.coerceAtMost(7))
        }
    }

    private fun parseCoordPair(input: String): WeatherCoordinates? {
        val parts = input.split(',')
        if (parts.size != 2) return null
        val first = parts[0].trim().toDoubleOrNull() ?: return null
        val second = parts[1].trim().toDoubleOrNull() ?: return null
        // 和风习惯为 "lon,lat"，例如 "116.41,39.90"；若 first 超出纬度范围 (-90..90) 则必然是 lon,lat
        val coords = if (kotlin.math.abs(first) > 90.0) {
            WeatherCoordinates(latitude = second, longitude = first)
        } else {
            // 默认遵循和风文档 lon,lat 顺序
            WeatherCoordinates(latitude = second, longitude = first)
        }
        return coords.takeIf { it.isValid() }
    }

    // ==================== 内部状态同步 ====================

    private fun applyConfigChange(nextConfig: WeatherConfig) {
        val slotIds = nextConfig.citySlotIds()
        val activeId = nextConfig.activeCityId?.takeIf { it in slotIds } ?: slotIds.firstOrNull()
        val finalConfig = nextConfig.copy(activeCityId = activeId)
        configStore.saveConfig(finalConfig)

        _workspaceState.update { state ->
            val oldById = state.slots.associateBy { it.slotId }
            val nextSlots = slotIds.map { id ->
                val savedLoc = if (id == WEATHER_AUTO_LOCATION_ID) null
                else finalConfig.savedCities.firstOrNull { it.id == id }
                oldById[id]?.copy(location = oldById[id]?.location ?: savedLoc)
                    ?: CityWeatherSlotState(slotId = id, location = savedLoc)
            }
            state.copy(
                config = finalConfig,
                slots = nextSlots,
                activeSlotId = activeId,
            )
        }
        syncHomeSummaryFromPrimary()
    }

    private fun updateSavedCityMetadata(updated: WeatherLocation) {
        val state = _workspaceState.value
        val nextCities = state.config.savedCities.map { city ->
            if (city.id == updated.id) updated.copy(isCurrentLocation = false) else city
        }
        if (nextCities != state.config.savedCities) {
            val nextConfig = state.config.copy(savedCities = nextCities)
            configStore.saveConfig(nextConfig)
            _workspaceState.update { it.copy(config = nextConfig) }
        }
    }

    private fun updateSlot(
        slotId: String,
        transform: (CityWeatherSlotState) -> CityWeatherSlotState,
    ) {
        _workspaceState.update { state ->
            state.copy(
                slots = state.slots.map { slot ->
                    if (slot.slotId == slotId) transform(slot) else slot
                },
            )
        }
    }

    private fun isPrimarySlot(slotId: String): Boolean {
        val st = _workspaceState.value
        return slotId == (st.activeSlotId ?: st.slots.firstOrNull()?.slotId)
    }

    private fun syncHomeSummaryFromPrimary() {
        val st = _workspaceState.value
        val primary = st.activeSlot ?: return
        val bundle = primary.bundle
        val now = System.currentTimeMillis()
        if (bundle != null) {
            val summary = bundle.toHomeSummary(primary.slotId, isRefreshing = primary.isLoading, now = now)
            _homeSummary.value = summary
            scope.launch(Dispatchers.IO) { cacheStore.writeHomeSummaryFast(summary) }
        } else if (primary.isLoading) {
            _homeSummary.value = WeatherHomeSummary.Loading
        }
    }

    private fun WeatherBundle.toHomeSummary(
        slotId: String,
        isRefreshing: Boolean,
        now: Long,
    ): WeatherHomeSummary.Available = WeatherHomeSummary.Available(
        cityId = slotId,
        cityName = location.name,
        temperatureC = current.temperatureC,
        condition = current.condition,
        conditionText = current.conditionText,
        isDay = current.isDay,
        observedAtEpochMillis = fetchedAtEpochMillis,
        isRefreshing = isRefreshing,
        isStale = isStale(now, WEATHER_DISPLAY_STALE_AGE_MILLIS),
        isCurrentLocation = location.isCurrentLocation,
        highestAlertSeverity = highestAlertSeverity,
        aqiValue = airQuality?.aqi,
        aqiCategory = airQuality?.category,
    )

    fun formatHomeTemperature(celsius: Double): String =
        WeatherUnits.formatTemperature(celsius, _workspaceState.value.config.temperatureUnit, withUnit = false)

    companion object {
        private const val TAG = "KiyoriWeatherRepo"
        private const val MAX_SAVED_CITIES = 12
        const val HOME_REFRESH_INTERVAL_MILLIS = 30L * 60L * 1_000L

        @Volatile
        private var instance: WeatherRepository? = null

        fun getInstance(context: Context): WeatherRepository =
            instance ?: synchronized(this) {
                instance ?: WeatherRepository(context.applicationContext).also { instance = it }
            }
    }
}
