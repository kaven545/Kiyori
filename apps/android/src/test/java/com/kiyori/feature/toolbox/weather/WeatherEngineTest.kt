package com.kiyori.feature.toolbox.weather

import com.google.gson.JsonParser
import com.kiyori.app.shell.KiyoriShellBackResult
import com.kiyori.app.shell.KiyoriShellState
import com.kiyori.app.shell.PrimaryDestination
import com.kiyori.app.shell.restoreKiyoriShellState
import com.kiyori.app.shell.toKiyoriShellSaveableValues
import com.kiyori.feature.toolbox.weather.data.QWeatherSnapshot
import com.kiyori.feature.toolbox.weather.data.WeatherCacheStore
import com.kiyori.feature.toolbox.weather.data.WeatherConfigStore
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.data.WeatherLocationResolver
import com.kiyori.feature.toolbox.weather.data.provider.MetNorwayProvider
import com.kiyori.feature.toolbox.weather.data.provider.OpenMeteoProvider
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherHostPolicy
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.domain.AlertSeverity
import com.kiyori.feature.toolbox.weather.domain.PressureUnit
import com.kiyori.feature.toolbox.weather.domain.TemperatureUnit
import com.kiyori.feature.toolbox.weather.domain.WEATHER_AUTO_LOCATION_ID
import com.kiyori.feature.toolbox.weather.domain.WeatherCondition
import com.kiyori.feature.toolbox.weather.domain.WeatherConfig
import com.kiyori.feature.toolbox.weather.domain.WeatherCoordinates
import com.kiyori.feature.toolbox.weather.domain.WeatherHomeSummary
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import com.kiyori.feature.toolbox.weather.domain.WeatherSourceMode
import com.kiyori.feature.toolbox.weather.domain.WeatherUnits
import com.kiyori.feature.toolbox.weather.domain.WindSpeedUnit
import java.io.EOFException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherEngineTest {

    @Test
    fun qweatherHostPolicyAcceptsOfficialHttpsAndRejectsUntrustedHosts() {
        assertEquals(
            "abc.re.qweatherapi.com",
            QWeatherHostPolicy.normalizeAndValidateHost("https://ABC.RE.QWEATHERAPI.COM/"),
        )
        assertEquals(
            "dev.xy.qweatherapi.com",
            QWeatherHostPolicy.normalizeAndValidateHost("dev.xy.qweatherapi.com"),
        )
        assertNull(QWeatherHostPolicy.normalizeAndValidateHost("http://abc.re.qweatherapi.com"))
        assertNull(QWeatherHostPolicy.normalizeAndValidateHost("abc.qweatherapi.com.evil.com"))
        assertNull(QWeatherHostPolicy.normalizeAndValidateHost("api.qweather.com"))
        assertNull(QWeatherHostPolicy.normalizeAndValidateHost("abc.re.qweatherapi.com/v7"))
        assertNull(QWeatherHostPolicy.normalizeAndValidateHost(""))
        assertEquals("abcd••••wxyz", QWeatherHostPolicy.maskApiKey("abcd12345678wxyz"))
    }

    @Test
    fun secretRedactionAndTransientRetryBoundariesHold() {
        val redacted = WeatherHttpClient.redactSecret("failed with secret_key_999 on host", "secret_key_999")
        assertFalse(redacted.contains("secret_key_999"))
        assertTrue(redacted.contains("[REDACTED]"))

        assertTrue(
            WeatherHttpClient.isTransientNetworkFailure(
                SSLHandshakeException("Connection closed by peer").apply { initCause(EOFException()) },
            ),
        )
        assertFalse(
            WeatherHttpClient.isTransientNetworkFailure(
                SSLHandshakeException("cert").apply { initCause(CertificateException("bad cert")) },
            ),
        )
        assertFalse(WeatherHttpClient.isTransientNetworkFailure(SSLPeerUnverifiedException("hostname mismatch")))
    }

    @Test
    fun openMeteoForecastAndAirQualityParseAccuratelyWithoutFakingNulls() {
        val forecastJson = """
            {
              "timezone": "Asia/Shanghai",
              "current_units": { "temperature_2m": "°C" },
              "current": {
                "time": "2026-12-18T14:00",
                "temperature_2m": 12.6,
                "relative_humidity_2m": 54,
                "apparent_temperature": 10.2,
                "is_day": 1,
                "precipitation": 0.0,
                "weather_code": 63,
                "cloud_cover": 85,
                "surface_pressure": 1018.4,
                "wind_speed_10m": 14.4,
                "wind_direction_10m": 225,
                "wind_gusts_10m": 22.0
              },
              "hourly": {
                "time": ["2026-12-18T13:00", "2026-12-18T14:00", "2026-12-18T15:00"],
                "temperature_2m": [12.0, 12.6, 13.1],
                "weather_code": [3, 63, 61],
                "precipitation_probability": [20, 80, 60],
                "visibility": [9000, 8500, 10000],
                "dew_point_2m": [3.0, 3.5, 4.0],
                "uv_index": [1.5, 2.0, 1.0],
                "is_day": [1, 1, 1]
              },
              "daily": {
                "time": ["2026-12-18", "2026-12-19"],
                "weather_code": [63, 0],
                "temperature_2m_max": [14.0, 16.5],
                "temperature_2m_min": [6.0, 5.5],
                "sunrise": ["2026-12-18T07:15", "2026-12-19T07:16"],
                "sunset": ["2026-12-18T16:55", "2026-12-19T16:56"],
                "uv_index_max": [3.5, 4.2],
                "precipitation_probability_max": [80, 10]
              }
            }
        """.trimIndent()
        val loc = WeatherLocation("geo:1", "杭州", "浙江", "中国", 30.27, 120.15)
        val parsed = OpenMeteoProvider.parseForecast(forecastJson, loc, maxHours = 24)
        assertEquals(12.6, parsed.current.temperatureC, 0.01)
        assertEquals(WeatherCondition.MODERATE_RAIN, parsed.current.condition)
        assertEquals(54, parsed.current.humidityPercent)
        assertEquals(8.5, parsed.current.visibilityKm!!, 0.01)
        assertEquals(3.5, parsed.current.dewPointC!!, 0.01)
        // 从当前小时 14:00 开始，自动跳过过去时段 13:00
        assertEquals(2, parsed.hourly.size)
        assertEquals("2026-12-18T14:00", parsed.hourly.first().timeIso)
        assertEquals(2, parsed.daily.size)
        assertEquals("2026-12-18T07:15", parsed.daily.first().astro?.sunriseIso)

        // AQI 缺失必须返回 null，严禁伪造为 0
        val emptyAqiJson = """{"current": {"us_aqi": null, "european_aqi": null}}"""
        assertNull(OpenMeteoProvider.parseAirQuality(emptyAqiJson))

        val validAqiJson = """{"current": {"us_aqi": 42, "pm2_5": 11.4, "pm10": 24.0, "ozone": 65.0}}"""
        val aqi = OpenMeteoProvider.parseAirQuality(validAqiJson)
        assertNotNull(aqi)
        assertEquals(42, aqi!!.aqi)
        assertEquals("优", aqi.category)
        assertEquals(3, aqi.pollutants.size)
    }

    @Test
    fun openMeteoRejectsNonCelsiusOrUnsupportedCode() {
        val loc = WeatherLocation("geo:1", "北京", "", "", 39.9, 116.4)
        assertThrows(WeatherProviderException::class.java) {
            OpenMeteoProvider.parseForecast(
                """{"current_units":{"temperature_2m":"°F"},"current":{"temperature_2m":68.0,"weather_code":0}}""",
                loc,
            )
        }
        assertThrows(WeatherProviderException::class.java) {
            OpenMeteoProvider.parseForecast(
                """{"current_units":{"temperature_2m":"°C"},"current":{"temperature_2m":20.0,"weather_code":999}}""",
                loc,
            )
        }
    }

    @Test
    fun metNorwayParserNormalizesWindAndAggregatesDaily() {
        val metJson = """
            {
              "properties": {
                "timeseries": [
                  {
                    "time": "2026-12-18T06:00:00Z",
                    "data": {
                      "instant": {
                        "details": {
                          "air_temperature": 5.5,
                          "relative_humidity": 61.0,
                          "air_pressure_at_sea_level": 1022.5,
                          "cloud_area_fraction": 20.0,
                          "wind_speed": 2.5,
                          "wind_from_direction": 180.0
                        }
                      },
                      "next_1_hours": {
                        "summary": { "symbol_code": "clearsky_day" },
                        "details": { "precipitation_amount": 0.0 }
                      }
                    }
                  },
                  {
                    "time": "2026-12-18T12:00:00Z",
                    "data": {
                      "instant": {
                        "details": {
                          "air_temperature": 1.2,
                          "relative_humidity": 70.0,
                          "wind_speed": 3.0
                        }
                      },
                      "next_1_hours": {
                        "summary": { "symbol_code": "lightrain_night" },
                        "details": { "precipitation_amount": 0.8 }
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val loc = WeatherLocation("geo:met", "北京", "", "中国", 39.9, 116.4, timezone = "Asia/Shanghai")
        val bundle = MetNorwayProvider.parseLocationForecast(metJson, loc, "测试")
        assertEquals(5.5, bundle.current.temperatureC, 0.01)
        assertEquals(9.0, bundle.current.windSpeedKmh!!, 0.01) // 2.5 m/s * 3.6
        assertEquals(WeatherCondition.CLEAR, bundle.current.condition)
        assertEquals(2, bundle.hourly.size)
        assertTrue(bundle.daily.isNotEmpty())
        assertEquals("met_norway", bundle.attribution.primaryProviderId)
    }

    @Test
    fun qweatherV1AndV7ParsersNormalizeFractionsAndUnitsAccurately() {
        val currentJson = """
            {
              "validTime": "2026-12-18T21:15+08:00",
              "condition": { "text": "少云", "code": "102" },
              "temperature": { "value": -2.31, "unit": "°C" },
              "feelsLike": { "value": -5.73, "unit": "°C" },
              "humidity": 0.53,
              "wind": { "direction": { "degree": 261, "compass": "w" }, "speed": { "value": 1.81, "unit": "m/s" }, "scale": 2 },
              "windGust": { "value": 2.4, "unit": "m/s" },
              "pressure": { "value": 1039.45, "unit": "hPa" },
              "visibility": { "value": 20980, "unit": "m" },
              "dewPoint": { "value": -10.7, "unit": "°C" },
              "cloudCover": 0.21,
              "uvIndex": 0
            }
        """.trimIndent()
        val current = QWeatherProvider.parseCurrentV1(JsonParser.parseString(currentJson).asJsonObject, null)
        assertEquals(-2.31, current.temperatureC, 0.01)
        assertEquals(53, current.humidityPercent)
        assertEquals(21, current.cloudCoverPercent)
        assertEquals(1.81 * 3.6, current.windSpeedKmh!!, 0.05)
        assertEquals(20.98, current.visibilityKm!!, 0.01)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, current.condition)
        assertFalse(current.isDay)

        val aqiJson = """
            {
              "indexes": [
                {
                  "code": "cn-mee",
                  "name": "AQI (CN)",
                  "aqi": 31,
                  "level": "1",
                  "category": "优",
                  "primaryPollutant": null,
                  "health": {
                    "effect": "空气质量令人满意",
                    "advice": { "generalPopulation": "各类人群可正常活动。", "sensitivePopulation": "可正常活动。" }
                  }
                }
              ],
              "pollutants": [
                { "code": "pm2p5", "name": "PM 2.5", "concentration": { "value": 14.0, "unit": "μg/m³" } }
              ],
              "stations": [ { "id": "P58655", "name": "万寿西宫" } ]
            }
        """.trimIndent()
        val aqi = QWeatherProvider.parseAirQualityV1(JsonParser.parseString(aqiJson).asJsonObject)
        assertNotNull(aqi)
        assertEquals(31, aqi!!.aqi)
        assertEquals("cn-mee", aqi.standardCode)
        assertEquals("优", aqi.category)
        assertEquals(listOf("万寿西宫"), aqi.stationNames)

        val alertsJson = """
            {
              "alerts": [
                {
                  "id": "alert-1",
                  "senderName": "北京市气象台",
                  "eventType": { "name": "大风" },
                  "severity": "moderate",
                  "color": { "code": "yellow" },
                  "headline": "北京市气象台发布大风黄色预警",
                  "description": "预计阵风 8-9 级"
                }
              ]
            }
        """.trimIndent()
        val alerts = QWeatherProvider.parseAlertsV1(JsonParser.parseString(alertsJson).asJsonObject)
        assertEquals(1, alerts.size)
        assertEquals(AlertSeverity.MODERATE, alerts.first().severity)
    }

    @Test
    fun configLegacyMigrationAndCacheRoundTripPreserveAllFields() {
        val legacyJson = """
            {
              "mode": "MANUAL",
              "useFahrenheit": true,
              "manualCity": { "name": "杭州市", "admin": "浙江", "country": "中国", "latitude": 30.27, "longitude": 120.15 },
              "savedCities": [
                { "name": "上海市", "admin": "上海", "country": "中国", "latitude": 31.23, "longitude": 121.47 }
              ]
            }
        """.trimIndent()
        val migrated = WeatherConfigStore.migrateLegacyConfig(legacyJson)
        assertNotNull(migrated)
        assertFalse(migrated!!.useAutoLocation)
        assertEquals(TemperatureUnit.FAHRENHEIT, migrated.temperatureUnit)
        assertEquals(2, migrated.savedCities.size)
        assertEquals("杭州市", migrated.savedCities.first().name)

        val encodedCfg = WeatherConfigStore.encodeConfig(
            WeatherConfig(
                useAutoLocation = true,
                savedCities = migrated.savedCities,
                activeCityId = WEATHER_AUTO_LOCATION_ID,
                sourceMode = WeatherSourceMode.QWEATHER_ONLY,
                temperatureUnit = TemperatureUnit.CELSIUS,
                windSpeedUnit = WindSpeedUnit.BEAUFORT,
                pressureUnit = PressureUnit.MMHG,
            ),
        )
        val decodedCfg = WeatherConfigStore.decodeConfig(encodedCfg)
        assertEquals(WeatherSourceMode.QWEATHER_ONLY, decodedCfg.sourceMode)
        assertEquals(WindSpeedUnit.BEAUFORT, decodedCfg.windSpeedUnit)
        assertEquals(PressureUnit.MMHG, decodedCfg.pressureUnit)

        val now = 1_760_000_000_000L
        val summary = WeatherHomeSummary.Available(
            cityId = WEATHER_AUTO_LOCATION_ID,
            cityName = "北京",
            temperatureC = 18.4,
            condition = WeatherCondition.CLEAR,
            conditionText = "晴",
            isDay = true,
            observedAtEpochMillis = now - 60_000L,
            isRefreshing = false,
            isStale = false,
            isCurrentLocation = true,
            highestAlertSeverity = AlertSeverity.MODERATE,
            aqiValue = 35,
            aqiCategory = "优",
        )
        val restored = WeatherCacheStore.decodeHomeSummary(WeatherCacheStore.encodeHomeSummary(summary), now)
        assertNotNull(restored)
        assertEquals("北京", restored!!.cityName)
        assertEquals(AlertSeverity.MODERATE, restored.highestAlertSeverity)
        assertEquals(35, restored.aqiValue)
    }

    @Test
    fun shellWeatherOverlayBackAndSaveableCompatibility() {
        val origin = KiyoriShellState(primaryDestination = PrimaryDestination.MINI_APP_HOME)
        val opened = origin.openWeather(openCityManager = false)
        assertTrue(opened.weatherVisible)
        val back = opened.handleBack()
        assertEquals(KiyoriShellBackResult.CONSUMED, back.result)
        assertFalse(back.state.weatherVisible)
        assertEquals(origin, back.state)

        // 旧版 26 字段状态恢复时默认 weatherVisible = false
        val legacyValues = origin.toKiyoriShellSaveableValues().take(26)
        assertFalse(restoreKiyoriShellState(legacyValues).weatherVisible)

        // 完整状态往返保留 weatherVisible
        val restoredOpened = restoreKiyoriShellState(opened.toKiyoriShellSaveableValues())
        assertTrue(restoredOpened.weatherVisible)
    }

    @Test
    fun unitFormattingAndOfflineLookupWorkAsExpected() {
        assertEquals("32°F", WeatherUnits.formatTemperature(0.0, TemperatureUnit.FAHRENHEIT, true))
        assertEquals("2级", WeatherUnits.formatWindSpeed(10.0, WindSpeedUnit.BEAUFORT))
        assertEquals("北风", WeatherUnits.compassDirectionZh(0))
        assertEquals("南风", WeatherUnits.compassDirectionZh(180))
        assertEquals("760 mmHg", WeatherUnits.formatPressure(1013.25, PressureUnit.MMHG))
        assertEquals("盈凸月", WeatherUnits.moonPhaseLabelZh("waxing-gibbous"))
        val nearBeijing = WeatherLocationResolver.findNearestOfflineCity(WeatherCoordinates(39.91, 116.40))
        assertEquals("北京", nearBeijing?.name)
    }

    /**
     * 实网端到端集成测试：仅当通过临时进程环境变量传入 KIYORI_TEST_QWEATHER_HOST / KIYORI_TEST_QWEATHER_KEY 时执行，
     * 严禁在仓库源码中写入任何真实密钥。
     */
    @Test
    fun liveQWeatherProviderEndToEndWhenEnvConfigured() {
        val host = System.getenv("KIYORI_TEST_QWEATHER_HOST")?.trim().orEmpty()
        val key = System.getenv("KIYORI_TEST_QWEATHER_KEY")?.trim().orEmpty()
        if (host.isEmpty() || key.isEmpty()) return

        val provider = QWeatherProvider(
            snapshot = { QWeatherSnapshot(host, key) },
            httpClient = OkHttpClient(),
        )
        runBlocking {
            val conn = provider.testConnectivity()
            assertTrue("Connectivity failed: ${conn.message}", conn.success)
            assertEquals("北京", conn.cityName)
            assertNotNull(conn.temperatureC)

            val cities = provider.searchCities("杭州")
            assertTrue("Expected city results for 杭州", cities.isNotEmpty())
            val hangzhou = cities.first()
            assertNotNull(hangzhou.qweatherLocationId)

            val bundle = provider.fetchBundle(hangzhou, locationSourceLabel = "实网测试")
            assertEquals("qweather", bundle.attribution.primaryProviderId)
            assertTrue("Expected hourly forecast", bundle.hourly.size >= 24)
            assertTrue("Expected daily forecast", bundle.daily.size >= 7)
            assertNotNull("Expected AQI", bundle.airQuality)
            assertNotNull("Expected China minutely precipitation", bundle.minutely)
            assertTrue("Expected lifestyle indices", bundle.lifeIndices.isNotEmpty())
            assertTrue("Expected sunrise", !bundle.daily.first().astro?.sunriseIso.isNullOrBlank())
        }
    }
}
