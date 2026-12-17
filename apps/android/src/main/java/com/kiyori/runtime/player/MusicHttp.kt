package com.kiyori.runtime.player

import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl

internal object MusicHttp {
    private val client by lazy { OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.PLAYER)
        .callTimeout(20, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build() }
    private val sourceClient by lazy { client.newBuilder().addNetworkInterceptor { chain ->
        val route = requireNotNull(chain.connection()).route()
        // 只校验直连目标；应用正式配置的本机代理地址不是脚本选择的目标。
        if (route.proxy.type() == java.net.Proxy.Type.DIRECT) requirePublicMusicAddresses(listOf(requireNotNull(route.socketAddress.address)))
        chain.proceed(chain.request())
    }.build() }

    /** 脚本桥按 follow_max 跟随公开 HTTPS 重定向，每跳校验公网地址且跨域剥离鉴权头；保留真实状态码和响应头。 */
    suspend fun sourceResponse(request: Request, limit: Int, maxRedirects: Int = 0): MusicHttpResponse {
        val allowedRedirects = maxRedirects.coerceIn(0, 5)
        var current = request
        repeat(allowedRedirects + 1) { hop ->
            require(current.url.isHttps && current.url.username.isEmpty() && current.url.password.isEmpty())
            // 若目标是字面 IP，先拦截非公网地址；域名在直连时由 sourceClient 的网络拦截器校验实际对端地址，
            // 避免启用内置代理时本地 DNS 污染或解析受阻误杀代理请求。
            parseLiteralInetAddress(current.url.host)?.let { literal ->
                requirePublicMusicAddresses(listOf(literal))
            }
            execute(current, sourceClient).use { response ->
                val isRedirect = response.code in setOf(301, 302, 303, 307, 308)
                if (isRedirect && hop < allowedRedirects) {
                    val location = response.header("Location") ?: error("音源重定向缺少目标地址")
                    val target = current.url.resolve(location) ?: error("音源重定向地址无效")
                    require(target.isHttps && target.username.isEmpty() && target.password.isEmpty()) { "音源只允许公开 HTTPS 重定向" }
                    val originChanged = target.host != current.url.host || target.port != current.url.port || target.scheme != current.url.scheme
                    current = current.newBuilder().url(target).apply {
                        if (originChanged) {
                            removeHeader("Authorization")
                            removeHeader("X-API-Key")
                            removeHeader("Cookie")
                            removeHeader("Proxy-Authorization")
                        }
                        if (response.code == 303 || ((response.code == 301 || response.code == 302) && current.method == "POST")) {
                            get().removeHeader("Content-Type")
                        }
                    }.build()
                } else {
                    require(!isRedirect) { "音源网络请求不允许重定向" }
                    val body = response.body
                    require(body.contentLength() <= limit)
                    return MusicHttpResponse(response.code, response.headers, body.byteStream().readBytesBounded(limit))
                }
            }
        }
        error("音源重定向超过上限")
    }

    /** 无共享 Cookie；取消关闭 socket。跨域跳转不携带脚本密钥或鉴权 header。 */
    suspend fun bytes(request: Request, limit: Int = 2 * 1024 * 1024): ByteArray {
        var next = request
        repeat(6) { redirects ->
            val response = execute(next)
            response.use {
                if (it.code in setOf(301, 302, 303, 307, 308)) {
                    check(redirects < 5) { "音乐请求重定向过多" }
                    val target = next.url.resolve(it.header("Location") ?: error("重定向缺少地址")) ?: error("重定向地址无效")
                    require(target.scheme == "https" || next.url.scheme == "http") { "拒绝不安全的重定向" }
                    val originChanged = target.host != next.url.host || target.port != next.url.port || target.scheme != next.url.scheme
                    next = if (originChanged) Request.Builder().url(target).build()
                        else next.newBuilder().url(target).apply {
                            if (it.code == 303 || ((it.code == 301 || it.code == 302) && next.method == "POST")) get().removeHeader("Content-Type")
                        }.build()
                } else {
                    check(it.isSuccessful) { "音乐服务 HTTP ${it.code}" }
                    val body = it.body
                    require(body.contentLength() <= limit) { "音乐服务响应过大" }
                    val result = body.byteStream().readBytesBounded(limit)
                    return result
                }
            }
        }
        error("音乐请求重定向失败")
    }
    suspend fun text(url: String): String = bytes(Request.Builder().url(url.toHttpUrl()).header("User-Agent", "Mozilla/5.0").build()).toString(Charsets.UTF_8)
    private suspend fun execute(request: Request, client: OkHttpClient = this.client): Response = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(IOException("音乐网络请求失败，请检查网络或代理")) }
            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, value, _ -> value.close() }
            }
        })
    }
}

internal data class MusicHttpResponse(val code: Int, val headers: Headers, val body: ByteArray)

internal fun parseLiteralInetAddress(host: String): java.net.InetAddress? {
    val trimmed = host.trim().removePrefix("[").removeSuffix("]")
    if (trimmed.isEmpty()) return null
    val isIpv4Literal = trimmed.all { it in '0'..'9' || it == '.' } && '.' in trimmed
    val isIpv6Literal = ':' in trimmed && trimmed.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
    if (!isIpv4Literal && !isIpv6Literal) return null
    return runCatching { java.net.InetAddress.getByName(trimmed) }.getOrNull()
}

internal fun requirePublicMusicAddresses(addresses: List<java.net.InetAddress>) {
    require(addresses.isNotEmpty() && addresses.all { address ->
        val bytes = address.address
        !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress &&
            !address.isSiteLocalAddress && !address.isMulticastAddress &&
            !(bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc) &&
            !(bytes.size == 4 && (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xff) in 64..127)
    }) { "音源只允许公开网络地址" }
}

internal fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
    val result = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        require(result.size() + read <= limit) { "音乐数据超过大小限制" }
        result.write(buffer, 0, read)
    }
    return result.toByteArray()
}
