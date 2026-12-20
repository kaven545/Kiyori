package com.kiyori.runtime.player

import com.kiyori.platform.protocol.HlsManifest
import java.io.File
import java.io.InputStream

internal const val PLAYER_LOCAL_HLS_MAX_BYTES = HlsManifest.MAX_BYTES

/** 仅规范化清单中的资源引用，不触碰签名参数、注释或原始离线包。 */
internal fun normalizePlayerLocalHls(
    content: String,
    baseUri: String? = null,
    localFilePaths: Boolean = false,
): String = PlayerHlsLocalReference.normalize(content, baseUri, localFilePaths)

/** content:// 的 fd 丢失扩展名/基址；有界副本保留 HLS 身份及历史 file:/ 引用兼容性。 */
internal fun snapshotPlayerLocalHls(input: InputStream, directory: File, baseUri: String? = null, localFilePaths: Boolean = true): File? {
    val content = HlsManifest.read(input)
    if (!HlsManifest.hasHeader(content) ||
        content.lineSequence().none { it.trim().startsWith("#EXT-X-", ignoreCase = true) }
    ) return null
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
