package com.ai.assistance.operit.ui.features.toolbox

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.core.player.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicPlayerPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val session = remember(context) { PlayerSession.getInstance(context) }
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var selecting by remember { mutableStateOf(false) }
    fun perform(action: () -> Unit) { try { action(); error = null } catch (failure: Exception) { error = failure.message ?: "音乐操作失败" } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            selecting = true
            try {
                val queue = withContext(Dispatchers.IO) {
                    require(uris.size <= 2000) { "一次最多选择 2000 首音乐" }
                    uris.map { uri ->
                        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        val title = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        } ?: "本地音乐"
                        musicRequest(uri.toString(), title)
                    }
                }
                session.playMusic(queue)
                error = null
            } catch (failure: Exception) { error = "读取音乐失败：${failure.message ?: "文件授权不可用"}" }
            finally { selecting = false }
        }
    }
    val ownsPlayer = state.presentation == PlayerPresentation.AUDIO_ONLY
    val item = music.queue.getOrNull(music.index)
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                TopAppBar(title = { Text("音乐播放器") }, navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                })
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text("本地音乐与直链", style = MaterialTheme.typography.titleLarge)
                        Text("选择音频文件，或输入可直接播放的 HTTP(S) 音频地址。", style = MaterialTheme.typography.bodyMedium)
                    }
                    item {
                        Button(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = !selecting) {
                            Icon(Icons.Filled.AudioFile, null); Spacer(Modifier.width(8.dp)); Text(if (selecting) "正在读取" else "选择本地音乐")
                        }
                    }
                    item {
                        OutlinedTextField(input, { input = it }, label = { Text("音频直链") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { perform {
                            val uri = Uri.parse(input.trim())
                            require(uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()) { "请输入有效的 HTTP(S) 音频直链" }
                            session.playMusic(listOf(musicRequest(uri.toString(), "在线音乐")))
                            input = ""
                        } }, enabled = input.isNotBlank()) { Text("播放直链") }
                    }
                    (error ?: music.error ?: state.error.takeIf { ownsPlayer })?.let { message ->
                        item { Text(message, color = MaterialTheme.colorScheme.error) }
                    }
                    if (item != null) {
                        item {
                            Text(item.title, style = MaterialTheme.typography.titleLarge)
                            item.artist?.let { Text(it) }
                            if (!ownsPlayer) Text("音乐现场已保留，点击继续音乐恢复")
                            if (ownsPlayer && (state.loading || state.buffering)) LinearProgressIndicator(Modifier.fillMaxWidth())
                            val duration = state.durationSeconds.takeIf { ownsPlayer } ?: 0.0
                            var seek by remember(state.request?.requestId) { mutableStateOf<Float?>(null) }
                            Slider(value = seek ?: state.positionSeconds.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
                                onValueChange = { seek = it }, enabled = ownsPlayer && duration > 0 && !state.loading,
                                valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                                onValueChangeFinished = { seek?.let { value -> perform { session.seekTo(value.toDouble()) } }; seek = null })
                            Text("${musicTime(if (ownsPlayer) state.positionSeconds else music.positionSeconds)} / ${musicTime(duration)}")
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { perform { session.playMusicItem(music.index - 1) } }, enabled = music.index > 0) { Icon(Icons.Filled.SkipPrevious, "上一首") }
                                FilledTonalButton(onClick = { perform { if (ownsPlayer && !state.paused) session.setPaused(true) else session.resumeMusic() } }) {
                                    Text(if (!ownsPlayer) "继续音乐" else if (state.paused) "播放" else "暂停")
                                }
                                IconButton(onClick = { perform { session.playMusicItem(music.index + 1) } }, enabled = music.index < music.queue.lastIndex) { Icon(Icons.Filled.SkipNext, "下一首") }
                                IconButton(onClick = { perform { session.stopMusic() } }) { Icon(Icons.Filled.Stop, "停止音乐") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MusicRepeatMode.entries.forEach { mode ->
                                    FilterChip(selected = music.repeat == mode, onClick = { session.setMusicRepeat(mode) }, label = { Text(when (mode) {
                                        MusicRepeatMode.OFF -> "顺序"; MusicRepeatMode.ONE -> "单曲循环"; MusicRepeatMode.ALL -> "列表循环"
                                    }) })
                                }
                            }
                            Text("音乐音量 ${(music.volume * 100).toInt()}%")
                            Slider(value = music.volume.toFloat(), onValueChange = { session.setMusicVolume(it.toDouble()) })
                        }
                        item { Text("播放队列 · ${music.queue.size}", style = MaterialTheme.typography.titleMedium) }
                        itemsIndexed(music.queue, key = { index, request -> "$index:${request.requestId}" }) { index, request ->
                            ListItem(headlineContent = { Text(request.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(request.artist ?: if (index == music.index) "当前曲目" else "${index + 1}") },
                                leadingContent = { Icon(Icons.Filled.MusicNote, null) },
                                modifier = Modifier.clickable { perform { session.playMusicItem(index) } })
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MusicMiniPlayer(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val session = remember(context) { PlayerSession.getInstance(context) }
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    var collapsed by rememberSaveable { mutableStateOf(false) }
    if (music.queue.isEmpty() || state.presentation == PlayerPresentation.FULLSCREEN_PLAYER ||
        state.presentation == PlayerPresentation.FLOATING_PLAYER || WindowInsets.ime.getBottom(LocalDensity.current) > 0) return
    Surface(modifier.padding(horizontal = 12.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { collapsed = !collapsed }) { Icon(if (collapsed) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (collapsed) "展开音乐条" else "收起音乐条") }
            Text(if (collapsed) "音乐" else music.queue[music.index].title, Modifier.weight(1f).clickable(onClick = onOpen), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!collapsed) {
                IconButton(onClick = {
                    if (state.presentation == PlayerPresentation.AUDIO_ONLY && !state.paused) session.setPaused(true)
                    else if (state.runtimeState != PlayerRuntimeState.CLOSING) session.resumeMusic()
                }) { Icon(if (state.paused || state.presentation != PlayerPresentation.AUDIO_ONLY) Icons.Filled.PlayArrow else Icons.Filled.Pause, "播放或暂停音乐") }
                IconButton(onClick = onOpen) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "打开音乐播放器") }
            }
        }
    }
}

private fun musicRequest(uri: String, title: String) = PlayerMediaRequest(UUID.randomUUID().toString(), uri, title,
    source = PlayerMediaSource.MUSIC, persistPlaybackHistory = false)

private fun musicTime(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
