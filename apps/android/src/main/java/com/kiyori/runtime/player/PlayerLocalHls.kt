package com.kiyori.runtime.player

import java.io.File
import java.io.InputStream
import java.net.URI

internal const val PLAYER_LOCAL_HLS_MAX_BYTES = 8 * 1024 * 1024

/** 仅规范化清单中的资源引用，不触碰签名参数、注释或原始离线包。 */
internal fun normalizePlayerLocalHls(content: String, baseUri: String? = null, localFilePaths: Boolean = false): String {
    fun normalize(value: String): String {
        val uri = URI(value)
        val resolved = if (!uri.isAbsolute && baseUri != null) URI(baseUri).resolve(uri) else uri
        return if (resolved.scheme.equals("file", ignoreCase = true) && resolved.rawAuthority == null) {
            // mpv 的 HLS 分片也委托 FFmpeg file 协议；播放和合并均需解码 %20 等转义。
            if (localFilePaths) File(resolved).absolutePath else "file://${resolved.rawPath}"
        } else resolved.toString()
    }
    return content.removePrefix("\uFEFF").lineSequence().joinToString("\n") { raw ->
        val line = raw.trim()
        when {
            line.startsWith("#EXT-X-", ignoreCase = true) ->
                Regex("URI=\"([^\"]+)\"").replace(raw) { match -> "URI=\"${normalize(match.groupValues[1])}\"" }
            line.isNotEmpty() && !line.startsWith('#') -> normalize(line)
            else -> raw
        }
    }
}

/** content:// 的 fd 丢失扩展名/基址；有界副本保留 HLS 身份及历史 file:/ 引用兼容性。 */
internal fun snapshotPlayerLocalHls(input: InputStream, directory: File, baseUri: String? = null, localFilePaths: Boolean = true): File? {
    val bytes = input.readBytesBounded()
    val content = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    if (content.lineSequence().firstOrNull()?.trim() != "#EXTM3U" ||
        content.lineSequence().none { it.trim().startsWith("#EXT-X-") }) return null
    val normalized = normalizePlayerLocalHls(content, baseUri, localFilePaths)
    check(directory.isDirectory || directory.mkdirs()) { "无法创建本地 HLS 会话目录" }
    val output = File.createTempFile("playlist-", ".m3u8", directory)
    try {
        output.writeText(normalized, Charsets.UTF_8)
        return output
    } catch (error: Throwable) {
        output.delete()
        throw error
    }
}

private fun InputStream.readBytesBounded(): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= PLAYER_LOCAL_HLS_MAX_BYTES) { "本地 HLS 清单超过 8 MiB" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
