package com.kiyori.runtime.player.runtime

import com.ai.assistance.operit.core.player.runtime.PlayerMediaStreamBridge
import com.ai.assistance.operit.core.player.runtime.isPlayerMediaProxyBridgeTarget
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 失败分支会写 Android 日志，必须使用有 Android 实现的宿主，不能让后台线程调用 mockable stub。
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = android.app.Application::class)
class PlayerMediaProxyBridgePolicyTest {
    @Test
    fun `closing bridge disconnects accepted clients that have not finished headers`() {
        val accepted = CountDownLatch(1)
        val bridge = PlayerMediaStreamBridge("http://127.0.0.1:1/video.mp4", emptyMap(), noProxySelector(),
            diagnostic = { _, message -> if (message == "桥接客户端已连接") accepted.countDown() })
        try {
            val uri = java.net.URI(bridge.start())
            Socket("127.0.0.1", uri.port).use { socket ->
                socket.soTimeout = 2_000
                socket.getOutputStream().apply { write("GET ${uri.path} HTTP/1.1\r\n".toByteArray()); flush() }
                assertTrue(accepted.await(5, TimeUnit.SECONDS))
                bridge.close()
                try { assertEquals(-1, socket.getInputStream().read()) }
                catch (_: java.net.SocketException) { /* TCP reset also confirms the accepted connection was closed. */ }
            }
        } finally { bridge.close() }
    }

