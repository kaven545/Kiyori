package com.kiyori.feature.toolbox.screens.imagegeneration

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import com.kiyori.integration.ai.anima.LocalImageLanServer
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// 关闭监听在IO线程完成；快速重开或重建工作台须等旧会话真正释放端口后再启动。
private val localImageLanSession = Mutex()

internal data class LocalImageLanState(val active: Boolean = false, val addresses: List<String> = emptyList(),
    val token: String = "", val error: String? = null)

@Composable
internal fun rememberLocalImageLan(enabled: Boolean, coordinator: AnimaGenerationCoordinator,
    results: com.kiyori.data.anima.AnimaResultStore): State<LocalImageLanState> {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(LocalImageLanState(), enabled, lifecycle) {
        value = LocalImageLanState()
        if (!enabled) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            localImageLanSession.withLock {
                var server: LocalImageLanServer? = null
                try {
                    val addresses = withContext(Dispatchers.IO) {
                        server = LocalImageLanServer(context, coordinator, results)
                        requireNotNull(server).start(5000, true)
                        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                            .flatMap { it.inetAddresses.toList() }.filter { it is java.net.Inet4Address && it.isSiteLocalAddress }
                            .map { "http://${it.hostAddress}:8081" }
                    }
                    value = LocalImageLanState(true, addresses, requireNotNull(server).token)
                    awaitCancellation()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { value = LocalImageLanState(error = "无法开启局域网访问，请检查端口 8081 是否被占用或网络访问是否获准。") }
                finally {
                    withContext(NonCancellable + Dispatchers.IO) { server?.stop() }
                    if (value.active) value = LocalImageLanState()
                }
            }
        }
    }
}

@Composable
internal fun LocalImageLanPanel(enabled: Boolean, busy: Boolean, state: LocalImageLanState, onEnabled: (Boolean) -> Unit) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("允许局域网访问", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(enabled, onEnabled, enabled = !busy || enabled)
            }
            Text("默认关闭。开启后可在同一局域网的浏览器中生图。手机需保持在生图工作台前台；离开应用或工作台即停止监听。已经开始的生成仍可在手机继续查看。",
                style = MaterialTheme.typography.bodyMedium)
            Text(if (state.active) "访问已开启 · 端口 8081" else if (enabled) "等待工作台进入前台" else "访问已关闭",
                style = MaterialTheme.typography.labelLarge)
            if (state.active) {
                if (state.addresses.isEmpty()) Text("当前没有可用的局域网 IPv4 地址，请连接 Wi-Fi 后重新开启。")
                SelectionContainer { Text(state.addresses.joinToString("\n")) }
                Text("连接页面需要本次会话密钥。每次重新开启都会更换密钥。", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    val clip = ClipData.newPlainText("Kiyori 生图会话密钥", state.token).apply {
                        description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                    }
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                }) { Text("复制会话密钥") }
                SelectionContainer { Text(state.token, style = MaterialTheme.typography.bodySmall) }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }
    }
}
