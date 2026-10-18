package com.kiyori.platform.memory

import org.junit.Assert.*
import org.junit.Test

/** 调用真实宿主 JNI，验证数字身份、UTF-16 偏移与图排序跨语言一致。 */
class KiyoriMemoryCoreTest {
    @Test fun longIdsAndFrozenScoresSurviveJni() {
        val first = 9_007_199_254_740_993L
        val second = first + 1
        val scores = linkedMapOf(first to 1.0, second to 0.5)
        val edges = listOf(KiyoriMemoryCore.Edge(first, second, 1.0), KiyoriMemoryCore.Edge(second, first, 1.0),
            KiyoriMemoryCore.Edge(first, 3, 1.0))
        val result = KiyoriMemoryCore.graph(scores.keys, scores, edges, 1.0)
        assertEquals(listOf(first, second), result.seedIds)
        assertEquals(mapOf(first to 0.53, second to 1.03), result.boosts.associate { it.id to it.score })
        assertEquals(2, result.traversed)
        assertEquals(result, KiyoriMemoryCore.graph(scores.keys, scores, edges.reversed(), 1.0))
    }

    @Test fun unicodeDocumentHasCompleteBoundedCoverage() {
        val text = "😀中文。\n".repeat(2000) + "尾部证据"
        val chunks = KiyoriMemoryCore.documentChunks(text)
        var covered = 0
        chunks.forEach { chunk ->
            val start = text.indexOf(chunk, (covered - 161).coerceAtLeast(0))
            assertTrue(start >= 0 && start <= covered)
            assertTrue(chunk.length <= 1800)
            assertFalse(Character.isLowSurrogate(chunk.first()))
            assertFalse(Character.isHighSurrogate(chunk.last()))
            covered = start + chunk.length
        }
        assertEquals(text.length, covered)
        assertTrue(chunks.last().endsWith("尾部证据"))
    }

    @Test fun invalidGraphDataFailsWithoutAlternativeResults() {
        try {
            KiyoriMemoryCore.graph(setOf(1), mapOf(1L to 1.0), listOf(KiyoriMemoryCore.Edge(1, 1, -1.0)), 1.0)
            fail("invalid edge accepted")
        } catch (expected: IllegalStateException) {
            assertEquals("MEMORY_GRAPH_INVALID_EDGE", expected.message)
        }
    }
}
