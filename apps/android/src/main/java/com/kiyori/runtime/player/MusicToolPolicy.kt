package com.kiyori.runtime.player

import java.util.UUID
import org.json.JSONObject

/** 工具错误只使用受控文案；网络、脚本及 URI 异常不得穿透到对话或审计。 */
internal class MusicToolException(val code: String, override val message: String) : IllegalArgumentException(message)

internal fun musicToolCheck(condition: Boolean, code: String, message: String) {
    if (!condition) throw MusicToolException(code, message)
}

/** 由 MusicWorkspace 持有的短期引用表，不是第二份曲库。失效必须重新查询，不能按名字猜歌。 */
internal class MusicToolReferences(
    private val capacity: Int = 256,
    private val lifetimeNanos: Long = 30L * 60 * 1_000_000_000,
    private val now: () -> Long = System::nanoTime,
) {
    private data class Entry(val track: MusicTrack, val created: Long, val cost: Int)
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    fun put(track: MusicTrack): String {
        prune()
        val cost = track.json().toString().length
        // 一页最多 50 首，连同 current_track 必须能同时驻留，不能返回已被本页挤出的引用。
        musicToolCheck(cost <= 32_768, "TRACK_METADATA_TOO_LARGE", "平台歌曲资料过大，无法建立工具引用")
        val existing = entries.entries.firstOrNull { it.value.track == track }?.key
        if (existing != null) { entries[existing]; return existing }
        while (entries.isNotEmpty() && entries.values.sumOf { it.cost } + cost > 2_097_152) entries.remove(entries.keys.first())
        val ref = UUID.randomUUID().toString()
        entries[ref] = Entry(track, now(), cost)
        while (entries.size > capacity) entries.remove(entries.keys.first())
        return ref
    }
    fun get(ref: String): MusicTrack {
        prune()
        return entries[ref]?.track ?: throw MusicToolException("STALE_TRACK_REF", "歌曲引用已失效，请重新搜索或读取曲库/队列后使用返回的 track_ref")
    }
    private fun prune() { val time = now(); entries.entries.removeAll { time - it.value.created >= lifetimeNanos } }
}

/** 歌单/专辑/歌手目录条目的短期有界引用表，供 AI 展开详情列表。 */
internal class MusicToolCatalogReferences(
    private val capacity: Int = 256,
    private val lifetimeNanos: Long = 30L * 60 * 1_000_000_000,
    private val now: () -> Long = System::nanoTime,
) {
    private data class Entry(val item: MusicCatalogEntry, val created: Long)
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    fun put(item: MusicCatalogEntry): String {
        prune()
        val existing = entries.entries.firstOrNull { it.value.item == item }?.key
        if (existing != null) { entries[existing]; return existing }
        val ref = UUID.randomUUID().toString()
        entries[ref] = Entry(item, now())
        while (entries.size > capacity) entries.remove(entries.keys.first())
        return ref
    }
    fun get(ref: String): MusicCatalogEntry {
        prune()
        return entries[ref]?.item ?: throw MusicToolException("STALE_CATALOG_REF", "目录引用已失效，请重新搜索或浏览发现页获取 catalog_ref")
    }
    private fun prune() { val time = now(); entries.entries.removeAll { time - it.value.created >= lifetimeNanos } }
}

internal fun musicToolCatalogEntry(entry: MusicCatalogEntry, ref: String): JSONObject = JSONObject()
    .put("catalog_ref", ref)
    .put("platform", entry.source)
    .put("type", entry.type.name.lowercase())
    .put("id", entry.id)
    .put("title", MusicCatalogApi.clean(entry.title))
    .put("subtitle", MusicCatalogApi.clean(entry.subtitle))

/** 分页绑定歌词快照，避免每页联网或跨页拼接两个版本；整体预算而非截断原文。 */
internal class MusicToolLyrics(
    private val budget: Int = 2_097_152,
    private val now: () -> Long = System::nanoTime,
) {
    data class Snapshot(val track: MusicTrack, val original: String, val translation: String, val romanized: String = "", val created: Long)
    private val snapshots = LinkedHashMap<String, Snapshot>()
    fun put(track: MusicTrack, lyrics: Pair<String, String>): String = put(track, MusicLyrics(lyrics.first, lyrics.second))
    fun put(track: MusicTrack, lyrics: MusicLyrics): String {
        val total = lyrics.original.length.toLong() + lyrics.translation.length + lyrics.romanized.length
        musicToolCheck(total <= budget, "LYRICS_TOO_LARGE", "歌词超过快照容量，未截断原文；请在音乐页面查看")
        prune()
        while (snapshots.size >= 8 || snapshots.values.sumOf { it.original.length + it.translation.length + it.romanized.length }.toLong() + total > budget) {
            snapshots.remove(snapshots.keys.first())
        }
        val ref = UUID.randomUUID().toString()
        snapshots[ref] = Snapshot(track, lyrics.original, lyrics.translation, lyrics.romanized, now())
        return ref
    }
    fun get(ref: String): Snapshot {
        prune()
        return snapshots[ref] ?: throw MusicToolException("STALE_LYRIC_REF", "歌词快照已过期，请使用 track_ref 从 offset=0 重新读取")
    }
    private fun prune() { val time = now(); snapshots.entries.removeAll { time - it.value.created >= 5L * 60 * 1_000_000_000 } }
}

