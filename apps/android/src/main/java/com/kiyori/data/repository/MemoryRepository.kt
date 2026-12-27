package com.kiyori.data.repository

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.DimensionCount
import com.ai.assistance.operit.data.model.DocumentChunk
import com.ai.assistance.operit.data.model.DocumentChunk_
import com.ai.assistance.operit.data.model.Embedding
import com.ai.assistance.operit.data.model.EmbeddingDimensionUsage
import com.ai.assistance.operit.data.model.EmbeddingRebuildProgress
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryExportData
import com.ai.assistance.operit.data.model.MemoryImportResult
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemoryLink
import com.ai.assistance.operit.data.model.MemoryProperty
import com.ai.assistance.operit.data.model.MemoryScoreMode
import com.ai.assistance.operit.data.model.MemorySearchDebugCandidate
import com.ai.assistance.operit.data.model.MemorySearchDebugInfo
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.ai.assistance.operit.data.model.MemoryTag
import com.ai.assistance.operit.data.model.MemoryTag_
import com.ai.assistance.operit.data.model.Memory_
import com.ai.assistance.operit.data.model.SerializableLink
import com.ai.assistance.operit.data.model.SerializableMemory
import com.kiyori.capability.ai.memory.MemoryGraph
import com.kiyori.capability.ai.memory.MemoryGraphEdge
import com.kiyori.capability.ai.memory.MemoryGraphNode
import com.kiyori.capability.ai.memory.MemoryGraphNodeType
import com.kiyori.data.audit.ConversationAuditRedactor
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.repository.memory.MemoryActivityEvent
import com.kiyori.data.repository.memory.MemoryActivityType
import com.kiyori.data.repository.memory.MemoryGovernanceStore
import com.kiyori.data.repository.memory.MemoryProposal
import com.kiyori.data.repository.memory.MemoryProposalAction
import com.kiyori.data.repository.memory.MemoryProposalStatus
import com.kiyori.platform.memory.KiyoriMemoryCore
import com.kiyori.platform.services.CloudEmbeddingService
import com.kiyori.platform.util.OperitPaths
import com.kiyori.platform.util.TextSegmenter
import com.kiyori.platform.util.vector.IndexItem
import com.kiyori.platform.util.vector.VectorIndexManager
import io.objectbox.Box
import io.objectbox.kotlin.boxFor
import io.objectbox.kotlin.query
import io.objectbox.query.QueryBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Repository for handling Memory data operations. It abstracts the data source (ObjectBox) from the
 * rest of the application.
 */
class MemoryRepository(private val context: Context, profileId: String) {

