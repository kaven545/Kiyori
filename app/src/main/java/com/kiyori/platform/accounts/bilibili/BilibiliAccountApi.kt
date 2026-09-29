package com.kiyori.platform.accounts.bilibili

import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.security.MessageDigest
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal interface BilibiliLoginApi {
    suspend fun generateQr(): BilibiliQrChallenge
    suspend fun pollQr(key: String): BilibiliQrResult
    suspend fun verify(credential: BilibiliCredential): BilibiliAccount
}

internal class BilibiliAccountApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(20, TimeUnit.SECONDS).build(),
) : BilibiliLoginApi {
    override suspend fun generateQr(): BilibiliQrChallenge {
        val data = request(tvRequest("auth_code", mapOf("local_id" to "0", "platform" to "android", "mobi_app" to "android_hd"))).getJSONObject("data")
        val rawUrl = data.getString("url")
        if (rawUrl.length > 2_048) throw BilibiliAccountException("扫码服务返回了过长的二维码地址")
        val url = rawUrl.toHttpUrl()
        if (url.toString().length > 2_048) throw BilibiliAccountException("扫码服务返回了过长的二维码地址")
        if (url.scheme != "https" || url.host != "passport.bilibili.com" || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw BilibiliAccountException("扫码服务返回了无效的二维码地址")
        }
        val key = data.getString("auth_code")
        if (key.isBlank() || key.length > 512) throw BilibiliAccountException("扫码服务返回了无效的二维码")
        return BilibiliQrChallenge(url.toString(), key)
    }

    override suspend fun pollQr(key: String): BilibiliQrResult {
        val result = request(tvRequest("poll", mapOf("auth_code" to key, "local_id" to "0")), polling = true)
        val status = BilibiliCookiePolicy.qrStatus(result.getInt("code"))
        return BilibiliQrResult(status, if (status == BilibiliQrStatus.CONFIRMED)
            BilibiliCookiePolicy.fromQrCookies(result.getJSONObject("data").getJSONObject("cookie_info").getJSONArray("cookies")) else null)
    }

    override suspend fun verify(credential: BilibiliCredential): BilibiliAccount {
        val data = request(Request.Builder().url("https://api.bilibili.com/x/web-interface/nav")
            .header("Referer", "https://www.bilibili.com/")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Cookie", credential.header).build()).getJSONObject("data")
        if (!data.optBoolean("isLogin", false) || data.optLong("mid") <= 0) throw BilibiliLoggedOutException()
        val name = data.getString("uname")
        if (name.length > 256 || name.isBlank()) throw BilibiliAccountException("登录服务返回了无效的账号信息")
        return BilibiliAccount(
            uid = data.getLong("mid"), name = name,
            level = data.optJSONObject("level_info")?.optInt("current_level") ?: 0,
            vip = data.optInt("vipStatus") == 1 || data.optJSONObject("vip")?.optInt("status") == 1,
            verifiedAt = System.currentTimeMillis(),
        )
    }

    private fun tvRequest(endpoint: String, params: Map<String, String>): Request {
        val url = "https://passport.bilibili.com/x/passport-tv-login/qrcode/$endpoint".toHttpUrl().newBuilder()
        signedTvParameters(params, System.currentTimeMillis() / 1000).forEach { (key, value) -> url.addQueryParameter(key, value) }
        return Request.Builder().url(url.build()).post(ByteArray(0).toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .header("env", "prod").header("app-key", "android64").header("x-bili-aurora-zone", "sh001")
            .build()
    }

    private suspend fun request(request: Request, polling: Boolean = false): JSONObject =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(BilibiliAccountException("网络请求失败，请检查网络或应用代理后重试"))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw BilibiliAccountException(
                                if (it.code == 412 || it.code == 429) "哔哩哔哩暂时限制了请求，请稍后再试" else "登录服务请求失败（HTTP ${it.code}）",
                            )
                            val body = it.body ?: throw BilibiliAccountException("登录服务返回空响应")
                            // 有界读取，避免错误页面或异常服务耗尽内存。
                            val source = body.source()
                            if (source.request(262_145)) throw BilibiliAccountException("登录服务响应过大")
                            val json = JSONObject(source.readUtf8())
                            when (val code = json.getInt("code")) {
                                0 -> Unit
                                -101 -> throw BilibiliLoggedOutException()
                                -352, -412 -> throw BilibiliAccountException("哔哩哔哩暂时限制了请求，请稍后再试")
                                else -> if (!polling || code !in setOf(86101, 86090, 86038)) throw BilibiliAccountException("登录服务返回错误（$code）")
                            }
                            json
                        }
                    }
                    if (continuation.isActive) result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = {
                            continuation.resumeWithException(
                                if (it is BilibiliAccountException || it is BilibiliLoggedOutException) it
                                else BilibiliAccountException("登录服务响应无法解析，请稍后重试"),
                            )
                        },
                    )
                }
            })
        }
}

// 协议来源：xiaomiao-player bili_app_sign.dart / bilibilias BiliAppSigner。
// 此处是公开客户端协议常量，不是用户账号凭据；MD5 仅用于协议签名，不用于凭据加密。
internal fun signedTvParameters(params: Map<String, String>, seconds: Long): Map<String, String> {
    val sorted = (params + mapOf("appkey" to "dfca71928277209b", "ts" to seconds.toString())).toSortedMap()
    fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%7E", "~")
    val query = sorted.entries.joinToString("&") { encode(it.key) + if (it.value.isEmpty()) "" else "=" + encode(it.value) }
    val digest = MessageDigest.getInstance("MD5").digest((query + "b5475a8825547a4fc26c7d518eaaa02e").toByteArray(Charsets.UTF_8))
    return sorted + ("sign" to digest.joinToString("") { "%02x".format(it.toInt() and 0xff) })
}
