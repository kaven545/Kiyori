package com.kiyori.platform.bilibili

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BangumiTest {
    @Test fun scoreUsesEachOfficialResponseShapeWithoutInventingRatings() {
        listOf("""{"score":"9.7"}""", """{"media_score":{"score":9.7}}""",
            """{"media_score":9.7}""", """{"rating":{"score":9.7}}""").forEach {
            assertEquals("9.7", parseBangumiCard(JSONObject(it)).score)
        }
        listOf("{}", """{"score":"暂无评分"}""", """{"score":0}""", """{"score":11}""",
            """{"score":"NaN"}""").forEach { assertEquals("", parseBangumiCard(JSONObject(it)).score) }
        val season = parseBangumiSeason(JSONObject("""{"season_id":1,"rating":{"score":9.0},"seasons":[
            {"season_id":1,"title":"完整标题"},{"season_id":2,"season_title":"第二季"},{"season_id":2,"season_title":"重复"}]}"""))
        assertEquals("9.0", season.card.score)
        assertEquals(listOf("完整标题", "第二季"), season.seasons.map { it.title })
    }

    @Test fun officialEdgeMediaAndDashUrlShapesRemainStrict() {
        val url = "https://fixture.edge.mountaintoys.cn:4483/upgcxcode/1/2/video.m4s?fixture=1"
        assertEquals(url, validateBangumiMediaUrl(url))
        listOf("baseUrls", "base_urls").forEach { field ->
            assertEquals(url, biliDashMediaUrl(JSONObject().put(field, org.json.JSONArray().put(url))))
            assertEquals(url, biliDashMediaUrl(JSONObject().put(field, org.json.JSONArray().put(JSONObject().put("base_url", url)))))
        }
        listOf(
            url.replace("https:", "http:"), url.replace(":4483", ":8080"),
            url.replace("/upgcxcode/", "/admin/"), url.replace("/upgcxcode/", "/upgcxcode/../"),
            url.replace(".edge.mountaintoys.cn", ".edge.mountaintoys.cn.evil.test"),
            url.replace("fixture.edge.mountaintoys.cn", "mountaintoys.cn"), "$url#fragment",
            url.replace("fixture.edge", "user:password@fixture.edge"),
        ).forEach { assertThrows(BangumiException::class.java) { validateBangumiMediaUrl(it) } }
        val stream = JSONObject().put("baseUrl", "https://evil.test/media").put("baseUrls", org.json.JSONArray().put(url))
        assertThrows(BangumiException::class.java) { biliDashMediaUrl(stream) }
    }

    @Test fun wbiKnownVectorAndCharacterFiltering() {
        val key = bangumiMixinKey("https://i/7cd084941338484aae1ad9425b84077c.png", "https://i/4932caff0ff746eab6f01bf08b70ac45.png")
        assertEquals("ea1db124af3c7062474693fa704f4ff8", key)
        val result = bangumiWbiParameters(mapOf("foo" to "114", "bar" to "514", "baz" to "1919810"), key, 1702204169)
        // 固定输入的 UTF-8 query 经独立 Python hashlib 核算。
        assertEquals("6149fdadf571698ca7e6a567265cd0ee", result["w_rid"])
        assertEquals("空 格", bangumiWbiParameters(mapOf("keyword" to "空 格!'()*"), key, 1)["keyword"])
    }
    @Test fun parsesStringIdentifiersHtmlAndBothEpisodeIdentifiers() {
        val card = parseBangumiCard(JSONObject("""{"season_id":"42","title":"<em class=\"keyword\">测试</em>","cover":"//i0.hdslb.com/a.jpg"}"""))
        assertEquals(42L, card.id); assertEquals("测试", card.title); assertTrue(card.cover.startsWith("https://"))
        val season = parseBangumiSeason(JSONObject("""{"season_id":42,"episodes":[{"id":9,"cid":"8","aid":"99","title":"1"}],"section":[{"episodes":[{"ep_id":10,"cid":7}]}]}"""))
        assertEquals(listOf(9L, 10L), season.episodes.map { it.id })
        assertEquals(listOf(99L, 0L), season.episodes.map { it.aid })
        assertEquals(listOf(8L, 7L), season.episodes.map { it.cid })
    }
    @Test fun playbackUsesActualQualityAndRejectsMissingAudioAndUntrustedHosts() {
        val data = JSONObject("""{"quality":64,"dash":{"video":[{"id":80,"baseUrl":"https://a.bilivideo.com/high"},{"id":64,"codecid":7,"base_url":"https://a.bilivideo.com/low"}],"audio":[{"id":30280,"baseUrl":"https://a.bilivideo.com/audio"}]}}""")
        assertTrue(parseBangumiPlayback(data).video.endsWith("/low"))
        assertFalse(parseBangumiPlayback(data).preview)
        data.put("is_preview", 1)
        assertTrue(parseBangumiPlayback(data).preview)
        data.getJSONObject("dash").remove("audio")
        assertThrows(BangumiException::class.java) { parseBangumiPlayback(data) }
        listOf("http://127.0.0.1/", "https://evilbilivideo.com/a", "https://a.bilivideo.com.evil.test/a", "file:///etc/passwd", "https://u:p@a.bilivideo.com/a").forEach {
            assertThrows(BangumiException::class.java) { validateBangumiMediaUrl(it) }
        }
        assertThrows(BangumiException::class.java) { parseBangumiPlayback(JSONObject("""{"v_voucher":"fixture"}""")) }
    }
    @Test fun lateOldSearchCannotReplaceNewResultsEvenWhenCancellationIsIgnored() = runTest {
        val old = CompletableDeferred<BangumiPage>()
        val pager = BangumiPager(backgroundScope)
        pager.reset { withContext(NonCancellable) { old.await() } }
        runCurrent()
        pager.reset { BangumiPage(listOf(BangumiCard(2, "新", "")), false) }
        runCurrent()
        old.complete(BangumiPage(listOf(BangumiCard(1, "旧", "")), false)); runCurrent()
        assertEquals(listOf(2L), pager.state.value.items.map { it.id })
    }
    @Test fun failedPaginationKeepsItemsAndRetriesSamePageWithoutDuplicates() = runTest {
        val calls = mutableListOf<Int>(); var fail = true
        val pager = BangumiPager(backgroundScope)
        pager.reset { page ->
            calls += page
            if (page == 2 && fail) throw BangumiException("测试错误")
            BangumiPage(listOf(BangumiCard(1, "一", ""), BangumiCard(page.toLong(), "标题", "")), page < 2)
        }
        runCurrent(); pager.loadMore(); runCurrent()
        assertEquals(1, pager.state.value.page); assertEquals(1, pager.state.value.items.size)
        fail = false; pager.retry(); runCurrent()
        assertEquals(listOf(1, 2, 2), calls); assertEquals(2, pager.state.value.items.size)
        assertFalse(pager.state.value.hasNext)
    }
    @Test fun refreshingFailureKeepsOldList() = runTest {
        val pager = BangumiPager(backgroundScope); var failed = false
        pager.reset { if (failed) throw BangumiException("失败") else BangumiPage(listOf(BangumiCard(1, "旧列表", "")), false) }
        runCurrent(); failed = true; pager.refresh(); runCurrent()
        assertEquals("旧列表", pager.state.value.items.single().title); assertEquals("失败", pager.state.value.error)
        failed = false; pager.retry(); runCurrent()
        assertEquals(1, pager.state.value.page); assertNull(pager.state.value.error)
    }
    @Test fun shortReferenceAndOverflow() {
        assertEquals(BangumiReference(42, false), parseBangumiReference("ss42"))
        assertEquals(BangumiReference(8, true), parseBangumiReference("https://www.bilibili.com/bangumi/play/ep8?from=share"))
        assertNull(parseBangumiReference("ep99999999999999999999999999999999"))
        assertNull(parseBangumiReference("BV1xx411c7mD"))
    }
    @Test fun shortLinkRedirectNeverCarriesAccountCookie() = runBlocking {
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            assertEquals("b23.tv", chain.request().url.host)
            assertNull(chain.request().header("Cookie"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(302).message("fixture")
                .header("Location", "https://www.bilibili.com/bangumi/play/ep42").body("".toResponseBody()).build()
        }.build()
        assertEquals(BangumiReference(42, true), BangumiApi({ "private-fixture" }, client).resolveLink("https://b23.tv/ep123"))
        assertEquals(
            "https://www.bilibili.com/bangumi/play/ep42",
            BangumiApi({ "private-fixture" }, client).expandLink(
                "【胡桃单曲《嗷》最终版【原神旅途正长 × bilibilionly】-哔哩哔哩】 https://b23.tv/9XOKw92。"
            ),
        )
    }
    private fun api(response: (Request) -> String): BangumiApi = BangumiApi({ "fixture-account" }, OkHttpClient.Builder()
        .addInterceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
            .body(response(chain.request()).toResponseBody()).build() }.build())
    @Test fun searchSignsOfficialRequestAndUsesProductCredential() = runBlocking {
        val requests = mutableListOf<Request>()
        val result = api { req ->
            requests += req
            assertEquals("api.bilibili.com", req.url.host)
            assertTrue(req.header("Cookie")!!.contains("fixture-account"))
            when (req.url.encodedPath) {
                "/x/web-interface/nav" -> """{"code":-101,"data":{"wbi_img":{"img_url":"https://i/7cd084941338484aae1ad9425b84077c.png","sub_url":"https://i/4932caff0ff746eab6f01bf08b70ac45.png"}}}"""
                "/x/frontend/finger/spi" -> """{"code":0,"data":{"b_3":"test-buvid"}}"""
                else -> {
                    assertEquals("media_bangumi", req.url.queryParameter("search_type"))
                    assertEquals("测试 空格", req.url.queryParameter("keyword"))
                    assertNotNull(req.url.queryParameter("w_rid"))
                    """{"code":0,"data":{"numResults":21,"result":[{"season_id":1,"title":"番剧"}]}}"""
                }
            }
        }.search("测试 空格", 1)
        assertEquals(3, requests.size); assertTrue(result.hasNext); assertEquals(1, result.items.size)
    }
    @Test fun failuresDoNotExposeRawServerBodies() = runBlocking {
        listOf("private_fixture", """{"code":-403,"message":"private_fixture"}""").forEach { body ->
            try { api { body }.recommend(1); fail() } catch (error: BangumiException) { assertFalse(error.message!!.contains("private_fixture")) }
        }
    }
}
