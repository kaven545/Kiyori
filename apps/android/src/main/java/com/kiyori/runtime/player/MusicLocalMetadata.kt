package com.kiyori.runtime.player

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class MusicLocalDetails(val track: MusicTrack, val lyrics: Pair<String, String> = "" to "",
    val online: MusicTrack? = null, val message: String = "", val loading: Boolean = false)

private val musicArtworkLock = Any()

/**
 * 本地音频标签与封面路径的有界内存缓存：
 * 按 `(localUri, fileStamp)` 复用已解析结果，避免列表快速滚动、切前后台或关闭设置后
 * 反复创建 `MediaMetadataRetriever` 与扫描 `music-artwork` 目录。
 */
internal class MusicLocalMetadataCache(
    private val maxTagEntries: Int = 512,
    private val maxArtworkEntries: Int = 256,
) {
    private data class TagEntry(val stamp: String, val details: MusicLocalDetails)
    private data class ArtworkEntry(val stamp: String, val artworkUri: String)

    private val tags = object : LinkedHashMap<String, TagEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TagEntry>?): Boolean =
            size > maxTagEntries
    }
    private val artworks = object : LinkedHashMap<String, ArtworkEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArtworkEntry>?): Boolean =
            size > maxArtworkEntries
    }

    @Synchronized
    fun getTags(key: String, stamp: String): MusicLocalDetails? {
        val entry = tags[key] ?: return null
        if (entry.stamp == stamp) return entry.details
        tags.remove(key)
        return null
    }

    @Synchronized
    fun putTags(key: String, stamp: String, details: MusicLocalDetails) {
        tags[key] = TagEntry(stamp, details)
    }

    @Synchronized
    fun getArtwork(key: String, stamp: String): String? {
        val entry = artworks[key] ?: return null
        if (entry.stamp == stamp) return entry.artworkUri
        artworks.remove(key)
        return null
    }

    @Synchronized
    fun putArtwork(key: String, stamp: String, artworkUri: String) {
        artworks[key] = ArtworkEntry(stamp, artworkUri)
    }

    @Synchronized
    fun clear() {
        tags.clear()
        artworks.clear()
    }

    @Synchronized
    fun tagCount(): Int = tags.size

    @Synchronized
    fun artworkCount(): Int = artworks.size
}

private val sharedLocalMetadataCache = MusicLocalMetadataCache()

private fun resolveLocalAudioStamp(context: Context, uri: Uri): String? = when (uri.scheme) {
    "file" -> uri.path?.let { path ->
        val file = File(path)
        if (file.isFile) "${file.length()}:${file.lastModified()}" else null
    }
    "content" -> runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.SIZE, android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val size = if (!cursor.isNull(0)) cursor.getLong(0) else -1L
                val mtime = if (cursor.columnCount > 1 && !cursor.isNull(1)) cursor.getLong(1) else -1L
                if (size >= 0L || mtime >= 0L) "$size:$mtime" else null
            } else null
        }
    }.getOrNull()
    else -> null
}

private fun isCachedArtworkStillPresent(artworkUri: String): Boolean {
    if (artworkUri.isEmpty()) return true
    val parsed = Uri.parse(artworkUri)
    return parsed.scheme != "file" || parsed.path?.let { File(it).isFile } == true
}

