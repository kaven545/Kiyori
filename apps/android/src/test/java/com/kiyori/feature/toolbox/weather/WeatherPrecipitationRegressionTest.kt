package com.kiyori.feature.toolbox.weather

import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.domain.MinutelyPoint
import com.kiyori.feature.toolbox.weather.domain.WeatherPrecipitation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherPrecipitationRegressionTest {
    @Test
    fun irregularSpacingIsPreservedAcrossMidnight() {
        val first = MinutelyPoint("2026-12-31T23:55+08:00", 0.0)
        val middle = MinutelyPoint("2027-01-01T00:00+08:00", 0.2)
        val last = MinutelyPoint("2027-01-01T00:15+08:00", 1.3)
        val chart = requireNotNull(WeatherPrecipitation.chart(listOf(last, first, middle)))
        assertEquals(listOf(0f, 0.25f, 1f), chart.samples.map { it.position })
        assertEquals("23:55", chart.start)
        assertEquals("00:15", chart.end)
        assertEquals(20L, chart.spanMinutes)
        assertEquals(last, chart.peak)
        assertTrue(chart.description.contains("1.3 mm/h"))
    }

    @Test
    fun daylightSavingFallbackDoesNotReverseOrMergeSamples() {
        val first = MinutelyPoint("2026-11-01T01:55-04:00", 1.0)
        val second = MinutelyPoint("2026-11-01T01:00-05:00", 0.0)
        val chart = requireNotNull(WeatherPrecipitation.chart(listOf(second, first)))
        assertEquals(5L, chart.spanMinutes)
        assertEquals(first, chart.samples.first().point)
    }

    @Test
    fun duplicateAndDamagedSamplesDoNotHideTraceSnow() {
        val point = MinutelyPoint("2026-12-31T15:00", 0.01, "snow")
        val points = listOf(
            point.copy(precipMmPerHour = -0.1), point.copy(timeIso = "broken"), point,
            point.copy(precipMmPerHour = Double.NaN), point.copy(precipMmPerHour = 0.0),
        )
        val forecast = requireNotNull(WeatherPrecipitation.forecast(null, points, null))
        assertTrue(forecast.hasPrecipitation)
        assertEquals(point, forecast.points.single())
        val chart = requireNotNull(WeatherPrecipitation.chart(points))
        assertEquals(0.5f, chart.samples.single().position)
        assertEquals(0L, chart.spanMinutes)
    }

    @Test
    fun noDataDiffersFromExplicitZeroAndProviderSummaryIsPreserved() {
        assertNull(WeatherPrecipitation.chart(emptyList()))
        assertNull(WeatherPrecipitation.forecast(" ", emptyList(), null))
        val text = requireNotNull(WeatherPrecipitation.forecast(" 即将有雨 ", emptyList(), null))
        assertEquals("即将有雨", text.summary)
        assertTrue(text.points.isEmpty())
        val json = """{"minutely":[{"fxTime":"2026-12-31T15:10","precip":"0"},{"fxTime":"2026-12-31T15:15"}]}"""
        val partial = requireNotNull(QWeatherProvider.parseMinutelyV7(JsonParser.parseString(json).asJsonObject))
        assertFalse(partial.hasPrecipitation)
        assertEquals(1, partial.points.size)
        assertEquals("已有预报时段未显示降水", partial.summary)
    }

    @Test
    fun chartDoesNotDiscardPeakPastTwentyFourthSample() {
        val points = List(30) { minute ->
            MinutelyPoint("2026-12-31T00:${minute.toString().padStart(2, '0')}", minute.toDouble())
        }
        val chart = requireNotNull(WeatherPrecipitation.chart(points))
        assertEquals(30, chart.samples.size)
        assertEquals(points.last(), chart.peak)
        assertEquals(29L, chart.spanMinutes)
    }
}
