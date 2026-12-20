package com.kiyori.feature.toolbox.weather

import com.kiyori.feature.toolbox.weather.data.WeatherCachePolicy
import com.kiyori.feature.toolbox.weather.data.WeatherCacheStore
import com.kiyori.feature.toolbox.weather.data.WeatherQueryCache
import com.kiyori.feature.toolbox.weather.domain.CityWeatherSlotState
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.HourlyForecastItem
import com.kiyori.feature.toolbox.weather.domain.QWeatherCredentialStatus
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WEATHER_DISPLAY_STALE_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WEATHER_FRESH_CACHE_MAX_AGE_MILLIS
import com.kiyori.feature.toolbox.weather.domain.WeatherAttribution
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherConfig
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherHomeSummary
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherWorkspaceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCachePolicyTest {
    private val now = 1_800_000_000_000L
    private val city = WeatherLocation("a", "一城", latitude = 32.0, longitude = 110.0)
    private val other = city.copy(id = "b", name = "二城", latitude = 45.0)
    private val auto = city.copy(id = WEATHER_AUTO_LOCATION_ID, isCurrentLocation = true)
    private val bundle = WeatherBundle(
        location = city,
        current = CurrentWeather(5.0, condition = WeatherCondition.CLEAR, observedTimeIso = "2026-12-31T23:45+08:00"),
        attribution = WeatherAttribution("open_meteo", "Open", "https://example.org", "test"),
        fetchedAtEpochMillis = now,
    )
    private val qweather = bundle.copy(attribution = bundle.attribution.copy(primaryProviderId = "qweather"))
    private val slot = CityWeatherSlotState(city.id, city, bundle)
    private val state = WeatherWorkspaceState(slots = listOf(slot), activeSlotId = city.id)
    private val previous = WeatherCachePolicy.summary(state, null, now) as WeatherHomeSummary.Available

    @Test
    fun invalidTimestampsCannotBypassAgeChecksThroughOverflow() {
        for (stamp in listOf(0L, -1L, Long.MIN_VALUE, now + 1, Long.MAX_VALUE)) {
            assertFalse(WeatherCachePolicy.fresh(stamp, now))
            assertFalse(WeatherCachePolicy.displayable(stamp, now))
            assertTrue(bundle.copy(fetchedAtEpochMillis = stamp).isStale(now))
        }
    }

    @Test
    fun refreshBoundaryIsInclusiveAndDisplayExpiresAfterSixHours() {
        val refreshAt = now - WEATHER_FRESH_CACHE_MAX_AGE_MILLIS
        assertTrue(WeatherCachePolicy.fresh(refreshAt + 1L, now))
        assertFalse(WeatherCachePolicy.fresh(refreshAt, now))
        val expires = now - WEATHER_DISPLAY_STALE_AGE_MILLIS
        assertTrue(WeatherCachePolicy.displayable(expires, now))
        assertFalse(WeatherCachePolicy.displayable(expires - 1L, now))
    }

    @Test
    fun diskCachePreservesSourceAndRejectsWrongCityModeAndExpiredData() {
        val raw = WeatherCacheStore.encodeBundle(qweather)
        val decoded = WeatherCacheStore.decodeBundle(raw, now)
        assertEquals(qweather, WeatherCachePolicy.forSlot(decoded, city.id, true, now))
        assertNull(WeatherCachePolicy.forSlot(decoded, other.id, true, now))
        assertNull(WeatherCachePolicy.forSlot(decoded, city.id, false, now))
        assertNull(WeatherCacheStore.decodeBundle(raw, now - 1))
        assertNull(WeatherCacheStore.decodeBundle(raw, now + WEATHER_DISPLAY_STALE_AGE_MILLIS + 1))
        assertTrue(WeatherCachePolicy.accepts("met_norway", false))
        assertFalse(WeatherCachePolicy.accepts("other", false))
    }

    @Test
    fun coldStartSummarySurvivesRefreshOnlyForMatchingSlotAndSource() {
        val raw = WeatherCacheStore.encodeHomeSummary(previous)
        val time = now + WEATHER_FRESH_CACHE_MAX_AGE_MILLIS
        val restored = WeatherCacheStore.decodeHomeSummary(raw, time)
        assertEquals("open_meteo", restored?.providerId)
        val loading = state.copy(slots = listOf(slot.copy(bundle = null, isLoading = true)))
        val visible = WeatherCachePolicy.summary(loading, restored, time) as WeatherHomeSummary.Available
        assertTrue(visible.isRefreshing && visible.isStale)
        val switched = loading.copy(qweatherStatus = QWeatherCredentialStatus(hasApiKey = true, hostValid = true))
        assertEquals(WeatherHomeSummary.Loading, WeatherCachePolicy.summary(switched, restored, time))
        assertNull(WeatherCacheStore.decodeHomeSummary(raw, now + WEATHER_DISPLAY_STALE_AGE_MILLIS + 1))
        assertNull(WeatherCacheStore.decodeHomeSummary(raw, now - 1))
    }

    @Test
    fun sourceLessLegacySummaryCannotOverrideExplicitProviderChoice() {
        val old = previous.copy(providerId = null)
        val cold = state.copy(slots = listOf(slot.copy(bundle = null)))
        assertEquals(old, WeatherCachePolicy.summary(cold, old, now))
        for (mode in listOf(WeatherSourceMode.FREE_ONLY, WeatherSourceMode.QWEATHER_ONLY)) {
            val explicit = cold.copy(config = WeatherConfig(sourceMode = mode))
            assertEquals(WeatherHomeSummary.Loading, WeatherCachePolicy.summary(explicit, old, now))
        }
    }

    @Test
    fun switchingToOfflineCityNeverShowsLastCityOrHidesFailure() {
        val reason = WeatherFailureReason.NETWORK_UNAVAILABLE
        val failed = CityWeatherSlotState(other.id, other, errorReason = reason, errorMessage = "断网")
        val switched = state.copy(activeSlotId = other.id, slots = listOf(slot, failed))
        assertEquals(WeatherHomeSummary.Unavailable(reason, "断网"), WeatherCachePolicy.summary(switched, previous, now))
        val matching = switched.copy(slots = listOf(failed.copy(bundle = bundle.copy(location = other))))
        val result = WeatherCachePolicy.summary(matching, previous, now) as WeatherHomeSummary.Available
        assertEquals(other.name, result.cityName)
    }

    @Test
    fun autoSlotDistinguishesPermissionRequestAndDenial() {
        val empty = CityWeatherSlotState(auto.id, null)
        val cold = WeatherWorkspaceState(slots = listOf(empty))
        assertEquals(WeatherHomeSummary.PermissionRequired, WeatherCachePolicy.summary(cold, previous, now))
        val denied = cold.copy(slots = listOf(empty.copy(errorReason = WeatherFailureReason.PERMISSION_DENIED)))
        assertEquals(WeatherHomeSummary.PermissionDenied, WeatherCachePolicy.summary(denied, previous, now))
    }

    @Test
    fun queryChecksBothHorizonsAndSelectsNewestEligibleBundle() {
        val hourly = HourlyForecastItem("2026-12-31T23:00", 5.0, condition = WeatherCondition.CLEAR)
        val daily = DailyForecastItem("2026-12-31", WeatherCondition.CLEAR, tempMaxC = 10.0, tempMinC = 1.0)
        val full = bundle.copy(hourly = List(48) { hourly }, daily = List(10) { daily }, fetchedAtEpochMillis = now - 5)
        val newest = full.copy(fetchedAtEpochMillis = now - 1)
        val candidates = listOf(full, newest, bundle, full.copy(location = other, fetchedAtEpochMillis = now))
        fun query(h: Int, d: Int) = WeatherCachePolicy.query(candidates, city, false, now, h, d)
        assertEquals(newest, query(48, 10))
        assertNull(query(49, 10))
        assertNull(query(24, 11))
        assertEquals(bundle, query(0, 0))
        assertNull(WeatherCachePolicy.query(candidates, city, true, now, 0, 0))
    }

    @Test
    fun autoSlotIdAloneDoesNotMatchAfterTravel() {
        val cached = bundle.copy(location = auto)
        fun query(loc: WeatherLocation) = WeatherCachePolicy.query(listOf(cached), loc, false, now, 0, 0)
        assertEquals(cached, query(auto.copy(latitude = 32.01)))
        assertNull(query(auto.copy(latitude = 36.0)))
    }

    @Test
    fun boundedCacheRejectsLateResultsAndPrunesExpiredEntries() {
        val cache = WeatherQueryCache(2)
        cache.put(bundle)
        cache.put(bundle.copy(fetchedAtEpochMillis = now - 1))
        assertEquals(listOf(bundle), cache.candidates(now))
        val b = bundle.copy(location = other)
        val c = bundle.copy(location = auto)
        cache.put(b)
        cache.put(c)
        assertEquals(listOf(b, c), cache.candidates(now))
        cache.remove(b.location.id)
        assertEquals(listOf(c), cache.candidates(now))
        assertTrue(cache.candidates(now + WEATHER_FRESH_CACHE_MAX_AGE_MILLIS).isEmpty())
        cache.put(b)
        cache.clear()
        assertTrue(cache.candidates(now).isEmpty())
    }
}
