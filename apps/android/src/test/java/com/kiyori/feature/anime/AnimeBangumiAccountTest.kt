package com.kiyori.feature.anime

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AnimeBangumiAccountTest {
    private fun network(handler: (Request) -> String): AnimeNetwork = AnimeNetwork(OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(handler(request).toResponseBody("application/json".toMediaType())).build()
    }.build(),bangumiAccess = { AnimeBangumiAccess.MIRROR })

    @Test fun cookiePreservesRawValueAndOriginalUserAgentButDropsUnrelatedFields() {
        val session = AnimeBangumiSession.cookie("Cookie: chii_theme=light; chii_auth=fixture%2Bvalue+%2F; chii_sid=irrelevant","Original browser UA")
        val request = session.request("/me")
        assertEquals("chii_auth=fixture%2Bvalue+%2F",request.headers["Cookie"])
        assertEquals("Original browser UA",request.headers["User-Agent"])
        assertFalse(session.toString().contains("fixture"))
        for(raw in listOf("chii_auth=x\nAuthorization: x","chii_auth=a; chii_auth=b","chii_theme=light","chii_auth=")) {
            assertNotNull(runCatching { AnimeBangumiSession.cookie(raw,"UA") }.exceptionOrNull())
        }
    }

    @Test fun newCookieAndLegacyTokenConfigurationRoundTripWithoutMixingCredentials() {
        val config = JSONObject().put("token","fixture-token").put("url","https://dav.test/file.json")
        assertEquals(AnimeBangumiLoginMode.TOKEN,AnimeBangumiSession.saved(config)!!.mode)
        AnimeBangumiSession.cookie("chiiNextSessionID=fixture-session","UA").save(config)
        assertFalse(config.has("token")); assertEquals(AnimeBangumiLoginMode.COOKIE,AnimeBangumiSession.saved(config)!!.mode)
        AnimeBangumiSession.token("other-fixture-token").save(config)
        assertFalse(config.has("bangumiCookie")); assertEquals("https://dav.test/file.json",config.getString("url"))
    }

    @Test fun accountCredentialsAlwaysUseOriginalServiceAndProfileIsStrict() = runBlocking {
        for(session in listOf(AnimeBangumiSession.cookie("chii_auth=fixture","Original UA"),AnimeBangumiSession.token("fixture-token"))) {
            val api = network { request ->
                assertEquals(if(session.mode == AnimeBangumiLoginMode.COOKIE) "next.bgm.tv" else "api.bgm.tv",request.url.host)
                assertEquals("GET",request.method)
                assertEquals(session.userAgent,request.header("User-Agent"))
                if(session.mode == AnimeBangumiLoginMode.COOKIE) assertNull(request.header("Authorization")) else assertNull(request.header("Cookie"))
                """{"id":123,"username":"fixture","nickname":"测试","avatar":{"medium":"https://lain.bgm.tv/avatar.jpg"}}"""
            }
            assertEquals("测试",animeBangumiProfile(api,session).nickname)
        }
        assertNotNull(runCatching { AnimeBangumiProfile.parse(JSONObject("""{"id":0,"username":""}""")) }.exceptionOrNull())
    }

    @Test fun nextCollectionsUseInterestAndSecondsWhilePublicCollectionsUseIsoDateAndSubject() = runBlocking {
        val session = AnimeBangumiSession.cookie("chii_auth=fixture","UA")
        val api = network { request ->
            if(request.url.encodedPath.endsWith("/me")) """{"id":1,"username":"fixture","nickname":"测试"}"""
            else {
                assertEquals("/p1/collections/subjects",request.url.encodedPath)
                assertEquals("2",request.url.queryParameter("subjectType"))
                """{"total":1,"data":[{"id":8,"name":"original","nameCN":"番剧","airtime":{"date":"2020-01-01"},"interest":{"type":3,"updatedAt":1700000000,"rate":8,"comment":"吐槽","tags":["原创"],"private":true}}]}"""
            }
        }
        val (_,entries) = readAnimeBangumi(api,session)
        val entry = entries.single()
        assertEquals("在看",entry.status); assertEquals("番剧",entry.subject.name); assertEquals(1700000000000L,entry.updated)
        assertEquals(8,entry.review!!.score); assertTrue(entry.review.private)
        val public = JSONObject("""{"type":2,"updated_at":"2023-11-14T22:13:20Z","subject":{"id":8,"name_cn":"番剧"},"rate":9}""")
        assertEquals(entry.updated,parseAnimeBangumiCollection(public,AnimeBangumiLoginMode.TOKEN).updated)
        assertEquals(9,parseAnimeBangumiCollection(public,AnimeBangumiLoginMode.TOKEN).review!!.score)
    }

    @Test fun cookieStatusPublishReadsExistingRatingAndUsesPutWithoutErasingReview() = runBlocking {
        val methods = mutableListOf<String>()
        val api = network { request ->
            methods += request.method
            if(request.method == "GET") """{"id":8,"interest":{"rate":9}}"""
            else {
                assertEquals("/p1/collections/subjects/8",request.url.encodedPath)
                val body = okio.Buffer().also { request.body!!.writeTo(it) }.readUtf8().let(::JSONObject)
                assertEquals(3,body.getInt("type")); assertEquals(9,body.getInt("rate"))
                assertFalse(body.has("comment")); assertFalse(body.has("tags")); assertFalse(body.has("private"))
                "{}"
            }
        }
        publishAnimeReview(api,AnimeBangumiSession.cookie("chii_auth=fixture","UA"),AnimeLibraryEntry(AnimeSubject(8,"番剧"),"在看",1))
        assertEquals(listOf("GET","PUT"),methods)
    }

    @Test fun tombstonesAndEditsDuringNetworkPreventResurrection() {
        val remote = AnimeLibraryEntry(AnimeSubject(8,"番剧"),"看过",20,AnimeReview(9))
        val deleted = AnimeLibraryState(deletedCollections = mapOf(8L to 30L),loading = false)
        assertTrue(planAnimeBangumiSync(emptyList(),listOf(remote),AnimeSyncPriority.REMOTE,deleted.deletedCollections).localUpdates.isEmpty())
        val before = AnimeLibraryState(library = listOf(remote.copy(status = "在看",updated = 10)),loading = false)
        assertTrue(applyAnimeBangumiUpdates(deleted,before,listOf(remote)).library.isEmpty())
        val edited = before.copy(library = listOf(remote.copy(status = "想看",updated = 30)))
        assertEquals(edited,applyAnimeBangumiUpdates(edited,before,listOf(remote)))
        assertEquals(listOf(remote),applyAnimeBangumiUpdates(before,before,listOf(remote)).library)
        val detailed = before.copy(library = listOf(before.library.single().copy(subject = remote.subject.copy(
            summary = "本地完整简介",information = "完整条目信息",aliases = listOf("别名")))))
        val merged = applyAnimeBangumiUpdates(detailed,detailed,listOf(remote)).library.single()
        assertEquals(detailed.library.single().subject,merged.subject)
        assertEquals(remote.review,merged.review); assertEquals(remote.status,merged.status)
    }

    @Test fun sourceOnlySubjectsNeverUploadAndUneditedLocalReviewIsHydrated() {
        val source = AnimeLibraryEntry(AnimeSubject(-1,"来源番剧",sourceRule = "rule",sourceUrl = "id"),"在看",30)
        val local = AnimeLibraryEntry(AnimeSubject(8,"番剧"),"在看",30)
        val remote = local.copy(updated = 20,review = AnimeReview(9,"远端评价"))
        val plan = planAnimeBangumiSync(listOf(source,local),listOf(remote),AnimeSyncPriority.LOCAL)
        assertTrue(plan.uploads.isEmpty()); assertEquals(local.copy(review = remote.review),plan.localUpdates.single())
    }

    @Test fun videoLinksKeepSignedQueriesAndRejectLocalSchemesAndEmbeddedCredentials() {
        assertEquals("https://video.test/a.m3u8?sign=a%2Bb&x=1",animeVideoLink(" https://video.test/a.m3u8?sign=a%2Bb&x=1 "))
        for(link in listOf("file:///video.mp4","javascript:alert(1)","https://user:pass@video.test/a.mp4","https://video.test/a.mp4\nextra")) {
            assertNotNull(runCatching { animeVideoLink(link) }.exceptionOrNull())
        }
    }

    @Test fun webDavRejectsEmbeddedCredentialsInsecureSchemesAndFragments() {
        assertEquals("https://dav.test/backup.json",animeDavEndpoint(" https://dav.test/backup.json ").toString())
        for(url in listOf("http://dav.test/a.json","https://user:pass@dav.test/a.json","https://dav.test/a.json#fragment","file:///backup.json")) {
            assertNotNull(runCatching { animeDavEndpoint(url) }.exceptionOrNull())
        }
    }

    @Test fun failedValidationNeverShowsConnectedStatus() {
        val state = AnimeBangumiAccountState(loaded = true,profile = AnimeBangumiProfile(1,"test","测试",""),mode = AnimeBangumiLoginMode.TOKEN)
        assertEquals("已连接",animeBangumiConnectionLabel(state))
        assertEquals("待验证",animeBangumiConnectionLabel(state.copy(error = "网络不可达")))
        assertEquals("验证中",animeBangumiConnectionLabel(state.copy(checking = true)))
        assertEquals("未登录",animeBangumiConnectionLabel(AnimeBangumiAccountState(loaded = true)))
    }
}