    companion object {
        /** Represents a strong link, e.g., "A is a B". */
        const val STRONG_LINK = 1.0f

        /** Represents a medium-strength link, e.g., "A is related to B". */
        const val MEDIUM_LINK = 0.7f

        /** Represents a weak link, e.g., "A is sometimes associated with B". */
        const val WEAK_LINK = 0.3f
        private val rebuildLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
        private val indexLocks = ConcurrentHashMap<String, Any>()
        private const val DANGLING_LINK_CLEANUP_INTERVAL_MS = 30_000L

        /**
         * 「未归类」在工具参数与结果渲染中的稳定标识。目录身份不能依赖界面语言：
         * 用本地化文案当路径会让同一条记忆在切换语言后落到另一个目录。
         */
        const val ROOT_FOLDER_TOKEN = "(root)"

        /** 目录占位记忆的稳定来源标识；标题可能来自旧版本的本地化文案。 */
        const val FOLDER_PLACEHOLDER_SOURCE = "folder_placeholder"
        private const val FOLDER_PLACEHOLDER_TITLE = ".folder_placeholder"
        private const val SEARCH_RRF_K = 60.0
        private const val SEARCH_KEYWORD_COVERAGE_BONUS = 0.6
        private const val SEARCH_RELEVANCE_THRESHOLD = 0.025
        // 过滤向量检索底噪：无关语料在稠密向量空间常落于 0.05~0.25，避免零关键词命中时将全库无关条目误判为命中。
        internal const val MIN_SEMANTIC_COSINE_SIMILARITY = 0.28f
        private val INDEX_KEY_SANITIZE_REGEX = Regex("[^a-zA-Z0-9._-]")

        fun normalizeFolderPath(folderPath: String?): String? {
            val raw = folderPath?.trim() ?: return null
            if (raw.isBlank()) return null

            val parts = raw.replace('\\', '/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotBlank() }

            return parts.takeIf { it.isNotEmpty() }?.joinToString("/")
        }

        /** 记忆库页面渲染的实体；不含 MemoryAutoSaveCandidate。 */
        private val OBSERVED_ENTITIES = setOf<Class<*>>(
            Memory::class.java, MemoryLink::class.java, DocumentChunk::class.java,
            MemoryTag::class.java, MemoryProperty::class.java,
        )

        fun validateFolderPath(path: String) {
            require(path.none { it.isISOControl() } && path.replace('\\', '/').split('/').none { it.trim() in listOf(".", "..") }) {
                "文件夹路径不能包含控制字符、. 或 .."
            }
        }

        private fun sanitizeIndexKey(raw: String): String {
            val normalized = raw.trim().ifBlank { "default" }
            return MemoryLibraryPolicy.digest(normalized).take(24)
        }
    }

    private val rebuildMutex = rebuildLocks.computeIfAbsent(profileId) { kotlinx.coroutines.sync.Mutex() }
    private val indexLock = indexLocks.computeIfAbsent(profileId) { Any() }
    private val store = ObjectBoxManager.get(context, profileId)
    private val memoryBox: Box<Memory> = store.boxFor()
    private val tagBox = store.boxFor<MemoryTag>()
    private val linkBox = store.boxFor<MemoryLink>()
    private val chunkBox = store.boxFor<DocumentChunk>()
    private val propertyBox = store.boxFor<MemoryProperty>()

    data class MemoryNeighborLink(
        val linkId: Long,
        val outgoing: Boolean,
        val type: String,
        val weight: Float,
        val description: String,
        val peer: Memory,
    )

    private val searchSettingsPreferences = MemorySearchSettingsPreferences(context, profileId)
    val governanceStore: MemoryGovernanceStore = MemoryGovernanceStore.forProfile(context, profileId)
    private val cloudEmbeddingService = CloudEmbeddingService(context)
    private val sanitizedProfileKey = sanitizeIndexKey(profileId)

    data class MemoryImportPreview(
        val version: String,
        val totalMemories: Int,
        val totalLinks: Int,
        val existingUuidCount: Int,
        val newUuidCount: Int,
        val documentCount: Int,
    )
    @Volatile
    private var lastDanglingCleanupAtMs: Long = 0L

    /**
     * 直接观察同一 BoxStore，覆盖 UI、工具、导入和备份写入；取消收集即释放订阅。
     * 只转发记忆库自己渲染的实体：自动整理候选项在后台频繁写入，放行会让页面反复重查。
     */
    fun observeChanges(): Flow<Unit> = callbackFlow {
        val subscription = store.subscribe().onlyChanges().observer { changed ->
            if (changed in OBSERVED_ENTITIES) trySend(Unit)
        }
        awaitClose { subscription.cancel() }
    }.buffer(Channel.CONFLATED)

    private fun normalizeStoredFolderPath(path: String?): String? =
        if (path?.trim() == ROOT_FOLDER_TOKEN) null else normalizeFolderPath(path)

    private suspend fun generateEmbedding(text: String, config: CloudEmbeddingConfig): Embedding? {
        return cloudEmbeddingService.generateEmbedding(config, text)
    }

    private fun markEmbedding(memory: Memory, config: CloudEmbeddingConfig) {
        memory.embeddingModelKey = if (memory.embedding == null) "" else MemoryLibraryPolicy.modelKey(config)
        memory.embeddingContentHash = if (memory.embedding == null) "" else MemoryLibraryPolicy.digest(generateTextForEmbedding(memory))
    }

    private fun markEmbedding(chunk: DocumentChunk, config: CloudEmbeddingConfig) {
        chunk.embeddingModelKey = if (chunk.embedding == null) "" else MemoryLibraryPolicy.modelKey(config)
        chunk.embeddingContentHash = if (chunk.embedding == null) "" else MemoryLibraryPolicy.digest(chunk.content)
    }

    private fun hasCurrentEmbedding(memory: Memory, config: CloudEmbeddingConfig = loadCloudEmbeddingConfig()): Boolean =
        MemoryLibraryPolicy.compatible(memory.embedding, memory.embeddingModelKey, memory.embeddingContentHash, config, generateTextForEmbedding(memory))

    private fun hasCurrentEmbedding(chunk: DocumentChunk, config: CloudEmbeddingConfig = loadCloudEmbeddingConfig()): Boolean =
        MemoryLibraryPolicy.compatible(chunk.embedding, chunk.embeddingModelKey, chunk.embeddingContentHash, config, chunk.content)

    private fun cosineSimilarity(left: Embedding, right: Embedding): Float {
        val leftVector = left.vector
        val rightVector = right.vector

        if (leftVector.isEmpty() || rightVector.isEmpty() || leftVector.size != rightVector.size) {
            return 0f
        }

        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0

        for (index in leftVector.indices) {
            val leftValue = leftVector[index].toDouble()
            val rightValue = rightVector[index].toDouble()
            dot += leftValue * rightValue
            leftNorm += leftValue * leftValue
            rightNorm += rightValue * rightValue
        }

        if (leftNorm <= 0.0 || rightNorm <= 0.0) {
            return 0f
        }

        return (dot / (sqrt(leftNorm) * sqrt(rightNorm))).toFloat()
    }

    /**
     * 对关键词做“切碎扩展”：
     * - 保留原词
     * - 使用 Jieba 分词补充分片
     *
     * 目的：在未开启语义检索时，提高中文长句与标题之间的匹配召回。
     */
    private fun expandKeywordToken(token: String): Set<String> {
        val normalized = token.trim().lowercase(Locale.ROOT)
        if (normalized.isBlank()) return emptySet()

        val expanded = linkedSetOf<String>()
        if (shouldKeepRawLexicalToken(normalized)) {
            expanded.add(normalized)
        }
        if (normalized.contains('*') || MemoryLexicalTerm.isIdentifier(normalized)) {
            return expanded
        }

        // 优先使用项目内已集成的 Jieba 分词，提升中文检索召回质量。
        val jiebaTokens = TextSegmenter.segment(normalized)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { shouldKeepRawLexicalToken(it) }
        expanded.addAll(jiebaTokens)

        return expanded.filterTo(linkedSetOf()) { shouldKeepRawLexicalToken(it) }
    }

    private data class TitleMatchCandidate(
        val memory: Memory,
        val matchedTokenCount: Int
    )

    private data class SearchScoreParts(
        var matchedKeywordTokenCount: Int = 0,
        var keywordScore: Double = 0.0,
        var tagScore: Double = 0.0,
        var reverseContainmentScore: Double = 0.0,
        var semanticScore: Double = 0.0,
        var edgeScore: Double = 0.0,
        var cognitiveScore: Double = 0.0,
        var activationScore: Double = 0.0,
        var isPinned: Boolean = false,
        var temporalStatus: String = MemoryCognitivePolicy.TEMPORAL_ACTIVE
    )

    internal data class SearchComputationResult(
        val memories: List<Memory>,
        val debug: MemorySearchDebugInfo,
        val previewChunks: Map<Long, List<DocumentChunk>> = emptyMap(),
    )

    internal data class ResolvedSearchWeights(
        val scoreMode: MemoryScoreMode,
        val effectiveKeywordWeight: Double,
        val effectiveTagWeight: Double,
        val effectiveSemanticWeight: Float,
        val effectiveEdgeWeight: Double,
        val semanticKeywordNormFactor: Double
    )

    private fun splitSearchKeywords(query: String): List<String> {
        if (MemoryLexicalTerm.isIdentifier(query.trim())) return listOf(query.trim())
        return if (query.contains('|')) {
            query.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            query.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    private val genericSearchTerms = setOf("清单", "列表", "记录", "资料", "内容", "信息", "相关", "说明", "问题", "文档")
    private fun isLongChinesePhrase(text: String) = text.length >= 10 && text.all { it.code in 0x4E00..0x9FFF }

    private fun buildLexicalQueryTokens(query: String, keywords: List<String>): List<String> {
        val merged = linkedSetOf<String>()
        if (keywords.isNotEmpty()) {
            if (MemoryLexicalTerm.isIdentifier(query.trim())) merged.add(query.trim().lowercase(Locale.ROOT))
            keywords.forEach { merged.addAll(expandKeywordToken(it)) }
        } else {
            merged.addAll(expandKeywordToken(query))
        }
        // Avoid matching an unrelated long question on a generic noun alone.
        if (isLongChinesePhrase(query)) merged.removeAll(genericSearchTerms)
        return merged
            .filter { shouldKeepRawLexicalToken(it) || MemoryLexicalTerm.isIdentifier(it) }
            .distinct()
            .sortedByDescending { it.length }
            .take(32)
    }

    private fun isFolderPlaceholderMemory(memory: Memory): Boolean {
        val title = memory.title.trim()
        return memory.source == FOLDER_PLACEHOLDER_SOURCE || title == FOLDER_PLACEHOLDER_TITLE ||
            title == context.getString(R.string.memory_repository_folder_description_title)
    }

    private fun resolveSearchWeights(
        scoreMode: MemoryScoreMode,
        keywordWeight: Float,
        tagWeight: Float,
        semanticWeight: Float,
        edgeWeight: Float,
        keywordCount: Int
    ): ResolvedSearchWeights {
        val normalizedKeywordWeight = keywordWeight.coerceAtLeast(0.0f).toDouble()
        val normalizedTagWeight = tagWeight.coerceAtLeast(0.0f).toDouble()
        val normalizedSemanticWeight = semanticWeight.coerceAtLeast(0.0f)
        val normalizedEdgeWeight = edgeWeight.coerceAtLeast(0.0f).toDouble()
        val (modeKeywordMultiplier, modeSemanticMultiplier, modeEdgeMultiplier) = when (scoreMode) {
            MemoryScoreMode.BALANCED -> Triple(1.0, 1.0, 1.0)
            MemoryScoreMode.KEYWORD_FIRST -> Triple(1.3, 0.8, 0.9)
            MemoryScoreMode.SEMANTIC_FIRST -> Triple(0.8, 1.3, 1.1)
        }
        val semanticKeywordNormFactor =
            if (keywordCount > 0) 1.0 / sqrt(keywordCount.toDouble()) else 1.0

        return ResolvedSearchWeights(
            scoreMode = scoreMode,
            effectiveKeywordWeight = normalizedKeywordWeight * modeKeywordMultiplier,
            effectiveTagWeight = normalizedTagWeight * modeKeywordMultiplier,
            effectiveSemanticWeight = normalizedSemanticWeight * modeSemanticMultiplier.toFloat(),
            effectiveEdgeWeight = normalizedEdgeWeight * modeEdgeMultiplier,
            semanticKeywordNormFactor = semanticKeywordNormFactor
        )
    }

    private fun computeRrfBaseScore(rank: Int): Double {
        return 1.0 / (SEARCH_RRF_K + rank)
    }

    private fun computeKeywordCoverageMultiplier(
        matchedTokenCount: Int,
        totalTokenCount: Int
    ): Double {
        if (matchedTokenCount <= 0 || totalTokenCount <= 0) return 1.0
        val coverageRatio = matchedTokenCount.toDouble() / totalTokenCount.toDouble()
        return 1.0 + (SEARCH_KEYWORD_COVERAGE_BONUS * coverageRatio)
    }

    internal fun computeSemanticWeightedScore(
        rank: Int,
        baseImportance: Float,
        similarity: Float,
        resolvedWeights: ResolvedSearchWeights
    ): Double {
        if (!similarity.isFinite() || similarity < MIN_SEMANTIC_COSINE_SIMILARITY) return 0.0
        val normalizedImportance = baseImportance.coerceAtLeast(0.0f).toDouble()
        val rankScore = computeRrfBaseScore(rank)
        val similarityScore = similarity * resolvedWeights.effectiveSemanticWeight
        return ((rankScore * sqrt(normalizedImportance)) + similarityScore) *
            resolvedWeights.semanticKeywordNormFactor
    }

    private fun vectorIndexDir(): File = OperitPaths.vectorIndexDir(context)

    private fun currentProfileMemoryIndexFiles(): List<File> {
        val prefix = "memory_hnsw_${sanitizedProfileKey}_"
        return vectorIndexDir()
            .listFiles()
            ?.filter { file -> file.name.startsWith(prefix) && file.name.endsWith(".idx") }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    private fun currentProfileDocumentIndexFiles(): List<File> {
        val prefix = "doc_index_${sanitizedProfileKey}_"
        return vectorIndexDir()
            .listFiles()
            ?.filter { file -> file.name.startsWith(prefix) && file.name.endsWith(".hnsw") }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    private fun memoryIndexFileForDimension(dimension: Int): File {
        return File(vectorIndexDir(), "memory_hnsw_${sanitizedProfileKey}_${MemoryLibraryPolicy.modelKey(loadCloudEmbeddingConfig()).take(16)}_${dimension}.idx")
    }

    private fun documentIndexFile(memoryId: Long, dimension: Int, modelKey: String): File {
        return File(vectorIndexDir(), "doc_index_${sanitizedProfileKey}_${memoryId}_${modelKey.take(16)}_${dimension}.hnsw")
    }

    private fun deleteOwnedDocumentIndex(memoryId: Long, path: String?) {
        val file = path?.let(::File) ?: return
        // 旧备份可能携带其他空间或其他文档的绝对路径。数据库中的字符串不是删除授权。
        val prefix = "doc_index_${sanitizedProfileKey}_${memoryId}_"
        if (file.absoluteFile.parentFile != vectorIndexDir().absoluteFile ||
            !file.name.startsWith(prefix) ||
            !file.name.removePrefix(prefix).matches(Regex("[0-9a-f]{16}_[1-9][0-9]*[.]hnsw")) ||
            !file.isFile || Files.isSymbolicLink(file.toPath())
        ) return
        deleteIndexFileIfExists(file)
    }

    private fun parseMemoryIndexDimension(file: File): Int? {
        val prefix = "memory_hnsw_${sanitizedProfileKey}_"
        val name = file.name
        if (!name.startsWith(prefix) || !name.endsWith(".idx")) return null
        return name
            .removePrefix(prefix)
            .removeSuffix(".idx")
            .substringAfterLast('_')
            .toIntOrNull()
    }

    private fun deleteIndexFileIfExists(file: File?) {
        if (file != null && file.exists()) {
            require(file.canonicalFile.parentFile == vectorIndexDir().canonicalFile) { "索引路径超出应用向量目录" }
            check(file.delete()) { "无法更新向量索引，请检查存储空间" }
        }
    }

    private fun loadChunksForDocument(memory: Memory): List<DocumentChunk> {
        memory.documentChunks.reset()
        return memory.documentChunks.sortedBy { it.chunkIndex }
    }

    private fun countDocumentChunkIndexableItems(memory: Memory): Int {
        if (!memory.isDocumentNode) return 0
        val chunks = loadChunksForDocument(memory)
        val targetDimension = resolveDocumentIndexDimension(chunks, forcedDimension = null) ?: return 0
        return chunks.count { chunk ->
            val vector = chunk.embedding?.vector
            vector != null && vector.isNotEmpty() && vector.size == targetDimension
        }
    }

    private fun createMemoryIndexItem(memory: Memory): IndexItem<Long, Long>? {
        if (!hasCurrentEmbedding(memory)) return null
        val embedding = memory.embedding ?: return null
        if (embedding.vector.isEmpty()) return null
        return IndexItem(
            id = memory.id,
            vector = embedding.vector,
            version = memory.updatedAt.time,
            value = memory.id
        )
    }

    private fun createChunkIndexItem(chunk: DocumentChunk, config: CloudEmbeddingConfig): IndexItem<Long, Long>? {
        if (!hasCurrentEmbedding(chunk, config)) return null
        val embedding = chunk.embedding ?: return null
        if (embedding.vector.isEmpty()) return null
        return IndexItem(
            id = chunk.id,
            vector = embedding.vector,
            version = chunk.id,
            value = chunk.id
        )
    }

    // HNSW 的删除会保留 tombstone，直接增量 add 容易命中容量异常，因此按维度重建活跃记忆索引。
    private fun rebuildMemoryVectorIndexForDimension(
        dimension: Int,
        excludedMemoryId: Long? = null
    ): Int {
        return synchronized(indexLock) {
            if (dimension <= 0) return 0

            val items = memoryBox.all
                .asSequence()
                .filter { memory -> excludedMemoryId == null || memory.id != excludedMemoryId }
                .mapNotNull { memory ->
                    val itemDimension = memory.embedding?.vector?.size ?: return@mapNotNull null
                    if (itemDimension != dimension) return@mapNotNull null
                    createMemoryIndexItem(memory)
                }
                .toList()

            val indexFile = memoryIndexFileForDimension(dimension)
            deleteIndexFileIfExists(indexFile)
            if (items.isEmpty()) return 0

            val manager = VectorIndexManager<IndexItem<Long, Long>, Long>(
                dimensions = dimension,
                maxElements = items.size.coerceAtLeast(1),
                indexFile = indexFile
            )
            items.forEach { item ->
                manager.addItem(item)
            }
            manager.save()
            manager.close()
            return items.size
        }
    }

    private fun rebuildAffectedMemoryVectorIndices(
        dimensions: Collection<Int?>,
        excludedMemoryId: Long? = null
    ): Unit {
        return synchronized(indexLock) {
            dimensions
                .asSequence()
                .mapNotNull { it?.takeIf { dimension -> dimension > 0 } }
                .distinct()
                .forEach { dimension ->
                    rebuildMemoryVectorIndexForDimension(
                        dimension = dimension,
                        excludedMemoryId = excludedMemoryId
                    )
                }
        }
    }

    private fun addMemoryToIndexInternal(memory: Memory, previousDimension: Int? = null): Unit {
        return synchronized(indexLock) {
            // 仅使受影响派生索引失效，下一次查询重建一次；普通 CRUD 在同一锁内先失效后提交。
            // 批量写入不再对每条记录重建整库，避免 O(n²) 写放大。
            listOf(previousDimension, memory.embedding?.vector?.size).filterNotNull().distinct().forEach {
                deleteIndexFileIfExists(memoryIndexFileForDimension(it))
            }
            if (memory.isDocumentNode) {
                currentProfileDocumentIndexFiles().filter { it.name.startsWith("doc_index_${sanitizedProfileKey}_${memory.id}_") }
                    .forEach { deleteOwnedDocumentIndex(memory.id, it.absolutePath) }
            }
        }
    }

    private fun removeMemoryFromIndexInternal(memory: Memory): Unit {
        return synchronized(indexLock) {
            val expected = if (memory.isDocumentNode) DocumentIndexRevision(memory) else null
            if (expected != null) currentDocument(expected)
            rebuildAffectedMemoryVectorIndices(
                dimensions = listOf(memory.embedding?.vector?.size),
                excludedMemoryId = memory.id,
            )
            if (expected != null) publishChunkPathIfCurrent(expected, null)
        }
    }

    private fun rebuildAllMemoryVectorIndices(onItemIndexed: (() -> Unit)? = null): Int {
        return synchronized(indexLock) {
            val memoriesByDimension = memoryBox.all
                .mapNotNull { memory ->
                    val item = createMemoryIndexItem(memory) ?: return@mapNotNull null
                    val dimension = memory.embedding?.vector?.size ?: return@mapNotNull null
                    dimension to item
                }
                .groupBy(
                    keySelector = { it.first },
                    valueTransform = { it.second }
                )

            currentProfileMemoryIndexFiles().forEach { deleteIndexFileIfExists(it) }
            var indexedCount = 0

            memoriesByDimension.forEach { (dimension, items) ->
                val manager = VectorIndexManager<IndexItem<Long, Long>, Long>(
                    dimensions = dimension,
                    maxElements = items.size.coerceAtLeast(1),
                    indexFile = memoryIndexFileForDimension(dimension)
                )
                items.forEach { item ->
                    manager.addItem(item)
                    indexedCount += 1
                    onItemIndexed?.invoke()
                }
                manager.save()
                manager.close()
            }

            return indexedCount
        }
    }

    private fun resolveDocumentIndexDimension(chunks: List<DocumentChunk>, forcedDimension: Int?): Int? {
        if (forcedDimension != null) {
            return chunks
                .any { it.embedding?.vector?.size == forcedDimension }
                .takeIf { it }
                ?.let { forcedDimension }
        }

        return chunks
            .mapNotNull { it.embedding?.vector?.size?.takeIf { dimension -> dimension > 0 } }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
    }

    /** 空间由当前 Repository 和索引锁绑定。只捕获标量，不能在等待嵌入后再按旧实体懒读修订。 */
    private class DocumentIndexRevision(memory: Memory) {
        val id = memory.id
        val previousPath = memory.chunkIndexFilePath
        private val uuid = memory.uuid
        private val modified = memory.updatedAt.time
        private val revision = MemoryCognitivePolicy.revision(memory)
        private val archived = memory.archived
        private val digest = MemoryLibraryPolicy.digest(memory.content)

        fun matches(current: Memory): Boolean =
            current.id == id && current.uuid == uuid && current.isDocumentNode &&
                current.archived == archived && current.updatedAt.time == modified &&
                MemoryCognitivePolicy.revision(current) == revision &&
                MemoryLibraryPolicy.digest(current.content) == digest
    }

    private fun currentDocument(expected: DocumentIndexRevision): Memory {
        val current = checkNotNull(memoryBox.get(expected.id)) { "文档已被删除，请重新检索" }
        check(expected.matches(current)) { "文档已改变，请重新检索" }
        check(current.chunkIndexFilePath == expected.previousPath) { "文档索引已改变，请重新检索" }
        return current
    }

    /** 调用方持有空间索引锁。耗时建图、序列化均已结束，事务内只复核、改路径和原子移动。 */
    private fun publishChunkPathIfCurrent(
        expected: DocumentIndexRevision,
        target: File?,
        staged: File? = null,
    ) {
        require((target == null) == (staged == null))
        store.runInTx {
            val current = currentDocument(expected)
            if (current.chunkIndexFilePath != target?.absolutePath) {
                current.chunkIndexFilePath = target?.absolutePath
                memoryBox.put(current)
            }
            if (target != null) {
                check(!Files.isSymbolicLink(target.toPath())) { "索引目标路径异常，请检查存储" }
                Files.move(
                    requireNotNull(staged).toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                )
            }
        }
        if (expected.previousPath != target?.absolutePath) {
            deleteOwnedDocumentIndex(expected.id, expected.previousPath)
        }
    }

    internal fun rebuildDocumentChunkIndex(
        memory: Memory,
        forcedDimension: Int? = null,
        config: CloudEmbeddingConfig = loadCloudEmbeddingConfig(),
        onItemIndexed: (() -> Unit)? = null
    ): Int {
        return synchronized(indexLock) {
            if (!memory.isDocumentNode) return 0

            val expected = DocumentIndexRevision(memory)
            val current = currentDocument(expected)
            val modelKey = MemoryLibraryPolicy.modelKey(config)
            fun checkModel() {
                check(MemoryLibraryPolicy.modelKey(loadCloudEmbeddingConfig()) == modelKey) {
                    "嵌入配置已改变，请重新构建"
                }
            }
            val chunks = loadChunksForDocument(current)
            val hasEmbeddings = chunks.any { chunk ->
                val vector = chunk.embedding?.vector
                vector != null && vector.isNotEmpty()
            }
            val targetDimension = resolveDocumentIndexDimension(chunks, forcedDimension)
            if (targetDimension == null) {
                if (forcedDimension != null && hasEmbeddings) {
                    return 0
                }
                checkModel()
                publishChunkPathIfCurrent(expected, null)
                return 0
            }

            val compatibleItems = chunks
                .mapNotNull { chunk ->
                    val embedding = chunk.embedding ?: return@mapNotNull null
                    if (embedding.vector.size != targetDimension) return@mapNotNull null
                    createChunkIndexItem(chunk, config)
                }

            val targetFile = documentIndexFile(expected.id, targetDimension, modelKey)
            if (compatibleItems.isEmpty()) {
                checkModel()
                publishChunkPathIfCurrent(expected, null)
                return 0
            }

            // VectorIndexManager 会尝试加载已存在的路径，故使用本次独有且尚不存在的同目录文件。
            val staged = File(targetFile.parentFile, "doc_index_pending_${UUID.randomUUID()}.hnsw")
            check(!staged.exists() && !Files.isSymbolicLink(staged.toPath())) { "索引临时路径已存在，请重试" }
            try {
                val manager = VectorIndexManager<IndexItem<Long, Long>, Long>(
                    dimensions = targetDimension,
                    maxElements = compatibleItems.size,
                    indexFile = staged,
                )
                try {
                    compatibleItems.forEach { item ->
                        manager.addItem(item)
                        onItemIndexed?.invoke()
                    }
                    manager.save()
                } finally {
                    manager.close()
                }
                checkModel()
                publishChunkPathIfCurrent(expected, targetFile, staged)
            } catch (failure: Throwable) {
                // 成功时暂存已随原子移动消失。失败清理不能吞掉版本冲突或保存错误。
                runCatching { Files.deleteIfExists(staged.toPath()) }
                    .onFailure { failure.addSuppressed(it) }
                throw failure
            }

            return compatibleItems.size
        }
    }

    private fun rebuildAllDocumentChunkIndices(config: CloudEmbeddingConfig, onItemIndexed: (() -> Unit)? = null): Int {
        return synchronized(indexLock) {
            var indexedCount = 0

            memoryBox.all
                .filter { it.isDocumentNode }
                .forEach { memory ->
                    indexedCount += rebuildDocumentChunkIndex(memory, config = config, onItemIndexed = onItemIndexed)
                }

            return indexedCount
        }
    }

    private fun ensureMemoryVectorIndex(dimension: Int): VectorIndexManager<IndexItem<Long, Long>, Long>? {
        return synchronized(indexLock) {
            val targetFile = memoryIndexFileForDimension(dimension)
            if (!targetFile.exists()) {
                rebuildAllMemoryVectorIndices()
            }
            if (!targetFile.exists()) return null
            return VectorIndexManager(
                dimensions = dimension,
                maxElements = 1,
                indexFile = targetFile
            )
        }
    }

    private fun ensureDocumentChunkIndex(
        expected: DocumentIndexRevision,
        dimension: Int,
        config: CloudEmbeddingConfig,
    ): VectorIndexManager<IndexItem<Long, Long>, Long>? {
        return synchronized(indexLock) {
            val memory = currentDocument(expected)
            val key = MemoryLibraryPolicy.modelKey(config)
            check(key == MemoryLibraryPolicy.modelKey(loadCloudEmbeddingConfig())) { "嵌入配置已改变，请重新检索" }
            val targetFile = documentIndexFile(expected.id, dimension, key)
            if (memory.chunkIndexFilePath != targetFile.absolutePath || !targetFile.exists()) {
                if (rebuildDocumentChunkIndex(memory, forcedDimension = dimension, config = config) == 0) return null
            }
            check(targetFile.isFile && !Files.isSymbolicLink(targetFile.toPath())) { "文档索引不可用，请重新构建" }
            return VectorIndexManager(
                dimensions = dimension,
                maxElements = 1,
                indexFile = targetFile
            )
        }
    }

    private fun getSemanticMemoryCandidatesFromIndex(queryEmbedding: Embedding): List<Pair<Memory, Float>> {
        return synchronized(indexLock) {
            val manager = ensureMemoryVectorIndex(queryEmbedding.vector.size) ?: return emptyList()
            val availableCount = manager.size()
            if (availableCount <= 0) {
                manager.close()
                return emptyList()
            }
            val nearest = manager.findNearest(
                queryEmbedding.vector,
                availableCount
            )
            manager.close()
            if (nearest.isEmpty()) return emptyList()

            val ids = nearest.map { it.value }.distinct()
            val memoryById = memoryBox.get(ids).filterNotNull().associateBy { it.id }
            return ids.mapNotNull { memoryId ->
                val memory = memoryById[memoryId] ?: return@mapNotNull null
                if (!hasCurrentEmbedding(memory)) return@mapNotNull null
                val memoryEmbedding = memory.embedding ?: return@mapNotNull null
                if (memoryEmbedding.vector.size != queryEmbedding.vector.size) return@mapNotNull null
                val similarity = cosineSimilarity(queryEmbedding, memoryEmbedding)
                if (!similarity.isFinite() || similarity < MIN_SEMANTIC_COSINE_SIMILARITY) return@mapNotNull null
                memory to similarity
            }
        }
    }

    private fun getSemanticChunkCandidatesFromIndex(
        expected: DocumentIndexRevision,
        queryEmbedding: Embedding,
        config: CloudEmbeddingConfig,
    ): List<Pair<DocumentChunk, Float>> {
        return synchronized(indexLock) {
            val manager = ensureDocumentChunkIndex(expected, queryEmbedding.vector.size, config) ?: return emptyList()
            val availableCount = manager.size()
            if (availableCount <= 0) {
                manager.close()
                return emptyList()
            }
            val nearest = manager.findNearest(
                queryEmbedding.vector,
                availableCount
            )
            manager.close()
            if (nearest.isEmpty()) return emptyList()

            val ids = nearest.map { it.value }.distinct()
            val chunkById = chunkBox.get(ids).filterNotNull().associateBy { it.id }
            return ids.mapNotNull { chunkId ->
                val chunk = chunkById[chunkId] ?: return@mapNotNull null
                if (chunk.memory.targetId != expected.id || !hasCurrentEmbedding(chunk, config)) return@mapNotNull null
                val chunkEmbedding = chunk.embedding ?: return@mapNotNull null
                if (chunkEmbedding.vector.size != queryEmbedding.vector.size) return@mapNotNull null
                val similarity = cosineSimilarity(queryEmbedding, chunkEmbedding)
                if (!similarity.isFinite() || similarity < MIN_SEMANTIC_COSINE_SIMILARITY) return@mapNotNull null
                chunk to similarity
            }
        }
    }

    private fun shouldKeepRawLexicalToken(token: String): Boolean {
        val normalized = token.trim().lowercase(Locale.ROOT)
        if (normalized.isBlank()) return false

        return if (isWildcardLexicalToken(normalized)) {
            shouldKeepWildcardLexicalToken(normalized)
        } else {
            shouldKeepPlainLexicalToken(normalized)
        }
    }

    private fun isWildcardLexicalToken(token: String): Boolean {
        return token.contains('*') && token != "*"
    }

    private fun shouldKeepPlainLexicalToken(token: String): Boolean {
        return isSearchableLexicalBody(token)
    }

    private fun shouldKeepWildcardLexicalToken(token: String): Boolean {
        if ("\\*" in token) return token.length <= 128
        val literalBody = token.split('*').joinToString(separator = "") { it.trim() }
        if (literalBody.isBlank()) return false
        return isSearchableLexicalBody(literalBody)
    }

    private fun isSearchableLexicalBody(text: String): Boolean {
        if (text.length !in 2..24) return false
        return text.any { ch -> ch.isLetterOrDigit() || ch.code in 0x4E00..0x9FFF }
    }

    internal fun documentTerms(query: String): List<MemoryLexicalTerm> {
        val keywords = splitSearchKeywords(query)
        return (keywords + buildLexicalQueryTokens(query, keywords)).distinct().take(32).map(::MemoryLexicalTerm)
    }

    internal fun searchInlineChunks(chunks: List<String>, query: String, limit: Int): List<IndexedValue<String>> {
        val tokens = documentTerms(query)
        return chunks.withIndex().mapNotNull { chunk ->
            val matches = tokens.count { it.find(chunk.value) != null }
            if (matches == 0) null else chunk to matches
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    private fun queryLexicalCandidatesByFragments(
        rawQuery: String,
        fragments: List<String>,
        scopedMemories: List<Memory>,
        previewChunks: MutableMap<Long, MutableList<DocumentChunk>>?,
    ): List<MemoryRetrievalScorer.LexicalCandidate> {
        if (fragments.isEmpty() || scopedMemories.isEmpty()) return emptyList()

        val scopedMemoryIds = scopedMemories.filter { it.isDocumentNode }.mapTo(hashSetOf()) { it.id }
        val chunkMatchesByFragment = HashMap<String, Set<Long>>(fragments.size)

        fragments.forEach { fragment ->
            // DB 先用最长字面片段缩小候选，再验证通配顺序；不能把 a*b 当成 ab。
            val term = MemoryLexicalTerm(fragment)
            val anchor = term.anchor
            val documentMatches = if (anchor.isNotEmpty() && scopedMemoryIds.isNotEmpty()) {
                chunkBox.query(DocumentChunk_.content.contains(anchor, QueryBuilder.StringOrder.CASE_INSENSITIVE))
                    .build().use { query ->
                        query.find().asSequence()
                            .filter {
                                it.memory.targetId in scopedMemoryIds && term.find(it.content) != null
                            }
                            .onEach { chunk ->
                                val matches = previewChunks?.getOrPut(chunk.memory.targetId) { mutableListOf() }
                                if (matches != null && matches.size < 3 && matches.none { it.id == chunk.id }) matches.add(chunk)
                            }
                            .map { it.memory.targetId }
                            .toHashSet()
                    }
            } else {
                emptySet()
            }
            if (documentMatches.isNotEmpty()) {
                chunkMatchesByFragment[fragment] = documentMatches
            }
        }

        return MemoryRetrievalScorer.scoreLexicalCandidates(
            rawQuery = rawQuery,
            fragments = fragments,
            scopedMemories = scopedMemories,
            chunkMatchesByFragment = chunkMatchesByFragment,
        )
    }

    private fun queryTagCandidatesByFragments(
        fragments: List<String>,
        scopedMemories: List<Memory>
    ): List<TitleMatchCandidate> {
        if (fragments.isEmpty() || scopedMemories.isEmpty()) return emptyList()

        val terms = fragments.map(::MemoryLexicalTerm)
        return scopedMemories
            .mapNotNull { memory ->
                val tagNames = memory.tags.map { it.name }
                if (tagNames.isEmpty()) return@mapNotNull null

                val matchedTokenCount = terms.count { term ->
                    tagNames.any { tagName -> term.find(tagName) != null }
                }
                if (matchedTokenCount <= 0) return@mapNotNull null

                TitleMatchCandidate(
                    memory = memory,
                    matchedTokenCount = matchedTokenCount
                )
            }
            .sortedWith(
                compareByDescending<TitleMatchCandidate> { it.matchedTokenCount }
                    .thenByDescending { it.memory.importance }
                    .thenByDescending { it.memory.updatedAt.time }
            )
    }
    
    /**
     * 从外部文档创建记忆。
     * @param title 文档记忆的标题。
     * @param filePath 文档的路径。
     * @param fileContent 文档的文本内容。
     * @param folderPath 文件夹路径。
     * @return 创建的Memory对象。
     */
    suspend fun createMemoryFromDocument(documentName: String, originalPath: String, text: String, folderPath: String = ""): Memory = withContext(Dispatchers.IO) {
        validateFolderPath(folderPath)
        require(documentName.isNotBlank()) { "资料名称不能为空" }
        val safeText = ConversationAuditRedactor.redactText(text).value
        val parts = MemoryLibraryPolicy.chunks(safeText)
        fun existingImport(): Memory? = memoryBox.query(Memory_.documentPath.equal(originalPath)).build().use { query ->
            query.find().firstOrNull { existing -> existing.isDocumentNode && !existing.archived &&
                normalizeStoredFolderPath(existing.folderPath) == normalizeStoredFolderPath(folderPath) &&
                loadChunksForDocument(existing).sortedBy { it.chunkIndex }.map { it.content } == parts }
        }
        synchronized(indexLock) { existingImport()?.let { return@withContext it } }
        val cloudConfig = loadCloudEmbeddingConfig()
        val documentMemory = Memory(
            title = documentName.trim(),
            content = safeText.take(1000),
            source = "document_import",
            libraryKind = MemoryLibraryPolicy.KNOWLEDGE,
            isDocumentNode = true,
            documentPath = originalPath,
            folderPath = normalizeStoredFolderPath(folderPath)
        )
        documentMemory.embedding = generateEmbedding(generateTextForEmbedding(documentMemory), cloudConfig)
        markEmbedding(documentMemory, cloudConfig)
        val chunks = parts.mapIndexed { index, part ->
            DocumentChunk(content = part, chunkIndex = index).also { chunk ->
                chunk.embedding = generateEmbedding(part, cloudConfig)
                markEmbedding(chunk, cloudConfig)
            }
        }
        synchronized(indexLock) {
            existingImport()?.let { return@withContext it }
            addMemoryToIndexInternal(documentMemory)
            store.runInTx {
                requireUniqueTitle(documentMemory)
                memoryBox.put(documentMemory)
                chunks.forEach { it.memory.target = documentMemory }
                chunkBox.put(chunks)
            }
        }
        documentMemory
    }

    /**
     * 生成带有元数据（可信度、重要性）的文本，用于embedding。
     */
    private fun generateTextForEmbedding(memory: Memory): String {
        return if (isFolderPlaceholderMemory(memory)) "" else "${memory.title}\n${memory.content}"
    }

    // --- Memory CRUD Operations ---

    /** 必须在事实提交的同一事务调用；网络等待前的预检不能阻止两个并发创建。 */
    private fun requireUniqueTitle(memory: Memory, aiOnly: Boolean = false) {
        if (memory.archived || isFolderPlaceholderMemory(memory)) return
        memoryBox.query(Memory_.title.equal(memory.title, QueryBuilder.StringOrder.CASE_SENSITIVE))
            .build().use { query ->
                query.find().firstOrNull { existing ->
                    existing.id != memory.id && !existing.archived &&
                        normalizeStoredFolderPath(existing.folderPath) == normalizeStoredFolderPath(memory.folderPath) &&
                        MemoryLibraryPolicy.kind(existing) == MemoryLibraryPolicy.kind(memory)
                }?.let { existing ->
                    if (aiOnly) requireAiAccess(existing)
                    throw IllegalArgumentException("同目录已存在同名条目（uuid: ${existing.uuid}），请更新已有条目或更换标题。")
                }
            }
    }

    /**
     * Creates or updates a memory, automatically generating its embedding.
     * @param memory The memory object to be saved.
     * @return The ID of the saved memory.
     */
    suspend fun saveMemory(memory: Memory): Long = withContext(Dispatchers.IO){
        val expectedUpdatedAt = memory.updatedAt.time
        val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
        val previousDimension = memory.id.takeIf { it > 0L }
            ?.let { existingId -> memoryBox.get(existingId)?.embedding?.vector?.size }
        memory.title = ConversationAuditRedactor.redactText(memory.title.trim()).value
        memory.content = ConversationAuditRedactor.redactText(memory.content).value
        memory.source = ConversationAuditRedactor.redactText(memory.source).value
        memory.folderPath?.let(::validateFolderPath)
        memory.folderPath = normalizeStoredFolderPath(memory.folderPath)
        memory.credibility = memory.credibility.coerceIn(0.0f, 1.0f)
        memory.importance = memory.importance.coerceIn(0.0f, 1.0f)
        val textForEmbedding = generateTextForEmbedding(memory)
        if (textForEmbedding.isNotBlank()) {
            memory.embedding = generateEmbedding(textForEmbedding, cloudConfig)
        }
        markEmbedding(memory, cloudConfig)
        memory.updatedAt = Date(maxOf(System.currentTimeMillis(), expectedUpdatedAt + 1))
        synchronized(indexLock) {
            // 缓存失效先于事实提交：磁盘错误不能让已保存条目表现为失败并诱发重复创建。
            addMemoryToIndexInternal(memory, previousDimension = previousDimension)
            store.callInTx(java.util.concurrent.Callable {
                if (memory.id != 0L) check(memoryBox.get(memory.id)?.updatedAt?.time == expectedUpdatedAt) {
                    "条目已被其他操作修改，请刷新后重试"
                }
                requireUniqueTitle(memory)
                memoryBox.put(memory)
            })
        }
    }

    /**
     * Finds a memory by its ID.
     * @param id The ID of the memory to find.
     * @return The found Memory object, or null if not found.
     */
    private fun applyPropertiesInTx(memory: Memory, updates: Map<String, String?>) {
        if (updates.isEmpty()) return
        runCatching { memory.properties.reset() }
        val toRemoveFromBox = mutableListOf<Long>()
        updates.forEach { (key, value) ->
            val existing = memory.properties.filter { it.key == key }
            if (value == null) {
                existing.forEach { prop ->
                    memory.properties.remove(prop)
                    if (prop.id != 0L) toRemoveFromBox += prop.id
                }
            } else if (existing.isEmpty()) {
                memory.properties.add(MemoryProperty(key = key, value = value))
            } else {
                val primary = existing.first()
                primary.value = value
                if (primary.id != 0L) propertyBox.put(primary)
                existing.drop(1).forEach { dup ->
                    memory.properties.remove(dup)
                    if (dup.id != 0L) toRemoveFromBox += dup.id
                }
            }
        }
        if (toRemoveFromBox.isNotEmpty()) {
            propertyBox.removeByIds(toRemoveFromBox)
        }
    }

    suspend fun setArchived(id: Long, archived: Boolean) = withContext(Dispatchers.IO) {
        val updated = store.callInTx(java.util.concurrent.Callable {
            val memory = requireNotNull(memoryBox.get(id)) { "条目已被删除" }
            if (memory.archived == archived) return@Callable memory
            memory.archived = archived
            if (!archived) {
                requireUniqueTitle(memory)
            }
            val nextRevision = MemoryCognitivePolicy.read(memory).revision + 1
            applyPropertiesInTx(memory, mapOf(MemoryCognitivePolicy.PROP_REVISION to nextRevision.toString()))
            memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
            memoryBox.put(memory)
            memory
        })
        governanceStore.recordActivity(
            MemoryActivityEvent(
                type = if (archived) MemoryActivityType.ARCHIVED else MemoryActivityType.RESTORED,
                targetUuid = updated.uuid,
                targetTitle = updated.title,
                origin = MemoryCognitivePolicy.ORIGIN_USER_MANUAL,
                targetRevision = MemoryCognitivePolicy.read(updated).revision,
                reversible = true,
            )
        )
    }

    suspend fun setAiEnabled(id: Long, enabled: Boolean): Memory = withContext(Dispatchers.IO) {
        val updated = store.callInTx(java.util.concurrent.Callable {
            val memory = requireNotNull(memoryBox.get(id)) { "条目已被删除" }
            val nextRevision = MemoryCognitivePolicy.read(memory).revision + 1
            applyPropertiesInTx(
                memory,
                mapOf(
                    MemoryCognitivePolicy.PROP_AI_ENABLED to if (enabled) null else "false",
                    MemoryCognitivePolicy.PROP_REVISION to nextRevision.toString(),
                )
            )
            memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
            memoryBox.put(memory)
            memory
        })
        governanceStore.recordActivity(
            MemoryActivityEvent(
                type = if (enabled) MemoryActivityType.AI_ENABLED else MemoryActivityType.AI_DISABLED,
                targetUuid = updated.uuid,
                targetTitle = updated.title,
                origin = MemoryCognitivePolicy.ORIGIN_USER_MANUAL,
                targetRevision = MemoryCognitivePolicy.read(updated).revision,
                reversible = true,
            )
        )
        updated
    }

    suspend fun batchSetAiEnabled(memoryIds: List<Long>, enabled: Boolean): Int = withContext(Dispatchers.IO) {
        if (memoryIds.isEmpty()) return@withContext 0
        store.callInTx(java.util.concurrent.Callable {
            var count = 0
            memoryIds.distinct().forEach { id ->
                val memory = memoryBox.get(id) ?: return@forEach
                val current = MemoryCognitivePolicy.read(memory)
                if (current.aiEnabled != enabled) {
                    applyPropertiesInTx(
                        memory,
                        mapOf(
                            MemoryCognitivePolicy.PROP_AI_ENABLED to if (enabled) null else "false",
                            MemoryCognitivePolicy.PROP_REVISION to (current.revision + 1).toString(),
                        )
                    )
                    memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
                    memoryBox.put(memory)
                    count++
                }
            }
            count
        })
    }

    private fun applyPinnedInTx(memory: Memory, pinned: Boolean) {
        applyPropertiesInTx(memory, mapOf(
            MemoryCognitivePolicy.PROP_PINNED to if (pinned) "true" else null,
            MemoryCognitivePolicy.PROP_REVISION to (MemoryCognitivePolicy.revision(memory) + 1).toString(),
        ))
    }

    suspend fun setPinned(id: Long, pinned: Boolean): Memory = withContext(Dispatchers.IO) {
        store.callInTx(java.util.concurrent.Callable {
            val memory = requireNotNull(memoryBox.get(id)) { "条目已被删除" }
            applyPinnedInTx(memory, pinned)
            memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
            memoryBox.put(memory)
            memory
        })
    }

    suspend fun batchSetArchived(memoryIds: List<Long>, archived: Boolean): Int = withContext(Dispatchers.IO) {
        if (memoryIds.isEmpty()) return@withContext 0
        store.callInTx(java.util.concurrent.Callable {
            val distinctIds = memoryIds.distinct()
            val records = distinctIds.mapNotNull { memoryBox.get(it) }
            if (!archived) {
                val batchKeys = mutableSetOf<Triple<String, String?, String>>()
                records.forEach { memory ->
                    if (!isFolderPlaceholderMemory(memory)) {
                        val key = Triple(memory.title, normalizeStoredFolderPath(memory.folderPath), MemoryLibraryPolicy.kind(memory))
                        require(batchKeys.add(key)) {
                            "待恢复批次内存在同目录同名条目「${memory.title}」，请先重命名后再恢复。"
                        }
                    }
                }
            }
            var count = 0
            records.forEach { memory ->
                if (memory.archived != archived) {
                    memory.archived = archived
                    if (!archived) {
                        requireUniqueTitle(memory)
                    }
                    val nextRevision = MemoryCognitivePolicy.read(memory).revision + 1
                    applyPropertiesInTx(memory, mapOf(MemoryCognitivePolicy.PROP_REVISION to nextRevision.toString()))
                    memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
                    memoryBox.put(memory)
                    count++
                }
            }
            count
        })
    }

    suspend fun batchSetPinned(memoryIds: List<Long>, pinned: Boolean): Int = withContext(Dispatchers.IO) {
        if (memoryIds.isEmpty()) return@withContext 0
        store.callInTx(java.util.concurrent.Callable {
            var count = 0
            memoryIds.distinct().forEach { id ->
                val memory = memoryBox.get(id) ?: return@forEach
                applyPinnedInTx(memory, pinned)
                memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
                memoryBox.put(memory)
                count++
            }
            count
        })
    }

    /**
     * 记录一次显式回忆/强化：更新 `lastAccessedAt` 并递增 `cog.recall_count`。
     * 不改动 `updatedAt`，避免破坏普通编辑的并发修订检查；仅在显式查阅或强化时调用，绝不在列表搜索中自动触发。
     */
    private fun requireAiAccess(memory: Memory) {
        if (!MemoryCognitivePolicy.isAiEnabled(memory) || isFolderPlaceholderMemory(memory)) {
            throw SecurityException("POLICY_DENIED: This memory is disabled for AI use by the user.")
        }
    }

    suspend fun recordRecall(memoryId: Long, aiOnly: Boolean = false): Int = withContext(Dispatchers.IO) {
        store.callInTx(java.util.concurrent.Callable {
            val memory = memoryBox.get(memoryId) ?: return@Callable 0
            if (aiOnly) requireAiAccess(memory)
            val nextCount = MemoryCognitivePolicy.read(memory).recallCount + 1
            memory.lastAccessedAt = Date()
            applyPropertiesInTx(memory, mapOf(MemoryCognitivePolicy.PROP_RECALL_COUNT to nextCount.toString()))
            memoryBox.put(memory)
            nextCount
        })
    }

    /**
     * 双时态事实替代（Fact Succession）：新事实替代旧事实，保留完整历史审计链。
     * 记录精确 `cog.superseded_at` 以支持历史时间切片 `as_of` 重放。
     */
    suspend fun supersedeMemory(
        oldMemoryId: Long,
        newMemoryId: Long,
        archiveOld: Boolean = true,
        reason: String = "",
    ) = withContext(Dispatchers.IO) {
        require(oldMemoryId != newMemoryId) { "不能用条目自身替代自己" }
        val nowMs = System.currentTimeMillis()
        store.runInTx {
            val oldMemory = requireNotNull(memoryBox.get(oldMemoryId)) { "原条目已被删除" }
            val newMemory = requireNotNull(memoryBox.get(newMemoryId)) { "新条目已被删除" }
            applySupersessionInTx(
                oldMemory = oldMemory,
                newMemory = newMemory,
                nowMs = nowMs,
                newValidFromMs = MemoryCognitivePolicy.read(newMemory).validFromMs,
                archiveOld = archiveOld,
                reason = reason,
            )
        }
    }

    private fun applySupersessionInTx(
        oldMemory: Memory,
        newMemory: Memory,
        nowMs: Long,
        newValidFromMs: Long?,
        archiveOld: Boolean,
        reason: String,
    ) {
        require(oldMemory.id != newMemory.id && oldMemory.uuid != newMemory.uuid) { "不能用条目自身替代自己" }
        val oldSnap = MemoryCognitivePolicy.read(oldMemory)
        require(oldSnap.supersedesUuid != newMemory.uuid) { "不能形成循环替代关系" }

        val isFutureScheduled = newValidFromMs != null && newValidFromMs > nowMs
        val effectiveCutoffMs = if (isFutureScheduled) (newValidFromMs - 1L).coerceAtLeast(0L) else nowMs
        val supersededAtMs = if (isFutureScheduled) newValidFromMs else nowMs
        val nextOldValidUntil = oldSnap.validUntilMs?.let { minOf(it, effectiveCutoffMs) } ?: effectiveCutoffMs

        applyPropertiesInTx(
            oldMemory,
            mapOf(
                MemoryCognitivePolicy.PROP_VALID_UNTIL to nextOldValidUntil.toString(),
                MemoryCognitivePolicy.PROP_SUPERSEDED_BY to newMemory.uuid,
                MemoryCognitivePolicy.PROP_SUPERSEDED_AT to supersededAtMs.toString(),
                MemoryCognitivePolicy.PROP_REVISION to (oldSnap.revision + 1).toString(),
            )
        )
        // 未来生效的替代不能立刻归档旧事实，否则在交界日期前会出现事实空窗。
        if (archiveOld && !isFutureScheduled) {
            oldMemory.archived = true
        }
        oldMemory.updatedAt = Date(maxOf(nowMs, oldMemory.updatedAt.time + 1))
        memoryBox.put(oldMemory)

        applyPropertiesInTx(
            newMemory,
            mapOf(MemoryCognitivePolicy.PROP_SUPERSEDES to oldMemory.uuid)
        )
        newMemory.links.reset()
        val hasSupersedesLink = newMemory.links.any {
            it.target.targetId == oldMemory.id && it.type == "supersedes"
        }
        if (!hasSupersedesLink) {
            val link = MemoryLink(
                type = "supersedes",
                weight = STRONG_LINK,
                description = reason.ifBlank { "Superseded by newer memory" }
            )
            link.source.target = newMemory
            link.target.target = oldMemory
            newMemory.links.add(link)
        }
        newMemory.updatedAt = Date(maxOf(nowMs, newMemory.updatedAt.time + 1))
        memoryBox.put(newMemory)
    }

    /**
     * 获取指定条目的全部一跳邻接关系（出边 + 入边）。
     * Agent 路径传 `includeArchived = false, includeAiDisabled = false` 防止归档或停用条目泄露；
     * UI 详情检查器默认展示完整一跳图谱以便人工审计与替代链跳转。
     */
    suspend fun getMemoryNeighbors(
        memoryId: Long,
        includeArchived: Boolean = true,
        includeAiDisabled: Boolean = true,
    ): List<MemoryNeighborLink> = withContext(Dispatchers.IO) {
        val memory = memoryBox.get(memoryId) ?: return@withContext emptyList()
        memory.links.reset()
        memory.backlinks.reset()
        fun isPeerAllowed(peer: Memory): Boolean {
            if (peer.id == memoryId || isFolderPlaceholderMemory(peer)) return false
            if (!includeArchived && peer.archived) return false
            if (!includeAiDisabled && !MemoryCognitivePolicy.isAiEnabled(peer)) return false
            return true
        }
        val result = mutableListOf<MemoryNeighborLink>()
        memory.links.forEach { link ->
            val target = link.target.target ?: return@forEach
            if (isPeerAllowed(target)) {
                result += MemoryNeighborLink(
                    linkId = link.id,
                    outgoing = true,
                    type = link.type,
                    weight = link.weight,
                    description = link.description,
                    peer = target,
                )
            }
        }
        memory.backlinks.forEach { link ->
            val source = link.source.target ?: return@forEach
            if (isPeerAllowed(source)) {
                result += MemoryNeighborLink(
                    linkId = link.id,
                    outgoing = false,
                    type = link.type,
                    weight = link.weight,
                    description = link.description,
                    peer = source,
                )
            }
        }
        result.sortedWith(compareByDescending<MemoryNeighborLink> { it.weight }.thenBy { it.linkId })
    }

    /** O(E) 一次性统计每个条目的图谱度（关联数），避免列表渲染 N+1 查询。 */
    internal fun visibleConflictCount(memory: Memory, includeArchived: Boolean): Int {
        fun allowed(peer: Memory?): Boolean = peer != null && (includeArchived || !peer.archived) &&
            !isFolderPlaceholderMemory(peer) && MemoryCognitivePolicy.isAiEnabled(peer)
        return memory.links.count { it.type.equals("contradicts", true) && allowed(it.target.target) } +
            memory.backlinks.count { it.type.equals("contradicts", true) && allowed(it.source.target) }
    }

    suspend fun getAllLinkCounts(): Map<Long, Int> = withContext(Dispatchers.IO) {
        val counts = HashMap<Long, Int>()
        linkBox.all.forEach { link ->
            val src = link.source.targetId
            val tgt = link.target.targetId
            if (src > 0L && tgt > 0L && src != tgt) {
                counts[src] = (counts[src] ?: 0) + 1
                counts[tgt] = (counts[tgt] ?: 0) + 1
            }
        }
        counts
    }

    /** 计算当前记忆空间的认知体检报告与治理洞察。 */
    suspend fun getSpaceInsights(
        halfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS
    ): MemorySpaceInsights = withContext(Dispatchers.IO) {
        cleanupDanglingLinksIfNeeded()
        MemoryHealthAnalyzer.analyze(
            allMemories = memoryBox.all,
            allLinks = linkBox.all,
            halfLifeDays = halfLifeDays,
        )
    }

    /** 查找与给定标题/正文高度相似的既有活跃记忆，供 Agent 写入时去重或自动建链提示。 */
    suspend fun findSimilarMemories(
        title: String,
        content: String,
        excludeId: Long = 0L,
        limit: Int = 3,
        aiUsableOnly: Boolean = false,
    ): List<Pair<Memory, Double>> = withContext(Dispatchers.IO) {
        val targetTitleKey = MemoryRetrievalScorer.normalizeTitleKey(title)
        val combinedProbe = "$title ${content.take(400)}"
        memoryBox.all
            .asSequence()
            .filter {
                !it.archived &&
                    it.id != excludeId &&
                    !isFolderPlaceholderMemory(it) &&
                    (!aiUsableOnly || MemoryCognitivePolicy.isAiEnabled(it))
            }
            .mapNotNull { candidate ->
                val titleSim = if (targetTitleKey.length >= 2 &&
                    MemoryRetrievalScorer.normalizeTitleKey(candidate.title) == targetTitleKey
                ) 1.0 else MemoryRetrievalScorer.textSimilarity(title, candidate.title)
                val bodySim = MemoryRetrievalScorer.textSimilarity(
                    combinedProbe,
                    "${candidate.title} ${candidate.content.take(400)}"
                )
                val score = maxOf(titleSim, bodySim)
                if (score >= 0.45) candidate to score else null
            }
            .sortedByDescending { it.second }
            .take(limit)
            .toList()
    }

    suspend fun findMemoryById(id: Long): Memory? = withContext(Dispatchers.IO) {
        memoryBox.get(id)
    }

    /**
     * Finds a memory by its UUID.
     * @param uuid The UUID of the memory to find.
     * @return The found Memory object, or null if not found.
     */
    suspend fun findMemoryByUuid(uuid: String): Memory? = withContext(Dispatchers.IO) {
        memoryBox.query(Memory_.uuid.equal(uuid)).build().use { it.findFirst() }
    }

    /**
     * Finds a memory by its exact title.
     * @param title The title of the memory to find.
     * @return The found Memory object, or null if not found.
     */
    suspend fun findMemoryByTitle(title: String): Memory? = withContext(Dispatchers.IO) {
        findMemoriesByTitle(title).filter { !it.archived }.let { matches ->
            // 报错必须自带下一步：只说「请使用 UUID」而不给出 UUID，调用方无法脱困。
            require(matches.size <= 1) {
                "存在 ${matches.size} 条同名条目，请改用 uuid 参数定位：" +
                    matches.joinToString { "${it.uuid}（${it.folderPath ?: ROOT_FOLDER_TOKEN}）" }
            }
            matches.singleOrNull()
        }
    }

    /**
     * Finds all memories with the exact title (case-sensitive).
     * @param title The title of the memories to find.
     * @return A list of found Memory objects.
     */
    suspend fun findMemoriesByTitle(title: String, ignoreCase: Boolean = false): List<Memory> = withContext(Dispatchers.IO) {
        val order = if (ignoreCase) QueryBuilder.StringOrder.CASE_INSENSITIVE else QueryBuilder.StringOrder.CASE_SENSITIVE
        memoryBox.query(Memory_.title.equal(title, order)).build().use { it.find() }
            .filterNot(::isFolderPlaceholderMemory)
    }

    /**
     * Deletes a memory and all its links. This is a critical operation and should be handled with
     * care.
     * @param memoryId The ID of the memory to delete.
     * @return True if deletion was successful, false otherwise.
     */
    suspend fun deleteMemory(memoryId: Long): Boolean = withContext(Dispatchers.IO) {
        val target = memoryBox.get(memoryId) ?: return@withContext false
        deleteMemoriesByUuids(setOf(target.uuid))
    }

    private fun collectLinkIdsForDeletion(
        memoryIdsToDelete: Set<Long>,
        includeDangling: Boolean = true
    ): Set<Long> {
        val existingMemoryIds =
            if (includeDangling) memoryBox.all.map { it.id }.toHashSet() else emptySet()
        return linkBox.all
            .asSequence()
            .filter { link ->
                val sourceId = link.source.targetId
                val targetId = link.target.targetId
                val linkedToDeletingMemories =
                    sourceId in memoryIdsToDelete || targetId in memoryIdsToDelete
                val danglingLink = if (includeDangling) {
                    sourceId <= 0L ||
                        targetId <= 0L ||
                        sourceId !in existingMemoryIds ||
                        targetId !in existingMemoryIds
                } else {
                    false
                }
                linkedToDeletingMemories || danglingLink
            }
            .map { it.id }
            .toSet()
    }

    private fun cleanupDanglingLinksIfNeeded(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastDanglingCleanupAtMs < DANGLING_LINK_CLEANUP_INTERVAL_MS) {
            return
        }
        val danglingLinkIds = collectLinkIdsForDeletion(emptySet())
        if (danglingLinkIds.isNotEmpty()) {
            linkBox.removeByIds(danglingLinkIds)
            com.kiyori.platform.util.AppLogger.w(
                "MemoryRepo",
                "Cleaned ${danglingLinkIds.size} dangling memory links."
            )
        }
        lastDanglingCleanupAtMs = now
    }

    suspend fun findLinkById(linkId: Long): MemoryLink? = withContext(Dispatchers.IO) {
        linkBox.get(linkId)
    }

    private fun checkLinkAccess(link: MemoryLink) {
        for (entry in listOf(link.source.target, link.target.target)) {
            requireNotNull(entry) { "LINK_NOT_FOUND" }
            requireAiAccess(entry)
            require(!entry.archived) { "LINK_NOT_FOUND" }
        }
    }

    private fun checkUniqueLink(source: Memory, targetId: Long, type: String, except: Long = 0) {
        require(type.isNotBlank()) { "link_type cannot be empty" }
        val duplicate = source.links.firstOrNull { it.id != except && it.target.targetId == targetId && it.type == type }
        require(duplicate == null) { "LINK_ALREADY_EXISTS: link_id=${duplicate?.id}. Use update_memory_link." }
    }

    suspend fun updateLink(
        linkId: Long,
        type: String,
        weight: Float,
        description: String,
        aiOnly: Boolean = false,
        expected: MemoryLink? = null,
    ): MemoryLink? = withContext(Dispatchers.IO) {
        require(weight.isFinite() && weight in 0f..1f) { "关系权重必须是 0 到 1 的有限数值" }
        store.callInTx(java.util.concurrent.Callable {
            val link = linkBox.get(linkId) ?: return@Callable null
            if (aiOnly) checkLinkAccess(link)
            check(expected == null || link == expected) { "REVISION_CONFLICT: query the relation again." }
            val source = requireNotNull(link.source.target)
            checkUniqueLink(source, link.target.targetId, type.trim(), except = link.id)
            link.type = type.trim()
            link.weight = weight
            link.description = ConversationAuditRedactor.redactText(description).value
            linkBox.put(link)
            // The memory list subscribes to its owning box. Touch only the current in-transaction instance.
            memoryBox.put(source)
            link
        })
    }

    suspend fun deleteLink(linkId: Long, aiOnly: Boolean = false, expected: MemoryLink? = null): Boolean =
        withContext(Dispatchers.IO) {
            store.callInTx<Boolean> {
                val link = linkBox.get(linkId) ?: return@callInTx false
                if (aiOnly) checkLinkAccess(link)
                check(expected == null || link == expected) { "REVISION_CONFLICT: query the relation again." }
                val source = link.source.target
                if (source != null) {
                    source.links.removeAll { it.id == linkId }
                    memoryBox.put(source)
                }
                linkBox.remove(linkId)
            }
        }

    suspend fun addTagToMemory(memory: Memory, tagName: String): MemoryTag = withContext(Dispatchers.IO) {
        // Find existing tag or create a new one
        val tag =
                tagBox.query()
                        .equal(MemoryTag_.name, tagName, QueryBuilder.StringOrder.CASE_SENSITIVE)
                        .build().use { it.findFirst() }
                        ?: MemoryTag(name = tagName)

        if (!memory.tags.any { it.id == tag.id }) {
            memory.tags.add(tag)
            memoryBox.put(memory)
        }
        tag
    }

    // --- Linking Operations ---

    /**
     * Creates a link between two memories.
     * @param source The source memory.
     * @param target The target memory.
     * @param type The type of the link (e.g., "causes", "explains").
     * @param weight The strength of the link, ideally between 0.0 and 1.0.
     *               It's recommended to use the predefined constants like [STRONG_LINK],
     *               [MEDIUM_LINK], or [WEAK_LINK] for consistency. The value will be
     *               automatically clamped to the [0.0, 1.0] range.
     * @param description A description of the link.
     */
    suspend fun linkMemories(
        source: Memory,
        target: Memory,
        type: String,
        weight: Float = MEDIUM_LINK,
        description: String = "",
        aiOnly: Boolean = false,
    ): MemoryLink = withContext(Dispatchers.IO) {
        require(source.id != target.id) { "不能把条目关联到它自己" }
        require(weight.isFinite() && weight in 0f..1f) { "关系权重必须是 0 到 1 的有限数值" }
        store.callInTx(java.util.concurrent.Callable {
            // A ToMany read before entering this transaction may not contain a concurrent insert.
            val from = requireNotNull(memoryBox.get(source.id)) { "Source no longer exists" }
            val to = requireNotNull(memoryBox.get(target.id)) { "Target no longer exists" }
            if (aiOnly) {
                requireAiAccess(from)
                requireAiAccess(to)
                require(!from.archived && !to.archived) { "Restore archived endpoints before linking." }
            }
            checkUniqueLink(from, to.id, type.trim())
            val link = MemoryLink(type = type.trim(), weight = weight, description = ConversationAuditRedactor.redactText(description).value)
            link.source.target = from
            link.target.target = to
            from.links.add(link)
            memoryBox.put(from)
            link
        })
    }

    suspend fun getOutgoingLinks(memoryId: Long): List<MemoryLink> = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId)
        memory?.links?.reset()
        memory?.links ?: emptyList()
    }

    /** Gets all incoming links to a memory. */
    suspend fun getIncomingLinks(memoryId: Long): List<MemoryLink> = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId)
        memory?.backlinks?.reset()
        memory?.backlinks ?: emptyList()
    }

    /**
     * Query memory links with optional filters.
     * If no filter is provided, returns recent links up to limit.
     */
    suspend fun queryMemoryLinks(
        linkId: Long? = null,
        sourceMemoryId: Long? = null,
        targetMemoryId: Long? = null,
        linkType: String? = null,
        limit: Int = 20,
        aiOnly: Boolean = false,
    ): List<MemoryLink> = withContext(Dispatchers.IO) {
        cleanupDanglingLinksIfNeeded()

        val normalizedType = linkType?.trim()?.takeIf { it.isNotEmpty() }
        val validLimit = limit.coerceIn(1, 200)

        val candidates = when {
            linkId != null -> listOfNotNull(linkBox.get(linkId))
            sourceMemoryId != null && targetMemoryId != null ->
                getOutgoingLinks(sourceMemoryId).filter { it.target.targetId == targetMemoryId }
            sourceMemoryId != null -> getOutgoingLinks(sourceMemoryId)
            targetMemoryId != null -> getIncomingLinks(targetMemoryId)
            else -> linkBox.all
        }

        candidates
            .asSequence()
            .filter { link ->
                val sourceId = link.source.targetId
                val targetId = link.target.targetId

                (sourceMemoryId == null || sourceId == sourceMemoryId) &&
                    (targetMemoryId == null || targetId == targetMemoryId) &&
                    (normalizedType == null || link.type == normalizedType)
            }
            .sortedByDescending { it.id }
            .filter { link ->
                !aiOnly || listOf(link.source.target, link.target.target).all {
                    it != null && !it.archived && !isFolderPlaceholderMemory(it) && MemoryCognitivePolicy.isAiEnabled(it)
                }
            }
            .take(validLimit)
            .toList()
    }

    // --- Complex Queries ---

    /**
     * Searches memories using semantic search if a query is provided, otherwise returns all
     * memories.
     * @param query The search query string. Keywords can be separated by '|' or spaces.
     * @param folderPath Optional path to a folder to limit the search.
     * @return A list of matching Memory objects, sorted by relevance.
     */
    suspend fun searchMemories(
        query: String,
        folderPath: String? = null,
        scoreMode: MemoryScoreMode = MemoryScoreMode.BALANCED,
        keywordWeight: Float = 10.0f,
        tagWeight: Float = 0.0f,
        semanticWeight: Float = 0.5f,
        edgeWeight: Float = 0.4f,
        relevanceThreshold: Double = SEARCH_RELEVANCE_THRESHOLD,
        createdAtStartMs: Long? = null,
        createdAtEndMs: Long? = null,
        libraryKind: String? = null,
        archived: Boolean = false,
        category: String? = null,
        tags: List<String>? = null,
        pinnedOnly: Boolean = false,
        validAtMs: Long? = null,
        excludeExpired: Boolean = false,
        minImportance: Float? = null,
        minCredibility: Float? = null,
        cognitiveWeight: Float = 0.25f,
        decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
        prioritizePinned: Boolean = true,
        sortBy: MemorySearchSort = MemorySearchSort.RELEVANCE,
        archiveVisibility: MemoryLibraryPolicy.ArchiveVisibility? = null,
        aiUsableOnly: Boolean = false,
        aiDisabledOnly: Boolean = false,
    ): List<Memory> {
        return runSearchMemoriesWithDebug(
            query = query,
            folderPath = folderPath,
            scoreMode = scoreMode,
            keywordWeight = keywordWeight,
            tagWeight = tagWeight,
            semanticWeight = semanticWeight,
            edgeWeight = edgeWeight,
            relevanceThreshold = relevanceThreshold,
            createdAtStartMs = createdAtStartMs,
            createdAtEndMs = createdAtEndMs,
            libraryKind = libraryKind,
            archived = archived,
            category = category,
            tags = tags,
            pinnedOnly = pinnedOnly,
            validAtMs = validAtMs,
            excludeExpired = excludeExpired,
            minImportance = minImportance,
            minCredibility = minCredibility,
            cognitiveWeight = cognitiveWeight,
            decayHalfLifeDays = decayHalfLifeDays,
            prioritizePinned = prioritizePinned,
            sortBy = sortBy,
            archiveVisibility = archiveVisibility,
            aiUsableOnly = aiUsableOnly,
            aiDisabledOnly = aiDisabledOnly,
        ).memories
    }

    suspend fun searchMemoriesDebug(
        query: String,
        folderPath: String? = null,
        scoreMode: MemoryScoreMode = MemoryScoreMode.BALANCED,
        keywordWeight: Float = 10.0f,
        tagWeight: Float = 0.0f,
        semanticWeight: Float = 0.5f,
        edgeWeight: Float = 0.4f,
        relevanceThreshold: Double = SEARCH_RELEVANCE_THRESHOLD,
        createdAtStartMs: Long? = null,
        createdAtEndMs: Long? = null,
        libraryKind: String? = null,
        archived: Boolean = false,
        category: String? = null,
        tags: List<String>? = null,
        pinnedOnly: Boolean = false,
        validAtMs: Long? = null,
        excludeExpired: Boolean = false,
        minImportance: Float? = null,
        minCredibility: Float? = null,
        cognitiveWeight: Float = 0.25f,
        decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
        prioritizePinned: Boolean = true,
        sortBy: MemorySearchSort = MemorySearchSort.RELEVANCE,
        archiveVisibility: MemoryLibraryPolicy.ArchiveVisibility? = null,
        aiUsableOnly: Boolean = false,
        aiDisabledOnly: Boolean = false,
    ): MemorySearchDebugInfo {
        return runSearchMemoriesWithDebug(
            query = query,
            folderPath = folderPath,
            scoreMode = scoreMode,
            keywordWeight = keywordWeight,
            tagWeight = tagWeight,
            semanticWeight = semanticWeight,
            edgeWeight = edgeWeight,
            relevanceThreshold = relevanceThreshold,
            createdAtStartMs = createdAtStartMs,
            createdAtEndMs = createdAtEndMs,
            libraryKind = libraryKind,
            archived = archived,
            category = category,
            tags = tags,
            pinnedOnly = pinnedOnly,
            validAtMs = validAtMs,
            excludeExpired = excludeExpired,
            minImportance = minImportance,
            minCredibility = minCredibility,
            cognitiveWeight = cognitiveWeight,
            decayHalfLifeDays = decayHalfLifeDays,
            prioritizePinned = prioritizePinned,
            sortBy = sortBy,
            archiveVisibility = archiveVisibility,
            aiUsableOnly = aiUsableOnly,
            aiDisabledOnly = aiDisabledOnly,
        ).debug
    }

    internal suspend fun runSearchMemoriesWithDebug(
        query: String,
        folderPath: String? = null,
        scoreMode: MemoryScoreMode = MemoryScoreMode.BALANCED,
        keywordWeight: Float = 10.0f,
        tagWeight: Float = 0.0f,
        semanticWeight: Float = 0.5f,
        edgeWeight: Float = 0.4f,
        relevanceThreshold: Double = SEARCH_RELEVANCE_THRESHOLD,
        createdAtStartMs: Long? = null,
        createdAtEndMs: Long? = null,
        libraryKind: String? = null,
        archived: Boolean = false,
        category: String? = null,
        tags: List<String>? = null,
        pinnedOnly: Boolean = false,
        validAtMs: Long? = null,
        excludeExpired: Boolean = false,
        minImportance: Float? = null,
        minCredibility: Float? = null,
        cognitiveWeight: Float = 0.25f,
        decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
        prioritizePinned: Boolean = true,
        sortBy: MemorySearchSort = MemorySearchSort.RELEVANCE,
        archiveVisibility: MemoryLibraryPolicy.ArchiveVisibility? = null,
        aiUsableOnly: Boolean = false,
        aiDisabledOnly: Boolean = false,
        collectPreviews: Boolean = false,
    ): SearchComputationResult = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val effectiveCognitiveWeight = cognitiveWeight.coerceIn(0f, 2f).toDouble()
        val normalizedHalfLifeDays = decayHalfLifeDays.coerceIn(
            MemoryCognitivePolicy.MIN_DECAY_HALF_LIFE_DAYS,
            MemoryCognitivePolicy.MAX_DECAY_HALF_LIFE_DAYS
        )
        val normalizedFolderPath = normalizeStoredFolderPath(folderPath)
        val effectiveVisibility = archiveVisibility
            ?: if (archived) MemoryLibraryPolicy.ArchiveVisibility.ARCHIVED_ONLY
            else MemoryLibraryPolicy.ArchiveVisibility.ACTIVE_ONLY

        val memoriesInScope = if (normalizedFolderPath == null) {
            // 空路径表示整个空间；`(root)` 明确表示只看未归类条目，两者不能混为一谈。
            if (folderPath?.trim() == ROOT_FOLDER_TOKEN) {
                memoryBox.all.filter { normalizeStoredFolderPath(it.folderPath) == null }
            } else {
                memoryBox.all
            }
        } else {
            getMemoriesByFolderPath(normalizedFolderPath)
        }

        // 历史时间点查询（as_of）在默认 active 视图下需允许命中“因版本替代而自动归档、但在该历史时刻仍有效”的旧事实；
        // 人工单纯归档且无替代记录的条目仍保持排除。
        val snapshots = mutableMapOf<Long, MemoryCognitivePolicy.Snapshot>()
        fun snapshot(memory: Memory) = snapshots.getOrPut(memory.id) { MemoryCognitivePolicy.read(memory) }
        var visibleBeforeFilters = 0
        var historicalBodiesUnavailable = 0
        val searchableMemoriesInScope = memoriesInScope.asSequence()
            .filterNot(::isFolderPlaceholderMemory)
            .filter { memory ->
                if (aiUsableOnly && !snapshot(memory).aiEnabled) return@filter false
                // Count only visible entries already recorded by this instant, before user filters.
                if (validAtMs != null && (memory.createdAt.time > validAtMs ||
                        (snapshot(memory).recordedAtMs ?: Long.MIN_VALUE) > validAtMs)) return@filter false
                visibleBeforeFilters++
                true
            }
            .filter { memory ->
                if (MemoryLibraryPolicy.matches(memory, libraryKind, effectiveVisibility)) {
                    true
                } else if (
                    validAtMs != null &&
                    effectiveVisibility == MemoryLibraryPolicy.ArchiveVisibility.ACTIVE_ONLY &&
                    memory.archived &&
                    MemoryLibraryPolicy.matches(memory, libraryKind, MemoryLibraryPolicy.ArchiveVisibility.ALL)
                ) {
                    val snap = snapshot(memory)
                    !snap.supersededByUuid.isNullOrBlank() && snap.supersededAtMs != null && snap.isValidAt(validAtMs)
                } else {
                    false
                }
            }

        val normalizedCategory = category?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val normalizedFilterTags = tags?.map { it.trim().lowercase(Locale.ROOT) }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

        val timeFilteredMemoriesInScope = searchableMemoriesInScope.filter { memory ->
            val createdAtMs = memory.createdAt.time
            if (createdAtStartMs != null && createdAtMs < createdAtStartMs) return@filter false
            if (createdAtEndMs != null && createdAtMs > createdAtEndMs) return@filter false
            if (normalizedCategory != null && MemoryLibraryPolicy.category(memory) != normalizedCategory) return@filter false
            if (minImportance != null && memory.importance < minImportance) return@filter false
            if (minCredibility != null && memory.credibility < minCredibility) return@filter false
            if (normalizedFilterTags.isNotEmpty()) {
                val memTags = runCatching { memory.tags.map { it.name.trim().lowercase(Locale.ROOT) } }.getOrDefault(emptyList())
                if (normalizedFilterTags.none { it in memTags }) return@filter false
            }
            if (pinnedOnly || validAtMs != null || excludeExpired || aiUsableOnly || aiDisabledOnly) {
                val snap = snapshot(memory)
                val validityRefMs = validAtMs ?: nowMs
                if (validAtMs != null) {
                    if (snap.contentStart(memory) > validAtMs) {
                        historicalBodiesUnavailable++
                        return@filter false
                    }
                }
                if (aiDisabledOnly && snap.aiEnabled) return@filter false
                if (pinnedOnly && !snap.pinned) return@filter false
                if (validAtMs != null && !snap.isValidAt(validAtMs)) return@filter false
                if (excludeExpired && (snap.isExpired(validityRefMs) || snap.isSuperseded(validityRefMs) || snap.isUpcoming(validityRefMs))) {
                    return@filter false
                }
            }
            true
        }.toList()

        val keywords = splitSearchKeywords(query)
        val resolvedWeights = resolveSearchWeights(
            scoreMode = scoreMode,
            keywordWeight = keywordWeight,
            tagWeight = tagWeight,
            semanticWeight = semanticWeight,
            edgeWeight = edgeWeight,
            keywordCount = 1
        )
        val effectiveKeywordWeight = resolvedWeights.effectiveKeywordWeight
        val effectiveTagWeight = resolvedWeights.effectiveTagWeight
        val effectiveSemanticWeight = resolvedWeights.effectiveSemanticWeight
        val effectiveEdgeWeight = resolvedWeights.effectiveEdgeWeight
        val semanticKeywordNormFactor = resolvedWeights.semanticKeywordNormFactor
        val effectiveRelevanceThreshold = relevanceThreshold.coerceAtLeast(0.0)

        val titleOrder by lazy(LazyThreadSafetyMode.NONE) {
            val collator = java.text.Collator.getInstance(Locale.getDefault())
            Comparator<Memory> { left, right -> collator.compare(left.title, right.title) }.thenBy { it.id }
        }
        fun sortUnscored(records: List<Memory>): List<Memory> {
            val activations = if (sortBy == MemorySearchSort.ACTIVATION) records.associate {
                it.id to MemoryCognitivePolicy.computeActivation(it, nowMs, normalizedHalfLifeDays, snapshot(it))
            } else emptyMap()
            val comparator = when (sortBy) {
                MemorySearchSort.TITLE -> titleOrder
                MemorySearchSort.IMPORTANCE -> compareByDescending<Memory> { it.importance }.thenByDescending { it.updatedAt.time }
                MemorySearchSort.ACTIVATION -> compareByDescending<Memory> { activations[it.id] ?: 0.0 }.thenByDescending { it.updatedAt.time }
                MemorySearchSort.RECENT, MemorySearchSort.RELEVANCE -> compareByDescending<Memory> { it.updatedAt.time }
            }
            return if (prioritizePinned && sortBy != MemorySearchSort.TITLE) {
                records.sortedWith(
                    compareByDescending<Memory> { snapshot(it).pinned }.then(comparator).thenBy { it.id }
                )
            } else {
                records.sortedWith(comparator.thenBy { it.id })
            }
        }

        fun buildDebug(
            debugKeywords: List<String> = keywords,
            lexicalTokens: List<String> = emptyList(),
            debugSemanticKeywordNormFactor: Double = resolvedWeights.semanticKeywordNormFactor,
            keywordMatchesCount: Int = 0,
            tagMatchesCount: Int = 0,
            reverseContainmentMatchesCount: Int = 0,
            semanticMatchesCount: Int = 0,
            graphEdgesTraversed: Int = 0,
            scoredCount: Int = 0,
            passedThresholdCount: Int = 0,
            candidates: List<MemorySearchDebugCandidate> = emptyList(),
            finalResultIds: List<Long> = emptyList()
        ): MemorySearchDebugInfo {
            return MemorySearchDebugInfo(
                query = query,
                keywords = debugKeywords,
                lexicalTokens = lexicalTokens,
                scoreMode = scoreMode,
                relevanceThreshold = effectiveRelevanceThreshold,
                effectiveKeywordWeight = effectiveKeywordWeight,
                effectiveTagWeight = effectiveTagWeight,
                effectiveSemanticWeight = effectiveSemanticWeight,
                semanticKeywordNormFactor = debugSemanticKeywordNormFactor,
                effectiveEdgeWeight = effectiveEdgeWeight,
                memoriesInScopeCount = timeFilteredMemoriesInScope.size,
                visibleBeforeFilters = visibleBeforeFilters,
                emptyAtTime = validAtMs != null && visibleBeforeFilters == 0,
                historicalBodiesUnavailable = historicalBodiesUnavailable,
                keywordMatchesCount = keywordMatchesCount,
                tagMatchesCount = tagMatchesCount,
                reverseContainmentMatchesCount = reverseContainmentMatchesCount,
                semanticMatchesCount = semanticMatchesCount,
                graphEdgesTraversed = graphEdgesTraversed,
                scoredCount = scoredCount,
                passedThresholdCount = passedThresholdCount,
                candidates = candidates,
                finalResultIds = finalResultIds,
                effectiveCognitiveWeight = effectiveCognitiveWeight,
                decayHalfLifeDays = normalizedHalfLifeDays
            )
        }

        // 支持通配符搜索：如果查询是 "*"，返回所有记忆（在文件夹过滤后）
        if (query.trim() == "*" || query.isBlank()) {
            val ordered = sortUnscored(timeFilteredMemoriesInScope)
            return@withContext SearchComputationResult(
                memories = ordered,
                debug = buildDebug(finalResultIds = ordered.map { it.id })
            )
        }

        if (keywords.isEmpty()) {
            return@withContext SearchComputationResult(
                memories = emptyList(),
                debug = buildDebug(debugKeywords = emptyList())
            )
        }
        val keywordTokensForLexicalMatch = buildLexicalQueryTokens(query, keywords)

        val scores = mutableMapOf<Long, Double>()
        val scorePartsByMemoryId = mutableMapOf<Long, SearchScoreParts>()
        fun getScoreParts(memoryId: Long): SearchScoreParts {
            return scorePartsByMemoryId.getOrPut(memoryId) { SearchScoreParts() }
        }
        com.kiyori.platform.util.AppLogger.d(
            "MemoryRepo",
            "search settings => mode=${resolvedWeights.scoreMode}, keyword=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveKeywordWeight)}, " +
                "tag=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveTagWeight)}, " +
                "semantic=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveSemanticWeight)}, " +
                "semanticNorm=${String.format(java.util.Locale.getDefault(), "%.4f", semanticKeywordNormFactor)}, edge=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveEdgeWeight)}, cognitive=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveCognitiveWeight)}"
        )

        val memoriesToSearch = timeFilteredMemoriesInScope

        if (memoriesToSearch.isEmpty()) {
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "No memories found in target scope to search.")
            return@withContext SearchComputationResult(
                memories = emptyList(),
                debug = buildDebug(
                    debugKeywords = keywords,
                    lexicalTokens = keywordTokensForLexicalMatch,
                    debugSemanticKeywordNormFactor = semanticKeywordNormFactor
                )
            )
        }

        // 1. Field-Weighted BM25 Lexical Search (Title 3x, Tag 2.2x, Chunk 1.2x, Content 1x + Exact Title Bonus)
        val previewChunks = if (collectPreviews) mutableMapOf<Long, MutableList<DocumentChunk>>() else null
        val keywordResults = if (effectiveKeywordWeight <= 0.0) emptyList() else queryLexicalCandidatesByFragments(
            rawQuery = query,
            fragments = keywordTokensForLexicalMatch,
            scopedMemories = memoriesToSearch,
            previewChunks = previewChunks,
        )

        if (effectiveKeywordWeight > 0.0) {
            val maxBm25 = keywordResults.maxOfOrNull { it.bm25Score }?.coerceAtLeast(1.0) ?: 1.0
            keywordResults.forEachIndexed { index, candidate ->
                val memory = candidate.memory
                val rank = index + 1
                val baseScore = computeRrfBaseScore(rank)
                val coverageMultiplier = computeKeywordCoverageMultiplier(
                    matchedTokenCount = candidate.matchedTokenCount,
                    totalTokenCount = keywordTokensForLexicalMatch.size
                )
                val bm25Normalized = (candidate.bm25Score / maxBm25).coerceIn(0.15, 1.5)
                val exactBonus = if (candidate.exactTitleMatch) 1.25 else 1.0
                val weightedScore = baseScore * memory.importance.coerceAtLeast(0.1f) *
                    effectiveKeywordWeight * coverageMultiplier * (0.65 + 0.35 * bm25Normalized) * exactBonus
                scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
                val parts = getScoreParts(memory.id)
                parts.keywordScore += weightedScore
                parts.matchedKeywordTokenCount = maxOf(parts.matchedKeywordTokenCount, candidate.matchedTokenCount)
            }
        }

        val tagResults = if (effectiveTagWeight <= 0.0) emptyList() else queryTagCandidatesByFragments(
            fragments = keywordTokensForLexicalMatch,
            scopedMemories = memoriesToSearch
        )

        if (tagResults.isNotEmpty()) {
            com.kiyori.platform.util.AppLogger.d(
                "MemoryRepo",
                "Tag search: ${tagResults.size} matches"
            )
        }
        if (effectiveTagWeight > 0.0) {
            tagResults.forEachIndexed { index, candidate ->
                val memory = candidate.memory
                val rank = index + 1
                val baseScore = computeRrfBaseScore(rank)
                val coverageMultiplier = computeKeywordCoverageMultiplier(
                    matchedTokenCount = candidate.matchedTokenCount,
                    totalTokenCount = keywordTokensForLexicalMatch.size
                )
                val weightedScore = baseScore * memory.importance * effectiveTagWeight * coverageMultiplier
                scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
                val parts = getScoreParts(memory.id)
                parts.tagScore += weightedScore
                parts.matchedKeywordTokenCount = maxOf(parts.matchedKeywordTokenCount, candidate.matchedTokenCount)
            }
        }

        // 2. Reverse Containment Search (Query contains Memory Title)
        // This is crucial for finding "长安大学" within the query "长安大学在西安".
        val allowReverse = effectiveKeywordWeight > 0.0 && !MemoryLexicalTerm.isIdentifier(query.trim()) && '*' !in query
        val longPhrase = isLongChinesePhrase(query)
        val reverseContainmentResults =
            if (!allowReverse) emptyList() else memoriesToSearch.filter { memory ->
                // Stored titles are data, never wildcard expressions. Codes use boundary-aware matching only.
                memory.title.isNotBlank() &&
                    !(longPhrase && memory.title in genericSearchTerms) &&
                    query.contains(memory.title, ignoreCase = true)
            }
        
        if (reverseContainmentResults.isNotEmpty()) {
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "Reverse containment: ${reverseContainmentResults.size} matches")
        }
        if (effectiveKeywordWeight > 0.0) {
            reverseContainmentResults.forEachIndexed { index, memory ->
                val rank = index + 1
                // Use the same RRF formula to add to the score
                val baseScore = computeRrfBaseScore(rank)
                val weightedScore = baseScore * memory.importance * effectiveKeywordWeight
                scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
                getScoreParts(memory.id).reverseContainmentScore += weightedScore
            }
        }

