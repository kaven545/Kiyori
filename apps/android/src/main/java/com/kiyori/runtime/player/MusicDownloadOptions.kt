package com.kiyori.runtime.player

import com.kiyori.platform.storage.FileNameBounds
import java.util.Locale
import kotlin.math.roundToLong
import org.json.JSONObject

/** 在任务创建时冻结；修改设置不改变排队中、重试中任务的输出内容。 */
internal data class MusicDownloadOptions(
    val track: MusicTrack,
    val tags: Boolean,
    val alias: Boolean,
    val lyricFile: Boolean,
    val romanized: Boolean,
    val embeddedLyrics: Boolean,
    val cover: Boolean,
    val translation: Boolean,
    /** 任务创建时冻结的音质，避免重试时读取后来改变的全局设置。 */
    val quality: String = "320k",
) {
    val rewritesAudio get() = tags || embeddedLyrics || cover
    fun json(): JSONObject = JSONObject().put("track", track.json()).put("quality", quality).put("tags", tags).put("alias", alias)
        .put("lyricFile", lyricFile).put("romanized", romanized).put("embeddedLyrics", embeddedLyrics)
        .put("cover", cover).put("translation", translation)
    companion object {
        fun fromJson(j: JSONObject) = MusicDownloadOptions(MusicTrack.fromJson(j.getJSONObject("track")),
            j.getBoolean("tags"), j.getBoolean("alias"), j.getBoolean("lyricFile"), j.getBoolean("romanized"),
            j.getBoolean("embeddedLyrics"), j.getBoolean("cover"), j.optBoolean("translation", true), j.optString("quality", "320k"))
        fun capture(track: MusicTrack, settings: JSONObject, quality: String = settings.optString("download.quality", settings.optString("player.quality", "320k"))) = MusicDownloadOptions(track,
            settings.optBoolean("download.tags", true), settings.optBoolean("download.alias", false),
            settings.optBoolean("download.lyric", false), settings.optBoolean("download.romanized", false),
            settings.optBoolean("download.embedded", true), settings.optBoolean("download.cover", true),
            settings.optBoolean("lyric.translation", true), quality)
    }
}

internal data class MusicLyrics(val original: String, val translation: String = "", val romanized: String = "")

/** 对齐时间戳，不按行号拼接翻译/罗马音；无时间戳的歌词原文仍可下载。 */
internal fun mergeMusicLyrics(lyrics: MusicLyrics, translation: Boolean, romanized: Boolean): String {
    val original = parseMusicLrc(lyrics.original)
    if (original.isEmpty()) return lyrics.original.trim()
    val translated = if (translation) parseMusicLrc(lyrics.translation).groupBy { (it.seconds * 100).roundToLong() } else emptyMap()
    val roma = if (romanized) parseMusicLrc(lyrics.romanized).groupBy { (it.seconds * 100).roundToLong() } else emptyMap()
    // 一个时间点只合并一次。双语原文或重复导入的 LRC 不应使译文按原文行数倍增。
    return original.groupBy { (it.seconds * 100).roundToLong() }.entries.joinToString("\n") { (tick, lines) ->
        val stamp = String.format(Locale.ROOT, "[%02d:%02d.%02d]", tick / 6000, tick / 100 % 60, tick % 100)
        val texts = linkedSetOf<String>()
        lines.mapTo(texts) { it.text }
        translated[tick].orEmpty().mapTo(texts) { it.text }
        roma[tick].orEmpty().mapTo(texts) { it.text }
        texts.joinToString("\n") { stamp + it }
    }
}

internal fun musicDownloadTitle(options: MusicDownloadOptions): String {
    val alias = JSONObject(options.track.info).optString("alias").trim()
    return if (options.tags && options.alias && alias.isNotBlank()) "${options.track.title} ($alias)" else options.track.title
}

internal fun musicDownloadBaseName(track: MusicTrack, format: String): String = musicFileName(when (format) {
    "artist-title" -> "${track.artist} - ${track.title}"
    "title" -> track.title
    else -> "${track.title} - ${track.artist}"
})

internal fun musicPairedFileName(name: String, unavailable: (String) -> Boolean): String {
    for (index in 0..9999) {
        val suffix = if (index == 0) "" else " ($index)"
        // 即使音频没有扩展名，也要为同名 .lrc 留足字节。
        val audio = FileNameBounds.fit(name, suffix, FileNameBounds.COMPONENT_BYTES - 4, 180)
        val base = audio.substringBeforeLast('.', audio)
        if (!unavailable(audio) && !unavailable("$base.lrc")) return audio
    }
    error("同名文件过多，请更换下载目录或文件命名")
}

/** FFmetadata 的换行和保留字符必须转义，不能将远端标签解释为新的字段。 */
internal fun musicFfmetadata(fields: Map<String, String>): String = ";FFMETADATA1\n" + fields.entries.joinToString("\n") { (key, value) ->
    key + "=" + value.replace("\\", "\\\\").replace("=", "\\=").replace(";", "\\;").replace("#", "\\#")
        .replace("\r", "").replace("\n", "\\\n")
} + "\n"
