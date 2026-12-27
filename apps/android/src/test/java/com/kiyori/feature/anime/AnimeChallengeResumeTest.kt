package com.kiyori.feature.anime

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AnimeChallengeResumeTest {
    private fun rule(name: String = "fixture", version: String = "1") = AnimeRule.parse(
        JSONObject().put("name", name).put("version", version).put("api", "8")
            .put("baseURL", "https://example.org/").put("searchURL", "https://example.org/find?q=@keyword")
            .put("searchList", "//ul[@id='search']/li").put("searchName", "//a").put("searchResult", "//a")
            .put("chapterRoads", "//ul[@class='road']").put("chapterResult", "//a")
    )

    private val engine = AnimeRuleEngine { error("验证结果只能解析同页内容") }
    private val source = "/series/detail"
    private val searchHtml = "<ul id='search'><li><a href='/series/detail'>标题</a></li></ul>"
    private val roadHtml = "<ul class='road'><li><a href='play'>第一集</a></li></ul>"

    private fun search(rule: AnimeRule) = AnimeCaptchaRequired(
        rule, engine.searchRequest(rule, "标题"), AnimeChallengeAction.Search("标题")
    )

    private fun chapters(rule: AnimeRule) = AnimeCaptchaRequired(
        rule, engine.chapterRequest(rule, source), AnimeChallengeAction.Chapters(source)
    )

    @Test fun parallelChallengesUseOnlyTheirOwnSourceAndParser() = runBlocking {
        val tasks = (0 until 12).map { index ->
            async {
                val rule = rule("site-$index")
                val html = searchHtml.replace("标题", "标题$index") + roadHtml.replace("第一集", "剧集$index")
                if (index % 2 == 0) {
                    val found = engine.resumeVerified(search(rule), html) as AnimeVerifiedResult.Search
                    assertEquals(listOf(AnimeSourceItem("标题$index", source, rule.key)), found.items)
                } else {
                    val result = engine.resumeVerified(chapters(rule), html) as AnimeVerifiedResult.Chapters
                    assertEquals(source, result.source)
                    assertEquals(AnimeEpisode("剧集$index", "https://example.org/series/play"),
                        result.roads.single().episodes.single())
                }
            }
        }
        tasks.awaitAll()
        Unit
    }

    @Test fun staleGenerationSubjectRevisionAndEditedRuleCannotPublish() {
        val rule = rule()
        val ticket = AnimePendingChallenge(chapters(rule), generation = 3, revision = 7, subjectId = 11)
        assertTrue(ticket.matches(rule, 3, 7, 11))
        assertFalse(ticket.matches(rule, 4, 7, 11))
        assertFalse(ticket.matches(rule, 3, 8, 11))
        assertFalse(ticket.matches(rule, 3, 7, 12))
        assertFalse(ticket.matches(null, 3, 7, 11))
        assertFalse(ticket.matches(this.rule("other"), 3, 7, 11))
        assertFalse(ticket.matches(this.rule(version = "2"), 3, 7, 11))
        val reading = ticket.reading(4)
        assertTrue(reading.matches(rule, 4, 7, 11))
        assertFalse(reading.matches(rule, 4, 8, 11))
    }

    @Test fun lateSuccessAndLateFailureBothLeaveTheNextPageAlone() = runBlocking {
        val pending = AnimePendingChallenge(chapters(rule()), generation = 5, revision = 2)
        for (page in listOf(roadHtml, searchHtml)) {
            var checks = 0
            val result = pending.resumeIfCurrent(engine, page) { ++checks == 1 }
            assertNull(result)
            assertEquals(2, checks)
        }
    }

    @Test fun wrongOperationAndRepeatedChallengeDoNotProduceFalseSuccess() {
        val rule = rule()
        assertThrows(IllegalArgumentException::class.java) { runBlocking { engine.resumeVerified(search(rule), roadHtml) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { engine.resumeVerified(chapters(rule), searchHtml) } }
        for (request in listOf(search(rule), chapters(rule))) {
            val failure = assertThrows(IllegalStateException::class.java) {
                runBlocking { engine.resumeVerified(request, "<div class='cf-turnstile'></div>$searchHtml$roadHtml") }
            }
            assertFalse(failure is AnimeCaptchaRequired)
        }
    }

    @Test fun utf8ByteLimitIsCheckedBeforeParsingAndDoesNotPoisonOtherSources() {
        val raw = "<" + "图".repeat(ANIME_VERIFICATION_MAX_BYTES / 3 + 1)
        assertTrue(raw.length < ANIME_VERIFICATION_MAX_BYTES)
        val failure = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { engine.resumeVerified(search(rule()), raw) }
        }
        assertTrue(failure.message.orEmpty().contains("8 MiB"))
        val found = runBlocking { engine.resumeVerified(search(rule("other")), searchHtml) }
        assertEquals("other", (found as AnimeVerifiedResult.Search).items.single().ruleKey)
    }

    @Test fun cancelledResumeCannotPublish() = runBlocking {
        val request = chapters(rule())
        var published = false
        val job = launch {
            currentCoroutineContext().cancel()
            engine.resumeVerified(request, roadHtml)
            published = true
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(published)
    }

    @Test fun historyRequiresTheSameEpisodeOnTheSameRoad() {
        val history = AnimeHistoryEntry(AnimeSubject(11, "标题"), "fixture", source, 0, 0, "第一集")
        val roads = listOf(AnimeRoad("线路", listOf(AnimeEpisode("第一集", "https://example.org/play"))))
        history.requireOriginalEpisode(roads)
        for (changed in listOf(history.copy(road = 1), history.copy(episode = 3), history.copy(episodeName = "第二集"))) {
            assertThrows(IllegalArgumentException::class.java) { changed.requireOriginalEpisode(roads) }
        }
    }
}
