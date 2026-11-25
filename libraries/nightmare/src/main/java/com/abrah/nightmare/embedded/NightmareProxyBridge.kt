package com.abrah.nightmare.embedded

import android.content.Context
import android.net.Uri
import android.os.Bundle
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
 * 隔离进程 `:nightmare` 的轻量网络代理桥。
 *
 * 通过同 UID 非导出 ContentProvider 向主进程唯一的 `KiyoriNetworkProxyManager` 查询路由：
 * - 不在 `:nightmare` 复制配置或启动第二个 Mihomo；
 * - 始终直连本地回环地址（如 `127.0.0.1:8189` 推理后端 RPC）；
 * - 模型/引擎/LoRA/提示词翻译/Agent 等所有外部 HTTP(S) 请求统一遵循 Kiyori 内置代理与系统路由。
 */
object NightmareProxyBridge {
    private const val AUTHORITY_SUFFIX = ".network.proxy.bridge"
    private const val METHOD_RESOLVE_PROXY = "resolve_proxy"
    private const val METHOD_PROXY_STATUS = "proxy_status"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var defaultSystemSelector: ProxySelector? = null

    @Volatile
    private var installed = false

    @Synchronized
    fun install(context: Context) {
        appContext = context.applicationContext ?: context
        if (installed) return
        defaultSystemSelector = ProxySelector.getDefault()
        ProxySelector.setDefault(NightmareKiyoriProxySelector)
        installed = true
    }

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
                val systemProxy = selectSystemProxy(runCatching { url.toURI() }.getOrNull())
                if (systemProxy != null) {
                    url.openConnection(systemProxy) as HttpURLConnection
                } else {
                    url.openConnection() as HttpURLConnection
                }
            }
            "DIRECT" -> url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
            else -> url.openConnection() as HttpURLConnection
        }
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

    internal fun selectProxies(uri: URI?, module: String = "DOWNLOADS"): List<Proxy> {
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
            putString("caller", "nightmare")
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

    private fun selectSystemProxy(uri: URI?): Proxy? =
        selectSystemProxies(uri).firstOrNull()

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

    private object NightmareKiyoriProxySelector : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = selectProxies(uri, module = "DOWNLOADS")

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            if (uri != null) {
                runCatching { defaultSystemSelector?.connectFailed(uri, sa, ioe) }
            }
        }
    }
}
