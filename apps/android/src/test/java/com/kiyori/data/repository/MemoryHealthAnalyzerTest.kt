package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryHealthAnalyzerTest {

    @Test
    fun emptySpaceReportsPerfectHealth() {
        val insights = MemoryHealthAnalyzer.analyze(emptyList(), emptyList())
        assertEquals(100, insights.healthScore)
        assertEquals(0, insights.totalActive)
        assertEquals(0, insights.governanceAlertCount)
    }

    @Test
    fun analyzerClassifiesKindsDuplicatesActiveDiariesAndStaleEntries() {
        val now = 1_750_000_000_000L
        val dayMs = 86_400_000L

        val m1 = Memory(id = 1, title = "Kotlin 协程规范", content = "使用结构化并发", folderPath = "工作", createdAt = Date(now), updatedAt = Date(now), lastAccessedAt = Date(now))
        val m2 = Memory(id = 2, title = "Kotlin 协程规范!", content = "禁止 GlobalScope", folderPath = "规范", createdAt = Date(now), updatedAt = Date(now), lastAccessedAt = Date(now))
        val stale = Memory(
            id = 3,
            title = "古老草稿",
            content = "很早以前的记录",
            importance = 0.1f,
            credibility = 0.2f,
            createdAt = Date(now - 120 * dayMs),
            updatedAt = Date(now - 120 * dayMs),
            lastAccessedAt = Date(now - 120 * dayMs),
        )
        val activeDiary = Memory(
            id = 4,
            title = "重构任务日记",
            content = MemoryDiaryPolicy.seed("制定方案", MemoryDiaryPolicy.PLAN, Date(now)),
            libraryKind = MemoryLibraryPolicy.DIARY,
            createdAt = Date(now),
            updatedAt = Date(now),
            lastAccessedAt = Date(now),
        )
        val knowledge = Memory(id = 5, title = "API 手册", content = "摘要", isDocumentNode = true, createdAt = Date(now), updatedAt = Date(now), lastAccessedAt = Date(now))
        val archived = Memory(id = 6, title = "已归档", content = "旧记录", archived = true)
        val placeholder = Memory(id = 7, title = ".folder_placeholder", source = MemoryRepository.FOLDER_PLACEHOLDER_SOURCE)

        val insights = MemoryHealthAnalyzer.analyze(
            allMemories = listOf(m1, m2, stale, activeDiary, knowledge, archived, placeholder),
            allLinks = emptyList(),
            nowMs = now,
        )

        assertEquals(5, insights.totalActive)
        assertEquals(3, insights.memoryCount)
        assertEquals(1, insights.diaryCount)
        assertEquals(1, insights.knowledgeCount)
        assertEquals(1, insights.archivedCount)
        assertEquals(1, insights.activeDiaries.size)
        assertEquals(1, insights.duplicateGroups.size)
        assertEquals(1, insights.staleMemories.size)
        assertEquals(5, insights.orphanCount)
        assertTrue("Health score should drop below 100 when duplicates & stale exist, got ${insights.healthScore}", insights.healthScore < 100)
    }
}
