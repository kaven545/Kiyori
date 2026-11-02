package com.kiyori.data.imagegeneration

import org.json.JSONObject

/** 只处理诊断 owner 已脱敏的报告。快照重复不累计，按步骤累计的计时与墙钟时间分别展示。 */
internal class LocalImageLogSummary(report: String) {
    val events: List<JSONObject> = report.lineSequence().mapNotNull { line ->
        val start = line.indexOf('{')
        if (start < 0) null else try { JSONObject(line.substring(start)) } catch (_: org.json.JSONException) { null }
    }.toList()
    val requests: List<String> = events.map { it.optString("request") }.filter { it.isNotBlank() }.distinct().reversed()
    fun request(id: String): LocalImageRequestLog = LocalImageRequestLog(events.filter { it.optString("request") == id })
}

internal class LocalImageRequestLog(val events: List<JSONObject>) {
    val configuration: JSONObject? = events.lastOrNull { it.optString("event") == "local_configuration" }
    val engines: List<JSONObject> = events.filter { it.optString("event") == "local_engine" }.associateBy {
        listOf(it.optLong("operation"), it.optLong("component"), it.optLong("graph"), it.optLong("sampling_step"))
    }.values.toList()
    val samplingSteps: List<Int> = engines.filter { it.optLong("component") == 2L && it.optLong("operation") == 20L }
        .map { it.optInt("sampling_step") }.filter { it > 0 }.distinct().sorted()
    val errors = events.filter { it.optString("event") == "failure" || it.optLong("status") != 0L }
    val completed = events.any { it.optString("event") == "complete" }
    val wallMs = events.filter { it.optString("event") in setOf("complete", "failure", "cancel") }.maxOfOrNull { it.optLong("elapsed_ms") }
    val budget = engines.filter { it.optLong("operation") == 25L }.maxOfOrNull { it.optLong("bytes") } ?: 0
    val resident = engines.filter { it.optLong("operation") == 26L }.maxOfOrNull { it.optLong("bytes") } ?: 0
    val peakRss = engines.maxOfOrNull { it.optLong("peak_rss_bytes") } ?: 0
    fun micros(operation: Long, component: Long? = null, step: Int? = null): Long = engines.filter {
        it.optLong("operation") == operation && (component == null || it.optLong("component") == component) &&
            (step == null || it.optInt("sampling_step") == step)
    }.sumOf { it.optLong("microseconds") }
}
