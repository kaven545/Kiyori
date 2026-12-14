package com.kiyori.app.ai.weather

import java.io.EOFException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriWeatherModelsTest {
    @Test
    fun parsesCelsiusCurrentWeather() {
        val weather =
            parseKiyoriCurrentWeather(
                """
                {
                  "current_units": {"temperature_2m": "\u00b0C"},
                  "current": {"temperature_2m": 18.6, "weather_code": 63}
                }
                """.trimIndent(),
            )

        assertEquals(18.6, weather.temperatureCelsius, 0.0)
        assertEquals(KiyoriWeatherVisual.RAIN, weather.visual)
    }

    @Test
    fun mapsEveryOpenMeteoWmoGroup() {
        assertEquals(KiyoriWeatherVisual.CLEAR, mapKiyoriWeatherCode(0))
        assertEquals(KiyoriWeatherVisual.PARTLY_CLOUDY, mapKiyoriWeatherCode(2))
        assertEquals(KiyoriWeatherVisual.OVERCAST, mapKiyoriWeatherCode(3))
        assertEquals(KiyoriWeatherVisual.FOG, mapKiyoriWeatherCode(48))
        assertEquals(KiyoriWeatherVisual.DRIZZLE, mapKiyoriWeatherCode(57))
        assertEquals(KiyoriWeatherVisual.RAIN, mapKiyoriWeatherCode(82))
        assertEquals(KiyoriWeatherVisual.SNOW, mapKiyoriWeatherCode(86))
        assertEquals(KiyoriWeatherVisual.THUNDERSTORM, mapKiyoriWeatherCode(99))
    }

    @Test
    fun rejectsUnsupportedWeatherCode() {
        assertThrows(KiyoriWeatherResponseException::class.java) {
            mapKiyoriWeatherCode(100)
        }
    }

    @Test
    fun rejectsNonCelsiusResponse() {
        assertThrows(KiyoriWeatherResponseException::class.java) {
            parseKiyoriCurrentWeather(
                """
                {
                  "current_units": {"temperature_2m": "\u00b0F"},
                  "current": {"temperature_2m": 70.0, "weather_code": 0}
                }
                """.trimIndent(),
            )
        }
    }

    @Test
    fun roundTripsValidWeatherSnapshot() {
        val snapshot =
            KiyoriWeatherSnapshot(
                city = "Shanghai",
                temperatureCelsius = 28.5,
                visual = KiyoriWeatherVisual.PARTLY_CLOUDY,
                observedAtEpochMillis = 900_000L,
            )

        val decoded =
            decodeKiyoriWeatherSnapshot(
                json = encodeKiyoriWeatherSnapshot(snapshot),
                nowEpochMillis = 1_000_000L,
            )

        assertEquals(snapshot, decoded)
    }

    @Test
    fun rejectsCorruptFutureExpiredAndInvalidWeatherSnapshots() {
        val now = 10_000_000L
        assertNull(decodeKiyoriWeatherSnapshot("not-json", now))
        assertNull(
            decodeKiyoriWeatherSnapshot(
                """
                {
                  "schemaVersion": 1,
                  "city": "Shanghai",
                  "temperatureCelsius": 25.0,
                  "visual": "CLEAR",
                  "observedAtEpochMillis": ${now + 1}
                }
                """.trimIndent(),
                now,
            ),
        )
        assertNull(
            decodeKiyoriWeatherSnapshot(
                encodeKiyoriWeatherSnapshot(
                    KiyoriWeatherSnapshot(
                        city = "Shanghai",
                        temperatureCelsius = 25.0,
                        visual = KiyoriWeatherVisual.CLEAR,
                        observedAtEpochMillis = now - 1_001L,
                    ),
                ),
                nowEpochMillis = now,
                maxAgeMillis = 1_000L,
            ),
        )
        assertNull(
            decodeKiyoriWeatherSnapshot(
                """
                {
                  "schemaVersion": 1,
                  "city": "",
                  "temperatureCelsius": 25.0,
                  "visual": "UNKNOWN",
                  "observedAtEpochMillis": $now
                }
                """.trimIndent(),
                now,
            ),
        )
        assertNull(
            decodeKiyoriWeatherSnapshot(
                """
                {
                  "schemaVersion": 1,
                  "city": "Shanghai",
                  "temperatureCelsius": 1000.0,
                  "visual": "CLEAR",
                  "observedAtEpochMillis": $now
                }
                """.trimIndent(),
                now,
            ),
        )
    }

    @Test
    fun selectsNewestValidRecentLastKnownLocation() {
        val now = 2_000_000L
        val selected =
            selectRecentKiyoriWeatherLocation(
                candidates =
                    listOf(
                        locationCandidate(
                            provider = "network",
                            latitude = 31.2,
                            longitude = 121.5,
                            observedAtEpochMillis = now - 30_000L,
                        ),
                        locationCandidate(
                            provider = "gps",
                            latitude = 31.21,
                            longitude = 121.51,
                            observedAtEpochMillis = now - 5_000L,
                        ),
                        locationCandidate(
                            provider = "stale",
                            latitude = 31.22,
                            longitude = 121.52,
                            observedAtEpochMillis =
                                now - KIYORI_WEATHER_LAST_KNOWN_MAX_AGE_MILLIS - 1L,
                        ),
                        locationCandidate(
                            provider = "invalid",
                            latitude = 95.0,
                            longitude = 121.5,
                            observedAtEpochMillis = now,
                        ),
                    ),
                nowEpochMillis = now,
            )

        assertEquals("gps", selected?.provider)
    }

    @Test
    fun keepsAvailableWeatherVisibleAcrossRefreshFailure() {
        val available =
            KiyoriWeatherState.Available(
                city = "Shanghai",
                temperatureCelsius = 25.0,
                visual = KiyoriWeatherVisual.CLEAR,
                observedAtEpochMillis = 123L,
                isRefreshing = false,
            )

        val refreshing = available.beginRefresh()
        assertTrue(refreshing is KiyoriWeatherState.Available)
        assertTrue((refreshing as KiyoriWeatherState.Available).isRefreshing)

        val failed = refreshing.finishRefreshFailure(KiyoriWeatherFailure.NETWORK_UNAVAILABLE)
        assertEquals(available, failed)
        assertEquals(
            KiyoriWeatherState.Unavailable(KiyoriWeatherFailure.NETWORK_UNAVAILABLE),
            KiyoriWeatherState.Loading.finishRefreshFailure(
                KiyoriWeatherFailure.NETWORK_UNAVAILABLE,
            ),
        )
    }

    @Test
    fun classifiesTransientTlsHandshakeClosureWithoutRetryingCertificateFailures() {
        val eofHandshake =
            SSLHandshakeException("connection closed").apply {
                initCause(EOFException("connection closed"))
            }
        assertTrue(isTransientWeatherNetworkFailure(eofHandshake))
        assertTrue(isTransientWeatherNetworkFailure(SSLHandshakeException("Connection reset by peer")))

        val certFailure =
            SSLHandshakeException("Trust anchor not found").apply {
                initCause(CertificateException("invalid cert"))
            }
        assertFalse(isTransientWeatherNetworkFailure(certFailure))
        assertFalse(isTransientWeatherNetworkFailure(SSLPeerUnverifiedException("hostname mismatch")))
    }

    @Test
    fun resolvesWeatherCityNameAcrossMunicipalityFallbacks() {
        assertEquals("杭州市", resolveKiyoriWeatherCityName(" 杭州市 ", "西湖区", "浙江省"))
        assertEquals("朝阳区", resolveKiyoriWeatherCityName(" ", "朝阳区", "北京市"))
        assertEquals("上海市", resolveKiyoriWeatherCityName(null, null, "上海市"))
        assertNull(resolveKiyoriWeatherCityName("", "  ", null))
    }

    @Test
    fun parsesWttrInFallbackAndDailyForecast() {
        val weather = parseWttrInCurrentWeather(
            """
            {
              "current_condition": [
                {"temp_C": "22", "FeelsLikeC": "24", "humidity": "68", "windspeedKmph": "12", "weatherCode": "116"}
              ],
              "weather": [
                {"date": "2026-12-14", "maxtempC": "25", "mintempC": "16", "hourly": [{},{},{},{},{"weatherCode": "113"}]}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(22.0, weather.temperatureCelsius, 0.0)
        assertEquals(KiyoriWeatherVisual.PARTLY_CLOUDY, weather.visual)
        assertEquals("wttr.in", weather.details?.sourceName)
        assertEquals(68, weather.details?.humidityPercent)
        assertEquals(1, weather.details?.daily?.size)
        assertEquals(KiyoriWeatherVisual.CLEAR, weather.details?.daily?.first()?.visual)
    }

    @Test
    fun parsesOnlineReverseGeocodeIpLocationAndCitySearch() {
        assertEquals(
            "杭州市",
            parseBigDataCloudCity("""{"city":"杭州市","principalSubdivision":"浙江省"}"""),
        )
        val geo = parseGeoJsIpLocation("""{"latitude":"31.23","longitude":"121.47","city":"Shanghai"}""")
        assertEquals("Shanghai", geo?.city)
        assertEquals(31.23, geo!!.coordinates.latitude, 0.001)

        val searched = parseOpenMeteoGeocodingResults(
            """{"results":[{"name":"深圳市","admin1":"广东","country":"中国","latitude":22.54,"longitude":114.05}]}""",
        )
        assertEquals(1, searched.size)
        assertEquals("深圳市", searched.first().name)
    }

    @Test
    fun roundTripsManualCityConfigAndOfflineCityLookup() {
        val city = findNearestOfflineCity(KiyoriWeatherCoordinates(30.28, 120.16))
        assertEquals("杭州市", city?.name)
        assertTrue(searchOfflineCities("深圳").any { it.name == "深圳市" })

        val cfg = KiyoriWeatherConfig(
            mode = KiyoriWeatherLocationMode.MANUAL,
            manualCity = city,
            savedCities = listOfNotNull(city),
            useFahrenheit = true,
        )
        val decoded = decodeKiyoriWeatherConfig(encodeKiyoriWeatherConfig(cfg))
        assertEquals(cfg, decoded)
        assertEquals("77°F", formatKiyoriTemperature(25.0, useFahrenheit = true))
        assertEquals("25°C", formatKiyoriTemperature(25.0, useFahrenheit = false))
    }

    @Test
    fun staleCacheReaderPreservesAgedSnapshotWithoutCrashing() {
        val now = 100_000_000_000L
        val oldSnapshot = KiyoriWeatherSnapshot(
            city = "北京市",
            temperatureCelsius = 10.0,
            visual = KiyoriWeatherVisual.CLEAR,
            observedAtEpochMillis = now - KIYORI_WEATHER_SNAPSHOT_MAX_AGE_MILLIS * 4,
            isManualLocation = true,
        )
        val encoded = encodeKiyoriWeatherSnapshot(oldSnapshot)
        assertNull(decodeKiyoriWeatherSnapshot(encoded, now))
        val preserved = decodeKiyoriWeatherSnapshotAllowStale(encoded, now)
        assertEquals("北京市", preserved?.city)
        assertTrue(preserved?.isManualLocation == true)
    }

    private fun locationCandidate(
        provider: String,
        latitude: Double,
        longitude: Double,
        observedAtEpochMillis: Long,
    ): KiyoriWeatherLocationCandidate =
        KiyoriWeatherLocationCandidate(
            provider = provider,
            coordinates =
                KiyoriWeatherCoordinates(
                    latitude = latitude,
                    longitude = longitude,
                ),
            observedAtEpochMillis = observedAtEpochMillis,
        )
}
