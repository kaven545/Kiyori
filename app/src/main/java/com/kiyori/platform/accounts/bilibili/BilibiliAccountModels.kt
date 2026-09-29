package com.kiyori.platform.accounts.bilibili

import org.json.JSONArray

data class BilibiliAccount(
    val uid: Long,
    val name: String,
    val level: Int,
    val vip: Boolean,
    val verifiedAt: Long,
    val valid: Boolean = true,
)

/** 凭据不进入 data class 的自动 toString，也不向 UI 或脚本暴露。 */
internal class BilibiliCredential(val header: String) {
    override fun toString() = "BilibiliCredential([redacted])"
}

internal class BilibiliAccountRecord(val account: BilibiliAccount, val credential: BilibiliCredential)

internal class BilibiliQrChallenge(val url: String, val key: String) {
    override fun toString() = "BilibiliQrChallenge([redacted])"
}

internal enum class BilibiliQrStatus { WAITING, SCANNED, EXPIRED, CONFIRMED }
internal class BilibiliQrResult(val status: BilibiliQrStatus, val credential: BilibiliCredential? = null)

internal class BilibiliAccountException(message: String) : Exception(message)
internal class BilibiliLoggedOutException : Exception("登录已失效，请重新登录")

internal object BilibiliCookiePolicy {
    // 仅保存账号所需字段，拒绝把任意浏览数据带给后续工具。
    private val names = setOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid")
    const val MAX_LENGTH = 16_384

    fun parse(raw: String): BilibiliCredential {
        if (raw.length > MAX_LENGTH || raw.any { it.code < 32 || it.code > 126 }) {
            throw BilibiliAccountException("Cookie 格式无效：请粘贴单行 Cookie 请求头，不要包含换行或其他请求头")
        }
        val values = linkedMapOf<String, String>()
        val input = raw.trim().removePrefix("Cookie:").trim()
        for (part in input.split(';')) {
            if (part.isBlank()) continue
            val pair = part.trim().split('=', limit = 2)
            if (pair.size != 2 || pair[0].isBlank()) throw BilibiliAccountException("Cookie 格式无效，应为名称=值，以分号分隔")
            val name = pair[0].trim()
            if (name !in names) continue
            val value = pair[1].trim()
            if (value.isEmpty() || value.any { it == ' ' || it == '"' || it == '\\' }) {
                throw BilibiliAccountException("Cookie 包含无效的登录字段")
            }
            if (values.containsKey(name) && values[name] != value) throw BilibiliAccountException("Cookie 包含冲突的登录字段，请重新获取")
            values[name] = value
        }
        if (values["SESSDATA"].isNullOrBlank()) throw BilibiliAccountException("未找到 SESSDATA，请确认已登录并复制完整 Cookie")
        // Cookie 是 HTTP 原始值，不能 URL decode；否则 %2C、+ 等会改变凭据。
        return BilibiliCredential(values.entries.joinToString("; ") { "${it.key}=${it.value}" })
    }

    fun fromQrCookies(cookies: JSONArray): BilibiliCredential {
        val values = (0 until cookies.length()).mapNotNull { index ->
            val cookie = cookies.getJSONObject(index)
            val name = cookie.getString("name")
            if (name !in names) return@mapNotNull null
            val value = cookie.getString("value")
            if (';' in value) throw BilibiliAccountException("扫码服务返回了无效的登录字段")
            "$name=$value"
        }
        return parse(values.joinToString("; "))
    }

    fun qrStatus(code: Int): BilibiliQrStatus = when (code) {
        86101 -> BilibiliQrStatus.WAITING
        86090 -> BilibiliQrStatus.SCANNED
        86038 -> BilibiliQrStatus.EXPIRED
        0 -> BilibiliQrStatus.CONFIRMED
        else -> throw BilibiliAccountException("扫码服务返回未知状态（$code），请重新获取二维码")
    }
}
