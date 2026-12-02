package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemoryLink

/**
 * 记忆空间认知体检与治理分析器（纯确定性本地分析，不发起任何网络或写库操作）。
 */
data class MemoryDuplicateGroup(
    val normalizedKey: String,
    val reason: String,
    val memories: List<Memory>,
)

data class MemoryHubEntry(
    val memory: Memory,
    val degree: Int,
)

data class MemoryConflictAlert(
    val linkId: Long,
    val source: Memory,
    val target: Memory,
    val description: String,
)

data class MemorySpaceInsights(
    val totalActive: Int = 0,
    val memoryCount: Int = 0,
    val diaryCount: Int = 0,
    val knowledgeCount: Int = 0,
    val archivedCount: Int = 0,
    val pinnedMemories: List<Memory> = emptyList(),
    val activeDiaries: List<Memory> = emptyList(),
    val expiredMemories: List<Memory> = emptyList(),
    val supersededMemories: List<Memory> = emptyList(),
    val staleMemories: List<Memory> = emptyList(),
    val duplicateGroups: List<MemoryDuplicateGroup> = emptyList(),
    val conflictAlerts: List<MemoryConflictAlert> = emptyList(),
    val hubEntries: List<MemoryHubEntry> = emptyList(),
    val totalLinks: Int = 0,
    val orphanCount: Int = 0,
    val averageActivation: Float = 0f,
    val healthScore: Int = 100,
) {
    val governanceAlertCount: Int
        get() = duplicateGroups.size + expiredMemories.size + conflictAlerts.size + supersededMemories.size
}

object MemoryHealthAnalyzer {

    private const val STALE_AGE_DAYS = 60L
    private const val STALE_ACTIVATION_THRESHOLD = 0.35
    private const val MS_PER_DAY = 86_400_000L

