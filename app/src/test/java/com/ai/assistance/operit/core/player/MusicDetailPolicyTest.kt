package com.ai.assistance.operit.core.player

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicDetailPolicyTest {
    @Test fun `platform size formats retain quality identity`() {
        assertEquals(1048576L, musicQualityBytes(JSONObject("""{"N_MINFO":"level:1,bitrate:320,format:mp3,size:1m"}"""))["320k"])
        assertEquals(512L, musicQualityBytes(JSONObject("""{"file":{"size_flac":512}}"""))["flac"])
        assertEquals(2048L, musicQualityBytes(JSONObject("""{"audioFormats":[{"formatType":"ZQ24","asize":2048}]}"""))["hires"])
        assertEquals(123L, musicQualityBytes(JSONObject("""{"je":{"size":123}}"""))["atmos"])
    }
    @Test fun `single stops at EOF even in middle of queue`() {
        assertNull(nextMusicIndex(0, 3, MusicRepeatMode.SINGLE))
        assertNull(nextMusicIndex(2, 3, MusicRepeatMode.SINGLE))
        assertEquals(1, nextMusicIndex(0, 3, MusicRepeatMode.OFF))
        assertEquals(0, nextMusicIndex(0, 3, MusicRepeatMode.ONE))
    }

    @Test fun `quality choices require action and preserve unknown sizes without guessing`() {
        val capabilities = JSONObject("""{"wy":{"actions":["musicUrl"],"qualitys":["flac","320k","320k","not-a-quality"]}}""")
        val choices = musicDownloadQualities(capabilities, "wy", mapOf("flac" to 1234567L, "128k" to 12L))
        assertEquals(listOf("320k", "flac"), choices.map { it.id })
        assertNull(choices[0].bytes)
        assertEquals(1234567L, choices[1].bytes)
        assertTrue(musicDownloadQualities(capabilities, "tx", emptyMap()).isEmpty())
        capabilities.getJSONObject("wy").remove("actions")
        assertTrue(musicDownloadQualities(capabilities, "wy", emptyMap()).isEmpty())
    }

    @Test fun `metadata sizes ignore zero negative and preserve values beyond int`() {
        val sizes = musicQualityBytes(JSONObject("""{"l":{"size":0},"h":{"size":-1},"sq":{"size":4294967296},"hrMusic":{"size":1234}}"""))
        assertFalse(sizes.containsKey("128k"))
        assertFalse(sizes.containsKey("320k"))
        assertEquals(4294967296L, sizes["flac"])
        assertEquals(1234L, sizes["hires"])
    }

    @Test fun `explicit download quality freezes independent of global edits and survives task persistence`() {
        val settings = JSONObject().put("download.quality", "320k")
        val options = MusicDownloadOptions.capture(MusicTrack("123", "wy", "曲目"), settings, "flac")
        settings.put("download.quality", "128k")
        assertEquals("flac", options.quality)
        assertEquals(options, MusicDownloadOptions.fromJson(options.json()))
        assertEquals("320k", MusicDownloadOptions.fromJson(options.json().apply { remove("quality") }).quality)
    }

    @Test fun `single mode snapshot round trips without changing older mode ids`() {
        assertEquals(4, MusicRepeatMode.SINGLE.ordinal)
        assertEquals(listOf("OFF", "ONE", "ALL", "SHUFFLE"), MusicRepeatMode.entries.take(4).map { it.name })
    }
}
