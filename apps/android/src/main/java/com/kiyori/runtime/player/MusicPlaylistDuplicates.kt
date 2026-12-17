package com.kiyori.runtime.player

import java.util.Locale
import org.json.JSONObject

/** 安全解析曲目扩展 JSON，避免本地曲目或异常数据导致界面崩溃。 */
internal fun safeMusicInfoJson(raw: String): JSONObject =
    if (raw.isBlank()) JSONObject()
    else runCatching { JSONObject(raw) }.getOrDefault(JSONObject())

/** 歌单去重分组：保留首条（索引最小），其余条目作为建议清理副本。 */
internal data class MusicDuplicateGroup(
    val normalizedKey: String,
    val title: String,
    val artist: String,
    val tracks: List<MusicTrack>,
) {
    val keep: MusicTrack get() = tracks.first()
    val duplicates: List<MusicTrack> get() = tracks.drop(1)
}

private val duplicateWhitespace = Regex("[\\t-\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")
private val duplicateSeparators = Regex("[\\p{Punct}\\u3000-\\u303F\\uFF00-\\uFFEF]+")

internal fun normalizeMusicDuplicatePart(text: String): String =
    duplicateSeparators.replace(duplicateWhitespace.replace(text.trim().lowercase(Locale.ROOT), ""), "")

/**
 * 扫描歌单/收藏中的重复曲目（参考 kunyin PlaylistDuplicates 并增强跨平台歌手归一）：
 * 当歌名与主歌手归一后一致时归为同一重复组，保留第一首作为主曲目。
 */
internal fun findMusicPlaylistDuplicates(tracks: List<MusicTrack>): List<MusicDuplicateGroup> {
    if (tracks.size < 2) return emptyList()
    val groups = linkedMapOf<String, MutableList<MusicTrack>>()
    tracks.forEach { track ->
        val normTitle = normalizeMusicDuplicatePart(track.title)
        if (normTitle.isEmpty()) return@forEach
        val normArtist = normalizeMusicDuplicatePart(track.artist)
        val key = "$normTitle|$normArtist"
        groups.getOrPut(key) { mutableListOf() }.add(track)
    }
    return groups.entries
        .filter { it.value.size > 1 }
        .map { (key, list) ->
            MusicDuplicateGroup(
                normalizedKey = key,
                title = list.first().title,
                artist = list.first().artist,
                tracks = list,
            )
        }
}

/** 返回去重建议移除的曲目 key 集合（每组保留首首，移除其余副本）。 */
internal fun musicDuplicateRemovableKeys(groups: List<MusicDuplicateGroup>): Set<String> =
    groups.flatMap { group -> group.duplicates.map { it.key } }.toSet()

/**
 * 提取曲目最高可用音质微徽章（HR / SQ / HQ），用于列表行快速辨识无损/高解析资源。
 * 仅展示平台元数据声明的最高档位，不承诺当前音源一定支持，也不触发自动降级。
 */
internal fun musicTrackQualityBadge(track: MusicTrack): String? {
    if (track.localUri.isNotBlank()) {
        val lower = track.localUri.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".flac") || lower.endsWith(".wav") || lower.endsWith(".ape") || lower.endsWith(".alac") -> "SQ"
            else -> null
        }
    }
    val bytes = musicQualityBytes(safeMusicInfoJson(track.info))
    if (bytes.isEmpty()) return null
    return when {
        bytes.keys.any { it in setOf("master", "atmos_plus", "atmos", "hires", "flac24bit") } -> "HR"
        bytes.containsKey("flac") -> "SQ"
        bytes.containsKey("320k") -> "HQ"
        else -> null
    }
}

/** 计算歌曲列表总时长（秒）与可读摘要。 */
internal fun musicTotalDurationSummary(tracks: List<MusicTrack>): String {
    val totalSec = tracks.sumOf { it.duration.coerceAtLeast(0.0) }.toLong()
    if (totalSec <= 0L) return ""
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    return if (hours > 0) "${hours}小时${minutes}分钟" else "${minutes.coerceAtLeast(1)}分钟"
}
