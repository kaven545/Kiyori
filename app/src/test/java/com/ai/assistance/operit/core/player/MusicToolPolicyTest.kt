package com.ai.assistance.operit.core.player

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicToolPolicyTest {
    private fun track(id: String, source: String = "wy") = MusicTrack(id, source, "同名歌曲", info = "{\"private\":\"not-for-ai\"}")
    private fun request(id: String) = PlayerMediaRequest(id, "https://example.test/private?key=secret", "歌名",
        source = PlayerMediaSource.MUSIC, originalSource = id, originalSourceType = "music-track")
    private val first = request("first")
    private val second = request("second")
    private val music = MusicPlaybackState(listOf(first, second))
    private val state = PlayerSessionState(request = first, presentation = PlayerPresentation.AUDIO_ONLY,
        runtimeState = PlayerRuntimeState.ACTIVE, paused = false, durationSeconds = 180.0, positionSeconds = 35.0)

    @Test fun `references preserve platform identity expire and evict deterministically`() {
        var clock = 0L
        val refs = MusicToolReferences(capacity = 2, lifetimeNanos = 10, now = { clock })
        val a = refs.put(track("1")); val b = refs.put(track("1", "tx"))
        assertNotEquals(a, b)
        assertEquals(a, refs.put(track("1")))
        assertEquals("wy", refs.get(a).source)
        refs.put(track("2"))
        assertEquals("STALE_TRACK_REF", assertThrows(MusicToolException::class.java) { refs.get(b) }.code)
        clock = 10
        assertThrows(MusicToolException::class.java) { refs.get(a) }
    }

    @Test fun `summary never returns provider payload or local and media locations`() {
        val json = musicToolTrack(track("content://private/path").copy(localUri = "content://private/path"), "ref")
        assertFalse(json.toString().contains("not-for-ai"))
        assertFalse(json.toString().contains("content://"))
        assertFalse(json.has("info"))
        assertTrue(json.getBoolean("local"))
        assertTrue(json.isNull("id"))
    }

    @Test fun `integers reject coercion fractions overflow null and booleans`() {
        listOf<Any>("1", 1.5, Long.MAX_VALUE, JSONObject.NULL, true, -1).forEach { value ->
            assertThrows(MusicToolException::class.java) { musicToolInt(JSONObject().put("page", value), "page", 1, 1..1000) }
        }
        assertEquals(1, musicToolInt(JSONObject(), "page", 1, 1..1000))
        assertEquals(1000, musicToolInt(JSONObject().put("page", 1000), "page", 1, 1..1000))
    }

    @Test fun `strings reject blanks nonstrings and excessive size`() {
        listOf<Any>(" ", 1, true, JSONObject.NULL, "a".repeat(201)).forEach { value ->
            assertThrows(MusicToolException::class.java) { musicToolString(JSONObject().put("query", value), "query") }
        }
        assertEquals("歌", musicToolString(JSONObject().put("query", " 歌 "), "query"))
    }

    @Test fun `lyric pages reassemble full text including surrogate pairs and empty lyrics`() {
        val text = "[00:01.00]" + "a".repeat(245) + "🎵" + "词\n".repeat(300)
        var offset = 0; val result = StringBuilder()
        do {
            val page = musicToolLyricPage(text, offset, 256)
            result.append(page.getString("text"))
            if (page.isNull("next_offset")) break
            offset = page.getInt("next_offset")
            assertFalse(Character.isLowSurrogate(text[offset]))
        } while (true)
        assertEquals(text, result.toString())
        assertTrue(musicToolLyricPage("", 0, 256).getBoolean("complete"))
        assertThrows(MusicToolException::class.java) { musicToolLyricPage("🎵", 1, 256) }
        assertThrows(MusicToolException::class.java) { musicToolLyricPage("a", 2, 256) }
    }

    @Test fun `lyrics snapshots bind exact song and survive current song changes with bounded eviction`() {
        var clock = 0L
        val cache = MusicToolLyrics(budget = 8, now = { clock })
        val a = cache.put(track("1"), "abc" to "def")
        assertEquals("1", cache.get(a).track.id)
        val b = cache.put(track("2"), "xyz" to "")
        assertThrows(MusicToolException::class.java) { cache.get(a) }
        assertEquals("xyz", cache.get(b).original)
        assertThrows(MusicToolException::class.java) { cache.put(track("3"), "123456789" to "") }
        clock = 5L * 60 * 1_000_000_000
        assertThrows(MusicToolException::class.java) { cache.get(b) }
    }

    @Test fun `queue entry identity survives reorder and refuses removed entries`() {
        assertEquals(0, musicToolEntryIndex(listOf(second, first), "second"))
        assertEquals(1, musicToolEntryIndex(listOf(first, second), "second"))
        assertEquals("STALE_QUEUE_ENTRY", assertThrows(MusicToolException::class.java) { musicToolEntryIndex(listOf(first), "second") }.code)
    }

    @Test fun `resolving while video owns runtime cannot borrow video error duration or position`() {
        val result = musicToolStatus(state.copy(presentation = PlayerPresentation.FULLSCREEN_PLAYER, error = "video secret"), music.copy(resolving = true, index = 1))
        assertEquals("resolving", result.getString("state"))
        assertEquals(0, result.getLong("position_ms"))
        assertEquals(0, result.getLong("duration_ms"))
        assertFalse(result.getBoolean("can_seek"))
        assertTrue(result.isNull("error"))
    }

    @Test fun `new song cannot inherit old runtime state and failure is redacted`() {
        val resolving = musicToolStatus(state.copy(error = "old secret"), music.copy(index = 1, resolving = true))
        assertEquals("resolving", resolving.getString("state"))
        assertEquals(0, resolving.getLong("position_ms"))
        val failed = musicToolStatus(state, music.copy(index = 1, suspended = true, error = "https://secret.test/key"))
        assertEquals("error", failed.getString("state"))
        assertFalse(failed.toString().contains("secret"))
    }

    @Test fun `status distinguishes actual playback paused suspended stopped and ended`() {
        assertEquals("playing", musicToolStatus(state, music).getString("state"))
        assertEquals(35000, musicToolStatus(state, music).getLong("position_ms"))
        assertEquals("paused", musicToolStatus(state.copy(paused = true), music).getString("state"))
        assertEquals("buffering", musicToolStatus(state.copy(buffering = true), music).getString("state"))
        assertEquals("suspended", musicToolStatus(state.copy(presentation = PlayerPresentation.FULLSCREEN_PLAYER), music).getString("state"))
        assertEquals("stopped", musicToolStatus(state, MusicPlaybackState()).getString("state"))
        assertEquals("ended", musicToolStatus(state, music.copy(ended = true)).getString("state"))
    }
}
