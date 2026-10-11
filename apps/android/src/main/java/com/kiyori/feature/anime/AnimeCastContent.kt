package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.runtime.player.PlayerSession
import kotlinx.coroutines.*

@Composable internal fun AnimeCastContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cast = remember(context) { AnimeCast(context) }
    val session = remember(context) { PlayerSession.getInstance(context) }
    var devices by remember { mutableStateOf(emptyList<AnimeCastDevice>()) }
    var selected by remember { mutableStateOf<AnimeCastDevice?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    fun run(block: suspend () -> Unit) { if(busy) return; error = null; busy = true; job = scope.launch {
        try { block() } catch(e: CancellationException) { throw e } catch(e: Exception) { error = e.message ?: "投屏失败" }
        finally { busy = false }
    } }
    Text("搜索同一局域网的 DLNA 播放设备。点击设备后将当前媒体地址发送给该设备，设备直接访问来源。需要 Cookie 或特殊请求头的视频可能无法在设备播放。")
    error?.let { AnimeMessage(it) }
    if(message.isNotBlank()) Text(message)
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(busy) TextButton({ job?.cancel(); message = "已取消设备操作" }) { Text("取消操作") }
    OutlinedButton({ run { val result = cast.discover(); devices = result.first; error = result.second.joinToString("\n").takeIf(String::isNotBlank); message = "发现 ${devices.size} 台播放设备" } },Modifier.fillMaxWidth(),enabled = !busy) { Text("搜索局域网设备") }
    devices.forEach { device -> OutlinedButton({ run {
        val request = requireNotNull(session.state.value.request); animeUrl(request.uri)
        cast.action(device,"SetAVTransportURI",request.uri); cast.action(device,"Play")
        selected = device; session.setPaused(true); message = "已投屏至 ${device.name}"
    } },Modifier.fillMaxWidth(),enabled = !busy) { Text(device.name) } }
    selected?.let { device -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for((label,action) in listOf("远端播放" to "Play","远端暂停" to "Pause","停止投屏" to "Stop")) TextButton({ run { cast.action(device,action); if(action == "Stop") selected = null } },enabled = !busy) { Text(label) }
    } }
}
