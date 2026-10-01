package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test
import com.ai.assistance.operit.core.player.runtime.resolvePlayerDisplayAspectRatio

class PlayerFloatingLifecyclePolicyTest {
    private val request = PlayerMediaRequest("window", "file:///video.mp4", "视频", source = PlayerMediaSource.EXTERNAL_INTENT)
    private val settings = PlayerSettings(backgroundBehavior = PlayerBackgroundBehavior.PAUSE)

    @Test fun homeDoesNotPauseFloatingOrPendingTransfer() {
        val fullscreen = PlayerSessionState(request = request, presentation = PlayerPresentation.FULLSCREEN_PLAYER)
        assertTrue(shouldPausePlayerOnHostBackground(fullscreen, settings))
        assertFalse(shouldPausePlayerOnHostBackground(fullscreen.copy(presentation = PlayerPresentation.FLOATING_PLAYER), settings))
        assertFalse(shouldPausePlayerOnHostBackground(fullscreen.copy(surfaceLease = PlayerSurfaceLeaseState(
            phase = PlayerSurfaceTransferPhase.FULLSCREEN_TO_FLOATING_WAITING_FULLSCREEN_DESTROY,
            transferTarget = PlayerSurfaceRole.FLOATING)), settings))
        assertFalse(shouldPausePlayerOnHostBackground(fullscreen.copy(presentation = PlayerPresentation.AUDIO_ONLY), settings))
        assertFalse(shouldPausePlayerOnHostBackground(PlayerSessionState(), settings))
    }

    @Test fun everyVideoSourceUsesSameBackgroundRule() {
        for (source in PlayerMediaSource.entries) {
            val state = PlayerSessionState(request = request.copy(source = source, sourceSessionId = "source"), presentation = PlayerPresentation.FLOATING_PLAYER)
            assertFalse(source.name, shouldPausePlayerOnHostBackground(state, settings))
        }
    }

    @Test fun rotatedPhoneVideoUsesDisplayedAspectInsteadOfEncodedLandscapeAspect() {
        for (rotation in listOf(-90, 90, 270)) assertEquals(9.0 / 16.0, resolvePlayerDisplayAspectRatio(16.0 / 9.0, rotation), 0.0001)
        for (rotation in listOf(0, 180, 360)) assertEquals(16.0 / 9.0, resolvePlayerDisplayAspectRatio(16.0 / 9.0, rotation), 0.0001)
        for (aspect in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) assertEquals(0.0, resolvePlayerDisplayAspectRatio(aspect, 90), 0.0)
    }
}
