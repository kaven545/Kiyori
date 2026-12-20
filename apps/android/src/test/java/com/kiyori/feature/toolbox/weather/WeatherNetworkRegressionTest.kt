package com.kiyori.feature.toolbox.weather

import com.google.gson.JsonParser
import com.kiyori.feature.toolbox.weather.data.WeatherHttpClient
import com.kiyori.feature.toolbox.weather.data.provider.OpenMeteoProvider
import com.kiyori.feature.toolbox.weather.data.provider.QWeatherProvider
import com.kiyori.feature.toolbox.weather.data.provider.WeatherProviderException
import com.kiyori.feature.toolbox.weather.data.weatherResult
import com.kiyori.feature.toolbox.weather.domain.WeatherLocation
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.CountDownLatch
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
        val provider = QWeatherProvider({ "sample.qweatherapi.com" }, { "fixture" }, transport)
        val bundle = provider.fetchBundle(city)
        assertEquals(18.0, bundle.current.temperatureC, 0.0)
        assertTrue(bundle.hourly.isEmpty())
        assertTrue(bundle.attribution.sectionWarnings.keys.containsAll(listOf("hourly", "minutely", "daily")))
        assertTrue(bundle.attribution.sectionSources.containsKey("alerts"))
        assertFalse(bundle.attribution.sectionWarnings.containsKey("alerts"))
    }

    @Test fun invalidMandatoryCurrentStillFails() = runBlocking {
        val provider = QWeatherProvider({ "sample.qweatherapi.com" }, { "fixture" }, client { "{}" })
        val result = weatherResult { provider.fetchBundle(city) }
        assertTrue(result.exceptionOrNull() is WeatherProviderException)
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
