package com.ai.assistance.operit.core.player

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadStatus
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadTaskRecord
import org.json.JSONObject
import java.net.URI

/** 精确位置关联，不用同名文件猜歌曲；路径大小写在 Android 上有意义。 */
internal fun musicLocationKey(location: String): String = runCatching {
    if (location.startsWith("/")) URI("file", "", location, null).normalize().toString()
    else URI(location).let { if (it.scheme == "file" && it.host.isNullOrBlank()) URI("file", "", it.path, null).normalize().toString() else it.normalize().toString() }
}.getOrDefault(location)

internal fun musicDownloadTrack(task: BrowserDownloadTaskRecord): MusicTrack? = task.musicOptions?.let {
    runCatching { MusicDownloadOptions.fromJson(JSONObject(it)).track }.getOrNull()
}

internal fun musicDownloadLocation(task: BrowserDownloadTaskRecord): String? =
    task.destinationUri?.takeIf { it.startsWith("content:") }
        ?: task.destinationPath.takeIf { it.startsWith("/") }?.let { URI("file", "", it, null).toString() }

internal fun musicLocalFile(uri: String, name: String): MusicTrack {
    val id = runCatching { URI(uri).takeIf { it.scheme == "file" }?.path }.getOrNull() ?: uri
    return MusicTrack(id, "local", name.substringBeforeLast('.', name), localUri = uri)
}

/** 原曲来自创建下载时冻结的快照，关闭标签写入也能准确展示；播放始终保留本地 URI。 */
internal fun projectDownloadedMusic(local: MusicTrack, original: MusicTrack): MusicTrack = local.copy(
    title = original.title, artist = original.artist, album = original.album,
    cover = local.cover.ifBlank { original.cover },
    duration = local.duration.takeIf { it > 0 } ?: original.duration,
    info = JSONObject(local.info).apply {
        if (!has("localBase")) put("localBase", local.json())
        put("downloadTrack", original.json())
    }.toString(),
)

internal fun musicCompletedDownloads(tasks: List<BrowserDownloadTaskRecord>): Map<String, MusicTrack> = buildMap {
    tasks.filter { it.status == BrowserDownloadStatus.COMPLETED }.sortedBy { it.completedAt ?: it.updatedAt }.forEach { task ->
        val track = musicDownloadTrack(task) ?: return@forEach
        // SAF 的 destinationPath 可能是旧暂存位置；一旦存在文档 URI 就只认最终 URI。
        val location = musicDownloadLocation(task) ?: return@forEach
        put(musicLocationKey(location), track)
    }
}

internal fun musicLocalSearch(track: MusicTrack, query: String): Boolean {
    val term = query.trim()
    return term.isEmpty() || listOf(track.title, track.artist, track.album,
        runCatching { URI(track.localUri).path?.substringAfterLast('/') }.getOrNull().orEmpty())
        .any { it.contains(term, ignoreCase = true) }
}
