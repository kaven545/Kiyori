package com.kiyori.runtime.player

import com.kiyori.platform.util.prefixWithin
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
        ?.groupValues?.get(1)?.toLongOrNull()?.div(1000.0) ?: 0.0
    val stamp = Regex("\\[(\\d+):(\\d{1,2}(?:[.:]\\d+)?)\\]")
    return text.lineSequence().flatMap { line ->
        val body = line.replace(stamp, "").trim()
        stamp.findAll(line).mapNotNull { match ->
            val seconds = match.groupValues[2].replace(':', '.').toDoubleOrNull() ?: return@mapNotNull null
            val minutes = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val time = minutes * 60.0 + seconds + offset
            if (seconds >= 60 || !time.isFinite() || time >= Long.MAX_VALUE / 100.0) null
            else MusicLyricLine(time.coerceAtLeast(0.0), body)
        }
    }.sortedBy { it.seconds }.toList()
}

internal val MUSIC_PLATFORMS = linkedMapOf("wy" to "网易云", "tx" to "QQ 音乐", "kg" to "酷狗", "kw" to "酷我", "mg" to "咪咕")

internal fun musicFileName(value: String): String = value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
    .trim().trim('.').prefixWithin(100).trimEnd(' ', '.').ifBlank { "音乐" }

/** 保留网易云单平台入口，数字输入与分享链接共用一套完整标识校验。 */
internal fun musicPlaylistId(input: String): String? =
    parseMusicPlaylistInput(input)?.takeIf { it.first == "wy" }?.second

private val playlistDigits = Regex("[1-9][0-9]{2,19}")
private val playlistLink = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)
private val playlistSources = setOf("wy", "tx", "kg", "kw")

/** 路径和查询参数分开解读，防止从 userid、跳转地址、曲目链接或过长数字中截出歌单 ID。 */
internal fun parseMusicPlaylistInput(input: String, preferredSource: String = "wy"): Pair<String, String>? {
    val value = input.trim()
    if (playlistDigits.matches(value)) {
        return (if (preferredSource in playlistSources) preferredSource else "wy") to value
    }
    val link = playlistLink.find(value)?.value?.trimEnd('。', '，', '、', '！', '）', '》', ')', ',', '.', ']') ?: return null
    val uri = try {
        java.net.URI(link)
    } catch (_: java.net.URISyntaxException) {
        return null
    }
    val host = uri.host?.lowercase() ?: return null
    fun matchesHost(domain: String) = host == domain || host.endsWith(".$domain")
    val source = when {
        host == "music.163.com" || host == "y.music.163.com" -> "wy"
        matchesHost("y.qq.com") -> "tx"
        matchesHost("kuwo.cn") -> "kw"
        matchesHost("kugou.com") -> "kg"
        else -> return null
    }

    val route = uri.rawFragment?.takeIf { it.startsWith('/') }
    val path = (route?.substringBefore('?') ?: uri.rawPath.orEmpty()).trimEnd('/')
    val query = route?.substringAfter('?', "") ?: uri.rawQuery.orEmpty()
    val parts = path.split('/')
    val terminal = parts.last().removeSuffix(".html").removeSuffix(".htm")
    val parent = parts.getOrNull(parts.lastIndex - 1)
    val routes = when (source) {
        "tx" -> setOf("playlist", "details")
        "kw" -> setOf("playlist_detail")
        "kg" -> setOf("single", "special")
        else -> emptySet()
    }
    val id = if (parent in routes && playlistDigits.matches(terminal)) {
        terminal
    } else {
        val keys = when (source) {
            "wy" -> if (path == "/playlist" || path == "/m/playlist") setOf("id") else return null
            "tx" -> setOf("disstid")
            "kw" -> setOf("pid")
            else -> setOf("specialid")
        }
        val allowId = terminal in routes || terminal == "playlist" || (source == "tx" && terminal == "playsquare")
        val ids = query.splitToSequence('&').mapNotNull { field ->
            val key = field.substringBefore('=')
            if (key in keys || (key == "id" && allowId)) field.substringAfter('=', "") else null
        }
        ids.distinct().singleOrNull() ?: return null
    }
    val minimum = when (source) { "wy" -> 3; "tx" -> 5; else -> 4 }
    if (id.length < minimum || !playlistDigits.matches(id)) return null
    return source to id
}
