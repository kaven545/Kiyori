package com.kiyori.feature.anime

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class AnimeRuleEngineTest {
    @Test fun parallelSearchParsesAwayFromCallerAndKeepsAllSources() = runBlocking {
        val caller = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "anime-ui-test") }.asCoroutineDispatcher()
        try {
            val html = "<ul id='search'>" + (1..180).joinToString("") { "<li><a href='/show/$it'>标题$it</a></li>" } + "</ul>"
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val parsing = withContext(caller) {
                val work = async { AnimeRuleEngine { started.complete(Unit); release.await(); html }.search(AnimeRule.parse(xpathRule()), "test") }
                started.await()
                release.complete(Unit)
                // 搜索恢复后立即排队一个 UI 工作；CPU 解析不能占住同一线程。
                val heartbeat = async { "ui-ready" }
                assertEquals("ui-ready", heartbeat.await())
                work.await()
            }
            assertEquals(180, parsing.size)
            assertEquals("/show/180", parsing.last().source)
            val results = (1..12).map { index -> async {
                AnimeRuleEngine { delay(5); html }.search(AnimeRule.parse(xpathRule("source$index")), "test")
            } }.awaitAll()
            assertEquals(12, results.size)
            assertTrue(results.all { it.size == 180 })
        } finally { caller.close() }
    }
    private fun xpathRule(name: String = "fixture") = JSONObject().put("name",name).put("api","8")
        .put("baseURL","https://example.org/").put("searchURL","https://example.org/search?q=@keyword")
        .put("searchList","//ul[@id='search']/li").put("searchName","//a").put("searchResult","//a")
        .put("chapterRoads","//ul[@class='road']").put("chapterResult","//a")
    private fun apiRule(): JSONObject = xpathRule().put("searchMode","api").put("chapterMode","api")
        .put("searchApiConfig",JSONObject("""{"request":{"url":"https://example.org/api","method":"POST","bodyType":"json","body":{"search":"@keyword","limit":24}},"listPath":"$.records[*]","namePath":"$.title","sourcePath":"$.id"}"""))
        .put("chapterApiConfig",JSONObject("""{"request":{"url":"https://example.org/detail/@source"},"roadsPath":"$.roads[*]","roadNamePath":"$.name","episodesPath":"$.episodes[*]","episodeNamePath":"$.title","episodeUrlPath":"$.id","variables":{"video":"$.videoId"},"episodePage":{"url":"https://example.org/watch/@video/@episodeUrl","query":{"road":"@roadNumber","episode":"@episodeNumber"}}}"""))
    private val engine = AnimeRuleEngine { error("unit test must not call network") }

    @Test fun emptyXPathReturnsCurrentAnchorLikeKazumiAndPreservesSourceReference() {
        val rule = AnimeRule.parse(xpathRule().put("searchList","//a").put("searchName","").put("searchResult",""))
        val result = engine.parseSearch(rule,"<a href='/show/7'>来源独有动画</a>")
        assertEquals(listOf(AnimeSourceItem("来源独有动画","/show/7")),result)
    }

    @Test fun importPreservesOriginalFieldsAndDeduplicatesCaseInsensitiveNames() {
        val a = xpathRule("One").put("futureConfig",JSONObject().put("x",42))
        val b = xpathRule("ONE").put("version","2")
        val imported = importAnimeRules(JSONArray(listOf(a,b)).toString())
        assertEquals(1,imported.rules.size); assertEquals(1,imported.duplicates)
        assertEquals("2",imported.rules.single().version)
        assertEquals(42,importAnimeRules(a.toString()).rules.single().json.getJSONObject("futureConfig").getInt("x"))
    }
    @Test fun importSupportsStandardUrlSafeAndPercentEncodedShareLinks() {
        val raw = xpathRule("中文规则").toString().toByteArray(Charsets.UTF_8)
        for(payload in listOf(Base64.getEncoder().encodeToString(raw),Base64.getUrlEncoder().withoutPadding().encodeToString(raw))) {
            val encoded = java.net.URLEncoder.encode(payload,"UTF-8")
            assertEquals("中文规则",importAnimeRules("分享 kazumi://$encoded 结束").rules.single().name)
        }
        val wrapped = Base64.getEncoder().encodeToString(raw).chunked(40).joinToString("\n")
        assertEquals("中文规则",importAnimeRules("kazumi://$wrapped shared rule").rules.single().name)
    }
    @Test fun futureApiAndMalformedSelectorsAreReportedWithoutPartialSilentSuccess() {
        val parsed = importAnimeRules(JSONArray(listOf(xpathRule("bad").put("api","10"),xpathRule("good"))).toString())
        assertEquals(listOf("good"),parsed.rules.map { it.name }); assertEquals(1,parsed.failures.size)
        assertTrue(importAnimeRules(xpathRule().put("searchList","//*[").toString()).failures.isNotEmpty())
    }
    @Test fun kazumiApi9SourceTemplateAndCssStyleXPathOperatorsWorkEndToEnd() {
        val tvtLike = JSONObject(
            """
            {
              "api": "9",
              "name": "TvTFunFixture",
              "version": "1.3",
              "baseURL": "https://www.tvtfun.net",
              "searchMode": "api",
              "chapterMode": "xpath",
              "searchApiConfig": {
                "request": {"method": "GET", "url": "https://www.tvtfun.net/api/client/anime", "query": {"keyword": "@keyword"}},
                "listPath": "$.data.items[*]",
                "namePath": "$.name",
                "sourcePath": "$.slug",
                "sourceTemplate": "https://www.tvtfun.net/watch/@source/1"
              },
              "searchURL": "", "searchList": "", "searchName": "", "searchResult": "",
              "chapterRoads": "//ol[@class*='tvt-watch-episodes']",
              "chapterResult": "//li/a"
            }
            """.trimIndent(),
        )
        val rule = AnimeRule.parse(tvtLike)
        val items = engine.parseSearch(rule, """{"data":{"items":[{"name":"葬送的芙莉莲","slug":"frieren 01"}]}}""")
        assertEquals(listOf(AnimeSourceItem("葬送的芙莉莲", "https://www.tvtfun.net/watch/frieren%2001/1")), items)
        val roads = engine.parseChapters(
            rule,
            "<ol class='grid tvt-watch-episodes active'><li><a href='/watch/frieren/1'>第1集</a></li></ol>",
            items.single().source,
        )
        assertEquals(1, roads.size)
        assertEquals("https://www.tvtfun.net/watch/frieren/1", roads.single().episodes.single().url)
        // Missing @source in non-empty sourceTemplate must be rejected
        val invalidTemplate = JSONObject(tvtLike.toString()).apply {
            getJSONObject("searchApiConfig").put("sourceTemplate", "https://www.tvtfun.net/watch/static")
        }
        assertTrue(importAnimeRules(invalidTemplate.toString()).failures.isNotEmpty())
        // Additional CSS attribute operators (^=, $=, ~=)
        assertEquals("//div[starts-with(@id,'play')]", normalizeKazumiXPath("//div[@id^='play']"))
        assertEquals("//a[substring(@href,string-length(@href)-string-length('.html')+1)='.html']", normalizeKazumiXPath("//a[@href$='.html']"))
        assertEquals("//ul[contains(concat(' ',normalize-space(@class),' '),' active ')]", normalizeKazumiXPath("//ul[@class~='active']"))
    }
    @Test fun http403CloudflareOrAntiCrawlerResponseTriggersCaptchaChallenge() = runBlocking {
        val rule = AnimeRule.parse(xpathRule("cf-site").put("antiCrawlerConfig", JSONObject().put("enabled", true).put("captchaDetectType", 2).put("captchaDetectValue", "gate-answer")))
        val cfEngine = AnimeRuleEngine { throw AnimeHttpException(403, "番剧服务返回 HTTP 403", "<html></html>", cfMitigated = true) }
        assertThrows(AnimeCaptchaRequired::class.java) { runBlocking { cfEngine.search(rule, "test") } }
        val bodyEngine = AnimeRuleEngine { throw AnimeHttpException(503, "番剧服务返回 HTTP 503", "<form><input id='gate-answer'/></form>", cfMitigated = false) }
        assertThrows(AnimeCaptchaRequired::class.java) { runBlocking { bodyEngine.search(rule, "test") } }
        Unit
    }

    @Test fun chapterChallengeKeepsTheSourceAndDoesNotConvertOrdinaryRefusals() {
        val rule = AnimeRule.parse(xpathRule("cf-site").put("antiCrawlerConfig",
            JSONObject().put("enabled", true).put("captchaDetectType", 2).put("captchaDetectValue", "gate-answer")))
        val source = "/show/5/index.html"
        listOf(
            AnimeHttpException(403, "blocked", cfMitigated = true),
            AnimeHttpException(429, "blocked", "<form>gate-answer</form>"),
            AnimeHttpException(503, "blocked", "<div class='cf-turnstile'></div>"),
        ).forEach { response ->
            val caught = assertThrows(AnimeCaptchaRequired::class.java) {
                runBlocking { AnimeRuleEngine { throw response }.chapters(rule, source) }
            }
            assertSame(rule, caught.rule)
            assertEquals(AnimeChallengeAction.Chapters(source), caught.action)
            assertEquals("https://example.org/show/5/index.html", caught.request.url)
        }
        listOf(AnimeHttpException(403, "forbidden"), AnimeHttpException(404, "missing", "gate-answer")).forEach { response ->
            val plain = AnimeRuleEngine { throw response }
            assertSame(response, assertThrows(AnimeHttpException::class.java) { runBlocking { plain.search(rule, "test") } })
            assertSame(response, assertThrows(AnimeHttpException::class.java) { runBlocking { plain.chapters(rule, source) } })
        }
    }

    @Test fun verifiedApiReceivesOnlyOneCompleteJsonResponse() {
        val rule = AnimeRule.parse(apiRule())
        val search = AnimeCaptchaRequired(rule, engine.searchRequest(rule, "test"), AnimeChallengeAction.Search("test"))
        val chapters = AnimeCaptchaRequired(rule, engine.chapterRequest(rule, "12"), AnimeChallengeAction.Chapters("12"))
        val raw = """{"records":[{"title":"番剧","id":12}]}"""
        val found = runBlocking { engine.resumeVerified(search, raw) } as AnimeVerifiedResult.Search
        assertEquals(listOf(AnimeSourceItem("番剧", "12", rule.key)), found.items)
        val body = """{"videoId":99,"roads":[{"name":"线路","episodes":[{"title":"第一集","id":5}]}]}"""
        val verified = runBlocking { engine.resumeVerified(chapters, body) } as AnimeVerifiedResult.Chapters
        assertEquals(engine.parseChapters(rule, body, "12"), verified.roads)
        listOf("<html>验证页</html>", "{", "null", "$raw trailing").forEach { invalid ->
            for (challenge in listOf(search, chapters)) {
                val error = assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { engine.resumeVerified(challenge, invalid) }
                }
                assertEquals("验证结果不是规则需要的 JSON 数据", error.message)
            }
        }
    }
    @Test fun rulesMirrorRewritesOfficialRepositoryOnlyAndNormalizesIndexJson() {
        val officialIndex = "${KAZUMI_RULE_REPOSITORY}index.json"
        assertEquals("https://gh-proxy.org/$officialIndex", AnimeRulesMirror.GH_PROXY.rewrite(officialIndex))
        assertEquals("https://ghfast.top/$officialIndex", AnimeRulesMirror.GHFAST.rewrite(officialIndex))
        assertEquals("https://raw.gitcode.com/gh_mirrors/ka/KazumiRules/raw/main/index.json", AnimeRulesMirror.GITCODE.rewrite(officialIndex))
        assertEquals(officialIndex, AnimeRulesMirror.DIRECT.rewrite(officialIndex))
        assertEquals("https://custom.example/rules/index.json", AnimeRulesMirror.GH_PROXY.rewrite("https://custom.example/rules/index.json"))
        assertEquals(KAZUMI_RULE_REPOSITORY, normalizedRepository("${KAZUMI_RULE_REPOSITORY}index.json"))
        assertThrows(IllegalArgumentException::class.java) { normalizedRepository("https://github.com/Predidit/KazumiRules") }
        Unit
    }
    @Test fun smartBatchUpdateOnlyDownloadsNewerCatalogRules() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/rules/").toString()
            val ruleA = xpathRule("Alpha").put("version", "2.0")
            server.enqueue(MockResponse().setBody("""[{"name":"Alpha","version":"2.0"},{"name":"Beta","version":"1.0"}]"""))
            server.enqueue(MockResponse().setBody(ruleA.toString()))
            val network = AnimeNetwork(OkHttpClient())
            val local = listOf(
                AnimeRule.parse(xpathRule("Alpha").put("version", "1.0")),
                AnimeRule.parse(xpathRule("Beta").put("version", "1.0")),
                AnimeRule.parse(xpathRule("CustomLocal").put("version", "1.0")),
            )
            val result = network.updateAllRules(base, local)
            assertEquals(1, result.updatedRules.size)
            assertEquals("2.0", result.updatedRules.single().version)
            assertEquals(1, result.upToDateCount)
            assertEquals(1, result.notInCatalogCount)
            assertTrue(result.failures.isEmpty())
            assertEquals(2, server.requestCount) // index.json + Alpha.json only!
        } finally { server.shutdown() }
    }
    @Test fun hostProxyRoutingReflectsRuleModeCustomRulesAndBrowserBypass() {
        val customRule = com.kiyori.platform.network.KiyoriNetworkProxyRule(
            id = "r1",
            pattern = "tvtfun.net",
            mode = com.kiyori.platform.network.KiyoriNetworkRuleMode.PROXY,
            type = com.kiyori.platform.network.KiyoriNetworkRuleType.DOMAIN_SUFFIX,
        )
        val snapshot = AnimeProxySnapshot(
            enabled = true,
            mode = com.kiyori.platform.network.KiyoriNetworkConnectionMode.RULE,
            hasUsableSubscription = true,
            customRules = listOf(customRule),
            browserDirectDomains = setOf("agedm.vip"),
        )
        assertEquals(AnimeHostProxyRouting.CUSTOM_PROXY, resolveAnimeHostProxyRouting("www.tvtfun.net", snapshot))
        assertEquals(AnimeHostProxyRouting.BROWSER_DIRECT, resolveAnimeHostProxyRouting("www.agedm.vip", snapshot))
        assertEquals(AnimeHostProxyRouting.SUBSCRIPTION_RULE, resolveAnimeHostProxyRouting("ani.girigirilove.com", snapshot))
        assertEquals(AnimeHostProxyRouting.SYSTEM_ROUTE, resolveAnimeHostProxyRouting("www.tvtfun.net", snapshot.copy(externalActive = true)))
    }
    @Test fun jsoupToW3CDocumentAvoidsAndroidHarmonySetUserDataCrashAndHandlesMalformedHtml() {
        val raw = """<!DOCTYPE html><html lang="zh"><head><title>t</title></head><body><!-- comment --><div class="search" @click="go()" :data-x="1" 123="bad"><ul class="list"><li><a href="/show/1">葬送的芙莉莲&#x0001;</a></li></ul></div></body></html>"""
        val realDoc = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }.newDocumentBuilder().newDocument()
        // 模拟 Android Apache Harmony DocumentImpl.setUserData() 在 Document 节点上触发 NPE
        val harmonyGuard = java.lang.reflect.Proxy.newProxyInstance(
            org.w3c.dom.Document::class.java.classLoader,
            arrayOf(org.w3c.dom.Document::class.java),
        ) { _, method, args ->
            if (method.name == "setUserData") throw NullPointerException("DocumentImpl.getUserDataMap on null")
            method.invoke(realDoc, *(args ?: emptyArray()))
        } as org.w3c.dom.Document
        val converted = jsoupToW3CDocument(org.jsoup.Jsoup.parse(raw)) { harmonyGuard }
        assertNotNull(converted.documentElement)
        val rule = AnimeRule.parse(xpathRule("mxdm-like").put("searchList", "//div[contains(@class, 'search')]/ul/li"))
        val items = engine.parseSearch(rule, raw)
        assertEquals(listOf(AnimeSourceItem("葬送的芙莉莲", "/show/1")), items)
    }
    @Test fun relativeXPathNormalizesUnionLeadingSlashForEzdmwStyleRules() {
        val expr = "/self::*[@class='line_button_ban']/following-sibling::a[@class='circuit_switch_ban'] | /self::*[@class='line_button1']/following-sibling::a[@class='circuit_switch1']"
        assertEquals(
            "./self::*[@class='line_button_ban']/following-sibling::a[@class='circuit_switch_ban'] | ./self::*[@class='line_button1']/following-sibling::a[@class='circuit_switch1']",
            normalizeRelativeXPath(expr, isDocument = false),
        )
        val ezRule = AnimeRule.parse(
            xpathRule("ezdmw-like")
                .put("chapterRoads", "//section[@class='anthology'][1]/div[contains(@class,'line_button')]")
                .put("chapterResult", expr),
        )
        val html = """<section class="anthology"><div class="line_button1">线路1</div><a class="circuit_switch1" href="/play/1">第1集</a><a class="circuit_switch1" href="/play/2">第2集</a></section>"""
        val roads = engine.parseChapters(ezRule, html, "/detail/1")
        assertEquals(1, roads.size)
        assertEquals(listOf("第1集", "第2集"), roads.single().episodes.map { it.name })
    }
    @Test fun malformedHtmlAndRelativeXPathKeepRoadBoundaries() {
        val rule = AnimeRule.parse(xpathRule())
        val search = engine.parseSearch(rule,"<ul id=search><li><a href='/a'>第一部</a><li><a href='/b'>第二部</a></ul>")
        assertEquals(listOf("第一部","第二部"),search.map { it.name })
        val roads = engine.parseChapters(rule,"<ul class=road><li><a href='/1'>第 1 集</a></ul><ul class=road><a href='//cdn.example.org/2.m3u8'>第二集</a></ul>","/a")
        assertEquals(2,roads.size); assertEquals(1,roads[0].episodes.size)
        assertEquals("https://cdn.example.org/2.m3u8",roads[1].episodes.single().url)
    }
    @Test fun apiNumericSourceAndNestedEpisodePageTemplatesMatchKazumiApi8() {
        val rule = AnimeRule.parse(apiRule())
        assertEquals("12",engine.parseSearch(rule,"""{"records":[{"title":"番剧","id":12}]}""").single().source)
        val roads = engine.parseChapters(rule,"""{"videoId":99,"roads":[{"name":"线路A","episodes":[{"title":"第一集","id":5}]},{"name":"线路B","episodes":[{"title":"第一集","id":9}]}]}""","12")
        assertEquals("https://example.org/watch/99/9?road=2&episode=1",roads[1].episodes.single().url)
    }
    @Test fun delimitedChapterDataKeepsQueryAndFieldSeparatorInUrl() {
        val config = JSONObject("""{"request":{"url":"https://example.org/detail/@source"},"format":"delimited","roadNamesPath":"$.names","roadEpisodesPath":"$.urls"}""")
        val rule = AnimeRule.parse(apiRule().put("chapterApiConfig",config))
        val raw = JSONObject().put("names","A\$\$\$B").put("urls","第一集\$https://cdn.example.org/a.mp4?q=\$value#第二集\$/2\$\$\$第三集\$/3")
        val roads = engine.parseChapters(rule,raw.toString(),"12")
        assertEquals(2,roads.size); assertEquals("https://cdn.example.org/a.mp4?q=\$value",roads[0].episodes[0].url)
    }
    @Test fun networkDiagnosticsDistinguishProxyCompatibleTlsClosureFromCertificateAndTimeoutFailures() {
        val closure = javax.net.ssl.SSLHandshakeException("connection closed").apply { initCause(java.io.EOFException("connection closed")) }
        assertTrue(animeNetworkFailureReason(closure).contains("代理出站"))
        val certificate = javax.net.ssl.SSLHandshakeException("certificate").apply { initCause(java.security.cert.CertificateException("untrusted")) }
        assertEquals("TLS 证书校验失败", animeNetworkFailureReason(certificate))
        assertEquals("连接超时", animeNetworkFailureReason(java.io.IOException("wrapped", java.net.SocketTimeoutException())))
        assertEquals("域名无法解析", animeNetworkFailureReason(java.net.UnknownHostException()))
        assertEquals("无法建立连接", animeNetworkFailureReason(java.net.ConnectException()))
    }

    @Test fun bundledGiriRulePreservesDuplicateNamesAndAllEpisodeGroups() {
        val file = sequenceOf(java.io.File("src/main/assets"), java.io.File("apps/android/src/main/assets"))
            .map { java.io.File(it, "anime/kazumi-rules/giriGiriLove.json") }.first { it.isFile }
        val rule = AnimeRule.parse(JSONObject(file.readText()))
        val raw = JSONObject().put("info", JSONObject().put("vod_play_from", "chs\$\$\$chs\$\$\$cht")
            .put("vod_play_url", "第一集\$https://media.example.org/one.m3u8#第二集\$https://media.example.org/two.m3u8" +
                "\$\$\$另一第一集\$https://media.example.org/other.m3u8\$\$\$繁体第一集\$https://media.example.org/traditional.m3u8"))
        val roads = engine.parseChapters(rule, raw.toString(), "7")
        assertEquals(listOf("chs", "chs", "cht"), roads.map { it.name })
        assertEquals(listOf(2, 1, 1), roads.map { it.episodes.size })
        assertEquals("https://media.example.org/other.m3u8",
            okhttp3.HttpUrl.Companion.run { roads[1].episodes.single().url.toHttpUrl() }.queryParameter("url"))
    }

    @Test fun apiTemplatePreservesJsonValueTypesAndEncodesUrlOnce() {
        val rule = AnimeRule.parse(apiRule())
        val request = engine.searchRequest(rule,"空 格&")
        val body = request.body as JSONObject
        assertEquals("空 格&",body.getString("search")); assertEquals(24,body.getInt("limit"))
        assertEquals("https://example.org/12%2Fa",animeTemplate("https://example.org/@source",mapOf("source" to "12/a"),true))
        assertThrows(IllegalArgumentException::class.java) { animeJsonPath(JSONObject(),"$..items") }
        assertThrows(IllegalArgumentException::class.java) { animeTemplate("@missing",emptyMap()) }
    }
    @Test fun legacyPostMovesQueryIntoFormBody() {
        val request = engine.searchRequest(AnimeRule.parse(xpathRule().put("usePost",true)),"空 格")
        assertEquals("POST",request.method); assertEquals("https://example.org/search",request.url)
        assertEquals("空 格",(request.body as JSONObject).getString("q"))
    }
    @Test fun captchaDetectionProducesActionableChallengeInsteadOfEmptyResults() {
        val rule = AnimeRule.parse(xpathRule().put("antiCrawlerConfig",JSONObject().put("enabled",true).put("captchaDetectType",2).put("captchaDetectValue","验证页面")))
        val challenge = assertThrows(AnimeCaptchaRequired::class.java) { engine.parseSearch(rule,"验证页面") }
        assertEquals(rule.name,challenge.rule.name)
    }
    @Test fun backupsMergeNewestFactsAndKeepPerEpisodeProgressWithoutCredentials() {
        val subject = AnimeSubject(12,"番剧")
        val history = AnimeHistoryEntry(subject,"fixture","/s",0,0,"第一集",position = 50.0,updated = 10)
        val local = AnimeLibraryState(rules = listOf(AnimeRule.parse(xpathRule())),library = listOf(AnimeLibraryEntry(subject,"在看",20)),history = listOf(history),loading = false)
        val remote = AnimeLibraryState(library = listOf(AnimeLibraryEntry(subject,"看过",10)),history = listOf(history.copy(position = 60.0,updated = 20),history.copy(episode = 1,updated = 30)),loading = false)
        val merged = mergeAnimeLibraries(local,remote)
        assertEquals("在看",merged.library.single().status); assertEquals(2,merged.history.size)
        val restored = AnimeRepository.decode(AnimeRepository.encode(merged))
        assertEquals(60.0,restored.history.single { it.episode == 0 }.position,0.001)
        assertFalse(AnimeRepository.encode(merged).contains("password"))
    }
    @Test fun bangumiNextAndLegacyNamesAreProjectedCorrectly() {
        assertEquals("中文名",AnimeSubject.parse(JSONObject("""{"id":1,"name":"原名","nameCN":"中文名"}""")).name)
        assertEquals("中文名",AnimeSubject.parse(JSONObject("""{"id":1,"name":"原名","name_cn":"中文名"}""")).name)
    }
    @Test fun remoteOnlyLegacyRulesKeepDisabledStateDuringMerge() {
        val remote = AnimeLibraryState(rules = listOf(AnimeRule.parse(xpathRule())),disabled = setOf("fixture"),loading = false)
        val merged = mergeAnimeLibraries(AnimeLibraryState(loading = false),remote)
        assertEquals(setOf("fixture"),merged.disabled)
        assertEquals(setOf("fixture"),AnimeRepository.decode(AnimeRepository.encode(merged)).disabled)
        val updated = merged.copy(disabled = emptySet(),ruleUpdated = mapOf("fixture" to 30))
        assertTrue(mergeAnimeLibraries(updated,remote).disabled.isEmpty())
    }
    @Test fun duplicateRulesAndOversizedMergedCatalogsAreRejected() {
        val backup = JSONObject(AnimeRepository.encode(AnimeLibraryState(loading = false)))
            .put("rules",JSONArray(listOf(xpathRule("One"),xpathRule("ONE"))))
        assertThrows(IllegalArgumentException::class.java) { AnimeRepository.decode(backup.toString()) }
        val rules = (0..500).map { AnimeRule.parse(xpathRule("rule$it")) }
        assertThrows(IllegalArgumentException::class.java) {
            mergeAnimeLibraries(AnimeLibraryState(rules = rules.take(300)),AnimeLibraryState(rules = rules.drop(300)))
        }
    }
    @Test fun importRejectsBrokenCaptchaAndEmptyChapterSeparators() {
        val captcha = xpathRule().put("antiCrawlerConfig",JSONObject().put("enabled",true).put("captchaDetectValue","//*["))
        assertTrue(importAnimeRules(captcha.toString()).failures.isNotEmpty())
        val config = JSONObject("""{"request":{"url":"https://example.org/detail"},"format":"delimited","roadNamesPath":"$.names","roadEpisodesPath":"$.urls","fieldSeparator":""}""")
        assertTrue(importAnimeRules(apiRule().put("chapterApiConfig",config).toString()).failures.isNotEmpty())
    }
    @Test fun jsonPathQuotedFieldsDecodeEscapesAndKeepBracketInName() {
        val json = JSONObject().put("a'b]c",7)
        assertEquals(listOf(7),animeJsonPath(json,"$['a\\'b]c']"))
    }
    @Test fun duplicateSearchRowsDoNotProduceDuplicateUiKeys() {
        val rule = AnimeRule.parse(xpathRule())
        val html = "<ul id=search><li><a href=/a>番剧</a></li><li><a href=/a>番剧</a></li></ul>"
        assertEquals(1,engine.parseSearch(rule,html).size)
    }
    @Test fun mediaHeadersPreserveCapturedIframeRefererWithoutCaseDuplicates() {
        val headers = animeMediaHeaders(mapOf("User-Agent" to "rule-agent","Referer" to "https://site.example/"),
            mapOf("user-agent" to "captured-agent","referer" to "https://iframe.example/watch","Cookie" to "fixture=1"))
        assertEquals(3,headers.size)
        assertEquals("https://iframe.example/watch",headers["referer"])
        assertEquals("captured-agent",headers["user-agent"])
    }
    @Test fun weekdayFilteringKeepsRawPaginationEvenWhenNoRowsMatch() = runBlocking {
        val raw = """{"total":48,"data":[{"id":1,"name":"周二番剧","date":"2026-10-06"},{"id":2,"name":"周日番剧","airtime":{"date":"2026-10-11"}}]}"""
        val network = AnimeNetwork(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(raw.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val monday = network.search("",offset = 24,weekday = 1)
        assertTrue(monday.subjects.isEmpty()); assertEquals(26,monday.nextOffset); assertEquals(48,monday.total)
        val sunday = network.search("",weekday = 7)
        assertEquals(2L,sunday.subjects.single().id); assertEquals(2,sunday.nextOffset)
        assertEquals("2026-10-05",AnimeSubject.parse(JSONObject("""{"id":3,"nameCN":"番剧","info":"2026年10月5日 / 制作"}""")).date)
    }
    @Test fun emptySearchPageStopsFurtherPagination() = runBlocking {
        val network = AnimeNetwork(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"total":48,"data":[]}""".toResponseBody("application/json".toMediaType())).build()
        }.build())
        assertEquals(48,network.search("",offset = 24).nextOffset)
        assertEquals(48,network.trends(24).nextOffset)
    }
    @Test fun indexMonthsUseRealPremiereMonthAndKeepRawOffsetsForAllYears() = runBlocking {
        val bodies = mutableListOf<JSONObject>()
        val raw = """{"total":48,"data":[{"id":1,"name":"十二月","date":"2025-12-15"},{"id":2,"name":"二月","date":"2026-02-01"},{"id":3,"name":"三月","date":"2026-03-01"}]}"""
        val network = AnimeNetwork(OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer(); chain.request().body!!.writeTo(buffer); bodies += JSONObject(buffer.readUtf8())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(raw.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val february = network.search("",months = setOf(2),offset = 24)
        assertEquals(listOf(2L),february.subjects.map { it.id }); assertEquals(27,february.nextOffset)
        assertFalse(bodies.last().getJSONObject("filter").has("air_date"))
        network.search("",year = 2026,months = setOf(2))
        assertEquals(listOf(">=2026-02-01","<2026-03-01"),(bodies.last().getJSONObject("filter").getJSONArray("air_date")).let { (0 until it.length()).map(it::getString) })
        assertThrows(IllegalArgumentException::class.java) { runBlocking { network.search("",months = setOf(13)) } }
        Unit
    }
    @Test fun indexCombinesTagsAndUnionsMonthAndWeekdayConditions() = runBlocking {
        var body = JSONObject()
        val raw = """{"total":72,"data":[{"id":1,"name":"去年十二月","date":"2025-12-01"},{"id":2,"name":"六月周日","date":"2026-06-07"},{"id":3,"name":"十二月周一","date":"2026-12-07"},{"id":4,"name":"六月周二","date":"2026-06-02"},{"id":5,"name":"三月周日","date":"2026-03-01"}]}"""
        val network = AnimeNetwork(OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer(); chain.request().body!!.writeTo(buffer); body = JSONObject(buffer.readUtf8())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(raw.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val result = network.search("",year = 2026,tags = listOf("日常","原创"),months = setOf(6,12),weekdays = setOf(1,7),offset = 24)
        assertEquals(listOf(2L,3L),result.subjects.map { it.id }); assertEquals(29,result.nextOffset)
        assertEquals(listOf("日常","原创"),body.getJSONObject("filter").getJSONArray("tag").let { a -> (0 until a.length()).map(a::getString) })
        assertEquals(listOf(">=2026-06-01","<2027-01-01"),body.getJSONObject("filter").getJSONArray("air_date").let { a -> (0 until a.length()).map(a::getString) })
    }
    @Test fun deletionMarkersPreventBackupsFromResurrectingRemovedFacts() {
        val subject = AnimeSubject(1,"番剧")
        val history = AnimeHistoryEntry(subject,"fixture","/s",0,0,"第一集",updated = 10)
        val remote = AnimeLibraryState(rules = listOf(AnimeRule.parse(xpathRule())),library = listOf(AnimeLibraryEntry(subject,"在看",10)),history = listOf(history),loading = false)
        val local = AnimeLibraryState(loading = false,deletedRules = mapOf("fixture" to 20),deletedCollections = mapOf(1L to 20),deletedHistory = mapOf(history.identity to 20))
        val merged = mergeAnimeLibraries(AnimeRepository.decode(AnimeRepository.encode(local)),remote)
        assertTrue(merged.rules.isEmpty()); assertTrue(merged.library.isEmpty()); assertTrue(merged.history.isEmpty())
    }
    @Test fun legacyIframeMediaExtractionKeepsEncodedSignedQuery() {
        val media = "https://cdn.example.org/a.m3u8?sign=abc%2Fdef&expiry=42"
        val iframe = "https://example.org/player?url=" + java.net.URLEncoder.encode(media,"UTF-8")
        assertEquals(media,animeLegacyMediaUrl(iframe))
        assertNull(animeLegacyMediaUrl("https://example.org/player?url=javascript:alert(1)"))
    }
    @Test fun officialSingleRoadBareSelectorMatchesCurrentRootExactlyOnce() {
        val rule = AnimeRule.parse(xpathRule().put("chapterRoads","//"))
        val roads = engine.parseChapters(rule,"<div><a href='/1'>第一集</a></div><div><a href='/2'>第二集</a></div>","/s")
        assertEquals(1,roads.size)
        assertEquals(listOf("第一集","第二集"),roads.single().episodes.map { it.name })
        assertEquals("//",rule.json.getString("chapterRoads"))
    }
    @Test fun credentialedRequestsDoNotFollowRedirectsAndCancellationCancelsCall() = runBlocking {
        val server = MockWebServer(); server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location",server.url("/other")))
            val network = AnimeNetwork(OkHttpClient())
            try { network.request(AnimeRuleRequest(server.url("/search").toString(),headers = mapOf("Cookie" to "fixture=1"))); fail("redirect must be visible") }
            catch(e: IllegalStateException) { assertTrue(e.message.orEmpty().contains("302")) }
            assertEquals(1,server.requestCount)
            server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
            val pending = launch { network.get(server.url("/slow").toString()) }
            delay(150); pending.cancelAndJoin(); assertTrue(pending.isCancelled)
        } finally { server.shutdown() }
    }
}
