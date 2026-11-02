package com.kiyori.data.anima

import com.kiyori.platform.logging.KiyoriLogger
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 无文件/任务 owner；记录和读取均复用 KiyoriLogger，导出仅含受限结构化字段。 */
internal object AnimaDiagnostics {
    const val MAX_REPORT_CHARS = 64 * 1024
    val phases = setOf("准备", "启动生成进程", "校验模型", "检查 NPU 运行时", "分词", "准备采样",
        "文本编码", "条件适配", "NPU 去噪", "图像解码", "保存图像", "完成", "生成失败", "生成未完成",
        "等待当前计算结束后取消", "恢复模型库", "导入模型", "下载模型", "校验并安装模型", "删除模型", "下载并安装模型", "清理未完成下载",
        "安装额外采样步数", "补全 6 / 10 步配方", "读取下载缓存", "设置保存位置", "保存副本",
        "读取历史", "读取作品", "读取参数", "导出图片", "删除作品", "清空作品", "清空日志", "保存预设", "读取预设", "读取设备资源", "读取日志", "导出日志", "复制日志",
        "启动本地引擎", "本地去噪", "模型超分", "校验本地模型", "准备本地运行时", "等待本地引擎", "本地推理")
    private val events = setOf("start", "phase", "progress", "complete", "failure", "cancel", "worker_stopped", "transfer_start", "transfer_complete", "performance", "resources", "configuration", "local_configuration", "local_engine", "local_identity")
    // 前15项顺序与Harem native枚举对应，末两项为Local Dream时间；仅固定数值字段可导出。
    val performanceMetrics = listOf("asset_read", "graph_restore", "graph_compute", "host_math", "attention_qk",
        "graph_release", "graph_execute_total", "vae_load", "vae_compute", "asset_cache_hit", "graph_cache_hit",
        "dit_graph_0", "dit_graph_1", "dit_graph_2", "dit_graph_3", "local_engine_total", "local_first_step")
    private val resourceFields = setOf("java_heap_bytes", "java_heap_limit_bytes", "native_heap_bytes", "process_pss_bytes", "system_available_bytes")
    private val optionalResourceBounds = mapOf("thermal_status" to 0L..6L, "power_save" to 0L..1L)
    private val configurationBounds = mapOf("width" to 64L..4096L, "height" to 64L..4096L,
        "steps" to 1L..64L, "cpu_threads" to 1L..8L)
    private val localConfigurationBounds = mapOf("width" to 8L..4096L, "height" to 8L..4096L,
        "output_width" to 8L..4096L, "output_height" to 8L..4096L, "steps" to 1L..50L,
        "cfg_x100" to 100L..3000L) + listOf("low_ram", "sequential_dit", "preview", "upscale", "opencl", "img2img", "mask").associateWith { 0L..1L }
    private val types = Regex("[A-Za-z][A-Za-z0-9_$]{0,79}")
    private val runtimePattern = Regex("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}")
    private val fingerprintPattern = Regex("[a-f0-9]{64}")

