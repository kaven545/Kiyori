package com.kiyori.feature.toolbox.weather

import android.app.Application
import com.google.gson.JsonParser
import com.kiyori.data.preferences.EnvPreferences
import com.kiyori.feature.toolbox.weather.data.QWeatherSnapshot
import com.kiyori.feature.toolbox.weather.data.WeatherConfigStore
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.data.WeatherPublication
import com.kiyori.feature.toolbox.weather.data.provider.OpenMeteoProvider
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.data.weatherResult
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 仅使用应用拦截器构造本地响应，不依赖网络、系统定位或任何已保存的配置。 */
class WeatherNetworkRegressionTest {
    private val city = WeatherLocation("test", "示例", latitude = 39.9, longitude = 116.4, qweatherLocationId = "101010100")
    private val request = Request.Builder().url("https://weather.invalid/forecast").build()

    private fun client(reply: (Call) -> String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(reply(chain.call()).toResponseBody()).build()
    }.build()

    @Test fun cancellationStopsOnlyTheInFlightCall() = runBlocking {
        val started = CompletableDeferred<Call>()
        val release = CountDownLatch(1)
        val client = client { call ->
            started.complete(call)
            release.await(5, TimeUnit.SECONDS)
            "{}"
        }
        val loading = launch { WeatherHttpClient.executeGet(request, client) }
        try {
            val call = withTimeout(3000) { started.await() }
            withTimeout(2000) { loading.cancelAndJoin() }
            assertTrue(call.isCanceled())
        } finally {
            release.countDown()
            loading.cancelAndJoin()
        }
        assertEquals("{}", WeatherHttpClient.executeGet(request, client).body)
    }

    @Test fun optionalSectionNeverSwallowsCancellation() {
        assertThrows(CancellationException::class.java) {
            weatherResult<Unit> { throw CancellationException("exit") }
        }
        assertTrue(weatherResult<Unit> { throw IOException() }.isFailure)
    }

    @Test fun transientReadFailuresRetryOnceButHttpParsingDoesNotRetry() = runBlocking {
        val attempts = AtomicInteger()
        val client = client {
            if (attempts.incrementAndGet() == 1) throw EOFException()
            "ok"
        }
        assertEquals("ok", WeatherHttpClient.executeGet(request, client).body)
        assertEquals(2, attempts.get())
        val broken = client { attempts.incrementAndGet(); throw EOFException() }
        val result = weatherResult { WeatherHttpClient.executeGet(request, broken) }
        assertTrue(result.exceptionOrNull() is EOFException)
        assertEquals(4, attempts.get())
    }

    @Test fun optionalBrokenDataCannotReplaceAnOtherwiseValidCurrentObservation() = runBlocking {
        val transport = client { call ->
            val path = call.request().url.encodedPath
            when {
                path.startsWith("/weather/v1/current/") ->
                    """{"temperature":{"value":18},"condition":{"code":"100"},"validTime":"2026-12-18T10:00+08:00"}"""
                path.contains("/hourly/") -> """{"hours":42}"""
                path.contains("/weatheralert/") -> """{"alerts":[]}"""
                path.contains("/minutely/") -> throw IOException("offline")
                else -> "{}"
            }
        }
        val provider = QWeatherProvider({ QWeatherSnapshot("sample.qweatherapi.com", "fixture") }, transport)
        val bundle = provider.fetchBundle(city)
        assertEquals(18.0, bundle.current.temperatureC, 0.0)
        assertTrue(bundle.hourly.isEmpty())
        assertTrue(bundle.attribution.sectionWarnings.keys.containsAll(listOf("hourly", "minutely", "daily")))
        assertTrue(bundle.attribution.sectionSources.containsKey("alerts"))
        assertFalse(bundle.attribution.sectionWarnings.containsKey("alerts"))
    }

    @Test fun invalidMandatoryCurrentStillFails() = runBlocking {
        val provider = QWeatherProvider({ QWeatherSnapshot("sample.qweatherapi.com", "fixture") }, client { "{}" })
        val result = weatherResult { provider.fetchBundle(city) }
        assertTrue(result.exceptionOrNull() is WeatherProviderException)
    }

    @Test fun connectivityUsesOneSnapshotForBothRequestsAndOnlyFillsMissingOverrides() = runBlocking {
        val seen = CopyOnWriteArrayList<Pair<String, String?>>()
        val transport = client { call ->
            val req = call.request()
            seen.add(req.url.host to req.header("X-QW-Api-Key"))
            if (req.url.encodedPath == "/geo/v2/city/lookup") {
                """{"location":[{"name":"北京","id":"101010100","lat":"39.9","lon":"116.4"}]}"""
            } else {
                """{"temperature":{"value":18},"condition":{"code":"100"},"validTime":"2026-12-18T10:00+08:00"}"""
            }
        }
        var reads = 0
        val provider = QWeatherProvider({
            reads++
            QWeatherSnapshot("site$reads.qweatherapi.com", "fixture-$reads")
        }, transport)
        assertTrue(provider.testConnectivity().success)
        assertTrue(provider.testConnectivity(overrideHost = "host.qweatherapi.com").success)
        assertTrue(provider.testConnectivity(overrideKey = "custom-key").success)
        assertTrue(provider.testConnectivity("custom.qweatherapi.com", "custom-key").success)
        assertFalse(provider.testConnectivity("host.qweatherapi.com.invalid", "custom-key").success)
        assertEquals(3, reads)
        val expected = listOf(
            "site1.qweatherapi.com" to "fixture-1",
            "host.qweatherapi.com" to "fixture-2",
            "site3.qweatherapi.com" to "custom-key",
            "custom.qweatherapi.com" to "custom-key",
        )
        assertEquals(expected.flatMap { listOf(it, it) }, seen)
    }

