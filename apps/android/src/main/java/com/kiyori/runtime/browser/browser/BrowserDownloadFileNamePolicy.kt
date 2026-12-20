package com.kiyori.runtime.browser.browser

import android.webkit.MimeTypeMap
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun resolveBrowserDownloadFileName(
    url: String,
    contentDisposition: String?,
    mimeType: String?,
): String {
    val headerName = browserDownloadDispositionFileName(contentDisposition)
    val urlName = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty()
    val name = normalizeBrowserDownloadFileName(headerName ?: urlName)
    return completeBrowserDownloadFileName(name, mimeType)
}

internal fun completeBrowserDownloadFileName(fileName: String, mimeType: String?): String {
    val name = normalizeBrowserDownloadFileName(fileName)
    // CDN 常把 APK、压缩包等声明为通用二进制。框架 guessFileName 会按 MIME 改写后缀，
    // 因此只给缺少后缀的名称补全类型，不能把服务端或 URL 提供的后缀替换成 .bin。
    if (name.lastIndexOf('.') > 0) return name
    val extension = MimeTypeMap.getSingleton()
        .getExtensionFromMimeType(normalizeBrowserDownloadMimeType(mimeType)) ?: "bin"
    return normalizeBrowserDownloadFileName("$name.$extension")
}

internal fun resolveBrowserDownloadMimeType(fileName: String, mimeType: String?): String {
    val normalized = normalizeBrowserDownloadMimeType(mimeType)
    if (normalized.isNotEmpty() && normalized != "application/octet-stream") return normalized
    // 部分 SAF DocumentProvider 根据 MIME 补后缀；保留 octet-stream 可能使正确的
    // .apk 仍被补成 .apk.bin。通用类型不比明确后缀提供更多信息，保存与打开共用解析。
    return MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase(Locale.ROOT))
        ?: normalized.ifEmpty { "application/octet-stream" }
}

private fun normalizeBrowserDownloadMimeType(mimeType: String?): String =
    mimeType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)

private val BROWSER_DOWNLOAD_DISPOSITION_PARAMETER =
    Regex(""";\s*([^\s=;]+)\s*=\s*(?:"((?:[^"\\]|\\.)*)"|([^";\s][^;]*))""")
private val BROWSER_DOWNLOAD_QUOTED_ESCAPE = Regex("""\\(.)""", RegexOption.DOT_MATCHES_ALL)

private fun browserDownloadDispositionFileName(contentDisposition: String?): String? {
    var fileName: String? = null
    var extendedName: String? = null
    for (parameter in BROWSER_DOWNLOAD_DISPOSITION_PARAMETER.findAll(contentDisposition.orEmpty())) {
        val value = parameter.groups[2]?.value?.let { quoted ->
            BROWSER_DOWNLOAD_QUOTED_ESCAPE.replace(quoted) { it.groupValues[1] }
        } ?: parameter.groupValues[3].trim()
        when (parameter.groupValues[1].lowercase(Locale.ROOT)) {
            "filename" -> if (fileName == null) fileName = value.takeIf { it.isNotBlank() }
            "filename*" -> {
                val parts = value.split('\'', limit = 3)
                if (parts.size == 3 && parts[0].isNotBlank() && extendedName == null) {
                    extendedName = decodeDownloadDispositionValue(parts[0], parts[2])
                }
            }
        }
    }
    return extendedName ?: fileName
}

/** RFC 5987 中加号是字面字符。非法转义或不完整的多字节序列不能覆盖有效的普通文件名。 */
internal fun decodeDownloadDispositionValue(charset: String, encoded: String): String? {
    val bytes = ByteArray(encoded.length)
    var count = 0
    var i = 0
    while (i < encoded.length) {
        val c = encoded[i++]
        if (c == '%') {
            if (encoded.length - i < 2) return null
            val high = encoded[i++].digitToIntOrNull(16) ?: return null
            val low = encoded[i++].digitToIntOrNull(16) ?: return null
            bytes[count++] = (high * 16 + low).toByte()
        } else {
            if (c.code !in 0x21..0x7e) return null
            bytes[count++] = c.code.toByte()
        }
    }
    return try {
        Charset.forName(charset).newDecoder().decode(ByteBuffer.wrap(bytes, 0, count))
            .toString().takeIf { it.isNotBlank() }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: CharacterCodingException) {
        null
    }
}