    fun record(event: String, phase: String, modelId: String? = null, runtime: String? = null,
        done: Long = 0, total: Long = 0, elapsed: Long = 0, failure: AnimaFailure? = null, requestId: String? = null) {
        require(event in events && phase in phases)
        require(failure == null || (AnimaFailure.codePattern.matches(failure.code) &&
            AnimaFailure.safeReason(failure.reason) && types.matches(failure.type) &&
            fingerprintPattern.matches(failure.fingerprint)))
        val json = JSONObject().put("event", event).put("phase", phase)
            .put("done", done.coerceAtLeast(0)).put("total", total.coerceAtLeast(0)).put("elapsed_ms", elapsed.coerceAtLeast(0))
        modelId?.takeIf { id -> AnimaModelCatalog.entries.any { it.id == id } }?.let { json.put("model", it) }
        runtime?.takeIf(runtimePattern::matches)?.let { json.put("runtime", it) }
        requestId?.takeIf { it.matches(Regex("[a-f0-9-]{36}")) }?.let { json.put("request", it) }
        failure?.let {
            json.put("code", it.code).put("reason", it.reason).put("type", it.type).put("fingerprint", it.fingerprint)
        }
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    suspend fun snapshot(): String = withContext(Dispatchers.Default) { format(KiyoriLogger.readApplicationLogTail()) }
    suspend fun clear() = KiyoriLogger.clearAnimaDiagnosticLog()

    fun recordPerformance(phase: String, metric: Int, microseconds: Long, calls: Long, bytes: Long, requestId: String) {
        require(phase in phases && metric in performanceMetrics.indices && microseconds >= 0 && calls > 0 && bytes >= 0)
        require(requestId.matches(Regex("[a-f0-9-]{36}")))
        val json = JSONObject().put("event", "performance").put("phase", phase).put("request", requestId)
            .put("done", 0).put("total", 0).put("elapsed_ms", 0).put("metric", performanceMetrics[metric])
            .put("microseconds", microseconds).put("calls", calls).put("bytes", bytes)
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    fun recordResources(phase: String, values: Map<String, Long>, requestId: String) {
        require(phase in phases && values.keys.containsAll(resourceFields) &&
            values.keys.all { it in resourceFields || it in optionalResourceBounds } && values.values.all { it >= 0 })
        optionalResourceBounds.forEach { (name, range) -> require(values[name]?.let { it in range } != false) }
        require(requestId.matches(Regex("[a-f0-9-]{36}")))
        val json = JSONObject().put("event", "resources").put("phase", phase).put("request", requestId)
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
        values.forEach { (name, value) -> json.put(name, value) }
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    fun recordConfiguration(request: AnimaGenerationRequest, requestId: String) {
        request.validateForGeneration()
        require(requestId.matches(Regex("[a-f0-9-]{36}")))
        val json = JSONObject().put("event", "configuration").put("phase", "准备").put("request", requestId)
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
            .put("width", request.width).put("height", request.height).put("steps", request.steps).put("cpu_threads", request.cpuThreads)
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    fun recordFailure(phase: String, code: String, failure: Throwable) =
        record("failure", phase, failure = AnimaFailure.classify(failure, phase).copy(code = code))

    fun recordLocalEngine(phase: String, diagnostic: com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic, requestId: String,
        snapshot: Boolean = false) {
        require(phase in phases && requestId.matches(Regex("[a-f0-9-]{36}")))
        val json = diagnostic.json().put("event", "local_engine").put("phase", phase).put("request", requestId)
            .put("done", 0).put("total", 0).put("elapsed_ms", diagnostic.values.getValue("microseconds") / 1000)
            .put("snapshot", if (snapshot) 1 else 0)
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    private fun identity(metadata: JSONObject): JSONObject? {
        val profile = metadata.optString("profile"); val sdk = metadata.optString("sdkVersion")
        val source = metadata.optString("sourceKey"); val binary = metadata.optString("binarySha256")
        if (profile !in setOf("kiyori.anima.native_global.v1", "kiyori.anima.flexible.v1", "kiyori.localdream.v1") || sdk != "2.51.0.260929" ||
            !fingerprintPattern.matches(source) || !fingerprintPattern.matches(binary)) return null
        val result = JSONObject().put("profile", profile).put("sdkVersion", sdk).put("sourceKey", source).put("binarySha256", binary)
        if (metadata.has("attentionClientSha256")) {
            val client = metadata.optString("attentionClientSha256")
            if (profile != "kiyori.anima.flexible.v1" || !fingerprintPattern.matches(client)) return null
            result.put("attentionClientSha256", client)
        }
        return result
    }

    fun recordLocalIdentity(metadata: JSONObject, requestId: String) {
        require(requestId.matches(Regex("[a-f0-9-]{36}")))
        val json = requireNotNull(identity(metadata)) { "ANIMA_LOCAL_RUNTIME_INVALID" }
            .put("event", "local_identity").put("phase", "启动本地引擎").put("request", requestId)
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    fun recordLocalConfiguration(request: com.kiyori.data.imagegeneration.LocalImageRequest, requestId: String) {
        request.validate()
        require(requestId.matches(Regex("[a-f0-9-]{36}")))
        val json = JSONObject().put("event", "local_configuration").put("phase", "准备").put("request", requestId)
            .put("done", 0).put("total", 0).put("elapsed_ms", 0)
            .put("width", request.width).put("height", request.height).put("output_width", request.outputWidth).put("output_height", request.outputHeight)
            .put("steps", request.steps).put("cfg_x100", (request.cfg * 100).toInt())
            .put("format", request.format.name).put("scheduler", request.scheduler).put("aspect_ratio", request.aspectRatio)
        json.put("anima_native_tiled", if (request.animaNativeTiled) 1 else 0)
        json.put("anima_native_global", if (request.animaNativeGlobal) 1 else 0)
        json.put("anima_flexible", if (request.animaFlexible) 1 else 0)
        json.put("anima_graph_cache", request.animaGraphCache).put("dit_resident", if (request.ditResident) 1 else 0)
            .put("color_correction", request.colorCorrection)
            .put("resident_models", if (request.residentModels) 1 else 0)
        listOf("low_ram" to request.lowRam, "sequential_dit" to request.animaSequential, "preview" to request.previewEnabled,
            "upscale" to request.upscale, "opencl" to request.useOpenCl, "img2img" to (request.inputId != null), "mask" to (request.maskId != null))
            .forEach { (name, enabled) -> json.put(name, if (enabled) 1 else 0) }
        KiyoriLogger.i("AnimaDiagnostic", json.toString())
    }

    fun format(tail: String): String {
        val rows = tail.lineSequence().mapNotNull { line ->
            val marker = "/AnimaDiagnostic: "
            val position = line.indexOf(marker)
            if (position !in 1..40) return@mapNotNull null
            val time = line.take(position).takeIf { it.matches(Regex("[0-9 .:\\-]+ [IWE]")) } ?: return@mapNotNull null
            val value = try { JSONObject(line.substring(position + marker.length)) } catch (_: Exception) { return@mapNotNull null }
            if (value.optString("event") !in events || value.optString("phase") !in phases) return@mapNotNull null
            val safe = JSONObject().put("event", value.getString("event")).put("phase", value.getString("phase"))
            for (name in listOf("done", "total", "elapsed_ms")) {
                val number = value.opt(name)
                if (number !is Number || number.toLong() < 0) return@mapNotNull null
                safe.put(name, number.toLong())
            }
            if (value.getString("event") == "performance") {
                if (value.optString("metric") !in performanceMetrics) return@mapNotNull null
                safe.put("metric", value.getString("metric"))
                for (name in listOf("microseconds", "calls", "bytes")) {
                    val number = value.opt(name)
                    if (number !is Long && number !is Int) return@mapNotNull null
                    if ((number as Number).toLong() < (if (name == "calls") 1 else 0)) return@mapNotNull null
                    safe.put(name, number.toLong())
                }
            }
            if (value.getString("event") == "local_engine") {
                val diagnostic = try { com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic.parse(value) }
                    catch (_: IllegalArgumentException) { return@mapNotNull null }
                diagnostic.values.forEach { (name, number) -> safe.put(name, number) }
                safe.put("operation_name", diagnostic.operation).put("component_name", diagnostic.component)
                if (value.has("snapshot")) {
                    val snapshot = value.opt("snapshot")
                    if (snapshot !is Int && snapshot !is Long || (snapshot as Number).toLong() !in 0L..1L) return@mapNotNull null
                    safe.put("snapshot", snapshot.toLong())
                }
            }
            if (value.getString("event") == "local_identity") {
                val metadata = identity(value) ?: return@mapNotNull null
                listOf("profile", "sdkVersion", "sourceKey", "binarySha256").forEach { safe.put(it, metadata.getString(it)) }
                if (metadata.has("attentionClientSha256")) safe.put("attentionClientSha256", metadata.getString("attentionClientSha256"))
            }
            if (value.getString("event") == "resources") {
                for (name in resourceFields) {
                    val number = value.opt(name)
                    if (number !is Long && number !is Int) return@mapNotNull null
                    if ((number as Number).toLong() < 0) return@mapNotNull null
                    safe.put(name, number.toLong())
                }
                for ((name, range) in optionalResourceBounds) if (value.has(name)) {
                    val number = value.opt(name)
                    if (number !is Long && number !is Int || (number as Number).toLong() !in range) return@mapNotNull null
                    safe.put(name, number.toLong())
                }
            }
            if (value.getString("event") == "configuration") {
                for ((name, range) in configurationBounds) {
                    val number = value.opt(name)
                    if (number !is Long && number !is Int || (number as Number).toLong() !in range) return@mapNotNull null
                    safe.put(name, number.toLong())
                }
            }
            if (value.getString("event") == "local_configuration") {
                if (value.has("anima_graph_cache")) {
                    if (value.optString("anima_graph_cache") !in setOf("off", "aux", "denoise", "bounded", "adaptive")) return@mapNotNull null
                    safe.put("anima_graph_cache", value.getString("anima_graph_cache"))
                }
                for ((key, range) in mapOf("dit_resident" to 0L..1L, "resident_models" to 0L..1L, "color_correction" to 0L..3L)) if (value.has(key)) {
                    val flag = value.opt(key)
                    if (flag !is Int && flag !is Long || (flag as Number).toLong() !in range) return@mapNotNull null
                    safe.put(key, flag.toLong())
                }
                for (key in listOf("anima_native_tiled", "anima_native_global")) if (value.has(key)) {
                    val flag = value.opt(key)
                    if (flag !is Int && flag !is Long || (flag as Number).toLong() !in 0L..1L) return@mapNotNull null
                    safe.put(key, flag.toLong())
                }
                for ((name, range) in localConfigurationBounds) {
                    val number = value.opt(name)
                    if (number !is Long && number !is Int || (number as Number).toLong() !in range) return@mapNotNull null
                    safe.put(name, number.toLong())
                }
                if (value.optString("format") !in com.kiyori.data.imagegeneration.LocalImageFormat.entries.map { it.name } ||
                    value.optString("scheduler") !in com.kiyori.data.imagegeneration.LocalImageRequest.schedulers ||
                    com.kiyori.data.imagegeneration.LocalImageAspectRatio.find(value.optString("aspect_ratio")) == null) return@mapNotNull null
                listOf("format", "scheduler", "aspect_ratio").forEach { safe.put(it, value.getString(it)) }
                if (safe.optLong("anima_native_tiled", 0) == 1L && safe.optLong("anima_native_global", 0) == 1L) return@mapNotNull null
                if (safe.optLong("anima_native_tiled", 0) == 1L || safe.optLong("anima_native_global", 0) == 1L) {
                    val width = safe.getLong("width"); val height = safe.getLong("height")
                    if (safe.getString("format") != "ANIMA_QNN" || safe.getString("aspect_ratio") != "1:1" ||
                        width !in 1024..4096 || height !in 1024..4096 || width % 8 != 0L || height % 8 != 0L ||
                        width * height > 4L * 1024 * 1024 || safe.getLong("output_width") != width || safe.getLong("output_height") != height ||
                        listOf("preview", "upscale", "opencl", "img2img", "mask").any { safe.getLong(it) != 0L }) return@mapNotNull null
                } else if (listOf("width", "height", "output_width", "output_height").any { safe.getLong(it) > 2048 }) return@mapNotNull null
            }
            value.optString("model").takeIf { id -> AnimaModelCatalog.entries.any { it.id == id } }?.let { safe.put("model", it) }
            value.optString("runtime").takeIf(runtimePattern::matches)?.let { safe.put("runtime", it) }
            value.optString("request").takeIf { it.matches(Regex("[a-f0-9-]{36}")) }?.let { safe.put("request", it) }
            value.optString("code").takeIf(AnimaFailure.codePattern::matches)?.let { safe.put("code", it) }
            value.optString("reason").takeIf(AnimaFailure::safeReason)?.let { safe.put("reason", it) }
            value.optString("type").takeIf(types::matches)?.let { safe.put("type", it) }
            value.optString("fingerprint").takeIf(fingerprintPattern::matches)?.let { safe.put("fingerprint", it) }
            val key = if (!safe.has("request")) null else when (safe.getString("event")) {
                "performance" -> "performance:${safe.getString("request")}:${safe.getString("metric")}"
                "local_engine" -> "engine:${safe.getString("request")}:${safe.getLong("operation")}:${safe.getLong("component")}:${safe.getLong("graph")}:${safe.getLong("sampling_step")}"
                "local_configuration", "configuration" -> "configuration:${safe.getString("request")}:${safe.getString("event")}"
                "local_identity" -> "identity:${safe.getString("request")}"
                else -> null
            }
            key to "$time/AnimaDiagnostic: $safe"
        }.toList()
        // performance为累计快照；local_engine按步聚合，必须保留不同sampling_step，快照重发只去重同一步。
        val seen = mutableSetOf<String>()
        val retained = rows.asReversed().filter { (key, _) -> key == null || seen.add(key) }
            .asReversed().takeLast(256).map { it.second }
        var characters = 0
        // 按完整事件限长，不能把最早保留的一行 JSON 截成看似损坏的报告。
        val bounded = retained.asReversed().takeWhile { row ->
            characters += row.length + 1
            characters <= MAX_REPORT_CHARS - 160
        }.asReversed().joinToString("\n")
        val body = if (bounded.isEmpty()) "暂无本版本诊断事件。请在此版本手动重现一次后刷新；旧错误无法恢复已丢弃的原始异常。" else bounded
        return "本地图片生成诊断\n只含构建身份、数值配置、引擎阶段/状态、进度、性能/资源采样及受限错误；不含提示词、token、URI 或私有路径。\n" + body
    }
}
