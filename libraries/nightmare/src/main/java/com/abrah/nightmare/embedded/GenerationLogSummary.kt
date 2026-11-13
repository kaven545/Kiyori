package com.abrah.nightmare.embedded

import org.json.JSONObject
import java.util.Locale

internal fun JSONObject.toEntry() = GenerationLogEntry(getLong("sequence"), getString("time"), getString("source"),
    optString("node"), getString("message"), optBoolean("error"), optBoolean("warning"))

/** 从全部事件提取观察值，独立于 UI 搜索/分页；不将后端缓冲区相加伪装成物理内存峰值。 */
internal class GenerationLogSummary {
    private val facts = linkedMapOf<String, String>()
    private var errors = 0
    private var warnings = 0
    private var samples = 0
    private var minAvailable = Long.MAX_VALUE
    private var maxThermal = -1
    private val patterns = listOf(
        "采样阶段（含准备）" to Regex("sampling completed, taking ([0-9.]+)s"),
        "VAE 解码" to Regex("decode_first_stage completed, taking ([0-9.]+)s"),
        "生成阶段" to Regex("generate_image completed in ([0-9.]+)s"),
    )

    fun accept(entry: GenerationLogEntry) {
        if (entry.error) errors++
        if (entry.warning) warnings++
        when (entry.source) {
            "终态" -> facts["结果"] = entry.message.lineSequence().first()
            "耗时" -> Regex("总耗时 (\\d+) ms").find(entry.message)?.let {
                facts["总耗时"] = String.format(Locale.ROOT, "%.2f 秒", it.groupValues[1].toLong() / 1000.0)
            }
            "模型" -> facts["模型"] = entry.message.lineSequence().first()
            "资源" -> runCatching { JSONObject(entry.message) }.getOrNull()?.let {
                val available = it.optLong("systemAvailableBytes", -1)
                if (available >= 0) { samples++; minAvailable = minOf(minAvailable, available) }
                maxThermal = maxOf(maxThermal, it.optInt("thermalStatus", -1))
            }
        }
        if (entry.source == "后端") {
            patterns.forEach { (label, regex) -> regex.find(entry.message)?.let { facts[label] = "${it.groupValues[1]} 秒" } }
            Regex("Upscaling completed in (\\d+) ms: (\\d+x\\d+) -> (\\d+x\\d+)").find(entry.message)?.let {
                facts["超分阶段"] = "${it.groupValues[1]} ms · ${it.groupValues[2]} → ${it.groupValues[3]}（后端中间尺寸）"
            }
        }
        if (entry.source == "节点") Regex("image (\\d+x\\d+)").find(entry.message)?.let { facts["节点输出尺寸"] = it.groupValues[1] }
    }

    fun rows(): List<Pair<String, String>> = buildList {
        add("结果" to (facts["结果"] ?: "未记录终态，可能仍在运行或已中断"))
        facts.filterKeys { it != "结果" }.forEach { (key, value) -> add(key to value) }
        add("诊断标记" to "$errors 条错误 · $warnings 条告警（不等同于任务失败）")
        if (samples > 0) {
            add("系统最低可用内存（采样）" to String.format(Locale.ROOT, "%.2f GiB · %d 次采样", minAvailable / 1073741824.0, samples))
            if (maxThermal >= 0) add("最高系统温控级别（采样）" to "$maxThermal / 6")
        } else add("资源采样" to "此记录无采样，无法判断物理内存峰值与降频")
        add("内存口径" to "后端 VRAM/RAM 是缓冲区分类；阶段数据不能直接相加，界面 PSS 不含独立后端。")
    }
}
