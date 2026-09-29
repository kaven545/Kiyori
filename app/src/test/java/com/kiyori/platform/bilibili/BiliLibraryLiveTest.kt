package com.kiyori.platform.bilibili

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** 只在显式提供私有输入时联网；报告只记录数量和状态，不持久化身份、Cookie 或签名 URL。 */
class BiliLibraryLiveTest {
    @Test fun authorizedAccountAndMediaUseProductionApiAndDownloadTransport() = runBlocking {
        val input = System.getenv("KIYORI_BILI_LIVE_CONFIG")
        assumeTrue("No explicit authorized live configuration", input != null)
        val config = JSONObject(File(requireNotNull(input)).readText())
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
            library.profile(uid)
            for (shelf in BiliShelf.entries) {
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
            val streams = library.streams(part)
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
