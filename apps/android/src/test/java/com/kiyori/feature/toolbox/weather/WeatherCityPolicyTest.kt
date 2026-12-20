package com.kiyori.feature.toolbox.weather

import com.kiyori.feature.toolbox.weather.data.WeatherConfigStore
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WeatherCityPolicy
import com.kiyori.feature.toolbox.weather.domain.WeatherConfig
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCityPolicyTest {
    private fun city(n: Int) = WeatherLocation(
        id = "slot-$n", name = "城市$n", latitude = 20.0 + n, longitude = 110.0, admin = "区域$n",
    )
    private val full = WeatherConfig(savedCities = (1..12).map(::city), activeCityId = "slot-1")

    @Test
    fun thirteenthCityIsRejectedWithoutChangingActiveOrDroppingSavedCities() {
        val error = runCatching { WeatherCityPolicy.add(full, city(13)) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(WeatherCityPolicy.LIMIT_MESSAGE, error?.message)
        assertEquals("slot-1", full.activeCityId)
        assertEquals((1..12).map(::city), full.savedCities)
    }

    @Test
    fun duplicateAtLimitSelectsCanonicalSlotEvenIfIdChanged() {
        val next = WeatherCityPolicy.add(full, city(8).copy(id = "qw:123", name = "别名"))
        assertEquals("slot-8", next.activeCityId)
        assertEquals(full.savedCities, next.savedCities)
    }

    @Test
    fun invalidCoordinatesAndBlankNamesCannotEnterConfig() {
        listOf(city(1).copy(latitude = Double.NaN), city(2).copy(longitude = 181.0), city(3).copy(name = " "))
            .forEach { bad ->
                val error = runCatching { WeatherCityPolicy.add(WeatherConfig(), bad) }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
            }
    }

    @Test
    fun savingCurrentPlaceCreatesIndependentManualSlot() {
        val auto = city(1).copy(id = WEATHER_AUTO_LOCATION_ID, isCurrentLocation = true, qweatherLocationId = "123")
        val added = WeatherCityPolicy.add(WeatherConfig(), auto)
        assertEquals(listOf(WEATHER_AUTO_LOCATION_ID, "qw:123"), added.citySlotIds())
        assertFalse(added.savedCities.single().isCurrentLocation)
        assertEquals("qw:123", added.activeCityId)
    }

    @Test
    fun removingFinalManualCityRestoresAutoAndNeverLeavesEmptyPager() {
        val config = WeatherConfig(false, listOf(city(1)), city(1).id)
        val result = WeatherCityPolicy.remove(config, city(1).id)
        assertEquals(listOf(WEATHER_AUTO_LOCATION_ID), result.citySlotIds())
        assertEquals(WEATHER_AUTO_LOCATION_ID, result.activeCityId)
        assertTrue(result.savedCities.isEmpty())
    }

    @Test
    fun removingInactiveCityPreservesSelectionAndReleasesCapacity() {
        val next = WeatherCityPolicy.remove(full, city(2).id)
        assertEquals(full.activeCityId, next.activeCityId)
        assertEquals(next, WeatherCityPolicy.remove(next, "missing"))
        val added = WeatherCityPolicy.add(next, city(13))
        assertEquals(city(13).id, added.activeCityId)
        assertEquals(12, added.savedCities.size)
    }

    @Test
    fun ambiguousNamesRequireExactSavedSlotOrProviderId() {
        val a = city(1).copy(name = "朝阳", qweatherLocationId = "123")
        val b = city(2).copy(name = "朝阳市")
        val saved = listOf(a, b)
        for (input in listOf("朝阳", "朝阳市", " ", "其他")) {
            val error = runCatching { WeatherCityPolicy.savedTarget(saved, input) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }
        assertEquals(a, WeatherCityPolicy.savedTarget(saved, " 123 "))
        assertEquals(b, WeatherCityPolicy.savedTarget(saved, b.id))
        assertNull(WeatherCityPolicy.findSaved(saved, "其他"))
    }

    @Test
    fun searchFiltersBothSourcesBeforeDeduplicationAndLimit() {
        val local = city(1).copy(admin = "广东省")
        val online = city(1).copy(id = "geo:1", country = "中国", admin = "广东")
        val invalid = city(4).copy(latitude = 101.0)
        val offline = listOf(city(2), local, invalid)
        val remote = listOf(online, city(3))
        assertEquals(listOf(online), WeatherCityPolicy.searchMatches(remote, offline, true, " 广东 "))
        assertEquals(listOf(local), WeatherCityPolicy.searchMatches(remote, offline, false, "广东"))
        assertEquals(listOf(online), WeatherCityPolicy.searchMatches(remote, offline, false, "中国"))
        assertTrue(WeatherCityPolicy.searchMatches(remote, offline, true, "无匹配").isEmpty())
        assertEquals((1..20).map(::city), WeatherCityPolicy.searchMatches((1..27).map(::city), emptyList(), true, null))
    }

    @Test
    fun restoredConfigDropsDuplicateAndReservedSlots() {
        val auto = city(1).copy(id = WEATHER_AUTO_LOCATION_ID)
        val first = city(2)
        val saved = listOf(auto, first, first.copy(name = "重复"), city(3).copy(isCurrentLocation = true))
        val decoded = WeatherConfigStore.decodeConfig(WeatherConfigStore.encodeConfig(WeatherConfig(false, saved)))
        assertEquals(listOf(first), decoded.savedCities)
        assertEquals(listOf(first.id), decoded.citySlotIds())
        val empty = WeatherConfigStore.decodeConfig(WeatherConfigStore.encodeConfig(WeatherConfig(false, listOf(auto))))
        assertTrue(empty.useAutoLocation)
    }
}
