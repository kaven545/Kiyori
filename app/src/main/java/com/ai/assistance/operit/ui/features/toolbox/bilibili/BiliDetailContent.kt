package com.ai.assistance.operit.ui.features.toolbox.bilibili

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.platform.bilibili.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliDetailContent(detail: BiliDetail, api: BiliLibraryApi, active: Boolean, onDownloads: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = remember { BiliLibraryActions(context.applicationContext, api) }
    var partIndex by rememberSaveable { mutableIntStateOf(0) }
    var streams by remember { mutableStateOf<BiliStreams?>(null) }
    var streamsError by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var subtitles by remember { mutableStateOf<List<BiliSubtitle>>(emptyList()) }
    var subtitleError by remember { mutableStateOf<String?>(null) }
    var subtitlesLoading by remember { mutableStateOf(true) }
    var subtitleVersion by remember { mutableIntStateOf(0) }
    var videoKey by rememberSaveable { mutableStateOf("") }
    var audioKey by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(BiliDownloadMode.MERGED) }
    var format by rememberSaveable { mutableStateOf(BiliSubtitleFormat.SRT) }
    var subtitleLanguage by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var actionJob by remember { mutableStateOf<Job?>(null) }
    var selectedParts by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batch by remember { mutableStateOf(false) }
    val part = detail.parts.getOrNull(partIndex)
    LaunchedEffect(part?.key, version, active) {
        if (part == null || !active) return@LaunchedEffect
        streams = null; streamsError = null; message = null
        try {
            val result = api.streams(part)
            videoKey = result.video.firstOrNull { it.id == result.quality && it.codec.startsWith("avc") }?.key
                ?: result.video.firstOrNull { it.id == result.quality }?.key ?: result.video.firstOrNull()?.key.orEmpty()
            audioKey = result.audio.firstOrNull { it.id == 30280 }?.key ?: result.audio.firstOrNull()?.key.orEmpty()
            streams = result
        } catch (c: CancellationException) { throw c }
        catch (e: Exception) { streamsError = bangumiError(e) }
    }
    LaunchedEffect(part?.key, subtitleVersion, active) {
        if (part == null || !active) return@LaunchedEffect
        subtitles = emptyList(); subtitleError = null; subtitlesLoading = true
        try { subtitles = api.subtitles(part); subtitleLanguage = subtitles.firstOrNull()?.language.orEmpty() }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { subtitleError = bangumiError(e) }
        finally { subtitlesLoading = false }
    }
    LaunchedEffect(active) { if (!active) { actionJob?.cancel(); busy = false } }
    val video = streams?.video?.firstOrNull { it.key == videoKey }
    val audio = streams?.audio?.firstOrNull { it.key == audioKey }
    fun runAction(operation: suspend () -> String) {
        if (busy) return
        busy = true; message = null
        actionJob = scope.launch {
            try { message = operation() }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { message = if (e is IllegalStateException) "任务未能启动，请检查下载管理中的错误后重试" else bangumiError(e) }
            finally { busy = false }
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            AsyncImage(detail.cover, null, Modifier.fillMaxWidth().heightIn(max = 240.dp).aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
            Text(detail.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
            var expanded by remember { mutableStateOf(false) }
            if (detail.description.isNotBlank()) {
                Text(detail.description, maxLines = if (expanded) Int.MAX_VALUE else 3, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起简介" else "展开简介") }
            }
        }
        if (part == null) item { Text("该内容没有可用分集", color = MaterialTheme.colorScheme.error) }
        else {
            item {
                BiliChoice("分 P / 分集（${detail.parts.size}）", detail.parts.indices.toList(), partIndex,
                    { detail.parts[it].title }, enabled = !busy) { partIndex = it }
            }
            item {
                Text("视频与音轨", style = MaterialTheme.typography.titleMedium)
                Text("只展示服务器实际返回的质量与编码", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                if (streamsError != null) BiliError(streamsError!!) { version++ }
                else if (streams == null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BiliChoice("清晰度 / 编码", streams!!.video, video, { "${it.label} · ${it.codec.substringBefore('.')}" }, !busy) { videoKey = it.key }
                    BiliChoice("音轨", streams!!.audio, audio, { "${it.label} · ${it.codec.substringBefore('.')}" }, !busy) { audioKey = it.key }
                    Button(onClick = { runAction { actions.play(detail, part, requireNotNull(video), audio); "已打开播放器" } }, enabled = !busy && video != null, modifier = Modifier.fillMaxWidth()) { Text("使用内置播放器播放") }
                    BiliChoice("下载内容", BiliDownloadMode.entries, mode, { it.label }, !busy) { mode = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = { runAction { actions.download(detail, part, mode, video, audio); "已加入下载任务" } },
                            enabled = !busy && (if (mode == BiliDownloadMode.AUDIO) audio != null else video != null) && (mode != BiliDownloadMode.MERGED || audio != null), modifier = Modifier.weight(1f)) { Text("下载当前分集") }
                        OutlinedButton(onClick = { selectedParts = setOf(part.key); batch = true }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("批量选集") }
                    }
                }
            }
            item {
                HorizontalDivider()
                Text("字幕下载", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp))
            }
            item {
                if (subtitleError != null) BiliError(subtitleError!!) { subtitleVersion++ }
                else if (subtitlesLoading) Text("正在读取字幕…")
                else if (subtitles.isEmpty()) Text("当前分集没有可用字幕", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BiliChoice("字幕语言", subtitles, subtitles.firstOrNull { it.language == subtitleLanguage }, { it.title }, !busy) { subtitleLanguage = it.language }
                    BiliChoice("字幕格式", BiliSubtitleFormat.entries, format, { it.name }, !busy) { format = it }
                    OutlinedButton(onClick = { runAction {
                        actions.subtitle(detail, part, subtitles.first { it.language == subtitleLanguage }, format)
                        "字幕已加入下载任务"
                    } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("下载所选字幕") }
                }
            }
        }
        item {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it, Modifier.padding(vertical = 8.dp)) }
            TextButton(onClick = onDownloads) { Text("查看下载任务与已下载文件") }
        }
    }
    if (batch) ModalBottomSheet(onDismissRequest = { batch = false }) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("批量下载 · ${mode.label}", style = MaterialTheme.typography.titleLarge)
            Text("按当前清晰度与编码逐集解析；没有对应资源时会明确停止，已创建任务保留。", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = { selectedParts = detail.parts.map { it.key }.toSet() }) { Text("全选") }
                TextButton(onClick = { selectedParts = emptySet() }) { Text("清空") }
            }
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp)) {
                items(detail.parts, key = { it.key }) { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(p.key in selectedParts, { selectedParts = if (it) selectedParts + p.key else selectedParts - p.key })
                        Text(p.title, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Button(onClick = {
                batch = false
                val requested = detail.parts.filter { it.key in selectedParts }
                val chosenMode = mode; val chosenVideo = video; val chosenAudio = audio
                runAction {
                    var accepted = 0
                    for (p in requested) {
                        try {
                            val resolved = api.streams(p, chosenVideo?.id ?: 127)
                            val v = resolved.video.firstOrNull { chosenVideo != null && it.id == chosenVideo.id && it.codec.substringBefore('.') == chosenVideo.codec.substringBefore('.') }
                            val a = resolved.audio.firstOrNull { it.id == chosenAudio?.id }
                            actions.download(detail, p, chosenMode, v, a)
                            accepted++
                            message = "已加入 $accepted / ${requested.size} 个分集"
                        } catch (c: CancellationException) { throw c }
                        catch (e: Exception) { throw BangumiException("已加入 $accepted 个分集；${p.title}：${bangumiError(e)}") }
                    }
                    "已加入 $accepted 个下载任务"
                }
            }, enabled = selectedParts.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("加入下载（${selectedParts.size}）") }
        }
    }
}

@Composable
private fun <T> BiliChoice(label: String, values: List<T>, selected: T?, text: (T) -> String, enabled: Boolean = true, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled && values.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(selected?.let(text) ?: "无可用选项", style = MaterialTheme.typography.bodyMedium)
            }
        }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            values.forEach { value -> DropdownMenuItem(text = { Text(text(value)) }, onClick = { expanded = false; choose(value) }) }
        }
    }
}
