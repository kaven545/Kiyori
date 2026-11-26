package com.kiyori.feature.toolbox.screens.questionbank

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * 可选语义向量索引引擎（兼容 OpenAI-compatible `/embeddings` 接口，默认推荐 `Qwen/Qwen3-Embedding-0.6B`）。
 *
 * - 嵌入文本只含“题型 + 题干 + 有序选项”，绝不包含答案、考点或解析；
 * - 单位归一化 float32 紧致二进制矩阵落盘，不依赖外部向量数据库；
 * - 混合检索采用 Reciprocal Rank Fusion (RRF) 融合关键词 FTS4 与语义余弦检索结果。
 */
class QuestionBankVectorIndex(private val rootDir: File) {

    private val vectorDir: File get() = File(rootDir, "vectors")
    private val matrixFile: File get() = File(vectorDir, "embeddings.bin")
    private val manifestFile: File get() = File(vectorDir, "manifest.json")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var cachedIds: List<String>? = null
    @Volatile
    private var cachedMatrix: FloatArray? = null
    @Volatile
    private var cachedDims: Int = 0
    @Volatile
    private var cachedModel: String = ""

    fun loadStatus(totalQuestions: Int): VectorIndexStatus {
        if (!manifestFile.isFile || !matrixFile.isFile) {
            return VectorIndexStatus(ready = false, totalQuestions = totalQuestions)
        }
        return runCatching {
            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            val count = manifest.optInt("count", 0)
            val dims = manifest.optInt("dimensions", 0)
            val model = manifest.optString("model")
            val expectedBytes = 8L + count.toLong() * dims.toLong() * 4L
            val valid = count > 0 && dims > 0 && matrixFile.length() == expectedBytes
            VectorIndexStatus(
                ready = valid,
                indexedCount = if (valid) count else 0,
                totalQuestions = totalQuestions,
                model = model,
                dimensions = dims,
            )
        }.getOrElse {
            VectorIndexStatus(ready = false, totalQuestions = totalQuestions, lastError = it.message)
        }
    }

    fun storageSizeBytes(): Long {
        var total = 0L
        if (matrixFile.isFile) total += matrixFile.length()
        if (manifestFile.isFile) total += manifestFile.length()
        return total
    }

    fun deleteIndex() {
        cachedIds = null
        cachedMatrix = null
        cachedDims = 0
        cachedModel = ""
        runCatching { matrixFile.delete() }
        runCatching { manifestFile.delete() }
    }

    private fun persistVectorsAtomic(
        orderedIds: List<String>,
        existingMap: Map<String, FloatArray>,
        dims: Int,
        model: String,
        endpoint: String,
    ) {
        val availableIds = orderedIds.filter { it in existingMap }
        if (availableIds.isEmpty() || dims <= 0) return
        vectorDir.mkdirs()
        val tmpMatrix = File(vectorDir, "embeddings.bin.tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmpMatrix))).use { out ->
            out.writeInt(availableIds.size)
            out.writeInt(dims)
            for (qId in availableIds) {
                val vec = existingMap.getValue(qId)
                for (v in vec) out.writeFloat(v)
            }
        }
        val tmpManifest = File(vectorDir, "manifest.json.tmp")
        val manifest = JSONObject()
            .put("model", model)
            .put("endpoint", endpoint)
            .put("dimensions", dims)
            .put("count", availableIds.size)
            .put("question_ids", JSONArray(availableIds))
        tmpManifest.writeText(manifest.toString(), Charsets.UTF_8)

        if (matrixFile.exists()) matrixFile.delete()
        if (manifestFile.exists()) manifestFile.delete()
        check(tmpMatrix.renameTo(matrixFile)) { "原子写入向量矩阵失败" }
        check(tmpManifest.renameTo(manifestFile)) { "原子写入向量清单失败" }
        cachedIds = null
        cachedMatrix = null
    }