    @Test fun lateQueryCannotRefillCacheAfterRouteRoundTripOrCityRemoval() = runBlocking {
        val publication = WeatherPublication()
        val cache = mutableListOf<String>()
        val original = publication.capture()
        val release = CompletableDeferred<Unit>()
        val late = launch {
            release.await()
            assertFalse(publication.publish(original, checkCities = true) { cache.add("old-route") })
        }
        publication.resetRoute()
        publication.resetRoute()
        val beforeDeletion = publication.capture()
        publication.forgetCity()
        release.complete(Unit)
        late.join()
        assertFalse(publication.publish(beforeDeletion, checkCities = true) { cache.add("deleted") })
        assertFalse(publication.publish(original, checkCities = false) { cache.add("old-slot") })
        assertTrue(publication.publish(beforeDeletion, checkCities = false) { cache.add("other-slot") })
        assertTrue(publication.publish(publication.capture(), checkCities = true) { cache.add("new") })
        assertEquals(listOf("other-slot", "new"), cache)
    }

    @Test fun hourlyHorizonCoversLateEveningWithoutExpandingDailyResults() = runBlocking {
        val observed = CompletableDeferred<String?>()
        val transport = client { call ->
            val url = call.request().url
            if (url.queryParameter("hourly") != null) {
                observed.complete(url.queryParameter("forecast_days"))
                """{"current":{"temperature_2m":10,"time":"2026-12-18T23:45","weather_code":0},
                   "daily":{"time":["2026-12-18","2026-12-19"],"temperature_2m_max":[12,13],
                   "temperature_2m_min":[8,7],"weather_code":[0,0]}}"""
            } else "{}"
        }
        val bundle = OpenMeteoProvider(transport).fetchBundle(city, "fixture", 168, 1)
        assertEquals("8", withTimeout(1000) { observed.await() })
        assertEquals(1, bundle.daily.size)
    }

    @Test fun invalidPrecipitationIsNeverAZeroReading() {
        val root = JsonParser.parseString("""{"minutely":[
            {"fxTime":"2026-12-18T11:05+08:00","precip":"NaN"},
            {"fxTime":"2026-12-18T11:10+08:00","precip":-1},
            {"fxTime":"2026-12-18T11:15+08:00"}]}""").asJsonObject
        assertNull(QWeatherProvider.parseMinutelyV7(root))
        assertNull(QWeatherProvider.parsePercentFractionOrWhole(101.0))
        assertEquals(0, QWeatherProvider.parsePercentFractionOrWhole(0.0))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class GenerationWeatherNetworkRegressionTest {
    @Test fun keyReplacementAndRestorationInvalidateOldSnapshotEvenWithIdenticalPreview() {
        val context = RuntimeEnvironment.getApplication()
        val store = WeatherConfigStore(context)
        val env = EnvPreferences.getInstance(context)
        store.saveQWeatherConfig("sample.qweatherapi.com", "ABCD-first-1234", "北京")
        val first = store.readQWeatherSnapshot()
        assertEquals("sample.qweatherapi.com", first.host)
        assertEquals("ABCD-first-1234", first.apiKey)
        assertEquals("北京", first.defaultCity)
        assertFalse(first.toString().contains("ABCD-first-1234"))
        env.setEnv("UNRELATED_WEATHER_FIXTURE", "value")
        assertEquals(first.generation, store.readQWeatherSnapshot().generation)
        env.setEnv(WeatherConfigStore.ENV_QWEATHER_API_KEY, "ABCD-other-1234")
        val changed = store.readQWeatherSnapshot()
        assertEquals(first.status().maskedKeyPreview, changed.status().maskedKeyPreview)
        assertTrue(changed.generation > first.generation)
        env.setEnv(WeatherConfigStore.ENV_QWEATHER_API_KEY, "ABCD-first-1234")
        val restored = store.readQWeatherSnapshot()
        assertEquals(first.apiKey, restored.apiKey)
        assertTrue(restored.generation > changed.generation)
        store.saveQWeatherConfig("other.qweatherapi.com", null, "杭州")
        val next = store.readQWeatherSnapshot()
        assertEquals("other.qweatherapi.com", next.host)
        assertEquals(first.apiKey, next.apiKey)
        assertEquals("杭州", next.defaultCity)
        assertTrue(next.generation > restored.generation)
    }
}
