package com.kiyori.runtime.player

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

    private val first = PlayerMediaRequest(
        "entry-a", "content://music/1", "A", source = PlayerMediaSource.MUSIC, persistPlaybackHistory = false,
    )
    private val second = first.copy(requestId = "entry-b", title = "B")
    private val playback = first.copy(requestId = "load-a")
    private val playing = PlayerSessionState(
        request = playback, presentation = PlayerPresentation.AUDIO_ONLY, positionSeconds = 90.0,
        runtimeState = PlayerRuntimeState.ACTIVE, loadGeneration = 7L, paused = false,
    )
    private val owner = MusicPositionOwner(first.requestId, playback.requestId, 7L, 3L)
    private val music = MusicPlaybackState(listOf(first, second), positionSeconds = 12.0)

    @Test fun `video takeover and close keep the requested start of a resolving selection`() {
        for (start in listOf(0.0, 17.5)) {
            val next = music.copy(index = 1, positionSeconds = start, resolving = true)
            val periodic = resolveMusicSnapshot(next, playing, null, 4L, loadPermitted = false, interrupt = false)
            assertEquals(next, periodic)
            val interrupted = resolveMusicSnapshot(periodic, playing, null, 4L, loadPermitted = false, interrupt = true)
            assertEquals(next.copy(resolving = false, suspended = true), interrupted)
            assertEquals(interrupted, resolveMusicSnapshot(interrupted, playing, owner, 3L, true, false))
        }
    }

    @Test fun `only the loaded queue entry gets progress even for identical sources`() {
        val reordered = music.copy(queue = listOf(second, first), index = 1)
        assertEquals(reordered.copy(positionSeconds = 90.0), resolveMusicSnapshot(reordered, playing, owner, 3L, true, false))
        assertEquals(music.copy(positionSeconds = 90.0, suspended = true),
            resolveMusicSnapshot(music, playing, owner, 3L, true, true))
        val other = music.copy(index = 1)
        assertEquals(other, resolveMusicSnapshot(other, playing, owner, 3L, true, false))
        assertEquals(music, resolveMusicSnapshot(music, playing, null, 3L, true, false))
    }

    @Test fun `replaying the same entry rejects the previous request or generation`() {
        val replay = playing.copy(request = playback.copy(requestId = "load-b"))
        assertEquals(music, resolveMusicSnapshot(music, replay, owner, 3L, true, false))
        assertEquals(music, resolveMusicSnapshot(music, playing.copy(loadGeneration = 8L), owner, 3L, true, false))
        assertEquals(music, resolveMusicSnapshot(music, playing, owner, 4L, true, false))
        val resolving = music.copy(resolving = true)
        assertEquals(music.copy(suspended = true), resolveMusicSnapshot(resolving, playing, owner, 3L, true, true))
    }

    @Test fun `a pause freezes progress and a seek survives stale snapshots until permission returns`() {
        val gate = MusicPlaybackRequestGate()
        assertTrue(gate.grant(gate.request()))
        val paused = resolveMusicSnapshot(music, playing, owner, 3L, gate.allowed, false)
        assertEquals(90.0, paused.positionSeconds, 0.0)
        gate.invalidate()
        val sought = paused.copy(positionSeconds = 45.0)
        assertEquals(sought, resolveMusicSnapshot(sought, playing, owner, 3L, gate.allowed, false))
        assertEquals(sought.copy(suspended = true), resolveMusicSnapshot(sought, playing, owner, 3L, gate.allowed, true))
    }

    @Test fun `play permission requires the selected load or the exact temporary video request`() {
        assertTrue(canRequestMusicPlayback(playing, music, owner, 3L))
        assertFalse(canRequestMusicPlayback(playing, music.copy(resolving = true), owner, 3L))
        assertFalse(canRequestMusicPlayback(playing, music.copy(suspended = true), owner, 3L))
        assertFalse(canRequestMusicPlayback(playing, music.copy(index = 1), owner, 3L))
        assertFalse(canRequestMusicPlayback(playing, music, owner, 4L))
        assertFalse(canRequestMusicPlayback(playing.copy(runtimeState = PlayerRuntimeState.CLOSING), music, owner, 3L))
        val request = playback.copy(isVideoListening = true)
        val video = playing.copy(request = request)
        val listening = music.copy(queue = listOf(request))
        assertTrue(canRequestMusicPlayback(video, listening, null, 4L))
        assertFalse(canRequestMusicPlayback(video, music, null, 4L))
        assertFalse(canRequestMusicPlayback(video.copy(request = request.copy(requestId = "other")), listening, null, 4L))
    }

    @Test fun `unready failed temporary or invalid playback cannot replace a saved position`() {
        for (state in listOf(
            playing.copy(loading = true),
            playing.copy(error = "disconnected"),
            playing.copy(presentation = PlayerPresentation.FULLSCREEN_PLAYER),
            playing.copy(request = playback.copy(isVideoListening = true)),
            playing.copy(positionSeconds = Double.NaN),
            playing.copy(positionSeconds = -1.0),
        )) {
            assertEquals(music, resolveMusicSnapshot(music, state, owner, 3L, true, false))
        }
        val temporary = music.copy(queue = listOf(first.copy(isVideoListening = true)))
        assertEquals(temporary, resolveMusicSnapshot(temporary, playing, owner, 3L, true, false))
    }
}
