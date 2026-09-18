package com.ai.assistance.operit.integrations.http

import java.util.Locale

/** 浏览器模块使用严格 MIME 校验，不能依赖随 Android 版本变化的系统扩展名表。 */
internal object WebResourceMimeTypes {
    fun extension(path: String): String? =
        path.substringBefore('#').substringBefore('?').substringAfterLast('/')
            .substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf(String::isNotEmpty)

    fun resolve(path: String): String? = when (extension(path)) {
        "js", "mjs", "cjs" -> "text/javascript"
        "css" -> "text/css"
        "json", "map" -> "application/json"
        "wasm" -> "application/wasm"
        "svg" -> "image/svg+xml"
        "html", "htm" -> "text/html"
        else -> null
    }
}
