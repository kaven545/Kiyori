package com.webtoapp.embedded

import android.graphics.BitmapFactory
import java.io.File
import java.net.IDN
import java.net.URI
import java.nio.file.Files
import org.json.JSONObject

/** AI 与交互入口共用的输入边界；非法输入必须在任何持久化写入之前失败。 */
object AppStudioInputs {
    private val ALLOWED_REQUEST_KEYS = setOf(
        "action", "operation_id", "project_id", "category_id", "name", "url", "package_name",
        "version_name", "version_code", "entry_file", "orientation", "display_mode", "engine_type",
        "user_agent", "html_content", "css_content", "js_content", "source_dir", "html_file",
        "icon_path", "sites", "ad_block_rules", "ad_block_subscriptions", "limit", "offset",
        "keep_count", "fullscreen", "hide_toolbar", "browser_toolbar_enabled", "desktop_mode",
        "landscape", "enable_javascript", "enable_local_storage", "ad_block_enabled",
        "android_tv_mode", "per_app_signing", "background_run_enabled", "notification_enabled",
        "force_full_rebuild", "reuse_existing", "export_to_public", "auto_version_bump",
        "delete_builds", "query", "app_type", "icon", "page", "apk_path", "display_name",
    )

    private val BOOLEAN_KEYS = setOf(
        "fullscreen", "hide_toolbar", "browser_toolbar_enabled", "desktop_mode", "landscape",
        "enable_javascript", "enable_local_storage", "ad_block_enabled", "android_tv_mode",
        "per_app_signing", "background_run_enabled", "notification_enabled", "force_full_rebuild",
        "reuse_existing", "export_to_public", "auto_version_bump", "delete_builds",
    )

    private val INTEGER_KEYS = listOf(
        "project_id", "category_id", "version_code", "limit", "offset", "keep_count",
    )

    private val STRING_KEYS = listOf(
        "action", "operation_id", "name", "url", "package_name", "version_name", "entry_file",
        "orientation", "display_mode", "engine_type", "user_agent", "html_content", "css_content",
        "js_content", "source_dir", "html_file", "icon_path", "query", "app_type", "icon",
        "page", "apk_path", "display_name",
    )

    fun relativeEntry(value: String): String {
        val path = value.trim().replace('\\', '/')
        require(
            path.isNotEmpty() && !path.startsWith('/') && !path.contains(':') &&
                path.none { it.isISOControl() } &&
                path.split('/').all { it.isNotEmpty() && it != "." && it != ".." },
        ) {
            "INVALID_ARGUMENT: entry_file 必须是工程内的相对路径，不能包含空片段或越级路径"
        }
        require(path.endsWith(".html", true) || path.endsWith(".htm", true)) {
            "INVALID_ARGUMENT: entry_file 必须为 HTML 文件"
        }
        return path
    }

    fun inside(root: File, relative: String): File {
        val base = root.canonicalFile.toPath()
        val target = File(root, relative).canonicalFile
        require(target.toPath().startsWith(base) && target.toPath() != base) {
            "INVALID_ARGUMENT: 文件路径越界"
        }
        return target
    }

    fun packageName(value: String): String {
        require(value.length <= 200 && Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(value)) {
            "INVALID_ARGUMENT: 非法 Android 包名"
        }
        return value
    }

