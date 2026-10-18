package com.kiyori.feature.anime

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AnimeBangumiAccessTest {
    @Test fun publicMetadataKeepsPathAndQueryWithExplicitMirror() {
        val url = "https://api.bgm.tv/v0/search/subjects?limit=24&offset=48".toHttpUrl()
        assertEquals("https://api.bgmapi.com/v0/search/subjects?limit=24&offset=48",
            animeBangumiUrl(url, AnimeBangumiAccess.MIRROR, false).toString())
        assertEquals(url, animeBangumiUrl(url, AnimeBangumiAccess.DIRECT, false))
    }
    @Test fun credentialsAccountPathsAndRuleWebsitesNeverGoToMirror() {
        for (raw in listOf("https://api.bgm.tv/v0/me", "https://api.bgm.tv/v0/users/test/collections", "https://example.com/v0/subjects/1")) {
            val url = raw.toHttpUrl()
            assertEquals(url, animeBangumiUrl(url, AnimeBangumiAccess.MIRROR, false))
        }
        val url = "https://api.bgm.tv/v0/subjects/1".toHttpUrl()
        assertEquals(url, animeBangumiUrl(url, AnimeBangumiAccess.MIRROR, true))
        val next = "https://next.bgm.tv/p1/subjects/1/comments".toHttpUrl()
        assertEquals(next, animeBangumiUrl(next, AnimeBangumiAccess.MIRROR, false))
    }
    @Test fun imageAccelerationOnlyRewritesBangumiPublicHost() {
        val rewritten = animeBangumiImage("https://lain.bgm.tv/pic/cover/test.jpg", AnimeBangumiAccess.MIRROR).toHttpUrl()
        assertEquals("wsrv.nl", rewritten.host)
        assertEquals("lain.bgm.tv/pic/cover/test.jpg", rewritten.queryParameter("url"))
        assertEquals("https://example.com/a.jpg", animeBangumiImage("https://example.com/a.jpg", AnimeBangumiAccess.MIRROR))
    }

    @Test fun publicSearchAndLegacyCalendarUseMirrorAndParseItsRealShapes() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("api.bgmapi.com", request.url.host)
            val body = if (request.url.encodedPath == "/calendar") {
                """[{"weekday":{"id":1},"items":[{"id":1,"name":"测试"}]}]"""
            } else {
                assertEquals("POST", request.method)
                assertEquals("/v0/search/subjects", request.url.encodedPath)
                """{"data":[{"id":1,"name":"测试"}],"total":1}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val network = AnimeNetwork(client) { AnimeBangumiAccess.MIRROR }
        assertEquals("测试", network.search("测试").subjects.single().name)
        assertEquals(1, network.calendar().getValue(1).single().weekday)
    }

    @Test fun mirrorHttp200ErrorCannotBecomeAnEmptySuccess() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"code":404,"error":"unsupported endpoint"}""".toResponseBody()).build()
        }.build()
        val result = runCatching { AnimeNetwork(client) { AnimeBangumiAccess.MIRROR }.search("测试") }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("镜像返回接口错误"))
    }

    @Test fun privateHeadersAndInvalidImagesKeepTheirOriginalBoundary() {
        assertFalse(animeBangumiHasCredentials(mapOf("User-Agent" to "test", "Content-Type" to "application/json")))
        for (key in listOf("Authorization", "Cookie", "apikey", "X-API-Key", "X-Access-Token")) {
            assertTrue(animeBangumiHasCredentials(mapOf(key to "test")))
        }
        assertEquals("invalid", animeBangumiImage("invalid", AnimeBangumiAccess.MIRROR))
        val url = "https://api.bgm.tv:8443/v0/subjects/1".toHttpUrl()
        assertEquals(url, animeBangumiUrl(url, AnimeBangumiAccess.MIRROR, false))
    }

    @Test fun accessPreferenceIsLocalAndSurvivesLocalRoundTrip() {
        val state = AnimeLibraryState(bangumiAccess = AnimeBangumiAccess.DIRECT)
        assertEquals(AnimeBangumiAccess.DIRECT, AnimeRepository.decode(AnimeRepository.encode(state, true)).bangumiAccess)
        assertFalse(AnimeRepository.encode(state).contains("bangumiAccess"))
    }
}
