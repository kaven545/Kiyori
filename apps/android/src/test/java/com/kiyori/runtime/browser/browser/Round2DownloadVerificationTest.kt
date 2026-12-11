package com.kiyori.runtime.browser.browser

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Formal behavioral regression tests for R2-23 (download credential scoping across redirects
 * and probe.finalUrl) and R2-24 (real-time cancellation interrupting blocked reads and retry backoff).
 */
class Round2DownloadVerificationTest {

    @Test
    fun `R2-23 cross-origin redirect and probe finalUrl strip original Cookie, X-Api-Key, and Authorization`() {
        val first = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val second = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val target = "http://localhost:${second.address.port}/file"
        val receivedCookie = AtomicReference<String?>()
        val receivedKey = AtomicReference<String?>()
        val receivedAuth = AtomicReference<String?>()
        val receivedUserAgent = AtomicReference<String?>()

        first.createContext("/redirect") { exchange ->
            exchange.responseHeaders.set("Location", target)
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        second.createContext("/file") { exchange ->
            receivedCookie.set(exchange.requestHeaders.getFirst("Cookie"))
            receivedKey.set(exchange.requestHeaders.getFirst("X-Api-Key"))
            receivedAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            receivedUserAgent.set(exchange.requestHeaders.getFirst("User-Agent"))
            exchange.responseHeaders.set("Content-Length", "9")
            exchange.responseHeaders.set("Accept-Ranges", "bytes")
            if (exchange.requestMethod == "HEAD") {
                exchange.sendResponseHeaders(200, -1)
            } else {
                exchange.sendResponseHeaders(200, 9)
                exchange.responseBody.use { it.write("SYNTHETIC".toByteArray()) }
            }
            exchange.close()
        }

        val directory = Files.createTempDirectory("kiyori_r2_dl_cred_").toFile()
        try {
            first.start()
            second.start()
            val transport = BrowserDownloadTransport(
                config = BrowserDownloadTransportConfig(3, 6, 16, DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true),
                retryDelay = {},
                targetCookieProvider = { url ->
                    if (url.startsWith("http://localhost:${second.address.port}/")) "targetScoped=OK" else null
                }
            )
            transport.use { client ->
                val headers = mapOf(
                    "Cookie" to "hostOnly=SYNTHETIC_COOKIE",
                    "X-Api-Key" to "SYNTHETIC_KEY",
                    "Authorization" to "Bearer SYNTHETIC_AUTH",
                    "User-Agent" to "KiyoriTest/1.0"
                )
                val probe = client.probe("http://127.0.0.1:${first.address.port}/redirect", headers)
                assertEquals(target, probe.finalUrl)
                assertEquals("Target host must only receive its own scoped cookie", "targetScoped=OK", receivedCookie.get())
                assertNull("Cross-origin redirect must strip X-Api-Key", receivedKey.get())
                assertNull("Cross-origin redirect must strip Authorization", receivedAuth.get())
                assertEquals("Non-sensitive User-Agent must be preserved", "KiyoriTest/1.0", receivedUserAgent.get())

                // Subsequent download using probe.finalUrl + probe.effectiveHeaders MUST NOT re-attach original auth
                val payloadFile = File(directory, "payload")
                client.downloadResourceWithRetry(probe.finalUrl, probe.effectiveHeaders, payloadFile)
                assertEquals("SYNTHETIC", payloadFile.readText())
                assertEquals("targetScoped=OK", receivedCookie.get())
                assertNull("probe.effectiveHeaders must not carry original Authorization", receivedAuth.get())
                assertNull("probe.effectiveHeaders must not carry original X-Api-Key", receivedKey.get())
            }
        } finally {
            first.stop(0)
            second.stop(0)
            directory.deleteRecursively()
        }
    }

    @Test
    fun `R2-24 cancellation actively interrupts blocked body read and stops retry backoff immediately`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val beforeRead = CountDownLatch(1)
        val releaseBody = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val retryHitCount = AtomicInteger(0)
        val directory = Files.createTempDirectory("kiyori_r2_dl_cancel_").toFile()
        val executor = Executors.newSingleThreadExecutor()

        server.createContext("/stall") { exchange ->
            try {
                exchange.sendResponseHeaders(200, 65536)
                exchange.responseBody.flush()
                // Hold the body open far longer than our cancellation bound
                releaseBody.await(5, TimeUnit.SECONDS)
                runCatching { exchange.responseBody.write(ByteArray(65536)) }
            } finally {
                runCatching { exchange.close() }
            }
        }
        server.createContext("/flaky") { exchange ->
            retryHitCount.incrementAndGet()
            // Close immediately with incomplete body to trigger IOException retry
            exchange.sendResponseHeaders(200, 1000)
            exchange.close()
        }

        try {
            server.start()
            BrowserDownloadTransport(
                BrowserDownloadTransportConfig(3, 6, 16, DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true)
            ).use { client ->
                val outcome = executor.submit<String> {
                    try {
                        client.downloadResourceWithRetry(
                            url = "http://127.0.0.1:${server.address.port}/stall",
                            headers = emptyMap(),
                            destination = File(directory, "payload"),
                            isCancelled = {
                                beforeRead.countDown()
                                cancelled.get()
                            }
                        )
                        "completed"
                    } catch (_: CancellationException) {
                        "cancelled"
                    }
                }
                assertTrue(beforeRead.await(5, TimeUnit.SECONDS))
                // Wait for blocking input.read() to start, then flip cancellation
                Thread.sleep(60)
                cancelled.set(true)
                // Must abort while the server is STILL holding releaseBody (without waiting for readTimeout)
                val result = outcome.get(1500, TimeUnit.MILLISECONDS)
                assertEquals("Blocked read must be actively cancelled", "cancelled", result)
            }

            // Also verify explicit cancelActiveRequests() stops retry backoff cleanly without extra attempts
            BrowserDownloadTransport(
                BrowserDownloadTransportConfig(3, 6, 16, DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true)
            ).use { client ->
                val retryCancelled = AtomicBoolean(false)
                val retryFuture = executor.submit<String> {
                    try {
                        client.downloadResourceWithRetry(
                            url = "http://127.0.0.1:${server.address.port}/flaky",
                            headers = emptyMap(),
                            destination = File(directory, "flaky"),
                            isCancelled = { retryCancelled.get() }
                        )
                        "completed"
                    } catch (_: CancellationException) {
                        "cancelled"
                    }
                }
                Thread.sleep(80)
                retryCancelled.set(true)
                client.cancelActiveRequests()
                assertEquals("cancelled", retryFuture.get(1500, TimeUnit.MILLISECONDS))
                assertTrue("Should not exhaust all 5 retries after cancellation", retryHitCount.get() < BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT)
            }
        } finally {
            releaseBody.countDown()
            server.stop(0)
            executor.shutdownNow()
            directory.deleteRecursively()
        }
    }
}
