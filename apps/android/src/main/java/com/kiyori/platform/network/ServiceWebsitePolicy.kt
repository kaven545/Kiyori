package com.kiyori.platform.network

import java.net.URI

internal fun isServiceWebsiteUrl(value: String): Boolean {
    val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return false
    return uri.scheme?.lowercase(java.util.Locale.ROOT) in setOf("http", "https") &&
        !uri.host.isNullOrBlank() && uri.userInfo == null
}

/** 同源及路径边界匹配，不能让恶意域名或相似字符串误选服务商栏目。 */
internal fun serviceWebsiteTabMatches(current: String, configured: String): Boolean {
    if (!isServiceWebsiteUrl(current) || !isServiceWebsiteUrl(configured)) return false
    val actual = URI(current.trim())
    val target = URI(configured.trim())
    fun port(uri: URI) = if (uri.port != -1) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
    if (!actual.scheme.equals(target.scheme, true) || !actual.host.equals(target.host, true) || port(actual) != port(target)) return false
    val targetPath = target.path.orEmpty().trimEnd('/')
    val actualPath = actual.path.orEmpty()
    return actualPath == targetPath || actualPath.startsWith("$targetPath/")
}
