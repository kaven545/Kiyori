package com.kiyori.platform.bilibili

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.browser.browser.BrowserDownloadTransport
import com.kiyori.runtime.browser.browser.BrowserDownloadTransportConfig
import com.kiyori.runtime.browser.browser.DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB
import com.kiyori.runtime.browser.browser.browserDashMuxArguments
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 只在显式提供私有输入时联网；报告只记录数量和状态，不持久化身份、Cookie 或签名 URL。 */
class BiliLibraryLiveTest {
    @Test fun authorizedSixTargetsResolveAndReadMediaThroughProductionTransport() = runBlocking {
        val input = System.getenv("KIYORI_BILI_LIVE_CONFIG")
        assumeTrue("No explicit authorized live configuration", input != null)
        val config = JSONObject(File(requireNotNull(input)).readText())
        assumeTrue("Six-target probe not requested", config.optBoolean("probe_only"))
        val cookie = File(config.getString("cookie_file")).readText().trim()
        val output = File(config.getString("output_directory")).apply { mkdirs() }
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(25, TimeUnit.SECONDS).build()
        try {
            val api = BangumiApi({ cookie }, client)
            val library = BiliLibraryApi(api)
            BrowserDownloadTransport(BrowserDownloadTransportConfig(3, 6, 16,
                DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true)).use { transport ->
                for (target in listOf("BV1SgaY64EG5", "BV1yaaN6BEkn", "BV1P3eE67EE5", "ep321808", "ep1809188", "ep3992697")) {
                    delay(500)
                    val detail = library.detail(target)
                    val part = detail.parts[detail.selectedPart]
                    val streams = library.streams(part)
                    assertTrue(streams.video.isNotEmpty()); assertTrue(streams.audio.isNotEmpty())
                    // 每种域族最多一条视频，加一条音轨；不下载完整番剧或遍历全季。
                    val samples = streams.video.distinctBy {
                        val host = java.net.URI(it.url).host
                        when { host.endsWith(".edge.mountaintoys.cn") -> "edge"; host.endsWith(".mcdn.bilivideo.cn") -> "mcdn"; else -> "standard" }
                    } + streams.audio.take(1)
                    for ((index, stream) in samples.withIndex()) {
                        delay(500)
                        val file = File(output, "probe-$index.bin")
                        try {
                            transport.downloadRangeWithRetry(stream.url, mapOf("User-Agent" to BANGUMI_UA, "Referer" to part.referer), 0, 1023, file, false)
                            assertEquals(1024L, file.length())
                        } finally { file.delete() }
                    }
                    if (part.epId > 0) {
                        val playback = api.playback(BangumiEpisode(part.epId, part.cid, "fixture", "", ""))
                        assertTrue(playback.video.isNotBlank()); assertTrue(playback.audio.isNotBlank())
                    }
                    println("six_target=$target video=${streams.video.size} audio=${streams.audio.size} range_samples=${samples.size} result=PASS")
                }
            }
        } finally { client.dispatcher.executorService.shutdownNow(); client.connectionPool.evictAll() }
    }

