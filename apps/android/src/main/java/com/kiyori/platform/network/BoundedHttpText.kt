package com.kiyori.platform.network

import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 单次请求的有界文本读取；保留调用方的代理、超时和重定向策略，取消时关闭真实 Call。 */
internal suspend fun readBoundedHttpText(
    client: OkHttpClient,
    request: Request,
    maxBytes: Long,
    label: String,
): String {
    require(maxBytes in 1..Int.MAX_VALUE.toLong()) { "HTTP response limit must be a positive Int" }
    return suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // 不带 URL、请求头或服务正文，避免账号和语音调用把私密输入写入错误反馈。
                if (continuation.isActive) continuation.resumeWithException(IOException("${label}请求失败，请检查网络与服务配置"))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val text = response.use {
                        check(it.isSuccessful) { "${label}服务返回 HTTP ${it.code}" }
                        val source = checkNotNull(it.body).source()
                        check(!source.request(maxBytes + 1)) { "${label}响应超过大小上限" }
                        source.readUtf8()
                    }
                    if (continuation.isActive) continuation.resume(text)
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        })
    }
}
