package com.kiyori.feature.toolbox.weather

import com.kiyori.feature.toolbox.weather.data.provider.MetNorwayProvider
import com.kiyori.feature.toolbox.weather.data.provider.OpenMeteoProvider
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import org.junit.Assert.*
import org.junit.Test

class WeatherForecastRegressionTest {
    private val city = WeatherLocation("beijing", "北京", latitude = 39.9, longitude = 116.4, timezone = "Asia/Shanghai")

    private fun forecast(
        time: String = "2026-12-18T14:15",
        hours: String = """"2026-12-18T13:00","2026-12-18T14:00","2026-12-18T15:00"""",
        codes: String = "0,1,2",
        temperatures: String = "10,11,12",
        currentCode: String = "0",
    ) = OpenMeteoProvider.parseForecast("""
        {"current":{"time":"$time","temperature_2m":10,"weather_code":$currentCode},
         "hourly":{"time":[$hours],"temperature_2m":[$temperatures],"weather_code":[$codes],
            "visibility":[1000,2000,3000],"dew_point_2m":[3,4,5],"uv_index":[6,7,8],
            "precipitation_probability":[20,150,30]},
         "daily":{"time":["2026-12-18","2026-12-19","2026-12-20"],"temperature_2m_max":[10,12,16],
            "temperature_2m_min":[18,10,12],"weather_code":[0,999,1]}}
        """.trimIndent(), city)

    @Test fun exhaustedTimelineCannotWrapBackToMorning() {
        val parsed = forecast(time = "2026-12-18T17:30")
        assertTrue(parsed.hourly.isEmpty())
        assertNull(parsed.current.visibilityKm)
        assertNull(parsed.current.uvIndex)
        assertNull(parsed.current.dewPointC)
    }

    @Test fun futureForecastIsNotUsedAsCurrentObservation() {
        val parsed = forecast(time = "2026-12-18T12:30")
        assertEquals(3, parsed.hourly.size)
        assertNull(parsed.current.visibilityKm)
        assertNull(parsed.current.dewPointC)
        assertNull(parsed.current.uvIndex)
    }

    @Test fun missingForecastTemperatureDoesNotAdvanceCurrentUv() {
        val parsed = forecast(temperatures = "10,null,12")
        assertEquals(7.0, parsed.current.uvIndex!!, 0.0)
        assertEquals(2.0, parsed.current.visibilityKm!!, 0.0)
        assertEquals("2026-12-18T15:00", parsed.hourly.single().timeIso)
    }

    @Test fun malformedAndNullTimesAreSkippedIndividually() {
        val parsed = forecast(hours = """null,"invalid","2026-12-18T15:00"""")
        assertEquals("2026-12-18T15:00", parsed.hourly.single().timeIso)
        assertNull(parsed.current.uvIndex)
    }

    @Test fun unknownForecastCodesAndInvertedDailyRangesAreNotInventedWeather() {
        val parsed = forecast(codes = "0,999,1")
        assertEquals(1, parsed.hourly.size)
        assertEquals("2026-12-20", parsed.daily.single().date)
        assertNull(forecast().hourly.first().precipProbabilityPercent)
    }

    @Test fun fractionalWeatherCodeIsNotTruncatedToAValidCode() {
        assertThrows(WeatherProviderException::class.java) { forecast(currentCode = "0.9") }
    }

    @Test fun timeParsingRecognizesOffsetsAndRejectsImpossibleClockValues() {
        assertEquals("08:04", WeatherUnits.extractHourMinute("08:04:33+08:00"))
        assertEquals("20:39", WeatherUnits.extractHourMinute("2026-12-19T20:39:42Z"))
        assertEquals("--:--", WeatherUnits.extractHourMinute("2026-12-19T24:61"))
        assertNull(WeatherUnits.minutesOfDay("invalid12:00"))
        assertEquals(0, WeatherUnits.minutesOfDay("00:00"))
    }

    @Test fun norwaySkipsMalformedTimestampsAndConvertsOffsetsBeforeGrouping() {
        fun entry(time: String) = """{"time":"$time","data":{"instant":{"details":{"air_temperature":2}}}}"""
        val entries = listOf("invalid", "2026-02-30T12:00:00Z", "2026-12-19T17:30:00.123Z", "2026-12-19T18:45:00+01:00")
        val json = """{"properties":{"timeseries":[${entries.joinToString(",") { entry(it) }}]}}"""
        val bundle = MetNorwayProvider.parseLocationForecast(json, city)
        assertEquals(listOf("2026-12-20T01:30", "2026-12-20T01:45"), bundle.hourly.map { it.timeIso })
        assertEquals("2026-12-20", bundle.daily.single().date)
    }
}
