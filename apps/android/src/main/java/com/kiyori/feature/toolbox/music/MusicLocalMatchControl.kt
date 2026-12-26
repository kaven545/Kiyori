package com.kiyori.feature.toolbox.music

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MUSIC_PLATFORMS
import com.kiyori.runtime.player.MusicCatalogApi
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.MusicWorkspace
import kotlinx.coroutines.*

@Composable
internal fun MusicLocalMatchControl(track: MusicTrack, workspace: MusicWorkspace) {
    var open by remember(track.localUri) { mutableStateOf(false) }
    var busy by remember(track.localUri) { mutableStateOf(false) }
    var error by remember(track.localUri) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val details = workspace.localDetails[track.localUri]
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(error ?: "本地播放 · ${details?.message ?: "读取歌曲资料"}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { open = true }, enabled = !busy) { Text("匹配资料") }
    }
    if (open) MusicLocalMatchDialog(track, workspace, onDismiss = { open = false }, onSelect = { online ->
        open = false; busy = true; error = null
        scope.launch {
            try { workspace.matchLocal(track, online) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "关联保存失败，请重试" }
            finally { busy = false }
        }
    })
}

@Composable
private fun MusicLocalMatchDialog(track: MusicTrack, workspace: MusicWorkspace, onDismiss: () -> Unit, onSelect: (MusicTrack?) -> Unit) {
    var query by remember { mutableStateOf("${track.title} ${track.artist}".trim()) }
    var platform by remember { mutableStateOf(workspace.text("local.platform", "wy")) }
    var platformMenu by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf(emptyList<MusicTrack>()) }
    var selected by remember { mutableStateOf<MusicTrack?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    fun search() {
        job?.cancel(); selected = null; candidates = emptyList(); loading = true; message = null
        val term = query.trim(); val source = platform
        job = scope.launch {
            try {
                candidates = withContext(Dispatchers.IO) { MusicCatalogApi.search(source, term, 1).tracks }
                if (candidates.isEmpty()) message = "未找到歌曲，请调整歌名或歌手"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "搜索失败，请检查网络或更换资料平台" }
            finally { loading = false }
        }
    }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("匹配在线歌曲资料") }, text = {
        Column {
            Text("音频始终来自本地文件。选择正确版本后，只补全缺失资料。", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box {
                    TextButton(onClick = { platformMenu = true }, enabled = !loading) { Text(MUSIC_PLATFORMS[platform].orEmpty()) }
                    KiyoriPopupMenu(platformMenu, onDismissRequest = { platformMenu = false }) {
                        MUSIC_PLATFORMS.forEach { (id, name) -> KiyoriMenuItem(selected = platform == id, text = { Text(name) }, onClick = {
                            platform = id; platformMenu = false; selected = null; candidates = emptyList(); message = null
                        }) }
                    }
                }
                TextButton(onClick = ::search, enabled = query.isNotBlank() && !loading) { Text("搜索") }
                TextButton(onClick = { onSelect(null) }) { Text("仅用本地") }
            }
            KiyoriCompactTextField(query, { query = it.take(200); selected = null }, label = { Text("歌名 / 歌手") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !loading)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                items(candidates, key = { it.key }) { item ->
                    ListItem(headlineContent = { Text(item.title) }, supportingContent = { Text("${item.artist} · ${item.album}\n${item.duration.toInt() / 60}:${(item.duration.toInt() % 60).toString().padStart(2, '0')}") },
                        leadingContent = { RadioButton(selected?.key == item.key, onClick = null) }, modifier = Modifier.clickable { selected = item })
                }
            }
            val current = workspace.localDetails[track.localUri]
            current?.online?.let { Text("当前关联：${MUSIC_PLATFORMS[it.source]} · ${it.title} · ${it.artist}", style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = {
                job?.cancel(); loading = true
                job = scope.launch {
                    try { workspace.loadLocalDetails(track, refresh = true); message = "已重新读取资料" }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { message = "刷新失败，请重试" }
                    finally { loading = false }
                }
            }, enabled = !loading) { Text("重新读取本地与在线资料") }
        }
    }, confirmButton = { TextButton(onClick = { selected?.let(onSelect) }, enabled = selected != null && !loading) { Text("关联此歌曲") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
