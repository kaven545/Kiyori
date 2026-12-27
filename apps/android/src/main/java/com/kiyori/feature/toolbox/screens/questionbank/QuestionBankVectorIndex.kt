package com.kiyori.feature.toolbox.screens.questionbank

import com.kiyori.platform.network.KiyoriNetworkErrorCode
import com.kiyori.platform.network.KiyoriNetworkException
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.RequiredNetworkRoute
import com.kiyori.platform.network.installedNetworkRoute
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.PriorityQueue
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * 流式低内存语义向量索引引擎（兼容 OpenAI-compatible `/embeddings` 接口，默认推荐 `Qwen/Qwen3-Embedding-0.6B`）。
 *
 * 内存与稳定性设计：
 * - 绝不把完整 `embeddings.bin` 读入 JVM 堆（旧版 `readBytes()` + `FloatArray` 对 7.5 万题 × 1024 维需 ~600MB 堆直接 OOM）；
 * - 构建阶段采用「分窗按需拉取题干 + 并发网络请求 + 磁盘追加落盘（append-only）」流水线，
 *   峰值堆占用稳定在 ~15 MB 内，与题库规模无关；检查点仅更新 8 字节文件头并原子替换 `manifest.json`（~5 ms，不重写数百 MB 矩阵）；
 * - 语义检索采用 1 MB 块级 `FileChannel` 流式扫描 + 4 路展开点积 + 固定容量 Min-Heap Top-K，
 *   仅在内存中缓存轻量的 ID 元数据与 64 条查询向量 LRU，完全兼容既有 `embeddings.bin` / `manifest.json` 格式。
 */
class QuestionBankVectorIndex internal constructor(private val rootDir: File, route: RequiredNetworkRoute) {
    constructor(rootDir: File) : this(rootDir, installedNetworkRoute)

    private val vectorDir: File get() = File(rootDir, "vectors")
    private val pointerFile: File get() = File(vectorDir, "active_generation.json")
    private val legacyMatrixFile: File get() = File(vectorDir, "embeddings.bin")
    private val legacyManifestFile: File get() = File(vectorDir, "manifest.json")

    private fun matrixFileFor(generation: String): File =
        if (generation == LEGACY_GENERATION) legacyMatrixFile else File(vectorDir, "embeddings_$generation.bin")

    private fun manifestFileFor(generation: String): File =
        if (generation == LEGACY_GENERATION) legacyManifestFile else File(vectorDir, "manifest_$generation.json")

