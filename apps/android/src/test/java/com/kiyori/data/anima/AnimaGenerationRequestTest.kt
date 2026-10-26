package com.kiyori.data.anima

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AnimaGenerationRequestTest {
    @Test fun legacyRequestsRemainReadableButCannotStartGeneration() {
        AnimaModelCatalog.entries.filterNot { it.generationSupported }.forEach { model ->
            val request = AnimaGenerationRequest("old preset", 7, 8, modelId = model.id)
            request.validate()
            val failure = assertThrows(IllegalArgumentException::class.java) { request.validateForGeneration() }
            assertEquals("ANIMA_MODEL_GRAPH_REVISION_REQUIRED", failure.message)
        }
        AnimaModelCatalog.entries.filter { it.generationSupported }.forEach { model ->
            AnimaGenerationRequest("new graph", 7, 8, modelId = model.id).validateForGeneration()
            if (!model.directorySource) assertTrue(model.archiveFileName.endsWith("-512.anima.zip"))
        }
    }

    @Test fun noiseMatchesIndependentSplitMixBoxMullerFixtureAndNormalDistribution() {
        val values = AnimaNoise.create(0)
        assertEquals(16 * 64 * 64, values.size)
        // Python 整数模2^64及标量 math 独立计算后取 IEEE float32 位型。
        assertArrayEquals(intArrayOf(0xbee7cfdd.toInt(), 0x3e54c09f, 0x4029a387, 0xbefb18b3.toInt()),
            values.take(4).map { it.toRawBits() }.toIntArray())
        assertTrue(values.all { it.isFinite() })
        assertTrue(abs(values.map { it.toDouble() }.average()) < 0.02)
        assertTrue(abs(values.map { it.toDouble() * it }.average() - 1) < 0.03)
        assertArrayEquals(values, AnimaNoise.create(0), 0f)
        assertTrue(!values.contentEquals(AnimaNoise.create(Long.MIN_VALUE)))
        assertTrue(!AnimaNoise.create(Long.MIN_VALUE).contentEquals(AnimaNoise.create(Long.MAX_VALUE)))
    }

    @Test fun requestRejectsUnsupportedExecutionBeforeNativeAllocation() {
        AnimaGenerationRequest("猫", -1, 8).validate()
        AnimaGenerationRequest("a scene", Long.MAX_VALUE, 12, 8).validate()
        AnimaModelCatalog.entries.forEach { AnimaGenerationRequest("a scene", 7, 8, modelId = it.id).validate() }
        listOf(
            AnimaGenerationRequest(" ", 0, 8), AnimaGenerationRequest("a\u0000b", 0, 8),
            AnimaGenerationRequest("猫".repeat(6000), 0, 8), AnimaGenerationRequest("cat", 0, 9),
            AnimaGenerationRequest("cat", 0, 8, 0), AnimaGenerationRequest("cat", 0, 8, modelId = "unknown"),
        ).forEach { request -> assertThrows(IllegalArgumentException::class.java) { request.validate() } }
    }
}
