package com.kiyori.platform.browser

import java.net.URI

/** 首批端口只提交明确网络导航。文件/脚本/外部 Intent 必须有各自资源与授权合同。 */
object KiyoriBrowserNavigationPolicy {
    fun accepts(url: String): Boolean {
        if (url.isEmpty() || url.length > 8192 || url.any { it <= ' ' || it == '\u007f' }) return false
        if (url == "about:blank") return true
        val parsed = try { URI(url) } catch (_: Exception) { return false }
        return parsed.scheme?.lowercase() in setOf("http", "https") &&
            !parsed.host.isNullOrEmpty() && parsed.rawUserInfo == null &&
            (parsed.port == -1 || parsed.port in 1..65535)
    }

    fun sameDocument(expectedToken: String, expectedNavigation: Long,
        currentToken: String, currentNavigation: Long): Boolean =
        expectedToken.isNotEmpty() && expectedNavigation >= 0 &&
            expectedToken == currentToken && expectedNavigation == currentNavigation
}
