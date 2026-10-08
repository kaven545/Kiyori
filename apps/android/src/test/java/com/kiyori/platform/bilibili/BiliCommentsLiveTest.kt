package com.kiyori.platform.bilibili

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 显式启用的有界协议回归；可从仓库外文件读取授权凭据，仅记录数量。 */
class BiliCommentsLiveTest {
    @Test fun publicVideoAndEpisodeCommentsAdvanceThroughProductionClient() = runBlocking {
        assumeTrue(System.getenv("KIYORI_BILI_COMMENT_LIVE") == "1")
        val cookie = System.getenv("KIYORI_BILI_COMMENT_COOKIE_FILE")?.let { File(it).readText().trim() }.orEmpty()
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(25, TimeUnit.SECONDS)
            .build()
        try {
            val api = BiliLibraryApi(BangumiApi({ cookie }, client))
            val episode = api.detail("ep321808")
            assertTrue(episode.seasonId > 0)
            assertTrue(episode.parts.isNotEmpty())
            for (aid in listOf(170001L, episode.parts[episode.selectedPart].aid)) {
                for (order in BiliCommentOrder.entries) {
                    var cursor = BiliCommentCursor()
                    val seen = mutableSetOf<Long>()
                    repeat(3) { page ->
                        delay(800)
                        val result = api.comments(aid, order, 0, cursor)
                        assertNull(result.paginationError)
                        assertTrue(result.items.isNotEmpty())
                        val next = requireNotNull(result.next) { "Unexpected end: order=$order page=${page + 1} count=${result.items.size} total=${result.total}" }
                        val added = result.items.count { seen.add(it.id) }
                        assertTrue("No new comments: order=$order page=${page + 1}", added > 0)
                        println("comments_live mode=${order.name} page=${page + 1} count=${result.items.size} new=$added sameOffset=${cursor.offset == next.offset}")
                        cursor = next
                    }
                }
            }
        } finally {
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
    }
}