    fun analyze(
        allMemories: List<Memory>,
        allLinks: List<MemoryLink>,
        nowMs: Long = System.currentTimeMillis(),
        halfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
    ): MemorySpaceInsights {
        val realMemories = allMemories.filterNot { memory ->
            memory.source == MemoryRepository.FOLDER_PLACEHOLDER_SOURCE ||
                memory.title == ".folder_placeholder" ||
                memory.title.startsWith("__folder_placeholder__")
        }
        val activeMemories = realMemories.filterNot { it.archived }
        val archivedCount = realMemories.size - activeMemories.size

        if (activeMemories.isEmpty()) {
            return MemorySpaceInsights(
                archivedCount = archivedCount,
                healthScore = 100,
            )
        }

        val activeById = activeMemories.associateBy { it.id }

        var memoryCount = 0
        var diaryCount = 0
        var knowledgeCount = 0
        val pinnedMemories = mutableListOf<Memory>()
        val activeDiaries = mutableListOf<Memory>()
        val expiredMemories = mutableListOf<Memory>()
        val supersededMemories = mutableListOf<Memory>()
        val staleMemories = mutableListOf<Memory>()
        var activationSum = 0.0

        activeMemories.forEach { memory ->
            when (MemoryLibraryPolicy.kind(memory)) {
                MemoryLibraryPolicy.KNOWLEDGE -> knowledgeCount++
                MemoryLibraryPolicy.DIARY -> {
                    diaryCount++
                    if (MemoryDiaryPolicy.status(memory.content) == MemoryDiaryPolicy.STATUS_ACTIVE) {
                        activeDiaries += memory
                    }
                }
                else -> memoryCount++
            }

            val snapshot = MemoryCognitivePolicy.read(memory)
            val activation = MemoryCognitivePolicy.computeActivation(memory, nowMs, halfLifeDays, snapshot)
            activationSum += activation

            if (snapshot.pinned) {
                pinnedMemories += memory
            }
            when (snapshot.temporalStatus(nowMs)) {
                MemoryCognitivePolicy.TEMPORAL_SUPERSEDED -> supersededMemories += memory
                MemoryCognitivePolicy.TEMPORAL_EXPIRED -> expiredMemories += memory
            }

            val lastTouched = maxOf(memory.lastAccessedAt.time, memory.updatedAt.time, memory.createdAt.time)
            val ageDays = (nowMs - lastTouched) / MS_PER_DAY
            if (!snapshot.pinned &&
                ageDays >= STALE_AGE_DAYS &&
                activation < STALE_ACTIVATION_THRESHOLD &&
                MemoryLibraryPolicy.kind(memory) == MemoryLibraryPolicy.MEMORY
            ) {
                staleMemories += memory
            }
        }

        // 统计图谱连通度、知识枢纽与矛盾冲突边
        val degreeById = HashMap<Long, Int>()
        val conflictAlerts = mutableListOf<MemoryConflictAlert>()
        var validLinksCount = 0

        allLinks.forEach { link ->
            val srcId = link.source.targetId
            val tgtId = link.target.targetId
            val src = activeById[srcId]
            val tgt = activeById[tgtId]
            if (src != null && tgt != null && srcId != tgtId) {
                validLinksCount++
                degreeById[srcId] = (degreeById[srcId] ?: 0) + 1
                degreeById[tgtId] = (degreeById[tgtId] ?: 0) + 1
                if (link.type.equals("contradicts", ignoreCase = true)) {
                    conflictAlerts += MemoryConflictAlert(
                        linkId = link.id,
                        source = src,
                        target = tgt,
                        description = link.description,
                    )
                }
            }
        }

        val orphanCount = activeMemories.count { (degreeById[it.id] ?: 0) == 0 }
        val hubEntries = degreeById.entries
            .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key })
            .take(8)
            .mapNotNull { (id, degree) -> activeById[id]?.let { MemoryHubEntry(it, degree) } }

        // 检测潜在重复：按归一化标题聚类（跨目录/同类型同名或标点差异）
        val duplicateGroups = activeMemories
            .filter { MemoryLibraryPolicy.kind(it) == MemoryLibraryPolicy.MEMORY }
            .groupBy { MemoryRetrievalScorer.normalizeTitleKey(it.title) }
            .entries
            .filter { (key, list) -> key.length >= 2 && list.size >= 2 }
            .map { (key, list) ->
                MemoryDuplicateGroup(
                    normalizedKey = key,
                    reason = "title_overlap",
                    memories = list.sortedByDescending { it.updatedAt.time },
                )
            }
            .sortedByDescending { it.memories.size }
            .take(15)

        val avgActivation = (activationSum / activeMemories.size.toDouble()).toFloat().coerceIn(0f, 1f)

        // 透明健康分（100 满分，按可治理问题扣分）
        var score = 100
        score -= (conflictAlerts.size * 10).coerceAtMost(25)
        score -= (duplicateGroups.size * 6).coerceAtMost(20)
        score -= (expiredMemories.size * 5).coerceAtMost(20)
        score -= (supersededMemories.size * 4).coerceAtMost(15)
        val staleRatio = staleMemories.size.toDouble() / activeMemories.size.toDouble()
        score -= (staleRatio * 15).toInt().coerceAtMost(15)
        if (activeMemories.size >= 6 && validLinksCount == 0) {
            score -= 5
        }
        val finalHealthScore = score.coerceIn(10, 100)

        return MemorySpaceInsights(
            totalActive = activeMemories.size,
            memoryCount = memoryCount,
            diaryCount = diaryCount,
            knowledgeCount = knowledgeCount,
            archivedCount = archivedCount,
            pinnedMemories = pinnedMemories.sortedByDescending { it.updatedAt.time },
            activeDiaries = activeDiaries.sortedByDescending { it.updatedAt.time },
            expiredMemories = expiredMemories.sortedByDescending { it.updatedAt.time },
            supersededMemories = supersededMemories.sortedByDescending { it.updatedAt.time },
            staleMemories = staleMemories.sortedBy { it.updatedAt.time }.take(30),
            duplicateGroups = duplicateGroups,
            conflictAlerts = conflictAlerts,
            hubEntries = hubEntries,
            totalLinks = validLinksCount,
            orphanCount = orphanCount,
            averageActivation = avgActivation,
            healthScore = finalHealthScore,
        )
    }
}
