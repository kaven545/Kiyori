package com.ai.assistance.operit.ui.features.player

import com.ai.assistance.operit.core.player.PlayerSessionState
import org.junit.Assert.*
import org.junit.Test

class PlayerProgressPolicyTest {
    @Test fun systemEdgeStartNeverBecomesAPlayerGesture() {
        for (height in listOf(280, 360, 800)) {
            assertFalse(isPlayerGestureStartAllowed(0f, height, 32f, 24f))
            assertFalse(isPlayerGestureStartAllowed(31f, height, 32f, 24f))
            assertFalse(isPlayerGestureStartAllowed(height - 24f, height, 32f, 24f))
            assertFalse(isPlayerGestureStartAllowed(height.toFloat(), height, 32f, 24f))
            assertTrue(isPlayerGestureStartAllowed(32f, height, 32f, 24f))
            assertTrue(isPlayerGestureStartAllowed(height / 2f, height, 32f, 24f))
        }
        assertFalse(isPlayerGestureStartAllowed(Float.NaN, 360, 24f, 24f))
        assertFalse(isPlayerGestureStartAllowed(0f, 0, 24f, 24f))
    }

    @Test fun bufferStartsAtPlaybackPositionAndClampsToDuration() {
        val state = PlayerSessionState(positionSeconds = 20.0, durationSeconds = 100.0, bufferedPositionSeconds = 40.0)
        assertEquals(0.2f..0.4f, playerBufferedFractionRange(state))
        assertEquals(0.2f..1f, playerBufferedFractionRange(state.copy(bufferedPositionSeconds = 120.0)))
    }

    @Test fun absentInvalidAndStaleBufferAreNotPainted() {
        val state = PlayerSessionState(positionSeconds = 20.0, durationSeconds = 100.0)
        for (end in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 10.0, 20.0)) {
            assertNull(playerBufferedFractionRange(state.copy(bufferedPositionSeconds = end)))
        }
        assertNull(playerBufferedFractionRange(state.copy(durationSeconds = 0.0, bufferedPositionSeconds = 40.0)))
        assertNull(playerBufferedFractionRange(state.copy(durationSeconds = Double.NaN, bufferedPositionSeconds = 40.0)))
        assertNull(playerBufferedFractionRange(state.copy(seeking = true, bufferedPositionSeconds = 40.0)))
        assertNull(playerBufferedFractionRange(state.copy(pendingSeekTargetSeconds = 50.0, bufferedPositionSeconds = 40.0)))
    }

    @Test fun provenCompleteCacheUsesItsActualRange() {
        val state = PlayerSessionState(positionSeconds = 30.0, durationSeconds = 100.0,
            fullVideoCacheComplete = true, fullVideoCacheStartSeconds = 5.0, fullVideoCacheEndSeconds = 101.0)
        assertEquals(0.05f..1f, playerBufferedFractionRange(state))
        assertNull(playerBufferedFractionRange(state.copy(fullVideoCacheEndSeconds = null)))
    }
}
