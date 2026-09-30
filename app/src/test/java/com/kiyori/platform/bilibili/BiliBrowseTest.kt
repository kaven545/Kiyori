package com.kiyori.platform.bilibili

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BiliBrowseTest {
    @Test fun mixedFeedOnlyMapsSupportedVideosAndKeepsRealMetadata() {
        val page = parseBiliFeed(JSONObject("""{"item":[
            {"goto":"av","bvid":"BV1SgaY64EG5","title":"视频","owner":{"name":"作者"},"duration":61,"stat":{"view":12}},
            {"goto":"av","bvid":"BV1SgaY64EG5"},{"goto":"live","id":42},{"goto":"ad","bvid":"BV1yaaN6BEkn"},
            {"goto":"av","bvid":"BV1yaaN6BEkn","ad_info":{}},{"goto":"av"}]}"""), BiliFeed.RECOMMEND)
        assertEquals(1, page.items.size)
        assertEquals("作者", page.items.single().description)
        assertEquals("1:01", page.items.single().duration)
        assertEquals(12L, page.items.single().playCount)
        assertTrue(page.hasMore)
    }
    @Test fun popularEndAndMalformedResponseAreDistinctFromEmptyResults() {
        assertFalse(parseBiliFeed(JSONObject("""{"list":[{"aid":42}],"no_more":true}"""), BiliFeed.POPULAR).hasMore)
        assertFalse(parseBiliFeed(JSONObject("""{"item":[]}"""), BiliFeed.RECOMMEND).hasMore)
        assertThrows(BangumiException::class.java) { parseBiliFeed(JSONObject(), BiliFeed.POPULAR) }
    }
    @Test fun cinemaConditionsAndSearchKeepServerCategoriesAndScores() {
        val conditions = parseBiliConditions(JSONObject("""{"order":[{"field":"2","name":"播放"}],"filter":[
            {"field":"release_date","name":"年份","values":[{"keyword":"-1","name":"全部"},{"keyword":"2026","name":"2026"}]},
            {"field":"empty","values":[]}]}"""))
        assertEquals(listOf("order", "release_date"), conditions.map { it.field })
        val result = parseBiliCinemaSearch(JSONObject("""{"numPages":2,"result":[{"type":"media_ft","season_id":42,
            "title":"<em>电影</em>","media_score":{"score":9.3}},{"type":"video","season_id":99}]}"""), 1)
        assertEquals("电影", result.items.single().title)
        assertEquals("9.3", result.items.single().score)
        assertTrue(result.hasMore)
    }
    private fun controller(scope: CoroutineScope, limit: Int = 600) = BiliBrowseController<String>(scope, { it }, limit)
    @Test fun inactiveTabDefersRequestAndReactivationDoesNotRefreshLoadedPage() = runTest {
        val calls = mutableListOf<Int>()
        val c = controller(backgroundScope)
        c.reset { calls += it; BiliBrowsePage(listOf("$it"), true) }
        runCurrent(); assertTrue(calls.isEmpty())
        c.activate(true); runCurrent(); c.activate(false); c.activate(true); runCurrent()
        assertEquals(listOf(1), calls)
    }
    @Test fun cancelledReadResumesSamePageAndRejectsUncancellableOldAccount() = runTest {
        val old = CompletableDeferred<BiliBrowsePage<String>>()
        val c = controller(backgroundScope)
        c.activate(true); c.reset { withContext(NonCancellable) { old.await() } }; runCurrent()
        c.activate(false); c.reset { BiliBrowsePage(listOf("new"), false) }; c.activate(true); runCurrent()
        old.complete(BiliBrowsePage(listOf("old"), false)); runCurrent()
        assertEquals(listOf("new"), c.state.value.items)
        assertFalse(c.state.value.loading)
    }
    @Test fun refreshFailureAndCancellationBothRetryFirstPage() = runTest {
        val calls = mutableListOf<Int>(); var fail = false; var wait = false
        val c = controller(backgroundScope)
        c.activate(true); c.reset { page ->
            calls += page
            if (wait) delay(1000)
            if (fail) throw BangumiException("fixture")
            BiliBrowsePage(listOf("$page"), true)
        }
        runCurrent(); c.load(); runCurrent()
        fail = true; c.refresh(); runCurrent()
        assertEquals(listOf("1", "2"), c.state.value.items)
        fail = false; wait = true; c.load(); runCurrent(); c.activate(false)
        wait = false; c.activate(true); runCurrent()
        assertEquals(listOf(1, 2, 1, 1, 1), calls)
        assertEquals(listOf("1"), c.state.value.items)
    }
    @Test fun duplicateAndFilteredBatchesPauseAutomaticLoadingButAllowExplicitNextBatch() = runTest {
        val calls = mutableListOf<Int>()
        val c = controller(backgroundScope)
        c.activate(true); c.reset { page -> calls += page; BiliBrowsePage(listOf(if (page < 3) "one" else "two"), true) }
        runCurrent(); c.load(); runCurrent()
        assertTrue(c.state.value.autoPaused)
        c.load(automatic = true); runCurrent(); assertEquals(listOf(1, 2), calls)
        c.load(); runCurrent(); assertEquals(listOf("one", "two"), c.state.value.items)
        assertFalse(c.state.value.autoPaused)
    }
    @Test fun boundedSessionStopsWithoutRemovingPreviouslyViewedItemsAndCanRefresh() = runTest {
        val c = controller(backgroundScope, 3)
        c.activate(true); c.reset { page -> BiliBrowsePage(listOf("${page}a", "${page}b"), true) }
        runCurrent(); c.load(); runCurrent()
        assertEquals(listOf("1a", "1b", "2a"), c.state.value.items)
        assertTrue(c.state.value.limitReached)
        c.load(); runCurrent(); assertEquals(2, c.state.value.page)
        c.refresh(); runCurrent(); assertFalse(c.state.value.limitReached)
    }
    @Test fun browseApiUsesSharedSigningAndCategoryCannotBeOverriddenByFilters() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request(); requests += request
            val body = when (request.url.encodedPath) {
                "/x/web-interface/nav" -> """{"code":0,"data":{"wbi_img":{"img_url":"https://i/7cd084941338484aae1ad9425b84077c.png","sub_url":"https://i/4932caff0ff746eab6f01bf08b70ac45.png"}}}"""
                "/x/frontend/finger/spi" -> """{"code":0,"data":{"b_3":"fixture"}}"""
                "/x/web-interface/wbi/index/top/feed/rcmd" -> """{"code":0,"data":{"item":[]}}"""
                else -> """{"code":0,"data":{"list":[],"has_next":0}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture").body(body.toResponseBody()).build()
        }.build()
        val api = BiliBrowseApi(BangumiApi({ "fixture-account" }, client))
        api.feed(BiliFeed.RECOMMEND, 2)
        val feed = requests.last()
        assertNotNull(feed.url.queryParameter("w_rid")); assertEquals("2", feed.url.queryParameter("fresh_idx"))
        api.cinema(BiliCinema.DOCUMENTARY, 3, mapOf("season_type" to "1", "page" to "99", "producer_id" to "4"))
        assertEquals("3", requests.last().url.queryParameter("season_type"))
        assertEquals("3", requests.last().url.queryParameter("page"))
        assertEquals("4", requests.last().url.queryParameter("producer_id"))
        assertTrue(requests.all { it.url.host == "api.bilibili.com" && it.header("Cookie")!!.contains("fixture-account") })
    }

    @Test fun legacyPagersPauseOnHiddenTabAndResumeSameRefreshWithoutStalePublication() = runTest {
        val calls = mutableListOf<Int>(); var waiting = false
        val bangumi = BangumiPager(backgroundScope)
        bangumi.activate(false)
        bangumi.reset { page -> calls += page; if (waiting) delay(1000); BangumiPage(listOf(BangumiCard(page.toLong(), "", "")), true) }
        runCurrent(); assertTrue(calls.isEmpty())
        bangumi.activate(true); runCurrent(); bangumi.loadMore(); runCurrent()
        waiting = true; bangumi.refresh(); runCurrent(); bangumi.activate(false)
        waiting = false; bangumi.activate(true); runCurrent()
        assertEquals(listOf(1, 2, 1, 1), calls)
        assertEquals(1, bangumi.state.value.page)
        val personalCalls = mutableListOf<Int>()
        val personal = BiliLibraryController(backgroundScope) { _, _, cursor, _ ->
            personalCalls += cursor.page; if (waiting) delay(1000)
            BiliPage(listOf(BiliItem("${cursor.page}", "", "", "")), cursor.copy(page = cursor.page + 1))
        }
        personal.activate(false); personal.account(1); personal.open(BiliShelf.HISTORY); runCurrent()
        assertTrue(personalCalls.isEmpty())
        personal.activate(true); runCurrent(); personal.load(); runCurrent()
        waiting = true; personal.refresh(); runCurrent(); personal.activate(false)
        waiting = false; personal.activate(true); runCurrent()
        assertEquals(listOf(1, 2, 1, 1), personalCalls)
        assertEquals(listOf("1"), personal.state.value.items.map { it.key })
    }
}
