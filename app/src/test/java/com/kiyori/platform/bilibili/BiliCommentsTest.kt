package com.kiyori.platform.bilibili

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BiliCommentsTest {
    private fun comment(id: Long) = BiliComment(id, 1, "作者", "", "正文", 0, 0, 0)

    @Test fun parsesPinnedReplyPreviewAndOpaqueCursorWithoutDuplicatingRoot() {
        val data = JSONObject("""{
          "cursor":{"all_count":230,"is_end":false,"pagination_reply":{"next_offset":"{\"type\":3,\"data\":\"abc\"}"}},
          "top_replies":[{"rpid":10,"member":{"mid":"123","uname":"作者","avatar":"//i0.hdslb.com/a.png"},
            "content":{"message":"置顶全文","pictures":[{"img_src":"https://i0.hdslb.com/image.jpg"}]},"rcount":5,
            "replies":[{"rpid":11,"content":{"message":"回复"},"member":{"uname":"读者"}}]}],
          "replies":[{"rpid":10,"content":{"message":"重复"}},{"rpid_str":"12","content":{"message":"正文"},"like":7,"ctime":1780000000}]
        }""")
        val result = parseBiliComments(data, BiliCommentCursor(), false)
        assertEquals(listOf(10L, 12L), result.items.map { it.id })
        assertTrue(result.items.first().pinned)
        assertEquals(11L, result.items.first().replies.single().id)
        assertEquals(230, result.total)
        assertEquals("{\"type\":3,\"data\":\"abc\"}", result.next?.offset)
        assertEquals(7L, result.items.last().likes)
    }

    @Test fun missingCursorRequiresRefreshButRepeatedSessionCursorRemainsUsable() {
        val data = JSONObject("""{"cursor":{"is_end":false},"replies":[{"rpid":1}]}""")
        val missing = parseBiliComments(data, BiliCommentCursor(), false)
        assertEquals(1L, missing.items.single().id)
        assertNull(missing.next); assertNotNull(missing.paginationError)
        data.getJSONObject("cursor").put("pagination_reply", JSONObject().put("next_offset", "same"))
        val repeated = parseBiliComments(data, BiliCommentCursor("same"), false)
        assertEquals(1L, repeated.items.single().id)
        assertEquals("same", repeated.next?.offset); assertNull(repeated.paginationError)
    }

    @Test fun emptyAndFinalPageStopPaginationAndKeepNotice() {
        val empty = parseBiliComments(JSONObject("""{"cursor":{"all_count":0,"is_end":true},"notice":{"content":"评论区提示"},"replies":null}"""), BiliCommentCursor(), false)
        assertNull(empty.next); assertEquals(0, empty.total); assertEquals("评论区提示", empty.notice)
        val last = parseBiliComments(JSONObject("""{"cursor":{"is_end":true},"replies":[{"rpid":1}]}"""), BiliCommentCursor(), false)
        assertNull(last.next); assertEquals(1, last.items.size)
    }

    @Test fun childReplyPaginationUsesReportedSizeAndCount() {
        val data = JSONObject("""{"page":{"size":20,"count":21},"replies":[{"rpid":1}]}""")
        assertEquals(2, parseBiliComments(data, BiliCommentCursor(), true).next?.page)
        assertNull(parseBiliComments(data, BiliCommentCursor(page = 2), true).next)
    }

    @Test fun onlyPlatformCdnImagesAreAccepted() {
        assertEquals("https://i0.hdslb.com/a.jpg", biliCommentImage("//i0.hdslb.com/a.jpg"))
        assertEquals("https://i0.hdslb.com/a.jpg", biliCommentImage("http://i0.hdslb.com/a.jpg"))
        for (url in listOf("http://127.0.0.1/a", "https://i0.hdslb.com.evil.test/a", "https://user@i0.hdslb.com/a", "https://i0.hdslb.com:8080/a", "file:///a"))
            assertEquals("", biliCommentImage(url))
    }

    @Test fun sortOrVideoSwitchRejectsLateResponse() = runTest {
        val old = CompletableDeferred<BiliCommentPage>()
        val controller = BiliCommentsController(backgroundScope) { aid, _, _, _ ->
            if (aid == 1L) withContext(NonCancellable) { old.await() } else BiliCommentPage(listOf(comment(2)))
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        controller.open(2, BiliCommentOrder.NEW); runCurrent()
        old.complete(BiliCommentPage(listOf(comment(1)))); runCurrent()
        assertEquals(listOf(2L), controller.state.value.items.map { it.id })
    }

    @Test fun pageFailurePreservesResultsAndRetriesSameCursor() = runTest {
        val calls = mutableListOf<String>(); var fail = false
        val controller = BiliCommentsController(backgroundScope) { _, _, _, cursor ->
            calls += cursor.offset
            if (fail) throw BangumiException("网络错误")
            BiliCommentPage(listOf(comment(cursor.page.toLong())), next = if (cursor.page == 1) BiliCommentCursor("next", 2) else null)
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        fail = true; controller.load(); runCurrent()
        assertEquals(1, controller.state.value.items.size)
        assertNotNull(controller.state.value.error)
        fail = false; controller.retry(); runCurrent()
        assertEquals(listOf("", "next", "next"), calls)
        assertEquals(2, controller.state.value.items.size)
        assertNull(controller.state.value.next)
    }

    @Test fun refreshFailureRetriesFirstPageAndInFlightLoadIsSingle() = runTest {
        val response = CompletableDeferred<BiliCommentPage>(); var calls = 0; var fail = false
        val controller = BiliCommentsController(backgroundScope) { _, _, _, cursor ->
            calls++; assertEquals("", cursor.offset)
            if (fail) throw BangumiException("失败")
            response.await()
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        repeat(5) { controller.load() }; assertEquals(1, calls)
        response.complete(BiliCommentPage(listOf(comment(1)))); runCurrent()
        fail = true; controller.refresh(); runCurrent()
        assertEquals(1, controller.state.value.items.size)
        fail = false; controller.retry(); runCurrent()
        assertEquals(3, calls); assertNull(controller.state.value.error)
    }

    @Test fun repeatedOffsetCycleStopsWithoutDiscardingLoadedComments() = runTest {
        val controller = BiliCommentsController(backgroundScope) { _, _, _, cursor ->
            BiliCommentPage(listOf(comment(1)), next = BiliCommentCursor(if (cursor.page == 2) "b" else "a", cursor.page + 1))
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        controller.load(); runCurrent(); controller.load(); runCurrent()
        assertEquals(1, controller.state.value.items.size)
        assertNotNull(controller.state.value.paginationError)
        assertNull(controller.state.value.next)
    }

    @Test fun hotSessionCanReuseOffsetAcrossPagesWhileCommentsAdvance() = runTest {
        val controller = BiliCommentsController(backgroundScope) { _, _, _, cursor ->
            BiliCommentPage(listOf(comment(cursor.page.toLong())), next = cursor.copy(offset = "session", page = cursor.page + 1))
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        repeat(4) { controller.load(automatic = true); runCurrent() }
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), controller.state.value.items.map { it.id })
        assertEquals("session", controller.state.value.next?.offset)
        assertNull(controller.state.value.paginationError)
        assertFalse(controller.state.value.autoPaused)
    }

    @Test fun emptyBatchWithAdvancingOpaqueCursorIsNotReportedAsTheEnd() {
        val data = JSONObject("""{"cursor":{"is_end":false,"pagination_reply":{"next_offset":"CAEaADIECJjwBA=="}},"replies":[]}""")
        val page = parseBiliComments(data, BiliCommentCursor("CAEaADIECL/wBA=="), false)
        assertEquals("CAEaADIECJjwBA==", page.next?.offset)
        assertNull(page.paginationError)
    }

    @Test fun backgroundResumeDoesNotResetLoadedReadingSession() = runTest {
        var calls = 0
        val controller = BiliCommentsController(backgroundScope) { _, _, _, _ ->
            calls++; BiliCommentPage(listOf(comment(1)), next = BiliCommentCursor("next", 2))
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        val revision = controller.state.value.firstPageRevision
        controller.activate(false); controller.activate(true); runCurrent()
        assertEquals(1, calls); assertEquals(revision, controller.state.value.firstPageRevision)
        controller.refresh(); runCurrent()
        assertTrue(controller.state.value.firstPageRevision > revision)
    }

    @Test fun cancelledRefreshResumesFirstPageAndEmptyBatchPausesAutomation() = runTest {
        var calls = 0; var block = false
        val cursors = mutableListOf<String>()
        val controller = BiliCommentsController(backgroundScope) { _, _, _, cursor ->
            cursors += cursor.offset; calls++
            if (block) delay(1000)
            BiliCommentPage(emptyList(), next = BiliCommentCursor("p$calls", cursor.page + 1))
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        assertTrue(controller.state.value.autoPaused)
        controller.load(automatic = true); runCurrent(); assertEquals(1, calls)
        controller.load(); runCurrent(); assertEquals(2, calls)
        block = true; controller.refresh(); runCurrent(); controller.activate(false)
        block = false; controller.activate(true); runCurrent()
        assertEquals(listOf("", "p1", "", ""), cursors)
    }

    @Test fun protocolPauseRetainsValidContentAndRefreshStartsNewCursor() = runTest {
        val calls = mutableListOf<String>()
        val controller = BiliCommentsController(backgroundScope) { _, _, _, cursor ->
            calls += cursor.offset
            if (cursor.page == 1) BiliCommentPage(listOf(comment(1)), next = BiliCommentCursor("same", 2))
            else BiliCommentPage(listOf(comment(2)), paginationError = "请刷新")
        }
        controller.open(1, BiliCommentOrder.HOT); runCurrent()
        controller.load(); runCurrent()
        assertEquals(listOf(1L, 2L), controller.state.value.items.map { it.id })
        repeat(3) { controller.load(automatic = true) }; runCurrent(); assertEquals(2, calls.size)
        controller.refresh(); runCurrent()
        assertEquals(listOf("", "same", ""), calls)
        assertNull(controller.state.value.paginationError)
    }
}
