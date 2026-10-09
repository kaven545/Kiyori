package com.kiyori.feature.scanner

import java.net.URI

/** 连续两次读到相同内容才确认，过滤移动和模糊帧造成的一次性误读。 */
internal class ScannerResultStability {
    private var previous: CodeScannerResult? = null
    private var observedAt = 0L

    fun accept(result: CodeScannerResult, now: Long): Boolean {
        val stable = result == previous && now - observedAt in 0..1000
        previous = result
        observedAt = now
        return stable
    }
}

/** 扫码正文不交给通用地址猜测器。只有明确的网页网址可以导航，其他内容仅可显式搜索。 */
internal fun scannerWebUrl(raw: String): String? {
    val text = raw.trim()
    if (text.any { it.isISOControl() || it.isWhitespace() }) return null
    val uri = try { URI(text) } catch (_: IllegalArgumentException) { return null }
        catch (_: java.net.URISyntaxException) { return null }
    return text.takeIf {
        (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.port in -1..65535
    }
}
