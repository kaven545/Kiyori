package com.kiyori.runtime.browser.browser

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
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
    fun `R2-24 cancellation interrupts body IO while the remaining response is withheld`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val prefix = ByteArray(16 * 1024) { 1 }
        val readingRemainder = CountDownLatch(1)
        val releaseBody = CountDownLatch(1)
        val handlerDone = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val directory = Files.createTempDirectory("kiyori_r2_dl_cancel_").toFile()
        val executor = Executors.newSingleThreadExecutor()

        server.createContext("/stall") { exchange ->
            try {
                exchange.sendResponseHeaders(200, 2L * prefix.size)
                exchange.responseBody.write(prefix)
                exchange.responseBody.flush()
                if (releaseBody.await(10, TimeUnit.SECONDS)) {
                    runCatching { exchange.responseBody.write(prefix) }
                }
            } finally {
                runCatching { exchange.close() }
                handlerDone.countDown()
            }
        }

        try {
            server.start()
            BrowserDownloadTransport(
                BrowserDownloadTransportConfig(3, 6, 16, DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true)
            ).use { client ->
                val outcome = executor.submit<CancellationException> {
                    val reader = Thread.currentThread()
                    var received = 0
                    try {
                        client.downloadResourceWithRetry(
                            url = "http://127.0.0.1:${server.address.port}/stall",
                            headers = emptyMap(),
                            destination = File(directory, "payload"),
                            onChunk = { delta -> received += delta },
                            isCancelled = {
                                // 只有客户端读完整段后的下一次检查才放行。先固定 false，不能
                                // 让监视线程或本次检查直接用新取消值跳过真正的下一次 read。
                                val stop = cancelled.get()
                                if (Thread.currentThread() === reader && received == prefix.size && !stop) {
                                    readingRemainder.countDown()
                                }
                                stop
                            }
                        )
                        error("Download completed before the rest of the body was sent")
                    } catch (failure: CancellationException) {
                        failure
                    }
                }
                assertTrue("Client did not consume the first body segment", readingRemainder.await(5, TimeUnit.SECONDS))
                cancelled.set(true)
                val failure = outcome.awaitCancellation("Blocked body read")
                // 单纯命中循环顶端的取消检查没有 IOException，不能据此证明阻塞读取中止。
                assertTrue("No interrupted body IO", failure.cause is IOException)
                assertEquals("Server stopped withholding the response", 1L, handlerDone.count)
                releaseBody.countDown()
                assertTrue("Stalled handler did not exit", handlerDone.await(5, TimeUnit.SECONDS))
            }
        } finally {
            releaseBody.countDown()
            server.stop(0)
            executor.shutdownNow()
            directory.deleteRecursively()
        }
    }

    @Test
    fun `R2-24 cancellation at first retry gate prevents any further request`() =
        verifyBackoffCancellation(useGate = true)

    @Test
    fun `R2-24 explicit cancellation wakes the default real time retry wait`() =
        verifyBackoffCancellation(useGate = false)

    private fun verifyBackoffCancellation(useGate: Boolean) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val directory = Files.createTempDirectory("kiyori_r2_dl_retry_").toFile()
        val executor = Executors.newSingleThreadExecutor()
        val hits = AtomicInteger()
        val failureSent = CountDownLatch(1)
        val enteredGate = CountDownLatch(1)
        val releaseGate = CountDownLatch(1)
        // 响应处理和异常分支也会查询取消状态。等到退避入口及其循环内的检查后再观察等待。
        val workerChecked = CountDownLatch(4)
        val worker = AtomicReference<Thread>()
        server.createContext("/flaky") { exchange ->
            try {
                hits.incrementAndGet()
                // 直接给出可重试 HTTP 错误，避免依赖对端如何关闭不完整的响应体。
                exchange.sendResponseHeaders(500, -1)
                failureSent.countDown()
            } finally {
                exchange.close()
            }
        }
        val delay: ((Long) -> Unit)? = if (useGate) {
            { millis ->
                check(millis > 0L)
                enteredGate.countDown()
                check(releaseGate.await(10, TimeUnit.SECONDS)) { "Retry gate was never released" }
            }
        } else null
        try {
            server.start()
            BrowserDownloadTransport(
                BrowserDownloadTransportConfig(3, 6, 16, DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true),
                retryDelay = delay,
            ).use { client ->
                val retryFuture = executor.submit<CancellationException> {
                    worker.set(Thread.currentThread())
                    try {
                        client.downloadResourceWithRetry(
                            url = "http://127.0.0.1:${server.address.port}/flaky",
                            headers = emptyMap(),
                            destination = File(directory, "flaky"),
                            isCancelled = {
                                if (Thread.currentThread() === worker.get() && failureSent.count == 0L) {
                                    workerChecked.countDown()
                                }
                                false // 仅 cancelActiveRequests 能中止这次重试。
                            }
                        )
                        error("Retry completed instead of being cancelled")
                    } catch (failure: CancellationException) {
                        failure
                    }
                }
                if (useGate) {
                    assertTrue("First retry delay not reached", enteredGate.await(5, TimeUnit.SECONDS))
                } else {
                    assertTrue("Client did not observe retryable response", workerChecked.await(5, TimeUnit.SECONDS))
                    // 只观察首次失败之后下载线程的真实限时等待，不依赖栈帧、源码行号或固定睡眠。
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                    while (worker.get().state != Thread.State.TIMED_WAITING) {
                        check(hits.get() == 1 && !retryFuture.isDone && System.nanoTime() < deadline) {
                            "Default wait after the first failure was not observed"
                        }
                        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
                    }
                }
                assertEquals("Expected exactly one failed request before cancellation", 1, hits.get())
                assertTrue("Download already stopped before cancellation", !retryFuture.isDone)
                client.cancelActiveRequests()
                releaseGate.countDown()
                retryFuture.awaitCancellation("Retry backoff")
                assertEquals("A request was issued after cancellation", 1, hits.get())
            }
        } finally {
            releaseGate.countDown()
            server.stop(0)
            executor.shutdownNow()
            directory.deleteRecursively()
        }
    }

    private fun Future<CancellationException>.awaitCancellation(stage: String): CancellationException =
        try {
            get(1500, TimeUnit.MILLISECONDS)
        } catch (timeout: TimeoutException) {
            throw AssertionError("$stage did not cancel within 1500 ms", timeout)
        }
}
