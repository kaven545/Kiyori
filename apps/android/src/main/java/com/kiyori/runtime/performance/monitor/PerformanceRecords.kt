package com.kiyori.runtime.performance.monitor

import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * 私有 JSONL 是唯一记录存储；`.pending` 只表示未封口，进程异常终止后仍可安全读取与导出，不伪装成正常结束。
 * 旁车 `index.json` 仅缓存用户备注标题与封口摘要（加速列表展示），任何损坏都不影响原始 JSONL 读取。
 */
class PerformanceRecords(private val directory: File) {
    @Volatile
    private var activeId: String? = null

    private val idPattern = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    private val indexFile get() = File(directory, "record-index.json")

    private fun file(id: String, pending: Boolean): File {
        require(id.matches(idPattern)) { "无效记录身份" }
        return File(directory, id + if (pending) ".pending" else ".jsonl")
    }

    @Synchronized
    fun create(config: MonitorConfig, deviceModel: String? = null): Writer {
        check(activeId == null) { "已有记录正在写入" }
        check(directory.isDirectory || directory.mkdirs()) { "无法创建记录目录" }
        val existing = directory.listFiles().orEmpty().filter { it.extension == "jsonl" || it.extension == "pending" }
        check(existing.size < 2000 && existing.sumOf { it.length() } < 512L * 1024 * 1024) {
            "监控记录已达存储上限，请先导出或删除旧记录"
        }
        val id = UUID.randomUUID().toString()
        val target = file(id, true)
        check(target.createNewFile())
        val stream = FileOutputStream(target)
        val writer = stream.bufferedWriter(Charsets.UTF_8)
        try {
            writer.appendLine(
                JSONObject()
                    .put("schema", 1)
                    .put("id", id)
                    .put("started", System.currentTimeMillis())
                    .put("package", config.packageName ?: JSONObject.NULL)
                    .put("layer", config.layer ?: JSONObject.NULL)
                    .put("access", config.access.name)
                    .put("interval_ms", config.intervalMs)
                    .put("frame_source", config.frameSource.name)
                    .put("device_model", deviceModel ?: JSONObject.NULL)
                    .toString(),
            )
            writer.flush()
        } catch (error: Exception) {
            writer.close()
            throw error
        }
        activeId = id
        return Writer(id, stream, writer)
    }

    inner class Writer(val id: String, private val stream: FileOutputStream, private val writer: BufferedWriter) {
        private var closed = false
        private var samplesCount = 0
        private var firstElapsedMs: Long? = null
        private var lastElapsedMs: Long = 0L
        private val cpuValues = ArrayList<Double>()
        private val gpuValues = ArrayList<Double>()
        private val tempValues = ArrayList<Double>()
        private val frameTimes = ArrayList<Double>()

        fun append(sample: MonitorSample) {
            check(!closed)
            val metrics = JSONObject()
            sample.readings.forEach { (key, reading) ->
                metrics.put(
                    key,
                    JSONObject()
                        .put("value", reading.value ?: JSONObject.NULL)
                        .put("source", reading.source)
                        .put("reason", reading.reason ?: JSONObject.NULL),
                )
            }
            val cores = JSONArray()
            sample.cores.forEach {
                cores.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("mhz", it.mhz.value ?: JSONObject.NULL)
                        .put("load", it.load.value ?: JSONObject.NULL),
                )
            }
            val row = JSONObject()
                .put("wall_ms", sample.wallTimeMs)
                .put("elapsed_ms", sample.elapsedMs)
                .put("sampling_ms", sample.samplingMs)
                .put("metrics", metrics)
                .put("cores", cores)
                .put("frame_times_ms", JSONArray(sample.frameTimesMs))
                .toString()
            check(stream.channel.position() + row.toByteArray(Charsets.UTF_8).size + 1 <= 64L * 1024 * 1024) {
                "记录达到 64 MiB 上限"
            }
            writer.appendLine(row)
            // 每点 flush 使异常退出最多损失当前行；正常封口再 fsync。
            writer.flush()

            samplesCount++
            if (firstElapsedMs == null) firstElapsedMs = sample.elapsedMs
            lastElapsedMs = sample.elapsedMs
            sample.readings["cpu"]?.value?.let { cpuValues += it }
            sample.readings["gpu"]?.value?.let { gpuValues += it }
            sample.readings["temperature"]?.value?.let { tempValues += it }
            if (frameTimes.size + sample.frameTimesMs.size <= 250_000) {
                frameTimes.addAll(sample.frameTimesMs)
            }
        }

