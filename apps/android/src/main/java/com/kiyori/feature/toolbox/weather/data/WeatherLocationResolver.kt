package com.kiyori.feature.toolbox.weather.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.data.provider.doubleOrNull
import com.kiyori.feature.toolbox.weather.data.provider.stringOrNull
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WEATHER_LAST_KNOWN_LOCATION_MAX_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WEATHER_STALE_LOCATION_MAX_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WeatherCoordinates
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class LocationCandidate(
    val provider: String,
    val coordinates: WeatherCoordinates,
    val observedAtEpochMillis: Long,
)

internal data class IpLocationResult(
    val coordinates: WeatherCoordinates,
    val city: String?,
    val source: String,
)

internal data class ResolvedAutoLocation(
    val coordinates: WeatherCoordinates,
    val hintCity: String?,
    val sourceLabel: String,
)

internal class WeatherLocationException(
    val reason: WeatherFailureReason,
    message: String,
) : Exception(message)

/**
 * 抗脆弱 4 级定位 + 6 级逆地理城市解析器（完整继承并升级 Kiyori 原定位底座）：
 * - 定位：30 分钟新鲜系统缓存 -> Fused/Network/GPS 轮询 -> 24 小时历史缓存 -> IP 粗定位（GeoJS / ipwho.is）；
 * - 城市名：系统 Geocoder -> 和风逆地理（已配置时）-> BigDataCloud 中文逆地理 -> IP 城市 -> 60km 离线城市 -> 35km 同区域旧缓存 -> 兜底标签。
 */
