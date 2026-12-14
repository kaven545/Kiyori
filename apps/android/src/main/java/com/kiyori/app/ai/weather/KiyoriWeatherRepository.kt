package com.kiyori.app.ai.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.platform.util.AppLogger
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

internal class KiyoriWeatherRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val geocoder by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Geocoder(appContext, Locale.getDefault())
    }
    // 天气请求间隔 30 分钟且仅拉取轻量 JSON：禁用空闲连接复用与 H2/Happy Eyeballs 竞速，
    // 避免 NAT/代理热切换或 IPv6 瞬断在 Conscrypt TLS 握手阶段触发 SSLHandshakeException(EOF)。
    private val client by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OkHttpClient.Builder()
            .applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
            .connectionPool(ConnectionPool(0, 1L, TimeUnit.MILLISECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .fastFallback(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(WEATHER_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(WEATHER_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(WEATHER_REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
    private val preferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _config = MutableStateFlow(loadPersistedConfig())
    val config: StateFlow<KiyoriWeatherConfig> = _config.asStateFlow()

    private val _diagnostics = MutableStateFlow(KiyoriWeatherDiagnostics())
    val diagnostics: StateFlow<KiyoriWeatherDiagnostics> = _diagnostics.asStateFlow()

    private val _state = MutableStateFlow(resolveInitialState())
    val state: StateFlow<KiyoriWeatherState> = _state.asStateFlow()

    private var refreshJob: Job? = null
    private var lastSuccessfulRefreshAt = 0L

    private fun loadPersistedConfig(): KiyoriWeatherConfig =
        decodeKiyoriWeatherConfig(preferences.getString(CONFIG_KEY, null))

    private fun resolveInitialState(): KiyoriWeatherState {
        val cached = decodeKiyoriWeatherSnapshotAllowStale(
            json = preferences.getString(SNAPSHOT_KEY, null).orEmpty(),
            nowEpochMillis = System.currentTimeMillis(),
        )
        if (cached != null) {
            val stale = System.currentTimeMillis() - cached.observedAtEpochMillis > KIYORI_WEATHER_SNAPSHOT_MAX_AGE_MILLIS
            return cached.toAvailableState(isRefreshing = false, isStale = stale)
        }
        val cfg = _config.value
        return if (cfg.mode == KiyoriWeatherLocationMode.MANUAL && cfg.manualCity != null) {
            KiyoriWeatherState.Loading
        } else if (hasLocationPermission()) {
            KiyoriWeatherState.Loading
        } else {
            KiyoriWeatherState.PermissionRequired
        }
    }

    fun formatTemperature(celsius: Double, withUnit: Boolean = false): String =
        formatKiyoriTemperature(celsius, _config.value.useFahrenheit, withUnit = withUnit)

    fun setAutoLocation() {
        val next = _config.value.copy(mode = KiyoriWeatherLocationMode.AUTO)
        _config.value = next
        persistConfig(next)
        lastSuccessfulRefreshAt = 0L
        refresh(force = true)
    }

    fun selectManualCity(city: KiyoriWeatherCityPreset) {
        val updatedSaved = (listOf(city) + _config.value.savedCities.filterNot {
            it.name == city.name && kotlin.math.abs(it.latitude - city.latitude) < 0.05 && kotlin.math.abs(it.longitude - city.longitude) < 0.05
        }).take(MAX_SAVED_CITIES)
        val next = _config.value.copy(
            mode = KiyoriWeatherLocationMode.MANUAL,
            manualCity = city,
            savedCities = updatedSaved,
        )
        _config.value = next
        persistConfig(next)
        lastSuccessfulRefreshAt = 0L
        refresh(force = true)
    }

    fun removeSavedCity(city: KiyoriWeatherCityPreset) {
        val nextSaved = _config.value.savedCities.filterNot { it.name == city.name }
        val currentManual = _config.value.manualCity
        val next = if (currentManual?.name == city.name) {
            val replacement = nextSaved.firstOrNull()
            _config.value.copy(
                mode = if (replacement != null) KiyoriWeatherLocationMode.MANUAL else KiyoriWeatherLocationMode.AUTO,
                manualCity = replacement,
                savedCities = nextSaved,
            )
        } else {
            _config.value.copy(savedCities = nextSaved)
        }
        _config.value = next
        persistConfig(next)
        if (currentManual?.name == city.name) {
            lastSuccessfulRefreshAt = 0L
            refresh(force = true)
        }
    }

    fun setUseFahrenheit(enabled: Boolean) {
        if (_config.value.useFahrenheit == enabled) return
        val next = _config.value.copy(useFahrenheit = enabled)
        _config.value = next
        persistConfig(next)
    }

    suspend fun searchCities(query: String): List<KiyoriWeatherCityPreset> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val offline = searchOfflineCities(trimmed)
        val online = runCatching {
            val url = OPEN_METEO_GEOCODING_URL.toHttpUrl()
                .newBuilder()
                .addQueryParameter("name", trimmed)
                .addQueryParameter("count", "10")
                .addQueryParameter("language", Locale.getDefault().language.ifBlank { "zh" })
                .addQueryParameter("format", "json")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else parseOpenMeteoGeocodingResults(resp.body.string())
            }
        }.getOrDefault(emptyList())
        val merged = LinkedHashMap<String, KiyoriWeatherCityPreset>()
        (offline + online).forEach { city ->
            val key = "${city.name}|${city.admin}"
            if (key !in merged) merged[key] = city
        }
        merged.values.take(15)
    }

    fun refresh(force: Boolean = false) {
        val currentConfig = _config.value
        val isManual = currentConfig.mode == KiyoriWeatherLocationMode.MANUAL && currentConfig.manualCity != null
        if (!isManual && !hasLocationPermission()) {
            // 若已有缓存快照且非手动模式，先保持展示或允许用户点击进手动设置；无缓存时提示授权
            if (_state.value !is KiyoriWeatherState.Available) {
                _state.value = KiyoriWeatherState.PermissionRequired
            }
            return
        }
        if (refreshJob?.isActive == true && !force) {
            return
        }
        if (force) {
            refreshJob?.cancel()
        }
        val now = SystemClock.elapsedRealtime()
        if (
            !force &&
                _state.value is KiyoriWeatherState.Available &&
                !(state.value as KiyoriWeatherState.Available).isStale &&
                now - lastSuccessfulRefreshAt < REFRESH_INTERVAL_MILLIS
        ) {
            return
        }

        refreshJob =
            scope.launch {
                val attemptTime = System.currentTimeMillis()
                _diagnostics.value = _diagnostics.value.copy(lastAttemptAtMillis = attemptTime)
                val cachedSnapshot = readSnapshot(allowStale = true)
                _state.value = _state.value.beginRefresh()
                if (_state.value !is KiyoriWeatherState.Available && cachedSnapshot != null) {
                    val stale = attemptTime - cachedSnapshot.observedAtEpochMillis > KIYORI_WEATHER_SNAPSHOT_MAX_AGE_MILLIS
                    _state.value = cachedSnapshot.toAvailableState(isRefreshing = true, isStale = stale)
                }
                try {
                    val resolvedLocation = if (isManual) {
                        val manual = requireNotNull(currentConfig.manualCity)
                        ResolvedWeatherLocation(
                            coordinates = KiyoriWeatherCoordinates(manual.latitude, manual.longitude),
                            hintCity = manual.name,
                            sourceLabel = "手动指定",
                            isManual = true,
                        )
                    } else {
                        resolveAutoLocation()
                    }

                    val (city, currentWeather) =
                        coroutineScope {
                            val cityDeferred = async {
                                if (resolvedLocation.isManual && !resolvedLocation.hintCity.isNullOrBlank()) {
                                    resolvedLocation.hintCity
                                } else {
                                    resolveCityResilient(
                                        coordinates = resolvedLocation.coordinates,
                                        ipHintCity = resolvedLocation.hintCity,
                                        cachedSnapshot = cachedSnapshot,
                                    )
                                }
                            }
                            val weatherDeferred = async {
                                requestCurrentWeatherWithFallback(resolvedLocation.coordinates)
                            }
                            cityDeferred.await() to weatherDeferred.await()
                        }

                    val observedAtEpochMillis = System.currentTimeMillis()
                    val enrichedDetails = (currentWeather.details ?: KiyoriWeatherDetails()).copy(
                        locationSource = resolvedLocation.sourceLabel,
                    )
                    val snapshot =
                        KiyoriWeatherSnapshot(
                            city = city,
                            temperatureCelsius = currentWeather.temperatureCelsius,
                            visual = currentWeather.visual,
                            observedAtEpochMillis = observedAtEpochMillis,
                            latitude = resolvedLocation.coordinates.latitude,
                            longitude = resolvedLocation.coordinates.longitude,
                            details = enrichedDetails,
                            isManualLocation = resolvedLocation.isManual,
                        )
                    lastSuccessfulRefreshAt = SystemClock.elapsedRealtime()
                    _diagnostics.value = KiyoriWeatherDiagnostics(
                        lastAttemptAtMillis = attemptTime,
                        lastSuccessAtMillis = observedAtEpochMillis,
                        locationSource = resolvedLocation.sourceLabel,
                        weatherSource = enrichedDetails.sourceName,
                        lastErrorDetail = null,
                    )
                    _state.value = snapshot.toAvailableState(isRefreshing = false, isStale = false)
                    persistSnapshot(snapshot)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: KiyoriWeatherException) {
                    val causeSummary =
                        error.cause?.let { cause ->
                            "${cause.javaClass.simpleName}: ${cause.message.orEmpty()}"
                        } ?: error.reason.name
                    AppLogger.w(
                        TAG,
                        "Unable to refresh Kiyori Home weather: reason=${error.reason} cause=$causeSummary",
                    )
                    _diagnostics.value = _diagnostics.value.copy(lastErrorDetail = "${error.reason.name}: $causeSummary")
                    _state.value = _state.value.finishRefreshFailure(error.reason)
                } catch (error: KiyoriWeatherResponseException) {
                    AppLogger.e(TAG, "Invalid current-weather response", error)
                    _diagnostics.value = _diagnostics.value.copy(lastErrorDetail = error.message ?: "INVALID_RESPONSE")
                    _state.value =
                        _state.value.finishRefreshFailure(KiyoriWeatherFailure.INVALID_RESPONSE)
                } catch (error: Exception) {
                    AppLogger.e(TAG, "Unexpected Kiyori Home weather failure", error)
                    _diagnostics.value = _diagnostics.value.copy(lastErrorDetail = "${error.javaClass.simpleName}: ${error.message.orEmpty()}")
                    _state.value =
                        _state.value.finishRefreshFailure(KiyoriWeatherFailure.NETWORK_UNAVAILABLE)
                }
            }
    }

    fun recordPermissionResult(isGranted: Boolean) {
        if (isGranted) {
            refresh(force = true)
        } else {
            if (_state.value !is KiyoriWeatherState.Available) {
                _state.value = KiyoriWeatherState.PermissionDenied
            }
        }
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @Composable
    fun RenderWeatherOverlays(
        showDetailSheet: Boolean,
        onDismissDetail: () -> Unit,
        showSettingsSheet: Boolean,
        onDismissSettings: () -> Unit,
        onOpenSettingsFromDetail: () -> Unit,
        onRequestLocationPermission: () -> Unit,
        onWeatherSearch: (String) -> Unit,
    ) {
        if (showDetailSheet) {
            KiyoriWeatherDetailSheet(
                repository = this,
                onDismiss = onDismissDetail,
                onOpenSettings = onOpenSettingsFromDetail,
                onWeatherSearch = onWeatherSearch,
            )
        }
        if (showSettingsSheet) {
            KiyoriWeatherSettingsSheet(
                repository = this,
                onDismiss = onDismissSettings,
                onRequestLocationPermission = onRequestLocationPermission,
            )
        }
    }

    private data class ResolvedWeatherLocation(
        val coordinates: KiyoriWeatherCoordinates,
        val hintCity: String?,
        val sourceLabel: String,
        val isManual: Boolean,
    )

    @SuppressLint("MissingPermission")
    private suspend fun resolveAutoLocation(): ResolvedWeatherLocation {
        val locationEnabled = LocationManagerCompat.isLocationEnabled(locationManager)
        val nowEpochMillis = System.currentTimeMillis()
        if (locationEnabled) {
            val allCandidates = withContext(Dispatchers.IO) {
                val providers = linkedSetOf<String>().apply {
                    addAll(locationManager.getProviders(true))
                    add(LocationManager.PASSIVE_PROVIDER)
                }
                providers.mapNotNull { provider ->
                    runCatching { locationManager.getLastKnownLocation(provider)?.toCandidate(provider) }.getOrNull()
                }
            }
            // Tier 1: 30 分钟内新鲜系统缓存定位
            val fresh = selectRecentKiyoriWeatherLocation(
                candidates = allCandidates,
                nowEpochMillis = nowEpochMillis,
                maxAgeMillis = KIYORI_WEATHER_LAST_KNOWN_MAX_AGE_MILLIS,
            )
            if (fresh != null) {
                return ResolvedWeatherLocation(fresh.coordinates, null, "系统定位 (${fresh.provider})", isManual = false)
            }
            // Tier 2: 多 Provider 轮询实时定位（Fused -> Network -> GPS）
            val live = readCurrentLocationMultiProvider()
            if (live != null) {
                return live
            }
            // Tier 3: 24 小时内系统缓存位置（城市天气对小时级旧位置完全容忍）
            val stale = selectRecentKiyoriWeatherLocation(
                candidates = allCandidates,
                nowEpochMillis = nowEpochMillis,
                maxAgeMillis = KIYORI_WEATHER_STALE_LOCATION_MAX_AGE_MILLIS,
            )
            if (stale != null) {
                return ResolvedWeatherLocation(stale.coordinates, null, "历史定位 (${stale.provider})", isManual = false)
            }
        }
        // Tier 4: 室内 GPS/NLP 全部无响应或系统定位关闭时，走轻量 IP 城市级粗定位兜底
        val ipLocation = requestIpFallbackLocation()
        if (ipLocation != null) {
            return ResolvedWeatherLocation(ipLocation.coordinates, ipLocation.city, ipLocation.source, isManual = false)
        }
        if (!locationEnabled) {
            throw KiyoriWeatherException(KiyoriWeatherFailure.LOCATION_DISABLED)
        }
        throw KiyoriWeatherException(KiyoriWeatherFailure.LOCATION_UNAVAILABLE)
    }

    @SuppressLint("MissingPermission")
    private suspend fun readCurrentLocationMultiProvider(): ResolvedWeatherLocation? {
        val orderedProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { provider ->
            runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        for (provider in orderedProviders) {
            val timeoutMs = if (provider == LocationManager.GPS_PROVIDER) 6_000L else 4_500L
            val location = runCatching {
                withTimeout(timeoutMs) {
                    suspendCancellableCoroutine<Location?> { continuation ->
                        val cancellationSignal = CancellationSignal()
                        continuation.invokeOnCancellation { cancellationSignal.cancel() }
                        LocationManagerCompat.getCurrentLocation(
                            locationManager,
                            provider,
                            cancellationSignal,
                            ContextCompat.getMainExecutor(appContext),
                        ) { currentLocation ->
                            if (continuation.isActive) {
                                continuation.resumeWith(Result.success(currentLocation))
                            }
                        }
                    }
                }
            }.getOrNull()
            val coords = location?.toCoordinates()
            if (coords != null && isValidKiyoriWeatherCoordinates(coords)) {
                return ResolvedWeatherLocation(coords, null, "实时定位 ($provider)", isManual = false)
            }
        }
        return null
    }

    private suspend fun requestIpFallbackLocation(): KiyoriIpLocationResult? = withContext(Dispatchers.IO) {
        val geoJs = runCatching {
            val req = Request.Builder()
                .url(GEOJS_IP_URL)
                .header("Accept", "application/json")
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) parseGeoJsIpLocation(resp.body.string()) else null
            }
        }.getOrNull()
        if (geoJs != null) return@withContext geoJs

        runCatching {
            val req = Request.Builder()
                .url(IPWHOIS_URL)
                .header("Accept", "application/json")
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) parseIpWhoIsLocation(resp.body.string()) else null
            }
        }.getOrNull()
    }

    /**
     * 抗脆弱城市名解析：Geocoder -> BigDataCloud 免 Key 中文逆地理 -> IP 城市 -> 离线城市邻近匹配 -> 同区域旧缓存 -> "当前位置"。
     * 绝不因无 GMS / Geocoder 服务不可用而把已经获取到的天气温度整条链路报错丢弃。
     */
    @Suppress("DEPRECATION")
    private suspend fun resolveCityResilient(
        coordinates: KiyoriWeatherCoordinates,
        ipHintCity: String?,
        cachedSnapshot: KiyoriWeatherSnapshot?,
    ): String = withContext(Dispatchers.IO) {
        // 1. Android 系统 Geocoder（带 3.5 秒超时保护，失败不抛异常）
        val geocoderCity = if (Geocoder.isPresent()) {
            withTimeoutOrNull(3_500L) {
                runCatching {
                    val address = geocoder.getFromLocation(coordinates.latitude, coordinates.longitude, 1)?.singleOrNull()
                    resolveKiyoriWeatherCityName(address?.locality, address?.subAdminArea, address?.adminArea)
                }.getOrNull()
            }
        } else null
        if (!geocoderCity.isNullOrBlank()) return@withContext geocoderCity

        // 2. 在线免 Key 中文逆地理编码（BigDataCloud）
        val onlineCity = withTimeoutOrNull(4_500L) {
            runCatching {
                val url = BIGDATACLOUD_REVERSE_GEOCODE_URL.toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("latitude", coordinates.latitude.toString())
                    .addQueryParameter("longitude", coordinates.longitude.toString())
                    .addQueryParameter("localityLanguage", Locale.getDefault().language.ifBlank { "zh" })
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("Connection", "close")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) parseBigDataCloudCity(resp.body.string()) else null
                }
            }.getOrNull()
        }
        if (!onlineCity.isNullOrBlank()) return@withContext onlineCity

        // 3. IP 粗定位自带城市名
        if (!ipHintCity.isNullOrBlank()) return@withContext ipHintCity

        // 4. 离线中国/全球主要城市 60km 内邻近匹配
        findNearestOfflineCity(coordinates, maxDistanceKm = 60.0)?.let { return@withContext it.name }

        // 5. 同区域旧缓存城市名（35km 内）
        if (cachedSnapshot?.latitude != null && cachedSnapshot.longitude != null) {
            val prevCoords = KiyoriWeatherCoordinates(cachedSnapshot.latitude, cachedSnapshot.longitude)
            if (distanceKmBetween(coordinates, prevCoords) <= 35.0) {
                return@withContext cachedSnapshot.city
            }
        }

        // 6. 最终保底（确保温度与天气状态依然正常呈现）
        "当前位置"
    }

    private suspend fun requestCurrentWeatherWithFallback(
        coordinates: KiyoriWeatherCoordinates,
    ): KiyoriCurrentWeather {
        val openMeteoError: Throwable? = try {
            return requestOpenMeteoWeather(coordinates)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.w(TAG, "Open-Meteo weather request failed, trying wttr.in fallback: ${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            error
        }

        return try {
            requestWttrInWeather(coordinates)
        } catch (error: CancellationException) {
            throw error
        } catch (fallbackError: Exception) {
            AppLogger.w(TAG, "wttr.in weather fallback also failed: ${fallbackError.javaClass.simpleName}: ${fallbackError.message.orEmpty()}")
            when (openMeteoError) {
                is KiyoriWeatherException -> throw openMeteoError
                is KiyoriWeatherResponseException -> throw openMeteoError
                else -> throw KiyoriWeatherException(KiyoriWeatherFailure.NETWORK_UNAVAILABLE, openMeteoError)
            }
        }
    }

    private suspend fun requestOpenMeteoWeather(
        coordinates: KiyoriWeatherCoordinates,
    ): KiyoriCurrentWeather =
        withContext(Dispatchers.IO) {
            val url =
                OPEN_METEO_FORECAST_URL.toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("latitude", coordinates.latitude.toString())
                    .addQueryParameter("longitude", coordinates.longitude.toString())
                    .addQueryParameter("current", "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m")
                    .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min")
                    .addQueryParameter("forecast_days", "5")
                    .addQueryParameter("timezone", "auto")
                    .build()
            val request =
                Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("Connection", "close")
                    .get()
                    .build()
            var lastError: IOException? = null
            for (attempt in 0..WEATHER_TRANSIENT_RETRY_COUNT) {
                try {
                    return@withContext client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw KiyoriWeatherException(KiyoriWeatherFailure.NETWORK_UNAVAILABLE)
                        }
                        val body = response.body.string()
                        if (body.isNullOrBlank()) {
                            throw KiyoriWeatherException(KiyoriWeatherFailure.INVALID_RESPONSE)
                        }
                        parseKiyoriCurrentWeather(body)
                    }
                } catch (error: IOException) {
                    lastError = error
                    val canRetry =
                        attempt < WEATHER_TRANSIENT_RETRY_COUNT &&
                            isTransientWeatherNetworkFailure(error)
                    if (!canRetry) {
                        throw KiyoriWeatherException(KiyoriWeatherFailure.NETWORK_UNAVAILABLE, error)
                    }
                    client.connectionPool.evictAll()
                    delay(WEATHER_TRANSIENT_RETRY_DELAY_MILLIS)
                }
            }
            throw KiyoriWeatherException(KiyoriWeatherFailure.NETWORK_UNAVAILABLE, lastError)
        }

    private suspend fun requestWttrInWeather(
        coordinates: KiyoriWeatherCoordinates,
    ): KiyoriCurrentWeather =
        withContext(Dispatchers.IO) {
            val lat = String.format(Locale.US, "%.4f", coordinates.latitude)
            val lon = String.format(Locale.US, "%.4f", coordinates.longitude)
            val url = "https://wttr.in/$lat,$lon?format=j1"
            val request =
                Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "Kiyori-Android/0.1")
                    .header("Connection", "close")
                    .get()
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw KiyoriWeatherException(KiyoriWeatherFailure.NETWORK_UNAVAILABLE)
                }
                val body = response.body.string()
                if (body.isNullOrBlank()) {
                    throw KiyoriWeatherException(KiyoriWeatherFailure.INVALID_RESPONSE)
                }
                parseWttrInCurrentWeather(body)
            }
        }

    private suspend fun readSnapshot(allowStale: Boolean = false): KiyoriWeatherSnapshot? =
        withContext(Dispatchers.IO) {
            try {
                val json = preferences.getString(SNAPSHOT_KEY, null) ?: return@withContext null
                val now = System.currentTimeMillis()
                if (allowStale) {
                    decodeKiyoriWeatherSnapshotAllowStale(json, now)
                } else {
                    decodeKiyoriWeatherSnapshot(json, now)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: RuntimeException) {
                AppLogger.e(TAG, "Unable to read Kiyori Home weather snapshot", error)
                null
            }
        }

    private suspend fun persistSnapshot(snapshot: KiyoriWeatherSnapshot) {
        withContext(Dispatchers.IO) {
            try {
                preferences.edit {
                    putString(SNAPSHOT_KEY, encodeKiyoriWeatherSnapshot(snapshot))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: RuntimeException) {
                AppLogger.e(TAG, "Unable to persist Kiyori Home weather snapshot", error)
            }
        }
    }

    private fun persistConfig(config: KiyoriWeatherConfig) {
        try {
            preferences.edit {
                putString(CONFIG_KEY, encodeKiyoriWeatherConfig(config))
            }
        } catch (error: RuntimeException) {
            AppLogger.e(TAG, "Unable to persist Kiyori Home weather config", error)
        }
    }

    private fun Location.toCoordinates(): KiyoriWeatherCoordinates =
        KiyoriWeatherCoordinates(
            latitude = latitude,
            longitude = longitude,
        )

    private fun Location.toCandidate(providerName: String): KiyoriWeatherLocationCandidate =
        KiyoriWeatherLocationCandidate(
            provider = providerName,
            coordinates = toCoordinates(),
            observedAtEpochMillis = time,
        )

    private class KiyoriWeatherException(
        val reason: KiyoriWeatherFailure,
        cause: Throwable? = null,
    ) : Exception(reason.name, cause)

    companion object {
        private const val TAG = "KiyoriHomeWeather"
        private const val OPEN_METEO_FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
        private const val OPEN_METEO_GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"
        private const val BIGDATACLOUD_REVERSE_GEOCODE_URL = "https://api.bigdatacloud.net/data/reverse-geocode-client"
        private const val GEOJS_IP_URL = "https://get.geojs.io/v1/ip/geo.json"
        private const val IPWHOIS_URL = "https://ipwho.is/"
        private const val PREFERENCES_NAME = "kiyori_home_weather"
        private const val SNAPSHOT_KEY = "latest_success"
        private const val CONFIG_KEY = "weather_config"
        private const val MAX_SAVED_CITIES = 6
        private const val WEATHER_CONNECT_TIMEOUT_SECONDS = 8L
        private const val WEATHER_READ_TIMEOUT_SECONDS = 8L
        private const val WEATHER_REQUEST_TIMEOUT_SECONDS = 12L
        private const val WEATHER_TRANSIENT_RETRY_COUNT = 1
        private const val WEATHER_TRANSIENT_RETRY_DELAY_MILLIS = 300L
        internal const val REFRESH_INTERVAL_MILLIS = 30L * 60L * 1_000L

        @Volatile private var instance: KiyoriWeatherRepository? = null

        fun getInstance(context: Context): KiyoriWeatherRepository =
            instance ?: synchronized(this) {
                instance
                    ?: KiyoriWeatherRepository(context.applicationContext).also { repository ->
                        instance = repository
                    }
            }
    }
}
