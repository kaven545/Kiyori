package com.ai.assistance.operit.core.player

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicSnapshotEncodingTest {
    @Test(expected = IllegalArgumentException::class)
    fun `temporary video authority cannot be persisted as ordinary music`() {
        encodeMusicSnapshot(MusicPlaybackState(listOf(PlayerMediaRequest("video", "https://example.test/media", "Video",
            source = PlayerMediaSource.MUSIC, isVideoListening = true))))
    }
    private val item = PlayerMediaRequest("song", "content://audio/1", "中文歌曲", source = PlayerMediaSource.MUSIC,
        artist = "歌手", originalSource = "local:1", originalSourceType = "path")

    @Test fun `encoding preserves recovery fields and original source`() {
        val state = MusicPlaybackState(listOf(item), positionSeconds = 12.5, repeat = MusicRepeatMode.ONE, volume = 0.5, ended = true)
        val json = JSONObject(encodeMusicSnapshot(state).toString(Charsets.UTF_8))
        assertEquals(1, json.getInt("version"))
        assertEquals(12.5, json.getDouble("position"), 0.0)
        assertEquals(0.5, json.getDouble("volume"), 0.0)
        assertEquals("ONE", json.getString("repeat"))
        assertTrue(json.getBoolean("ended"))
        val song = json.getJSONArray("queue").getJSONObject(0)
        assertEquals("中文歌曲", song.getString("title"))
        assertEquals("local:1", song.getString("source"))
        assertEquals("path", song.getString("type"))
    }

    @Test fun `byte limit includes unicode and encryption overhead`() {
        val base = MusicPlaybackState(listOf(item.copy(title = "")))
        val free = MUSIC_SNAPSHOT_MAX_BYTES - 28 - encodeMusicSnapshot(base).size
        val title = "中".repeat(free / 3) + "a".repeat(free % 3)
        val exact = base.copy(queue = listOf(item.copy(title = title)))
        assertEquals(MUSIC_SNAPSHOT_MAX_BYTES - 28, encodeMusicSnapshot(exact).size)
        try {
            encodeMusicSnapshot(exact.copy(queue = listOf(item.copy(title = title + "a"))))
            fail("Oversized snapshot must be rejected before atomic replacement")
        } catch (expected: IllegalArgumentException) {
            assertEquals("音乐恢复记录已达容量上限", expected.message)
        }
    }
}
