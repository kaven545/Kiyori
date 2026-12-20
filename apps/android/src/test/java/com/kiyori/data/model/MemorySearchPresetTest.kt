package com.kiyori.data.model

import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchPreset
import org.junit.Assert.*
import org.junit.Test

class MemorySearchPresetTest {
    @Test fun presetsAreDistinctNormalizedAndRespectExistingCustomValues() {
        assertEquals(MemorySearchPreset.EVERYDAY, MemorySearchPreset.matching(MemorySearchConfig()))
        for (preset in MemorySearchPreset.entries) {
            assertEquals(preset, MemorySearchPreset.matching(preset.config.normalized()))
            assertTrue(preset.config.hasCandidateSource(cloudReady = true))
            assertEquals(preset == MemorySearchPreset.SEMANTIC, preset.config.vectorWeight > 0f)
        }
        assertNull(MemorySearchPreset.matching(MemorySearchConfig(keywordWeight = 3.125f)))
    }

    @Test fun onlyEnabledRetrievalChannelsCanSeedRelatedMemories() {
        val graphOnly = MemorySearchConfig(keywordWeight = 0f, tagWeight = 0f, vectorWeight = 0f, edgeWeight = 1f)
        assertFalse(graphOnly.hasCandidateSource(cloudReady = true))
        assertFalse(graphOnly.copy(vectorWeight = 0.2f).hasCandidateSource(cloudReady = false))
        assertTrue(graphOnly.copy(vectorWeight = 0.2f).hasCandidateSource(cloudReady = true))
        assertTrue(graphOnly.copy(tagWeight = 1f).hasCandidateSource(cloudReady = false))
    }
}
