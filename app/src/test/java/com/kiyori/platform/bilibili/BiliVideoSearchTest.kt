package com.kiyori.platform.bilibili

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BiliVideoSearchTest {
    @Test fun searchParsesHighlightStatisticsDurationAndPageCount() {
        val page = parseBiliVideoSearch(JSONObject("""{"numPages":3,"result":[
            {"type":"video","bvid":"BV1SgaY64EG5","title":"<em class=\"keyword\">数学</em> &amp; AI","pic":"//i0.hdslb.com/a.jpg","author":"UP","play":24000,"video_review":68,"duration":"116:49"},
            {"type":"live_room","title":"直播"},{"title":"无标识"}]}"""), 2)
        val item = page.items.single()
        assertEquals("数学 & AI", item.title)
        assertEquals("https://i0.hdslb.com/a.jpg", item.cover)
        assertEquals("UP", item.description)
        assertEquals(24000L, item.playCount)
        assertEquals(68L, item.danmakuCount)
        assertEquals("1:56:49", item.duration)
        assertEquals(3, page.next?.page)
    }
    @Test fun lastEmptyAndDuplicatePagesDoNotCreateFalseResults() {
        val data = JSONObject("""{"numPages":1,"result":[{"bvid":"BV1SgaY64EG5"},{"bvid":"BV1SgaY64EG5"}]}""")
        assertEquals(1, parseBiliVideoSearch(data, 1).items.size)
        assertNull(parseBiliVideoSearch(data, 1).next)
        assertNull(parseBiliVideoSearch(JSONObject("""{"numPages":9,"result":[]}"""), 1).next)
    }
    @Test fun listMetadataHandlesApiVariantsAndMissingValues() {
        val item = biliArchive(JSONObject("""{"aid":42,"title":"视频","owner":{"name":"作者"},"duration":7009,"stat":{"view":0,"danmaku":68}}"""))
        assertEquals("av42", item.target)
        assertEquals("1:56:49", item.duration)
        assertEquals(0L, item.playCount)
        assertEquals(68L, item.danmakuCount)
        val absent = biliArchive(JSONObject("""{"aid":43,"length":"7:18"}"""))
        assertNull(absent.playCount)
        assertNull(absent.danmakuCount)
        assertEquals("7:18", absent.duration)
        assertEquals("41:00", biliDuration(JSONObject("""{"duration":"41:0"}""")))
        assertEquals("", biliDuration(JSONObject("""{"duration":"41:80"}""")))
    }
    @Test fun changingQueryRejectsUncancellableOldResults() = runTest {
        val old = CompletableDeferred<BiliPage>()
        val controller = BiliVideoSearchController(backgroundScope) { query, _ ->
            if (query == "old") withContext(NonCancellable) { old.await() }
            else BiliPage(listOf(BiliItem(query, query, "", "")))
        }
        controller.search("old"); runCurrent()
        controller.search("new"); runCurrent()
        old.complete(BiliPage(listOf(BiliItem("old", "old", "", "")))); runCurrent()
        assertEquals(listOf("new"), controller.state.value.items.map { it.key })
    }
    @Test fun failedNextPageRetriesSameCursorAndRetainsResults() = runTest {
        var fail = true
        val calls = mutableListOf<Int>()
        val controller = BiliVideoSearchController(backgroundScope) { _, page ->
            calls += page
            if (page == 2 && fail) throw BangumiException("测试失败")
            BiliPage(listOf(BiliItem("$page", "视频", "", "")), if (page == 1) BiliCursor(2) else null)
        }
        controller.search("test"); runCurrent()
        controller.load(); runCurrent()
        assertEquals(listOf("1"), controller.state.value.items.map { it.key })
        assertNotNull(controller.state.value.error)
        fail = false; controller.load(); runCurrent()
        assertEquals(listOf(1, 2, 2), calls)
        assertEquals(listOf("1", "2"), controller.state.value.items.map { it.key })
        assertNull(controller.state.value.error)
        controller.load(); runCurrent()
        assertEquals(3, calls.size)
    }
    @Test fun cancelStopsPublicationAndLoadingCanResume() = runTest {
        var delayed = true
        val controller = BiliVideoSearchController(backgroundScope) { _, _ ->
            if (delayed) delay(1000)
            BiliPage(listOf(BiliItem("1", "视频", "", "")))
        }
        controller.search("test"); runCurrent(); controller.cancel()
        advanceTimeBy(1001); runCurrent()
        assertTrue(controller.state.value.items.isEmpty())
        assertFalse(controller.state.value.loading)
        delayed = false; controller.load(); runCurrent()
        assertEquals(1, controller.state.value.items.size)
    }
}
