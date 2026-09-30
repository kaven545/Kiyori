package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test

class PlayerListeningPolicyTest {
    private val video = PlayerMediaRequest("video", "https://example.test/video", "Video",
        source = PlayerMediaSource.BROWSER_CANDIDATE, sourceSessionId = "browser", headers = mapOf("Referer" to "https://example.test"),
        externalAudioUri = "https://example.test/audio")

    @Test fun listeningEntryRejectsUnavailableAndInFlightMedia() {
        val state = PlayerSessionState(request = video, runtimeState = PlayerRuntimeState.ACTIVE,
            presentation = PlayerPresentation.FULLSCREEN_PLAYER, audioTracks = listOf(PlayerTrack(1, "原声", null, true)))
        assertTrue(canListenToVideo(state))
        assertTrue(canListenToVideo(state.copy(presentation = PlayerPresentation.FLOATING_PLAYER)))
        for (invalid in listOf(state.copy(audioTracks = emptyList()), state.copy(loading = true), state.copy(error = "failed"),
            state.copy(listeningTransition = true), state.copy(runtimeState = PlayerRuntimeState.CLOSING),
            state.copy(presentation = PlayerPresentation.AUDIO_ONLY), state.copy(request = null))) {
            assertFalse(canListenToVideo(invalid))
        }
    }

    @Test fun ordinaryVideoReselectionCannotReuseDisabledVideoOutput() {
        val listening = video.copy(source = PlayerMediaSource.MUSIC, isVideoListening = true)
        val current = PlayerSessionState(request = listening, presentation = PlayerPresentation.AUDIO_ONLY,
            runtimeState = PlayerRuntimeState.ACTIVE, positionSeconds = 123.0)
        val result = resolvePlayerOpenTransition(current, video, PlayerPresentation.FULLSCREEN_PLAYER, PlayerSettings())
        assertTrue(result.shouldLoad)
        val request = requireNotNull(result.state.request)
        assertFalse(request.isVideoListening)
        assertEquals(video.headers, request.headers)
        assertEquals(video.externalAudioUri, request.externalAudioUri)
    }

    @Test fun surfaceDetachesForListeningAndCanAcquireFullscreenAgain() {
        var lease = preparePlayerSurfaceLease(PlayerSurfaceLeaseState(), PlayerSurfaceRole.FULLSCREEN)
        val registration = registerPlayerSurfaceOwner(lease, PlayerSurfaceRole.FULLSCREEN, "video")
        assertNotNull(registration.generation)
        // 重新获取画面从已分离的 closing 租约开始，不复制播放器或修改媒体请求。
        lease = completeClosingPlayerSurfaceLease(beginClosingPlayerSurfaceLease(lease))
        val returned = preparePlayerSurfaceLease(lease, PlayerSurfaceRole.FULLSCREEN)
        assertEquals(PlayerSurfaceTransferPhase.WAITING_FULLSCREEN_SURFACE, returned.phase)
        assertEquals(PlayerNativeSurfaceState.DETACHED, returned.nativeState)
        assertNotNull(registerPlayerSurfaceOwner(returned, PlayerSurfaceRole.FULLSCREEN, "returned").generation)
    }
}
