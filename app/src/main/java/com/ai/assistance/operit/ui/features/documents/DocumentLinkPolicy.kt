package com.ai.assistance.operit.ui.features.documents

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val DOCUMENT_LINK_LIMIT = 8192

/** 文件中的地址不是执行指令；只有显式检查后的 HTTP(S) 地址可以交给共享浏览器。 */
internal fun documentWebLink(target: String): String {
    require(target.length in 1..DOCUMENT_LINK_LIMIT) { "链接为空或超过 8192 字符，无法打开" }
    require(target.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() || it == '\u2028' || it == '\u2029' } &&
        '\\' !in target && target == target.trim()) { "链接包含无效字符，无法打开" }
    val parsed = target.toHttpUrlOrNull()
    require(parsed != null && (target.startsWith("https://", true) || target.startsWith("http://", true))) {
        "这里只打开完整的 HTTP 或 HTTPS 链接；相对路径和其他协议可复制后自行处理"
    }
    require(parsed.username.isEmpty() && parsed.password.isEmpty()) { "链接包含登录凭据，不能直接打开" }
    return parsed.toString()
}
