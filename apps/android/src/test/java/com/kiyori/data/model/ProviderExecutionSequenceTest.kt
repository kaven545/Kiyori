package com.kiyori.data.model

import com.ai.assistance.operit.data.model.ProviderExecutionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ProviderExecutionSequenceTest {
    @Test
    fun expectedNextSequence_keepsZeroAndLegacyOriginsWithoutRewritingRemoteSequences() {
        assertEquals(
            ProviderExecutionEntity.FIRST_EVENT_SEQUENCE,
            ProviderExecutionEntity.expectedNextSequence(
                ProviderExecutionEntity.NO_APPLIED_SEQUENCE
            ),
        )
        assertEquals(2L, ProviderExecutionEntity.expectedNextSequence(1L))
        assertEquals(43L, ProviderExecutionEntity.expectedNextSequence(42L))
        assertTrue(ProviderExecutionEntity.acceptsNextSequence(-1L, 0L))
        assertTrue(ProviderExecutionEntity.acceptsNextSequence(-1L, 1L))
        assertFalse(ProviderExecutionEntity.acceptsNextSequence(-1L, 2L))
        assertTrue(ProviderExecutionEntity.acceptsNextSequence(0L, 1L))
        assertFalse(ProviderExecutionEntity.acceptsNextSequence(0L, 0L))
        assertFalse(ProviderExecutionEntity.acceptsNextSequence(0L, 2L))
    }
}