    fun url(value: String): String {
        val input = value.trim()
        require(input.isNotBlank() && input.none { it.isWhitespace() || it.isISOControl() }) {
            "INVALID_ARGUMENT: URL 为空或包含空白"
        }
        val explicitScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(input)
        val candidate = if (input.startsWith("http://", true) || input.startsWith("https://", true)) {
            input
        } else {
            require(!explicitScheme || Regex("^[^/:]+:[0-9]+(?:/.*)?$").matches(input)) {
                "INVALID_ARGUMENT: 仅支持 http/https URL"
            }
            "https://$input"
        }
        val uri = try {
            URI(candidate)
        } catch (e: Exception) {
            throw IllegalArgumentException("INVALID_ARGUMENT: URL 格式无效", e)
        }
        require(uri.scheme.lowercase() in setOf("http", "https") && uri.rawAuthority != null && uri.userInfo == null) {
            "INVALID_ARGUMENT: URL 必须包含有效主机且不能嵌入账号密码"
        }
        val authority = uri.rawAuthority
        require(!authority.contains('@')) { "INVALID_ARGUMENT: URL 不允许嵌入账号密码" }
        val host = if (authority.startsWith('[')) {
            authority.substringBefore(']') + "]"
        } else {
            authority.substringBefore(':')
        }
        require(host.isNotBlank() && !host.startsWith('.') && !host.endsWith('.') && !host.contains("..")) {
            "INVALID_ARGUMENT: URL 主机无效"
        }
        val asciiHost = if (host.startsWith('[')) {
            host
        } else {
            try {
                IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
            } catch (e: Exception) {
                throw IllegalArgumentException("INVALID_ARGUMENT: URL 主机无效", e)
            }
        }
        val schemeEnd = candidate.indexOf("://") + 3
        val normalized = URI(candidate.replaceRange(schemeEnd, schemeEnd + host.length, asciiHost))
        require(!normalized.host.isNullOrBlank() && normalized.port in -1..65535 && normalized.port != 0) {
            "INVALID_ARGUMENT: URL 主机或端口无效"
        }
        return normalized.toASCIIString()
    }

