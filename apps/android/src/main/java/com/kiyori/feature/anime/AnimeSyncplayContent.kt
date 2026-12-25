package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriOutlinedTextField

/** 在宿主播放器面板内操作；仅用户点击加入/发送才产生网络写入。 */
@Composable internal fun AnimeSyncplayContent() {
    val context = LocalContext.current
    val service = remember(context) { AnimeSyncplay.getInstance(context) }
    val state by service.state.collectAsState()
    var host by rememberSaveable { mutableStateOf("syncplay.pl") }
    var port by rememberSaveable { mutableStateOf("8996") }
    var room by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var tls by rememberSaveable { mutableStateOf(true) }
    var chat by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("加入后将同步当前番剧的切集、暂停与进度；服务器和房间成员可看到用户名、条目 ID 和集数。")
        (error ?: state.error)?.let { AnimeMessage(it) }
        if(state.connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(state.connecting || state.connected) {
            Text(if(state.connected) "房间：${state.room} · 延迟 ${state.rtt} ms" else "正在连接…")
            OutlinedButton(service::disconnect,Modifier.fillMaxWidth()) { Text("断开 Syncplay") }
        } else {
            KiyoriOutlinedTextField(host,{ host = it },Modifier.fillMaxWidth(),label = { Text("服务器") },singleLine = true)
            KiyoriOutlinedTextField(port,{ port = it },Modifier.fillMaxWidth(),label = { Text("端口") },singleLine = true)
            KiyoriOutlinedTextField(room,{ room = it },Modifier.fillMaxWidth(),label = { Text("房间") },singleLine = true)
            KiyoriOutlinedTextField(name,{ name = it },Modifier.fillMaxWidth(),label = { Text("用户名") },singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("STARTTLS",Modifier.weight(1f)); com.kiyori.ui.components.KiyoriSwitch(tls,{ tls = it }) }
            Button({ error = null; service.connect(host.trim(),port.toIntOrNull() ?: 0,room.trim(),name.trim(),tls) },Modifier.fillMaxWidth(),enabled = room.isNotBlank() && name.isNotBlank()) { Text("加入房间") }
        }
        if(state.connected) {
            KiyoriOutlinedTextField(chat,{ chat = it },Modifier.fillMaxWidth(),label = { Text("房间消息 · 最多 500 字符") },isError = chat.length > 500)
            Button({ try { service.chat(chat.trim()); chat = ""; error = null } catch(e: Exception) { error = e.message } },enabled = chat.isNotBlank() && chat.length <= 500) { Text("发送消息") }
        }
        state.messages.takeLast(30).forEach { Text(it,style = MaterialTheme.typography.bodySmall) }
    }
}
