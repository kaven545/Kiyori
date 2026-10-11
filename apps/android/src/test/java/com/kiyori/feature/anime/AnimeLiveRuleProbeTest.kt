package com.kiyori.feature.anime

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** 显式开发者网络探针；普通测试离线跳过，不把不可达站点误报成解析成功。 */
class AnimeLiveRuleProbeTest {
    @Test fun parsedEpisodeCandidatesReturnActualMediaSamples() = runBlocking {
        assumeTrue(System.getenv("KIYORI_ANIME_LIVE_PROBE") == "1")
        val root = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .first { it.resolve("toolchains.json").toFile().exists() }
        val input=root.resolve("work/anime-live/kotlin-report.json").toFile()
        assumeTrue(input.exists())
        val network=AnimeNetwork(OkHttpClient.Builder().retryOnConnectionFailure(false).callTimeout(12,TimeUnit.SECONDS).build())
        val semaphore=Semaphore(4)
        val records=JSONArray(input.readText()).animeObjects().filter { it.has("episode") }.map { previous -> async(Dispatchers.IO) { semaphore.withPermit {
            val rule=AnimeRule.parse(JSONObject(root.resolve("apps/android/src/main/assets/anime/kazumi-rules/${previous.getString("file")}").toFile().readText()))
            val row=JSONObject().put("name",rule.name)
            try {
                val page=previous.getString("episode")
                val html=network.request(AnimeRuleRequest(page,headers=rule.headers))
                val candidates=animePlayerPageMediaCandidates(html,page)
                val probes=candidates.take(4).map { url ->
                    val probe=JSONObject().put("url",url)
                    try { probe.put("mime",network.verifyMedia(url,rule.headers+mapOf("Referer" to page))).put("status","media-sample-verified") }
                    catch(e: CancellationException) { throw e }
                    catch(e: Exception) { probe.put("status","rejected").put("error",e.message.orEmpty().take(160)) }
                    probe
                }
                row.put("candidates",JSONArray(probes)).put("status",if(candidates.isEmpty()) "dynamic-webview-required" else "probed")
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { row.put("status","error").put("error",e.message.orEmpty().take(160)) }
            row
        } } }.awaitAll()
        root.resolve("work/anime-live/kotlin-media-report.json").toFile().writeText(JSONArray(records).toString(2),Charsets.UTF_8)
        assertTrue("探针没有读取任何播放页",records.any { it.getString("status") != "error" })
        Unit
    }
    @Test fun frierenBundledRulesUseProductionRequestAndParsing() = runBlocking {
        assumeTrue(System.getenv("KIYORI_ANIME_LIVE_PROBE") == "1")
        val root = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .first { it.resolve("toolchains.json").toFile().exists() }
        val network = AnimeNetwork(OkHttpClient.Builder().retryOnConnectionFailure(false).callTimeout(18,TimeUnit.SECONDS).build())
        val engine = AnimeRuleEngine(network::request)
        val semaphore=Semaphore(8)
        val files=root.resolve("apps/android/src/main/assets/anime/kazumi-rules").toFile().listFiles()!!
            .filter { it.extension == "json" && it.name !in listOf("snapshot.json","index.json") }
        val records=files.map { file -> async(Dispatchers.IO) { semaphore.withPermit {
            val row=JSONObject().put("file",file.name)
            try {
                val rule=AnimeRule.parse(JSONObject(file.readText())); row.put("name",rule.name)
                val results=engine.search(rule,"葬送的芙莉莲")
                row.put("results",results.size).put("titles",JSONArray(results.map { it.name }))
                val choice=results.firstOrNull { it.name == "葬送的芙莉莲" } ?: results.firstOrNull()
                if(choice != null) {
                    val roads=engine.chapters(rule,choice.source)
                    row.put("roads",roads.size).put("episodes",roads.sumOf { it.episodes.size })
                    val ep=roads.firstOrNull()?.episodes?.firstOrNull()
                    if(ep != null) {
                        val raw=network.request(AnimeRuleRequest(ep.url,headers=rule.headers))
                        row.put("episode",ep.url).put("media",animePlayerPageMedia(raw,ep.url))
                    }
                }
                row.put("status","parsed")
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { row.put("status","error").put("error",e.message.orEmpty().take(200)) }
            row
        } } }.awaitAll()
        val output=root.resolve("work/anime-live/kotlin-report.json").toFile()
        requireNotNull(output.parentFile).mkdirs(); output.writeText(JSONArray(records).toString(2),Charsets.UTF_8)
        assertTrue("真实网络探针没有成功解析任何剧集，检查报告",records.any { it.optInt("episodes") > 0 })
        Unit
    }
}
