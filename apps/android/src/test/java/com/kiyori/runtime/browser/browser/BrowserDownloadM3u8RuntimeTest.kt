package com.kiyori.runtime.browser.browser

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserDownloadM3u8RuntimeTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `signed relative TS resources keep their own query and offline URIs use protocol slashes`() = runBlocking {
        LoopbackServer().use { server ->
            server.text("/vod/index.m3u8", "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nseg.ts?hash=a%2Bb%3D&expires=123\n#EXT-X-ENDLIST")
            server.checkQuery("/vod/seg.ts", "hash=a%2Bb%3D&expires=123")
            server.start()
            val output = temporaryFolder.root.resolve("带 空格.m3u8")
            val resources = browserM3u8PackageDirectoryFor(output)
            newTransport().use { transport ->
                val result = downloadBrowserM3u8(server.url("/vod/index.m3u8?playlist=other"), emptyMap(), transport,
                    true, 3, output, resources)
                assertTrue(result.isPackage)
                val uri = output.readLines().first { it.startsWith("file:") }
                assertTrue(uri.startsWith("file:///"))
                assertEquals(resources.resolve("segment_0.ts").canonicalFile, java.io.File(java.net.URI(uri)).canonicalFile)
            }
        }
    }

    @Test
    fun `automatic merge follows highest bandwidth and downloads local package`() = runBlocking {
        LoopbackServer().use { server ->
            server.text("/master.m3u8", """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=100
                low/index.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=900
                high/index.m3u8
            """.trimIndent())
            server.text("/high/index.m3u8", """
                #EXTM3U
                #EXT-X-KEY:METHOD=AES-128,URI="keys/key.bin"
                #EXT-X-MAP:URI="init.mp4"
                #EXTINF:4,
                segments/one.ts
            """.trimIndent())
            server.bytes("/high/index.m3u8/keys/key.bin", byteArrayOf(1, 2))
            server.bytes("/high/keys/key.bin", byteArrayOf(3, 4, 5))
            server.bytes("/high/index.mp4", byteArrayOf(6))
            server.bytes("/high/init.mp4", byteArrayOf(7, 8))
            server.bytes("/high/segments/one.ts", byteArrayOf(9, 10, 11, 12))
            server.start()

            val output = temporaryFolder.newFile("video.m3u8.part").also { it.delete() }
            val packageDirectory = temporaryFolder.root.resolve("video.m3u8.files")
            val reported = AtomicInteger()
            newTransport().use { transport ->
                val result =
                    downloadBrowserM3u8(
                        playlistUrl = server.url("/master.m3u8"),
                        headers = emptyMap(),
                        transport = transport,
                        packageOffline = true,
                        m3u8ThreadCount = 3,
                        outputPlaylistFile = output,
                        packageDirectory = packageDirectory,
                        onChunk = { bytes -> reported.addAndGet(bytes) },
                    )

                assertTrue(result.isPackage)
                assertTrue(output.exists())
                assertTrue(packageDirectory.resolve("segment_0.ts").exists())
                assertTrue(packageDirectory.resolve("resource_0.bin").exists())
                assertTrue(packageDirectory.resolve("resource_1.mp4").exists())
                assertTrue(output.readText().contains(packageDirectoryUri(packageDirectory)))
                assertTrue(
                    isCompleteBrowserM3u8Package(
                        rewrite =
                            rewriteBrowserM3u8MediaPlaylist(
                                content = serverContentForPackageIntegrity(),
                                baseUrl = server.url("/high/index.m3u8"),
                                packageDirectoryUri = packageDirectoryUri(packageDirectory),
                            ),
                        packageDirectory = packageDirectory,
                    ),
                )
                assertEquals(result.storedBytes, output.length() + browserM3u8DirectorySizeBytes(packageDirectory))
                assertEquals(result.storedBytes.toInt(), reported.get())
                assertFalse(output.readText().contains("low/index.m3u8"))
            }
        }
    }

    @Test
    fun `automatic merge disabled stores the server playlist without a companion directory`() = runBlocking {
        LoopbackServer().use { server ->
            val playlist = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nvariant.m3u8"
            server.text("/master.m3u8", playlist)
            server.start()
            val output = temporaryFolder.newFile("master.m3u8.part").also { it.delete() }
            val packageDirectory = temporaryFolder.root.resolve("master.m3u8.files")

            newTransport().use { transport ->
                val result =
                    downloadBrowserM3u8(
                        playlistUrl = server.url("/master.m3u8"),
                        headers = emptyMap(),
                        transport = transport,
                        packageOffline = false,
                        m3u8ThreadCount = 3,
                        outputPlaylistFile = output,
                        packageDirectory = packageDirectory,
                    )

                assertFalse(result.isPackage)
                assertEquals(playlist, output.readText())
                assertFalse(packageDirectory.exists())
            }
        }
    }

    @Test
    fun `offline packaging leaves existing directories and playlists untouched`() = runBlocking {
        LoopbackServer().use { server ->
            server.text("/playlist.m3u8", "#EXTM3U\n#EXTINF:4,\nsegment.ts")
            server.start()
            val output = temporaryFolder.newFile("existing.part").apply { writeText("playlist") }
            val directory = temporaryFolder.newFolder("existing.files")
            val marker = directory.resolve("marker").apply { writeText("keep") }
            newTransport().use { transport ->
                listOf(true, false).forEach { offline ->
                    assertThrows(RuntimeException::class.java) {
                        runBlocking {
                            downloadBrowserM3u8(server.url("/playlist.m3u8"), emptyMap(), transport, offline, 3, output, directory)
                        }
                    }
                    assertEquals("keep", marker.readText())
                    assertEquals("playlist", output.readText())
                }
            }
        }
    }

    @Test
    fun `resource failure removes the incomplete package and rolls progress back`() = runBlocking {
        LoopbackServer().use { server ->
            server.text("/playlist.m3u8", "#EXTM3U\n#EXTINF:4,\nsegment.ts")
            server.status("/segment.ts", 503)
            server.start()
            val output = temporaryFolder.newFile("failed.m3u8.part").also { it.delete() }
            val packageDirectory = temporaryFolder.root.resolve("failed.m3u8.files")
            var reported = 0L

            newTransport(retryDelay = {}).use { transport ->
                assertThrows(Exception::class.java) {
                    runBlocking {
                        downloadBrowserM3u8(
                            playlistUrl = server.url("/playlist.m3u8"),
                            headers = emptyMap(),
                            transport = transport,
                            packageOffline = true,
                            m3u8ThreadCount = 3,
                            outputPlaylistFile = output,
                            packageDirectory = packageDirectory,
                            onChunk = { bytes -> reported += bytes.toLong() },
                        )
                    }
                }
            }

            assertFalse(output.exists())
            assertFalse(packageDirectory.exists())
            assertEquals(0L, reported)
        }
    }

    @Test
    fun `invalid playlist content never creates a completed artifact`() = runBlocking {
        LoopbackServer().use { server ->
            server.text("/invalid.m3u8", "<html>login required</html>")
            server.start()
            val output = temporaryFolder.newFile("invalid.m3u8.part").also { it.delete() }
            val packageDirectory = temporaryFolder.root.resolve("invalid.m3u8.files")

            newTransport(retryDelay = {}).use { transport ->
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking {
                        downloadBrowserM3u8(
                            playlistUrl = server.url("/invalid.m3u8"),
                            headers = emptyMap(),
                            transport = transport,
                            packageOffline = true,
                            m3u8ThreadCount = 3,
                            outputPlaylistFile = output,
                            packageDirectory = packageDirectory,
                        )
                    }
                }
            }

            assertFalse(output.exists())
            assertFalse(packageDirectory.exists())
        }
    }

    @Test
    fun `external rendition master is rejected instead of producing a silent package`() = runBlocking {
        LoopbackServer().use { server ->
            server.text(
                "/master.m3u8",
                """
                #EXTM3U
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="Main",URI="audio.m3u8"
                #EXT-X-STREAM-INF:BANDWIDTH=800000,AUDIO="aac"
                video.m3u8
                """.trimIndent(),
            )
            server.start()
            val output = temporaryFolder.newFile("external-audio.m3u8.part").also { it.delete() }
            val packageDirectory = temporaryFolder.root.resolve("external-audio.m3u8.files")

            newTransport(retryDelay = {}).use { transport ->
                assertThrows(IOException::class.java) {
                    runBlocking {
                        downloadBrowserM3u8(
                            playlistUrl = server.url("/master.m3u8"),
                            headers = emptyMap(),
                            transport = transport,
                            packageOffline = true,
                            m3u8ThreadCount = 3,
                            outputPlaylistFile = output,
                            packageDirectory = packageDirectory,
                        )
                    }
                }
            }

            assertFalse(output.exists())
            assertFalse(packageDirectory.exists())
        }
    }

    @Test
    fun `automatic merge rejects a fifth master level`() {
        LoopbackServer().use { server ->
            repeat(MAX_BROWSER_M3U8_VARIANT_DEPTH + 1) { level ->
                server.text(
                    "/level$level.m3u8",
                    "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=$level\nlevel${level + 1}.m3u8",
                )
            }
            server.text("/level5.m3u8", "#EXTM3U\n#EXTINF:4,\nsegment.ts")
            server.start()
            val output = temporaryFolder.newFile("deep.m3u8.part").also { it.delete() }
            val packageDirectory = temporaryFolder.root.resolve("deep.m3u8.files")

            newTransport().use { transport ->
                assertThrows(IOException::class.java) {
                    runBlocking {
                        downloadBrowserM3u8(
                            playlistUrl = server.url("/level0.m3u8"),
                            headers = emptyMap(),
                            transport = transport,
                            packageOffline = true,
                            m3u8ThreadCount = 3,
                            outputPlaylistFile = output,
                            packageDirectory = packageDirectory,
                        )
                    }
                }
            }

            assertFalse(output.exists())
            assertFalse(packageDirectory.exists())
        }
    }

    @Test
    fun `renaming a package moves the companion directory and local playlist URIs`() {
        val current = temporaryFolder.newFile("video.m3u8")
        val currentDirectory = browserM3u8PackageDirectoryFor(current)
        assertTrue(currentDirectory.mkdirs())
        currentDirectory.resolve("segment_0.ts").writeText("segment")
        current.writeText("${packageDirectoryUri(currentDirectory)}segment_0.ts")
        val renamed = temporaryFolder.root.resolve("renamed.m3u8")

        renameBrowserM3u8Package(current, renamed)

        assertFalse(current.exists())
        assertTrue(renamed.exists())
        assertFalse(currentDirectory.exists())
        assertTrue(browserM3u8PackageDirectoryFor(renamed).exists())
        assertTrue(renamed.readText().contains(packageDirectoryUri(browserM3u8PackageDirectoryFor(renamed))))
    }

    @Test
    fun `renaming a legacy package repairs single slash file URIs`() {
        val current = temporaryFolder.newFile("old space.m3u8")
        val resources = browserM3u8PackageDirectoryFor(current).also { it.mkdirs() }
        resources.resolve("segment_0.ts").writeText("segment")
        current.writeText("${resources.toURI()}segment_0.ts")
        val renamed = temporaryFolder.root.resolve("new space.m3u8")
        renameBrowserM3u8Package(current, renamed)
        val uri = renamed.readText()
        assertTrue(uri.startsWith("file:///"))
        assertTrue(java.io.File(java.net.URI(uri)).isFile)
    }

    @Test
    fun `shared resource shorter than last byte range rolls back bytes directory and playlist`() {
        LoopbackServer().use { server ->
            server.text("/index.m3u8", "#EXTM3U\n#EXT-X-BYTERANGE:4@0\ns.mp4\n#EXT-X-BYTERANGE:4\ns.mp4")
            server.bytes("/s.mp4", ByteArray(7))
            server.start()
            val output = temporaryFolder.root.resolve("short.m3u8")
            val directory = browserM3u8PackageDirectoryFor(output)
            val bytes = AtomicInteger()
            newTransport().use { transport ->
                assertThrows(IOException::class.java) {
                    runBlocking {
                        downloadBrowserM3u8(
                            server.url("/index.m3u8"), emptyMap(), transport, true, 3, output, directory,
                            onChunk = { bytes.addAndGet(it) },
                        )
                    }
                }
            }
            assertEquals(0, bytes.get())
            assertFalse(output.exists())
            assertFalse(directory.exists())
        }
    }

    @Test
    fun `valid shared resource counted once and integrity rechecks disk length`() = runBlocking {
        LoopbackServer().use { server ->
            val source = "#EXTM3U\n#EXT-X-MAP:URI=\"s.mp4\",BYTERANGE=\"4@0\"\n#EXT-X-BYTERANGE:6@4\ns.mp4"
            server.text("/index.m3u8", source)
            server.bytes("/s.mp4", ByteArray(10))
            server.start()
            val output = temporaryFolder.root.resolve("range.m3u8")
            val directory = browserM3u8PackageDirectoryFor(output)
            val url = server.url("/index.m3u8")
            newTransport().use { transport ->
                val result = downloadBrowserM3u8(url, emptyMap(), transport, true, 3, output, directory)
                assertEquals(output.length() + 10L, result.storedBytes)
                val rewrite = rewriteBrowserM3u8MediaPlaylist(source, url, packageDirectoryUri(directory))
                assertTrue(isCompleteBrowserM3u8Package(rewrite, directory))
                directory.listFiles()!!.single().writeBytes(ByteArray(9))
                assertFalse(isCompleteBrowserM3u8Package(rewrite, directory))
            }
        }
    }

    @Test
    fun `invalid utf8 in a segment address fails before creating a package`() {
        LoopbackServer().use { server ->
            server.bytes("/invalid.m3u8", "#EXTM3U\n#EXTINF:1,\na".toByteArray() + 0xc2.toByte())
            server.start()
            val output = temporaryFolder.root.resolve("malformed.m3u8")
            val directory = browserM3u8PackageDirectoryFor(output)
            newTransport().use { transport ->
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking {
                        downloadBrowserM3u8(
                            server.url("/invalid.m3u8"), emptyMap(), transport, true, 3, output, directory,
                        )
                    }
                }
            }
            assertFalse(output.exists())
            assertFalse(directory.exists())
        }
    }

    @Test
    fun `package rename only changes actual local references`() {
        val current = temporaryFolder.newFile("old.m3u8")
        val directory = browserM3u8PackageDirectoryFor(current).also { it.mkdirs() }
        directory.resolve("one.ts").writeText("segment")
        val old = packageDirectoryUri(directory) + "one.ts"
        val comment = "#EXTINF:4,$old"
        val signed = "https://example.test/v?next=$old"
        current.writeText("#EXTM3U\n#EXT-X-MAP:URI=\"$old\"\n$comment\n$old\n#EXTINF:1,\n$signed")
        val renamed = temporaryFolder.root.resolve("new.m3u8")
        renameBrowserM3u8Package(current, renamed)
        val new = packageDirectoryUri(browserM3u8PackageDirectoryFor(renamed)) + "one.ts"
        assertEquals("#EXTM3U\n#EXT-X-MAP:URI=\"$new\"\n$comment\n$new\n#EXTINF:1,\n$signed", renamed.readText())
    }

    @Test
    fun `master playlist survives ad policy and media filter keeps tied longest groups`() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100,CODECS=\"aac,h264\"\nhigh/index.m3u8"
        assertEquals(master, filterBrowserM3u8Ads(master))
        val media = "#EXTM3U\n#EXTINF:30,\na.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:4,\nad.ts\n" +
            "#EXT-X-DISCONTINUITY\n#EXTINF:30,\nb.ts\n#EXT-X-ENDLIST"
        val filtered = filterBrowserM3u8Ads(media)
        assertFalse(filtered.contains("ad.ts"))
        assertTrue(filtered.contains("a.ts"))
        assertTrue(filtered.contains("b.ts"))
    }

    @Test
    fun `master variant selection rejects dangling or mixed declarations and keeps group commas`() {
        val url = "https://media.example/vod/index.m3u8"
        val stream = "#EXT-X-STREAM-INF:BANDWIDTH=400,AUDIO=\"zh,main\""
        val master = "#EXTM3U\n$stream\n# comment\nmain.m3u8"
        val selected = requireNotNull(selectHighestBandwidthBrowserM3u8Variant(master, url))
        assertEquals("zh,main", selected.audioGroupId)
        for (tail in listOf("\n$stream", "\n$stream\n$stream\nb", "\n#EXTINF:1,\na")) {
            assertThrows(IllegalArgumentException::class.java) {
                selectHighestBandwidthBrowserM3u8Variant(master + tail, url)
            }
        }
    }

    private fun newTransport(
        retryDelay: (Long) -> Unit = {},
    ): BrowserDownloadTransport =
        BrowserDownloadTransport(
            BrowserDownloadTransportConfig(
                maxConcurrentTasks = 1,
                normalThreadCount = 3,
                m3u8ThreadCount = 3,
                chunkSizeKb = DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB,
                enableHttp2 = true,
            ),
            retryDelay = retryDelay,
        )

    private fun serverContentForPackageIntegrity(): String =
        """
        #EXTM3U
        #EXT-X-KEY:METHOD=AES-128,URI="keys/key.bin"
        #EXT-X-MAP:URI="init.mp4"
        #EXTINF:4,
        segments/one.ts
        """.trimIndent()

    private class LoopbackServer : Closeable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        fun text(path: String, content: String) {
            bytes(path, content.toByteArray(StandardCharsets.UTF_8), "application/vnd.apple.mpegurl")
        }

        fun checkQuery(path: String, expected: String) {
            server.createContext(path) { exchange ->
                if (exchange.requestURI.rawQuery == expected) exchange.respond(200, byteArrayOf(1, 2, 3), "video/mp2t")
                else exchange.respond(403, ByteArray(0), "text/plain")
            }
        }

        fun bytes(path: String, content: ByteArray, contentType: String = "application/octet-stream") {
            server.createContext(path) { exchange -> exchange.respond(200, content, contentType) }
        }

        fun status(path: String, status: Int) {
            server.createContext(path) { exchange -> exchange.respond(status, ByteArray(0), "text/plain") }
        }

        fun start() = server.start()

        fun url(path: String): String = "http://127.0.0.1:${server.address.port}$path"

        override fun close() = server.stop(0)
    }
}

private fun HttpExchange.respond(status: Int, body: ByteArray, contentType: String) {
    responseHeaders.set("Content-Type", contentType)
    sendResponseHeaders(status, body.size.toLong())
    responseBody.use { output -> output.write(body) }
}
