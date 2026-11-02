package com.kiyori.data.imagegeneration

import org.junit.Assert.*
import org.junit.Test

class LocalImagePerformanceTest {
    private val id = "localdream-00000000-0000-0000-0000-000000000001"
    private val gib = LocalImagePerformance.GIB
    private fun anima() = LocalImageRequest(id, LocalImageFormat.ANIMA_QNN, "a cat", animaFlexible = true)

    @Test fun defaultTwelveGbPolicyReleasesEveryGraphAndDisablesPreview() {
        val result = LocalImagePerformance().apply(anima())
        result.validate()
        assertTrue(result.lowRam); assertFalse(result.previewEnabled); assertEquals("off", result.animaGraphCache)
        LocalImagePerformance.validateMemory(result, 11 * gib, 2 * gib)
    }
    @Test fun optionalAuxiliaryReusePreservesNumericalRequestAndIsBudgetChecked() {
        val original = anima().copy(seed = 123, steps = 6, width = 1920, height = 1080)
        val result = LocalImagePerformance(animaLowRam = false).apply(original)
        assertEquals("aux", result.animaGraphCache); assertFalse(result.lowRam); result.validate()
        assertEquals(original.copy(lowRam = false, animaGraphCache = "aux"), result)
        LocalImagePerformance.validateMemory(result, 11 * gib, 3 * gib)
        assertThrows(IllegalArgumentException::class.java) { LocalImagePerformance.validateMemory(result, 11 * gib, gib) }
    }
    @Test fun largeModeOverridesLowRamAndRejectsTwelveGbEvenWithMemoryExpansion() {
        val result = LocalImagePerformance(largeMemory = true).apply(anima())
        assertEquals("denoise", result.animaGraphCache); assertFalse(result.lowRam)
        assertThrows(IllegalArgumentException::class.java) { LocalImagePerformance.validateMemory(result, 12 * gib, 9 * gib) }
        assertThrows(IllegalArgumentException::class.java) { LocalImagePerformance.validateMemory(result, 15 * gib, 6 * gib) }
        LocalImagePerformance.validateMemory(result, 15 * gib, 8 * gib)
    }
    @Test fun ditWeightsAndSdxlColorCannotLeakToOtherModelFamilies() {
        val settings = LocalImagePerformance(ditResident = true, colorCorrection = 2)
        for (format in LocalImageFormat.entries) {
            val result = settings.apply(LocalImageRequest(id, format, "cat"))
            assertEquals(format.dit, result.ditResident)
            assertEquals(if (format == LocalImageFormat.SDXL_QNN) 2 else 0, result.colorCorrection)
        }
    }
}
