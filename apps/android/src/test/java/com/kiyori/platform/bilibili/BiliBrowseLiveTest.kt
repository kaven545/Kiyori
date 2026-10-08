package com.kiyori.platform.bilibili

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 显式私有文件才启用；仅 GET 元数据/播放解析，无账号写操作、CDN 下载或响应正文落盘。 */
class BiliBrowseLiveTest {
    @Test fun authorizedFiveTabsUseProductionApi() = runBlocking {
        val path = System.getenv("KIYORI_BILI_BROWSE_COOKIE_FILE")
        assumeTrue("No explicit authorized browse credential", path != null)
        val cookie = File(requireNotNull(path)).readText().trim()
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(25, TimeUnit.SECONDS).build()
        try {
            val api = BangumiApi({ cookie }, client)
            val browse = BiliBrowseApi(api)
            val library = BiliLibraryApi(api)
            val nav = api.get("/x/web-interface/nav").getJSONObject("data")
            assertTrue(nav.getBoolean("isLogin"))
            println("browse_live account_valid=true")
            var video = ""
            for (feed in BiliFeed.entries) for (page in 1..2) {
                delay(600)
                val result = browse.feed(feed, page)
                assertTrue(result.items.isNotEmpty())
                if (video.isBlank()) video = result.items.first().target
                println("browse_live feed=${feed.name} page=$page count=${result.items.size} more=${result.hasMore}")
            }
            for (category in BiliCinema.entries) {
                delay(600)
                val conditions = browse.conditions(category)
                assertTrue(conditions.isNotEmpty())
                delay(600)
                val page = browse.cinema(category, 1, conditions.associate { it.field to it.values.first().first })
                assertTrue(page.items.isNotEmpty())
                println("browse_live cinema=${category.name} filters=${conditions.size} count=${page.items.size}")
                if (category == BiliCinema.MOVIE) {
                    delay(600)
                    val detail = library.detail("ss${page.items.first().id}")
                    assertTrue(detail.parts.isNotEmpty())
                    println("browse_live cinema_detail parts=${detail.parts.size} seasons=${detail.seasons.size}")
                    delay(600)
                    val search = browse.searchCinema(page.items.first().title, 1)
                    assertTrue(search.items.isNotEmpty())
                    println("browse_live cinema_search count=${search.items.size}")
                }
            }
            delay(600)
            val bangumi = api.recommend(1)
            assertTrue(bangumi.items.isNotEmpty())
            println("browse_live bangumi count=${bangumi.items.size}")
            for (shelf in BiliShelf.entries) {
                delay(600)
                val page = library.page(shelf, nav.getLong("mid"), BiliCursor())
                println("browse_live mine=${shelf.name} count=${page.items.size}")
            }
            delay(600)
            val detail = library.detail(video)
            assertTrue(detail.parts.isNotEmpty())
            delay(600)
            val streams = library.streams(detail.parts[detail.selectedPart])
            assertTrue(streams.video.isNotEmpty())
            println("browse_live ugc_detail parts=${detail.parts.size} video_streams=${streams.video.size} audio_streams=${streams.audio.size}")
        } finally {
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
    }
}