    private val httpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 12
        }
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
        route.apply(KiyoriNetworkModule.AI_SERVICES, builder).build()
    }

    // 读写锁：允许并发语义检索流式读取激活代际矩阵，同时在构建压缩/切换代际/删除时独占互斥，
    // 防止检索过程中文件被截断、覆盖头部或删除。
    private val ioLock = ReentrantReadWriteLock()

    // 仅缓存轻量清单元数据（10 万题 ID 约 4 MB），绝不常驻数百 MB 的浮点矩阵
    @Volatile
    private var cachedManifest: LoadedManifest? = null

    private data class LoadedManifest(
        val generation: String,
        val ids: List<String>,
        val dims: Int,
        val model: String,
        val endpoint: String,
        val spaceFingerprint: String,
        val schemaVersion: Int,
        val matrixFile: File,
        val manifestFile: File,
        val fileLength: Long,
        val lastModified: Long,
    ) {
        fun matchesSpace(endpoint: String, model: String): Boolean {
            return schemaVersion == INDEX_SCHEMA_VERSION &&
                spaceFingerprint == computeSpaceFingerprint(endpoint, model)
        }
    }

    // 轻量 LRU 查询向量缓存：重复搜题或调整筛选条件时 0ms 复用查询向量
    private val queryCacheLock = Any()
    private val queryVectorCache = object : LinkedHashMap<String, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean = size > 64
    }

    fun loadStatus(totalQuestions: Int): VectorIndexStatus {
        return ioLock.read {
            runCatching {
                val meta = readValidatedManifestLocked()
                if (meta == null) {
                    VectorIndexStatus(ready = false, totalQuestions = totalQuestions)
                } else {
                    VectorIndexStatus(
                        ready = true,
                        indexedCount = meta.ids.size,
                        totalQuestions = totalQuestions,
                        model = meta.model,
                        dimensions = meta.dims,
                    )
                }
            }.getOrElse {
                VectorIndexStatus(ready = false, totalQuestions = totalQuestions, lastError = it.message)
            }
        }
    }

    fun storageSizeBytes(): Long = ioLock.read {
        val active = readValidatedManifestLocked()
        if (active != null) {
            var total = 0L
            if (active.matrixFile.isFile) total += active.matrixFile.length()
            if (active.manifestFile.isFile) total += active.manifestFile.length()
            total
        } else {
            var total = 0L
            if (legacyMatrixFile.isFile) total += legacyMatrixFile.length()
            if (legacyManifestFile.isFile) total += legacyManifestFile.length()
            total
        }
    }

    fun deleteIndex() {
        ioLock.write {
            cachedManifest = null
            runCatching { pointerFile.delete() }
            vectorDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.startsWith("embeddings") || file.name.startsWith("manifest") || file.name.startsWith("active_generation"))) {
                    runCatching { file.delete() }
                }
            }
        }
        clearQueryCache()
    }

    fun clearQueryCache() {
        synchronized(queryCacheLock) {
            queryVectorCache.clear()
        }
    }

    /** 测试嵌入服务连通性，返回 (向量维度, 往返延迟 ms)。 */
    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String,
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val endpoint = deriveEmbeddingsUrl(baseUrl)
        require(endpoint.isNotBlank()) { "请先填写有效的嵌入模型基础网址" }
        require(model.isNotBlank()) { "请填写嵌入模型名称" }
        val start = System.currentTimeMillis()
        val vectors = requestEmbeddingsAdaptive(endpoint, apiKey, model, listOf("题库语义搜索连通性测试"))
        val dims = vectors.firstOrNull()?.size ?: 0
        require(dims > 0) { "服务返回了空向量" }
        dims to (System.currentTimeMillis() - start).coerceAtLeast(1L)
    }

    suspend fun buildIndex(
        db: QuestionBankDatabase,
        baseUrl: String,
        apiKey: String,
        model: String,
        batchSize: Int = DEFAULT_BATCH_SIZE,
        concurrency: Int = DEFAULT_CONCURRENCY,
        onProgress: (done: Int, total: Int, message: String) -> Unit,
    ): VectorIndexStatus = withContext(Dispatchers.IO) {
        val endpoint = deriveEmbeddingsUrl(baseUrl)
        require(endpoint.isNotBlank()) { "请先填写有效的嵌入模型基础网址" }
        require(model.isNotBlank()) { "请填写嵌入模型名称" }

        val allIds = db.loadAllEmbeddingQuestionIds()
        require(allIds.isNotEmpty()) { "题库为空，请先导入或构建题目" }
        val allIdSet = HashSet<String>(allIds.size * 2).apply { addAll(allIds) }

        val effectiveBatchSize = batchSize.coerceIn(8, 256)
        val effectiveConcurrency = concurrency.coerceIn(1, 8)
        val total = allIds.size

        // 1. 准备增量追加基线：校验完整嵌入空间指纹（归一化 endpoint + model + schemaVersion），
        //    严禁在更换部署端点或模型后复用旧向量；若需压缩或全新构建，在独立新代际文件中完成并原子切换指针。
        val baselineIds = ArrayList<String>(total)
        var initialDims = 0
        var activeGeneration = newGenerationId()
        ioLock.write {
            vectorDir.mkdirs()
            val prev = readValidatedManifestLocked()
            if (prev != null && prev.matchesSpace(endpoint, model) && prev.dims > 0) {
                val hasObsolete = prev.ids.any { it !in allIdSet }
                if (!hasObsolete) {
                    // 全部历史向量空间一致且有效：直接在该代际文件尾部续写，并确保指针已激活
                    activeGeneration = prev.generation
                    val expectedBytes = 8L + prev.ids.size.toLong() * prev.dims.toLong() * 4L
                    RandomAccessFile(prev.matrixFile, "rw").use { raf ->
                        if (raf.length() != expectedBytes) {
                            raf.setLength(expectedBytes)
                        }
                        writeMatrixHeader(raf, prev.ids.size, prev.dims)
                        raf.fd.sync()
                    }
                    baselineIds.addAll(prev.ids)
                    initialDims = prev.dims
                } else {
                    // 流式压缩至新代际文件后原子切换 active_generation.json，旧代际在切换前始终完好
                    val compacted = compactMatrixStreamingLocked(prev, allIdSet, model, endpoint)
                    activeGeneration = compacted.first
                    baselineIds.addAll(compacted.second)
                    initialDims = if (compacted.second.isNotEmpty()) prev.dims else 0
                }
            } else {
                // 模型或端点变更：在新代际中全新构建，未完成前保留原索引不先删除旧文件
                activeGeneration = newGenerationId()
            }
        }
        val targetMatrixFile = matrixFileFor(activeGeneration)

        val existingIdSet = HashSet<String>(baselineIds.size * 2 + 16).apply { addAll(baselineIds) }
        val pendingIds = allIds.filter { it !in existingIdSet }
        val reusedCount = baselineIds.size

        if (pendingIds.isEmpty() && initialDims > 0) {
            onProgress(total, total, "全部 $total 条向量索引均已就绪，无需重复构建")
            return@withContext loadStatus(total)
        }

        val doneCounter = AtomicInteger(reusedCount)
        val newSinceCheckpoint = AtomicInteger(0)
        val lastCheckpointAt = AtomicLong(System.currentTimeMillis())
        val buildStartedAt = System.currentTimeMillis()
        val detectedDims = AtomicInteger(initialDims)
        val writtenIds = ArrayList<String>(baselineIds)

        onProgress(reusedCount, total, "已复用 $reusedCount 条已有向量，准备以 ${effectiveConcurrency}x 并发流式构建 ${pendingIds.size} 条…")

        // 打开追加通道；首次写新文件时先写 8 字节占位头，已复用时直接定位到有效矩阵末尾
        var raf: RandomAccessFile? = null
        var reusableRowBuf: ByteBuffer? = null
        val writeLock = Any()

        fun ensureOpenForAppend(dims: Int): RandomAccessFile {
            raf?.let { return it }
            vectorDir.mkdirs()
            val file = RandomAccessFile(targetMatrixFile, "rw")
            if (writtenIds.isEmpty()) {
                file.setLength(8L)
                writeMatrixHeader(file, 0, dims)
                file.seek(8L)
            } else {
                val expectedEnd = 8L + writtenIds.size.toLong() * dims.toLong() * 4L
                file.setLength(expectedEnd)
                file.seek(expectedEnd)
            }
            raf = file
            return file
        }

        fun flushCheckpointLocked(forceSync: Boolean) {
            val dims = detectedDims.get()
            if (dims <= 0 || writtenIds.isEmpty()) return
            val file = raf ?: return
            val countNow = writtenIds.size
            val endPos = 8L + countNow.toLong() * dims.toLong() * 4L
            writeMatrixHeader(file, countNow, dims)
            if (forceSync) file.fd.sync()
            file.seek(endPos)
            publishGenerationAtomicLocked(activeGeneration, writtenIds, dims, model, endpoint)
        }

        // 按有限窗口（每次最多 512 题）分批从数据库加载题干并并发请求，避免一次性把数万题文本加载到堆内存
        val windowSize = (effectiveBatchSize * effectiveConcurrency * 2).coerceIn(effectiveBatchSize, 512)
        val semaphore = Semaphore(effectiveConcurrency)

        try {
            if (initialDims > 0) {
                synchronized(writeLock) { ensureOpenForAppend(initialDims) }
            }
            for (windowIds in pendingIds.chunked(windowSize)) {
                ensureActive()
                val textMap = db.loadEmbeddingInputsForIds(windowIds)
                val windowItems = windowIds.mapNotNull { id ->
                    textMap[id]?.let { id to sanitizeEmbeddingText(it) }
                }
                val chunks = windowItems.chunked(effectiveBatchSize)
                coroutineScope {
                    chunks.map { chunk ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                ensureActive()
                                val vectors = requestEmbeddingsAdaptive(endpoint, apiKey, model, chunk.map { it.second })
                                require(vectors.size == chunk.size) { "上游返回向量数量与请求不一致" }
                                val normalizedBatch = ArrayList<FloatArray>(chunk.size)
                                var batchDims = 0
                                for (rawVec in vectors) {
                                    val unit = normalizeUnit(rawVec)
                                    // 兼容 Android 8–12（minSdk=26）：不能使用 API 33+ 的 AtomicInteger.compareAndExchange。
                                    val expectedDims = if (detectedDims.compareAndSet(0, unit.size)) unit.size else detectedDims.get()
                                    require(unit.size == expectedDims) { "向量维度不一致：期望 $expectedDims，实际 ${unit.size}" }
                                    batchDims = expectedDims
                                    normalizedBatch += unit
                                }
                                // 立即流式追加到磁盘并释放本批 FloatArray，堆占用恒定 O(1)
                                ioLock.write {
                                    synchronized(writeLock) {
                                        val file = ensureOpenForAppend(batchDims)
                                        val rowByteSize = batchDims * 4
                                        val rowBuf = reusableRowBuf?.takeIf { it.capacity() == rowByteSize }
                                            ?: ByteBuffer.allocate(rowByteSize).order(ByteOrder.BIG_ENDIAN).also { reusableRowBuf = it }
                                        for (idx in chunk.indices) {
                                            rowBuf.clear()
                                            rowBuf.asFloatBuffer().put(normalizedBatch[idx])
                                            file.write(rowBuf.array())
                                            writtenIds.add(chunk[idx].first)
                                        }
                                        val newlyAdded = newSinceCheckpoint.addAndGet(chunk.size)
                                        val now = System.currentTimeMillis()
                                        if (newlyAdded >= CHECKPOINT_MIN_ITEMS || now - lastCheckpointAt.get() >= CHECKPOINT_INTERVAL_MS) {
                                            flushCheckpointLocked(forceSync = true)
                                            newSinceCheckpoint.set(0)
                                            lastCheckpointAt.set(System.currentTimeMillis())
                                        }
                                    }
                                }

                                val doneNow = doneCounter.addAndGet(chunk.size)
                                val now = System.currentTimeMillis()
                                val elapsedSec = ((now - buildStartedAt).coerceAtLeast(200L)) / 1000.0
                                val computedNow = (doneNow - reusedCount).coerceAtLeast(1)
                                val rate = computedNow / elapsedSec
                                val remaining = (total - doneNow).coerceAtLeast(0)
                                val etaText = if (rate > 0.5 && remaining > 0) {
                                    " · 约剩 ${formatEtaSeconds((remaining / rate).toLong())}"
                                } else ""
                                onProgress(
                                    doneNow,
                                    total,
                                    "正在并发构建 $doneNow / $total（${rate.toInt().coerceAtLeast(1)} 题/秒$etaText）",
                                )
                            }
                        }
                    }.awaitAll()
                }
            }
        } catch (ce: CancellationException) {
            // 暂停或取消时毫秒级提交已追加到磁盘的全部向量，下次断点续建零浪费
            ioLock.write {
                synchronized(writeLock) {
                    runCatching { flushCheckpointLocked(forceSync = true) }
                    runCatching { raf?.close() }
                    raf = null
                }
            }
            throw ce
        } catch (t: Throwable) {
            // 网络中断或其他异常同样保留已落盘进度，避免白白消耗已支付的嵌入费用
            ioLock.write {
                synchronized(writeLock) {
                    runCatching { flushCheckpointLocked(forceSync = true) }
                    runCatching { raf?.close() }
                    raf = null
                }
            }
            throw t
        }

        val finalDims = detectedDims.get()
        require(finalDims > 0) { "无法确定向量维度" }
        ioLock.write {
            synchronized(writeLock) {
                flushCheckpointLocked(forceSync = true)
                runCatching { raf?.close() }
                raf = null
            }
        }
        clearQueryCache()
        loadStatus(total)
    }

    suspend fun searchSemantic(
        query: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        limit: Int = 20,
        minScore: Double = 0.05,
    ): List<Pair<String, Double>> = withContext(Dispatchers.IO) {
        val initialMeta = ioLock.read { readValidatedManifestLocked() } ?: return@withContext emptyList()
        val initialDims = initialMeta.dims
        if (initialMeta.ids.isEmpty() || initialDims <= 0) return@withContext emptyList()

        val endpoint = deriveEmbeddingsUrl(baseUrl)
        require(endpoint.isNotBlank()) { "请先填写有效的嵌入模型基础网址" }
        val resolvedModel = model.trim().ifBlank { initialMeta.model }
        require(initialMeta.matchesSpace(endpoint, resolvedModel)) {
            "当前嵌入配置（模型：$resolvedModel）与已建向量索引空间（模型：${initialMeta.model}）不匹配，请重新构建向量索引"
        }

        val normalizedQuery = query.trim()
        val spaceKey = computeSpaceFingerprint(endpoint, resolvedModel)
        val cacheKey = "$spaceKey\u0000$normalizedQuery"
        val queryVec = synchronized(queryCacheLock) { queryVectorCache[cacheKey] } ?: run {
            val fetched = normalizeUnit(
                requestEmbeddingsAdaptive(endpoint, apiKey, resolvedModel, listOf(sanitizeEmbeddingText(normalizedQuery))).first(),
            )
            synchronized(queryCacheLock) { queryVectorCache[cacheKey] = fetched }
            fetched
        }

        val searchContext = currentCoroutineContext()
        searchContext.ensureActive()

        // 网络请求完成后在读锁内原子核对最新清单代际与空间指纹，再流式扫描对应代际矩阵
        ioLock.read {
            searchContext.ensureActive()
            val meta = readValidatedManifestLocked() ?: return@read emptyList()
            val ids = meta.ids
            val dims = meta.dims
            if (ids.isEmpty() || dims <= 0) return@read emptyList()
            require(meta.matchesSpace(endpoint, resolvedModel)) {
                "检索期间向量索引空间已变更，请重新发起语义检索或重建索引"
            }
            require(queryVec.size == dims) { "查询向量维度(${queryVec.size})与索引维度($dims)不匹配" }

            val topK = limit.coerceIn(1, 200)
            val heap = PriorityQueue<ScoredRow>(topK + 1, compareBy<ScoredRow> { it.score })
            val unrolledLimit = dims - (dims and 3)
            var threshold = minScore.toFloat()

            // 固定 1 MB 流式块缓冲扫描磁盘矩阵（依赖 OS 页缓存实现内存带宽级检索，JVM 堆占用恒定 ~2 MB）
            val rowBytes = dims * 4
            val rowsPerChunk = (STREAM_BUFFER_BYTES / rowBytes).coerceIn(1, 1024)
            val chunkByteBuf = ByteBuffer.allocate(rowsPerChunk * rowBytes).order(ByteOrder.BIG_ENDIAN)
            val chunkFloats = FloatArray(rowsPerChunk * dims)

            FileInputStream(meta.matrixFile).use { fis ->
                val channel = fis.channel
                // 校验并跳过 8 字节头部
                val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
                if (readFully(channel, header) < 8) return@read emptyList()
                header.flip()
                val fileCount = header.int
                val fileDims = header.int
                if (fileDims != dims || fileCount < ids.size) return@read emptyList()

                var rowIndex = 0
                val totalRows = ids.size
                while (rowIndex < totalRows) {
                    // 每读取一块磁盘矩阵前协作检查取消，确保切词/离页时立即退出并释放读锁。
                    searchContext.ensureActive()
                    val rowsToRead = minOf(rowsPerChunk, totalRows - rowIndex)
                    val bytesToRead = rowsToRead * rowBytes
                    chunkByteBuf.clear()
                    chunkByteBuf.limit(bytesToRead)
                    val read = readFully(channel, chunkByteBuf)
                    if (read < bytesToRead) break
                    chunkByteBuf.flip()
                    chunkByteBuf.asFloatBuffer().get(chunkFloats, 0, rowsToRead * dims)

                    for (localRow in 0 until rowsToRead) {
                        if ((localRow and 63) == 0) searchContext.ensureActive()
                        val base = localRow * dims
                        var s0 = 0f
                        var s1 = 0f
                        var s2 = 0f
                        var s3 = 0f
                        var d = 0
                        while (d < unrolledLimit) {
                            s0 += chunkFloats[base + d] * queryVec[d]
                            s1 += chunkFloats[base + d + 1] * queryVec[d + 1]
                            s2 += chunkFloats[base + d + 2] * queryVec[d + 2]
                            s3 += chunkFloats[base + d + 3] * queryVec[d + 3]
                            d += 4
                        }
                        var dot = (s0 + s1) + (s2 + s3)
                        while (d < dims) {
                            dot += chunkFloats[base + d] * queryVec[d]
                            d++
                        }
                        if (dot >= threshold) {
                            val globalRow = rowIndex + localRow
                            if (heap.size < topK) {
                                heap.offer(ScoredRow(globalRow, dot))
                                if (heap.size == topK) {
                                    threshold = maxOf(threshold, heap.peek()!!.score)
                                }
                            } else if (dot > heap.peek()!!.score) {
                                heap.poll()
                                heap.offer(ScoredRow(globalRow, dot))
                                threshold = heap.peek()!!.score
                            }
                        }
                    }
                    rowIndex += rowsToRead
                }
            }

            val ordered = ArrayList<ScoredRow>(heap.size)
            while (heap.isNotEmpty()) ordered.add(heap.poll()!!)
            ordered.sortByDescending { it.score }
            ordered.map { ids[it.index] to it.score.toDouble() }
        }
    }

    private data class ScoredRow(val index: Int, val score: Float)

    fun fuseRrf(
        keywordIds: List<String>,
        semanticIds: List<String>,
        limit: Int,
        k: Double = 60.0,
        keywordWeight: Double = 1.05,
        semanticWeight: Double = 1.0,
    ): List<Pair<String, Double>> {
        val scores = LinkedHashMap<String, Double>()
        keywordIds.forEachIndexed { idx, id ->
            scores[id] = (scores[id] ?: 0.0) + keywordWeight / (k + idx + 1)
        }
        semanticIds.forEachIndexed { idx, id ->
            scores[id] = (scores[id] ?: 0.0) + semanticWeight / (k + idx + 1)
        }
        val maxPossible = (keywordWeight + semanticWeight) / (k + 1.0)
        return scores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key to (it.value / maxPossible).coerceIn(0.0, 1.0) }
    }

    /** 读取当前激活代际并校验清单与矩阵文件头（仅读 8 字节矩阵头 + 轻量清单，绝不读矩阵正文）。 */
    private fun readValidatedManifestLocked(): LoadedManifest? {
        val activeGen = resolveActiveGenerationLocked() ?: return null
        val curManifestFile = manifestFileFor(activeGen)
        val curMatrixFile = matrixFileFor(activeGen)
        if (!curManifestFile.isFile || !curMatrixFile.isFile) return null
        val curLen = curManifestFile.length()
        val curMod = curManifestFile.lastModified()
        cachedManifest?.let { cached ->
            val expectedBytes = 8L + cached.ids.size.toLong() * cached.dims.toLong() * 4L
            if (cached.generation == activeGen &&
                cached.fileLength == curLen &&
                cached.lastModified == curMod &&
                curMatrixFile.length() >= expectedBytes
            ) {
                return cached
            }
        }
        val manifest = JSONObject(curManifestFile.readText(Charsets.UTF_8))
        val idArr = manifest.optJSONArray("question_ids") ?: return null
        val count = manifest.optInt("count", idArr.length())
        val dims = manifest.optInt("dimensions", 0)
        if (count <= 0 || dims <= 0 || idArr.length() != count) return null
        val expectedBytes = 8L + count.toLong() * dims.toLong() * 4L
        if (curMatrixFile.length() < expectedBytes) return null

        // 校验二进制文件头（允许历史异常中断残留尾字节，但不允许维度不符或文件头不足）
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        FileInputStream(curMatrixFile).use { fis ->
            if (readFully(fis.channel, header) < 8) return null
        }
        header.flip()
        val fileCount = header.int
        val fileDims = header.int
        if (fileDims != dims || fileCount < count) return null

        val ids = ArrayList<String>(count)
        for (i in 0 until count) ids.add(idArr.getString(i))
        val model = manifest.optString("model")
        val endpoint = manifest.optString("endpoint")
        val schemaVersion = manifest.optInt("schema_version", INDEX_SCHEMA_VERSION)
        val storedFingerprint = manifest.optString("space_fingerprint").ifBlank {
            if (endpoint.isNotBlank() && model.isNotBlank()) computeSpaceFingerprint(endpoint, model) else ""
        }
        val loaded = LoadedManifest(
            generation = activeGen,
            ids = ids,
            dims = dims,
            model = model,
            endpoint = endpoint,
            spaceFingerprint = storedFingerprint,
            schemaVersion = schemaVersion,
            matrixFile = curMatrixFile,
            manifestFile = curManifestFile,
            fileLength = curLen,
            lastModified = curMod,
        )
        cachedManifest = loaded
        return loaded
    }

    private fun resolveActiveGenerationLocked(): String? {
        if (pointerFile.isFile) {
            val gen = runCatching {
                JSONObject(pointerFile.readText(Charsets.UTF_8)).optString("generation").trim()
            }.getOrNull()
            if (!gen.isNullOrEmpty() && manifestFileFor(gen).isFile && matrixFileFor(gen).isFile) {
                return gen
            }
        }
        if (legacyManifestFile.isFile && legacyMatrixFile.isFile) {
            return LEGACY_GENERATION
        }
        return null
    }

    /** 流式压缩旧矩阵到全新不可变代际文件，校验并 fsync 后原子切换指针，切换完成前绝不删除旧代际。 */
    private fun compactMatrixStreamingLocked(
        prev: LoadedManifest,
        validIdSet: Set<String>,
        model: String,
        endpoint: String,
    ): Pair<String, List<String>> {
        val dims = prev.dims
        val rowBytes = dims * 4
        val keptIds = ArrayList<String>(prev.ids.size)
        val newGen = newGenerationId()
        val newMatrix = matrixFileFor(newGen)
        val rowBuf = ByteBuffer.allocate(rowBytes).order(ByteOrder.BIG_ENDIAN)

        FileInputStream(prev.matrixFile).use { fis ->
            val inChannel = fis.channel
            inChannel.position(8L)
            FileOutputStream(newMatrix).use { fos ->
                val placeholderHeader = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(dims)
                fos.write(placeholderHeader.array())
                for (qId in prev.ids) {
                    rowBuf.clear()
                    val read = readFully(inChannel, rowBuf)
                    if (read < rowBytes) break
                    if (qId in validIdSet) {
                        fos.write(rowBuf.array())
                        keptIds.add(qId)
                    }
                }
                fos.fd.sync()
            }
        }

        if (keptIds.isEmpty()) {
            runCatching { newMatrix.delete() }
            runCatching { pointerFile.delete() }
            pruneInactiveGenerationsLocked(keepGeneration = null)
            cachedManifest = null
            return newGen to emptyList()
        }

        RandomAccessFile(newMatrix, "rw").use { raf ->
            writeMatrixHeader(raf, keptIds.size, dims)
            raf.fd.sync()
        }
        publishGenerationAtomicLocked(newGen, keptIds, dims, model, endpoint)
        return newGen to keptIds
    }

    private fun writeMatrixHeader(raf: RandomAccessFile, count: Int, dims: Int) {
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            .putInt(count)
            .putInt(dims)
        raf.seek(0L)
        raf.write(header.array())
    }

    /**
     * 先持久化完整清单并 fsync，再以单次原子重命名切换 active_generation.json；
     * 仅在新代际生效之后才回收旧代际文件，彻底消除删除窗口与矩阵/清单跨代际混用。
     */
    private fun publishGenerationAtomicLocked(
        generation: String,
        ids: List<String>,
        dims: Int,
        model: String,
        endpoint: String,
    ) {
        val targetManifest = manifestFileFor(generation)
        val targetMatrix = matrixFileFor(generation)
        val tmpManifest = File(vectorDir, "manifest_${generation}.json.tmp")
        val fingerprint = computeSpaceFingerprint(endpoint, model)
        val manifest = JSONObject()
            .put("schema_version", INDEX_SCHEMA_VERSION)
            .put("generation", generation)
            .put("space_fingerprint", fingerprint)
            .put("model", model)
            .put("endpoint", endpoint)
            .put("dimensions", dims)
            .put("count", ids.size)
            .put("question_ids", JSONArray(ids))

        writeFileSyncAndMoveAtomically(tmpManifest, targetManifest, manifest.toString().toByteArray(Charsets.UTF_8))

        val tmpPointer = File(vectorDir, "active_generation.json.tmp")
        val pointerJson = JSONObject()
            .put("schema_version", INDEX_SCHEMA_VERSION)
            .put("generation", generation)
            .put("space_fingerprint", fingerprint)
            .toString()
        writeFileSyncAndMoveAtomically(tmpPointer, pointerFile, pointerJson.toByteArray(Charsets.UTF_8))

        cachedManifest = LoadedManifest(
            generation = generation,
            ids = ArrayList(ids),
            dims = dims,
            model = model,
            endpoint = endpoint,
            spaceFingerprint = fingerprint,
            schemaVersion = INDEX_SCHEMA_VERSION,
            matrixFile = targetMatrix,
            manifestFile = targetManifest,
            fileLength = targetManifest.length(),
            lastModified = targetManifest.lastModified(),
        )
        pruneInactiveGenerationsLocked(keepGeneration = generation)
    }

    private fun writeFileSyncAndMoveAtomically(tmpFile: File, targetFile: File, bytes: ByteArray) {
        FileOutputStream(tmpFile).use { fos ->
            fos.write(bytes)
            fos.flush()
            fos.fd.sync()
        }
        try {
            Files.move(
                tmpFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tmpFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun pruneInactiveGenerationsLocked(keepGeneration: String?) {
        val keepMatrixName = keepGeneration?.let { matrixFileFor(it).name }
        val keepManifestName = keepGeneration?.let { manifestFileFor(it).name }
        vectorDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            if (name == pointerFile.name || name == keepMatrixName || name == keepManifestName) return@forEach
            if (name.startsWith("embeddings") || name.startsWith("manifest") || name.endsWith(".tmp")) {
                runCatching { file.delete() }
            }
        }
    }

    private fun newGenerationId(): String {
        return "g${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
    }

    private fun readFully(channel: java.nio.channels.FileChannel, dst: ByteBuffer): Int {
        var total = 0
        while (dst.hasRemaining()) {
            val n = channel.read(dst)
            if (n < 0) break
            total += n
        }
        return total
    }

    /**
     * 自适应嵌入请求：
     * - HTTP 429 / 502 / 503 / 504 或临时网络异常自动指数退避重试（最多 3 次）；
     * - HTTP 400 / 413（单批条数或总 token 超上游限制）自动二分拆批递归请求，确保兼容各家嵌入服务。
     */
    private suspend fun requestEmbeddingsAdaptive(
        endpoint: String,
        apiKey: String,
        model: String,
        texts: List<String>,
    ): List<FloatArray> {
        // 装配失败不能作为服务端网络故障反复重试。lazy 只记住成功创建的客户端。
        val client = httpClient
        var attempt = 0
        while (true) {
            try {
                return requestEmbeddingsCancellable(client, endpoint, apiKey, model, texts)
            } catch (ce: CancellationException) {
                throw ce
            } catch (httpErr: HttpStatusException) {
                if ((httpErr.code == 400 || httpErr.code == 413) && texts.size > 1) {
                    val mid = texts.size / 2
                    val left = requestEmbeddingsAdaptive(endpoint, apiKey, model, texts.subList(0, mid))
                    val right = requestEmbeddingsAdaptive(endpoint, apiKey, model, texts.subList(mid, texts.size))
                    return left + right
                }
                val retryable = httpErr.code == 429 || httpErr.code == 408 || httpErr.code in 500..599
                if (retryable && attempt < MAX_RETRIES) {
                    val waitMs = httpErr.retryAfterMs ?: (1000L shl attempt).coerceAtMost(8000L)
                    attempt++
                    delay(waitMs)
                    continue
                }
                throw IllegalStateException("嵌入服务请求失败 (HTTP ${httpErr.code})${httpErr.detailSuffix}")
            } catch (ioe: IOException) {
                // 动态路由在选代理和复用连接时仍会读取配置。配置不可用时等待退避无法修复它。
                if (ioe is KiyoriNetworkException &&
                    (ioe.code == KiyoriNetworkErrorCode.CONFIG_INVALID ||
                        ioe.code == KiyoriNetworkErrorCode.CONFIG_MISSING)
                ) throw ioe
                if (attempt < MAX_RETRIES) {
                    val waitMs = (800L shl attempt).coerceAtMost(5000L)
                    attempt++
                    delay(waitMs)
                    continue
                }
                throw ioe
            }
        }
    }

    private class HttpStatusException(
        val code: Int,
        val retryAfterMs: Long? = null,
        val detailSuffix: String = "",
    ) : Exception("HTTP $code")

    private suspend fun requestEmbeddingsCancellable(
        client: OkHttpClient,
        endpoint: String,
        apiKey: String,
        model: String,
        texts: List<String>,
    ): List<FloatArray> {
        val bodyJson = JSONObject()
            .put("model", model)
            .put("input", JSONArray(texts))
            .toString()
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }
        val call = client.newCall(reqBuilder.build())
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isCancelled) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            if (!resp.isSuccessful) {
                                val retryAfter = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 15L)?.times(1000L)
                                val snippet = runCatching { resp.body.string().trim().take(120) }.getOrDefault("")
                                val suffix = if (snippet.isNotEmpty()) "：$snippet" else ""
                                throw HttpStatusException(resp.code, retryAfter, suffix)
                            }
                            val root = JSONObject(resp.body.string())
                            val data = root.optJSONArray("data") ?: throw IllegalStateException("嵌入服务未返回 data 数组")
                            val vectors = Array<FloatArray?>(texts.size) { null }
                            for (i in 0 until data.length()) {
                                val item = data.getJSONObject(i)
                                val idx = item.optInt("index", i)
                                val emb = item.getJSONArray("embedding")
                                val arr = FloatArray(emb.length()) { j -> emb.getDouble(j).toFloat() }
                                if (idx in vectors.indices) vectors[idx] = arr
                            }
                            val result = vectors.mapIndexed { i, v -> v ?: throw IllegalStateException("缺少第 $i 条嵌入结果") }
                            if (cont.isActive) cont.resume(result)
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                    }
                }
            })
        }
    }

    private fun sanitizeEmbeddingText(raw: String): String {
        val compact = raw.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ").trim()
        return if (compact.length <= MAX_EMBEDDING_CHARS) compact.ifEmpty { "空题干" }
        else compact.take(MAX_EMBEDDING_CHARS)
    }

    private fun normalizeUnit(vec: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in vec) normSq += v.toDouble() * v.toDouble()
        val norm = sqrt(normSq).toFloat()
        if (norm <= 1e-12f || norm.isNaN() || norm.isInfinite()) return vec
        val inv = 1f / norm
        return FloatArray(vec.size) { i -> vec[i] * inv }
    }

    private fun formatEtaSeconds(seconds: Long): String {
        val s = seconds.coerceAtLeast(1L)
        val m = s / 60L
        val rem = s % 60L
        return if (m > 0) "${m}分${rem}秒" else "${rem}秒"
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 64
        const val DEFAULT_CONCURRENCY = 4
        const val INDEX_SCHEMA_VERSION = 2
        private const val LEGACY_GENERATION = "legacy"
        private const val MAX_RETRIES = 3
        private const val MAX_EMBEDDING_CHARS = 1200
        private const val CHECKPOINT_MIN_ITEMS = 512
        private const val CHECKPOINT_INTERVAL_MS = 12_000L
        private const val STREAM_BUFFER_BYTES = 1024 * 1024 // 1 MB 块级流式缓冲

        fun normalizeEndpointForFingerprint(endpoint: String): String {
            val trimmed = endpoint.trim().trimEnd('/')
            val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed.lowercase(Locale.ROOT)
            val scheme = parsed.scheme?.lowercase(Locale.ROOT).orEmpty()
            val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
            if (scheme.isEmpty() || host.isEmpty()) return trimmed.lowercase(Locale.ROOT)
            val portPart = when {
                parsed.port == -1 -> ""
                scheme == "http" && parsed.port == 80 -> ""
                scheme == "https" && parsed.port == 443 -> ""
                else -> ":${parsed.port}"
            }
            val path = parsed.rawPath.orEmpty().trimEnd('/')
            return "$scheme://$host$portPart$path"
        }

        fun computeSpaceFingerprint(endpoint: String, model: String): String {
            val canonical = "v$INDEX_SCHEMA_VERSION|${normalizeEndpointForFingerprint(endpoint)}|${model.trim()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun deriveEmbeddingsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                "基础网址必须以 http:// 或 https:// 开头"
            }
            return when {
                trimmed.endsWith("/embeddings") -> trimmed
                trimmed.endsWith("/v1") -> "$trimmed/embeddings"
                else -> "$trimmed/v1/embeddings"
            }
        }
    }
}
