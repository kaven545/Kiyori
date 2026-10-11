package com.kiyori.feature.anime

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy

class AnimeSourcePlaybackTest {
    private fun rule(name: String) = AnimeRule.parse(JSONObject("""{"name":"$name","api":"8","baseURL":"https://example.org/","searchURL":"https://example.org?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}"""))
    @Test fun successfulSourcesMoveByArrivalWhileRetryKeepsFirstArrival() {
        val rules = listOf(rule("slow"),rule("fast"),rule("empty"),rule("later"))
        assertEquals(listOf("fast","later","slow","empty"),orderAnimeSourceRules(rules,listOf("fast","later","slow")).map { it.name })
        assertEquals("检索失败",animeSourceStatusLabel("检索失败：网络错误很长很长"))
    }
    @Test fun nestedMacCmsJsonDoesNotEndAtNestedVodDataAndRetainsSignedQuery() {
        val data = JSONObject().put("vod_data",JSONObject().put("title","{嵌套}\\\""))
            .put("encrypt",0).put("url","https://cdn.example.org/show.mp4?token=a+b&expires=123")
        assertEquals("https://cdn.example.org/show.mp4?token=a+b&expires=123",animePlayerPageMedia("<script>var player_aaaa=$data;</script>","https://example.org/watch"))
    }
    @Test fun percentAndBase64PlayersDecodeOnceAndRejectOpaqueOrNonMediaValues() {
        for(encrypt in listOf(1,2)) {
            val raw = "https%3A%2F%2Fcdn.example.org%2Fa.m3u8%3Ftoken%3Da%2Bb"
            val data = JSONObject().put("encrypt",encrypt).put("url",if(encrypt==2) Base64.getEncoder().encodeToString(raw.toByteArray()) else raw)
            assertEquals("https://cdn.example.org/a.m3u8?token=a+b",animePlayerPageMedia("<script>player_1=$data</script>","https://example.org/play"))
        }
        assertNull(animePlayerPageMedia("<script>player_x={\"url\":\"opaque-video-id\"}</script>","https://example.org/play"))
        assertNull(animePlayerPageMedia("<script>player_x={\"url\":\"javascript:alert(1)\"}</script>","https://example.org/play"))
    }
    @Test fun chapterRelativeLinksUseDetailPageAndKeepVerificationCookies() {
        val r=rule("relative")
        val e=AnimeRuleEngine { error("no network") }
        assertTrue(e.chapterRequest(r,"/show/123/index.html").includeCookies)
        assertEquals("https://example.org/show/123/ep1.html",e.parseChapters(r,"<ul><a href='ep1.html'>第1集</a></ul>","/show/123/index.html").single().episodes.single().url)
    }
    @Test fun playerDeclarationsFindNonAutoplayHlsAndIgnoreTrackingFrames() {
        val page = "https://example.org/watch"
        val html = """<script>new Artplayer({url: 'https://cdn.example.org/a.m3u8?token=a+b',autoplay:false});</script>
            <iframe src='/ads' width='1' height='1'></iframe><iframe id='hm_playfram' src=''></iframe>
            <div class='MacPlayer'><iframe src='/parser' allowfullscreen></iframe></div>"""
        assertEquals(listOf("https://cdn.example.org/a.m3u8?token=a+b"),animePlayerPageMediaCandidates(html,page))
        assertEquals(listOf("https://example.org/parser"),animePlayerFrames(html,page))
    }
    @Test fun mediaProbeUsesRangeAndCapturedHeadersAndRejectsHtmlAndCredentialRedirect() = runBlocking {
        val server=MockWebServer(); server.start()
        try {
            val network=AnimeNetwork(OkHttpClient())
            server.enqueue(MockResponse().addHeader("Content-Type","application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXT-X-ENDLIST\n"))
            assertEquals("application/vnd.apple.mpegurl",network.verifyMedia(server.url("/stream").toString(),mapOf("Referer" to "https://example.org/watch","Cookie" to "verified=1")))
            val request=server.takeRequest()
            assertEquals("bytes=0-1023",request.getHeader("Range")); assertEquals("verified=1",request.getHeader("Cookie"))
            assertEquals("https://example.org/watch",request.getHeader("Referer"))
            server.enqueue(MockResponse().addHeader("Content-Type","video/mp4").setBody("<!DOCTYPE html><html>Forbidden</html>"))
            try { network.verifyMedia(server.url("/fake.mp4").toString(),emptyMap()); fail("HTML must be rejected") }
            catch(e: IllegalArgumentException) { assertTrue(e.message.orEmpty().contains("网页")) }
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location",server.url("/other")))
            try { network.verifyMedia(server.url("/redirect").toString(),mapOf("Cookie" to "fixture=1")); fail("redirect must be visible") }
            catch(e: IllegalStateException) { assertTrue(e.message.orEmpty().contains("302")) }
            assertEquals(3,server.requestCount)
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val job=launch { network.verifyMedia(server.url("/slow").toString(),emptyMap()) }
            delay(150); job.cancelAndJoin(); assertTrue(job.isCancelled)
        } finally { server.shutdown() }
        Unit
    }
}