        // 3. Semantic search (for conceptual matches)
        val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
        val semanticMatchedIds = mutableSetOf<Long>()
        if (effectiveSemanticWeight > 0.0f && cloudConfig.enabled) {
            val scopedMemoryIds = memoriesToSearch.asSequence().filter { it.embedding != null }.map { it.id }.toHashSet()
            check(cloudConfig.isReady()) { "云端嵌入配置不完整" }
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "--- Starting Semantic Search for ${keywords.size} keywords ---")
            listOf(query.trim()).forEach { keyword ->
                val queryEmbedding = generateEmbedding(keyword, cloudConfig)
                if (queryEmbedding == null) {
                    com.kiyori.platform.util.AppLogger.w("MemoryRepo", "Failed to generate semantic query embedding (len=${keyword.length})")
                    return@forEach
                }

                val semanticResultsWithScores = getSemanticMemoryCandidatesFromIndex(queryEmbedding)
                    .asSequence()
                    .filter { (memory, _) -> scopedMemoryIds.contains(memory.id) }
                    .sortedByDescending { it.second }
                    .toList()

                if (semanticResultsWithScores.isEmpty()) {
                    com.kiyori.platform.util.AppLogger.d(
                        "MemoryRepo",
                        "Semantic index returned no compatible memory candidates"
                    )
                } else {
                    com.kiyori.platform.util.AppLogger.d(
                        "MemoryRepo",
                        "Semantic search: ${semanticResultsWithScores.size} indexed matches (top: ${String.format(java.util.Locale.getDefault(), "%.2f", semanticResultsWithScores.first().second)})"
                    )
                }

                semanticResultsWithScores.forEachIndexed { index, (memory, similarity) ->
                    val rank = index + 1
                    val weightedScore = computeSemanticWeightedScore(
                        rank = rank,
                        baseImportance = memory.importance,
                        similarity = similarity,
                        resolvedWeights = resolvedWeights
                    )
                    scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
                    getScoreParts(memory.id).semanticScore += weightedScore
                    semanticMatchedIds.add(memory.id)
                }
            }
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "--- Semantic Search Completed ---")
        }

        // Rust 冻结种子分数并限定目标范围；主库只按种子读取关系，避免全图扫描。
        val scopedById = memoriesToSearch.associateBy { it.id }
        val seedProjection = KiyoriMemoryCore.graph(scopedById.keys, scores, emptyList(), effectiveEdgeWeight)
        val graphEdges = buildList {
            seedProjection.seedIds.forEach { sourceId ->
                ensureActive()
                val source = scopedById.getValue(sourceId)
                source.links.reset()
                source.backlinks.reset()
                source.links.forEach { link ->
                    if (link.target.targetId in scopedById) add(KiyoriMemoryCore.Edge(sourceId, link.target.targetId, link.weight.toDouble()))
                }
                source.backlinks.forEach { link ->
                    if (link.source.targetId in scopedById) add(KiyoriMemoryCore.Edge(sourceId, link.source.targetId, link.weight.toDouble()))
                }
            }
        }
        val projection = if (graphEdges.isEmpty()) seedProjection else
            KiyoriMemoryCore.graph(scopedById.keys, scores, graphEdges, effectiveEdgeWeight)
        projection.boosts.forEach { boost ->
            scores[boost.id] = scores.getOrDefault(boost.id, 0.0) + boost.score
            getScoreParts(boost.id).edgeScore += boost.score
        }
        val edgesTraversed = projection.traversed

        // 5. Fuse results using RRF and return sorted list
        if (scores.isEmpty()) {
            return@withContext SearchComputationResult(
                memories = emptyList(),
                debug = buildDebug(
                    debugKeywords = keywords,
                    lexicalTokens = keywordTokensForLexicalMatch,
                    debugSemanticKeywordNormFactor = semanticKeywordNormFactor,
                    keywordMatchesCount = keywordResults.size,
                    tagMatchesCount = tagResults.size,
                    reverseContainmentMatchesCount = reverseContainmentResults.size,
                    semanticMatchesCount = semanticMatchedIds.size,
                    graphEdgesTraversed = edgesTraversed
                )
            )
        }

        // 网络等待期间发生的移动、归档或编辑不能把旧范围结果重新发布到界面/Agent。
        ensureActive()
        val scoredMemoryMap = memoryBox.get(scores.keys.toList()).filterNotNull()
            .filter { current -> scopedById[current.id]?.updatedAt?.time == current.updatedAt.time &&
                scopedById[current.id]?.archived == current.archived &&
                scopedById[current.id]?.folderPath == current.folderPath }
            .associateBy { it.id }
        scores.keys.retainAll(scoredMemoryMap.keys)

        // 5. ACT-R 认知激活与双时态重排（仅作用于已命中候选，不把零匹配条目抬升为命中）
        val cognitiveRefTimeMs = validAtMs ?: nowMs
        scoredMemoryMap.forEach { (memoryId, memory) ->
            val baseScore = scores[memoryId] ?: return@forEach
            val snap = MemoryCognitivePolicy.read(memory)
            val activation = MemoryCognitivePolicy.computeActivation(
                memory = memory,
                nowMs = cognitiveRefTimeMs,
                halfLifeDays = normalizedHalfLifeDays,
                snapshot = snap,
            )
            val temporalStatus = snap.temporalStatus(cognitiveRefTimeMs)
            val cogDelta = MemoryRetrievalScorer.computeCognitiveContribution(
                baseRelevanceScore = baseScore,
                activationScore = activation,
                isPinned = snap.pinned,
                temporalStatus = temporalStatus,
                cognitiveWeight = effectiveCognitiveWeight,
                prioritizePinned = prioritizePinned,
            )
            scores[memoryId] = (baseScore + cogDelta).coerceAtLeast(0.0)
            val parts = getScoreParts(memoryId)
            parts.cognitiveScore = cogDelta
            parts.activationScore = activation
            parts.isPinned = snap.pinned
            parts.temporalStatus = temporalStatus
        }

        // A literal project key in the body or an exact title should survive a low importance value,
        // graph expansion and semantic matches. Respect an explicitly disabled keyword channel.
        val exactIds = if (effectiveKeywordWeight > 0.0) keywordResults.asSequence()
            .filter { it.exactTitleMatch || it.exactIdentifierMatch }.map { it.memory.id }.toSet() else emptySet()
        val exactPriority = scores.values.maxOrNull() ?: 0.0
        exactIds.forEach { id ->
            scores[id]?.let { base ->
                scores[id] = base + exactPriority
                getScoreParts(id).keywordScore += exactPriority
            }
        }
        val filteredScores = scores.entries.filter { it.value >= effectiveRelevanceThreshold }
        val sortedScoresForLogging = scores.entries.sortedWith(
            compareByDescending<Map.Entry<Long, Double>> { it.value }.thenBy { it.key })

        val candidateRows = sortedScoresForLogging.filter { it.key in scoredMemoryMap }.map { (memoryId, totalScore) ->
            val memory = scoredMemoryMap[memoryId]
            val parts = scorePartsByMemoryId[memoryId] ?: SearchScoreParts()
            MemorySearchDebugCandidate(
                memoryId = memoryId,
                title = memory?.title ?: "#$memoryId",
                folderPath = memory?.folderPath,
                matchedKeywordTokenCount = parts.matchedKeywordTokenCount,
                keywordScore = parts.keywordScore,
                tagScore = parts.tagScore,
                reverseContainmentScore = parts.reverseContainmentScore,
                semanticScore = parts.semanticScore,
                edgeScore = parts.edgeScore,
                totalScore = totalScore,
                exactMatch = memoryId in exactIds,
                passedThreshold = totalScore >= effectiveRelevanceThreshold,
                cognitiveScore = parts.cognitiveScore,
                activationScore = parts.activationScore,
                isPinned = parts.isPinned,
                temporalStatus = parts.temporalStatus
            )
        }

        val sortedFilteredEntries = when (sortBy) {
            MemorySearchSort.TITLE -> filteredScores.filter { it.key in scoredMemoryMap }
                .sortedWith { a, b -> titleOrder.compare(scoredMemoryMap.getValue(a.key), scoredMemoryMap.getValue(b.key)) }
            MemorySearchSort.RECENT -> filteredScores.filter { it.key in scoredMemoryMap }
                .sortedWith(compareByDescending<Map.Entry<Long, Double>> { scoredMemoryMap[it.key]?.updatedAt?.time ?: 0L }.thenByDescending { it.value })
            MemorySearchSort.IMPORTANCE -> filteredScores.filter { it.key in scoredMemoryMap }
                .sortedWith(compareByDescending<Map.Entry<Long, Double>> { scoredMemoryMap[it.key]?.importance ?: 0f }.thenByDescending { it.value })
            MemorySearchSort.ACTIVATION -> filteredScores.filter { it.key in scoredMemoryMap }
                .sortedWith(compareByDescending<Map.Entry<Long, Double>> { scorePartsByMemoryId[it.key]?.activationScore ?: 0.0 }.thenByDescending { it.value })
            MemorySearchSort.RELEVANCE -> filteredScores.filter { it.key in scoredMemoryMap }
                .sortedWith(compareByDescending<Map.Entry<Long, Double>> { it.value }.thenBy { it.key })
        }

        val sortedMemoryIds = sortedFilteredEntries.map { it.key }

        val debugInfo = buildDebug(
            debugKeywords = keywords,
            lexicalTokens = keywordTokensForLexicalMatch,
            debugSemanticKeywordNormFactor = semanticKeywordNormFactor,
            keywordMatchesCount = keywordResults.size,
            tagMatchesCount = tagResults.size,
            reverseContainmentMatchesCount = reverseContainmentResults.size,
            semanticMatchesCount = semanticMatchedIds.size,
            graphEdgesTraversed = edgesTraversed,
            scoredCount = scores.size,
            passedThresholdCount = filteredScores.size,
            candidates = candidateRows,
            finalResultIds = sortedMemoryIds
        )

        if (filteredScores.isEmpty()) {
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "No memories above relevance threshold")
            return@withContext SearchComputationResult(
                memories = emptyList(),
                debug = debugInfo
            )
        }

        // Fetch the sorted entities from the database
        val sortedMemories = sortedMemoryIds.mapNotNull(scoredMemoryMap::get)

        // 7. Semantic Deduplication
        // deduplicateBySemantics(sortedMemories)
        SearchComputationResult(
            memories = sortedMemories,
            previewChunks = previewChunks.orEmpty(),
            debug = debugInfo
        )
    }

    /**
     * 获取指定记忆的所有文档区块。
     * @param memoryId 父记忆的ID。
     * @return 该记忆关联的DocumentChunk列表。
     */
    suspend fun getChunksForMemory(memoryId: Long): List<DocumentChunk> = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId)
        // 从数据库关系中获取，并按原始顺序排序
        memory?.documentChunks?.sortedBy { it.chunkIndex } ?: emptyList()
    }

    /**
     * 根据索引获取单个文档区块。
     * @param memoryId 父记忆的ID。
     * @param chunkIndex 区块索引（0-based）。
     * @return 对应的DocumentChunk，如果不存在则返回null。
     */
    suspend fun getChunkByIndex(memoryId: Long, chunkIndex: Int): DocumentChunk? = withContext(Dispatchers.IO) {
        chunkBox.query(DocumentChunk_.memoryId.equal(memoryId).and(DocumentChunk_.chunkIndex.equal(chunkIndex)))
            .build().use { it.findFirst() }
    }

    /**
     * 获取指定范围内的文档区块。
     * @param memoryId 父记忆的ID。
     * @param startIndex 起始索引（0-based，包含）。
     * @param endIndex 结束索引（0-based，包含）。
     * @return 指定范围内的DocumentChunk列表。
     */
    suspend fun getChunksByRange(memoryId: Long, startIndex: Int, endIndex: Int): List<DocumentChunk> = withContext(Dispatchers.IO) {
        if (endIndex < startIndex) return@withContext emptyList()
        // A single page must not deserialize every body and vector in the document.
        chunkBox.query(DocumentChunk_.memoryId.equal(memoryId).and(DocumentChunk_.chunkIndex.between(startIndex, endIndex)))
            .order(DocumentChunk_.chunkIndex).build().use { it.find() }
    }

    /**
     * 获取文档的总区块数。
     * @param memoryId 父记忆的ID。
     * @return 总区块数。
     */
    suspend fun getTotalChunkCount(memoryId: Long): Int = withContext(Dispatchers.IO) {
        chunkBox.query(DocumentChunk_.memoryId.equal(memoryId)).build().use { it.count().toInt() }
    }

    /**
     * 在指定文档的区块内进行搜索。
     * @param memoryId 父记忆的ID。
     * @param query 搜索查询。
     * @return 匹配的DocumentChunk列表。
     */
    suspend fun searchChunksInDocument(memoryId: Long, query: String, limit: Int = 20): List<DocumentChunk> = withContext(Dispatchers.IO) {
        com.kiyori.platform.util.AppLogger.d("MemoryRepo", "--- Starting search in document (Memory ID: $memoryId) queryLength=${query.length} ---")
        val memory = findMemoryById(memoryId) ?: return@withContext emptyList<DocumentChunk>().also {
            com.kiyori.platform.util.AppLogger.w("MemoryRepo", "Document with ID $memoryId not found.")
        }
        if (!memory.isDocumentNode) {
            return@withContext emptyList()
        }
        val validLimit = limit.coerceAtLeast(1)

        if (query.isBlank()) {
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "Query is blank, returning up to $validLimit chunks sorted by index.")
            return@withContext getChunksForMemory(memoryId).take(validLimit)
        }

        val keywords = splitSearchKeywords(query)
        if (keywords.isEmpty()) {
            return@withContext getChunksForMemory(memoryId).take(validLimit)
        }

        val allChunks = getChunksForMemory(memoryId)
        if (allChunks.isEmpty()) {
            return@withContext emptyList()
        }

        val searchConfig = searchSettingsPreferences.load()
        val resolvedWeights = resolveSearchWeights(
            scoreMode = searchConfig.scoreMode,
            keywordWeight = searchConfig.keywordWeight,
            tagWeight = searchConfig.tagWeight,
            semanticWeight = searchConfig.vectorWeight,
            edgeWeight = searchConfig.edgeWeight,
            keywordCount = 1
        )
        val effectiveKeywordWeight = resolvedWeights.effectiveKeywordWeight
        val effectiveTagWeight = resolvedWeights.effectiveTagWeight
        val effectiveSemanticWeight = resolvedWeights.effectiveSemanticWeight
        val keywordTokensForLexicalMatch = documentTerms(query)
        val scores = mutableMapOf<Long, Double>()

        com.kiyori.platform.util.AppLogger.d(
            "MemoryRepo",
            "Document chunk search settings => mode=${resolvedWeights.scoreMode}, " +
                "keyword=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveKeywordWeight)}, " +
                "tag=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveTagWeight)} (ignored for chunks), " +
                "semantic=${String.format(java.util.Locale.getDefault(), "%.2f", effectiveSemanticWeight)}, " +
                "semanticNorm=${String.format(java.util.Locale.getDefault(), "%.4f", resolvedWeights.semanticKeywordNormFactor)}, " +
                "edge=${String.format(java.util.Locale.getDefault(), "%.2f", resolvedWeights.effectiveEdgeWeight)} (ignored for chunks)"
        )

        val keywordResults = allChunks
            .mapNotNull { chunk ->
                val matchedTokens = keywordTokensForLexicalMatch.count { token ->
                    token.find(chunk.content) != null
                }
                if (matchedTokens > 0) {
                    Pair(chunk, matchedTokens)
                } else {
                    null
                }
            }
            .sortedWith(
                compareByDescending<Pair<DocumentChunk, Int>> { it.second }
                    .thenBy { it.first.chunkIndex }
            )

        if (keywordResults.isNotEmpty()) {
            com.kiyori.platform.util.AppLogger.d(
                "MemoryRepo",
                "Document keyword search: ${keywordResults.size} chunk matches"
            )
        }

        if (effectiveKeywordWeight > 0.0) {
            keywordResults.forEachIndexed { index, (chunk, matchedTokenCount) ->
                val rank = index + 1
                val baseScore = computeRrfBaseScore(rank)
                val coverageMultiplier = computeKeywordCoverageMultiplier(
                    matchedTokenCount = matchedTokenCount,
                    totalTokenCount = keywordTokensForLexicalMatch.size
                )
                val weightedScore = baseScore * effectiveKeywordWeight * coverageMultiplier
                scores[chunk.id] = scores.getOrDefault(chunk.id, 0.0) + weightedScore
            }
        }

        val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
        if (effectiveSemanticWeight > 0.0f && cloudConfig.enabled) {
            check(cloudConfig.isReady()) { "云端嵌入配置不完整" }
            val expected = DocumentIndexRevision(memory)
            listOf(query.trim()).forEach { keyword ->
                val queryEmbedding = generateEmbedding(keyword, cloudConfig)
                if (queryEmbedding == null) {
                    com.kiyori.platform.util.AppLogger.w("MemoryRepo", "Failed to generate chunk embedding (len=${keyword.length})")
                    return@forEach
                }

                val semanticResultsWithScores = getSemanticChunkCandidatesFromIndex(
                    expected = expected,
                    queryEmbedding = queryEmbedding,
                    config = cloudConfig,
                )
                    .sortedByDescending { it.second }

                if (semanticResultsWithScores.isNotEmpty()) {
                    com.kiyori.platform.util.AppLogger.d(
                        "MemoryRepo",
                        "Document semantic search for queryLength=${keyword.length}: ${semanticResultsWithScores.size} indexed chunk matches"
                    )
                } else {
                    com.kiyori.platform.util.AppLogger.d(
                        "MemoryRepo",
                        "Document semantic search for queryLength=${keyword.length}: no indexed chunk matches"
                    )
                }

                semanticResultsWithScores.forEachIndexed { index, (chunk, similarity) ->
                    val rank = index + 1
                    val weightedScore = computeSemanticWeightedScore(
                        rank = rank,
                        baseImportance = 1.0f,
                        similarity = similarity,
                        resolvedWeights = resolvedWeights
                    )
                    scores[chunk.id] = scores.getOrDefault(chunk.id, 0.0) + weightedScore
                }
            }
        }

        if (scores.isEmpty()) {
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "No matching chunks found after weighted ranking.")
            return@withContext emptyList()
        }

        val chunkById = allChunks.associateBy { it.id }
        val combinedResults = scores.entries
            .sortedWith(
                compareByDescending<Map.Entry<Long, Double>> { it.value }
                    .thenBy { chunkById[it.key]?.chunkIndex ?: Int.MAX_VALUE }
            )
            .mapNotNull { entry -> chunkById[entry.key] }
            .take(validLimit)
        com.kiyori.platform.util.AppLogger.d("MemoryRepo", "Weighted document chunk results count: ${combinedResults.size}. Limit=$validLimit.")
        com.kiyori.platform.util.AppLogger.d("MemoryRepo", "--- Search in document finished ---")

        combinedResults
    }

    /**
     * 更新单个文档区块的内容。
     * @param chunkId 要更新的区块ID。
     * @param newContent 新的文本内容。
     */
    suspend fun updateDocument(
        memory: Memory,
        title: String,
        edits: Map<Long, String>,
        expectedRevision: Int? = null,
        aiOnly: Boolean = false,
    ): Int = withContext(Dispatchers.IO) {
        require(title.isNotBlank()) { "标题不能为空" }
        val original = requireNotNull(memoryBox.get(memory.id)) { "文档已被删除" }
        if (aiOnly) requireAiAccess(original)
        val revision = MemoryCognitivePolicy.revision(original)
        check(original.updatedAt == memory.updatedAt && (expectedRevision == null || revision == expectedRevision)) {
            "版本冲突：文档已修改，请刷新后重试"
        }
        val oldChunks = loadChunksForDocument(original)
        require(edits.keys.all { id -> oldChunks.any { it.id == id } }) { "区块不属于当前文档" }
        val config = loadCloudEmbeddingConfig()
        val changed = oldChunks.filter { edits[it.id] != null && edits[it.id] != it.content }
        val cleanTitle = ConversationAuditRedactor.redactText(title.trim()).value
        if (changed.isEmpty() && original.title == cleanTitle) return@withContext revision
        val oldContents = changed.associate { it.id to it.content }
        changed.forEach { chunk ->
            val content = requireNotNull(edits[chunk.id])
            require(content.isNotBlank() && content.length <= MemoryLibraryPolicy.CHUNK_CHARS) { "区块需要 1 至 1800 个字符" }
            chunk.content = ConversationAuditRedactor.redactText(content).value
            chunk.embedding = generateEmbedding(chunk.content, config)
            markEmbedding(chunk, config)
        }
        val expectedTime = original.updatedAt.time
        original.title = cleanTitle
        original.content = oldChunks.firstOrNull()?.content?.take(1000) ?: original.content
        if (!hasCurrentEmbedding(original, config)) {
            original.embedding = generateEmbedding(generateTextForEmbedding(original), config)
            markEmbedding(original, config)
        }
        synchronized(indexLock) {
            addMemoryToIndexInternal(original)
            store.runInTx {
                val latest = requireNotNull(memoryBox.get(original.id)) { "文档已被删除" }
                if (aiOnly) requireAiAccess(latest)
                check(latest.updatedAt.time == expectedTime && MemoryCognitivePolicy.revision(latest) == revision &&
                    oldContents.all { (id, content) -> chunkBox.get(id)?.content == content }) { "版本冲突：文档已修改，请刷新后重试" }
                requireUniqueTitle(original, aiOnly)
                original.updatedAt = Date(maxOf(System.currentTimeMillis(), expectedTime + 1))
                applyPropertiesInTx(original, mapOf(
                    MemoryCognitivePolicy.PROP_REVISION to (revision + 1).toString(),
                    MemoryCognitivePolicy.PROP_CONTENT_FROM to original.updatedAt.time.toString(),
                ))
                memoryBox.put(original)
                chunkBox.put(changed)
            }
        }
        revision + 1
    }

    suspend fun updateChunk(chunkId: Long, newContent: String) = withContext(Dispatchers.IO) {
        val chunk = requireNotNull(chunkBox.get(chunkId)) { "区块已被删除" }
        val owner = requireNotNull(chunk.memory.target) { "文档已被删除" }
        updateDocument(owner, owner.title, mapOf(chunkId to newContent))
    }

    suspend fun addMemoryToIndex(memory: Memory) = withContext(Dispatchers.IO) {
        addMemoryToIndexInternal(memory)
    }

    suspend fun removeMemoryFromIndex(memory: Memory) = withContext(Dispatchers.IO) {
        removeMemoryFromIndexInternal(memory)
    }

    fun loadCloudEmbeddingConfig(): CloudEmbeddingConfig {
        return searchSettingsPreferences.loadCloudEmbedding()
    }

    fun saveCloudEmbeddingConfig(config: CloudEmbeddingConfig) {
        searchSettingsPreferences.saveCloudEmbedding(config.normalized())
    }

    suspend fun getEmbeddingDimensionUsage(): EmbeddingDimensionUsage = withContext(Dispatchers.IO) {
        // 统计不同时持有全库正文/向量；配置在本次统计内保持一致，避免逐条读偏好并计算模型指纹。
        val modelKey = MemoryLibraryPolicy.modelKey(loadCloudEmbeddingConfig())
        var memoryTotal = 0
        var memoryMissing = 0
        var chunkTotal = 0
        var chunkMissing = 0
        val memoryDimensions = mutableMapOf<Int, Int>()
        val chunkDimensions = mutableMapOf<Int, Int>()
        fun current(embedding: Embedding?, key: String?, hash: String?, text: () -> String): Boolean =
            embedding != null && key == modelKey && MemoryLibraryPolicy.validVector(embedding.vector) &&
                hash == MemoryLibraryPolicy.digest(text())
        memoryBox.query().build().use { query ->
            var offset = 0L
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val page = query.find(offset, 128)
                if (page.isEmpty()) break
                page.filterNot(::isFolderPlaceholderMemory).forEach { memory ->
                    memoryTotal++
                    memory.embedding?.vector?.size?.takeIf { it > 0 }?.let {
                        memoryDimensions[it] = (memoryDimensions[it] ?: 0) + 1
                    }
                    if (!current(memory.embedding, memory.embeddingModelKey, memory.embeddingContentHash) {
                            generateTextForEmbedding(memory)
                        }) memoryMissing++
                }
                offset += page.size
            }
        }
        chunkBox.query().build().use { query ->
            var offset = 0L
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val page = query.find(offset, 128)
                if (page.isEmpty()) break
                page.forEach { chunk ->
                    chunkTotal++
                    chunk.embedding?.vector?.size?.takeIf { it > 0 }?.let {
                        chunkDimensions[it] = (chunkDimensions[it] ?: 0) + 1
                    }
                    if (!current(chunk.embedding, chunk.embeddingModelKey, chunk.embeddingContentHash) {
                            chunk.content
                        }) chunkMissing++
                }
                offset += page.size
            }
        }
        fun counts(values: Map<Int, Int>) = values.entries.sortedByDescending { it.value }
            .map { DimensionCount(dimension = it.key, count = it.value) }
        EmbeddingDimensionUsage(memoryTotal = memoryTotal, memoryMissing = memoryMissing,
            memoryDimensions = counts(memoryDimensions), chunkTotal = chunkTotal,
            chunkMissing = chunkMissing, chunkDimensions = counts(chunkDimensions))
    }

    /** 网络在外部完成。沿用 indexLock → ObjectBox 的顺序，提交成功才按最新归属使缓存失效。 */
    internal fun saveRebuiltEmbedding(
        memory: Memory,
        chunk: DocumentChunk?,
        embedding: Embedding?,
        config: CloudEmbeddingConfig,
    ): Boolean = synchronized(indexLock) {
        check(MemoryLibraryPolicy.modelKey(loadCloudEmbeddingConfig()) == MemoryLibraryPolicy.modelKey(config)) {
            "嵌入配置已改变，请重新构建"
        }
        // 空白原文才允许明确清除。服务失败返回 null 时保留旧向量和索引。
        val text = chunk?.content ?: generateTextForEmbedding(memory)
        if (embedding == null && text.isNotBlank()) return@synchronized false
        if (embedding != null && !MemoryLibraryPolicy.validVector(embedding.vector)) return@synchronized false
        val saved = store.callInTx(java.util.concurrent.Callable<Memory?> {
            val owner = memoryBox.get(memory.id) ?: return@Callable null
            if (owner.uuid != memory.uuid || owner.isDocumentNode != memory.isDocumentNode ||
                owner.updatedAt.time != memory.updatedAt.time || owner.archived != memory.archived ||
                owner.title != memory.title || owner.content != memory.content
            ) return@Callable null
            if (chunk == null) {
                if (generateTextForEmbedding(owner) != text || owner.embedding != memory.embedding ||
                    owner.embeddingModelKey != memory.embeddingModelKey ||
                    owner.embeddingContentHash != memory.embeddingContentHash
                ) return@Callable null
                owner.embedding = embedding
                markEmbedding(owner, config)
                memoryBox.put(owner)
            } else {
                val current = chunkBox.get(chunk.id) ?: return@Callable null
                if (!owner.isDocumentNode || chunk.memory.targetId != owner.id ||
                    current.memory.targetId != owner.id || current.content != text ||
                    current.embedding != chunk.embedding || current.embeddingModelKey != chunk.embeddingModelKey ||
                    current.embeddingContentHash != chunk.embeddingContentHash
                ) return@Callable null
                current.embedding = embedding
                markEmbedding(current, config)
                chunkBox.put(current)
            }
            owner
        }) ?: return@synchronized false
        val previousDimension = if (chunk == null) memory.embedding?.vector?.size else null
        addMemoryToIndexInternal(saved, previousDimension = previousDimension)
        true
    }

    suspend fun rebuildVectorIndices(onProgress: (EmbeddingRebuildProgress) -> Unit): EmbeddingRebuildProgress = withContext(Dispatchers.IO) {
        check(rebuildMutex.tryLock()) { "当前空间正在构建索引，请等待完成" }
        try {
            val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
            if (!cloudConfig.isReady()) {
                throw IllegalStateException(context.getString(R.string.memory_embedding_rebuild_requires_config))
            }

            val memories = memoryBox.all
            val documentChunksByMemoryId = memories
                .filter { it.isDocumentNode }
                .associate { memory -> memory.id to loadChunksForDocument(memory) }
            val probeMemory = memories.firstOrNull { generateTextForEmbedding(it).isNotBlank() }
            val probeChunk = if (probeMemory == null) {
                documentChunksByMemoryId.values.asSequence()
                    .flatten()
                    .firstOrNull { it.content.isNotBlank() }
            } else {
                null
            }
            val probeText = probeMemory
                ?.let(::generateTextForEmbedding)
                ?: probeChunk?.content

            if (probeText.isNullOrBlank()) {
                onProgress(
                    EmbeddingRebuildProgress(
                        total = 0,
                        processed = 0,
                        failed = 0,
                        currentStage = "done"
                    )
                )
                return@withContext EmbeddingRebuildProgress(
                    total = 0,
                    processed = 0,
                    failed = 0,
                    currentStage = "done"
                )
            }

            val probeEmbedding = try {
                cloudEmbeddingService.generateEmbeddingOrThrow(cloudConfig, probeText)
            } catch (e: CloudEmbeddingService.CloudEmbeddingException) {
                throw IllegalStateException(e.message ?: context.getString(R.string.memory_embedding_rebuild_probe_failed), e)
            }
            val targetDimension = probeEmbedding.vector.size
            if (targetDimension <= 0) {
                throw IllegalStateException(context.getString(R.string.memory_embedding_rebuild_probe_failed))
            }

            memories.forEach { memory ->
                val textForEmbedding = generateTextForEmbedding(memory)
                if (textForEmbedding.isBlank() && memory.embedding != null) {
                    saveRebuiltEmbedding(memory, null, null, cloudConfig)
                }
                documentChunksByMemoryId[memory.id].orEmpty().forEach { chunk ->
                    if (chunk.content.isBlank() && chunk.embedding != null) {
                        saveRebuiltEmbedding(memory, chunk, null, cloudConfig)
                    }
                }
            }

            val memoriesNeedingEmbedding = memories.filter { memory ->
                val textForEmbedding = generateTextForEmbedding(memory)
                if (textForEmbedding.isBlank()) {
                    false
                } else {
                    val vector = memory.embedding?.vector
                    !hasCurrentEmbedding(memory, cloudConfig) || vector?.size != targetDimension
                }
            }
            val chunksNeedingEmbedding = documentChunksByMemoryId.values
                .asSequence()
                .flatten()
                .filter { chunk ->
                    val textForEmbedding = chunk.content
                    if (textForEmbedding.isBlank()) {
                        false
                    } else {
                        val vector = chunk.embedding?.vector
                        !hasCurrentEmbedding(chunk, cloudConfig) || vector?.size != targetDimension
                    }
                }
                .toList()

            var total = memoriesNeedingEmbedding.size + chunksNeedingEmbedding.size
            var processed = 0
            var failed = 0

            fun report(stage: String) {
                onProgress(
                    EmbeddingRebuildProgress(
                        total = total,
                        processed = processed,
                        failed = failed,
                        currentStage = stage
                    )
                )
            }

            report("preparing")

            report("memory_embedding")
            memoriesNeedingEmbedding.forEach { memory ->
                val textForEmbedding = generateTextForEmbedding(memory)
                val embedding = if (probeMemory?.id == memory.id) {
                    probeEmbedding
                } else {
                    generateEmbedding(textForEmbedding, cloudConfig)
                }
                if (!saveRebuiltEmbedding(memory, null, embedding, cloudConfig)) failed += 1

                processed += 1
                report("memory_embedding")
            }

            report("chunk_embedding")
            val chunksNeedingEmbeddingByMemoryId = chunksNeedingEmbedding.groupBy { it.memory.targetId }
            memories.forEach { memory ->
                chunksNeedingEmbeddingByMemoryId[memory.id].orEmpty().forEach { chunk ->
                    val textForEmbedding = chunk.content
                    val embedding = if (probeChunk?.id == chunk.id) {
                        probeEmbedding
                    } else {
                        generateEmbedding(textForEmbedding, cloudConfig)
                    }
                    if (!saveRebuiltEmbedding(memory, chunk, embedding, cloudConfig)) failed += 1

                    processed += 1
                    report("chunk_embedding")
                }
            }

            val indexedMemories = memoryBox.all
            total += indexedMemories.count { createMemoryIndexItem(it) != null } +
                indexedMemories.filter { it.isDocumentNode }.sumOf { memory ->
                    countDocumentChunkIndexableItems(memory)
                }

            report("memory_index")
            rebuildAllMemoryVectorIndices {
                processed += 1
                report("memory_index")
            }

            report("chunk_index")
            rebuildAllDocumentChunkIndices(cloudConfig) {
                processed += 1
                report("chunk_index")
            }

            processed = total
            report("done")
            EmbeddingRebuildProgress(
                total = total,
                processed = processed,
                failed = failed,
                currentStage = "done"
            )
        } finally {
            rebuildMutex.unlock()
        }
    }

    /**
     * Builds a memory graph from a given list of memories. This is used to display a subset of the
     * entire memory graph, e.g., after a search.
     * @param memories The list of memories to include in the graph.
     * @return A graph of memory facts, independent of presentation.
     */
    suspend fun getGraphForMemories(memories: List<Memory>): MemoryGraph = withContext(Dispatchers.IO) {
        // 调用者已经限定类型、归档、目录与数量，图谱不能再次扩大集合。
        buildGraphFromMemories(memories)

    }

    /** Retrieves a single memory by its UUID. */
    suspend fun getMemoryByUuid(uuid: String): Memory? =
            withContext(Dispatchers.IO) {
                memoryBox.query(Memory_.uuid.equal(uuid)).build().use { it.findUnique() }
            }

    /**
     * 获取所有唯一的文件夹路径。
     * @return 所有唯一的文件夹路径列表。
     */
    /** Group only the current role's AI-visible data. Do not expose private titles or pending proposals. */
    suspend fun aiLibraryStatistics(path: String?): List<String> = withContext(Dispatchers.IO) {
        val records = (if (path == null) memoryBox.all else getMemoriesByFolderPath(path)).filter {
            !isFolderPlaceholderMemory(it) && MemoryCognitivePolicy.isAiEnabled(it)
        }
        val archived = records.count { it.archived }
        buildList {
            add("total=${records.size} active=${records.size - archived} archived=$archived")
            fun counts(label: String, groups: Map<String, Int>) {
                for ((key, count) in groups.toSortedMap()) add("$label=${key.replace('\n', ' ')} count=$count")
            }
            counts("kind", records.groupingBy { MemoryLibraryPolicy.kind(it) }.eachCount())
            counts("folder", records.groupingBy { it.folderPath.orEmpty().ifBlank { ROOT_FOLDER_TOKEN } }.eachCount())
            counts("tag", records.asSequence().flatMap { it.tags.asSequence() }.groupingBy { it.name }.eachCount())
        }
    }

    suspend fun getAllFolderPaths(aiOnly: Boolean = false): List<String> = withContext(Dispatchers.IO) {
        val allMemories = memoryBox.all
        com.kiyori.platform.util.AppLogger.d("MemoryRepository", "getAllFolderPaths: Total memories: ${allMemories.size}")
        // 只返回真实目录：根（未归类）不是一个可重命名或删除的目录，由调用方用空路径表达，
        // 否则本地化文案会作为路径进入树、下拉框和工具参数。
        // 同时补全中间层级，"工作/项目A" 必然意味着存在 "工作"，逐级浏览不能少一层。
        val folderPaths = allMemories
            .filter { !aiOnly || isFolderPlaceholderMemory(it) || MemoryCognitivePolicy.isAiEnabled(it) }
            .mapNotNull { normalizeStoredFolderPath(it.folderPath) }
            .flatMap { path ->
                path.split('/').runningReduce { parent, name -> "$parent/$name" }
            }
            .distinct()
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
        com.kiyori.platform.util.AppLogger.d("MemoryRepository", "getAllFolderPaths: Unique folders: ${folderPaths.size}")
        folderPaths
    }

    /**
     * 按文件夹路径获取记忆（包括所有子文件夹）。
     * @param folderPath 文件夹路径。
     * @return 该文件夹及其所有子文件夹下的记忆列表。
     */
    suspend fun getMemoriesByFolderPath(folderPath: String): List<Memory> = withContext(Dispatchers.IO) {
        val normalizedTarget = normalizeStoredFolderPath(folderPath)
        if (normalizedTarget == null) {
            memoryBox.all.filter { normalizeStoredFolderPath(it.folderPath) == null }
        } else {
            memoryBox.all.filter { memory ->
                val path = normalizeStoredFolderPath(memory.folderPath) ?: return@filter false
                path == normalizedTarget || path.startsWith("$normalizedTarget/")
            }
        }
    }

    /**
     * 获取指定文件夹的图谱（包括跨文件夹的边）。
     * @param folderPath 文件夹路径。
     * @return 该文件夹的图谱对象。
     */
    suspend fun getGraphForFolder(folderPath: String): MemoryGraph = withContext(Dispatchers.IO) {
        val memories = getMemoriesByFolderPath(folderPath)
        buildGraphFromMemories(memories)
    }

    /**
     * 重命名文件夹（更新该文件夹下所有记忆的 folderPath）。
     * @param oldPath 旧的文件夹路径。
     * @param newPath 新的文件夹路径。
     * @return 是否成功。
     */
    private fun markMovedInTx(memory: Memory) {
        val revision = MemoryCognitivePolicy.revision(memory)
        applyPropertiesInTx(memory, mapOf(MemoryCognitivePolicy.PROP_REVISION to (revision + 1).toString()))
        memory.updatedAt = Date(maxOf(System.currentTimeMillis(), memory.updatedAt.time + 1))
    }

    suspend fun renameFolder(oldPath: String, newPath: String, aiOnly: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        validateFolderPath(oldPath)
        validateFolderPath(newPath)
        val old = normalizeStoredFolderPath(oldPath) ?: return@withContext false
        val target = normalizeStoredFolderPath(newPath) ?: return@withContext false
        if (old == target) return@withContext true
        require(!target.startsWith("$old/")) { "不能移动到自身的子文件夹" }
        store.callInTx<Boolean> {
            val all = memoryBox.all
            require(all.none { normalizeStoredFolderPath(it.folderPath)?.let { path -> path == target || path.startsWith("$target/") } == true }) { "目标文件夹已存在" }
            val records = all.filter { normalizeStoredFolderPath(it.folderPath)?.let { path -> path == old || path.startsWith("$old/") } == true }
            require(records.isNotEmpty()) { "原文件夹已不存在" }
            if (aiOnly) records.filterNot(::isFolderPlaceholderMemory).forEach(::requireAiAccess)
            records.forEach { memory ->
                memory.folderPath = target + requireNotNull(normalizeStoredFolderPath(memory.folderPath)).removePrefix(old)
                markMovedInTx(memory)
            }
            memoryBox.put(records)
            true
        }
    }

    /**
     * 移动记忆到新文件夹（原子校验目标目录及批内活动标题唯一性）。
     * @param memoryIds 要移动的记忆ID列表。
     * @param targetFolderPath 目标文件夹路径。
     * @return 是否成功。
     */
    suspend fun moveMemoriesToFolder(
        memoryIds: List<Long>,
        targetFolderPath: String,
        aiOnly: Boolean = false,
        expectedSource: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        validateFolderPath(targetFolderPath)
        require(memoryIds.isNotEmpty()) { "请选择要移动的条目" }
        val target = normalizeStoredFolderPath(targetFolderPath)
        store.callInTx<Boolean> {
            val distinctIds = memoryIds.distinct()
            val movingIdSet = distinctIds.toSet()
            val records = distinctIds.map { requireNotNull(memoryBox.get(it)) { "条目已被删除，请刷新后重试" } }
            if (aiOnly) records.forEach { entry ->
                requireAiAccess(entry)
                if (expectedSource != null) {
                    val parent = normalizeStoredFolderPath(expectedSource)
                    val actual = normalizeStoredFolderPath(entry.folderPath)
                    check(actual == parent || (parent != null && actual?.startsWith("$parent/") == true)) {
                        "Source folder changed. Refresh the selection."
                    }
                }
            }
            val batchActiveKeys = mutableSetOf<Pair<String, String>>()
            records.forEach { memory ->
                if (!memory.archived && !isFolderPlaceholderMemory(memory)) {
                    val key = memory.title to MemoryLibraryPolicy.kind(memory)
                    require(batchActiveKeys.add(key)) {
                        "目标目录内待移动批次存在同名条目「${memory.title}」，请先重命名后再移动。"
                    }
                    memoryBox.query(Memory_.title.equal(memory.title, QueryBuilder.StringOrder.CASE_SENSITIVE))
                        .build().use { query ->
                            query.find().firstOrNull { existing ->
                                existing.id !in movingIdSet &&
                                    !existing.archived &&
                                    !isFolderPlaceholderMemory(existing) &&
                                    normalizeStoredFolderPath(existing.folderPath) == target &&
                                    MemoryLibraryPolicy.kind(existing) == MemoryLibraryPolicy.kind(memory)
                            }?.let { existing ->
                                if (aiOnly) requireAiAccess(existing)
                                throw IllegalArgumentException(
                                    "目标目录已存在同名条目「${existing.title}」（uuid: ${existing.uuid}），请先重命名后再移动。"
                                )
                            }
                        }
                }
            }
            records.forEach {
                if (normalizeStoredFolderPath(it.folderPath) != target) {
                    it.folderPath = target
                    markMovedInTx(it)
                }
            }
            memoryBox.put(records)
            true
        }
    }

    /**
     * 创建新文件夹（实际上是通过在该路径下创建一个占位记忆来实现）。
     * @param folderPath 新文件夹的路径。
     * @return 是否成功。
     */
    suspend fun createFolder(folderPath: String): Boolean = withContext(Dispatchers.IO) {
        validateFolderPath(folderPath)
        // 失败原因必须能传到调用方：吞掉异常只会留下一句「无法创建文件夹」。
        val normalizedFolderPath = requireNotNull(normalizeStoredFolderPath(folderPath)) { "请输入文件夹名称" }
        // 已存在的路径不是一次成功创建；沿用旧的静默返回会让重名提交看起来生效。
        require(memoryBox.all.none {
            val path = normalizeStoredFolderPath(it.folderPath)
            path == normalizedFolderPath || path?.startsWith("$normalizedFolderPath/") == true
        }) { "目标文件夹已存在" }

        // 创建一个占位记忆
        val placeholder = Memory(
            title = FOLDER_PLACEHOLDER_TITLE,
            content = context.getString(R.string.memory_repository_folder_description_content, normalizedFolderPath),
            source = FOLDER_PLACEHOLDER_SOURCE,
            uuid = UUID.randomUUID().toString(),
            folderPath = normalizedFolderPath
        )
        memoryBox.put(placeholder)
        addMemoryToIndexInternal(placeholder)
        true
    }

    /**
     * 创建新记忆并自动生成embedding，单事务原子提交事实、标签、认知属性与可选的事实替代演进。
     */
    suspend fun createMemory(
        title: String,
        content: String,
        contentType: String = "text/plain",
        source: String = "user_input",
        folderPath: String = "",
        tags: List<String>? = null,
        credibility: Float = 0.8f,
        importance: Float = 0.5f,
        libraryKind: String = MemoryLibraryPolicy.MEMORY,
        category: String = "other",
        diaryPhase: String = MemoryDiaryPolicy.NOTE,
        pinned: Boolean = false,
        validFromMs: Long? = null,
        validUntilMs: Long? = null,
        supersedesUuid: String? = null,
        archiveSuperseded: Boolean = true,
        aiEnabled: Boolean = true,
        origin: String? = null,
        evidenceRef: String? = null,
        projectScope: String? = null,
        recordActivity: Boolean = true,
        aiOnly: Boolean = false,
    ): Memory? = withContext(Dispatchers.IO) {
        require(title.isNotBlank() && content.isNotBlank()) { "标题和正文不能为空" }
        if (validFromMs != null && validUntilMs != null) {
            require(validFromMs <= validUntilMs) { "生效时间不能晚于失效时间" }
        }
        validateFolderPath(folderPath)
        MemoryLibraryPolicy.requireWritableKind(libraryKind)
        require(category in MemoryLibraryPolicy.categories)
        // 日记的开篇内容就是第一条记录：正文结构只在这里生成一次，
        // UI 与工具都不自己拼时间戳，否则两条路径写出的日记会解析成不同结构。
        val storedContent = if (libraryKind == MemoryLibraryPolicy.DIARY) {
            MemoryDiaryPolicy.seed(content.trim(), diaryPhase, Date())
        } else {
            content.trim()
        }
        val normalizedTags = tags
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
        val normalizedSupersedesUuid = supersedesUuid?.trim()?.takeIf { it.isNotEmpty() }
        val targetFolder = normalizeStoredFolderPath(folderPath)
        val sanitizedTitle = ConversationAuditRedactor.redactText(title.trim()).value
        val sanitizedContent = ConversationAuditRedactor.redactText(storedContent).value
        val sanitizedSource = ConversationAuditRedactor.redactText(source).value
        val nowMs = System.currentTimeMillis()
        val isFutureScheduled = validFromMs != null && validFromMs > nowMs

        // 预检替代目标是否存在（事务内仍会重新读取校验），避免在无效目标上浪费云端嵌入请求。
        val preflightSupersededTarget = normalizedSupersedesUuid?.let { uuid ->
            requireNotNull(findMemoryByUuid(uuid)) { "要替代的原记忆不存在（uuid: $uuid）" }
        }
        if (aiOnly && preflightSupersededTarget != null) requireAiAccess(preflightSupersededTarget)
        val preflightRevision = preflightSupersededTarget?.let(MemoryCognitivePolicy::revision)
        val willReleaseSameTitle = preflightSupersededTarget != null &&
            archiveSuperseded &&
            !isFutureScheduled &&
            normalizeStoredFolderPath(preflightSupersededTarget.folderPath) == targetFolder &&
            MemoryLibraryPolicy.kind(preflightSupersededTarget) == libraryKind &&
            preflightSupersededTarget.title == sanitizedTitle

        // 同一目录内标题即身份；允许同名替代在旧条目归档释放位置后合法换版。
        if (!willReleaseSameTitle) {
            findMemoriesByTitle(sanitizedTitle).firstOrNull { existing ->
                !existing.archived &&
                    normalizeStoredFolderPath(existing.folderPath) == targetFolder &&
                    MemoryLibraryPolicy.kind(existing) == libraryKind &&
                    existing.uuid != preflightSupersededTarget?.uuid
            }?.let { existing ->
                if (aiOnly) requireAiAccess(existing)
                throw IllegalArgumentException(
                    "同目录已存在同名条目（uuid: ${existing.uuid}）。请改用 update_memory(uuid=…) 更新，或换一个标题。"
                )
            }
        }

        val resolvedOrigin = origin?.takeIf { it.isNotBlank() } ?: when {
            sanitizedSource == "ai_created" -> MemoryCognitivePolicy.ORIGIN_AI_CREATED
            sanitizedSource.startsWith("chat:") || sanitizedSource == "memory_analysis" -> MemoryCognitivePolicy.ORIGIN_CHAT_EXTRACTED
            sanitizedSource == "document_import" -> MemoryCognitivePolicy.ORIGIN_DOCUMENT_IMPORT
            else -> MemoryCognitivePolicy.ORIGIN_USER_MANUAL
        }

        val memory = Memory(
            title = sanitizedTitle,
            content = sanitizedContent,
            contentType = contentType,
            source = sanitizedSource,
            credibility = credibility.coerceIn(0f, 1f),
            importance = importance.coerceIn(0f, 1f),
            libraryKind = libraryKind,
            category = category,
            folderPath = targetFolder,
            createdAt = Date(nowMs),
            updatedAt = Date(nowMs),
            lastAccessedAt = Date(nowMs),
        )
        val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
        val textForEmbedding = generateTextForEmbedding(memory)
        if (textForEmbedding.isNotBlank()) {
            memory.embedding = generateEmbedding(textForEmbedding, cloudConfig)
        }
        markEmbedding(memory, cloudConfig)

        val savedMemory = synchronized(indexLock) {
            // 缓存失效先于事实提交：磁盘错误不能让已保存条目表现为失败并诱发重复创建。
            addMemoryToIndexInternal(memory)
            store.callInTx(java.util.concurrent.Callable {
                val txNow = System.currentTimeMillis()
                val oldTarget = normalizedSupersedesUuid?.let { uuid ->
                    requireNotNull(
                        memoryBox.query(Memory_.uuid.equal(uuid)).build().use { it.findFirst() }
                    ) { "要替代的原记忆不存在或已被删除（uuid: $uuid）" }
                }
                if (aiOnly && oldTarget != null) {
                    requireAiAccess(oldTarget)
                    check(MemoryCognitivePolicy.revision(oldTarget) == preflightRevision) {
                        "REVISION_CONFLICT: re-read superseded entry."
                    }
                    check(oldTarget.updatedAt == preflightSupersededTarget?.updatedAt) { "REVISION_CONFLICT: re-read superseded entry." }
                }
                if (oldTarget != null && archiveSuperseded && !isFutureScheduled) {
                    // 先释放旧同名槽位，使合法同名事实换版在单事务内通过唯一性约束。
                    oldTarget.archived = true
                    memoryBox.put(oldTarget)
                }
                requireUniqueTitle(memory, aiOnly)
                if (!normalizedTags.isNullOrEmpty()) {
                    normalizedTags.forEach { tagName ->
                        val tag =
                            tagBox.query(MemoryTag_.name.equal(tagName, QueryBuilder.StringOrder.CASE_SENSITIVE))
                                .build().use { it.findFirst() }
                                ?: MemoryTag(name = tagName)
                        memory.tags.add(tag)
                    }
                }
                memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_REVISION, value = "1"))
                memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_RECORDED_AT, value = txNow.toString()))
                memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_CONTENT_FROM, value = txNow.toString()))
                memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_ORIGIN, value = resolvedOrigin))
                if (pinned) memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_PINNED, value = "true"))
                if (!aiEnabled) memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_AI_ENABLED, value = "false"))
                validFromMs?.let { memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_VALID_FROM, value = it.toString())) }
                validUntilMs?.let { memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_VALID_UNTIL, value = it.toString())) }
                evidenceRef?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_EVIDENCE_REF, value = it))
                }
                projectScope?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    memory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_PROJECT_SCOPE, value = it))
                }
                memoryBox.put(memory)
                if (oldTarget != null) {
                    applySupersessionInTx(
                        oldMemory = oldTarget,
                        newMemory = memory,
                        nowMs = txNow,
                        newValidFromMs = validFromMs,
                        archiveOld = archiveSuperseded,
                        reason = "Superseded by newer memory",
                    )
                }
                memory
            })
        }

        if (recordActivity) {
            governanceStore.recordActivity(
                MemoryActivityEvent(
                    type = if (normalizedSupersedesUuid != null) MemoryActivityType.SUPERSEDED else MemoryActivityType.CREATED,
                    targetUuid = savedMemory.uuid,
                    targetTitle = savedMemory.title,
                    previousUuid = normalizedSupersedesUuid,
                    summary = savedMemory.content.take(120),
                    origin = resolvedOrigin,
                    sourceRef = evidenceRef ?: sanitizedSource,
                    targetRevision = 1,
                    reversible = normalizedSupersedesUuid == null,
                )
            )
        }
        savedMemory
    }

    /**
     * 更新已有记忆内容（title/content等），单事务原子提交字段变更、归档状态、AI 调用许可、强化与修订递增。
     */
    suspend fun updateMemory(
        memory: Memory,
        newTitle: String,
        newContent: String,
        newContentType: String = memory.contentType,
        newSource: String = memory.source,
        newCredibility: Float = memory.credibility,
        newImportance: Float = memory.importance,
        newFolderPath: String? = memory.folderPath,
        newTags: List<String>? = null,
        newLibraryKind: String = MemoryLibraryPolicy.kind(memory),
        newCategory: String = MemoryLibraryPolicy.category(memory),
        newPinned: Boolean? = null,
        newValidFromMs: Long? = null,
        newValidUntilMs: Long? = null,
        clearValidFrom: Boolean = false,
        clearValidUntil: Boolean = false,
        newArchived: Boolean? = null,
        reinforce: Boolean = false,
        newAiEnabled: Boolean? = null,
        expectedRevision: Int? = null,
        recordActivity: Boolean = true,
        aiOnly: Boolean = false,
    ): Memory? = withContext(Dispatchers.IO) {
        newFolderPath?.let(::validateFolderPath)
        require(!memory.isDocumentNode || newContent == memory.content) { "文档正文请按区块编辑，不能只覆盖摘要" }
        val expectedUpdatedAt = memory.updatedAt.time
        val draft = requireNotNull(memoryBox.get(memory.id)) { "条目已被删除" }
        check(draft.updatedAt.time == expectedUpdatedAt) { "条目已被其他操作修改，请刷新后重试" }
        if (aiOnly) requireAiAccess(draft)
        val existingSnap = MemoryCognitivePolicy.read(draft)
        if (expectedRevision != null) {
            check(existingSnap.revision == expectedRevision) {
                "版本冲突：当前修订为 ${existingSnap.revision}，预期为 $expectedRevision，请重新读取后再更新。"
            }
        }
        val resolvedValidFrom = if (clearValidFrom) null else (newValidFromMs ?: existingSnap.validFromMs)
        val resolvedValidUntil = if (clearValidUntil) null else (newValidUntilMs ?: existingSnap.validUntilMs)
        if (resolvedValidFrom != null && resolvedValidUntil != null) {
            require(resolvedValidFrom <= resolvedValidUntil) { "生效时间不能晚于失效时间" }
        }
        MemoryLibraryPolicy.requireWritableKind(newLibraryKind)
        require(newCategory == MemoryLibraryPolicy.category(memory) || newCategory.isBlank() || newCategory in MemoryLibraryPolicy.categories)
        val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
        val previousDimension = draft.embedding?.vector?.size
        val sanitizedCredibility = newCredibility.coerceIn(0.0f, 1.0f)
        val sanitizedImportance = newImportance.coerceIn(0.0f, 1.0f)
        require(newTitle.isNotBlank() && newContent.isNotBlank()) { "标题和正文不能为空" }
        val sanitizedBody = if (draft.content == newContent) draft.content else ConversationAuditRedactor.redactText(newContent).value
        val sanitizedOrigin = if (draft.source == newSource) draft.source else ConversationAuditRedactor.redactText(newSource).value
        val contentChanged = draft.content != sanitizedBody
        val resolvedArchived = newArchived ?: draft.archived
        // 重命名、移动或恢复归档都可能撞上同目录同名条目；写入前拒绝，避免事后无法按标题定位。
        val nextFolder = normalizeStoredFolderPath(newFolderPath)
        val sanitizedTitle = ConversationAuditRedactor.redactText(newTitle.trim()).value
        val titleChanged = draft.title != sanitizedTitle
        val normalizedTags = newTags?.map(String::trim)?.filter(String::isNotEmpty)?.distinct()
        if (!reinforce && !titleChanged && !contentChanged && draft.contentType == newContentType &&
            draft.source == sanitizedOrigin && draft.credibility == sanitizedCredibility && draft.importance == sanitizedImportance &&
            draft.archived == resolvedArchived && nextFolder == normalizeStoredFolderPath(draft.folderPath) &&
            MemoryLibraryPolicy.kind(draft) == newLibraryKind && MemoryLibraryPolicy.category(draft) == newCategory &&
            (newPinned == null || existingSnap.pinned == newPinned) && (newAiEnabled == null || existingSnap.aiEnabled == newAiEnabled) &&
            resolvedValidFrom == existingSnap.validFromMs && resolvedValidUntil == existingSnap.validUntilMs &&
            (normalizedTags == null || draft.tags.map { it.name }.toSet() == normalizedTags.toSet())
        ) return@withContext draft
        if (!resolvedArchived && (titleChanged || nextFolder != normalizeStoredFolderPath(draft.folderPath) || draft.archived)) {
            findMemoriesByTitle(sanitizedTitle).firstOrNull { existing ->
                existing.id != draft.id && !existing.archived &&
                    MemoryLibraryPolicy.kind(existing) == newLibraryKind &&
                    normalizeStoredFolderPath(existing.folderPath) == nextFolder
            }?.let { existing ->
                throw IllegalArgumentException("同目录已存在同名条目（uuid: ${existing.uuid}），请换一个标题或目录。")
            }
        }

        val needsReEmbedding =
            contentChanged || titleChanged || !hasCurrentEmbedding(draft, cloudConfig)

        // 更新记忆属性
        draft.apply {
            title = sanitizedTitle
            content = sanitizedBody
            contentType = newContentType
            source = sanitizedOrigin
            libraryKind = newLibraryKind
            category = newCategory.ifBlank { "other" }
            credibility = sanitizedCredibility
            importance = sanitizedImportance
            folderPath = nextFolder
            archived = resolvedArchived
            if (reinforce) {
                lastAccessedAt = Date()
            }
        }

        val newEmbedding = if (needsReEmbedding) {
            val textForEmbedding = generateTextForEmbedding(draft)
            generateEmbedding(textForEmbedding, cloudConfig)
        } else {
            draft.embedding
        }
        draft.embedding = newEmbedding
        markEmbedding(draft, cloudConfig)

        // 更新标签
        if (newTags != null) {
            draft.tags.clear() // 清除旧标签
            normalizedTags.orEmpty().forEach { tagName ->
                // Find existing tag or create a new one
                val tag = tagBox.query(MemoryTag_.name.equal(tagName, QueryBuilder.StringOrder.CASE_SENSITIVE))
                    .build().use { it.findFirst() } ?: MemoryTag(name = tagName)
                draft.tags.add(tag)
            }
        }

        val nextRevision = existingSnap.revision + 1
        draft.apply {
            this.updatedAt = Date(maxOf(System.currentTimeMillis(), expectedUpdatedAt + 1))
        }

        val propertyUpdates = buildMap<String, String?> {
            put(MemoryCognitivePolicy.PROP_REVISION, nextRevision.toString())
            if (contentChanged || titleChanged || memory.source != sanitizedOrigin || memory.contentType != newContentType) {
                put(MemoryCognitivePolicy.PROP_CONTENT_FROM, draft.updatedAt.time.toString())
            }
            if (newPinned != null) put(MemoryCognitivePolicy.PROP_PINNED, if (newPinned) "true" else null)
            if (newAiEnabled != null) put(MemoryCognitivePolicy.PROP_AI_ENABLED, if (newAiEnabled) null else "false")
            if (clearValidFrom) put(MemoryCognitivePolicy.PROP_VALID_FROM, null)
            else if (newValidFromMs != null) put(MemoryCognitivePolicy.PROP_VALID_FROM, newValidFromMs.toString())
            if (clearValidUntil) put(MemoryCognitivePolicy.PROP_VALID_UNTIL, null)
            else if (newValidUntilMs != null) put(MemoryCognitivePolicy.PROP_VALID_UNTIL, newValidUntilMs.toString())
            if (reinforce) put(MemoryCognitivePolicy.PROP_RECALL_COUNT, (existingSnap.recallCount + 1).toString())
        }

        // 单事务内复检并发状态、唯一标题约束并原子提交全部变更。
        synchronized(indexLock) {
            if (needsReEmbedding) addMemoryToIndexInternal(draft, previousDimension = previousDimension)
            store.runInTx {
                val latest = requireNotNull(memoryBox.get(draft.id)) { "条目已被删除" }
                if (aiOnly) requireAiAccess(latest)
                check(latest.updatedAt.time == expectedUpdatedAt) { "版本冲突：条目已被其他操作修改，请刷新后重试" }
                if (expectedRevision != null) {
                    val latestRev = MemoryCognitivePolicy.read(latest).revision
                    check(latestRev == expectedRevision) { "版本冲突：条目已被其他操作修改，请刷新后重试" }
                }
                if (!draft.archived) {
                    requireUniqueTitle(draft, aiOnly)
                }
                applyPropertiesInTx(draft, propertyUpdates)
                memoryBox.put(draft)
            }
        }

        if (recordActivity) {
            governanceStore.recordActivity(
                MemoryActivityEvent(
                    type = MemoryActivityType.UPDATED,
                    targetUuid = draft.uuid,
                    targetTitle = draft.title,
                    summary = draft.content.take(120),
                    origin = MemoryCognitivePolicy.inferOrigin(draft),
                    sourceRef = draft.source,
                    targetRevision = nextRevision,
                    reversible = false,
                )
            )
        }
        draft
    }

    /**
     * 续写日记：在正文末尾追加一条带时间戳的记录。
     *
     * 追加走与普通编辑相同的写入路径，因此并发校验、重新嵌入和索引失效都只有一份实现；
     * 历史记录不被改写，续写只增加新的小节。已归档的日记先恢复再续写，
     * 否则追加的内容会立刻落进检索范围之外。
     */
    suspend fun appendDiaryEntry(
        memory: Memory,
        body: String,
        phase: String = MemoryDiaryPolicy.NOTE,
        aiOnly: Boolean = false,
        reopen: Boolean = false,
    ): Memory? = withContext(Dispatchers.IO) {
        require(MemoryLibraryPolicy.kind(memory) == MemoryLibraryPolicy.DIARY) { "只有日记可以续写" }
        require(!memory.archived) { "已归档的日记需要先恢复才能续写" }
        // 追加必须基于库里的最新正文。沿用调用方手里的快照会在两次续写之间丢掉先写入的那条，
        // 而追加本身没有“覆盖”语义，重新读取不会掩盖任何冲突。
        val current = requireNotNull(memoryBox.get(memory.id)) { "日记已被删除" }
        require(MemoryLibraryPolicy.kind(current) == MemoryLibraryPolicy.DIARY) { "只有日记可以续写" }
        require(!current.archived) { "已归档的日记需要先恢复才能续写" }
        if (aiOnly) {
            requireAiAccess(current)
            val closed = MemoryDiaryPolicy.status(current.content) == MemoryDiaryPolicy.STATUS_CLOSED
            require(!closed || (reopen && phase != MemoryDiaryPolicy.CLOSED)) {
                "DIARY_CLOSED: use reopen=true with a non-closed phase to explicitly continue this diary."
            }
            require(!reopen || closed) { "The diary is active. Omit reopen." }
        }
        updateMemory(
            memory = current,
            newTitle = current.title,
            newContent = MemoryDiaryPolicy.append(current.content, body, phase, Date()),
            expectedRevision = MemoryCognitivePolicy.revision(current),
            aiOnly = aiOnly,
            newLibraryKind = MemoryLibraryPolicy.DIARY,
        )
    }

    /**
     * 唯一的原子记忆合并实现：
     * - 严格校验所有请求 UUID 均存在、活跃、非文档且为普通记忆（拒绝静默跳过已删源条目）
     * - 在事务外预计算嵌入，避免事务完成后再以过期对象覆盖人工编辑
     * - 在单次事务内归档全部源条目、校验合并后唯一标题、重定向全部图谱出/入边并落盘
     */
    suspend fun mergeMemoriesByUuids(
        sourceUuids: List<String>,
        newTitle: String,
        newContent: String,
        newTags: List<String>,
        folderPath: String,
    ): Memory? = withContext(Dispatchers.IO) {
        val distinctUuids = sourceUuids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(distinctUuids.size >= 2) { "至少需要两条不同的活跃记忆才能合并" }
        require(newTitle.isNotBlank() && newContent.isNotBlank()) { "合并后的标题和正文不能为空" }
        validateFolderPath(folderPath)

        val preflightSources = distinctUuids.map { uuid ->
            val item = requireNotNull(findMemoryByUuid(uuid)) { "待合并条目不存在或已被删除（uuid: $uuid）" }
            require(!item.archived) { "已归档条目不能参与合并（uuid: $uuid）" }
            require(!item.isDocumentNode && MemoryLibraryPolicy.kind(item) == MemoryLibraryPolicy.MEMORY) {
                "仅普通记忆支持合并，日记与知识文档不能参与合并（uuid: $uuid）"
            }
            item
        }

        val normalizedTargetFolder = normalizeStoredFolderPath(folderPath)
        val sanitizedTitle = ConversationAuditRedactor.redactText(newTitle.trim()).value
        val sanitizedContent = ConversationAuditRedactor.redactText(newContent.trim()).value

        // 在事务外预计算嵌入，避免持锁或提交后再写回过期实体。
        val cloudConfig = searchSettingsPreferences.loadCloudEmbedding()
        val precomputedEmbedding = generateEmbedding("$sanitizedTitle\n$sanitizedContent", cloudConfig)

        var createdMemory: Memory? = null
        synchronized(indexLock) {
            // 先让派生缓存失效，保证事务提交后不会残留旧向量文件。
            preflightSources.forEach(::removeMemoryFromIndexInternal)
            store.runInTx {
                val txNow = System.currentTimeMillis()
                val sources = distinctUuids.map { uuid ->
                    val item = requireNotNull(
                        memoryBox.query(Memory_.uuid.equal(uuid)).build().use { it.findFirst() }
                    ) { "待合并条目在提交前已被删除（uuid: $uuid）" }
                    require(!item.archived) { "待合并条目已被归档，无法合并（uuid: $uuid）" }
                    require(!item.isDocumentNode && MemoryLibraryPolicy.kind(item) == MemoryLibraryPolicy.MEMORY) {
                        "仅普通记忆支持合并（uuid: $uuid）"
                    }
                    item
                }

                val mergedMemory = Memory(
                    title = sanitizedTitle,
                    content = sanitizedContent,
                    folderPath = normalizedTargetFolder,
                    source = "merged_from_memory",
                    importance = sources.maxOf { it.importance },
                    credibility = sources.maxOf { it.credibility },
                    category = MemoryLibraryPolicy.category(sources.first()),
                    libraryKind = MemoryLibraryPolicy.MEMORY,
                    createdAt = Date(txNow),
                    updatedAt = Date(txNow),
                    lastAccessedAt = Date(txNow),
                )
                mergedMemory.embedding = precomputedEmbedding
                markEmbedding(mergedMemory, cloudConfig)
                mergedMemory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_REVISION, value = "1"))
                mergedMemory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_RECORDED_AT, value = txNow.toString()))
                mergedMemory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_ORIGIN, value = MemoryCognitivePolicy.ORIGIN_MERGED))
                val anyPinned = sources.any { MemoryCognitivePolicy.isPinned(it) }
                if (anyPinned) {
                    mergedMemory.properties.add(MemoryProperty(key = MemoryCognitivePolicy.PROP_PINNED, value = "true"))
                }

                // 先归档全部源条目以释放可能的同名标题槽位，再校验合并后标题唯一性。
                sources.forEach { src ->
                    src.archived = true
                    src.updatedAt = Date(maxOf(txNow, src.updatedAt.time + 1))
                }
                memoryBox.put(sources)
                requireUniqueTitle(mergedMemory)

                memoryBox.put(mergedMemory)
                val mergedTags = (newTags + sources.flatMap { s -> runCatching { s.tags.map { it.name } }.getOrDefault(emptyList()) })
                    .map { it.trim() }.filter { it.isNotBlank() }.distinct()
                mergedTags.forEach { tagName ->
                    val tag = tagBox.query(MemoryTag_.name.equal(tagName, QueryBuilder.StringOrder.CASE_SENSITIVE))
                        .build().use { it.findFirst() } ?: MemoryTag(name = tagName)
                    mergedMemory.tags.add(tag)
                }
                memoryBox.put(mergedMemory)

                val allLinksToProcess = linkedMapOf<Long, MemoryLink>()
                val sourceIdsSet = sources.map { it.id }.toSet()
                sources.forEach {
                    it.links.reset()
                    it.backlinks.reset()
                    it.links.forEach { link -> allLinksToProcess[link.id] = link }
                    it.backlinks.forEach { link -> allLinksToProcess[link.id] = link }
                }
                val linksToKeep = mutableListOf<MemoryLink>()
                val linksToRemoveIds = mutableListOf<Long>()
                val seenEdges = mutableSetOf<Triple<Long, Long, String>>()
                allLinksToProcess.values.forEach { link ->
                    if (link.source.targetId in sourceIdsSet) link.source.target = mergedMemory
                    if (link.target.targetId in sourceIdsSet) link.target.target = mergedMemory
                    val resolvedSourceId = link.source.targetId
                    val resolvedTargetId = link.target.targetId
                    val edgeKey = Triple(resolvedSourceId, resolvedTargetId, link.type)
                    if (resolvedSourceId == resolvedTargetId || !seenEdges.add(edgeKey)) {
                        linksToRemoveIds += link.id
                    } else {
                        linksToKeep += link
                    }
                }
                // ObjectBox 中 Memory.links 是独立 ToMany 关联表（非 @Backlink），同步维护 mergedMemory.links。
                if (linksToRemoveIds.isNotEmpty()) linkBox.removeByIds(linksToRemoveIds)
                if (linksToKeep.isNotEmpty()) linkBox.put(linksToKeep)
                linksToKeep
                    .filter { it.source.targetId == mergedMemory.id }
                    .forEach { mergedMemory.links.add(it) }
                memoryBox.put(mergedMemory)

                sources.forEach { src ->
                    src.links.clear()
                    val srcSnap = MemoryCognitivePolicy.read(src)
                    applyPropertiesInTx(
                        src,
                        mapOf(
                            MemoryCognitivePolicy.PROP_VALID_UNTIL to txNow.toString(),
                            MemoryCognitivePolicy.PROP_SUPERSEDED_BY to mergedMemory.uuid,
                            MemoryCognitivePolicy.PROP_SUPERSEDED_AT to txNow.toString(),
                            MemoryCognitivePolicy.PROP_REVISION to (srcSnap.revision + 1).toString(),
                        )
                    )
                    src.updatedAt = Date(maxOf(txNow, src.updatedAt.time + 1))
                }
                memoryBox.put(sources)
                createdMemory = mergedMemory
            }
            createdMemory?.let { addMemoryToIndexInternal(it) }
        }

        createdMemory?.let { merged ->
            governanceStore.recordActivity(
                MemoryActivityEvent(
                    type = MemoryActivityType.MERGED,
                    targetUuid = merged.uuid,
                    targetTitle = merged.title,
                    summary = merged.content.take(120),
                    origin = MemoryCognitivePolicy.ORIGIN_MERGED,
                    targetRevision = 1,
                    reversible = false,
                )
            )
        }
        createdMemory
    }

    /**
     * 按唯一活跃标题列表合并记忆：解析为稳定 UUID 后委托给唯一的 `mergeMemoriesByUuids` 实现。
     */
    suspend fun mergeMemories(
        sourceTitles: List<String>,
        newTitle: String,
        newContent: String,
        newTags: List<String>,
        folderPath: String
    ): Memory? = withContext(Dispatchers.IO) {
        val resolvedUuids = mutableListOf<String>()
        for (title in sourceTitles.distinct()) {
            val matches = findMemoriesByTitle(title).filter { !it.archived && !it.isDocumentNode && MemoryLibraryPolicy.kind(it) == MemoryLibraryPolicy.MEMORY }
            require(matches.size <= 1) { "同名条目不能自动合并，请先核查 UUID" }
            matches.singleOrNull()?.let { resolvedUuids += it.uuid }
        }
        if (resolvedUuids.distinct().size < 2) {
            com.kiyori.platform.util.AppLogger.w("MemoryRepo", "Merge requires at least two unique active memories. Found: ${resolvedUuids.distinct().size}")
            return@withContext null
        }
        mergeMemoriesByUuids(
            sourceUuids = resolvedUuids,
            newTitle = newTitle,
            newContent = newContent,
            newTags = newTags,
            folderPath = folderPath,
        )
    }

    /**
     * 根据UUID批量删除记忆及其所有关联。
     * @param uuids 要删除的记忆的UUID集合。
     * @return 如果操作成功，返回true。
     */
    suspend fun deleteMemoriesByUuids(
        uuids: Set<String>,
        aiOnly: Boolean = false,
        expectedRevisions: Map<String, Int> = emptyMap(),
    ): Boolean = withContext(Dispatchers.IO) {
        if (uuids.isEmpty()) return@withContext true
        val deleted = ArrayList<Memory>(uuids.size)
        synchronized(indexLock) {
            // Resolve inside the write transaction. A vanished or newly private target aborts the whole request.
            store.runInTx {
                uuids.forEach { uuid ->
                    val memory = memoryBox.query(Memory_.uuid.equal(uuid, QueryBuilder.StringOrder.CASE_SENSITIVE))
                        .build().use { it.findUnique() }
                    requireNotNull(memory) { "MEMORY_NOT_FOUND: refresh the selection before deleting." }
                    if (aiOnly) requireAiAccess(memory)
                    expectedRevisions[uuid]?.let {
                        check(it == MemoryCognitivePolicy.revision(memory)) { "REVISION_CONFLICT: refresh the selection." }
                    }
                    deleted += memory
                }
                val ids = deleted.mapTo(mutableSetOf()) { it.id }
                val links = collectLinkIdsForDeletion(ids, includeDangling = false)
                if (links.isNotEmpty()) linkBox.removeByIds(links)
                deleted.forEach { memory ->
                    val props = memory.properties.map { it.id }
                    if (props.isNotEmpty()) propertyBox.removeByIds(props)
                    if (memory.isDocumentNode) {
                        val chunkIds = chunkBox.query(DocumentChunk_.memoryId.equal(memory.id)).build().use { it.findIds() }
                        if (chunkIds.isNotEmpty()) chunkBox.remove(*chunkIds)
                    }
                }
                memoryBox.removeByIds(ids.toList())
            }
            rebuildAffectedMemoryVectorIndices(deleted.map { it.embedding?.vector?.size })
            deleted.filter { it.isDocumentNode }.forEach { deleteOwnedDocumentIndex(it.id, it.chunkIndexFilePath) }
        }
        governanceStore.purgeDeletedMemoryReferences(uuids, aiOnly)
        true
    }

    suspend fun getMemoryGraph(): MemoryGraph = withContext(Dispatchers.IO) {
        cleanupDanglingLinksIfNeeded()
        buildGraphFromMemories(memoryBox.all)
    }

    /**
     * Private helper to construct a graph from a specific list of memories. Ensures that edges are
     * only created if both source and target nodes are in the list.
     * @param memories 要构建图谱的记忆列表
     */
    private fun buildGraphFromMemories(memories: List<Memory>): MemoryGraph {
        val memoryUuids = memories.map { it.uuid }.toSet()

        val nodes =
                memories.map { memory ->
                    MemoryGraphNode(
                            id = memory.uuid,
                            title = memory.title,
                            type =
                                    if (memory.isDocumentNode) {
                                        MemoryGraphNodeType.DOCUMENT
                                    } else {
                                        when (memory.tags.firstOrNull()?.name) {
                                            "Person" -> MemoryGraphNodeType.PERSON
                                            "Concept" -> MemoryGraphNodeType.CONCEPT
                                            else -> MemoryGraphNodeType.OTHER
                                        }
                                    }
                    )
                }

        val edges = mutableListOf<MemoryGraphEdge>()
        memories.forEach { memory ->
            // 关键：重置关系缓存，确保获取最新的连接信息
            memory.links.reset()
            memory.links.forEach { link ->
                val sourceMemory = link.source.target
                val targetMemory = link.target.target
                val sourceId = sourceMemory?.uuid
                val targetId = targetMemory?.uuid
                
                // Only add edges if both source and target are in the filtered list
                if (sourceId != null &&
                    targetId != null &&
                    sourceId in memoryUuids &&
                    targetId in memoryUuids
                ) {
                    // 检测是否为跨文件夹连接
                    // 始终检测跨文件夹连接，无论是否选择了特定文件夹
                    val sourcePath = normalizeStoredFolderPath(sourceMemory.folderPath) ?: ROOT_FOLDER_TOKEN
                    val targetPath = normalizeStoredFolderPath(targetMemory.folderPath) ?: ROOT_FOLDER_TOKEN
                    val isCrossFolder = sourcePath != targetPath
                    
                    edges.add(
                        MemoryGraphEdge(
                            id = link.id,
                            sourceId = sourceId,
                            targetId = targetId,
                            label = link.type,
                            weight = link.weight,
                            metadata = if (link.description.isNotBlank()) mapOf("description" to link.description) else emptyMap(),
                            isCrossFolderLink = isCrossFolder
                        )
                    )
                }
            }
        }
        val distinctEdges = edges.distinct()
        com.kiyori.platform.util.AppLogger.d(
                "MemoryRepo",
                "Built graph with ${nodes.size} nodes and ${distinctEdges.size} edges."
        )
        return MemoryGraph(nodes = nodes, edges = distinctEdges)
    }

    /**
     * 删除文件夹：将所有属于 folderPath 的记忆移动到根目录，并原子校验根目录活动标题唯一性。
     */
    suspend fun deleteFolder(folderPath: String, aiOnly: Boolean = false) {
        withContext(Dispatchers.IO) {
            // 根不是目录：删除根会把「解除归属」伪装成一次成功的目录删除。
            val normalizedTarget = requireNotNull(normalizeStoredFolderPath(folderPath)) { "根目录不能删除" }
            // 删除目录结构，保留所有正文、文档块和关系；子目录必须一起解除归属，
            // 否则虚拟树会立即从子路径重新生成刚刚删除的父目录。
            val movedCount = store.callInTx(java.util.concurrent.Callable {
                val all = memoryBox.all
                val memories = all.filter {
                    val path = normalizeStoredFolderPath(it.folderPath)
                    path == normalizedTarget || path?.startsWith("$normalizedTarget/") == true
                }
                val placeholders = memories.filter(::isFolderPlaceholderMemory)
                val realEntries = memories.filterNot(::isFolderPlaceholderMemory)
                if (aiOnly) {
                    require(memories.isNotEmpty()) { "Folder not found." }
                    realEntries.forEach(::requireAiAccess)
                }
                val movingIds = realEntries.map { it.id }.toSet()
                val rootActiveKeys = all
                    .filter { !it.archived && !isFolderPlaceholderMemory(it) && it.id !in movingIds && normalizeStoredFolderPath(it.folderPath) == null }
                    .map { it.title to MemoryLibraryPolicy.kind(it) }
                    .toMutableSet()
                realEntries.forEach { memory ->
                    if (!memory.archived) {
                        val key = memory.title to MemoryLibraryPolicy.kind(memory)
                        require(rootActiveKeys.add(key)) {
                            "删除文件夹后「${memory.title}」将与根目录或其他子目录条目重名，请先重命名后再删除该文件夹。"
                        }
                    }
                }
                realEntries.forEach { memory ->
                    memory.folderPath = null
                    markMovedInTx(memory)
                }
                if (realEntries.isNotEmpty()) memoryBox.put(realEntries)
                if (placeholders.isNotEmpty()) memoryBox.removeByIds(placeholders.map { it.id })
                realEntries.size
            })
            com.kiyori.platform.util.AppLogger.d("MemoryRepo", "Deleted folder, moved $movedCount memories to root")
        }
    }

    /**
     * 导出所有记忆（不包括文档节点）为 JSON 字符串
     * @return JSON 格式的记忆库数据
     */
    suspend fun exportMemoriesToJson(): String = withContext(Dispatchers.IO) {
        // 获取所有非文档节点的记忆
        val memories = memoryBox.all
        
        // 转换为可序列化格式
        val serializableMemories = memories.map { memory ->
            // 获取标签名称
            memory.tags.reset()
            val tagNames = memory.tags.map { it.name }
            
            SerializableMemory(
                uuid = memory.uuid,
                title = memory.title,
                content = memory.content,
                contentType = memory.contentType,
                source = memory.source,
                credibility = memory.credibility,
                importance = memory.importance,
                folderPath = memory.folderPath,
                createdAt = memory.createdAt,
                updatedAt = memory.updatedAt,
                tagNames = tagNames,
                libraryKind = MemoryLibraryPolicy.kind(memory),
                category = MemoryLibraryPolicy.category(memory),
                archived = memory.archived,
                isDocumentNode = memory.isDocumentNode,
                documentPath = memory.documentPath,
                chunks = if (memory.isDocumentNode) loadChunksForDocument(memory).map { it.content } else emptyList(),
                properties = MemoryCognitivePolicy.readPropertyMap(memory)
            )
        }
        
        // 获取所有链接关系（只包含非文档节点之间的链接）
        val memoryUuids = memories.map { it.uuid }.toSet()
        val serializableLinks = mutableListOf<SerializableLink>()
        
        memories.forEach { memory ->
            memory.links.reset()
            memory.links.forEach { link ->
                val sourceUuid = link.source.target?.uuid
                val targetUuid = link.target.target?.uuid
                
                // 只导出两端都是非文档节点的链接
                if (sourceUuid != null && targetUuid != null && 
                    sourceUuid in memoryUuids && targetUuid in memoryUuids) {
                    serializableLinks.add(
                        SerializableLink(
                            sourceUuid = sourceUuid,
                            targetUuid = targetUuid,
                            type = link.type,
                            weight = link.weight,
                            description = link.description
                        )
                    )
                }
            }
        }
        
        // 创建导出数据
        val exportData = MemoryExportData(
            memories = serializableMemories,
            links = serializableLinks.distinct(), // 去重
            exportDate = Date(),
            version = "2.0"
        )
        
        // 序列化为 JSON
        val json = Json { 
            prettyPrint = true
            ignoreUnknownKeys = true
        }
        json.encodeToString(exportData)
    }
    
    /** 预演 JSON 备份包，提供条数、文档数、冲突 UUID 数供导入前确认。 */
    suspend fun previewImportJson(jsonString: String): MemoryImportPreview = withContext(Dispatchers.IO) {
        val json = Json { ignoreUnknownKeys = true }
        val exportData = json.decodeFromString<MemoryExportData>(jsonString)
        require(exportData.version in listOf("1.0", "2.0")) { "不支持的记忆备份版本" }
        require(exportData.memories.map { it.uuid }.distinct().size == exportData.memories.size) { "备份包含重复 UUID" }
        val existingUuids = memoryBox.all.map { it.uuid }.toHashSet()
        val existingCount = exportData.memories.count { it.uuid in existingUuids }
        MemoryImportPreview(
            version = exportData.version,
            totalMemories = exportData.memories.size,
            totalLinks = exportData.links.size,
            existingUuidCount = existingCount,
            newUuidCount = exportData.memories.size - existingCount,
            documentCount = exportData.memories.count { it.isDocumentNode },
        )
    }

    /**
     * 从 JSON 字符串导入记忆（两遍映射确保 CREATE_NEW 的替代谱系指向副本 UUID，UPDATE 完整同步受管属性）。
     */
    suspend fun importMemoriesFromJson(
        jsonString: String,
        strategy: ImportStrategy = ImportStrategy.SKIP
    ): MemoryImportResult = withContext(Dispatchers.IO) {
        val importContext = currentCoroutineContext()
        val json = Json {
            ignoreUnknownKeys = true
        }

        try {
            val exportData = json.decodeFromString<MemoryExportData>(jsonString)
            
            require(exportData.version in listOf("1.0", "2.0")) { "不支持的记忆备份版本" }
            require(exportData.memories.map { it.uuid }.distinct().size == exportData.memories.size) { "备份包含重复 UUID" }
            exportData.memories.forEach { item ->
                importContext.ensureActive()
                require(item.uuid.isNotBlank() && item.title.isNotBlank()) { "备份条目标识无效" }
                require(item.credibility.isFinite() && item.importance.isFinite()) { "备份评分无效" }
                require(item.content.length <= MemoryLibraryPolicy.MAX_DOCUMENT_CHARS && item.chunks.sumOf { it.length.toLong() } <= 3_000_000L) { "备份条目过大" }
            }
            val result = synchronized(indexLock) {
                // 缓存失效失败必须发生在事务前，否则调用者重试 CREATE_NEW 会重复导入。
                (currentProfileMemoryIndexFiles() + currentProfileDocumentIndexFiles()).forEach(::deleteIndexFileIfExists)
                store.callInTx(java.util.concurrent.Callable {
                var newCount = 0
                var updatedCount = 0
                var skippedCount = 0
                val uuidMap = mutableMapOf<String, Memory>() // 旧UUID -> 新Memory对象

                // 第一遍：预分配所有副本 UUID，使第二遍能准确重写 cog.supersedes / cog.superseded_by 谱系指针。
                val remappedUuidByOldUuid: Map<String, String> = if (strategy == ImportStrategy.CREATE_NEW) {
                    exportData.memories.associate { it.uuid to UUID.randomUUID().toString() }
                } else {
                    emptyMap()
                }

                fun remapLineageProperties(rawProperties: Map<String, String>): Map<String, String> {
                    if (remappedUuidByOldUuid.isEmpty() || rawProperties.isEmpty()) return rawProperties
                    return rawProperties.mapValues { (key, value) ->
                        when (key) {
                            MemoryCognitivePolicy.PROP_SUPERSEDES,
                            MemoryCognitivePolicy.PROP_SUPERSEDED_BY -> remappedUuidByOldUuid[value] ?: value
                            else -> value
                        }
                    }
                }
            
                // 第二遍：导入记忆与映射后的属性
                exportData.memories.forEach { serializableMemory ->
                    importContext.ensureActive()
                    val existingMemory = memoryBox.query(Memory_.uuid.equal(serializableMemory.uuid))
                        .build().use { it.findFirst() }
                
                    when {
                        existingMemory != null && strategy == ImportStrategy.SKIP -> {
                            skippedCount++
                            uuidMap[serializableMemory.uuid] = existingMemory
                        }
                    
                        existingMemory != null && strategy == ImportStrategy.UPDATE -> {
                            // 更新现有记忆，同时完整同步受管认知属性（缺失键显式清空）
                            existingMemory.apply {
                                title = ConversationAuditRedactor.redactText(serializableMemory.title).value
                                content = ConversationAuditRedactor.redactText(serializableMemory.content).value
                                contentType = serializableMemory.contentType
                                source = serializableMemory.source
                                credibility = serializableMemory.credibility
                                importance = serializableMemory.importance
                                folderPath = normalizeStoredFolderPath(serializableMemory.folderPath)
                                updatedAt = Date()
                                libraryKind = serializableMemory.libraryKind
                                category = serializableMemory.category
                                archived = serializableMemory.archived
                                isDocumentNode = serializableMemory.isDocumentNode
                                documentPath = serializableMemory.documentPath
                                embedding = null
                                embeddingModelKey = ""
                                embeddingContentHash = ""
                                chunkIndexFilePath = null
                            }
                            memoryBox.put(existingMemory)
                            val syncMap = buildMap<String, String?> {
                                MemoryCognitivePolicy.allManagedPropertyKeys.forEach { managedKey ->
                                    put(managedKey, serializableMemory.properties[managedKey])
                                }
                                serializableMemory.properties.forEach { (k, v) ->
                                    put(k, v)
                                }
                            }
                            applyPropertiesInTx(existingMemory, syncMap)
                            memoryBox.put(existingMemory)
                            replaceImportedChunks(existingMemory, serializableMemory.chunks)
                            updatedCount++
                            uuidMap[serializableMemory.uuid] = existingMemory

                            // 更新标签
                            updateMemoryTags(existingMemory, serializableMemory.tagNames)
                        }
                        
                        else -> {
                            // 创建新记忆
                            val assignedUuid = remappedUuidByOldUuid[serializableMemory.uuid] ?: serializableMemory.uuid
                            val mappedProperties = remapLineageProperties(serializableMemory.properties)
                            val newMemory = createMemoryFromSerializable(
                                serializable = serializableMemory.copy(properties = mappedProperties),
                                assignedUuid = assignedUuid,
                            )
                            newCount++
                            uuidMap[serializableMemory.uuid] = newMemory
                        }
                    }
                }
            
                // 导入链接关系
                var newLinksCount = 0
                exportData.links.forEach { serializableLink ->
                    importContext.ensureActive()
                    val sourceMemory = uuidMap[serializableLink.sourceUuid]
                    val targetMemory = uuidMap[serializableLink.targetUuid]
                
                    if (sourceMemory != null && targetMemory != null && sourceMemory.id != targetMemory.id) {
                        val existingLink = sourceMemory.links.find { link ->
                            link.target.target?.id == targetMemory.id &&
                            link.type == serializableLink.type
                        }
                    
                        if (existingLink == null) {
                            val newLink = MemoryLink(
                                type = serializableLink.type,
                                weight = serializableLink.weight,
                                description = serializableLink.description
                            )
                            newLink.source.target = sourceMemory
                            newLink.target.target = targetMemory
                            sourceMemory.links.add(newLink)
                            memoryBox.put(sourceMemory)
                            newLinksCount++
                        }
                    }
                }

                com.kiyori.platform.util.AppLogger.d("MemoryRepo", "Import completed: $newCount new, $updatedCount updated, $skippedCount skipped, $newLinksCount links")

                MemoryImportResult(
                    newMemories = newCount,
                    updatedMemories = updatedCount,
                    skippedMemories = skippedCount,
                    newLinks = newLinksCount
                )

                })
            }
            governanceStore.recordActivity(
                MemoryActivityEvent(
                    type = MemoryActivityType.IMPORTED,
                    targetTitle = "JSON 备份导入",
                    summary = "+${result.newMemories} / ~${result.updatedMemories} / 跳过 ${result.skippedMemories}",
                    origin = MemoryCognitivePolicy.ORIGIN_USER_MANUAL,
                    reversible = false,
                )
            )
            result
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            com.kiyori.platform.util.AppLogger.e("MemoryRepo", "Failed to import memories", e)
            throw e
        }
    }
    
    /**
     * 从可序列化的记忆数据创建 Memory 对象
     */
    private fun createMemoryFromSerializable(
        serializable: SerializableMemory,
        assignedUuid: String
    ): Memory {
        val memory = Memory(
            uuid = assignedUuid,
            title = ConversationAuditRedactor.redactText(serializable.title).value,
            content = ConversationAuditRedactor.redactText(serializable.content).value,
            contentType = serializable.contentType,
            source = serializable.source,
            credibility = serializable.credibility,
            importance = serializable.importance,
            folderPath = normalizeStoredFolderPath(serializable.folderPath),
            createdAt = serializable.createdAt,
            updatedAt = serializable.updatedAt,
            libraryKind = serializable.libraryKind,
            category = serializable.category,
            archived = serializable.archived,
            isDocumentNode = serializable.isDocumentNode,
            documentPath = serializable.documentPath
        )
        
        memoryBox.put(memory)
        if (serializable.properties.isNotEmpty()) {
            applyPropertiesInTx(memory, serializable.properties)
            memoryBox.put(memory)
        }
        
        // 添加标签
        updateMemoryTags(memory, serializable.tagNames)
        replaceImportedChunks(memory, serializable.chunks)
        
        return memory
    }

    /**
     * 审阅并批准一条待确认提案：
     * - CREATE：原子创建记忆并标记来源为 `user_confirmed`
     * - UPDATE / SUPERSEDE：复验目标修订与存在性；`keepHistory = true` 时走原子事实替代保留旧版本，否则原地修订更新
     * - MERGE：委托统一原子合并 `mergeMemoriesByUuids`
     */
    suspend fun approveProposal(
        proposalId: String,
        overrideTitle: String? = null,
        overrideContent: String? = null,
        overrideCategory: String? = null,
        overrideFolderPath: String? = null,
        keepHistory: Boolean = true,
    ): Memory = withContext(Dispatchers.IO) {
        val proposal = requireNotNull(governanceStore.findProposal(proposalId)) { "待确认建议不存在" }
        require(proposal.status == MemoryProposalStatus.PENDING) { "该建议已被处理，请刷新" }

        val finalTitle = (overrideTitle ?: proposal.proposedTitle).trim()
        val finalContent = (overrideContent ?: proposal.proposedContent).trim()
        val finalCategory = (overrideCategory ?: proposal.proposedCategory)
            .takeIf { it in MemoryLibraryPolicy.categories } ?: "other"
        val finalFolder = overrideFolderPath ?: proposal.proposedFolderPath
        require(finalTitle.isNotBlank() && finalContent.isNotBlank()) { "标题和正文不能为空" }

        val committed: Memory = when (proposal.action) {
            MemoryProposalAction.CREATE -> {
                requireNotNull(
                    createMemory(
                        title = finalTitle,
                        content = finalContent,
                        source = proposal.sourceRef.ifBlank { "user_confirmed" },
                        folderPath = finalFolder,
                        tags = proposal.proposedTags,
                        credibility = proposal.proposedCredibility,
                        importance = proposal.proposedImportance,
                        libraryKind = proposal.proposedLibraryKind,
                        category = finalCategory,
                        origin = MemoryCognitivePolicy.ORIGIN_USER_CONFIRMED,
                        evidenceRef = proposal.sourceRef,
                        recordActivity = false,
                    )
                ) { "创建记忆失败" }
            }

            MemoryProposalAction.UPDATE, MemoryProposalAction.SUPERSEDE -> {
                val targetUuid = requireNotNull(proposal.targetUuid) { "提案缺少目标记忆 UUID" }
                val target = requireNotNull(findMemoryByUuid(targetUuid)) { "原记忆已被删除，无法应用修改" }
                val currentRev = MemoryCognitivePolicy.read(target).revision
                if (proposal.targetRevision != null) {
                    check(currentRev == proposal.targetRevision) {
                        "原记忆内容已发生变更（当前修订 #$currentRev），请重新对比后再确认。"
                    }
                }
                if (keepHistory || proposal.action == MemoryProposalAction.SUPERSEDE) {
                    requireNotNull(
                        createMemory(
                            title = finalTitle,
                            content = finalContent,
                            source = proposal.sourceRef.ifBlank { target.source },
                            folderPath = finalFolder.ifBlank { target.folderPath.orEmpty() },
                            tags = (proposal.proposedTags + target.tags.map { it.name }).distinct(),
                            credibility = maxOf(proposal.proposedCredibility, target.credibility),
                            importance = maxOf(proposal.proposedImportance, target.importance),
                            libraryKind = MemoryLibraryPolicy.kind(target),
                            category = finalCategory,
                            pinned = MemoryCognitivePolicy.isPinned(target),
                            supersedesUuid = target.uuid,
                            archiveSuperseded = true,
                            origin = MemoryCognitivePolicy.ORIGIN_USER_CONFIRMED,
                            evidenceRef = proposal.sourceRef,
                            recordActivity = false,
                        )
                    ) { "应用事实替代失败" }
                } else {
                    requireNotNull(
                        updateMemory(
                            memory = target,
                            newTitle = finalTitle,
                            newContent = finalContent,
                            newFolderPath = finalFolder.ifBlank { target.folderPath },
                            newCategory = finalCategory,
                            newTags = proposal.proposedTags.takeIf { it.isNotEmpty() },
                            expectedRevision = proposal.targetRevision,
                            recordActivity = false,
                        )
                    ) { "更新记忆失败" }
                }
            }

            MemoryProposalAction.MERGE -> {
                requireNotNull(
                    mergeMemoriesByUuids(
                        sourceUuids = proposal.mergeSourceUuids,
                        newTitle = finalTitle,
                        newContent = finalContent,
                        newTags = proposal.proposedTags,
                        folderPath = finalFolder,
                    )
                ) { "合并记忆失败" }
            }
        }

        governanceStore.markProposalResolved(
            proposalId = proposalId,
            status = MemoryProposalStatus.APPROVED,
            committedMemoryUuid = committed.uuid,
        )
        governanceStore.recordActivity(
            MemoryActivityEvent(
                type = MemoryActivityType.PROPOSAL_APPROVED,
                targetUuid = committed.uuid,
                targetTitle = committed.title,
                previousUuid = proposal.targetUuid,
                summary = committed.content.take(120),
                origin = MemoryCognitivePolicy.ORIGIN_USER_CONFIRMED,
                sourceRef = proposal.sourceRef,
                targetRevision = MemoryCognitivePolicy.read(committed).revision,
                proposalId = proposalId,
                reversible = proposal.action == MemoryProposalAction.CREATE,
            )
        )
        committed
    }

    /** 忽略待确认提案并记录证据指纹，防止相同证据反复弹出相同建议。 */
    suspend fun rejectProposal(proposalId: String): Boolean = withContext(Dispatchers.IO) {
        val resolved = governanceStore.markProposalResolved(
            proposalId = proposalId,
            status = MemoryProposalStatus.REJECTED,
            recordRejectedFingerprint = true,
        ) ?: return@withContext false
        governanceStore.recordActivity(
            MemoryActivityEvent(
                type = MemoryActivityType.PROPOSAL_REJECTED,
                targetUuid = resolved.targetUuid,
                targetTitle = resolved.proposedTitle,
                origin = MemoryCognitivePolicy.ORIGIN_USER_MANUAL,
                sourceRef = resolved.sourceRef,
                proposalId = proposalId,
                reversible = false,
            )
        )
        true
    }

    /** 撤销最近一条可逆活动（归档新建条目 / 反转归档 / 反转 AI 使用许可），先校验当前修订防止误撤销。 */
    suspend fun undoActivity(eventId: String): String = withContext(Dispatchers.IO) {
        val event = requireNotNull(governanceStore.activities.value.firstOrNull { it.eventId == eventId }) { "活动记录不存在" }
        require(event.reversible && !event.undone) { "该操作不可撤销或已撤销" }
        val targetUuid = requireNotNull(event.targetUuid) { "缺少目标记忆标识" }
        val current = requireNotNull(findMemoryByUuid(targetUuid)) { "目标记忆已被删除，无法撤销" }
        val currentRev = MemoryCognitivePolicy.read(current).revision
        if (event.targetRevision != null) {
            check(currentRev == event.targetRevision) {
                "条目在此次操作后已有新修改（当前修订 #$currentRev），请打开条目手动检查。"
            }
        }
        val description = when (event.type) {
            MemoryActivityType.CREATED, MemoryActivityType.PROPOSAL_APPROVED -> {
                setArchived(current.id, true)
                "已归档并停用「${current.title}」"
            }
            MemoryActivityType.ARCHIVED -> {
                setArchived(current.id, false)
                "已恢复「${current.title}」"
            }
            MemoryActivityType.RESTORED -> {
                setArchived(current.id, true)
                "已重新归档「${current.title}」"
            }
            MemoryActivityType.AI_DISABLED -> {
                setAiEnabled(current.id, true)
                "已重新允许 AI 使用「${current.title}」"
            }
            MemoryActivityType.AI_ENABLED -> {
                setAiEnabled(current.id, false)
                "已重新停用 AI 使用「${current.title}」"
            }
            else -> throw IllegalStateException("该操作类型不支持自动撤销")
        }
        governanceStore.markActivityUndone(eventId)
        governanceStore.recordActivity(
            MemoryActivityEvent(
                type = MemoryActivityType.UNDONE,
                targetUuid = current.uuid,
                targetTitle = current.title,
                summary = description,
                origin = MemoryCognitivePolicy.ORIGIN_USER_MANUAL,
                reversible = false,
            )
        )
        description
    }
    
    /**
     * 更新记忆的标签
     * @param memory 要更新的记忆
     * @param tagNames 标签名称列表
     */
    private fun replaceImportedChunks(memory: Memory, parts: List<String>) {
        store.runInTx {
            val oldIds = loadChunksForDocument(memory).map { it.id }
            chunkBox.removeByIds(oldIds)
            val chunks = if (memory.isDocumentNode) parts.mapIndexed { index, text ->
                DocumentChunk(content = ConversationAuditRedactor.redactText(text).value, chunkIndex = index).also { it.memory.target = memory }
            } else emptyList()
            chunkBox.put(chunks)
        }
    }

    private fun updateMemoryTags(memory: Memory, tagNames: List<String>) {
        memory.tags.clear()
        
        tagNames.forEach { tagName ->
            val tag = tagBox.query(MemoryTag_.name.equal(tagName)).build().use { it.findFirst() }
                ?: MemoryTag(name = tagName).also { tagBox.put(it) }
            memory.tags.add(tag)
        }
        
        memoryBox.put(memory)
    }

}
