package com.kiyori.feature.toolbox.weather.data

import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

/**
 * 统一天气网络客户端：
 * - 强制经 `applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)` 保持与主壳一致的代理分流；
 * - 针对国内 NAT/代理热切换导致的 Conscrypt TLS EOF，禁用空闲连接复用与 H2/Happy Eyeballs 竞速；
 * - 对瞬态传输错误提供一次安全重试，对证书/主机校验失败严禁重试。
 */
internal object WeatherHttpClient {
    private const val CONNECT_TIMEOUT_SECONDS = 10L
    private const val READ_TIMEOUT_SECONDS = 15L
    private const val CALL_TIMEOUT_SECONDS = 22L
    private const val TRANSIENT_RETRY_COUNT = 1
    private const val TRANSIENT_RETRY_DELAY_MILLIS = 300L

    val client: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OkHttpClient.Builder()
            .applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
            .connectionPool(ConnectionPool(0, 1L, TimeUnit.MILLISECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .fastFallback(false)
            .followRedirects(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    data class HttpTextResponse(
        val code: Int,
        val isSuccessful: Boolean,
        val body: String,
    )

    suspend fun executeGet(
        request: Request,
        okHttpClient: OkHttpClient = client,
    ): HttpTextResponse = withContext(Dispatchers.IO) {
        var lastError: IOException? = null
        for (attempt in 0..TRANSIENT_RETRY_COUNT) {
            try {
                return@withContext okHttpClient.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    HttpTextResponse(
                        code = response.code,
                        isSuccessful = response.isSuccessful,
                        body = text,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                lastError = error
                val canRetry = attempt < TRANSIENT_RETRY_COUNT && isTransientNetworkFailure(error)
                if (!canRetry) throw error
                okHttpClient.connectionPool.evictAll()
                delay(TRANSIENT_RETRY_DELAY_MILLIS)
            }
        }
        throw lastError ?: IOException("Unexpected empty retry state")
    }

    /** 识别只读 GET 中可安全重试的瞬态连接/TLS EOF 故障；证书校验错误绝不重试。 */
    internal fun isTransientNetworkFailure(error: Throwable): Boolean {
        val chain = generateSequence(error) { it.cause }.take(12).toList()
        if (chain.any {
                it is CertificateException ||
                    it is CertPathValidatorException ||
                    it is SSLPeerUnverifiedException
            }
        ) {
            return false
        }
        return chain.any { cause ->
            when (cause) {
                is EOFException,
                is SocketException,
                is SocketTimeoutException,
                is InterruptedIOException,
                -> true

                is SSLHandshakeException,
                is SSLException,
                -> {
                    val msg = cause.message.orEmpty()
                    msg.contains("connection closed", ignoreCase = true) ||
                        msg.contains("connection reset", ignoreCase = true) ||
                        msg.contains("broken pipe", ignoreCase = true) ||
                        msg.contains("unexpected eof", ignoreCase = true)
                }

                else -> false
            }
        }
    }

    /** 敏感信息脱敏：确保 API Key 绝不泄露到日志、异常或诊断面板。 */
    internal fun redactSecret(message: String?, secret: String?): String {
        val raw = message.orEmpty().ifBlank { "未知错误" }
        val key = secret?.trim().orEmpty()
        val redacted = if (key.isNotEmpty()) raw.replace(key, "[REDACTED]") else raw
        return redacted.take(300)
    }
}
