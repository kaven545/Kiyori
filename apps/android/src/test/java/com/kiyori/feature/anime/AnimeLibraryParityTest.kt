package com.kiyori.feature.anime

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AnimeLibraryParityTest {
    @Test fun selectedBackupDoesNotEraseUnselectedLocalFactsOrDeletedShieldRules() {
        val entry = AnimeLibraryEntry(AnimeSubject(1,"番剧"),"在看",10)
        val local = AnimeLibraryState(library = listOf(entry),searches = mapOf("local" to 10))
        val incoming = AnimeLibraryState(library = listOf(entry.copy(status = "看过",updated = 20)),searches = mapOf("remote" to 20))
        val selected = selectAnimeBackup(incoming,AnimeBackupSelection(collections = false,history = false,rules = false,searches = true))
        val merged = mergeAnimeLibraries(local,selected)
        assertEquals("在看",merged.library.single().status); assertEquals(setOf("local","remote"),merged.searches.keys)
        val before = mapOf("spam" to com.kiyori.runtime.player.PlayerShieldEntry(10,false))
        val deleted = mapOf("spam" to com.kiyori.runtime.player.PlayerShieldEntry(20,true),"other" to com.kiyori.runtime.player.PlayerShieldEntry(30,false))
        val words = com.kiyori.runtime.player.mergePlayerShieldEntries(before,deleted)
        assertEquals("other",com.kiyori.runtime.player.projectPlayerShieldWords(words))
        assertEquals(words,com.kiyori.runtime.player.decodePlayerShieldEntries(com.kiyori.runtime.player.encodePlayerShieldEntries(words)))
        assertEquals(words,com.kiyori.runtime.player.mergePlayerShieldEntries(words,before))
    }
    @Test fun syncConflictPrioritiesPreserveBothSidesUniqueItemsAndResolveSharedStatus() {
        fun entry(id: Long,status: String,time: Long) = AnimeLibraryEntry(AnimeSubject(id,"番剧$id"),status,time)
        val local = listOf(entry(1,"在看",10),entry(2,"想看",20))
        val remote = listOf(entry(1,"看过",30),entry(3,"看过",40))
        val here = planAnimeBangumiSync(local,remote,AnimeSyncPriority.LOCAL)
        assertEquals(listOf(1L,2L),here.uploads.map { it.subject.id }); assertEquals(listOf(3L),here.localUpdates.map { it.subject.id })
        val there = planAnimeBangumiSync(local,remote,AnimeSyncPriority.REMOTE)
        assertEquals(listOf(2L),there.uploads.map { it.subject.id }); assertEquals(listOf(1L,3L),there.localUpdates.map { it.subject.id })
        assertEquals(there,planAnimeBangumiSync(local,remote,AnimeSyncPriority.TIME))
        val tie = planAnimeBangumiSync(local.map { it.copy(updated = 30) },remote,AnimeSyncPriority.TIME)
        assertEquals("在看",tie.uploads.first().status)
    }
    @Test fun localDownloadsAndPreferencesNeverTravelThroughBackupOrRemoteRestore() {
        val entry = AnimeHistoryEntry(AnimeSubject(1,"番剧"),"rule","https://source.test/1",2,4,"第5集")
        val local = AnimeLibraryState(downloads = mapOf("task-a" to entry),
            collectionPreferences = AnimeCollectionPreferences("看过","评分最高",true),privateMode = true)
        val disk = AnimeRepository.decode(AnimeRepository.encode(local,true))
        assertEquals(local.downloads,disk.downloads); assertEquals(local.collectionPreferences,disk.collectionPreferences)
        val backup = AnimeRepository.decode(AnimeRepository.encode(local))
        assertTrue(backup.downloads.isEmpty()); assertEquals(AnimeCollectionPreferences(),backup.collectionPreferences)
        val remote = AnimeLibraryState(downloads = mapOf("foreign-task" to entry),collectionPreferences = AnimeCollectionPreferences("想看"))
        val restored = mergeAnimeLibraries(local,remote)
        assertEquals(local.downloads,restored.downloads); assertEquals(local.collectionPreferences,restored.collectionPreferences)
        assertTrue(restored.privateMode)
    }
    @Test fun deletingAllAliasesSurvivesMergeAndCustomNamesMatchLibraryQuery() {
        val subject = AnimeSubject(1,"番剧",aliases = listOf("原别名"))
        val older = AnimeLibraryState(aliases = mapOf(1L to AnimeAliasEntry(listOf("custom name"),10)))
        assertTrue(older.searchSubject(subject).matchesAnimeQuery("custom name"))
        val newer = AnimeLibraryState(aliases = mapOf(1L to AnimeAliasEntry(emptyList(),20)))
        val merged = mergeAnimeLibraries(older,newer)
        assertTrue(merged.subjectAliases(subject).isEmpty())
        assertFalse(merged.searchSubject(subject).matchesAnimeQuery("原别名"))
        assertEquals(merged.aliases,AnimeRepository.decode(AnimeRepository.encode(merged)).aliases)
    }
    @Test fun collectionSortUsesStableTimestampAndIdentityTieBreaks() {
        val entries = listOf(AnimeLibraryEntry(AnimeSubject(3,"SAME",score = 8.0),"在看",10),
            AnimeLibraryEntry(AnimeSubject(2,"same",score = 8.0),"在看",10),AnimeLibraryEntry(AnimeSubject(1,"Same",score = 8.0),"在看",20))
        for(sort in listOf("番剧名称","评分最高","最近变更")) assertEquals(listOf(1L,2L,3L),sortedAnimeCollection(entries,sort).map { it.subject.id })
    }
    @Test fun newFieldsRoundTripAndOldBackupDoesNotClearRemoteReview() {
        val subject = AnimeSubject(1,"中文名",originalName = "Japanese",aliases = listOf("别名"))
        val review = AnimeReview(9,"吐槽",listOf("奇幻"),true)
        val state = AnimeLibraryState(library = listOf(AnimeLibraryEntry(subject,"看过",20,review)),searches = mapOf("芙莉莲" to 10),privateMode = true)
        val restored = AnimeRepository.decode(AnimeRepository.encode(state,true))
        assertEquals(review,restored.library.single().review); assertTrue(restored.privateMode)
        assertEquals(subject.aliases,restored.library.single().subject.aliases)
        assertFalse(AnimeRepository.encode(state).contains("privateMode"))
        val old = AnimeLibraryState(library = listOf(AnimeLibraryEntry(subject,"在看",10)))
        assertEquals(review,mergeAnimeLibraries(state,old).library.single().review)
    }
    @Test fun searchDeletionSurvivesMergeAndBoundedHistoryUsesNewestTimestamp() {
        val local = AnimeLibraryState(searches = (1..15).associate { "word$it" to it.toLong() },privateMode = true)
        val remote = AnimeLibraryState(searches = mapOf("word15" to 15,"word16" to 16),deletedSearches = mapOf("word15" to 20))
        val merged = mergeAnimeLibraries(local,remote)
        assertEquals(10,merged.searches.size); assertFalse("word15" in merged.searches)
        assertTrue("word16" in merged.searches); assertTrue(merged.privateMode)
        assertFalse("word15" in mergeAnimeLibraries(merged,local).searches)
    }
    @Test fun aliasesAndMultiTermCollectionSearchUseAllTerms() {
        val subject = AnimeSubject.parse(JSONObject("""{"id":1,"name":"Japanese","name_cn":"中文","infobox":[{"key":"别名","value":[{"v":"Fantasy Quest"}]}]}"""))
        assertTrue(subject.matchesAnimeQuery("fantasy quest")); assertFalse(subject.matchesAnimeQuery("fantasy unknown"))
        assertEquals(listOf("Fantasy Quest"),subject.aliases)
    }
    @Test fun advancedSearchPreservesKeywordAndBuildsValidatedFilters() {
        val query = parseAnimeSearchQuery("葬送 tag:奇幻 tag:治愈 season:2026Q1 score:8..10 rank:1..100 weekday:1,7 sort:score","","heat",0,0,0)
        assertEquals("葬送",query.keyword); assertEquals("score",query.sort)
        assertEquals(setOf(1,7),query.weekdays)
        assertEquals(">=2025-12-01",query.filter.getJSONArray("air_date").getString(0))
        assertEquals("<2026-03-01",query.filter.getJSONArray("air_date").getString(1))
        assertEquals(2,query.filter.getJSONArray("tag").length())
        for(value in listOf("score:11..12","rank:5..1","weekday:8","season:2026Q9","date:2026-04-01..2026-01-01"))
            assertThrows(Exception::class.java) { parseAnimeSearchQuery(value,"","heat",0,0,0) }
    }
    @Test fun ruleVersionsNeverDowngradeAndCompareDottedSegments() {
        assertTrue(isAnimeRuleNewer("1.9","1.10")); assertFalse(isAnimeRuleNewer("1.10","1.9"))
        assertFalse(isAnimeRuleNewer("1","1.0")); assertTrue(isAnimeRuleNewer("1.0","1.0.1"))
    }
    @Test fun absentLocalReviewDoesNotSendFieldsThatClearRemoteReview() {
        val plain = AnimeLibraryEntry(AnimeSubject(1,"番剧"),"在看",0)
        val payload = animeCollectionPayload(plain)
        assertEquals(3,payload.getInt("type")); assertFalse(payload.has("rate")); assertFalse(payload.has("tags"))
        val reviewed = animeCollectionPayload(plain.copy(review = AnimeReview(0,"",emptyList(),true)))
        assertTrue(reviewed.has("rate")); assertEquals(0,reviewed.getJSONArray("tags").length())
    }
    @Test fun publishUsesExactSubjectAndExplicitFieldsAndHandles204() = runBlocking {
        var actual: okhttp3.Request? = null
        val network = AnimeNetwork(OkHttpClient.Builder().addInterceptor { chain ->
            actual = chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(204).message("No Content")
                .body("".toResponseBody("application/json".toMediaType())).build()
        }.build())
        publishAnimeReview(network,"test-token",AnimeLibraryEntry(AnimeSubject(42,"番剧"),"看过",0,AnimeReview(8,"测试",listOf("原创"))))
        val request = requireNotNull(actual)
        assertEquals("/v0/users/-/collections/42",request.url.encodedPath)
        assertEquals("POST",request.method)
        val buffer = okio.Buffer(); requireNotNull(request.body).writeTo(buffer)
        val body = JSONObject(buffer.readUtf8())
        assertEquals(8,body.getInt("rate")); assertEquals(2,body.getInt("type")); assertEquals("测试",body.getString("comment"))
    }
}
