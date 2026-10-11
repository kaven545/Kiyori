package com.kiyori.feature.anime

import com.kiyori.runtime.player.*
import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.ai.assistance.operit.core.player.readPlayerDanmakuSettings
import com.ai.assistance.operit.core.player.toJson
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AnimePlayerParityTest {
    @Test fun officialDanmakuSignatureUsesEncodedPathWithoutQuery() {
        assertEquals("AL9viJxSxd1lxSQOb9+mp8e95tnjzOkPtzW2d2uUXRI=",playerDanmakuSignature("fixture","example","/api/v2/comment/1",123))
    }
    @Test fun danmakuEpisodeMappingChecksRealEpisodeIdsAndNeverUsesWrongEpisode() {
        val mapping = JSONObject("""{"success":true,"bangumi":{"animeId":123,"episodes":[{"episodeId":1230002}]}}""")
        assertEquals(1230002L,resolvePlayerAnimeDanmakuEpisode(mapping,2))
        assertThrows(IllegalArgumentException::class.java) { resolvePlayerAnimeDanmakuEpisode(mapping,1) }
        assertThrows(IllegalArgumentException::class.java) { resolvePlayerAnimeDanmakuEpisode(JSONObject("""{"success":false}"""),2) }
    }
    @Test fun regexShieldsAndLiteralWordsApplyWithoutTreatingLiteralDotsAsRegex() {
        val entries = listOf("ad1","adX","a.b","acb","SPAM").mapIndexed { index,text -> PlayerDanmakuEntry(index.toDouble(),1,0xffffff,text) }
        assertEquals(listOf("adX","acb"),filterPlayerDanmaku(entries,PlayerDanmakuSettings(blockedWords = "/^ad\\d$/\na.b\nspam")).map { it.text })
        assertThrows(IllegalArgumentException::class.java) { playerDanmakuShieldRules("/[bad/") }
        val settings = PlayerDanmakuSettings(chConvert = 2,lineSpacingPercent = 80)
        assertEquals(settings,readPlayerDanmakuSettings(settings.toJson()))
        assertEquals(40,readPlayerDanmakuSettings("{}").lineSpacingPercent)
    }
    @Test fun downloadGroupsSeparateSourcesRoadsAndKeepNumericalEpisodeOrder() {
        fun task(id: String) = BrowserDownloadTaskRecord.fromJson(JSONObject().put("id",id).put("session_id","anime:1").put("file_name","$id.mp4"))
        val first = AnimeHistoryEntry(AnimeSubject(1,"番剧"),"rule","source",0,0,"第一集")
        val state = AnimeLibraryState(downloads = mapOf("ep10" to first.copy(episode=9),"ep2" to first.copy(episode=1),"road2" to first.copy(road=1),"source2" to first.copy(source="other")))
        val groups = groupAnimeDownloads(listOf("ep10","ep2","road2","source2","old").map(::task),state)
        assertEquals(4,groups.size); assertEquals(listOf("ep2","ep10"),groups.first().tasks.map { it.id })
        assertEquals("旧下载（无集数关联）",groups.last().title)
    }
}
