package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test

class MusicListPolicyTest {
    private fun track(id: String, title: String = id, source: String = "wy", artist: String = "", album: String = "", duration: Double = 0.0) =
        MusicTrack(id, source, title, artist = artist, album = album, duration = duration)

    @Test fun `filter covers song artist album without changing owner order`() {
        val original = listOf(track("1", "Z", artist = "Singer"), track("2", "A", album = "SINGER album"), track("3", "B"))
        assertEquals(listOf("2", "1"), projectMusicTracks(original, " singer ", MusicListOrder.TITLE).map { it.id })
        assertEquals(listOf("1", "2", "3"), original.map { it.id })
        assertTrue(projectMusicTracks(original, "absent", MusicListOrder.ORIGINAL).isEmpty())
    }

    @Test fun `unknown durations sort after known durations and equal values stay stable`() {
        val original = listOf(track("unknown"), track("long", duration = 200.0), track("short", duration = 100.0), track("same", duration = 100.0))
        assertEquals(listOf("short", "same", "long", "unknown"), projectMusicTracks(original, "", MusicListOrder.DURATION).map { it.id })
    }

    @Test fun `batch merge keeps platform identities and rejects capacity before changing input`() {
        val original = listOf(track("1"), track("2"))
        assertEquals(listOf("wy:2", "tx:1", "wy:1"), mergeMusicTracks(original, listOf(track("2"), track("1", source = "tx")), 3).map { it.key })
        assertThrows(IllegalArgumentException::class.java) { mergeMusicTracks(original, listOf(track("3")), 2) }
        assertEquals(listOf("1", "2"), original.map { it.id })
        assertEquals(2, mergeMusicTracks(original, listOf(track("1"), track("1")), 2).size)
    }

    @Test fun `queue reorder keeps same occurrence current position and pending resolve state`() {
        val requests = (0..3).map { PlayerMediaRequest("request-$it", "https://example.test/same.mp3", "same", source = PlayerMediaSource.MUSIC) }
        for (current in requests.indices) for (from in requests.indices) for (to in requests.indices) {
            val state = MusicPlaybackState(requests, current, 38.5, MusicRepeatMode.SHUFFLE, 0.6, resolving = true)
            val moved = moveMusicQueueItem(state, from, to)
            assertSame(requests[current], moved.queue[moved.index])
            assertEquals(38.5, moved.positionSeconds, 0.0)
            assertEquals(state.repeat, moved.repeat)
            assertEquals(state.volume, moved.volume, 0.0)
            assertTrue(moved.resolving)
            assertEquals(requests.toSet(), moved.queue.toSet())
        }
        assertThrows(IllegalArgumentException::class.java) { moveMusicQueueItem(MusicPlaybackState(), 0, 0) }
    }

    @Test fun `library position preserves relative order and ignores stale selection keys`() {
        val tracks = (1..5).map { track(it.toString()) }
        val keys = setOf("wy:4", "wy:2", "wy:missing")
        assertEquals(listOf("2", "4", "1", "3", "5"), positionMusicTracks(tracks, keys, false).map { it.id })
        assertEquals(listOf("1", "3", "5", "2", "4"), positionMusicTracks(tracks, keys, true).map { it.id })
        assertEquals(tracks, positionMusicTracks(tracks, emptySet(), true))
    }
}
