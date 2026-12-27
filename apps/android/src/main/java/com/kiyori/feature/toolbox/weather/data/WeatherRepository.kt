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
import com.kiyori.feature.toolbox.weather.domain.WeatherCityPolicy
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 由仓库在配置同步区使用。删除城市淘汰在途查询，不打断其他城市独立的槽位刷新。 */
internal class WeatherPublication {
    class Ticket internal constructor(val route: Long, val cities: Long)
    private var route = 0L
    private var cities = 0L

    fun capture() = Ticket(route, cities)
    fun resetRoute() { route++ }
    fun forgetCity() { cities++ }

    fun publish(ticket: Ticket, checkCities: Boolean, commit: () -> Unit): Boolean {
        if (ticket.route != route || (checkCities && ticket.cities != cities)) return false
        commit()
        return true
    }
}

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
    private val publication = WeatherPublication()
    private var observedGeneration = 0L

    private class Route(
        val credentials: QWeatherSnapshot,
        val mode: WeatherSourceMode,
        val ticket: WeatherPublication.Ticket,
        val forSlot: Boolean,
    ) {
        val qweatherProvider by lazy { QWeatherProvider({ credentials }) }
        fun shouldUseQWeather(): Boolean = when (mode) {
            WeatherSourceMode.SMART_AUTO -> credentials.status().isReady
            WeatherSourceMode.QWEATHER_ONLY -> true
            WeatherSourceMode.FREE_ONLY -> false
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshJobs = ConcurrentHashMap<String, Job>()
    private val aiQueryCache = WeatherQueryCache()
    @Volatile
    private var slotsHydratedFromDisk = false

    private val _workspaceState = MutableStateFlow(buildInitialWorkspaceState())
    val workspaceState: StateFlow<WeatherWorkspaceState> = _workspaceState.asStateFlow()

    private val _homeSummary = MutableStateFlow(buildInitialHomeSummary(_workspaceState.value))
    val homeSummary: StateFlow<WeatherHomeSummary> = _homeSummary.asStateFlow()

    private fun buildInitialWorkspaceState(): WeatherWorkspaceState {
        val config = configStore.loadConfig()
        val snapshot = configStore.readQWeatherSnapshot()
        observedGeneration = snapshot.generation
        val qwStatus = snapshot.status()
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
        val now = System.currentTimeMillis()
        return WeatherCachePolicy.summary(initial, cacheStore.readHomeSummaryFast(now), now)
    }

    /** 懒加载所有槽位的磁盘缓存（进入全屏天气应用时触发一次，避免拖慢软件首页冷启动）。 */
    fun ensureHydrated() {
        refreshPermissionAndCredentialsSnapshot()
        if (slotsHydratedFromDisk) return
        val route = captureRoute()
        slotsHydratedFromDisk = true
        scope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val slotIds = _workspaceState.value.slots.map { it.slotId }
            val loaded = slotIds.associateWith { id -> cacheStore.readBundle(id, now) }
            withContext(Dispatchers.Main.immediate) {
                route.publish {
                    _workspaceState.update { state ->
                        state.copy(
                            slots = state.slots.map { slot ->
                                val cached = WeatherCachePolicy.forSlot(
                                    loaded[slot.slotId], slot.slotId, route.shouldUseQWeather(), System.currentTimeMillis(),
                                )
                                if (slot.bundle == null && cached != null) {
                                    slot.copy(
                                        location = cached.location,
                                        bundle = cached,
                                        isStale = !WeatherCachePolicy.fresh(cached.fetchedAtEpochMillis, now),
                                    )
                                } else slot
                            },
                        )
                    }
                    syncHomeSummaryFromPrimary()
                }
            }
        }
    }

    fun refreshPermissionAndCredentialsSnapshot() {
        val perm = locationResolver.hasLocationPermission()
        configStore.withQWeatherSnapshot { snapshot ->
            observeCredentialsLocked(snapshot)
            _workspaceState.update { it.copy(hasLocationPermission = perm) }
        }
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
            refreshJobs.remove(WEATHER_AUTO_LOCATION_ID)?.cancel()
            val currentHome = _homeSummary.value
            if (currentHome !is WeatherHomeSummary.Available && _workspaceState.value.config.savedCities.isEmpty()) {
                _homeSummary.value = WeatherHomeSummary.PermissionDenied
            }
            _workspaceState.update { state ->
                state.copy(
                    slots = state.slots.map { slot ->
                        if (slot.slotId == WEATHER_AUTO_LOCATION_ID) {
                            slot.copy(
                                isLoading = false,
                                errorReason = WeatherFailureReason.PERMISSION_DENIED,
                                errorMessage = "定位权限未授予，可重新授权或直接搜索添加城市",
                            )
                        } else slot
                    },
                )
            }
            syncHomeSummaryFromPrimary()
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
        val route = captureRoute(forSlot = true)
        val state = _workspaceState.value
        val slot = state.slots.firstOrNull { it.slotId == slotId } ?: return
        val existingJob = refreshJobs[slotId]
        if (existingJob?.isActive == true && !force) return
        if (force) existingJob?.cancel()

        val now = System.currentTimeMillis()
        val useQWeather = route.shouldUseQWeather()
        val inMemory = WeatherCachePolicy.forSlot(slot.bundle, slotId, useQWeather, now)
        if (!force && inMemory != null && WeatherCachePolicy.fresh(inMemory.fetchedAtEpochMillis, now)) {
            return
        }

        // 未授权自动定位且无任何手动城市：若是首页后台自动刷新则静默保持引导态；主动强制刷新仍尝试 IP 粗定位兜底。
        if (slotId == WEATHER_AUTO_LOCATION_ID && !locationResolver.hasLocationPermission() && !force) {
            if (isPrimarySlot(slotId)) syncHomeSummaryFromPrimary()
            return
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val attemptAt = System.currentTimeMillis()
            try {
                val diskCached = inMemory ?: withContext(Dispatchers.IO) {
                    WeatherCachePolicy.forSlot(cacheStore.readBundle(slotId, attemptAt), slotId, useQWeather, attemptAt)
                }
                val fresh = diskCached != null && WeatherCachePolicy.fresh(diskCached.fetchedAtEpochMillis, attemptAt)
                val refresh = force || !fresh
                val accepted = route.publish {
                    updateSlot(slotId) { current ->
                        current.copy(
                            location = diskCached?.location ?: current.location,
                            bundle = diskCached,
                            isLoading = refresh,
                            errorReason = null,
                            errorMessage = null,
                            isStale = diskCached != null && !fresh,
                        )
                    }
                    if (isPrimarySlot(slotId)) syncHomeSummaryFromPrimary()
                    if (refresh) _workspaceState.update {
                        it.copy(diagnostics = it.diagnostics.copy(lastAttemptAtMillis = attemptAt))
                    }
                }
                if (!accepted) return@launch
                if (!refresh) return@launch
                val resolvedTarget = if (slotId == WEATHER_AUTO_LOCATION_ID) {
                    val autoCoords = locationResolver.resolveAutoCoordinates()
                    val resolvedLoc = locationResolver.resolveCityMetadata(
                        coordinates = autoCoords.coordinates,
                        ipHintCity = autoCoords.hintCity,
                        previousLocation = diskCached?.location,
                        qweatherProvider = route.qweatherProvider.takeIf { useQWeather },
                    )
                    resolvedLoc to autoCoords.sourceLabel
                } else {
                    val manualLoc = slot.location
                        ?: _workspaceState.value.config.savedCities.firstOrNull { it.id == slotId }
                        ?: throw WeatherProviderException(WeatherFailureReason.LOCATION_UNAVAILABLE, "城市配置缺失")
                    manualLoc to "手动城市"
                }

                val bundle = route.fetchWeatherByRouting(
                    location = resolvedTarget.first,
                    locationSourceLabel = resolvedTarget.second,
                )

                // 编码在后台完成。取消检查、SharedPreferences.apply 和发布在主线程依序执行，
                // 避免较早的刷新在新刷新或删除城市之后才写入缓存。
                val encoded = withContext(Dispatchers.Default) { WeatherCacheStore.encodeBundle(bundle) }
                route.publish {
                    cacheStore.writeEncodedBundle(slotId, encoded)
                    aiQueryCache.put(bundle)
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
                    if (isPrimarySlot(slotId)) syncHomeSummaryFromPrimary()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: WeatherLocationException) {
                route.handleSlotFailure(slotId, error.reason, error.message ?: "定位失败")
            } catch (error: WeatherProviderException) {
                route.handleSlotFailure(slotId, error.reason, error.message ?: "天气拉取失败")
            } catch (error: Exception) {
                val safeMsg = WeatherHttpClient.redactSecret(
                    "${error.javaClass.simpleName}: ${error.message.orEmpty()}",
                    route.credentials.apiKey,
                )
                AppLogger.w(TAG, "Weather refresh failed for $slotId: $safeMsg")
                route.handleSlotFailure(slotId, WeatherFailureReason.NETWORK_UNAVAILABLE, "网络请求失败，请检查网络连接后重试")
            }
        }
        configStore.withQWeatherSnapshot { current ->
            observeCredentialsLocked(current)
            val registered = publication.publish(route.ticket, checkCities = true) {
                refreshJobs.put(slotId, job)?.cancel()
                job.invokeOnCompletion { refreshJobs.remove(slotId, job) }
            }
            if (!registered) job.cancel()
        }
        job.start()
    }

    private suspend fun Route.handleSlotFailure(
        slotId: String,
        reason: WeatherFailureReason,
        message: String,
    ) = publish {
        val redacted = WeatherHttpClient.redactSecret(message, credentials.apiKey)
        AppLogger.w(TAG, "Weather slot $slotId failure ($reason): $redacted")
        updateSlot(slotId) { current ->
            current.copy(
                isLoading = false,
                isStale = current.bundle?.let { !WeatherCachePolicy.fresh(it.fetchedAtEpochMillis, System.currentTimeMillis()) } == true,
                errorReason = reason,
                errorMessage = redacted,
            )
        }
        _workspaceState.update {
            it.copy(diagnostics = it.diagnostics.copy(lastErrorDetail = "${reason.name}: $redacted"))
        }
        if (isPrimarySlot(slotId)) syncHomeSummaryFromPrimary()
    }

    private fun observeCredentialsLocked(snapshot: QWeatherSnapshot) {
        if (snapshot.generation == observedGeneration) return
        observedGeneration = snapshot.generation
        _workspaceState.update { it.copy(qweatherStatus = snapshot.status()) }
        if (_workspaceState.value.config.sourceMode == WeatherSourceMode.FREE_ONLY) {
            // 免费模式的默认城市仍来自环境，不能沿用旧查询。
            publication.forgetCity()
            slotsHydratedFromDisk = false
            aiQueryCache.clear()
        } else {
            resetWeatherRouteLocked()
        }
    }

    private fun captureRoute(forSlot: Boolean = false): Route = configStore.withQWeatherSnapshot { snapshot ->
        observeCredentialsLocked(snapshot)
        Route(snapshot, _workspaceState.value.config.sourceMode, publication.capture(), forSlot)
    }

    private suspend fun Route.publish(commit: () -> Unit): Boolean {
        val context = currentCoroutineContext()
        return configStore.withQWeatherSnapshot { current ->
            context.ensureActive()
            observeCredentialsLocked(current)
            // 槽位任务已在同一同步区登记，删除对应城市时会单独取消。
            publication.publish(ticket, checkCities = !forSlot, commit = commit)
        }
    }

    private suspend fun Route.requireCurrent(commit: () -> Unit = {}) {
        if (!publish(commit = commit)) {
            throw WeatherProviderException(WeatherFailureReason.INVALID_RESPONSE, "天气配置或城市已变更，本次查询结果已过期。")
        }
    }

    private suspend fun <T> query(block: suspend Route.() -> T): T {
        val route = captureRoute()
        val result = try {
            route.block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            route.requireCurrent()
            throw error
        }
        route.requireCurrent()
        return result
    }

    private suspend fun Route.fetchWeatherByRouting(
        location: WeatherLocation,
        locationSourceLabel: String,
        hourlyHours: Int = 48,
        dailyDays: Int = 10,
    ): WeatherBundle {
        requireCurrent()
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

    private suspend fun Route.fetchFreeWeatherWithBackup(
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
            requireCurrent()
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
        this.query { searchInRoute(query, adminFilter) }

    private suspend fun Route.searchInRoute(query: String, adminFilter: String?): List<WeatherLocation> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()
            val offline = WeatherLocationResolver.searchOfflineCities(trimmed)
            val preferOnline = shouldUseQWeather()
            val online = weatherResult {
                if (preferOnline) qweatherProvider.searchCities(trimmed, adminFilter, 20)
                else openMeteoProvider.searchCities(trimmed, adminFilter, 20)
            }
            val matches = WeatherCityPolicy.searchMatches(online.getOrNull().orEmpty(), offline, preferOnline, adminFilter)
            if (matches.isEmpty()) online.getOrThrow()
            matches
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
        val config = _workspaceState.value.config
        val next = WeatherCityPolicy.add(config, city)
        val targetId = requireNotNull(next.activeCityId)
        if (next != config) applyConfigChange(next)
        refreshSlot(targetId, force = next.savedCities.size > config.savedCities.size)
        return targetId
    }

    fun removeCity(slotId: String) {
        if (slotId == WEATHER_AUTO_LOCATION_ID) {
            setUseAutoLocation(false)
            return
        }
        val state = _workspaceState.value
        val nextConfig = WeatherCityPolicy.remove(state.config, slotId)
        if (nextConfig == state.config) return
        configStore.withQWeatherSnapshot {
            forgetSlotLocked(slotId)
            applyConfigChange(nextConfig)
        }
        if (state.activeSlotId == slotId) refreshPrimary()
    }

    private fun forgetSlotLocked(id: String) {
        publication.forgetCity()
        slotsHydratedFromDisk = false
        refreshJobs.remove(id)?.cancel()
        aiQueryCache.remove(id)
        cacheStore.removeBundle(id)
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
        configStore.withQWeatherSnapshot {
            if (!enabled) forgetSlotLocked(WEATHER_AUTO_LOCATION_ID)
            applyConfigChange(nextConfig)
        }
        if (enabled || nextActive != state.activeSlotId) refreshPrimary()
    }

    // ==================== 设置与和风配置 ====================

    fun setSourceMode(mode: WeatherSourceMode) {
        val current = _workspaceState.value.config
        if (current.sourceMode == mode) return
        val next = current.copy(sourceMode = mode)
        configStore.withQWeatherSnapshot {
            configStore.saveConfig(next)
            _workspaceState.update { it.copy(config = next) }
            resetWeatherRouteLocked()
        }
        refreshAfterRouteChange()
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
        configStore.withQWeatherSnapshot(::observeCredentialsLocked)
        if (_workspaceState.value.config.sourceMode != WeatherSourceMode.FREE_ONLY) {
            refreshAfterRouteChange()
        }
    }

    fun clearQWeatherConfig() {
        configStore.clearQWeatherConfig()
        configStore.withQWeatherSnapshot { snapshot ->
            observedGeneration = snapshot.generation
            val current = _workspaceState.value.config
            val next = if (current.sourceMode == WeatherSourceMode.QWEATHER_ONLY) {
                current.copy(sourceMode = WeatherSourceMode.SMART_AUTO)
            } else current
            configStore.saveConfig(next)
            _workspaceState.update { it.copy(config = next, qweatherStatus = snapshot.status()) }
            resetWeatherRouteLocked()
        }
        refreshAfterRouteChange()
    }

    private fun refreshAfterRouteChange() {
        // 修改数据源不等于用户主动请求 IP 定位。
        refreshPrimary(force = _workspaceState.value.activeSlotId != WEATHER_AUTO_LOCATION_ID || hasLocationPermission())
    }

    private fun resetWeatherRouteLocked() {
        publication.resetRoute()
        refreshJobs.values.toList().forEach { it.cancel() }
        aiQueryCache.clear()
        // 来源或同源密钥变化后不能再从旧槽位文件填回内存。
        _workspaceState.value.slots.forEach { cacheStore.removeBundle(it.slotId) }
        _workspaceState.update { state ->
            state.copy(
                slots = state.slots.map { CityWeatherSlotState(it.slotId, it.location) },
                diagnostics = WeatherDiagnostics(),
            )
        }
        _homeSummary.value = WeatherCachePolicy.summary(_workspaceState.value, null, System.currentTimeMillis())
        cacheStore.writeHomeSummaryFast(null)
    }

    suspend fun testQWeatherConnection(
        overrideHost: String? = null,
        overrideKey: String? = null,
    ): QWeatherConnectivityResult =
        QWeatherProvider(configStore::readQWeatherSnapshot).testConnectivity(overrideHost, overrideKey)

    // ==================== AI 工具统一入口（复用缓存 + 多源路由） ====================

    fun isQWeatherReady(): Boolean = configStore.readQWeatherStatus().isReady

    fun getQWeatherStatusSnapshot() = configStore.readQWeatherStatus()

    /**
     * AI 工具城市解析：
     * - 显式传入 `city`：支持城市名、和风 Location ID（9位数字）、`lon,lat` 坐标；
     * - 缺省或 `"current"` / `"当前位置"`：优先 `QWEATHER_DEFAULT_CITY` -> 当前天气 App 主城市 -> 自动定位！
     */
    suspend fun resolveLocationForAi(
        cityInput: String?,
        adminFilter: String? = null,
    ): WeatherLocation = query { resolveLocation(cityInput, adminFilter) }

    private suspend fun Route.resolveLocation(cityInput: String?, adminFilter: String? = null): WeatherLocation {
        val raw = cityInput?.trim().orEmpty()
        val effectiveInput = when {
            raw.isNotEmpty() && raw.lowercase() != "current" && raw != "当前位置" && raw != "当前" -> raw
            else -> {
                val envDefault = credentials.defaultCity?.trim().orEmpty()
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
                weatherResult { qweatherProvider.reverseLookup(coords.latitude, coords.longitude) }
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
            val state = _workspaceState.value
            WeatherCityPolicy.findSaved(state.config.savedCities, effectiveInput)?.let { return it }
            val auto = state.slots.firstOrNull { it.slotId == WEATHER_AUTO_LOCATION_ID }?.location
            if (auto != null) WeatherCityPolicy.findSaved(listOf(auto), effectiveInput)?.let { return it }
        }

        val matches = searchInRoute(effectiveInput, adminFilter)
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
    ): WeatherBundle = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            findFreshCachedBundle(location, now, hourlyHours, dailyDays)?.let { return@query it }
        }
        val bundle = fetchWeatherByRouting(
            location = location,
            locationSourceLabel = if (location.isCurrentLocation) "自动定位" else "AI 查询",
            hourlyHours = hourlyHours,
            dailyDays = dailyDays,
        )
        requireCurrent { aiQueryCache.put(bundle) }
        bundle
    }

    suspend fun fetchHourlyForAi(cityInput: String?, hours: Int): Pair<WeatherLocation, List<HourlyForecastItem>> = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        if (shouldUseQWeather()) {
            return@query location to qweatherProvider.fetchHourlyForAi(location, hours)
        }
        val bundle = fetchWeatherByRouting(location, "AI 查询", hourlyHours = hours.coerceAtMost(168), dailyDays = 7)
        bundle.location to bundle.hourly.take(hours)
    }

    suspend fun fetchDailyForAi(cityInput: String?, days: Int): Triple<WeatherLocation, List<DailyForecastItem>, String> = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        if (shouldUseQWeather()) {
            val (items, apiVer) = qweatherProvider.fetchDailyForAi(location, days)
            return@query Triple(location, items, apiVer)
        }
        val bundle = fetchWeatherByRouting(location, "AI 查询", hourlyHours = 24, dailyDays = days.coerceAtMost(16))
        Triple(bundle.location, bundle.daily.take(days), bundle.attribution.primaryProviderId)
    }

    suspend fun fetchAirQualityForAi(
        cityInput: String?,
        period: String,
    ): Triple<WeatherLocation, AirQualityInfo?, JsonObject?> = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        if (shouldUseQWeather()) {
            val raw = qweatherProvider.fetchAirQualityRaw(location, period)
            val parsed = if (period == "current") QWeatherProvider.parseAirQualityV1(raw) else null
            return@query Triple(location, parsed, raw)
        }
        if (period != "current") {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "免费气象源仅支持实时空气质量（period=current）；逐小时/多日 AQI 需在天气设置中配置和风天气",
            )
        }
        val aqi = openMeteoProvider.fetchAirQualityOnly(location)
        Triple(location, aqi, null)
    }

    suspend fun fetchAlertsForAi(cityInput: String?): Pair<WeatherLocation, List<WeatherAlert>> = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        if (!shouldUseQWeather()) {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "官方气象灾害预警需配置和风天气（请在「工具箱 → 天气 → 设置」中填写专属 API Host 与 Key）",
            )
        }
        location to qweatherProvider.fetchAlertsForAi(location)
    }

    suspend fun fetchIndicesForAi(
        cityInput: String?,
        days: Int,
        types: String,
    ): Pair<WeatherLocation, List<LifeIndex>> = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        if (!shouldUseQWeather()) {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "生活指数需配置和风天气（请在「工具箱 → 天气 → 设置」中填写专属 API Host 与 Key）",
            )
        }
        location to qweatherProvider.fetchIndicesForAi(location, days, types)
    }

    suspend fun fetchMinutelyForAi(cityInput: String?): Pair<WeatherLocation, MinutelyPrecipitation> = query {
        val location = resolveLocation(cityInput)
        requireCurrent()
        if (!shouldUseQWeather()) {
            throw WeatherProviderException(
                WeatherFailureReason.QWEATHER_NOT_CONFIGURED,
                "中国 2 小时分钟级降水需配置和风天气（请在「工具箱 → 天气 → 设置」中填写专属 API Host 与 Key）",
            )
        }
        location to qweatherProvider.fetchMinutelyForAi(location)
    }

    private fun Route.findFreshCachedBundle(
        location: WeatherLocation,
        now: Long,
        requiredHours: Int,
        requiredDays: Int,
    ): WeatherBundle? {
        val candidates = _workspaceState.value.slots.mapNotNull { it.bundle } + aiQueryCache.candidates(now)
        return WeatherCachePolicy.query(candidates, location, shouldUseQWeather(), now, requiredHours, requiredDays)
    }

    private fun parseCoordPair(input: String): WeatherCoordinates? {
        val parts = input.split(',')
        if (parts.size != 2) return null
        val first = parts[0].trim().toDoubleOrNull() ?: return null
        val second = parts[1].trim().toDoubleOrNull() ?: return null
        // 工具契约固定经度在前，不能根据数值猜测顺序。
        return WeatherCoordinates(latitude = second, longitude = first).takeIf { it.isValid() }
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
        val before = _homeSummary.value as? WeatherHomeSummary.Available
        val next = WeatherCachePolicy.summary(_workspaceState.value, before, System.currentTimeMillis())
        _homeSummary.value = next
        if (next != before) cacheStore.writeHomeSummaryFast(next as? WeatherHomeSummary.Available)
    }

    fun formatHomeTemperature(celsius: Double): String =
        WeatherUnits.formatTemperature(celsius, _workspaceState.value.config.temperatureUnit, withUnit = false)

    companion object {
        private const val TAG = "KiyoriWeatherRepo"
        const val HOME_REFRESH_INTERVAL_MILLIS = 30L * 60L * 1_000L

        @Volatile
        private var instance: WeatherRepository? = null

        fun getInstance(context: Context): WeatherRepository =
            instance ?: synchronized(this) {
                instance ?: WeatherRepository(context.applicationContext).also { instance = it }
            }
    }
}