internal suspend fun musicLocalReadable(context: Context, location: String): Boolean = withContext(Dispatchers.IO) {
    val uri = Uri.parse(location)
    try {
        when (uri.scheme) {
            "file" -> uri.path?.let { File(it).let { file -> file.isFile && file.canRead() } } == true
            "content" -> context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } == true
            else -> false
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
    catch (_: Exception) { false }
}

internal fun musicIdentityText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

/** 不删除 live/remix 等版本信息；标题相同不足以自动关联，需歌手或时长证据且结果唯一。 */
internal fun matchLocalMusic(local: MusicTrack, candidates: List<MusicTrack>): MusicTrack? {
    val title = musicIdentityText(local.title)
    val artist = musicIdentityText(local.artist)
    val parts = local.title.split(" - ").map(::musicIdentityText)
    val scored = candidates.distinctBy { it.key }.mapNotNull { candidate ->
        val candidateTitle = musicIdentityText(candidate.title)
        val candidateArtist = musicIdentityText(candidate.artist)
        val filenameMatch = artist.isEmpty() && parts.size == 2 &&
            ((candidateTitle == parts[0] && candidateArtist == parts[1]) || (candidateTitle == parts[1] && candidateArtist == parts[0]))
        if (candidateTitle != title && !filenameMatch) return@mapNotNull null
        if (artist.isNotEmpty() && artist != candidateArtist) return@mapNotNull null
        val hasDuration = local.duration > 0 && candidate.duration > 0
        val delta = if (hasDuration) abs(local.duration - candidate.duration) else 0.0
        if (hasDuration && delta > 3.0) return@mapNotNull null
        if (artist.isEmpty() && !filenameMatch && !hasDuration) return@mapNotNull null
        candidate to ((if (artist.isNotEmpty() || filenameMatch) 100 else 0) + if (hasDuration) 30 - delta.toInt() else 0)
    }.sortedByDescending { it.second }
    val best = scored.firstOrNull() ?: return null
    if (scored.size > 1 && best.second - scored[1].second < 10) return null
    return best.first
}

/** 保留本地身份与 URI，仅补充缺失资料。 */
internal fun mergeLocalMusic(local: MusicTrack, online: MusicTrack): MusicTrack = local.copy(
    title = if (local.artist.isBlank()) online.title else local.title,
    artist = local.artist.ifBlank { online.artist }, album = local.album.ifBlank { online.album },
    cover = local.cover.ifBlank { online.cover }, duration = local.duration.takeIf { it > 0 } ?: online.duration,
)

/** 列表只读取标签和内嵌封面，不读取整份歌词，也不触发在线匹配。 */
internal suspend fun readLocalMusicTags(context: Context, original: MusicTrack, artwork: Boolean = true): MusicLocalDetails = withContext(Dispatchers.IO) {
    val uri = Uri.parse(original.localUri)
    require(uri.scheme in setOf("file", "content")) { "本地音乐地址无效" }
    val stamp = resolveLocalAudioStamp(context, uri)
    val tagCacheKey = "${original.localUri}|artwork=$artwork"
    if (stamp != null) {
        sharedLocalMetadataCache.getTags(tagCacheKey, stamp)?.let { cached ->
            if (!artwork || isCachedArtworkStillPresent(cached.track.cover)) {
                return@withContext cached.copy(
                    track = original.copy(
                        title = cached.track.title.ifBlank { original.title },
                        artist = cached.track.artist.ifBlank { original.artist },
                        album = cached.track.album.ifBlank { original.album },
                        cover = cached.track.cover.ifBlank { original.cover },
                        duration = cached.track.duration.takeIf { it > 0 } ?: original.duration,
                    ),
                )
            }
        }
    }
    var track = original
    val warnings = mutableListOf<String>()
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        fun tag(key: Int) = retriever.extractMetadata(key).orEmpty().trim()
        var cover = original.cover
        if (artwork) {
            val cachedCover = if (stamp != null) {
                sharedLocalMetadataCache.getArtwork(original.localUri, stamp)
                    ?.takeIf(::isCachedArtworkStillPresent)
            } else null
            if (cachedCover != null) {
                if (cachedCover.isNotBlank()) cover = cachedCover
            } else {
                val pictureBytes = retriever.embeddedPicture?.takeIf { it.size <= 8 * 1024 * 1024 }
                if (pictureBytes != null) {
                    // 多个可见歌曲可共享同一专辑；仅在写入新文件时执行目录容量修剪，命中已有文件零目录扫描。
                    synchronized(musicArtworkLock) {
                        val directory = File(context.cacheDir, "music-artwork").apply { mkdirs() }
                        val key = MessageDigest.getInstance("SHA-256").digest(pictureBytes).joinToString("") { "%02x".format(it) }
                        val file = File(directory, "$key.image")
                        val createdNewFile = !file.isFile
                        if (createdNewFile) file.writeBytes(pictureBytes)
                        file.setLastModified(System.currentTimeMillis())
                        if (createdNewFile) {
                            var retainedBytes = 0L
                            directory.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEachIndexed { index, item ->
                                retainedBytes += item.length()
                                if (index >= 100 || retainedBytes > 32L * 1024 * 1024) item.delete()
                            }
                        }
                        cover = Uri.fromFile(file).toString()
                    }
                    if (stamp != null) sharedLocalMetadataCache.putArtwork(original.localUri, stamp, cover)
                } else if (stamp != null) {
                    sharedLocalMetadataCache.putArtwork(original.localUri, stamp, "")
                }
            }
        }
        track = original.copy(title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE).ifBlank { original.title },
            artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifBlank { original.artist },
            album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).ifBlank { original.album }, cover = cover,
            duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION).toDoubleOrNull()?.div(1000) ?: original.duration)
    } catch (_: Exception) { warnings += "部分本地标签无法读取" }
    finally { try { retriever.release() } catch (_: Exception) { warnings += "标签读取器释放失败" } }
    val details = MusicLocalDetails(track, message = warnings.joinToString("；"))
    if (stamp != null && warnings.isEmpty()) {
        sharedLocalMetadataCache.putTags(tagCacheKey, stamp, details)
    }
    details
}

