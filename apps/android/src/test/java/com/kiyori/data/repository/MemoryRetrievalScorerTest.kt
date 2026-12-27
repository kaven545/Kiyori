package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRetrievalScorerTest {

    @Test
    fun totalOrder() {
        val first = Memory(id = 1, title = "abXcd", updatedAt = Date(1000))
        val second = Memory(id = 16, title = "abYcd", updatedAt = Date(1000))
        val third = Memory(id = 17, title = "ABZCD", updatedAt = Date(1000))
        val unrelated = Memory(id = 2, title = "other", updatedAt = Date(1000))
        fun rank(records: List<Memory>) =
            MemoryRetrievalScorer.scoreLexicalCandidates("ab*cd", listOf("ab*cd"), records)

        val tied = listOf(third, second, first)
        val ranked = rank(tied)
        assertEquals(listOf(1L, 16L, 17L), ranked.map { it.memory.id })
        assertEquals(1, ranked.map { it.bm25Score }.distinct().size)
        assertEquals(ranked, rank(tied.reversed()))
        // Adding a non-match changes IDF, but must not decide which tied hit gets rank one.
        assertEquals(listOf(1L, 16L, 17L), rank(tied + unrelated).map { it.memory.id })
    }

    @Test
    fun idDoesNotOverrideExistingLexicalPriorities() {
        val records = listOf(
            Memory(id = 1, title = "other", content = "abXcd", importance = 1f, updatedAt = Date(2000)),
            Memory(id = 2, title = "abXcd", updatedAt = Date(1000)),
            Memory(id = 3, title = "abYcd", updatedAt = Date(2000)),
            Memory(id = 4, title = "abZcd", importance = 1f, updatedAt = Date(1000)),
            Memory(id = 5, title = "literal ab*cd", updatedAt = Date(1000)),
            Memory(id = 6, title = "ab*cd", updatedAt = Date(1000)),
        )

        val ranked = MemoryRetrievalScorer.scoreLexicalCandidates("ab*cd", listOf("ab*cd"), records)

        assertEquals(listOf(6L, 5L, 4L, 3L, 2L, 1L), ranked.map { it.memory.id })
    }

    @Test
    fun fieldWeightedBm25RanksExactTitleAboveBodyOnlyMention() {
        val exactTitle = Memory(id = 1, title = "Redis 缓存策略", content = "使用 LRU 淘汰与 TTL 过期", importance = 0.5f)
        val bodyMention = Memory(id = 2, title = "系统部署笔记", content = "今天调整了 Redis 缓存策略 的连接池参数，顺便记录一些其他日志内容用于拉长文档长度", importance = 0.5f)
        val unrelated = Memory(id = 3, title = "周末购物清单", content = "牛奶、面包、苹果", importance = 0.9f)

        val ranked = MemoryRetrievalScorer.scoreLexicalCandidates(
            rawQuery = "Redis 缓存策略",
            fragments = listOf("redis", "缓存策略"),
            scopedMemories = listOf(bodyMention, unrelated, exactTitle),
        )

        assertEquals(listOf(1L, 2L), ranked.map { it.memory.id })
        assertTrue(ranked.first().exactTitleMatch)
        assertTrue(ranked[0].bm25Score > ranked[1].bm25Score)
    }

    @Test
    fun wildcardAndDocumentChunkMatchesAreScored() {
        val doc = Memory(id = 10, title = "架构文档", content = "摘要", isDocumentNode = true)
        val note = Memory(id = 11, title = "普通笔记", content = "beta only")

        val ranked = MemoryRetrievalScorer.scoreLexicalCandidates(
            rawQuery = "alpha*omega",
            fragments = listOf("alpha*omega"),
            scopedMemories = listOf(doc, note),
            chunkMatchesByFragment = mapOf("alpha*omega" to setOf(10L)),
        )

        assertEquals(listOf(10L), ranked.map { it.memory.id })
    }

    @Test
    fun cognitiveBoostElevatesPinnedAndDeprioritizesExpiredWithoutInflatingZeroMatch() {
        val zero = MemoryRetrievalScorer.computeCognitiveContribution(
            baseRelevanceScore = 0.0,
            activationScore = 1.0,
            isPinned = true,
            temporalStatus = MemoryCognitivePolicy.TEMPORAL_ACTIVE,
            cognitiveWeight = 0.5,
            prioritizePinned = true,
        )
        assertEquals(0.0, zero, 1e-9)

        val pinnedBoost = MemoryRetrievalScorer.computeCognitiveContribution(
            baseRelevanceScore = 1.0,
            activationScore = 0.9,
            isPinned = true,
            temporalStatus = MemoryCognitivePolicy.TEMPORAL_ACTIVE,
            cognitiveWeight = 0.25,
            prioritizePinned = true,
        )
        val normalBoost = MemoryRetrievalScorer.computeCognitiveContribution(
            baseRelevanceScore = 1.0,
            activationScore = 0.5,
            isPinned = false,
            temporalStatus = MemoryCognitivePolicy.TEMPORAL_ACTIVE,
            cognitiveWeight = 0.25,
            prioritizePinned = true,
        )
        val expiredDelta = MemoryRetrievalScorer.computeCognitiveContribution(
            baseRelevanceScore = 1.0,
            activationScore = 0.2,
            isPinned = false,
            temporalStatus = MemoryCognitivePolicy.TEMPORAL_EXPIRED,
            cognitiveWeight = 0.25,
            prioritizePinned = true,
        )

        assertTrue(pinnedBoost > normalBoost)
        assertTrue(expiredDelta < 0.0)
    }

    @Test
    fun textSimilarityRecognizesNearDuplicateChineseAndEnglishTitles() {
        val simHigh = MemoryRetrievalScorer.textSimilarity("Android Compose 列表性能优化", "Compose 列表性能优化指南")
        val simLow = MemoryRetrievalScorer.textSimilarity("Android Compose 列表性能优化", "周末去公园野餐")
        assertTrue("Expected high similarity ($simHigh) > 0.45", simHigh > 0.45)
        assertTrue("Expected low similarity ($simLow) < 0.2", simLow < 0.2)
    }
}
