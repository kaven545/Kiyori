package com.ai.assistance.operit.core.player

import android.content.Context
import android.graphics.BitmapFactory
import com.ai.assistance.operit.core.ffmpeg.runtime.FFmpegRuntimeClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.io.IOException

internal data class MusicDownloadOutput(val audio: File, val lyrics: String?)

/** 由唯一下载 owner 调用；临时重封装不修改原始分片，失败或取消仍可重试。 */
internal object MusicDownloadProcessor {
    private val metadataWrites = Mutex()

    suspend fun prepare(context: Context, input: File, directory: File, options: MusicDownloadOptions): MusicDownloadOutput = metadataWrites.withLock {
        var lyrics: String? = null
        if (options.lyricFile || options.embeddedLyrics) {
            lyrics = try {
                mergeMusicLyrics(MusicCatalogApi.downloadLyrics(options.track), options.translation, options.romanized)
                    .takeIf(String::isNotBlank) ?: throw IOException("歌曲没有可用歌词")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { throw IOException("下载附加选项失败：无法获取歌词；原始音频分片已保留，可重试") }
        }
        if (!options.rewritesAudio) return@withLock MusicDownloadOutput(input, lyrics.takeIf { options.lyricFile })
        try {
            val runtime = FFmpegRuntimeClient.getInstance(context)
            val probe = runtime.probeMedia(input.absolutePath)
            check(probe.succeeded)
            val media = checkNotNull(probe.result.mediaInformation)
            check(media.streams.any { it.type == "audio" })
            val formats = media.format.orEmpty().split(',')
            val format = when {
                "mp3" in formats -> "mp3"
                "flac" in formats -> "flac"
                "m4a" in formats || "mov" in formats || "mp4" in formats -> "mp4"
                "ogg" in formats -> "ogg"
                "wav" in formats -> "wav"
                else -> throw IOException("当前音频容器不支持所选标签写入，请关闭附加选项后重新下载")
            }
            if ((options.cover || options.embeddedLyrics) && format == "wav") throw IOException("WAV 不支持此封面或内嵌歌词写入方式，请关闭对应选项后重新下载")
            val fields = linkedMapOf<String, String>()
            if (options.tags) {
                fields["title"] = musicDownloadTitle(options)
                fields["artist"] = options.track.artist
                fields["album"] = options.track.album
            }
            if (options.embeddedLyrics) fields["lyrics"] = checkNotNull(lyrics)
            val cover = if (options.cover) {
                check(options.track.cover.isNotBlank())
                File(directory, "cover").also { file ->
                    file.writeBytes(MusicHttp.bytes(Request.Builder().url(options.track.cover).build(), 8 * 1024 * 1024))
                }
            } else if (format == "ogg" && media.streams.any { it.type == "video" }) {
                // FFmpeg 将 Ogg 已有封面投影成视频流；直接映射会被 Ogg muxer 拒绝。
                // 在不更新封面时提取原图，再按同一 PICTURE 块写回，保留已有封面。
                File(directory, "existing-cover.image").also { file ->
                    check(runtime.executeArguments(listOf("-nostdin", "-y", "-i", input.absolutePath,
                        "-map", "0:v:0", "-c:v", "copy", "-frames:v", "1", "-f", "image2", file.absolutePath)).succeeded)
                }
            } else null
            // Ogg/Vorbis 和 Opus 用 METADATA_BLOCK_PICTURE，不能当作视频流混入容器。
            if (cover != null && format == "ogg") fields["METADATA_BLOCK_PICTURE"] = musicPictureBlock(cover)
            val metadata = File(directory, "tags.ffmeta").apply { writeText(musicFfmetadata(fields), Charsets.UTF_8) }
            val output = File(directory, "tagged.audio")
            val arguments = mutableListOf("-nostdin", "-y", "-i", input.absolutePath, "-f", "ffmetadata", "-i", metadata.absolutePath)
            if (cover != null && format != "ogg") arguments += listOf("-i", cover.absolutePath)
            // FFmpeg 元数据合并保留先出现的值；新标签必须在前，旧字段随后补齐。
            // Ogg/Opus 从音频流读取标签，也要显式覆盖流级旧标题。
            arguments += listOf("-map", "0:a", "-map_metadata", "1", "-map_metadata", "0",
                "-map_metadata:s:a", "1:g", "-map_metadata:s:a", "0:s:a", "-c:a", "copy")
            if (cover != null && format != "ogg") arguments += listOf("-map", "2:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic")
            else if (cover == null) arguments += listOf("-map", "0:v?", "-c:v", "copy")
            if (format == "mp3") arguments += listOf("-id3v2_version", "3")
            arguments += listOf("-f", format, output.absolutePath)
            check(runtime.executeArguments(arguments).succeeded && output.length() > 0)
            currentCoroutineContext().ensureActive()
            MusicDownloadOutput(output, lyrics.takeIf { options.lyricFile })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: IOException) { throw error }
        catch (_: Exception) { throw IOException("下载附加选项失败：标签、内嵌歌词或封面写入未完成；原始分片已保留，可重试") }
    }

    private fun musicPictureBlock(file: File): String {
        val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, dimensions)
        require(dimensions.outWidth in 1..10000 && dimensions.outHeight in 1..10000)
        val mime = dimensions.outMimeType.orEmpty().toByteArray(Charsets.US_ASCII)
        val bytes = file.readBytes()
        val buffer = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(buffer).use { data ->
            data.writeInt(3); data.writeInt(mime.size); data.write(mime); data.writeInt(0)
            data.writeInt(dimensions.outWidth); data.writeInt(dimensions.outHeight); data.writeInt(24); data.writeInt(0)
            data.writeInt(bytes.size); data.write(bytes)
        }
        return android.util.Base64.encodeToString(buffer.toByteArray(), android.util.Base64.NO_WRAP)
    }
}