    @Test
    fun `client reset while an error response is written never escapes the worker`() {
        val accepted = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val diagnostics = CopyOnWriteArrayList<String>()
        val bridge = PlayerMediaStreamBridge("http://127.0.0.1:1/video.mp4", emptyMap(), noProxySelector(),
            diagnostic = { _, message ->
                diagnostics += message
                if (message == "桥接客户端已连接") accepted.countDown()
                if (message.contains("stage=CLIENT_CONNECTION")) finished.countDown()
            })
        // 仅观察这个实例的线程，不替换进程的全局异常处理器。
        val executor = PlayerMediaStreamBridge::class.java.getDeclaredField("executor").run {
            isAccessible = true
            get(bridge) as java.util.concurrent.ThreadPoolExecutor
        }
        executor.threadFactory = java.util.concurrent.ThreadFactory { runnable -> Thread(runnable).apply {
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, failure -> uncaught += failure; finished.countDown() }
        } }
        try {
            val uri = java.net.URI(bridge.start())
            Socket("127.0.0.1", uri.port).use { socket ->
                socket.setSoLinger(true, 0)
                socket.getOutputStream().apply { write("GET ${uri.path} HTTP/1.1\r\nHost:".toByteArray()); flush() }
                assertTrue(accepted.await(5, TimeUnit.SECONDS))
            }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertTrue("Connection errors escaped: $uncaught", uncaught.isEmpty())
            assertTrue(diagnostics.any { it.contains("stage=CLIENT_CONNECTION") })
        } finally { bridge.close() }
    }

    @Test
    fun `only capability URLs are recognized as loopback media bridges`() {
        assertTrue(isPlayerMediaProxyBridgeTarget("http://127.0.0.1:39123/_kiyori_player/01234567890123456789012345678901"))
        assertFalse(isPlayerMediaProxyBridgeTarget("https://127.0.0.1:39123/_kiyori_player/01234567890123456789012345678901"))
        assertFalse(isPlayerMediaProxyBridgeTarget("http://127.0.0.1:39123/media"))
        assertFalse(isPlayerMediaProxyBridgeTarget("http://localhost:39123/01234567890123456789012345678901"))
        assertFalse(isPlayerMediaProxyBridgeTarget("http://127.0.0.1:39123/_kiyori_player/01234567890123456789012345678901-extra"))
        assertFalse(isPlayerMediaProxyBridgeTarget("http://[::1]:39123/_kiyori_player/01234567890123456789012345678901"))
    }

    @Test
    fun `bridge accepts ipv4 loopback requests and closes its listener`() {
        val upstream =
            ServerSocket(
                0,
                1,
                InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
            )
        val upstreamDone = CountDownLatch(1)
        val upstreamThread =
            Thread {
                try {
                    upstream.accept().use { socket ->
                        readHttpRequest(socket)
                        val body = "bridge-ok".toByteArray()
                        socket.getOutputStream().use { output ->
                            output.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(),
                            )
                            output.write(body)
                            output.flush()
                        }
                    }
                } finally {
                    upstreamDone.countDown()
                }
            }
        upstreamThread.start()

        val bridge =
            PlayerMediaStreamBridge(
                targetUrl = "http://127.0.0.1:${upstream.localPort}/video.mp4",
                requestHeaders = emptyMap(),
                proxySelector = object : ProxySelector() {
                    override fun select(uri: java.net.URI?): List<java.net.Proxy> =
                        listOf(java.net.Proxy.NO_PROXY)

                    override fun connectFailed(
                        uri: java.net.URI?,
                        sa: java.net.SocketAddress?,
                        ioe: java.io.IOException?,
                    ) = Unit
                },
            )
        val bridgeUrl = bridge.start()
        try {
            val connection = URL(bridgeUrl).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            assertTrue(isPlayerMediaProxyBridgeTarget(bridgeUrl))
            assertTrue(connection.inputStream.readBytes().contentEquals("bridge-ok".toByteArray()))
            assertTrue(upstreamDone.await(2, TimeUnit.SECONDS))
        } finally {
            bridge.close()
            upstream.close()
            upstreamThread.join(2_000)
        }

        val closedConnection = URL(bridgeUrl).openConnection() as java.net.HttpURLConnection
        closedConnection.connectTimeout = 500
        closedConnection.readTimeout = 500
        assertThrowsConnectionFailure { closedConnection.connect() }
    }

    @Test
    fun `bridge preserves upstream http status instead of collapsing it into eof`() {
        val upstream = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val diagnostics = CopyOnWriteArrayList<String>()
        val upstreamThread = Thread {
            upstream.accept().use { socket ->
                readHttpRequest(socket)
                socket.getOutputStream().use { output ->
                    val body = "upstream-private-error".toByteArray()
                    output.write(
                        "HTTP/1.1 503 Service Unavailable\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            .toByteArray(),
                    )
                    output.write(body)
                    output.flush()
                }
            }
        }
        upstreamThread.start()
        val bridge =
            PlayerMediaStreamBridge(
                targetUrl = "http://127.0.0.1:${upstream.localPort}/video.mp4",
                requestHeaders = emptyMap(),
                proxySelector = noProxySelector(),
                diagnostic = { _, message -> diagnostics += message },
            )
        try {
            val connection = URL(bridge.start()).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            assertEquals(503, connection.responseCode)
            assertTrue(connection.errorStream == null || connection.errorStream.readBytes().isEmpty())
            assertTrue(diagnostics.any { message -> message.contains("code=503") })
        } finally {
            bridge.close()
            upstream.close()
            upstreamThread.join(2_000)
        }
    }

    @Test
    fun `bridge returns bad gateway when upstream cannot be connected`() {
        val probe = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val unusedPort = probe.localPort
        probe.close()
        val diagnostics = CopyOnWriteArrayList<String>()
        val bridge =
            PlayerMediaStreamBridge(
                targetUrl = "http://127.0.0.1:$unusedPort/video.mp4",
                requestHeaders = emptyMap(),
                proxySelector = noProxySelector(),
                diagnostic = { _, message -> diagnostics += message },
            )
        try {
            val connection = URL(bridge.start()).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 2_000
            connection.readTimeout = 2_000
            assertEquals(502, connection.responseCode)
            assertTrue(diagnostics.any { message -> message.contains("stage=UPSTREAM_CONNECT") })
        } finally {
            bridge.close()
        }
    }

    @Test
    fun `bridge rejects an oversized request line with bad request`() {
        val bridge =
            PlayerMediaStreamBridge(
                targetUrl = "http://127.0.0.1:1/video.mp4",
                requestHeaders = emptyMap(),
                proxySelector = noProxySelector(),
            )
        try {
            val bridgeUrl = java.net.URI(bridge.start())
            Socket("127.0.0.1", bridgeUrl.port).use { socket ->
                val oversizedPath = "/_kiyori_player/" + "a".repeat(16 * 1024)
                val output = socket.getOutputStream()
                output.write("GET $oversizedPath HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                output.flush()
                val response = socket.getInputStream().bufferedReader().readLine()
                assertEquals("HTTP/1.1 400 Bad Request", response)
            }
        } finally {
            bridge.close()
        }
    }

    @Test
    fun `bridge detects disguised m3u8 playlists without extension and rewrites segment urls through bridge`() {
        val upstream = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val proxyCheckedHosts = CopyOnWriteArrayList<String>()
        val requestedPaths = CopyOnWriteArrayList<String>()
        val upstreamThread = Thread {
            repeat(2) {
                upstream.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    val reqLine = input.readLine().orEmpty()
                    requestedPaths += reqLine
                    while (true) {
                        val line = input.readLine()
                        if (line.isNullOrEmpty()) break
                    }
                    val output = socket.getOutputStream()
                    if (reqLine.contains("/api/play")) {
                        val playlist = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5.0,\nseg0.ts\n#EXT-X-ENDLIST\n".toByteArray()
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${playlist.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        output.write(playlist)
                    } else {
                        val seg = "TS-DATA".toByteArray()
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: ${seg.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        output.write(seg)
                    }
                    output.flush()
                }
            }
        }
        upstreamThread.start()
        val bridge = PlayerMediaStreamBridge(
            targetUrl = "http://127.0.0.1:${upstream.localPort}/api/play",
            requestHeaders = emptyMap(),
            proxySelector = object : ProxySelector() {
                override fun select(uri: java.net.URI?): List<java.net.Proxy> {
                    uri?.host?.let(proxyCheckedHosts::add)
                    return listOf(java.net.Proxy.NO_PROXY)
                }
                override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
            },
        )
        try {
            val bridgeUrl = bridge.start()
            val manifest = URL(bridgeUrl).openStream().bufferedReader().readText()
            assertTrue("Disguised M3U8 must be rewritten to bridge URL: $manifest", manifest.contains("http://127.0.0.1:"))
            val segUrl = manifest.lineSequence().first { it.startsWith("http://127.0.0.1:") }
            val segBytes = URL(segUrl).openStream().readBytes()
            assertEquals("TS-DATA", segBytes.toString(Charsets.UTF_8))
            assertTrue("Segment must be fetched via bridge: $requestedPaths", requestedPaths.any { it.contains("/api/seg0.ts") })
            assertTrue("Bridge ProxySelector must be consulted for upstream requests", proxyCheckedHosts.contains("127.0.0.1"))
        } finally {
            bridge.close()
            upstream.close()
            upstreamThread.join(2_000)
        }
    }

    @Test
    fun `cross origin redirect filters identity for redirected playlist and returning child`() {
        MockWebServer().use { origin ->
            MockWebServer().use { cdn ->
                origin.start()
                cdn.start()
                val headers = mutableMapOf(
                    "Cookie" to "session=origin",
                    "Authorization" to "Bearer origin",
                    "X-Api-Key" to "origin",
                    "X-Trace" to "test",
                    "Range" to "bytes=7-8",
                )
                val bridge = PlayerMediaStreamBridge(
                    origin.url("/start").toString(), headers, noProxySelector(), diagnostic = { _, _ -> },
                )
                bridge.use {
                    headers["Cookie"] = "session=changed"
                    origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdn.url("/vod/a.m3u8")))
                    cdn.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:1,\n${origin.url("/s.ts")}\n"))
                    origin.enqueue(MockResponse().setBody("segment"))
                    val manifest = readBody(bridge.start())
                    val segment = manifest.lineSequence().single { it.startsWith("http://") }
                    assertEquals("segment", readBody(segment))
                    val first = requireNotNull(origin.takeRequest(3, TimeUnit.SECONDS))
                    assertEquals("session=origin", first.getHeader("Cookie"))
                    assertNull(first.getHeader("Range"))
                    val redirected = requireNotNull(cdn.takeRequest(3, TimeUnit.SECONDS))
                    val child = requireNotNull(origin.takeRequest(3, TimeUnit.SECONDS))
                    for (request in listOf(redirected, child)) {
                        assertEquals("test", request.getHeader("X-Trace"))
                        for (name in listOf("Cookie", "Authorization", "X-Api-Key", "Range")) {
                            assertNull(request.getHeader(name))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `complete partial response is rewritten as 200 and loses upstream validators`() {
        MockWebServer().use { origin ->
            origin.start()
            val raw = "\uFEFF#EXTM3U\n#EXTINF:1,URI=\"title\"\ns.ts?a=1%2B2\n"
            val size = raw.toByteArray().size
            origin.enqueue(
                MockResponse().setResponseCode(206).setBody(raw)
                    .setHeader("Content-Range", "bytes 0-${size - 1}/$size")
                    .setHeader("ETag", "upstream").setHeader("Accept-Ranges", "bytes")
                    .setHeader("Last-Modified", "Fri, 05 Dec 2025 00:00:00 GMT"),
            )
            PlayerMediaStreamBridge(origin.url("/index.txt").toString(), emptyMap(), noProxySelector()).use { bridge ->
                val response = openConnection(bridge.start())
                try {
                    response.setRequestProperty("Range", "bytes=0-")
                    assertEquals(200, response.responseCode)
                    val result = response.inputStream.bufferedReader().use { it.readText() }
                    assertTrue(result.startsWith("#EXTM3U\n#EXTINF:1,URI=\"title\"\nhttp://127.0.0.1:"))
                    assertEquals(result.toByteArray().size, response.contentLength)
                    assertEquals("application/vnd.apple.mpegurl", response.contentType)
                    assertEquals("no-store", response.getHeaderField("Cache-Control"))
                    for (name in listOf("Content-Range", "ETag", "Last-Modified", "Accept-Ranges")) {
                        assertNull(response.getHeaderField(name))
                    }
                    assertEquals("bytes=0-", origin.takeRequest(3, TimeUnit.SECONDS)?.getHeader("Range"))
                } finally {
                    response.disconnect()
                }
            }
        }
    }

    @Test
    fun `incomplete playlist response fails before exposing any partial manifest`() {
        MockWebServer().use { origin ->
            origin.start()
            origin.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-7/42")
                .setBody("#EXTM3U\n"))
            PlayerMediaStreamBridge(origin.url("/index.m3u8").toString(), emptyMap(), noProxySelector()).use { bridge ->
                val response = openConnection(bridge.start())
                try {
                    assertEquals(502, response.responseCode)
                    assertNull(response.getHeaderField("Content-Range"))
                } finally {
                    response.disconnect()
                }
            }
        }
    }

    @Test
    fun `media range from player survives and applies only to that request`() {
        MockWebServer().use { origin ->
            origin.start()
            origin.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:1,\nfile.mp4\n"))
            origin.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 4-6/7").setBody("abc"))
            origin.enqueue(MockResponse().setBody("full"))
            val headers = mapOf("Cookie" to "session=one", "If-Range" to "old")
            PlayerMediaStreamBridge(origin.url("/index.m3u8").toString(), headers, noProxySelector()).use { bridge ->
                val segment = readBody(bridge.start()).lineSequence().single { it.startsWith("http://") }
                val response = openConnection(segment)
                try {
                    response.setRequestProperty("Range", "bytes=4-6")
                    assertEquals(206, response.responseCode)
                    assertEquals("bytes 4-6/7", response.getHeaderField("Content-Range"))
                    assertEquals("abc", response.inputStream.bufferedReader().use { it.readText() })
                } finally {
                    response.disconnect()
                }
                assertEquals("full", readBody(segment))
                for (expected in listOf(null, "bytes=4-6", null)) {
                    val received = requireNotNull(origin.takeRequest(3, TimeUnit.SECONDS))
                    assertEquals("session=one", received.getHeader("Cookie"))
                    assertEquals(expected, received.getHeader("Range"))
                    assertNull(received.getHeader("If-Range"))
                }
            }
        }
    }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3_000
            readTimeout = 5_000
            useCaches = false
        }

    private fun readBody(url: String): String {
        val response = openConnection(url)
        return try {
            response.inputStream.bufferedReader().use { it.readText() }
        } finally {
            response.disconnect()
        }
    }

    private fun noProxySelector(): ProxySelector =
        object : ProxySelector() {
            override fun select(uri: java.net.URI?): List<java.net.Proxy> =
                listOf(java.net.Proxy.NO_PROXY)

            override fun connectFailed(
                uri: java.net.URI?,
                sa: java.net.SocketAddress?,
                ioe: java.io.IOException?,
            ) = Unit
        }

    private fun readHttpRequest(socket: Socket) {
        val input = socket.getInputStream()
        var previous = -1
        var current: Int
        while (true) {
            current = input.read()
            if (current < 0) return
            if (previous == '\r'.code && current == '\n'.code) {
                // The bridge sends a standard header block; this helper only needs to
                // consume enough for the test server to produce its response.
                if (input.read() == '\r'.code && input.read() == '\n'.code) return
            }
            previous = current
        }
    }

    private fun assertThrowsConnectionFailure(block: () -> Unit) {
        try {
            block()
        } catch (error: java.net.ConnectException) {
            return
        } catch (error: java.net.SocketException) {
            return
        }
        throw AssertionError("Expected the closed bridge listener to reject the connection")
    }
}
