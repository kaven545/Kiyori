package com.ai.assistance.operit.core.player

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

internal data class MusicLocalDetails(val track: MusicTrack, val lyrics: Pair<String, String> = "" to "",
    val online: MusicTrack? = null, val message: String = "", val loading: Boolean = false)

private val musicArtworkLock = Any()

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
    var track = original
    val warnings = mutableListOf<String>()
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        fun tag(key: Int) = retriever.extractMetadata(key).orEmpty().trim()
        var cover = original.cover
        (if (artwork) retriever.embeddedPicture else null)?.takeIf { it.size <= 8 * 1024 * 1024 }?.let { bytes ->
            // 多个可见歌曲可共享同一专辑；串行发布缓存文件，避免读到另一个读取器的半写入内容。
            synchronized(musicArtworkLock) {
            val directory = File(context.cacheDir, "music-artwork").apply { mkdirs() }
            val key = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val file = File(directory, "$key.image")
            if (!file.isFile) file.writeBytes(bytes)
            file.setLastModified(System.currentTimeMillis())
            var retainedBytes = 0L
            directory.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEachIndexed { index, item ->
                retainedBytes += item.length()
                if (index >= 100 || retainedBytes > 32L * 1024 * 1024) item.delete()
            }
            cover = Uri.fromFile(file).toString()
            }
        }
        track = original.copy(title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE).ifBlank { original.title },
            artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifBlank { original.artist },
            album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).ifBlank { original.album }, cover = cover,
            duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION).toDoubleOrNull()?.div(1000) ?: original.duration)
    } catch (_: Exception) { warnings += "部分本地标签无法读取" }
    finally { try { retriever.release() } catch (_: Exception) { warnings += "标签读取器释放失败" } }
    MusicLocalDetails(track, message = warnings.joinToString("；"))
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
