package io.legado.app.embedded

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URL
import java.util.Locale

/**
 * 隔离进程 `:reader` 的轻量网络代理桥。
 *
 * 通过同 UID 非导出 ContentProvider 向主进程唯一的 `KiyoriNetworkProxyManager` 查询路由：
 * - OkHttp、图片加载、WebDAV、漫画 OCR/修补模型下载、AI 与 TTS 统一经 `ProxySelector` 跟随 Kiyori 内置代理；
 * - 独立 WebView 进程通过 `syncWebViewProxy` 同步 `ProxyController` 覆盖；
 * - 当 Kiyori 内置代理处于活跃状态时，Cronet 主动让位于 OkHttp，避免绕过内嵌 Mihomo。
 */
object ReaderProxyBridge {
    private const val AUTHORITY_SUFFIX = ".network.proxy.bridge"
    private const val METHOD_RESOLVE_PROXY = "resolve_proxy"
    private const val METHOD_WEBVIEW_PROXY = "webview_proxy"
    private const val METHOD_PROXY_STATUS = "proxy_status"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var defaultSystemSelector: ProxySelector? = null

    @Volatile
    private var lastAppliedWebViewFingerprint: String? = null

    @Synchronized
    fun install(context: Context) {
        appContext = context.applicationContext ?: context
        if (defaultSystemSelector == null) {
            defaultSystemSelector = ProxySelector.getDefault()
        }
    }

    fun proxySelector(module: String = "APP_SERVICES"): ProxySelector =
        ReaderKiyoriProxySelector(module)

    fun openConnection(url: URL, module: String = "DOWNLOADS"): HttpURLConnection {
        val host = url.host?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (isLoopbackHost(host)) {
            return url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        }
        val resolution = queryProxy(url.toString(), host, url.port, url.protocol, module)
        return when (resolution?.routeMode) {
            "EMBEDDED" -> {
                val proxy = resolution.toJavaProxy()
                if (proxy != null) {
                    url.openConnection(proxy) as HttpURLConnection
                } else {
                    url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
                }
            }
            "SYSTEM" -> {
                val sysProxy = selectSystemProxies(runCatching { url.toURI() }.getOrNull()).firstOrNull()
                if (sysProxy != null) {
                    url.openConnection(sysProxy) as HttpURLConnection
                } else {
                    url.openConnection() as HttpURLConnection
                }
            }
            "DIRECT" -> url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
            else -> url.openConnection() as HttpURLConnection
        }
    }

    /** Cronet 不遵循 JVM ProxySelector；当 Kiyori 内嵌代理启用且生效时，跳过 Cronet 让 OkHttp 走代理。 */
    fun isEmbeddedProxyActive(): Boolean {
        val ctx = appContext ?: return false
        val uri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        return runCatching {
            val result = ctx.contentResolver.call(uri, METHOD_PROXY_STATUS, null, null) ?: return@runCatching false
            result.getBoolean("active", false) && result.getString("routeMode") == "EMBEDDED"
        }.getOrDefault(false)
    }

    fun statusSummary(context: Context): String {
        val ctx = context.applicationContext ?: context
        val uri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        return runCatching {
            ctx.contentResolver.call(uri, METHOD_PROXY_STATUS, null, null)
                ?.getString("statusSummary")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "跟随系统网络"
    }

    /** 将主进程当前的 WebView 代理配置同步到 `:reader` 的独立 WebView 进程。 */
    fun syncWebViewProxy(context: Context? = appContext) {
        val ctx = (context ?: appContext)?.applicationContext ?: return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        val uri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        val bundle = runCatching {
            ctx.contentResolver.call(uri, METHOD_WEBVIEW_PROXY, null, null)
        }.getOrNull() ?: return
        val enabled = bundle.getBoolean("enabled", false)
        val host = bundle.getString("host").orEmpty()
        val port = bundle.getInt("port", 0)
        val bypassRules = bundle.getStringArrayList("bypassRules").orEmpty()
        val fingerprint = if (enabled && host.isNotBlank() && port in 1..65535) {
            "$host:$port|${bypassRules.joinToString(",")}"
        } else {
            "DIRECT"
        }
        if (lastAppliedWebViewFingerprint == fingerprint) return
        val executor = ContextCompat.getMainExecutor(ctx)
        val controller = ProxyController.getInstance()
        runCatching {
            if (fingerprint == "DIRECT") {
                controller.clearProxyOverride(executor) {
                    lastAppliedWebViewFingerprint = "DIRECT"
                }
            } else {
                val builder = ProxyConfig.Builder().addProxyRule("http://$host:$port")
                bypassRules.forEach(builder::addBypassRule)
                controller.setProxyOverride(builder.build(), executor) {
                    lastAppliedWebViewFingerprint = fingerprint
                }
            }
        }
    }

    private fun queryProxy(
        url: String?,
        host: String,
        port: Int,
        scheme: String,
        module: String,
    ): BridgeProxyResult? {
        val ctx = appContext ?: return null
        val authorityUri = Uri.parse("content://${ctx.packageName}$AUTHORITY_SUFFIX")
        val extras = Bundle().apply {
            if (!url.isNullOrBlank()) putString("url", url)
            putString("host", host)
            putInt("port", port)
            putString("scheme", scheme)
            putString("module", module)
            putString("caller", "reader")
        }
        return runCatching {
            val result = ctx.contentResolver.call(authorityUri, METHOD_RESOLVE_PROXY, null, extras)
                ?: return@runCatching null
            BridgeProxyResult(
                proxyType = result.getString("proxyType").orEmpty(),
                host = result.getString("host").orEmpty(),
                port = result.getInt("port", 0),
                routeMode = result.getString("routeMode").orEmpty(),
            )
        }.getOrNull()
    }

    private fun selectSystemProxies(uri: URI?): List<Proxy> {
        val selector = defaultSystemSelector
        if (selector == null || uri == null) return listOf(Proxy.NO_PROXY)
        return runCatching {
            selector.select(uri).takeIf { it.isNotEmpty() } ?: listOf(Proxy.NO_PROXY)
        }.getOrDefault(listOf(Proxy.NO_PROXY))
    }

    private fun isLoopbackHost(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]" || host.endsWith(".localhost")

    private data class BridgeProxyResult(
        val proxyType: String,
        val host: String,
        val port: Int,
        val routeMode: String,
    ) {
        fun toJavaProxy(): Proxy? {
            if (host.isBlank() || port !in 1..65535) return null
            val type = when (proxyType.uppercase(Locale.ROOT)) {
                "HTTP" -> Proxy.Type.HTTP
                "SOCKS" -> Proxy.Type.SOCKS
                else -> return null
            }
            return Proxy(type, InetSocketAddress.createUnresolved(host, port))
        }
    }

    private class ReaderKiyoriProxySelector(
        private val module: String,
    ) : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (host.isEmpty() || isLoopbackHost(host)) {
                return listOf(Proxy.NO_PROXY)
            }
            val resolution = queryProxy(uri?.toString(), host, uri?.port ?: -1, uri?.scheme ?: "https", module)
            return when (resolution?.routeMode) {
                "EMBEDDED" -> listOf(resolution.toJavaProxy() ?: Proxy.NO_PROXY)
                "SYSTEM" -> selectSystemProxies(uri)
                "DIRECT" -> listOf(Proxy.NO_PROXY)
                else -> selectSystemProxies(uri)
            }
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            if (uri != null) {
                runCatching { defaultSystemSelector?.connectFailed(uri, sa, ioe) }
            }
        }
    }
}
