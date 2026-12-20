package com.kiyori.runtime.api.chat.library

import com.ai.assistance.operit.core.tools.MemoryQueryResultData
import com.ai.assistance.operit.data.model.DocumentChunk
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchDebugCandidate
import com.kiyori.data.repository.MemoryRepository
import com.ai.assistance.operit.data.model.memoryExcerpt
import com.ai.assistance.operit.data.model.MemorySearchDebugInfo
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared by the Agent and the settings preview, including document excerpts and visibility checks. */
internal object MemoryResultProjection {
    private const val PREVIEW_CONTENT_CHARS = 600

    /** 在同一次检索上统计，避免为局部目录或历史查询暴露当前全库数量。 */
    fun summary(
        debug: MemorySearchDebugInfo,
        total: Int,
        pageSize: Int,
        entireCurrentSpace: Boolean,
        excluded: Int = 0,
    ): MemoryQueryResultData {
        val reason = when {
            total > excluded -> null
            total > 0 -> "SNAPSHOT_EXHAUSTED"
            debug.historicalBodiesUnavailable > 0 && debug.memoriesInScopeCount == 0 -> "HISTORY_UNAVAILABLE"
            debug.emptyAtTime -> "EMPTY_AT_TIME"
            entireCurrentSpace && debug.visibleBeforeFilters == 0 -> "EMPTY_LIBRARY"
            debug.memoriesInScopeCount == 0 -> "FILTERED_OUT"
            debug.scoredCount > 0 && debug.passedThresholdCount == 0 -> "BELOW_THRESHOLD"
            else -> "NO_MATCH"
        }
        return MemoryQueryResultData(
            memories = emptyList(),
            total = total,
            inScope = debug.memoriesInScopeCount,
            librarySize = debug.visibleBeforeFilters.takeIf { entireCurrentSpace },
            threshold = debug.relevanceThreshold.takeUnless { debug.query.trim() == "*" || debug.query.isBlank() },
            excludedBySnapshotCount = excluded,
            emptyReason = reason,
            historicalBodiesUnavailable = debug.historicalBodiesUnavailable,
            hasMore = total - excluded > pageSize,
        )
    }

    suspend fun entry(
        memoryRepository: MemoryRepository,
        memory: Memory,
        fullContent: Boolean,
        includeLinks: Boolean,
        halfLifeDays: Int,
        includeArchivedNeighbors: Boolean,
        score: MemorySearchDebugCandidate? = null,
        matchedChunks: List<DocumentChunk> = emptyList(),
        asOfMs: Long? = null,
    ): MemoryQueryResultData.MemoryInfo = withContext(Dispatchers.IO) {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val nowMs = asOfMs ?: System.currentTimeMillis()
        val content: String
        val chunkInfo: String?
        val chunkIndices: List<Int>?

        // 结果必须自带下一步：命中文档块时直接展示首个命中段号与上下文片段，模型再按需精读。
        if (memory.isDocumentNode) {
            val totalChunks = memoryRepository.getTotalChunkCount(memory.id)
            // Reuse lexical hits from the search pass. Listing N documents must not run N more cloud queries.
            if (matchedChunks.isNotEmpty()) {
                val topChunk = matchedChunks.first()
                chunkIndices = matchedChunks.map { it.chunkIndex + 1 }
                chunkInfo = "Imported document ($totalChunks chunks); matched chunk(s): ${chunkIndices.joinToString(", ")}. " +
                    "Read full chunks with get_memory_by_title(uuid=${memory.uuid}, chunk_index=${topChunk.chunkIndex + 1})."
                content = "[Chunk ${topChunk.chunkIndex + 1}/$totalChunks] ${topChunk.content.memoryExcerpt(PREVIEW_CONTENT_CHARS)}"
            } else {
                chunkIndices = null
                chunkInfo = "Imported document with $totalChunks chunks. The content below is a summary, not the document. " +
                    "Read the text with get_memory_by_title(uuid=${memory.uuid}) plus chunk_index, chunk_range or query."
                content = memory.content.memoryExcerpt(PREVIEW_CONTENT_CHARS)
            }
        } else {
            chunkIndices = null
            val full = fullContent || memory.content.length <= PREVIEW_CONTENT_CHARS
            content = if (full) memory.content else memory.content.memoryExcerpt(PREVIEW_CONTENT_CHARS)
            chunkInfo = if (full) null else
                "Content truncated to ${content.length} of ${memory.content.length} UTF-16 units. " +
                    "Read it in full with get_memory_by_title(uuid=${memory.uuid})."
        }

        val cog = MemoryCognitivePolicy.read(memory)
        val activation = MemoryCognitivePolicy.computeActivation(memory, nowMs, halfLifeDays, cog).toFloat()
        val neighbors = if (includeLinks && asOfMs == null) {
            memoryRepository.getMemoryNeighbors(
                memoryId = memory.id, includeArchived = includeArchivedNeighbors, includeAiDisabled = false,
            )
        } else emptyList()
        // Relationships are not versioned. Never expose a future peer or description on a historical read.
        val conflicts = when {
            asOfMs != null -> 0
            includeLinks -> neighbors.count { it.type.equals("contradicts", ignoreCase = true) }
            else -> memoryRepository.visibleConflictCount(memory, includeArchivedNeighbors)
        }
        val formattedLinks = neighbors.sortedByDescending { it.type.equals("contradicts", ignoreCase = true) }
            .take(12).map { neighbor ->
                val arrow = if (neighbor.outgoing) "--[${neighbor.type} ${String.format(Locale.US, "%.2f", neighbor.weight)}]-->"
                    else "<--[${neighbor.type} ${String.format(Locale.US, "%.2f", neighbor.weight)}]--"
                val note = neighbor.description.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                "$arrow '${neighbor.peer.title}' (uuid: ${neighbor.peer.uuid})$note"
            }

        MemoryQueryResultData.MemoryInfo(
            title = memory.title,
            content = content,
            source = memory.source,
            tags = memory.tags.map { it.name },
            createdAt = sdf.format(memory.createdAt),
            chunkInfo = chunkInfo,
            chunkIndices = chunkIndices,
            uuid = memory.uuid,
            libraryKind = MemoryLibraryPolicy.kind(memory),
            category = MemoryLibraryPolicy.category(memory),
            updatedAt = sdf.format(memory.updatedAt),
            archived = memory.archived,
            folderPath = memory.folderPath.orEmpty(),
            credibility = memory.credibility,
            importance = memory.importance,
            pinned = cog.pinned,
            temporalStatus = cog.temporalStatus(nowMs),
            validFrom = cog.validFromMs?.let(MemoryCognitivePolicy::formatDate),
            validUntil = cog.validUntilMs?.let(MemoryCognitivePolicy::formatDate),
            supersededBy = cog.supersededByUuid?.takeIf { id ->
                val known = asOfMs == null || (cog.supersededAtMs != null && cog.supersededAtMs <= asOfMs)
                known && memoryRepository.findMemoryByUuid(id)?.let(MemoryCognitivePolicy::isAiEnabled) == true
            },
            recallCount = cog.recallCount,
            activation = activation,
            links = formattedLinks,
            revision = cog.revision,
            aiEnabled = cog.aiEnabled,
            origin = MemoryCognitivePolicy.inferOrigin(memory, cog),
            contentType = memory.contentType,
            diaryStatus = if (MemoryLibraryPolicy.kind(memory) == MemoryLibraryPolicy.DIARY) MemoryDiaryPolicy.status(memory.content) else null,
            score = score?.totalScore,
            exactMatch = score?.exactMatch == true,
            conflictCount = conflicts,
        )
    }
}
