package com.kiyori.feature.anime

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class AnimeBangumiAccess(val id: String, val label: String) {
    MIRROR("mirror", "镜像加速"), DIRECT("direct", "原站直连");

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("不支持的 Bangumi 访问方式")
    }
}

internal fun animeBangumiHasCredentials(headers: Map<String, String>): Boolean =
    headers.keys.any { it.lowercase() !in setOf("user-agent", "accept", "accept-language", "content-type", "referer") }

/** 仅公开 v0 元数据/图片使用已验证镜像；账号、规则站点和任意凭据不改源。 */
internal fun animeBangumiUrl(url: HttpUrl, access: AnimeBangumiAccess, credentialed: Boolean): HttpUrl {
    if (access != AnimeBangumiAccess.MIRROR || credentialed || url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty() ||
        url.port !in setOf(80, 443)) return url
    if (url.host == "api.bgm.tv" && url.encodedPath.startsWith("/v0/") &&
        url.encodedPath.split('/').none { it in setOf("me", "users", "collections") }) {
        return url.newBuilder().scheme("https").host("api.bgmapi.com").port(443).build()
    }
    if (url.host == "lain.bgm.tv") {
        return "https://wsrv.nl/".toHttpUrl().newBuilder()
            .addQueryParameter("url", url.host + url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: ""))
            .apply { if (url.encodedPath.endsWith(".gif", true)) addQueryParameter("n", "-1") }.build()
    }
    return url
}

internal fun animeBangumiImage(raw: String, access: AnimeBangumiAccess): String =
    raw.toHttpUrlOrNull()?.let { animeBangumiUrl(it, access, false).toString() } ?: raw

internal val LocalAnimeBangumiAccess = androidx.compose.runtime.staticCompositionLocalOf { AnimeBangumiAccess.DIRECT }

@androidx.compose.runtime.Composable
internal fun animeDisplayImage(raw: String): String = animeBangumiImage(raw, LocalAnimeBangumiAccess.current)
