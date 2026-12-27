package com.kiyori.platform.bilibili

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BiliLibraryTest {
    @Test fun commentsPassBase64CursorUnchangedAndSeekOnlyOnFirstPage() = runBlocking {
        var requests = 0
        val opaque = "CAEaADIECK/uBQ=="
        val api = api { req ->
            assertEquals("/x/v2/reply/wbi/main", req.url.encodedPath)
            val cursor = JSONObject(req.url.queryParameter("pagination_str")!!).getString("offset")
            assertEquals(if (requests++ == 0) "" else opaque, cursor)
            if (cursor.isEmpty()) assertEquals("", req.url.queryParameter("seek_rpid")) else assertNull(req.url.queryParameter("seek_rpid"))
            """{"code":0,"data":{"cursor":{"is_end":false,"pagination_reply":{"next_offset":"$opaque"}},"replies":[{"rpid":1}]}}"""
        }
        val first = api.comments(170001, BiliCommentOrder.NEW, 0, BiliCommentCursor())
        val next = api.comments(170001, BiliCommentOrder.NEW, 0, first.next!!)
        assertEquals(1L, next.items.single().id)
        assertNull(next.paginationError)
        assertEquals(opaque, next.next?.offset)
    }
    @Test fun keywordSearchUsesSignedVideoEndpointAndPreservesKeyword() = runBlocking {
        val api = api { req ->
            assertEquals("/x/web-interface/wbi/search/type", req.url.encodedPath)
            assertEquals("video", req.url.queryParameter("search_type"))
            assertEquals("数学 AI", req.url.queryParameter("keyword"))
            assertEquals("2", req.url.queryParameter("page"))
            assertNotNull(req.url.queryParameter("w_rid"))
            """{"code":0,"data":{"numPages":3,"result":[{"bvid":"BV1SgaY64EG5","title":"数学","play":24000,"duration":"1:56:49"}]}}"""
        }
        val page = api.search("数学 AI", 2)
        assertEquals("BV1SgaY64EG5", page.items.single().target)
        assertEquals(3, page.next?.page)
    }
    @Test fun encryptedMediaIsExplicitAndPreviewIsNotAFullDownload() {
        for (flag in listOf("\"has_drm\":true", "\"drm_tech_type\":2", "\"drm_tech_type\":{}")) {
            val data = JSONObject("{$flag}")
            assertTrue(assertThrows(BangumiException::class.java) { parseBiliStreams(data) }.message!!.contains("DRM"))
            assertTrue(assertThrows(BangumiException::class.java) { parseBangumiPlayback(data) }.message!!.contains("DRM"))
        }
        val preview = JSONObject("""{"is_preview":1,"dash":{"video":[{"id":16,"codecs":"avc1","baseUrl":"https://fixture.edge.mountaintoys.cn:4483/upgcxcode/a.m4s"}]}}""")
        assertTrue(parseBiliStreams(preview).video.single().preview)
    }

    private fun api(reply: (Request) -> String) = BiliLibraryApi(BangumiApi({ "fixture-only" }, OkHttpClient.Builder().addInterceptor { chain ->
        val req = chain.request()
        assertEquals("api.bilibili.com", req.url.host)
        assertTrue(req.header("Cookie").orEmpty().contains("fixture-only"))
        val body = when (req.url.encodedPath) {
            "/x/web-interface/nav" -> """{"code":0,"data":{"wbi_img":{"img_url":"https://i/7cd084941338484aae1ad9425b84077c.png","sub_url":"https://i/4932caff0ff746eab6f01bf08b70ac45.png"}}}"""
            "/x/frontend/finger/spi" -> """{"code":0,"data":{"b_3":"test-buvid"}}"""
            else -> reply(req)
        }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("fixture").body(body.toResponseBody()).build()
    }.build()))

    @Test fun referencesAndFileNamesRejectMalformedIdsAndPaths() {
        assertEquals("bvid" to "BV1xx411c7mD", biliVideoReference("https://www.bilibili.com/video/BV1xx411c7mD?p=2"))
        assertEquals("bvid" to "BV19iC2zjEKZ", biliVideoReference("【胡桃单曲】 BV19iC2zjEKZ。"))
        assertEquals("bvid" to "BV1TUUezEE2P", biliVideoReference("https://www.bilibili.com/festival/2026ai?bvid=BV1TUUezEE2P&p=1"))
        assertEquals("aid" to "42", biliVideoReference("av42"))
        assertNull(biliVideoReference("av99999999999999999999999"))
        assertNull(biliVideoReference("BV1xx411c7mDxxx"))
        assertFalse(biliFileName("../中文\\文件:名\n").contains('/'))
        assertEquals("哔哩视频", biliFileName("..."))
        assertTrue(biliFileName("中文😀".repeat(50)).toByteArray(Charsets.UTF_8).size <= 72)
    }
    @Test fun likesObjectAndCoinsArrayBothPreserveVideoIdentity() = runBlocking {
        val item = """{"aid":42,"bvid":"BV1xx411c7mD","title":"标题","pic":"//i.hdslb.com/a","owner":{"name":"作者"}}"""
        val api = api { req -> if (req.url.encodedPath.contains("like")) """{"code":0,"data":{"list":[$item]}}""" else """{"code":0,"data":[$item]}""" }
        for (s in listOf(BiliShelf.LIKES, BiliShelf.COINS)) {
            val page = api.page(s, 1, BiliCursor())
            assertEquals("BV1xx411c7mD", page.items.single().target)
            assertEquals("作者", page.items.single().description)
            assertNull(page.next)
        }
    }
    @Test fun folderListAndContentsUseDifferentIdsAndPagination() = runBlocking {
        val api = api { req ->
            if (req.url.encodedPath.contains("created")) """{"code":0,"data":{"list":[{"id":9,"title":"收藏夹","media_count":21}]}}"""
            else {
                assertEquals("9", req.url.queryParameter("media_id")); assertEquals("2", req.url.queryParameter("pn"))
                """{"code":0,"data":{"has_more":true,"medias":[{"id":22,"title":"视频"}]}}"""
            }
        }
        assertEquals(9L, api.page(BiliShelf.FOLDERS, 1, BiliCursor()).items.single().folderId)
        val page = api.page(BiliShelf.FOLDERS, 1, BiliCursor(2), 9)
        assertEquals("av22", page.items.single().target); assertEquals(3, page.next!!.page)
    }
    @Test fun historyUsesServerCursorAndPgcIdentity() = runBlocking {
        val api = api { """{"code":0,"data":{"cursor":{"max":99,"view_at":123,"business":"pgc"},"list":[{"title":"剧集","history":{"business":"pgc","oid":99,"epid":55}}]}}""" }
        val page = api.page(BiliShelf.HISTORY, 1, BiliCursor())
        assertEquals("ep55", page.items.single().target)
        assertEquals(BiliCursor(2, 99, 123, "pgc"), page.next)
        assertNull(api.page(BiliShelf.HISTORY, 1, page.next!!).next)
    }
    @Test fun followAndUploadsAdvanceByTotalAndSignRequests() = runBlocking {
        val api = api { req ->
            assertNotNull(req.url.queryParameter("w_rid"))
            if (req.url.encodedPath.contains("bangumi")) {
                assertEquals("2", req.url.queryParameter("type"))
                """{"code":0,"data":{"total":21,"list":[{"season_id":8,"title":"剧"}]}}"""
            } else """{"code":0,"data":{"page":{"count":21},"list":{"vlist":[{"aid":1,"title":"投稿"}]}}}"""
        }
        assertEquals("ss8", api.page(BiliShelf.DRAMA, 1, BiliCursor()).items.single().target)
        assertNotNull(api.page(BiliShelf.UPLOADS, 1, BiliCursor()).next)
    }
    @Test fun detailPreservesEveryPageCidAndPgcSection() = runBlocking {
        val api = api { req -> if (req.url.encodedPath.contains("season"))
            """{"code":0,"result":{"title":"剧","episodes":[{"id":1,"cid":11}],"section":[{"episodes":[{"id":2,"cid":22}]}]}}"""
            else """{"code":0,"data":{"aid":3,"bvid":"BV1xx411c7mD","title":"视频","pages":[{"cid":11,"page":1},{"cid":22,"page":2}]}}"""
        }
        assertEquals(listOf(11L, 22L), api.detail("BV1xx411c7mD").parts.map { it.cid })
        assertEquals(listOf(1L, 2L), api.detail("ss8").parts.map { it.epId })
    }
    @Test fun streamOptionsKeepCodecsAndActualQuality() {
        val parsed = parseBiliStreams(JSONObject("""{"quality":64,"dash":{"video":[{"id":64,"codecs":"avc1.4","baseUrl":"https://a.bilivideo.com/v"},{"id":64,"codecs":"hev1.1","base_url":"https://a.bilivideo.com/h"}],"audio":[{"id":30280,"codecs":"mp4a.40.2","baseUrl":"https://a.bilivideo.com/a"}]}}"""))
        assertEquals(2, parsed.video.size); assertEquals(64, parsed.quality)
        assertThrows(BangumiException::class.java) { parseBiliStreams(JSONObject("""{"dash":{"video":[{"baseUrl":"http://localhost/a"}]}}""")) }
        assertThrows(BangumiException::class.java) { parseBiliStreams(JSONObject("""{"durl":[{}]}""")) }
    }
    @Test fun mcdn8082ResourceUrlsAreAllowedButOpenPortsAndHostsAreRejected() {
        assertEquals("https://xy1.mcdn.bilivideo.cn:8082/v1/resource/upgcxcode/a?deadline=1",
            validateBangumiMediaUrl("https://xy1.mcdn.bilivideo.cn:8082/v1/resource/upgcxcode/a?deadline=1"))
        assertThrows(BangumiException::class.java) { validateBangumiMediaUrl("https://xy1.mcdn.bilivideo.cn:8082/other/a") }
        assertThrows(BangumiException::class.java) { validateBangumiMediaUrl("https://xy1.mcdn.bilivideo.cn:8443/v1/resource/upgcxcode/a") }
        assertThrows(BangumiException::class.java) { validateBangumiMediaUrl("https://evil.example:8082/v1/resource/upgcxcode/a") }
    }
    @Test fun importedBuvidWinsOverAnonymousSessionCookie() {
        assertEquals("SESSDATA=x; buvid3=account", bangumiRequestCookie("SESSDATA=x; buvid3=account", "anonymous"))
        assertEquals("SESSDATA=x; buvid3=anonymous", bangumiRequestCookie("SESSDATA=x", "anonymous"))
    }
    @Test fun shareLinksSelectRequestedEpisodeOrPageAndRetainPageReferer() = runBlocking {
        val api = api { req -> if (req.url.encodedPath.contains("season"))
            """{"code":0,"result":{"title":"剧","episodes":[{"id":1,"cid":11},{"id":2,"cid":22}]}}"""
            else """{"code":0,"data":{"aid":3,"bvid":"BV1xx411c7mD","pages":[{"cid":11,"page":1},{"cid":22,"page":2}]}}"""
        }
        assertEquals(1, api.detail("ep2").selectedPart)
        val detail = api.detail("https://www.bilibili.com/video/BV1xx411c7mD?p=2")
        assertEquals(1, detail.selectedPart)
        assertTrue(detail.parts[detail.selectedPart].referer.endsWith("?p=2"))
        assertEquals(0, biliSelectedPart("BV1xx411c7mD?p=999", detail.parts))
    }

    private fun collectionApi(currentPages: String) = api { request ->
        assertEquals("GET", request.method)
        assertEquals("/x/web-interface/wbi/view", request.url.encodedPath)
        """{"code":0,"data":{
            "aid":1,"bvid":"BV1xx411c7mD","pages":[$currentPages],
            "ugc_season":{"sections":[{"episodes":[
                {"aid":1,"bvid":"BV1xx411c7mD","cid":11},
                {"aid":2,"bvid":"BV2xx411c7mD","pages":[{"cid":22,"page":1},{"cid":23,"page":2}]}
            ]}]}
        }}"""
    }

    @Test fun missingPageStaysInOriginalSubmissionAndPreservesQueueOrder() = runBlocking {
        val api = collectionApi("""{"cid":11,"page":1}""")
        for (target in listOf("BV1xx411c7mD?p=2", "BV1xx411c7mD?p=999", "av1?p=2")) {
            val detail = api.detail(target)
            val part = detail.parts[detail.selectedPart]
            assertEquals(listOf(11L, 22L, 23L), detail.parts.map { it.cid })
            assertEquals("1:11:0", part.key)
            assertEquals("https://www.bilibili.com/video/BV1xx411c7mD?p=1", part.referer)
            assertEquals(2, biliSelectedPart("av2?p=2", detail.parts))
            assertEquals(1, biliSelectedPart("BV2xx411c7mD?p=999", detail.parts))
        }
    }

    @Test fun explicitPageUsesCurrentCidEvenWhenTheCollectionHasTheSamePage() = runBlocking {
        val api = collectionApi("""{"cid":11,"page":1},{"cid":12,"page":2}""")
        val detail = api.detail("https://www.bilibili.com/video/BV1xx411c7mD?p=2&from=fixture")
        assertEquals(listOf(11L, 12L, 22L, 23L), detail.parts.map { it.cid })
        val part = detail.parts[detail.selectedPart]
        assertEquals("1:12:0", part.key)
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD?p=2", part.referer)
    }

    @Test fun invalidCurrentPagesCannotBeReplacedByCollectionEntries() {
        for (pages in listOf("", """{"cid":0,"page":1}""", """{"cid":11,"page":0}""",
            """{"cid":11,"page":null}""", """{"cid":11,"page":"bad"}""", """{"cid":11,"page":1.5}""")) {
            val api = collectionApi(pages)
            assertThrows(BangumiException::class.java) { runBlocking { api.detail("av1?p=2") } }
        }
        val mismatched = collectionApi("""{"cid":11,"page":1}""")
        assertThrows(BangumiException::class.java) { runBlocking { mismatched.detail("av2?p=2") } }
        val legacy = runBlocking { collectionApi("""{"cid":11}""").detail("av1") }
        assertEquals(1, legacy.parts[legacy.selectedPart].page)
    }

    @Test fun explicitEpisodeMustExistAfterFilteringMainAndAdditionalSections() {
        val api = api { request ->
            assertEquals("/pgc/view/web/season", request.url.encodedPath)
            """{"code":0,"result":{"episodes":[{"id":1,"cid":11},{"id":3,"cid":0}],
                "section":[{"episodes":[{"id":2,"cid":22}]}]}}"""
        }
        runBlocking {
            val season = api.detail("ss8")
            assertEquals(1L, season.parts[season.selectedPart].epId)
            val episode = api.detail("ep2")
            assertEquals(22L, episode.parts[episode.selectedPart].cid)
            assertEquals("https://www.bilibili.com/bangumi/play/ep2", episode.parts[episode.selectedPart].referer)
        }
        for (target in listOf("ep3", "ep999")) {
            assertThrows(BangumiException::class.java) { runBlocking { api.detail(target) } }
        }
    }

    @Test fun mixedCdnStreamsKeepAllQualityAndCodecChoices() {
        val parsed = parseBiliStreams(JSONObject("""{"quality":112,"dash":{"video":[{"id":112,"codecs":"avc1.640033","baseUrl":"https://a.bilivideo.com/a"},{"id":112,"codecs":"av01.0","baseUrl":"https://xy1.mcdn.bilivideo.cn:8082/v1/resource/upgcxcode/a"}],"audio":[{"id":30280,"codecs":"mp4a.40.2","bandwidth":192000,"baseUrl":"https://xy2.mcdn.bilivideo.cn:8082/v1/resource/upgcxcode/b"}]}}"""))
        assertEquals(2, parsed.video.size)
        assertEquals("AVC / H.264", parsed.video.first().codecLabel)
        assertEquals("高品质 · 192 kbps", parsed.audio.single().label)
        val error = assertThrows(BangumiException::class.java) { validateBangumiMediaUrl("https://a.bilivideo.com/private signed-token") }
        assertFalse(error.message.orEmpty().contains("signed-token"))
    }
    @Test fun ugcCollectionKeepsEpisodeIdentityAndDeduplicatesCurrentPage() {
        val parts = biliUgcParts(JSONObject("""{"aid":1,"bvid":"BV1xx411c7mD","pages":[{"cid":11,"page":1}],"ugc_season":{"sections":[{"episodes":[{"aid":1,"bvid":"BV1xx411c7mD","cid":11},{"aid":2,"bvid":"BV2xx411c7mD","pages":[{"cid":22,"page":1},{"cid":23,"page":2}]}]}]}}"""))
        assertEquals(listOf(11L, 22L, 23L), parts.map { it.cid })
        assertEquals("BV2xx411c7mD", parts.last().bvid)
    }
    @Test fun subtitleFormatsHaveCorrectTimesAndEscapeAssTags() {
        val j = JSONObject("""{"body":[{"from":1.125,"to":62.25,"content":"中文{tag}\n第二行"}]}""")
        assertTrue(biliSubtitleText(j, BiliSubtitleFormat.SRT).contains("00:00:01,125 --> 00:01:02,250"))
        val ass = biliSubtitleText(j, BiliSubtitleFormat.ASS)
        assertTrue(ass.contains("0:00:01.12,0:01:02.25")); assertTrue(ass.contains("\\{tag\\}\\N"))
        assertEquals(1, JSONObject(biliSubtitleText(j, BiliSubtitleFormat.JSON)).getJSONArray("body").length())
        assertThrows(IllegalArgumentException::class.java) { biliSubtitleText(JSONObject("""{"body":[{"from":2,"to":1}]}"""), BiliSubtitleFormat.SRT) }
    }
    @Test fun subtitleCdnNeverReceivesAccountCredential() = runBlocking {
        var calls = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls++; assertNull(chain.request().header("Cookie"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture").body("{\"body\":[]}".toResponseBody()).build()
        }.build()
        val api = BangumiApi({ "fixture" }, client)
        api.subtitleBody("https://aisubtitle.hdslb.com/a.json")
        try { api.subtitleBody("https://hdslb.com.evil.test/a"); fail() } catch (_: IllegalArgumentException) { }
        assertEquals(1, calls)
    }
    @Test fun danmakuUsesFixedPublicEndpointWithoutCredential() = runBlocking {
        val api = BangumiApi({ "private-fixture" }, OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals("comment.bilibili.com", chain.request().url.host)
            assertEquals("/123.xml", chain.request().url.encodedPath)
            assertNull(chain.request().header("Cookie"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("<?xml version=\"1.0\"?><i><d p=\"0,1,25\">测试</d></i>".toResponseBody()).build()
        }.build())
        assertTrue(api.danmaku(123).contains("测试"))
    }
    @Test fun publicResourcesDecodeBothDeflateEnvelopesAndRejectExpansionBombs() {
        fun compressed(text: String, raw: Boolean): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            java.util.zip.DeflaterOutputStream(output, java.util.zip.Deflater(6, raw)).use { it.write(text.toByteArray()) }
            return output.toByteArray()
        }
        val xml = "<?xml version=\"1.0\"?><i><d>中文</d></i>"
        for (raw in listOf(false, true)) assertEquals(xml, decodeBiliPublicResource(compressed(xml, raw), "deflate"))
        assertEquals(xml, decodeBiliPublicResource(xml.toByteArray(), ""))
        assertThrows(BangumiException::class.java) { decodeBiliPublicResource(compressed("a".repeat(4_194_305), true), "deflate") }
    }
    @Test fun switchAccountDiscardsUncancellablePrivateResults() = runTest {
        val old = CompletableDeferred<BiliPage>()
        val c = BiliLibraryController(backgroundScope) { _, uid, _, _ ->
            if (uid == 1L) withContext(NonCancellable) { old.await() } else BiliPage(listOf(BiliItem("new", "新账号", "", "")))
        }
        c.account(1); c.open(BiliShelf.HISTORY); runCurrent()
        c.account(2); c.open(BiliShelf.LIKES); runCurrent()
        old.complete(BiliPage(listOf(BiliItem("old", "旧私有列表", "", "")))); runCurrent()
        assertEquals("new", c.state.value.items.single().key)
    }
    @Test fun repeatedNearEndRequestsDoNotDuplicateAnInFlightPageOrReloadTheEnd() = runTest {
        val response = CompletableDeferred<BiliPage>()
        var calls = 0
        val controller = BiliLibraryController(backgroundScope) { _, _, _, _ -> calls++; response.await() }
        controller.account(1); controller.open(BiliShelf.HISTORY); runCurrent()
        repeat(5) { controller.load() }; runCurrent()
        assertEquals(1, calls)
        response.complete(BiliPage(listOf(BiliItem("last", "最后一项", "", ""))))
        runCurrent()
        repeat(5) { controller.load() }; runCurrent()
        assertEquals(1, calls)
        assertNull(controller.state.value.next)
    }

    @Test fun failedPageRetainsCursorAndRefreshRetryStartsAtOne() = runTest {
        val calls = mutableListOf<Int>(); var fail = false
        val c = BiliLibraryController(backgroundScope) { _, _, cursor, _ ->
            calls += cursor.page
            if (fail) throw BangumiException("测试")
            BiliPage(listOf(BiliItem("${cursor.page}", "页", "", "")), cursor.copy(page = cursor.page + 1))
        }
        c.account(1); c.open(BiliShelf.BANGUMI); runCurrent()
        fail = true; c.load(); runCurrent(); assertEquals(2, c.state.value.next!!.page)
        fail = false; c.retry(); runCurrent(); assertEquals(2, c.state.value.items.size)
        fail = true; c.refresh(); runCurrent(); assertEquals(2, c.state.value.items.size)
        fail = false; c.retry(); runCurrent(); assertEquals(listOf(1, 2, 2, 1, 1), calls)
        assertEquals(1, c.state.value.items.size)
    }
}
