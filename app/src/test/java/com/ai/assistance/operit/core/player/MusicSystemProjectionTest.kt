package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test

class MusicSystemProjectionTest {
    private fun song(id: String) = PlayerMediaRequest(id, "https://example.test/$id.mp3", id, source = PlayerMediaSource.MUSIC, artist = "artist-$id")
    private val first = song("first")
    private val second = song("second")
    private val state = PlayerSessionState(request = first, presentation = PlayerPresentation.AUDIO_ONLY,
        runtimeState = PlayerRuntimeState.ACTIVE, paused = false, durationSeconds = 180.0, positionSeconds = 25.0, speed = 1.5)
    private val music = MusicPlaybackState(listOf(first, second))

    @Test fun `listening video projects current media without exposing episode navigation as music queue`() {
        val video = first.copy(isVideoListening = true)
        val projection = projectMusicSystem(state.copy(request = video, subtitleText = "当前字幕"),
            MusicPlaybackState(listOf(video), repeat = MusicRepeatMode.SINGLE))
        assertTrue(projection.ownsRuntime && projection.controls.canPause && projection.controls.canSeek)
        assertFalse(projection.controls.canPrevious || projection.controls.canNext)
        assertEquals(25000L, projection.positionMillis)
        assertEquals(1.5f, projection.speed)
        assertEquals("first", projection.metadata.title)
    }

    @Test fun `actual speed position and available queue actions reach system projection`() {
        val result = projectMusicSystem(state, music)
        assertEquals(MusicSystemStatus.PLAYING, result.status)
        assertEquals(1.5f, result.speed)
        assertEquals(25000L, result.positionMillis)
        assertEquals(180000L, result.metadata.durationMillis)
        assertTrue(result.controls.canPause && result.controls.canNext && result.controls.canSeek)
        assertFalse(result.controls.canPlay || result.controls.canPrevious)
        assertTrue(result.needsWakeLock)
    }

    @Test fun `new source resolution cannot inherit old title progress error or seek action`() {
        val result = projectMusicSystem(state.copy(error = "old failure"), music.copy(index = 1, resolving = true))
        assertEquals("second", result.metadata.title)
        assertEquals(MusicSystemStatus.CONNECTING, result.status)
        assertEquals(0L, result.positionMillis)
        assertNull(result.error)
        assertFalse(result.controls.canSeek || result.controls.canPlay)
        assertTrue(result.controls.canPause)
        assertEquals(0f, result.speed)
    }

    @Test fun `resolution failure updates system even when runtime remains previous track`() {
        val result = projectMusicSystem(state, music.copy(index = 1, error = "音源请求超时", suspended = true))
        assertEquals(MusicSystemStatus.ERROR, result.status)
        assertEquals("second", result.notification.title)
        assertEquals("音源请求超时", result.notification.subtitle)
        assertTrue(result.controls.canPlay)
        assertFalse(result.controls.canPause || result.controls.canSeek || result.needsWakeLock)
    }

    @Test fun `paused buffered and ended states do not extrapolate playback time`() {
        val paused = projectMusicSystem(state.copy(paused = true), music)
        assertEquals(MusicSystemStatus.PAUSED, paused.status)
        assertEquals(0f, paused.speed)
        assertFalse(paused.needsWakeLock)
        assertTrue(paused.ownsRuntime && paused.controls.canSeek)
        val buffered = projectMusicSystem(state.copy(buffering = true), music)
        assertEquals(MusicSystemStatus.BUFFERING, buffered.status)
        assertEquals(0f, buffered.speed)
        assertTrue(buffered.controls.canPause && buffered.needsWakeLock)
        val ended = projectMusicSystem(state.copy(request = second), music.copy(index = 1, ended = true))
        assertTrue(ended.controls.canPlay && ended.controls.canPrevious)
        assertFalse(ended.controls.canNext || ended.controls.canSeek)
        assertTrue(projectMusicSystem(state.copy(request = second), music.copy(index = 1, repeat = MusicRepeatMode.ALL)).controls.canNext)
    }

    @Test fun `video empty queue and closing runtime do not expose music controls`() {
        val cases = listOf(
            state.copy(presentation = PlayerPresentation.FULLSCREEN_PLAYER) to music,
            state.copy(runtimeState = PlayerRuntimeState.CLOSING) to music,
            state to MusicPlaybackState(), PlayerSessionState() to music,
        )
        cases.forEach { (runtime, saved) ->
            val result = projectMusicSystem(runtime, saved)
            assertFalse(result.active)
            assertEquals(MusicSystemStatus.INACTIVE, result.status)
            assertEquals(MusicSystemControls(), result.controls)
            assertFalse(result.needsWakeLock)
        }
    }

    @Test fun `position ticks change media position without rebuilding notification or metadata`() {
        val before = projectMusicSystem(state, music)
        val after = projectMusicSystem(state.copy(positionSeconds = 26.0), music)
        assertNotEquals(before.positionMillis, after.positionMillis)
        assertEquals(before.notification, after.notification)
        assertEquals(before.metadata, after.metadata)
    }

    @Test fun `cancelled same source resolution reloads saved scene instead of old runtime`() {
        val suspended = music.copy(suspended = true, positionSeconds = 12.0)
        assertFalse(canResumeMusicRuntime(state, suspended))
        val result = projectMusicSystem(state, suspended)
        assertEquals(MusicSystemStatus.PAUSED, result.status)
        assertEquals(12000L, result.positionMillis)
        assertEquals(0L, result.metadata.durationMillis)
        assertFalse(result.ownsRuntime)
        assertFalse(result.controls.canSeek || result.controls.canPause)
        assertTrue(result.controls.canPlay)
    }

    @Test fun `runtime reuse requires matching source type and healthy music state`() {
        assertTrue(canResumeMusicRuntime(state.copy(paused = true), music))
        assertFalse(canResumeMusicRuntime(state.copy(request = first.copy(originalSourceType = "other")), music))
        assertFalse(canResumeMusicRuntime(state.copy(error = "failure"), music))
        assertFalse(canResumeMusicRuntime(state, music.copy(error = "failure")))
        assertFalse(canResumeMusicRuntime(state, music.copy(ended = true)))
        assertFalse(canResumeMusicRuntime(state, music.copy(resolving = true)))
        assertFalse(canResumeMusicRuntime(state.copy(presentation = PlayerPresentation.FULLSCREEN_PLAYER), music))
    }
}
