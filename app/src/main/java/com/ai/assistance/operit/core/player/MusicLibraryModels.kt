package com.ai.assistance.operit.core.player

import org.json.JSONObject

/** 平台身份与临时播放地址分开保存；重新播放时解析原曲，不按名称换源。 */
internal data class MusicTrack(
    val id: String, val source: String, val title: String, val artist: String = "",
    val album: String = "", val cover: String = "", val duration: Double = 0.0,
    val localUri: String = "", val info: String = "{}",
) {
    val key get() = "$source:$id"
    fun json(): JSONObject = JSONObject().put("id", id).put("source", source).put("title", title)
        .put("artist", artist).put("album", album).put("cover", cover).put("duration", duration)
        .put("localUri", localUri).put("info", JSONObject(info))
    companion object {
        fun fromJson(j: JSONObject) = MusicTrack(j.getString("id"), j.getString("source"), j.getString("title"),
            j.optString("artist"), j.optString("album"), j.optString("cover"), j.optDouble("duration", 0.0),
            j.optString("localUri"), j.optJSONObject("info")?.toString() ?: "{}")
    }
}

internal data class MusicSearchPage(val tracks: List<MusicTrack>, val total: Int)
internal data class MusicUserList(val id: String, val name: String, val tracks: List<MusicTrack>)
internal data class MusicLyricLine(val seconds: Double, val text: String)

/** 多时间戳、LRC offset、空行均保留；翻译使用时间身份，不以行号误配。 */
internal fun parseMusicLrc(text: String): List<MusicLyricLine> {
    val offset = Regex("\\[offset:([+-]?\\d+)]", RegexOption.IGNORE_CASE).find(text)
        ?.groupValues?.get(1)?.toDoubleOrNull()?.div(1000.0) ?: 0.0
    val stamp = Regex("\\[(\\d+):(\\d{1,2}(?:[.:]\\d+)?)\\]")
    return text.lineSequence().flatMap { line ->
        val body = line.replace(stamp, "").trim()
        stamp.findAll(line).mapNotNull { match ->
            val seconds = match.groupValues[2].replace(':', '.').toDoubleOrNull() ?: return@mapNotNull null
            if (seconds >= 60) null else MusicLyricLine((match.groupValues[1].toDouble() * 60 + seconds + offset).coerceAtLeast(0.0), body)
        }
    }.sortedBy { it.seconds }.toList()
}

internal val MUSIC_PLATFORMS = linkedMapOf("wy" to "网易云", "tx" to "QQ 音乐", "kg" to "酷狗", "kw" to "酷我", "mg" to "咪咕")

internal fun musicFileName(value: String): String = value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
    .trim().trim('.').take(100).ifBlank { "音乐" }

/** 只接受完整 ID 或网易云歌单链接，避免把分享文本中的日期、账号误认成歌单。 */
internal fun musicPlaylistId(input: String): String? {
    val value = input.trim()
    if (value.matches(Regex("[1-9]\\d{2,19}"))) return value
    val link = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE).find(value)?.value ?: return null
    val uri = runCatching { java.net.URI(link) }.getOrNull() ?: return null
    if (uri.host?.lowercase() !in setOf("music.163.com", "y.music.163.com")) return null
    val target = uri.rawFragment?.takeIf { it.startsWith("/playlist?") } ?: (uri.rawPath + "?" + uri.rawQuery.orEmpty())
    if (!target.startsWith("/playlist?") && !target.startsWith("/m/playlist?")) return null
    return Regex("(?:[?&])id=([1-9]\\d{2,19})(?:&|$)").find(target)?.groupValues?.get(1)
}
