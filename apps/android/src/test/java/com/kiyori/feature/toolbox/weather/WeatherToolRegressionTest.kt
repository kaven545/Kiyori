package com.kiyori.feature.toolbox.weather

import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.WeatherCacheStore
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.domain.CurrentWeather
import com.kiyori.feature.toolbox.weather.domain.DailyForecastItem
import com.kiyori.feature.toolbox.weather.domain.WeatherAttribution
import com.kiyori.feature.toolbox.weather.domain.WeatherBundle
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherFailureReason
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherTimeline
import com.kiyori.runtime.tools.builtin.standard.requireWeatherInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherToolRegressionTest {
    private val bundle = WeatherBundle(
        location = WeatherLocation("city", "城市", latitude = 33.0, longitude = 116.0),
        current = CurrentWeather(2.0, condition = WeatherCondition.CLEAR, observedTimeIso = "2026-12-31T23:15-05:00"),
        attribution = WeatherAttribution("qweather", "QWeather", "https://example.org", "test"),
        fetchedAtEpochMillis = 1_800_000_000_000L,
    )

    @Test
    fun acceptsOnlyWholeInRangeWeatherCounts() {
        for (value in listOf(1, 1L, 1.0, " 1 ")) assertEquals(1, requireWeatherInteger("hours", value, 1..240))
        assertEquals(240, requireWeatherInteger("hours", 240, 1..240))
        for (bad in listOf(null, -1, 0, 241, 1.5, "1.5", 4294967297L, true, "abc", Double.NaN, Double.POSITIVE_INFINITY)) {
            val error = runCatching { requireWeatherInteger("hours", bad, 1..240) }.exceptionOrNull()
            assertTrue("unexpected input $bad", error is IllegalArgumentException)
        }
    }

    @Test
    fun alertsDoNotImplyAllClearWhenMissingOrUnparseable() {
        for (raw in listOf("{}", """{"alerts":null}""", """{"alerts":{}}""", """{"alerts":[null,{}]}""")) {
            val failure = runCatching { QWeatherProvider.parseAlertsV1(JsonParser.parseString(raw).asJsonObject) }
                .exceptionOrNull()
            assertTrue(failure is WeatherProviderException)
            assertEquals(WeatherFailureReason.INVALID_RESPONSE, (failure as WeatherProviderException).reason)
        }
        assertTrue(QWeatherProvider.parseAlertsV1(JsonParser.parseString("""{"alerts":[]}""").asJsonObject).isEmpty())
    }

    @Test
    fun validAlertSurvivesMalformedNeighborsAndOptionalFields() {
        val raw = """{"alerts":[null,{},{"headline":"暴雨预警","eventType":false,"color":null}]}"""
        val alerts = QWeatherProvider.parseAlertsV1(JsonParser.parseString(raw).asJsonObject)
        assertEquals("暴雨预警", alerts.single().title)
        assertTrue(bundle.copy(alerts = alerts).alertsAvailable)
    }

    @Test
    fun emptyAlertSectionRequiresProvenanceEvenAfterDiskRoundTrip() {
        assertFalse(bundle.alertsAvailable)
        val source = bundle.attribution.copy(sectionSources = mapOf("alerts" to "QWeather"))
        val good = bundle.copy(attribution = source)
        val failed = bundle.copy(attribution = source.copy(sectionWarnings = mapOf("alerts" to "timeout")))
        fun roundTrip(value: WeatherBundle) = requireNotNull(
            WeatherCacheStore.decodeBundle(WeatherCacheStore.encodeBundle(value), value.fetchedAtEpochMillis),
        )
        assertTrue(roundTrip(good).alertsAvailable)
        assertFalse(roundTrip(failed).alertsAvailable)
    }

    @Test
    fun localCalendarCanSkipTodayAcrossNewYear() {
        val tomorrow = DailyForecastItem("2027-01-01", WeatherCondition.CLEAR, tempMaxC = 4.0, tempMinC = -3.0)
        val incomplete = bundle.copy(daily = listOf(tomorrow.copy(date = "2027-01-02"), tomorrow))
        assertNull(incomplete.todayHighC)
        assertNull(incomplete.todayLowC)
        assertEquals(tomorrow, incomplete.dayAtOffset(1))
        assertNull(WeatherTimeline.dayOffset("2027-02-29", "2027-02-28"))
    }

    @Test
    fun repeatedLocalHourUsesExplicitOffsetsWhenAvailable() {
        val first = "2026-11-01T01:15:42-04:00"
        assertFalse(WeatherTimeline.sameHour(first, "2026-11-01T01:00-05:00"))
        assertTrue(WeatherTimeline.sameHour(first, "2026-11-01T01:00-04:00"))
        assertTrue(WeatherTimeline.sameHour(first, "2026-11-01T01:00"))
        assertFalse(WeatherTimeline.sameHour(first, null))
        assertFalse(WeatherTimeline.sameHour(null, null))
    }
}