/** 轻量解析本地内嵌封面 URI（优先命中内存缓存），供列表封面与详情页氛围色板共用。 */
internal suspend fun resolveLocalMusicArtworkUri(context: Context, localUri: String): String = withContext(Dispatchers.IO) {
    if (!localUri.startsWith("file:") && !localUri.startsWith("content:")) return@withContext ""
    val uri = Uri.parse(localUri)
    val stamp = resolveLocalAudioStamp(context, uri)
    if (stamp != null) {
        val cached = sharedLocalMetadataCache.getArtwork(localUri, stamp)
        if (cached != null && isCachedArtworkStillPresent(cached)) return@withContext cached
    }
    readLocalMusicTags(context, musicLocalFile(localUri, ""), artwork = true).track.cover
}

internal suspend fun readLocalMusic(context: Context, input: MusicTrack): MusicLocalDetails = withContext(Dispatchers.IO) {
    val original = JSONObject(input.info).optJSONObject("localBase")?.let(MusicTrack::fromJson) ?: input
    val uri = Uri.parse(original.localUri)
    val downloaded = BrowserDownloadManager.getInstance(context).musicDownloadForUri(original.localUri)
    val known = downloaded?.let(::musicDownloadTrack)
        ?: JSONObject(input.info).optJSONObject("downloadTrack")?.let(MusicTrack::fromJson)
    val tags = readLocalMusicTags(context, original)
    var track = tags.track
    val warnings = mutableListOf<String>().apply { if (tags.message.isNotBlank()) add(tags.message) }
    var embedded = ""
    try { context.contentResolver.openInputStream(uri)?.use { embedded = readMusicEmbeddedLyrics(it) } }
    catch (_: Exception) { warnings += "内嵌歌词无法读取" }
    var sidecar = ""
    try {
        val location = downloaded?.musicLyricLocation
        val lyricUri = when {
            !location.isNullOrBlank() -> if (location.startsWith("content:")) Uri.parse(location) else Uri.fromFile(File(location))
            uri.scheme == "file" -> File(requireNotNull(uri.path)).let { File(it.parentFile, it.nameWithoutExtension + ".lrc") }.takeIf { it.isFile }?.let(Uri::fromFile)
            android.provider.DocumentsContract.isTreeUri(uri) -> DocumentFile.fromSingleUri(context, uri)?.let { audio ->
                val tree = android.provider.DocumentsContract.getTreeDocumentId(uri)
                val id = android.provider.DocumentsContract.getDocumentId(uri)
                val parent = id.substringBeforeLast('/', "")
                if (parent.isNotBlank() && parent.startsWith(tree)) {
                    val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(uri, parent)
                    val wanted = audio.name.orEmpty().substringBeforeLast('.') + ".lrc"
                    context.contentResolver.query(children, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
                        var found: Uri? = null
                        while (cursor.moveToNext()) if (cursor.getString(1).equals(wanted, true)) {
                            found = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, cursor.getString(0)); break
                        }
                        found
                    }
                } else null
            }
            else -> null
        }
        if (lyricUri != null) context.contentResolver.openInputStream(lyricUri)?.use { sidecar = it.readBytesBounded(1024 * 1024).toString(Charsets.UTF_8).removePrefix("\uFEFF") }
    } catch (_: Exception) { warnings += "同目录歌词暂不可访问" }
    track = track.copy(info = JSONObject(track.info).put("localBase", original.json()).toString())
    MusicLocalDetails(track, (sidecar.ifBlank { embedded }) to "", known, warnings.joinToString("；"))
}