    @Test fun authorizedAccountAndMediaUseProductionApiAndDownloadTransport() = runBlocking {
        val input = System.getenv("KIYORI_BILI_LIVE_CONFIG")
        assumeTrue("No explicit authorized live configuration", input != null)
        val config = JSONObject(File(requireNotNull(input)).readText())
        assumeTrue("Full download not requested", !config.optBoolean("probe_only"))
        val output = File(config.getString("output_directory")).apply { mkdirs() }
        val cookie = File(config.getString("cookie_file")).readText().trim()
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.url.host != "api.bilibili.com") check(request.header("Cookie") == null)
                chain.proceed(request)
            }.build()
        try {
            val api = BangumiApi({ cookie }, client)
            val library = BiliLibraryApi(api)
            val nav = api.get("/x/web-interface/nav").getJSONObject("data")
            assertTrue(nav.getBoolean("isLogin"))
            val uid = nav.getLong("mid")
            if (config.optBoolean("include_account_lists", true)) library.profile(uid)
            for (shelf in if (config.optBoolean("include_account_lists", true)) BiliShelf.entries else emptyList()) {
                delay(400)
                val page = library.page(shelf, uid, BiliCursor())
                println("live shelf=${shelf.name} count=${page.items.size} has_next=${page.next != null}")
                if (shelf == BiliShelf.FOLDERS && page.items.isNotEmpty()) {
                    delay(400)
                    val contents = library.page(shelf, uid, BiliCursor(), page.items.first().folderId)
                    println("live folder_items=${contents.items.size}")
                }
            }
            delay(400)
            val detail = library.detail(config.getString("target"))
            val part = detail.parts[detail.selectedPart]
            val streams = library.streams(part, config.optInt("quality", 127))
            assertTrue(streams.video.isNotEmpty()); assertTrue(streams.audio.isNotEmpty())
            println("live video_streams=${streams.video.size} audio_streams=${streams.audio.size} quality=${streams.quality}")
            val headers = mapOf("User-Agent" to BANGUMI_UA, "Referer" to part.referer)
            BrowserDownloadTransport(BrowserDownloadTransportConfig(3, 6, 16,
                DEFAULT_BROWSER_DOWNLOAD_CHUNK_SIZE_KB, true)).use { transport ->
                for ((index, stream) in (streams.video + streams.audio).withIndex()) {
                    val file = File(output, "range-$index.bin")
                    transport.downloadRangeWithRetry(stream.url, headers, 0, 1023, file, false)
                    assertEquals(1024L, file.length())
                    file.delete()
                }
                val video = streams.video.filter { it.id == 16 }.first { it.codecFamily == "avc1" }
                val audio = streams.audio.first { it.id == 30280 }
                val videoFile = File(output, "video.mp4")
                val audioFile = File(output, "audio.m4a")
                // 完整文件下载仍有上限，防止错误样本造成无界传输。
                for ((stream, file) in listOf(video to videoFile, audio to audioFile)) {
                    val probe = transport.probe(stream.url, headers, useRangeRequest = true)
                    assertTrue(probe.contentLength in 1..40_000_000)
                    transport.downloadResourceWithRetry(stream.url, headers, file)
                    assertEquals(probe.contentLength, file.length())
                }
                val merged = File(output, "merged.mp4")
                val process = ProcessBuilder(listOf(config.getString("ffmpeg"), "-loglevel", "error") +
                    browserDashMuxArguments(videoFile.absolutePath, audioFile.absolutePath, merged.absolutePath))
                    .redirectErrorStream(true).redirectOutput(File(output, "mux.log")).start()
                assertTrue(process.waitFor(60, TimeUnit.SECONDS)); assertEquals(0, process.exitValue())
                assertTrue(merged.length() > videoFile.length())
                println("live range_samples=${streams.video.size + streams.audio.size} video_bytes=${videoFile.length()} audio_bytes=${audioFile.length()} merged_bytes=${merged.length()}")
            }
            delay(400)
            val subtitles = library.subtitles(part)
            for (subtitle in subtitles.take(1)) {
                val body = api.subtitleBody(subtitle.url)
                for (format in BiliSubtitleFormat.entries) {
                    val result = biliSubtitleText(body, format)
                    assertTrue(result.isNotBlank())
                    File(output, "subtitle.${format.name.lowercase()}").writeText(result)
                }
                println("live subtitle_cues=${body.optJSONArray("body")?.length() ?: 0} formats=3")
            }
            if (config.optBoolean("include_danmaku")) {
                val xml = library.danmaku(part)
                assertTrue(xml.contains("<i>"))
                File(output, "danmaku.xml").writeText(xml)
                println("live danmaku_bytes=${xml.toByteArray().size}")
            }
        } finally {
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
    }
}
