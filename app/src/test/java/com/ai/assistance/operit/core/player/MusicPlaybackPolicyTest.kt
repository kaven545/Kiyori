package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test

class MusicPlaybackPolicyTest {
    @Test fun `audio open does not inherit video speed or shader mode`() {
        val request = PlayerMediaRequest("song", "content://music/1", "Song", source = PlayerMediaSource.MUSIC, persistPlaybackHistory = false)
        val result = resolvePlayerOpenTransition(PlayerSessionState(), request, PlayerPresentation.AUDIO_ONLY,
            PlayerSettings(defaultSpeed = 2.0, rememberPlaybackSpeed = true, lastPlaybackSpeed = 3.0))
        assertTrue(result.shouldLoad)
        assertTrue(result.state.paused)
        assertEquals(1.0, result.state.speed, 0.0)
        assertEquals(Anime4KMode.OFF, result.state.anime4KMode)
        assertEquals(PlayerNativeSurfaceState.DETACHED, result.state.surfaceLease.nativeState)
        assertFalse(result.state.request!!.persistPlaybackHistory)
    }

    @Test fun `queue end stops unless explicitly looping`() {
        assertNull(nextMusicIndex(0, 0, MusicRepeatMode.ALL))
        assertEquals(1, nextMusicIndex(0, 2, MusicRepeatMode.OFF))
        assertNull(nextMusicIndex(1, 2, MusicRepeatMode.OFF))
        assertEquals(0, nextMusicIndex(1, 2, MusicRepeatMode.ALL))
        assertEquals(1, nextMusicIndex(1, 2, MusicRepeatMode.ONE))
    }

    @Test fun `late service ready cannot undo pause or a newer track request`() {
        val gate = MusicPlaybackRequestGate()
        val first = gate.request()
        gate.invalidate()
        assertFalse(gate.grant(first))
        assertFalse(gate.allowed)
        val second = gate.request()
        val third = gate.request()
        assertFalse(gate.grant(second))
        assertTrue(gate.grant(third))
        assertTrue(gate.allowed)
        gate.invalidate()
        assertFalse(gate.allowed)
        assertFalse(gate.grant(third))
    }
}