internal fun musicToolInt(input: JSONObject, key: String, default: Int, range: IntRange): Int {
    if (!input.has(key)) return default
    val number = input.opt(key) as? Number
    val value = number?.toDouble()
    musicToolCheck(value != null && value.isFinite() && value % 1.0 == 0.0 && value >= range.first && value <= range.last,
        "INVALID_ARGUMENT", "$key 必须是 ${range.first}..${range.last} 的整数")
    return number!!.toInt()
}

internal fun musicToolString(input: JSONObject, key: String, default: String? = null): String {
    if (!input.has(key) && default != null) return default
    val value = input.opt(key) as? String
    musicToolCheck(value != null && value.isNotBlank() && value.length <= 200,
        "INVALID_ARGUMENT", "$key 必须是 1..200 个字符的字符串")
    return value!!.trim()
}

internal fun musicToolTrack(track: MusicTrack, ref: String): JSONObject = JSONObject()
    .put("track_ref", ref).put("platform", track.source).put("id", if (track.localUri.isBlank()) track.id else JSONObject.NULL)
    .put("title", track.title).put("artist", track.artist).put("album", track.album)
    .put("duration_ms", (track.duration.coerceAtLeast(0.0) * 1000).toLong())
    .put("local", track.localUri.isNotBlank())

/** 以字符偏移分页原文；不截断全文，也不在 UTF-16 代理对中间断开。 */
internal fun musicToolLyricPage(text: String, offset: Int, limit: Int): JSONObject {
    musicToolCheck(offset in 0..text.length, "INVALID_ARGUMENT", "offset 超出歌词长度")
    musicToolCheck(offset == 0 || offset == text.length || !Character.isLowSurrogate(text[offset]) || !Character.isHighSurrogate(text[offset - 1]),
        "INVALID_ARGUMENT", "offset 必须使用上次返回的 next_offset")
    var end = minOf(text.length.toLong(), offset.toLong() + limit).toInt()
    if (end < text.length && end > offset && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
    return JSONObject().put("text", text.substring(offset, end)).put("offset", offset).put("total_chars", text.length)
        .put("next_offset", if (end < text.length) end else JSONObject.NULL).put("complete", end == text.length)
}

internal fun musicToolEntryIndex(queue: List<PlayerMediaRequest>, entryId: String): Int {
    val index = queue.indexOfFirst { it.requestId == entryId }
    musicToolCheck(index >= 0, "STALE_QUEUE_ENTRY", "队列条目已改变，请重新读取 queue")
    return index
}

internal fun musicToolStatus(state: PlayerSessionState, music: MusicPlaybackState): JSONObject {
    val current = music.queue.getOrNull(music.index)
    val projection = projectMusicSystem(state, music)
    val status = when {
        current == null -> "stopped"
        music.error != null || (projection.ownsRuntime && state.error != null) -> "error"
        music.resolving -> "resolving"
        music.ended -> "ended"
        music.suspended || !projection.ownsRuntime -> "suspended"
        state.loading || state.buffering -> "buffering"
        state.paused -> "paused"
        else -> "playing"
    }
    // 不输出 mpv 原始错误（可能含媒体 URL）；错误类别与恢复动作足以让 AI 安全继续。
    return JSONObject().put("state", status).put("entry_id", current?.requestId ?: JSONObject.NULL)
        .put("queue_size", music.queue.size).put("queue_index", if (current != null) music.index else JSONObject.NULL)
        .put("position_ms", projection.positionMillis).put("duration_ms", projection.metadata.durationMillis)
        .put("volume", music.volume).put("repeat", music.repeat.name.lowercase())
        .put("requested_quality", music.requestedQuality ?: JSONObject.NULL)
        .put("error", if (status == "error") "PLAYBACK_FAILED：请检查音乐页面中的音源、所选音质及网络后显式重试" else JSONObject.NULL)
        .put("can_seek", projection.controls.canSeek).put("owns_audio_runtime", projection.ownsRuntime)
        .put("can_resume", current != null && !music.resolving)
        .put("can_next", current != null && (music.index < music.queue.lastIndex || music.repeat != MusicRepeatMode.OFF))
        .put("can_previous", current != null && (music.index > 0 || music.repeat != MusicRepeatMode.OFF))
}
