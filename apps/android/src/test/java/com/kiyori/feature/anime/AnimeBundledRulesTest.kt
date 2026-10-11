package com.kiyori.feature.anime

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AnimeBundledRulesTest {
    private fun bundle(): List<AnimeRule> {
        val directory = sequenceOf(File("src/main/assets/anime/kazumi-rules"),File("apps/android/src/main/assets/anime/kazumi-rules"))
            .first { it.isDirectory }
        val manifest = JSONObject(File(directory,"snapshot.json").readText())
        return manifest.getJSONArray("rules").animeObjects().map { entry ->
            val bytes = File(directory,entry.getString("file")).readBytes()
            assertEquals(entry.getString("sha256"),java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
            AnimeRule.parse(JSONObject(bytes.toString(Charsets.UTF_8)))
        }
    }
    @Test fun allBundledRulesParseAndCompileRequests() {
        val rules = bundle()
        assertEquals(86,rules.size)
        assertEquals(86,rules.map { it.key }.distinct().size)
        val engine = AnimeRuleEngine { error("no network in asset validation") }
        rules.forEach { rule ->
            assertTrue(engine.searchRequest(rule,"番剧").url.startsWith("http"))
            assertTrue(engine.chapterRequest(rule,"${rule.base.trimEnd('/')}/detail/1").url.startsWith("http"))
        }
    }
    @Test fun bundledInitializationPreservesEditsDisabledOrderAndTombstones() {
        val bundled = bundle()
        val edited = AnimeRule.parse(bundled[0].json.put("version","99.0"))
        val original = AnimeLibraryState(rules = listOf(edited),disabled = setOf(edited.key),deletedRules = mapOf(bundled[1].key to 1L),loading = false)
        val next = withBundledAnimeRules(original,bundled)
        assertSame(edited,next.rules.first())
        assertEquals(85,next.rules.size)
        assertTrue(edited.key in next.disabled)
        assertFalse(next.rules.any { it.key == bundled[1].key })
        assertEquals(next,withBundledAnimeRules(next,bundled))
    }
    @Test fun sourceIdentitySurvivesBackupAndStaysOutsideBangumiSync() {
        val rule = bundle().first()
        val subject = AnimeSourceItem("来源番剧","${rule.base.trimEnd('/')}/show/1",rule.key).subject(rule)
        assertTrue(subject.id < 0)
        assertEquals(subject,AnimeSubject.parse(subject.json()))
        val other = AnimeSourceItem(subject.name,subject.sourceUrl,rule.key).subject(bundle()[1])
        assertNotEquals(subject.id,other.id)
        val history = AnimeHistoryEntry(subject,rule.key,subject.sourceUrl,0,0,"第一集")
        val entry = AnimeLibraryEntry(subject,"在看",1)
        val decoded = AnimeRepository.decode(AnimeRepository.encode(AnimeLibraryState(rules = listOf(rule),history = listOf(history),library = listOf(entry),loading = false)))
        assertEquals(subject,decoded.history.single().subject)
        assertTrue(planAnimeBangumiSync(decoded.library,emptyList(),AnimeSyncPriority.LOCAL).uploads.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { AnimeSubject.parse(subject.json().put("sourceUrl","${rule.base}/different")) }
        assertThrows(IllegalArgumentException::class.java) { AnimeSubject.parse(JSONObject().put("id",-1).put("name","invalid")) }
        val apiSubject = AnimeSourceItem("API站点条目","1234",rule.key).subject(rule)
        assertEquals(apiSubject,AnimeSubject.parse(apiSubject.json()))
    }
}