    suspend fun buildIndex(
        db: QuestionBankDatabase,
        baseUrl: String,
        apiKey: String,
        model: String,
        onProgress: (done: Int, total: Int, message: String) -> Unit,
    ): VectorIndexStatus = withContext(Dispatchers.IO) {
        val endpoint = deriveEmbeddingsUrl(baseUrl)
        require(endpoint.isNotBlank()) { "请先填写有效的嵌入模型基础网址" }
        require(model.isNotBlank()) { "请填写嵌入模型名称" }

        val inputs = db.loadAllEmbeddingInputs()
        require(inputs.isNotEmpty()) { "题库为空，请先导入或构建题目" }

        // Reuse existing vectors for unchanged question IDs when model matches
        val existingMap = HashMap<String, FloatArray>()
        if (manifestFile.isFile && matrixFile.isFile) {
            runCatching {
                val oldManifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
                if (oldManifest.optString("model") == model) {
                    ensureLoadedInMemory()
                    val ids = cachedIds.orEmpty()
                    val mat = cachedMatrix
                    val d = cachedDims
                    if (mat != null && d > 0 && ids.size * d == mat.size) {
                        ids.forEachIndexed { idx, qId ->
                            existingMap[qId] = mat.copyOfRange(idx * d, (idx + 1) * d)
                        }
                    }
                }
            }
        }

        val orderedIds = inputs.map { it.first }
        val pending = inputs.filter { it.first !in existingMap }
        val total = inputs.size
        var done = total - pending.size
        onProgress(done, total, "已复用 $done 条已有向量，待计算 ${pending.size} 条…")

        var detectedDims = existingMap.values.firstOrNull()?.size ?: 0
        val batchSize = 32
        var batchesSinceCheckpoint = 0
        try {
            for (chunk in pending.chunked(batchSize)) {
                ensureActive()
                val vectors = requestEmbeddingsCancellable(endpoint, apiKey, model, chunk.map { it.second })
                require(vectors.size == chunk.size) { "上游返回向量数量与请求不一致" }
                vectors.forEachIndexed { idx, rawVec ->
                    val unit = normalizeUnit(rawVec)
                    if (detectedDims == 0) detectedDims = unit.size
                    require(unit.size == detectedDims) { "向量维度不一致：期望 $detectedDims，实际 ${unit.size}" }
                    existingMap[chunk[idx].first] = unit
                }
                done += chunk.size
                batchesSinceCheckpoint++
                if (batchesSinceCheckpoint >= 4 && detectedDims > 0) {
                    persistVectorsAtomic(orderedIds, existingMap, detectedDims, model, endpoint)
                    batchesSinceCheckpoint = 0
                }
                onProgress(done, total, "正在构建语义索引 ($done / $total)…")
            }
        } catch (ce: CancellationException) {
            // 暂停或取消时立即落盘已算出的向量，下次可断点续建不重复计费
            if (batchesSinceCheckpoint > 0 && detectedDims > 0) {
                runCatching { persistVectorsAtomic(orderedIds, existingMap, detectedDims, model, endpoint) }
            }
            throw ce
        }

        require(detectedDims > 0) { "无法确定向量维度" }
        persistVectorsAtomic(orderedIds, existingMap, detectedDims, model, endpoint)
        ensureLoadedInMemory()
        loadStatus(total)
    }

    suspend fun searchSemantic(
        query: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        limit: Int = 20,
    ): List<Pair<String, Double>> = withContext(Dispatchers.IO) {
        ensureLoadedInMemory()
        val ids = cachedIds ?: return@withContext emptyList()
        val mat = cachedMatrix ?: return@withContext emptyList()
        val dims = cachedDims
        if (ids.isEmpty() || dims <= 0) return@withContext emptyList()

        val endpoint = deriveEmbeddingsUrl(baseUrl)
        val queryVec = normalizeUnit(requestEmbeddingsCancellable(endpoint, apiKey, model.ifBlank { cachedModel }, listOf(query)).first())
        require(queryVec.size == dims) { "查询向量维度(${queryVec.size})与索引维度($dims)不匹配" }

        val topK = limit.coerceIn(1, 100)
        val scored = ArrayList<Pair<String, Double>>(ids.size)
        for (row in ids.indices) {
            val base = row * dims
            var dot = 0f
            for (d in 0 until dims) {
                dot += mat[base + d] * queryVec[d]
            }
            scored += ids[row] to dot.toDouble()
        }
        scored.sortByDescending { it.second }
        scored.take(topK)
    }

    fun fuseRrf(
        keywordIds: List<String>,
        semanticIds: List<String>,
        limit: Int,
        k: Double = 60.0,
    ): List<Pair<String, Double>> {
        val scores = LinkedHashMap<String, Double>()
        keywordIds.forEachIndexed { idx, id ->
            scores[id] = (scores[id] ?: 0.0) + 1.0 / (k + idx + 1)
        }
        semanticIds.forEachIndexed { idx, id ->
            scores[id] = (scores[id] ?: 0.0) + 1.0 / (k + idx + 1)
        }
        return scores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key to it.value }
    }

    private fun ensureLoadedInMemory() {
        if (cachedIds != null && cachedMatrix != null) return
        if (!manifestFile.isFile || !matrixFile.isFile) return
        val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
        val idArr = manifest.optJSONArray("question_ids") ?: return
        val ids = (0 until idArr.length()).map { idArr.getString(it) }
        val dims = manifest.optInt("dimensions", 0)
        if (ids.isEmpty() || dims <= 0) return

        DataInputStream(BufferedInputStream(FileInputStream(matrixFile))).use { input ->
            val count = input.readInt()
            val fileDims = input.readInt()
            if (count != ids.size || fileDims != dims) return
            val matrix = FloatArray(count * dims)
            for (i in matrix.indices) {
                matrix[i] = input.readFloat()
            }
            cachedIds = ids
            cachedMatrix = matrix
            cachedDims = dims
            cachedModel = manifest.optString("model")
        }
    }

    private suspend fun requestEmbeddingsCancellable(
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
        val call = httpClient.newCall(reqBuilder.build())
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
                                throw IllegalStateException("嵌入服务请求失败 (HTTP ${resp.code})")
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

    private fun normalizeUnit(vec: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in vec) normSq += v.toDouble() * v.toDouble()
        val norm = sqrt(normSq).toFloat()
        if (norm <= 1e-12f || norm.isNaN() || norm.isInfinite()) return vec
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }

    companion object {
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
