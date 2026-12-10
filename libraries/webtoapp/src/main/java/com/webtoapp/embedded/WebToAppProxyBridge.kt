package com.webtoapp.embedded

import android.content.Context
import android.net.Uri
import android.os.Bundle
import java.io.IOException
import java.net.*

/** 仅查询主进程网络 owner。生成的独立 APK 不包含该桥，也不依赖 Kiyori。 */
object WebToAppProxyBridge {
    private lateinit var context: Context
    private var systemSelector: ProxySelector? = null
    fun install(application: Context) {
        context = application
        systemSelector = ProxySelector.getDefault()
        ProxySelector.setDefault(selector)
    }
    fun applyWebViewDefault(caller: Context, executor: java.util.concurrent.Executor, complete: Runnable) {
        val result = caller.contentResolver.call(
            Uri.parse("content://${caller.packageName}.network.proxy.bridge"), "webview_proxy", null, null)
            ?: throw IOException("Kiyori WebView network route is unavailable")
        val controller = androidx.webkit.ProxyController.getInstance()
        if (!result.getBoolean("enabled")) {
            controller.clearProxyOverride(executor, complete)
            return
        }
        val host = result.getString("host").orEmpty()
        val port = result.getInt("port")
        if (host.isBlank() || port !in 1..65535) throw IOException("Invalid Kiyori WebView proxy endpoint")
        val builder = androidx.webkit.ProxyConfig.Builder().addProxyRule("http://$host:$port")
        result.getStringArrayList("bypassRules").orEmpty().forEach(builder::addBypassRule)
        controller.setProxyOverride(builder.build(), executor, complete)
    }
    val selector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI): List<Proxy> {
            val host = uri.host.orEmpty().lowercase()
            if (host in setOf("localhost", "127.0.0.1", "::1", "[::1]") || host.endsWith(".localhost")) return listOf(Proxy.NO_PROXY)
            val result = context.contentResolver.call(
                Uri.parse("content://${context.packageName}.network.proxy.bridge"), "resolve_proxy", null,
                Bundle().apply {
                    putString("url", uri.toString()); putString("host", host); putInt("port", uri.port)
                    putString("scheme", uri.scheme); putString("module", "APP_SERVICES"); putString("caller", "webtoapp")
                }) ?: throw IOException("Kiyori network route is unavailable")
            return when (result.getString("routeMode")) {
                "DIRECT" -> listOf(Proxy.NO_PROXY)
                "SYSTEM" -> systemSelector?.select(uri) ?: listOf(Proxy.NO_PROXY)
                "EMBEDDED" -> {
                    val type = when (result.getString("proxyType")) {
                        "HTTP" -> Proxy.Type.HTTP
                        "SOCKS" -> Proxy.Type.SOCKS
                        else -> throw IOException("Invalid Kiyori proxy type")
                    }
                    val endpoint = result.getString("host").orEmpty()
                    val port = result.getInt("port")
                    if (endpoint.isBlank() || port !in 1..65535) throw IOException("Invalid Kiyori proxy endpoint")
                    listOf(Proxy(type, InetSocketAddress.createUnresolved(endpoint, port)))
                }
                else -> throw IOException("Unknown Kiyori network route")
            }
        }
        override fun connectFailed(uri: URI?, address: SocketAddress?, error: IOException?) {
            systemSelector?.connectFailed(uri, address, error)
        }
    }
}