    /**
     * 先按真实文件魔数校验 PNG / JPEG / WebP（零平台依赖，JVM 单测与真机均一致生效），
     * 再在 Android 运行时通过 BitmapFactory 验证像素尺寸与完整可解码性，杜绝伪图标静默回退。
     */
    fun icon(file: File) {
        require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() in 1..(16L * 1024 * 1024)) {
            "INVALID_ARGUMENT: 图标必须是 16 MB 内的普通图片文件"
        }
        val header = ByteArray(12)
        val read = file.inputStream().use { it.read(header) }
        val mimeByHeader = detectImageMime(header, read)
        require(mimeByHeader != null) {
            "INVALID_ARGUMENT: 图标必须是有效的 PNG/JPEG/WebP 图片文件"
        }
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            require(
                bounds.outWidth in 1..16384 &&
                    bounds.outHeight in 1..16384 &&
                    bounds.outMimeType in setOf("image/png", "image/jpeg", "image/webp"),
            ) {
                "INVALID_ARGUMENT: 图标必须是可解码的 PNG/JPEG/WebP 图片，尺寸不超过 16384"
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = maxOf(bounds.outWidth, bounds.outHeight).div(256).coerceAtLeast(1)
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
            require(bitmap != null) { "INVALID_ARGUMENT: 图标内容损坏" }
            bitmap.recycle()
        } catch (notMocked: RuntimeException) {
            // 纯 JVM 单元测试环境中 android.graphics.BitmapFactory 未桩化，依赖上方真实魔数校验；
            // Android 真机与 Robolectric 均执行完整解码校验。
            if (notMocked.message?.contains("not mocked", ignoreCase = true) != true) {
                throw notMocked
            }
        }
    }

    private fun detectImageMime(header: ByteArray, length: Int): String? {
        if (length >= 8 &&
            header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte()
        ) {
            return "image/png"
        }
        if (length >= 3 &&
            header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    fun validateRequest(request: JSONObject) {
        val unsupported = request.keys().asSequence().filter { it !in ALLOWED_REQUEST_KEYS }.toList()
        require(unsupported.isEmpty()) {
            "INVALID_ARGUMENT: 请求包含不支持的字段：${unsupported.joinToString(", ")}"
        }
        for (key in BOOLEAN_KEYS) {
            if (request.has(key)) {
                require(request.opt(key) is Boolean) { "INVALID_ARGUMENT: $key 必须为布尔值" }
            }
        }
        for (key in INTEGER_KEYS) {
            if (!request.has(key) || (key == "category_id" && request.isNull(key))) continue
            val number = request.opt(key) as? Number
            val min = if (key in setOf("offset", "keep_count")) 0 else 1
            require(
                number != null &&
                    number.toDouble().isFinite() &&
                    number.toDouble() == number.toLong().toDouble() &&
                    number.toLong() in min.toLong()..Int.MAX_VALUE.toLong(),
            ) {
                "INVALID_ARGUMENT: $key 必须为范围内整数（最小 $min）"
            }
        }
        for (key in STRING_KEYS) {
            if (request.has(key)) {
                require(request.opt(key) is String) { "INVALID_ARGUMENT: $key 必须为字符串" }
            }
        }
        if (request.has("operation_id")) {
            val opId = request.getString("operation_id").trim()
            require(opId.isNotEmpty() && opId.length <= 128 && opId.none { it.isISOControl() || it.isWhitespace() }) {
                "INVALID_ARGUMENT: operation_id 必须为 1–128 字符的无空白标识"
            }
            request.put("operation_id", opId)
        }
        for (key in listOf("name", "version_name")) {
            if (request.has(key)) {
                val value = request.getString(key).trim()
                require(value.isNotEmpty() && value.length <= 160 && value.none { it.isISOControl() }) {
                    "INVALID_ARGUMENT: $key 为空、过长或含控制字符"
                }
            }
        }
        if (request.has("html_content")) {
            require(request.getString("html_content").isNotBlank()) { "INVALID_ARGUMENT: html_content 不能为空" }
        }
        if (request.has("package_name")) {
            packageName(request.getString("package_name").trim())
        }
        if (request.has("url")) {
            request.put("url", url(request.getString("url")))
        }
        if (request.has("entry_file")) {
            request.put("entry_file", relativeEntry(request.getString("entry_file")))
        }
        for ((key, values) in mapOf(
            "orientation" to setOf("PORTRAIT", "LANDSCAPE", "AUTO"),
            "display_mode" to setOf("TABS", "CARDS", "DRAWER"),
            "engine_type" to setOf("SYSTEM_WEBVIEW", "GECKOVIEW"),
        )) {
            if (request.has(key)) {
                val value = request.getString(key).trim().uppercase()
                require(value in values) { "INVALID_ARGUMENT: $key 必须为 ${values.joinToString()}" }
                request.put(key, value)
            }
        }
        if (request.has("user_agent")) {
            val ua = request.getString("user_agent")
            require(ua.length <= 2048 && ua.none { it.isISOControl() }) {
                "INVALID_ARGUMENT: user_agent 过长或含控制字符"
            }
        }
        if (request.has("orientation") && request.has("landscape")) {
            require(request.getBoolean("landscape") == (request.getString("orientation") == "LANDSCAPE")) {
                "INVALID_ARGUMENT: orientation 与 landscape 冲突"
            }
        }
        for (key in listOf("ad_block_rules", "ad_block_subscriptions")) {
            if (request.has(key)) {
                val values = request.optJSONArray(key)
                require(values != null && values.length() <= 10_000) {
                    "INVALID_ARGUMENT: $key 必须为不超过 10000 项的数组"
                }
                for (i in 0 until values.length()) {
                    require(values.get(i) is String && values.getString(i).length <= 4096) {
                        "INVALID_ARGUMENT: 规则必须为有界字符串"
                    }
                    if (key == "ad_block_subscriptions") url(values.getString(i))
                }
            }
        }
        if (request.has("sites")) {
            val sites = request.optJSONArray("sites")
            require(sites != null && sites.length() in 1..100) {
                "INVALID_ARGUMENT: sites 必须为 1–100 项数组"
            }
            for (i in 0 until sites.length()) {
                val site = sites.optJSONObject(i)
                require(site != null && site.opt("url") is String) {
                    "INVALID_ARGUMENT: 第 ${i + 1} 个站点缺少字符串 url"
                }
                site.put("url", url(site.getString("url")))
            }
        }
    }
}
