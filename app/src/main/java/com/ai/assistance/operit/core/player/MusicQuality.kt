package com.ai.assistance.operit.core.player

import org.json.JSONArray
import org.json.JSONObject

internal data class MusicQuality(val id: String, val label: String, val bytes: Long?)

internal val musicQualityNames = linkedMapOf("128k" to "标准 · 128 kbps", "320k" to "高品质 · 320 kbps",
    "flac" to "无损 · FLAC", "flac24bit" to "无损 · 24 bit", "hires" to "Hi-Res",
    "atmos" to "杜比全景声", "atmos_plus" to "臻品全景声", "master" to "超清母带")

/** 音源只返回 URL，无法验证编码；展示本次请求档位，不用后改的全局设置冒充当前音质。 */
internal fun musicPlaybackQualityLabel(music: MusicPlaybackState, local: Boolean): String = when {
    music.resolving -> "正在解析音源…"
    local -> "本地音频"
    music.requestedQuality == "128k" -> "标准音质"
    music.requestedQuality == "320k" -> "高品质"
    music.requestedQuality == "flac" -> "无损音质"
    music.requestedQuality == "flac24bit" -> "24 bit 无损"
    else -> musicQualityNames[music.requestedQuality] ?: "音质未知"
}

/** 只投影真实响应中的大小；零或负数均为未知，不能用码率估算冒充文件大小。 */
internal fun musicQualityBytes(info: JSONObject): Map<String, Long> = buildMap {
    val list = info.optJSONArray("qualitys") ?: JSONArray()
    for (i in 0 until list.length()) list.optJSONObject(i)?.let { item ->
        item.optLong("bytes", 0).takeIf { it > 0 }?.let { put(item.optString("type"), it) }
    }
    mapOf("128k" to listOf("l", "lMusic", "m", "mMusic"), "320k" to listOf("h", "hMusic"), "flac" to listOf("sq", "sqMusic"),
        "hires" to listOf("hr", "hrMusic"), "atmos" to listOf("db", "je"), "master" to listOf("jm"))
        .forEach { (id, keys) -> keys.firstNotNullOfOrNull { info.optJSONObject(it)?.optLong("size")?.takeIf { size -> size > 0 } }?.let { put(id, it) } }
    val file = info.optJSONObject("file") ?: JSONObject()
    mapOf("128k" to "size_128mp3", "320k" to "size_320mp3", "flac" to "size_flac", "hires" to "size_hires").forEach { (id, key) -> file.optLong(key).takeIf { it > 0 }?.let { put(id, it) } }
    listOf("master", "atmos", "atmos_plus").forEachIndexed { index, id -> file.optJSONArray("size_new")?.optLong(index)?.takeIf { it > 0 }?.let { put(id, it) } }
    val formats = info.optJSONArray("audioFormats") ?: JSONArray()
    for (i in 0 until formats.length()) formats.optJSONObject(i)?.let { format ->
        val id = mapOf("PQ" to "128k", "HQ" to "320k", "SQ" to "flac", "ZQ24" to "hires")[format.optString("formatType")]
        val size = format.optLong("asize", format.optLong("isize"))
        if (id != null && size > 0) put(id, size)
    }
    Regex("level:\\w+,bitrate:(\\d+),format:\\w+,size:([\\d.]+)([kKmMgG]?)").findAll(info.optString("N_MINFO")).forEach { match ->
        val id = mapOf("128" to "128k", "320" to "320k", "2000" to "flac", "4000" to "hires", "20201" to "atmos", "20501" to "atmos_plus", "20900" to "master")[match.groupValues[1]]
        val factor = when (match.groupValues[3].lowercase()) { "k" -> 1024.0; "m" -> 1048576.0; "g" -> 1073741824.0; else -> 1.0 }
        val bytes = match.groupValues[2].toDoubleOrNull()?.times(factor)?.toLong()
        if (id != null && bytes != null && bytes > 0) put(id, bytes)
    }
}

internal fun musicDownloadQualities(capabilities: JSONObject, source: String, sizes: Map<String, Long>): List<MusicQuality> {
    val platform = capabilities.optJSONObject(source) ?: return emptyList()
    val actions = platform.optJSONArray("actions") ?: return emptyList()
    if ((0 until actions.length()).none { actions.optString(it) == "musicUrl" }) return emptyList()
    val allowed = platform.optJSONArray("qualitys") ?: return emptyList()
    return (0 until allowed.length()).map { allowed.optString(it) }.distinct().filter { it in musicQualityNames }
        .sortedBy { musicQualityNames.keys.indexOf(it) }.map { MusicQuality(it, musicQualityNames.getValue(it), sizes[it]) }
}
