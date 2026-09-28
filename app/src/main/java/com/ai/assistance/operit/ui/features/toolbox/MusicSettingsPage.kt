package com.ai.assistance.operit.ui.features.toolbox

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.ai.assistance.operit.core.player.*
import kotlinx.coroutines.*

@Composable
internal fun MusicSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    MusicSettingsContent(workspace, onBack, Modifier.fillMaxSize().safeDrawingPadding())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicSettingsContent(workspace: MusicWorkspace, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val session = remember(context) { PlayerSession.getInstance(context) }
    val music by session.music.collectAsState()
    val state by session.state.collectAsState()
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            working = true
            try {
                val content = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytesBounded(256 * 1024).toString(Charsets.UTF_8) } ?: error("文件不可读") }
                workspace.importSource(content); error = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "音源导入失败，请检查脚本格式、大小及 LX 接口兼容性" }
            finally { working = false }
        }
    }
    Column(modifier) {
        TopAppBar(title = { Text("音乐播放器设置") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } })
        if (!workspace.loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { MusicSettingsHeading("基本设置") }
            item {
                ListItem(headlineContent = { Text("自定义音源") }, supportingContent = { Text(workspace.sourceName.ifBlank { "尚未导入 LX 音源" }) },
                    trailingContent = { Switch(workspace.sourceEnabled, { workspace.enableSource(it) }, enabled = workspace.loaded && workspace.sourceName.isNotBlank() && !working) })
                Row(Modifier.padding(horizontal = 16.dp)) {
                    TextButton(onClick = { url = "" }, enabled = workspace.loaded && !working) { Text("在线导入") }
                    TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = workspace.loaded && !working) { Text("本地导入") }
                    TextButton(onClick = workspace::removeSource, enabled = workspace.sourceName.isNotBlank() && !working) { Text("移除") }
                }
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("支持 LX musicUrl 请求；导入后手动启用。音源内容加密保存。", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                (error ?: workspace.error ?: workspace.notice)?.let { Text(it, Modifier.padding(16.dp), color = if (error != null || workspace.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
            }
            item { MusicSettingsHeading("播放设置") }
            item {
                Text("播放音质", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("128k", "320k", "flac", "hires", "master").forEach { quality ->
                        FilterChip(workspace.text("player.quality", "320k") == quality, { workspace.setting("player.quality", quality) }, label = { Text(quality) })
                    }
                }
                Text("仅请求所选音质；平台或音源不支持时会报告失败。", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
            item {
                Text("播放模式", Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MusicRepeatMode.entries.forEach { mode -> FilterChip(music.repeat == mode, { session.setMusicRepeat(mode) }, label = { Text(mode.label()) }) }
                }
                MusicSettingsSlider("音量 ${(music.volume * 100).toInt()}%", music.volume.toFloat(), 0f..1f) { session.setMusicVolume(it.toDouble()) }
                Text("播放速度（当前歌曲）", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0).forEach { speed -> FilterChip(state.presentation == PlayerPresentation.AUDIO_ONLY && state.speed == speed,
                        { session.setSpeed(speed) }, enabled = state.presentation == PlayerPresentation.AUDIO_ONLY && state.hasMedia, label = { Text("${speed}×") }) }
                }
            }
            item { MusicSettingsHeading("歌曲详情与歌词") }
            item { MusicSettingsToggle("封面旋转", workspace, "detail.spin") }
            item { MusicSettingsToggle("显示歌词翻译", workspace, "lyric.translation") }
            item { MusicSettingsToggle("歌词居中", workspace, "lyric.center") }
            item { MusicSettingsToggle("查看歌词时保持屏幕常亮", workspace, "lyric.keepAwake") }
            item { MusicSettingsSlider("歌词字体 ${workspace.number("lyric.size", 20.0).toInt()}", workspace.number("lyric.size", 20.0).toFloat(), 14f..36f) { workspace.setting("lyric.size", it.toDouble()) } }
            item { MusicSettingsSlider("歌词时间偏移 ${"%.1f".format(workspace.number("lyric.offset", 0.0))} 秒", workspace.number("lyric.offset", 0.0).toFloat(), -10f..10f) { workspace.setting("lyric.offset", (it * 10).toInt() / 10.0) } }
            item { MusicSettingsHeading("列表设置") }
            item { MusicSettingsToggle("点击歌曲播放整个列表", workspace, "list.clickPlayList", false) }
            item { MusicSettingsToggle("显示歌曲封面", workspace, "list.cover") }
            item { MusicSettingsToggle("显示歌曲来源", workspace, "list.source") }
            item { MusicSettingsToggle("显示专辑名称", workspace, "list.album") }
            item { MusicSettingsToggle("显示歌曲时长", workspace, "list.duration") }
            item { MusicSettingsHeading("搜索设置") }
            item { MusicSettingsToggle("显示搜索历史", workspace, "search.history") }
            item { ListItem(headlineContent = { Text("清空搜索历史") }, modifier = Modifier.clickable { workspace.clearSearches() }) }
            item { MusicSettingsHeading("下载设置") }
            item {
                Text("下载音质", Modifier.padding(horizontal = 16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("128k", "320k", "flac", "hires", "master").forEach { quality ->
                        FilterChip(workspace.text("download.quality", workspace.text("player.quality", "320k")) == quality,
                            { workspace.setting("download.quality", quality) }, label = { Text(quality) })
                    }
                }
            }
            item { MusicSettingsToggle("同时下载 LRC 歌词", workspace, "download.lyric", false) }
            item {
                Text("文件命名", Modifier.padding(horizontal = 16.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("title-artist" to "歌名 - 歌手", "artist-title" to "歌手 - 歌名").forEach { (id, label) -> FilterChip(workspace.text("download.name", "title-artist") == id, { workspace.setting("download.name", id) }, label = { Text(label) }) }
                }
                Text("保存目录与网络限制遵循 Kiyori 下载设置；下载管理可查看音乐和歌词各自结果。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
            item { MusicSettingsHeading("其他") }
            item { ListItem(headlineContent = { Text("清空播放历史") }, modifier = Modifier.clickable { workspace.clearHistory() }) }
        }
    }
    url?.let { input -> AlertDialog(onDismissRequest = { if (!working) url = null }, title = { Text("在线导入 LX 音源") }, text = {
        Column {
            Text("输入 HTTPS 脚本链接。链接可能包含密钥，仅用于此次获取。")
            OutlinedTextField(input, { url = it }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !working)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = !working && input.isNotBlank(), onClick = { scope.launch {
        working = true; error = null
        try { workspace.importSourceUrl(input); url = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "导入失败，请检查链接、网络和脚本兼容性" }
        finally { working = false }
    } }) { Text(if (working) "正在导入" else "导入") } }, dismissButton = { TextButton(enabled = !working, onClick = { url = null }) { Text("取消") } }) }
}

@Composable
private fun MusicSettingsHeading(text: String) { Text(text, Modifier.fillMaxWidth().padding(start = 16.dp, top = 24.dp, bottom = 12.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall) }
@Composable
private fun MusicSettingsToggle(label: String, workspace: MusicWorkspace, key: String, default: Boolean = true) {
    ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(workspace.flag(key, default), { workspace.setting(key, it) }, enabled = workspace.loaded) },
        modifier = Modifier.clickable(enabled = workspace.loaded) { workspace.setting(key, !workspace.flag(key, default)) })
}
@Composable
private fun MusicSettingsSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onValue: (Float) -> Unit) {
    var draft by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(label); Slider(draft ?: value.coerceIn(range), { draft = it }, valueRange = range, onValueChangeFinished = { draft?.let(onValue); draft = null })
    }
}