        fun finish() {
            if (closed) return
            closed = true
            try {
                try {
                    writer.flush()
                    stream.fd.sync()
                } finally {
                    writer.close()
                }
                Files.move(file(id, true).toPath(), file(id, false).toPath(), StandardCopyOption.ATOMIC_MOVE)
                // 写入轻量旁车摘要，失败不影响记录封口成功。
                runCatching {
                    val frameStats = SceneMetricParser.frameStatistics(frameTimes)
                    updateIndexEntry(id) { entry ->
                        entry.put("samples", samplesCount)
                        entry.put("duration_ms", lastElapsedMs - (firstElapsedMs ?: lastElapsedMs))
                        entry.put("avg_fps", frameStats.fps ?: JSONObject.NULL)
                        entry.put("low_1pct", frameStats.onePercentLow ?: JSONObject.NULL)
                        entry.put("avg_cpu", cpuValues.takeIf { it.isNotEmpty() }?.average() ?: JSONObject.NULL)
                        entry.put("avg_gpu", gpuValues.takeIf { it.isNotEmpty() }?.average() ?: JSONObject.NULL)
                        entry.put("max_temp", tempValues.maxOrNull() ?: JSONObject.NULL)
                    }
                }
            } finally {
                activeId = null
            }
        }
    }

    fun list(): List<MonitorRecord> {
        val indexMap = readIndex()
        return directory.listFiles().orEmpty().mapNotNull { candidate ->
            val pending = candidate.extension == "pending"
            if ((!pending && candidate.extension != "jsonl") || !candidate.nameWithoutExtension.matches(idPattern)) {
                return@mapNotNull null
            }
            try {
                val header = candidate.bufferedReader().use { it.readLine() } ?: error("记录元数据不完整")
                val meta = JSONObject(header)
                val id = meta.getString("id")
                check(meta.getInt("schema") == 1 && id == candidate.nameWithoutExtension) { "记录元数据损坏" }
                val cached = indexMap.optJSONObject(id)
                MonitorRecord(
                    id = id,
                    startedMs = meta.getLong("started"),
                    packageName = meta.optString("package").takeUnless { it == "null" || it.isEmpty() },
                    interrupted = pending,
                    bytes = candidate.length(),
                    title = cached?.optString("title")?.takeUnless { it == "null" || it.isBlank() },
                    layer = meta.optString("layer").takeUnless { it == "null" || it.isEmpty() },
                    access = meta.optString("access").takeUnless { it == "null" || it.isEmpty() },
                    intervalMs = meta.optLong("interval_ms", -1L).takeIf { it > 0L },
                    deviceModel = meta.optString("device_model").takeUnless { it == "null" || it.isEmpty() },
                    sampleCount = cached?.optInt("samples", -1)?.takeIf { it >= 0 },
                    durationMs = cached?.optLong("duration_ms", -1L)?.takeIf { it >= 0L },
                    avgFps = cached?.optDoubleOrNull("avg_fps"),
                    onePercentLow = cached?.optDoubleOrNull("low_1pct"),
                    avgCpu = cached?.optDoubleOrNull("avg_cpu"),
                    avgGpu = cached?.optDoubleOrNull("avg_gpu"),
                    maxTemp = cached?.optDoubleOrNull("max_temp"),
                )
            } catch (error: Exception) {
                // 损坏文件本身也作为明确错误条目展示，让用户仍能确认删除，不妨碍其他记录。
                MonitorRecord(
                    id = candidate.nameWithoutExtension,
                    startedMs = candidate.lastModified(),
                    packageName = null,
                    interrupted = true,
                    bytes = candidate.length(),
                    error = "记录损坏或元数据不完整：${error.message}",
                )
            }
        }.sortedByDescending { it.startedMs }
    }

    @Synchronized
    fun rename(id: String, title: String?) {
        require(id.matches(idPattern)) { "无效记录身份" }
        val normalized = title?.trim()?.takeIf { it.isNotEmpty() }
        require(normalized == null || normalized.length <= 80) { "记录备注最多 80 个字符" }
        check(existing(id).isFile) { "记录不存在" }
        updateIndexEntry(id) { entry ->
            entry.put("title", normalized ?: JSONObject.NULL)
        }
    }

    private fun existing(id: String): File =
        file(id, false).takeIf { it.isFile } ?: file(id, true).also { check(it.isFile) }

    private fun rows(id: String, visit: (JSONObject) -> Unit) {
        check(id != activeId) { "请先结束记录" }
        val input = existing(id)
        check(input.length() <= 64L * 1024 * 1024) { "记录超出 64 MiB 安全读取上限" }
        input.bufferedReader(Charsets.UTF_8).use { reader ->
            reader.readLine() ?: error("记录为空")
            var count = 0
            while (true) {
                val line = reader.readLine() ?: break
                check(++count <= MAX_SAMPLES && line.length <= 262_144) { "记录超过读取上限" }
                // 中断写入只允许最后一行不完整，其余损坏明确失败。
                val row = try {
                    JSONObject(line)
                } catch (error: org.json.JSONException) {
                    if (input.extension == "pending" && reader.readLine() == null) break
                    throw error
                }
                visit(row)
            }
        }
    }

    fun summary(id: String): MonitorRecordSummary = loadDetail(id).summary

    fun loadDetail(id: String): MonitorRecordDetail {
        require(id.matches(idPattern)) { "无效记录身份" }
        check(id != activeId) { "请先结束记录" }
        val record = list().firstOrNull { it.id == id } ?: error("记录不存在")
        val frames = ArrayList<Double>()
        val timeline = ArrayList<RecordTimelinePoint>()
        val cpuList = ArrayList<Double?>()
        val gpuList = ArrayList<Double?>()
        val gpuMhzList = ArrayList<Double?>()
        val memList = ArrayList<Double?>()
        val tempList = ArrayList<Double?>()
        val powerList = ArrayList<Double?>()
        val appCpuList = ArrayList<Double?>()
        val appRssList = ArrayList<Double?>()
        val samplingList = ArrayList<Double>()

        var samples = 0
        var firstElapsed: Long? = null
        var lastElapsed = 0L

        rows(id) { row ->
            samples++
            val wallMs = row.getLong("wall_ms")
            val elapsedMs = row.getLong("elapsed_ms")
            val samplingMs = row.optLong("sampling_ms", 0L)
            val startElapsed = firstElapsed ?: elapsedMs.also { firstElapsed = it }
            lastElapsed = elapsedMs
            samplingList += samplingMs.toDouble()

            val metrics = row.optJSONObject("metrics") ?: JSONObject()
            fun metricVal(key: String): Double? =
                metrics.optJSONObject(key)?.let { obj ->
                    if (obj.isNull("value")) null else obj.optDouble("value").takeIf { it.isFinite() }
                }

            val cpu = metricVal("cpu")
            val gpu = metricVal("gpu")
            val gpuMhz = metricVal("gpu_mhz")
            val mem = metricVal("memory")
            val temp = metricVal("temperature")
            val cur = metricVal("current")
            val power = metricVal("power")
            val appCpu = metricVal("app_cpu")
            val appRss = metricVal("app_rss")
            val fps = metricVal("fps")
            val frameP95 = metricVal("frame_p95")
            val frameLow = metricVal("frame_low")

            cpuList += cpu
            gpuList += gpu
            gpuMhzList += gpuMhz
            memList += mem
            tempList += temp
            powerList += power
            appCpuList += appCpu
            appRssList += appRss

            timeline += RecordTimelinePoint(
                wallTimeMs = wallMs,
                elapsedMs = elapsedMs,
                offsetMs = (elapsedMs - startElapsed).coerceAtLeast(0L),
                samplingMs = samplingMs,
                cpu = cpu,
                gpu = gpu,
                gpuMhz = gpuMhz,
                memoryMiB = mem,
                temperature = temp,
                currentMa = cur,
                powerW = power,
                appCpu = appCpu,
                appRssMiB = appRss,
                fps = fps,
                frameP95Ms = frameP95,
                frameLow1Pct = frameLow,
            )

            val times = row.optJSONArray("frame_times_ms")
            if (times != null) {
                check(frames.size + times.length() <= 1_000_000) { "帧时间数量超限" }
                repeat(times.length()) { frames += times.getDouble(it) }
            }
        }

        val summary = MonitorRecordSummary(
            samples = samples,
            frameCount = frames.size,
            frames = SceneMetricParser.frameStatistics(frames),
            elapsedMs = lastElapsed - (firstElapsed ?: lastElapsed),
            cpu = SceneMetricParser.aggregate(cpuList),
            gpu = SceneMetricParser.aggregate(gpuList),
            gpuMhz = SceneMetricParser.aggregate(gpuMhzList),
            memoryMiB = SceneMetricParser.aggregate(memList),
            temperature = SceneMetricParser.aggregate(tempList),
            powerW = SceneMetricParser.aggregate(powerList),
            appCpu = SceneMetricParser.aggregate(appCpuList),
            appRssMiB = SceneMetricParser.aggregate(appRssList),
            avgSamplingMs = samplingList.takeIf { it.isNotEmpty() }?.average(),
        )
        return MonitorRecordDetail(record, summary, timeline, frames)
    }

    fun exportCsv(id: String, output: OutputStream) {
        val keys = listOf("cpu", "gpu", "gpu_mhz", "memory", "temperature", "current", "power", "app_cpu", "app_rss", "fps", "frame_p95", "frame_low")
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine(
                "wall_ms,elapsed_ms,sampling_ms,cpu_percent,gpu_percent,gpu_mhz,device_used_mib,battery_celsius,battery_ma,battery_w,app_cpu_one_core_percent,app_rss_mib,fps,p95_ms,low_1_percent_fps,frame_times_ms,unavailable",
            )
            rows(id) { row ->
                val metrics = row.getJSONObject("metrics")
                val values = keys.map { key ->
                    metrics.optJSONObject(key)?.let { if (it.isNull("value")) "" else it.getDouble("value").toString() }.orEmpty()
                }
                val times = row.getJSONArray("frame_times_ms")
                val unavailable = keys.mapNotNull { key ->
                    metrics.optJSONObject(key)?.let { if (it.isNull("value")) "$key: ${it.optString("reason")}" else null }
                }.joinToString("; ")
                writer.appendLine(
                    (listOf(
                        row.getLong("wall_ms").toString(),
                        row.getLong("elapsed_ms").toString(),
                        row.getLong("sampling_ms").toString(),
                    ) + values + listOf(
                        (0 until times.length()).joinToString(";") { times.getDouble(it).toString() },
                        unavailable,
                    )).joinToString(",", transform = ::csvCell),
                )
            }
        }
    }

    fun exportMarkdownReport(id: String): String {
        val detail = loadDetail(id)
        val r = detail.record
        val s = detail.summary
        val f = s.frames
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(r.startedMs))
        fun fmt(v: Double?, unit: String = ""): String =
            v?.let { String.format(Locale.US, "%.1f%s", it, if (unit.isEmpty()) "" else " $unit") } ?: "—"

        return buildString {
            appendLine("# Kiyori 性能监控分析报告")
            appendLine()
            appendLine("- **记录标题**：${r.title ?: r.packageName ?: "设备综合概览"}")
            appendLine("- **监测目标**：${r.packageName ?: "整机设备"}${r.layer?.let { "（图层：$it）" }.orEmpty()}")
            r.deviceModel?.let { appendLine("- **设备型号**：$it") }
            appendLine("- **开始时间**：$dateText")
            appendLine("- **采样时长**：${s.elapsedMs / 1000} 秒 · ${s.samples} 个样本（状态：${if (r.interrupted) "中断恢复" else "完整保存"}）")
            appendLine()
            appendLine("## 核心性能汇总")
            appendLine()
            appendLine("| 指标 | 最低 | 平均 | 最高 |")
            appendLine("| --- | --- | --- | --- |")
            appendLine("| 整机 CPU (%) | ${fmt(s.cpu?.min)} | ${fmt(s.cpu?.avg)} | ${fmt(s.cpu?.max)} |")
            appendLine("| GPU 负载 (%) | ${fmt(s.gpu?.min)} | ${fmt(s.gpu?.avg)} | ${fmt(s.gpu?.max)} |")
            appendLine("| GPU 频率 (MHz) | ${fmt(s.gpuMhz?.min)} | ${fmt(s.gpuMhz?.avg)} | ${fmt(s.gpuMhz?.max)} |")
            appendLine("| 设备内存 (MiB) | ${fmt(s.memoryMiB?.min)} | ${fmt(s.memoryMiB?.avg)} | ${fmt(s.memoryMiB?.max)} |")
            appendLine("| 电池温度 (°C) | ${fmt(s.temperature?.min)} | ${fmt(s.temperature?.avg)} | ${fmt(s.temperature?.max)} |")
            appendLine("| 电池端功率 (W) | ${fmt(s.powerW?.min)} | ${fmt(s.powerW?.avg)} | ${fmt(s.powerW?.max)} |")
            if (s.appCpu != null || s.appRssMiB != null) {
                appendLine("| 目标主进程 CPU (%/核) | ${fmt(s.appCpu?.min)} | ${fmt(s.appCpu?.avg)} | ${fmt(s.appCpu?.max)} |")
                appendLine("| 目标主进程 RSS (MiB) | ${fmt(s.appRssMiB?.min)} | ${fmt(s.appRssMiB?.avg)} | ${fmt(s.appRssMiB?.max)} |")
            }
            if (s.frameCount > 0) {
                appendLine()
                appendLine("## 帧率与流畅度分析（共 ${s.frameCount} 帧）")
                appendLine()
                appendLine("- **平均帧率**：${fmt(f.fps, "FPS")}  |  **1% Low**：${fmt(f.onePercentLow, "FPS")}  |  **0.1% Low**：${fmt(f.pointOnePercentLow, "FPS")}")
                appendLine("- **帧时间 P50 / P95 / P99 / 最长**：${fmt(f.p50Ms, "ms")} / ${fmt(f.p95Ms, "ms")} / ${fmt(f.p99Ms, "ms")} / ${fmt(f.longestMs, "ms")}")
                appendLine("- **卡顿帧 (>16.67ms)**：${f.jankCount} 次（严重卡顿 >50ms：${f.bigJankCount} 次，卡顿率 ${fmt(f.stutterRatioPercent, "%")}）")
                appendLine("- **稳帧指数**：${fmt(f.stabilityScore, "/ 100")}")
            }
        }
    }

    @Synchronized
    fun delete(id: String) {
        check(id != activeId) { "请先结束记录" }
        check(existing(id).delete()) { "无法删除记录" }
        runCatching { removeIndexEntry(id) }
    }

    private fun readIndex(): JSONObject =
        runCatching {
            if (!indexFile.isFile) JSONObject()
            else JSONObject(indexFile.readText(Charsets.UTF_8))
        }.getOrElse { JSONObject() }

    @Synchronized
    private fun updateIndexEntry(id: String, mutate: (JSONObject) -> Unit) {
        val root = readIndex()
        val entry = root.optJSONObject(id) ?: JSONObject()
        mutate(entry)
        root.put(id, entry)
        writeIndex(root)
    }

    @Synchronized
    private fun removeIndexEntry(id: String) {
        val root = readIndex()
        if (root.has(id)) {
            root.remove(id)
            writeIndex(root)
        }
    }

    private fun writeIndex(root: JSONObject) {
        if (!directory.isDirectory) directory.mkdirs()
        val tmp = File(directory, "record-index.json.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        Files.move(tmp.toPath(), indexFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? =
        if (isNull(key) || !has(key)) null else optDouble(key).takeIf { it.isFinite() }

    companion object {
        const val MAX_SAMPLES = 3_600
        fun csvCell(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""
    }
}