internal class WeatherLocationResolver(
    context: Context,
    private val httpClient: OkHttpClient = WeatherHttpClient.client,
) {
    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val geocoder by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Geocoder(appContext, Locale.getDefault())
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun resolveAutoCoordinates(): ResolvedAutoLocation {
        val locationEnabled = LocationManagerCompat.isLocationEnabled(locationManager)
        val nowEpochMillis = System.currentTimeMillis()
        if (locationEnabled && hasLocationPermission()) {
            val allCandidates = withContext(Dispatchers.IO) {
                val providers = linkedSetOf<String>().apply {
                    addAll(locationManager.getProviders(true))
                    add(LocationManager.PASSIVE_PROVIDER)
                }
                providers.mapNotNull { provider ->
                    runCatching {
                        locationManager.getLastKnownLocation(provider)?.let { loc ->
                            LocationCandidate(
                                provider = provider,
                                coordinates = WeatherCoordinates(loc.latitude, loc.longitude),
                                observedAtEpochMillis = loc.time,
                            )
                        }
                    }.getOrNull()
                }
            }
            // Tier 1: 30 分钟内新鲜系统缓存定位
            selectRecentLocation(allCandidates, nowEpochMillis, WEATHER_LAST_KNOWN_LOCATION_MAX_AGE_MILLIS)?.let { fresh ->
                return ResolvedAutoLocation(fresh.coordinates, null, "系统定位 (${fresh.provider})")
            }
            // Tier 2: Fused -> Network -> GPS 实时轮询
            readCurrentLocationMultiProvider()?.let { live ->
                return live
            }
            // Tier 3: 24 小时历史系统定位
            selectRecentLocation(allCandidates, nowEpochMillis, WEATHER_STALE_LOCATION_MAX_AGE_MILLIS)?.let { stale ->
                return ResolvedAutoLocation(stale.coordinates, null, "历史定位 (${stale.provider})")
            }
        }

        // Tier 4: IP 城市级粗定位兜底
        requestIpFallbackLocation()?.let { ip ->
            return ResolvedAutoLocation(ip.coordinates, ip.city, ip.source)
        }

        if (!locationEnabled) {
            throw WeatherLocationException(WeatherFailureReason.LOCATION_DISABLED, "系统定位服务未开启且 IP 粗定位不可达")
        }
        throw WeatherLocationException(WeatherFailureReason.LOCATION_UNAVAILABLE, "无法获取当前位置，请检查定位权限或手动添加城市")
    }

    @SuppressLint("MissingPermission")
    private suspend fun readCurrentLocationMultiProvider(): ResolvedAutoLocation? {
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
            val loc = runCatching {
                withTimeout(timeoutMs) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        LocationManagerCompat.getCurrentLocation(
                            locationManager,
                            provider,
                            signal,
                            ContextCompat.getMainExecutor(appContext),
                        ) { currentLocation ->
                            if (cont.isActive) {
                                cont.resumeWith(Result.success(currentLocation))
                            }
                        }
                    }
                }
            }.getOrNull()
            val coords = loc?.let { WeatherCoordinates(it.latitude, it.longitude) }
            if (coords != null && coords.isValid()) {
                return ResolvedAutoLocation(coords, null, "实时定位 ($provider)")
            }
        }
        return null
    }

    private suspend fun requestIpFallbackLocation(): IpLocationResult? = withContext(Dispatchers.IO) {
        val geoJs = runCatching {
            val req = Request.Builder()
                .url(GEOJS_IP_URL)
                .header("Accept", "application/json")
                .header("Connection", "close")
                .get()
                .build()
            val resp = WeatherHttpClient.executeGet(req, httpClient)
            if (resp.isSuccessful) parseGeoJsIpLocation(resp.body) else null
        }.getOrNull()
        if (geoJs != null) return@withContext geoJs

        runCatching {
            val req = Request.Builder()
                .url(IPWHOIS_URL)
                .header("Accept", "application/json")
                .header("Connection", "close")
                .get()
                .build()
            val resp = WeatherHttpClient.executeGet(req, httpClient)
            if (resp.isSuccessful) parseIpWhoIsLocation(resp.body) else null
        }.getOrNull()
    }

    /** 6 级抗脆弱城市名解析：永不因缺少 GMS Geocoder 而丢失已获取的天气数据。 */
    @Suppress("DEPRECATION")
    suspend fun resolveCityMetadata(
        coordinates: WeatherCoordinates,
        ipHintCity: String?,
        previousLocation: WeatherLocation?,
        qweatherProvider: QWeatherProvider?,
    ): WeatherLocation = withContext(Dispatchers.IO) {
        // 1. 和风官方逆地理（若已配置和风，同时顺带拿到准确 Location ID 与行政区划）
        if (qweatherProvider?.isConfigured() == true) {
            val qwCity = withTimeoutOrNull(4_000L) {
                runCatching { qweatherProvider.reverseLookup(coordinates.latitude, coordinates.longitude) }.getOrNull()
            }
            if (qwCity != null) {
                return@withContext qwCity.copy(
                    id = WEATHER_AUTO_LOCATION_ID,
                    latitude = coordinates.latitude,
                    longitude = coordinates.longitude,
                    isCurrentLocation = true,
                )
            }
        }

        // 2. Android 系统 Geocoder
        val geocoderCity = if (Geocoder.isPresent()) {
            withTimeoutOrNull(3_500L) {
                runCatching {
                    val addr = geocoder.getFromLocation(coordinates.latitude, coordinates.longitude, 1)?.singleOrNull()
                    val cityName = pickCityName(addr?.locality, addr?.subAdminArea, addr?.adminArea)
                    if (cityName != null) {
                        WeatherLocation(
                            id = WEATHER_AUTO_LOCATION_ID,
                            name = cityName,
                            admin = addr?.adminArea.orEmpty(),
                            country = addr?.countryName.orEmpty(),
                            latitude = coordinates.latitude,
                            longitude = coordinates.longitude,
                            isCurrentLocation = true,
                        )
                    } else null
                }.getOrNull()
            }
        } else null
        if (geocoderCity != null) return@withContext geocoderCity

        // 3. BigDataCloud 免 Key 中文逆地理
        val bdcCity = withTimeoutOrNull(4_500L) {
            runCatching {
                val url = BIGDATACLOUD_REVERSE_GEOCODE_URL.toHttpUrl().newBuilder()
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
                val resp = WeatherHttpClient.executeGet(req, httpClient)
                if (resp.isSuccessful) parseBigDataCloudCity(resp.body) else null
            }.getOrNull()
        }
        if (!bdcCity.isNullOrBlank()) {
            return@withContext WeatherLocation(
                id = WEATHER_AUTO_LOCATION_ID,
                name = bdcCity,
                latitude = coordinates.latitude,
                longitude = coordinates.longitude,
                isCurrentLocation = true,
            )
        }

        // 4. IP 粗定位自带城市名
        if (!ipHintCity.isNullOrBlank()) {
            return@withContext WeatherLocation(
                id = WEATHER_AUTO_LOCATION_ID,
                name = ipHintCity,
                latitude = coordinates.latitude,
                longitude = coordinates.longitude,
                isCurrentLocation = true,
            )
        }

        // 5. 离线城市 60km 邻近匹配
        findNearestOfflineCity(coordinates, maxDistanceKm = 60.0)?.let { nearest ->
            return@withContext nearest.copy(
                id = WEATHER_AUTO_LOCATION_ID,
                latitude = coordinates.latitude,
                longitude = coordinates.longitude,
                isCurrentLocation = true,
            )
        }

        // 6. 同区域旧缓存（35km 内）
        if (previousLocation != null &&
            previousLocation.name.isNotBlank() &&
            previousLocation.name != "当前位置" &&
            WeatherUnits.distanceKmBetween(coordinates, previousLocation.coordinates) <= 35.0
        ) {
            return@withContext previousLocation.copy(
                id = WEATHER_AUTO_LOCATION_ID,
                latitude = coordinates.latitude,
                longitude = coordinates.longitude,
                isCurrentLocation = true,
            )
        }

        // 7. 兜底标签
        WeatherLocation(
            id = WEATHER_AUTO_LOCATION_ID,
            name = "当前位置",
            latitude = coordinates.latitude,
            longitude = coordinates.longitude,
            isCurrentLocation = true,
        )
    }

    companion object {
        private const val BIGDATACLOUD_REVERSE_GEOCODE_URL = "https://api.bigdatacloud.net/data/reverse-geocode-client"
        private const val GEOJS_IP_URL = "https://get.geojs.io/v1/ip/geo.json"
        private const val IPWHOIS_URL = "https://ipwho.is/"

        internal fun selectRecentLocation(
            candidates: List<LocationCandidate>,
            nowEpochMillis: Long,
            maxAgeMillis: Long,
        ): LocationCandidate? {
            if (nowEpochMillis <= 0L || maxAgeMillis <= 0L) return null
            return candidates.asSequence()
                .filter {
                    it.provider.isNotBlank() &&
                        it.coordinates.isValid() &&
                        it.observedAtEpochMillis > 0L &&
                        it.observedAtEpochMillis <= nowEpochMillis &&
                        nowEpochMillis - it.observedAtEpochMillis <= maxAgeMillis
                }
                .maxByOrNull(LocationCandidate::observedAtEpochMillis)
        }

        internal fun pickCityName(locality: String?, subAdminArea: String?, adminArea: String?): String? =
            listOf(locality, subAdminArea, adminArea)
                .asSequence()
                .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                .firstOrNull()

        internal fun parseBigDataCloudCity(json: String): String? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            val locality = root.stringOrNull("city") ?: root.stringOrNull("locality")
            val principal = root.stringOrNull("principalSubdivision")
            pickCityName(locality, null, principal)
        }.getOrNull()

        internal fun parseGeoJsIpLocation(json: String): IpLocationResult? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            val lat = root.stringOrNull("latitude")?.toDoubleOrNull() ?: root.doubleOrNull("latitude") ?: return null
            val lon = root.stringOrNull("longitude")?.toDoubleOrNull() ?: root.doubleOrNull("longitude") ?: return null
            val coords = WeatherCoordinates(lat, lon)
            if (!coords.isValid()) return null
            val city = pickCityName(root.stringOrNull("city"), null, root.stringOrNull("region"))
            IpLocationResult(coords, city, "IP 粗定位 (GeoJS)")
        }.getOrNull()

        internal fun parseIpWhoIsLocation(json: String): IpLocationResult? = runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.get("success")?.takeIf { it.isJsonPrimitive }?.asBoolean == false) return null
            val lat = root.doubleOrNull("latitude") ?: return null
            val lon = root.doubleOrNull("longitude") ?: return null
            val coords = WeatherCoordinates(lat, lon)
            if (!coords.isValid()) return null
            val city = pickCityName(root.stringOrNull("city"), null, root.stringOrNull("region"))
            IpLocationResult(coords, city, "IP 粗定位 (ipwho.is)")
        }.getOrNull()

        internal fun findNearestOfflineCity(
            coordinates: WeatherCoordinates,
            maxDistanceKm: Double = 60.0,
        ): WeatherLocation? =
            OFFLINE_CITIES
                .map { city -> city to WeatherUnits.distanceKmBetween(coordinates, city.coordinates) }
                .filter { it.second <= maxDistanceKm }
                .minByOrNull { it.second }
                ?.first

        internal fun searchOfflineCities(query: String): List<WeatherLocation> {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return OFFLINE_CITIES.take(12)
            return OFFLINE_CITIES.filter { city ->
                city.name.lowercase(Locale.ROOT).contains(q) ||
                    city.admin.lowercase(Locale.ROOT).contains(q) ||
                    city.country.lowercase(Locale.ROOT).contains(q)
            }
        }

        private fun city(name: String, admin: String, country: String, lat: Double, lon: Double, qwId: String? = null) =
            WeatherLocation(
                id = WeatherLocation.manualId(lat, lon, qwId),
                name = name,
                admin = admin,
                country = country,
                latitude = lat,
                longitude = lon,
                isCurrentLocation = false,
                qweatherLocationId = qwId,
            )

        val OFFLINE_CITIES: List<WeatherLocation> = listOf(
            city("北京", "北京市", "中国", 39.9042, 116.4074, "101010100"),
            city("上海", "上海市", "中国", 31.2304, 121.4737, "101020100"),
            city("广州", "广东省", "中国", 23.1291, 113.2644, "101280101"),
            city("深圳", "广东省", "中国", 22.5431, 114.0579, "101280601"),
            city("杭州", "浙江省", "中国", 30.2741, 120.1551, "101210101"),
            city("成都", "四川省", "中国", 30.5728, 104.0668, "101270101"),
            city("武汉", "湖北省", "中国", 30.5928, 114.3055, "101200101"),
            city("南京", "江苏省", "中国", 32.0603, 118.7969, "101190101"),
            city("西安", "陕西省", "中国", 34.3416, 108.9398, "101110101"),
            city("重庆", "重庆市", "中国", 29.5630, 106.5516, "101040100"),
            city("苏州", "江苏省", "中国", 31.2990, 120.5853, "101190401"),
            city("天津", "天津市", "中国", 39.0842, 117.2009, "101030100"),
            city("长沙", "湖南省", "中国", 28.2282, 112.9388, "101250101"),
            city("郑州", "河南省", "中国", 34.7466, 113.6253, "101180101"),
            city("青岛", "山东省", "中国", 36.0671, 120.3826, "101120201"),
            city("济南", "山东省", "中国", 36.6512, 117.1201, "101120101"),
            city("合肥", "安徽省", "中国", 31.8206, 117.2272, "101220101"),
            city("福州", "福建省", "中国", 26.0745, 119.2965, "101230101"),
            city("厦门", "福建省", "中国", 24.4798, 118.0894, "101230201"),
            city("昆明", "云南省", "中国", 25.0389, 102.7183, "101290101"),
            city("沈阳", "辽宁省", "中国", 41.8057, 123.4315, "101070101"),
            city("大连", "辽宁省", "中国", 38.9140, 121.6147, "101070201"),
            city("哈尔滨", "黑龙江省", "中国", 45.8038, 126.5350, "101050101"),
            city("长春", "吉林省", "中国", 43.8171, 125.3235, "101060101"),
            city("宁波", "浙江省", "中国", 29.8683, 121.5440, "101210401"),
            city("无锡", "江苏省", "中国", 31.4912, 120.3119, "101190201"),
            city("佛山", "广东省", "中国", 23.0215, 113.1214, "101280800"),
            city("东莞", "广东省", "中国", 23.0207, 113.7518, "101281601"),
            city("珠海", "广东省", "中国", 22.2710, 113.5767, "101280701"),
            city("南宁", "广西", "中国", 22.8170, 108.3665, "101300101"),
            city("贵阳", "贵州省", "中国", 26.6470, 106.6302, "101260101"),
            city("南昌", "江西省", "中国", 28.6820, 115.8579, "101240101"),
            city("太原", "山西省", "中国", 37.8706, 112.5489, "101100101"),
            city("石家庄", "河北省", "中国", 38.0428, 114.5149, "101090101"),
            city("兰州", "甘肃省", "中国", 36.0611, 103.8343, "101160101"),
            city("乌鲁木齐", "新疆", "中国", 43.8256, 87.6168, "101130101"),
            city("海口", "海南省", "中国", 20.0440, 110.1999, "101310101"),
            city("三亚", "海南省", "中国", 18.2528, 109.5119, "101310201"),
            city("拉萨", "西藏", "中国", 29.6500, 91.1000, "101140101"),
            city("香港", "香港", "中国", 22.3193, 114.1694, "101320101"),
            city("澳门", "澳门", "中国", 22.1987, 113.5439, "101330101"),
            city("台北", "台湾", "中国", 25.0330, 121.5654, "101340101"),
            city("东京", "东京都", "日本", 35.6762, 139.6503),
            city("大阪", "大阪府", "日本", 34.6937, 135.5023),
            city("首尔", "首尔特别市", "韩国", 37.5665, 126.9780),
            city("新加坡", "", "新加坡", 1.3521, 103.8198),
            city("伦敦", "英格兰", "英国", 51.5072, -0.1276),
            city("巴黎", "法兰西岛", "法国", 48.8566, 2.3522),
            city("纽约", "纽约州", "美国", 40.7128, -74.0060),
            city("旧金山", "加利福尼亚州", "美国", 37.7749, -122.4194),
            city("悉尼", "新南威尔士州", "澳大利亚", -33.8688, 151.2093),
        )
    }
}
