package com.kiyori.runtime.browser.browser

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class BrowserImageMode(val label: String, val description: String) {
    WIFI_ONLY("智能无图模式", "仅 Wi-Fi 下显示图片，其他网络禁止加载图片"),
    ALWAYS("始终无图模式", "所有网络均不加载图片"),
    OFF("关闭无图模式", "允许网页正常显示图片"),
}

internal fun shouldBlockBrowserImages(mode: BrowserImageMode, wifi: Boolean): Boolean =
    mode == BrowserImageMode.ALWAYS || (mode == BrowserImageMode.WIFI_ONLY && !wifi)

internal fun StandardBrowserSessionTools.browserImagesBlocked(): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val wifi = manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    return shouldBlockBrowserImages(browserSettingsStore.current.imageMode, wifi)
}

internal fun StandardBrowserSessionTools.initializeBrowserImageMode() {
    var lastAppliedBlocked: Boolean? = null
    fun refresh(force: Boolean = false) {
        val blocked = browserImagesBlocked()
        // Wi-Fi 信号强度/链路速率波动会高频触发 onCapabilitiesChanged；
        // 仅在有效无图状态实际变化（或显式设置变更）时才切主线程同步 WebView 设置。
        if (!force && blocked == lastAppliedBlocked) return
        ioScope.launch(Dispatchers.Main) {
            val currentBlocked = browserImagesBlocked()
            if (!force && currentBlocked == lastAppliedBlocked) return@launch
            lastAppliedBlocked = currentBlocked
            StandardBrowserSessionTools.sessions.values.forEach { session ->
                session.webView.settings.blockNetworkImage = currentBlocked
                session.webView.settings.loadsImagesAutomatically = !currentBlocked
            }
        }
    }
    // Runtime 与 Application 同寿命；唯一网络监听也覆盖浏览器未展示期间的 AI 会话。
    context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
        object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
            override fun onLost(network: Network) = refresh()
        },
    )
    ioScope.launch {
        browserSettingsStore.state.map { it.imageMode }.distinctUntilChanged().collect {
            withContext(Dispatchers.Main) { refresh(force = true) }
        }
    }
}

internal fun initializeBrowserImageModeForRuntime(tools: StandardBrowserSessionTools) = tools.initializeBrowserImageMode()
