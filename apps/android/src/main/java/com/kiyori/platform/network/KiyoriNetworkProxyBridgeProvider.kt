package com.kiyori.platform.network

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import java.net.URI

/**
 * 面向同 UID 隔离进程（`:nightmare`、`:reader`）的轻量网络代理桥接 Provider。
 *
 * 主进程继续作为 `KiyoriNetworkProxyManager` 与唯一 Mihomo 核心的唯一状态所有者；
 * 子进程不读取加密配置、不启动第二个 Mihomo，只通过同 UID Binder `call()` 获取当前解析后的代理端点与状态。
 */
class KiyoriNetworkProxyBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid()) {
            throw SecurityException("Proxy bridge is restricted to same-UID processes.")
        }
        val appContext = context?.applicationContext ?: return null
        val manager = KiyoriNetworkProxyManager.getInstance(appContext)
        return when (method) {
            METHOD_RESOLVE_PROXY -> handleResolveProxy(manager, extras)
            METHOD_WEBVIEW_PROXY -> handleWebViewProxy(manager)
            METHOD_PROXY_STATUS -> handleProxyStatus(manager)
            else -> null
        }
    }

    private fun handleResolveProxy(
        manager: KiyoriNetworkProxyManager,
        extras: Bundle?,
    ): Bundle {
        val moduleName = extras?.getString(KEY_MODULE).orEmpty()
        val module =
            KiyoriNetworkModule.entries.firstOrNull { it.name.equals(moduleName, ignoreCase = true) }
                ?: KiyoriNetworkModule.DOWNLOADS
        val caller = extras?.getString(KEY_CALLER)?.trim().orEmpty().ifBlank { "isolated" }
        val uri = parseTargetUri(extras)
        val resolution = manager.resolveBridgeProxyBlocking(module = module, uri = uri, caller = caller)
        return Bundle().apply {
            putString(KEY_PROXY_TYPE, resolution.proxyType)
            putString(KEY_HOST, resolution.host)
            putInt(KEY_PORT, resolution.port)
            putString(KEY_ROUTE_MODE, resolution.routeMode)
            putBoolean(KEY_PROXY_PRIVATE_NETWORKS, resolution.proxyPrivateNetworks)
            putLong(KEY_RUNTIME_GENERATION, resolution.runtimeGeneration ?: -1L)
            putString(KEY_STATUS_SUMMARY, resolution.statusSummary)
        }
    }

    private fun handleWebViewProxy(manager: KiyoriNetworkProxyManager): Bundle {
        val config = manager.resolveBridgeWebViewConfigBlocking()
        return Bundle().apply {
            putBoolean(KEY_ENABLED, config.enabled)
            putString(KEY_HOST, config.host)
            putInt(KEY_PORT, config.port)
            putBoolean(KEY_PROXY_PRIVATE_NETWORKS, config.proxyPrivateNetworks)
            putStringArrayList(KEY_BYPASS_RULES, ArrayList(config.bypassRules))
        }
    }

    private fun handleProxyStatus(manager: KiyoriNetworkProxyManager): Bundle {
        val status = manager.currentBridgeStatusSummary()
        return Bundle().apply {
            putBoolean(KEY_ENABLED, status.enabled)
            putBoolean(KEY_ACTIVE, status.active)
            putString(KEY_ROUTE_MODE, status.routeMode)
            putString(KEY_HOST, status.host)
            putInt(KEY_PORT, status.port)
            putString(KEY_STATUS_SUMMARY, status.summary)
        }
    }

    private fun parseTargetUri(extras: Bundle?): URI? {
        val rawUrl = extras?.getString(KEY_URL)?.trim().orEmpty()
        if (rawUrl.isNotEmpty()) {
            runCatching { return URI(rawUrl) }
        }
        val host = extras?.getString(KEY_HOST)?.trim().orEmpty()
        if (host.isEmpty()) return null
        val scheme = extras?.getString(KEY_SCHEME)?.trim().orEmpty().ifBlank { "https" }
        val port = extras?.getInt(KEY_PORT, -1) ?: -1
        return runCatching { URI(scheme, null, host, port, null, null, null) }.getOrNull()
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val AUTHORITY_SUFFIX = ".network.proxy.bridge"
        const val METHOD_RESOLVE_PROXY = "resolve_proxy"
        const val METHOD_WEBVIEW_PROXY = "webview_proxy"
        const val METHOD_PROXY_STATUS = "proxy_status"

        const val KEY_URL = "url"
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_SCHEME = "scheme"
        const val KEY_MODULE = "module"
        const val KEY_CALLER = "caller"

        const val KEY_PROXY_TYPE = "proxyType"
        const val KEY_ROUTE_MODE = "routeMode"
        const val KEY_PROXY_PRIVATE_NETWORKS = "proxyPrivateNetworks"
        const val KEY_RUNTIME_GENERATION = "runtimeGeneration"
        const val KEY_STATUS_SUMMARY = "statusSummary"
        const val KEY_ENABLED = "enabled"
        const val KEY_ACTIVE = "active"
        const val KEY_BYPASS_RULES = "bypassRules"
    }
}
