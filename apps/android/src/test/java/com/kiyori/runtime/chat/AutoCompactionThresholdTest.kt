package com.kiyori.runtime.chat

import android.util.Log
import com.ai.assistance.operit.data.model.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class AutoCompactionThresholdTest {
    @Test fun absoluteTriggerFiresAtTheExactTokenBoundaryWithoutCountingMessages() {
        Mockito.mockStatic(Log::class.java).use {
            val config = ModelConfigData(id = "test", name = "test",
                summaryTriggerMode = SummaryTriggerMode.TOKENS, summaryTokenLimit = 240f)
            fun trigger(tokens: Int) = AIMessageManager.shouldGenerateSummary(emptyList(), tokens,
                (config.effectiveContextLength * 1024).toInt(), config.effectiveSummaryTokenThreshold,
                true, false, 16)
            assertFalse(trigger(240 * 1024 - 1))
            assertTrue(trigger(240 * 1024))
            assertTrue(trigger(240 * 1024 + 1))
        }
    }
}
