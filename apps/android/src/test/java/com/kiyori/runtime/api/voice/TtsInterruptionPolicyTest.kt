package com.kiyori.runtime.api.voice

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsInterruptionPolicyTest {
    @Test
    fun permanentFocusLossAndNoisyOutputStopTheBatch() {
        assertTrue(shouldStopQueuedTts(
            false,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        ))
        assertTrue(shouldStopQueuedTts(
            false,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
        ))
    }

    @Test
    fun manualPauseAndTemporarySuppressionKeepTheCurrentSentence() {
        assertFalse(shouldStopQueuedTts(
            false,
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        ))
        assertFalse(shouldStopQueuedTts(
            false,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
        ))
        assertFalse(shouldStopQueuedTts(
            true,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        ))
    }
}
