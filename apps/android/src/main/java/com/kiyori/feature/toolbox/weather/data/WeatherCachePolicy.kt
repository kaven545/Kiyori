package com.kiyori.feature.toolbox.weather.data

import com.kiyori.feature.toolbox.weather.data.provider.MetNorwayProvider
import com.kiyori.feature.toolbox.weather.data.provider.OpenMeteoProvider
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.domain.CityWeatherSlotState
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WEATHER_DISPLAY_STALE_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WEATHER_FRESH_CACHE_MAX_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherHomeSummary
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import kotlin.math.abs

/** 同一城市在切换来源后不能挪用另一来源的缓存。旧版轻量摘要缺少来源时只在默认免费路由复用。 */
internal object WeatherCachePolicy {
    fun accepts(providerId: String?, useQWeather: Boolean): Boolean = when (providerId) {
        QWeatherProvider.PROVIDER_ID -> useQWeather
        OpenMeteoProvider.PROVIDER_ID, MetNorwayProvider.PROVIDER_ID -> !useQWeather
        else -> false
    }

    fun fresh(timestamp: Long, now: Long): Boolean =
        timestamp > 0 && timestamp <= now && now - timestamp < WEATHER_FRESH_CACHE_MAX_AGE_MILLIS

    fun displayable(timestamp: Long, now: Long): Boolean =
        timestamp > 0 && timestamp <= now && now - timestamp <= WEATHER_DISPLAY_STALE_AGE_MILLIS

    fun forSlot(bundle: WeatherBundle?, id: String, useQWeather: Boolean, now: Long): WeatherBundle? =
        bundle?.takeIf {
            it.location.id == id && accepts(it.attribution.primaryProviderId, useQWeather) &&
                displayable(it.fetchedAtEpochMillis, now)
        }

    fun query(
        candidates: List<WeatherBundle>,
        location: WeatherLocation,
        useQWeather: Boolean,
        now: Long,
        hours: Int,
        days: Int,
    ): WeatherBundle? = candidates.asSequence()
        .filter {
            val cached = it.location
            if (cached.isCurrentLocation || location.isCurrentLocation) {
                // 自动定位共用同一个槽位 ID，跨城市移动后不能只凭 ID 命中。
                abs(cached.latitude - location.latitude) < 0.05 && abs(cached.longitude - location.longitude) < 0.05
            } else cached.isSamePlaceAs(location)
        }
        .filter { accepts(it.attribution.primaryProviderId, useQWeather) }
        .filter { fresh(it.fetchedAtEpochMillis, now) }
        .filter { it.hourly.size >= hours && it.daily.size >= days }
        .maxByOrNull { it.fetchedAtEpochMillis }

    fun summary(
        state: WeatherWorkspaceState,
        previous: WeatherHomeSummary.Available?,
        now: Long,
    ): WeatherHomeSummary {
        val slot = state.activeSlot ?: return WeatherHomeSummary.PermissionRequired
        val auto = slot.slotId == WEATHER_AUTO_LOCATION_ID
        val configured = state.qweatherStatus.isReady
        val useQWeather = when (state.config.sourceMode) {
            WeatherSourceMode.SMART_AUTO -> configured
            WeatherSourceMode.QWEATHER_ONLY -> true
            WeatherSourceMode.FREE_ONLY -> false
        }
        val bundle = forSlot(slot.bundle, slot.slotId, useQWeather, now)
        if (bundle != null) return bundle.toSummary(slot, now)
        val fast = previous?.takeIf {
            it.cityId == slot.slotId && it.isCurrentLocation == auto && displayable(it.observedAtEpochMillis, now) &&
                (accepts(it.providerId, useQWeather) ||
                    (it.providerId == null && !useQWeather && state.config.sourceMode == WeatherSourceMode.SMART_AUTO))
        }
        if (fast != null) return fast.copy(
            isRefreshing = slot.isLoading,
            isStale = !fresh(fast.observedAtEpochMillis, now),
        )
        return when {
            slot.isLoading -> WeatherHomeSummary.Loading
            slot.errorReason == WeatherFailureReason.PERMISSION_DENIED -> WeatherHomeSummary.PermissionDenied
            slot.errorReason != null -> WeatherHomeSummary.Unavailable(slot.errorReason, slot.errorMessage.orEmpty())
            auto && !state.hasLocationPermission -> WeatherHomeSummary.PermissionRequired
            else -> WeatherHomeSummary.Loading
        }
    }

    private fun WeatherBundle.toSummary(slot: CityWeatherSlotState, now: Long) = WeatherHomeSummary.Available(
        cityId = slot.slotId,
        cityName = location.name,
        temperatureC = current.temperatureC,
        condition = current.condition,
        conditionText = current.conditionText,
        isDay = current.isDay,
        observedAtEpochMillis = fetchedAtEpochMillis,
        isRefreshing = slot.isLoading,
        isStale = !fresh(fetchedAtEpochMillis, now),
        isCurrentLocation = slot.slotId == WEATHER_AUTO_LOCATION_ID,
        highestAlertSeverity = highestAlertSeverity,
        aqiValue = airQuality?.aqi,
        aqiCategory = airQuality?.category,
        providerId = attribution.primaryProviderId,
    )
}

/** 只缓存按需查询的有限份数据，跨线程读取时不暴露可变容器。 */
internal class WeatherQueryCache(private val capacity: Int = 32) {
    private val entries = linkedMapOf<String, WeatherBundle>()

    init {
        require(capacity > 0)
    }

    @Synchronized
    fun put(bundle: WeatherBundle) {
        val id = bundle.location.id
        val current = entries[id]
        if (current != null && current.fetchedAtEpochMillis > bundle.fetchedAtEpochMillis) return
        entries.remove(id)
        entries[id] = bundle
        if (entries.size > capacity) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun candidates(now: Long): List<WeatherBundle> {
        entries.values.removeAll { !WeatherCachePolicy.fresh(it.fetchedAtEpochMillis, now) }
        return entries.values.toList()
    }

    @Synchronized
    fun remove(id: String) { entries.remove(id) }

    @Synchronized
    fun clear() { entries.clear() }
}
