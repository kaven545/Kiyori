package com.kiyori.runtime.player

import com.ai.assistance.operit.core.player.PlayerAudioOptions
import com.ai.assistance.operit.core.player.PlayerControlSettings
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.ai.assistance.operit.core.player.PlayerSubtitleStyle
import com.ai.assistance.operit.core.player.readPlayerAudioOptions
import com.ai.assistance.operit.core.player.readPlayerControlSettings
import com.ai.assistance.operit.core.player.readPlayerDanmakuSettings
import com.ai.assistance.operit.core.player.readPlayerSubtitleStyle
import com.ai.assistance.operit.core.player.runtime.toPlayerSettings
import com.ai.assistance.operit.core.player.runtime.toPlayerTrack
import com.ai.assistance.operit.core.player.runtime.toRuntimeConfig
import com.ai.assistance.operit.core.player.runtime.toRuntimeTrack
import com.ai.assistance.operit.core.player.toJson
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class PlayerCompanionPolicyTest {
    @Test fun xmlUsesColorFieldAndPreservesTextAndModes() {
        val result = parsePlayerDanmaku("""<?xml version="1.0"?><i><d p="2.5,4,25,255,0">底部 &amp; 字幕</d><d p="1,1,25,16711680,0">滚动</d><d p="3,7,25,0,0">代码不执行</d></i>""")
        assertEquals(2, result.size)
        assertEquals(1.0, result[0].seconds, 0.0)
        assertEquals(0xFF0000, result[0].color)
        assertEquals(255, result[1].color)
        assertEquals("底部 & 字幕", result[1].text)
        assertEquals(4, result[1].mode)
    }

    @Test fun jsonUsesDandanFieldOrderAndRejectsFailureResponse() {
        val result = parsePlayerDanmaku("""{"comments":[{"p":"0.25,5,65280,user","m":"顶部"},{"p":"NaN,1,1,user","m":"bad"}]}""")
        assertEquals(listOf(PlayerDanmakuEntry(0.25, 5, 65280, "顶部","user")), result)
        assertThrows(IllegalArgumentException::class.java) { parsePlayerDanmaku("""{"success":false,"comments":[]}""") }
    }

    @Test fun untrustedXmlCannotExpandExternalEntitiesOrAcceptHtml() {
        assertThrows(IllegalArgumentException::class.java) {
            parsePlayerDanmaku("""<!DOCTYPE i [<!ENTITY x SYSTEM "file:///private">]><i><d p="1,1,25,1">&x;</d></i>""")
        }
        assertThrows(IllegalArgumentException::class.java) { parsePlayerDanmaku("<html><body>login</body></html>") }
    }

    @Test fun seekingQueriesOnlyTheDestinationWindow() {
        val entries = (0..1000).map { PlayerDanmakuEntry(it.toDouble(), 1, 1, "$it") }
        assertEquals(492..500, playerDanmakuWindow(entries, 500.0, 8.0))
        assertEquals(2..10, playerDanmakuWindow(entries, 10.0, 8.0))
        assertTrue(playerDanmakuWindow(entries, -2.0, 8.0).isEmpty())
    }

    @Test fun duplicateWindowDoesNotEraseLaterCommentsAndFiltersAllTypes() {
        val entries = listOf(PlayerDanmakuEntry(0.0, 1, 1, "hello"), PlayerDanmakuEntry(3.0, 1, 1, "hello"),
            PlayerDanmakuEntry(5.1, 1, 1, "hello"), PlayerDanmakuEntry(6.0, 5, 1, "top"), PlayerDanmakuEntry(7.0, 4, 1, "SPAM"))
        val filtered = filterPlayerDanmaku(entries, PlayerDanmakuSettings(showTop = false, blockedWords = "spam"))
        assertEquals(listOf(0.0, 5.1), filtered.map { it.seconds })
        assertEquals(5, filterPlayerDanmaku(entries, PlayerDanmakuSettings(deduplicate = false)).size)
    }

    @Test fun occupiedLanesNeverOverlapAndBottomStartsAtLastLane() {
        val entries = listOf(PlayerDanmakuEntry(0.0, 4, 1, "bottom"), PlayerDanmakuEntry(0.0, 1, 1, "scroll"),
            PlayerDanmakuEntry(0.1, 5, 1, "crowded"), PlayerDanmakuEntry(8.2, 1, 1, "next"))
        val layout = layoutPlayerDanmaku(entries, 2, 8.0) { it.length.toFloat() }
        assertEquals(listOf(1, 0, 0), layout.map { it.lane })
        assertEquals(listOf("bottom", "scroll", "next"), layout.map { it.entry.text })
        layout.groupBy { it.lane }.values.forEach { lane -> lane.zipWithNext().forEach { (a, b) -> assertTrue(a.entry.seconds + a.lifetime < b.entry.seconds) } }
    }

    @Test fun sourceFiltersRespectDandanRelatedMarkersAndXml() {
        val raw = """{"comments":[{"p":"0,1,1,[BiliBili]","m":"bili"},{"p":"1,1,1,[Gamer]","m":"gamer"},{"p":"2,1,1,user","m":"dandan"}]}"""
        val entries = parsePlayerDanmaku(raw)
        assertEquals(listOf("gamer","dandan"),filterPlayerDanmaku(entries,PlayerDanmakuSettings(sourceBilibili = false)).map { it.text })
        assertEquals(listOf("bili"),filterPlayerDanmaku(entries,PlayerDanmakuSettings(sourceGamer = false,sourceDandan = false)).map { it.text })
        assertTrue(filterPlayerDanmaku(parsePlayerDanmaku("<i><d p='0,1,25,1'>xml</d></i>"),PlayerDanmakuSettings(sourceBilibili = false)).isEmpty())
    }

    @Test fun massiveModeUsesOccupiedLanesOnlyWhenNeededAndSpeedControlsMediaWindow() {
        val entries = (0..4).map { PlayerDanmakuEntry(it * .1,1,1,"$it") }
        assertEquals(2,layoutPlayerDanmaku(entries,2,8.0) { 20f }.size)
        assertEquals(5,layoutPlayerDanmaku(entries,2,8.0,true) { 20f }.size)
        assertEquals(8.0,playerDanmakuMediaDuration(PlayerDanmakuSettings(),2.0),0.0)
        assertEquals(16.0,playerDanmakuMediaDuration(PlayerDanmakuSettings(followSpeed = false),2.0),0.0)
        val value = PlayerDanmakuSettings(fontWeight = 900,borderSize = 4,showColor = false,massive = true,followSpeed = false,sourceGamer = false)
        assertEquals(value,readPlayerDanmakuSettings(value.toJson()))
        assertEquals(PlayerDanmakuSettings(),readPlayerDanmakuSettings("{}"))
    }

    @Test fun persistedPreferencesAndBinderProjectionRoundTrip() {
        val style = PlayerSubtitleStyle(position = 75, bold = true, overrideAss = true)
        val audio = PlayerAudioOptions("mono", true)
        val danmaku = PlayerDanmakuSettings(blockedWords = "first\nsecond", areaPercent = 75)
        val controls = PlayerControlSettings(introSeconds = 90, outroSeconds = 80, showClock = false)
        assertEquals(style, readPlayerSubtitleStyle(style.toJson()))
        assertEquals(audio, readPlayerAudioOptions(audio.toJson()))
        assertEquals(danmaku, readPlayerDanmakuSettings(danmaku.toJson()))
        assertEquals(controls, readPlayerControlSettings(controls.toJson()))
        val settings = PlayerSettings(subtitleStyle = style, audioOptions = audio)
        val projected = settings.toRuntimeConfig(emptyList()).toPlayerSettings()
        assertEquals(style, projected.subtitleStyle)
        assertEquals(audio, projected.audioOptions)
        val track = PlayerTrack(3, "中文", "zh", true, true, "ass")
        assertEquals(track, track.toRuntimeTrack().toPlayerTrack())
    }

    @Test fun invalidSettingsFailBeforeCrossingRuntimeBoundary() {
        assertThrows(IllegalArgumentException::class.java) { PlayerSubtitleStyle(position = 101) }
        assertThrows(IllegalArgumentException::class.java) { PlayerAudioOptions("arbitrary-filter") }
        assertThrows(IllegalArgumentException::class.java) { PlayerDanmakuSettings(durationSeconds = 0) }
        assertThrows(IllegalArgumentException::class.java) { PlayerControlSettings(introSeconds = -1) }
    }
}
