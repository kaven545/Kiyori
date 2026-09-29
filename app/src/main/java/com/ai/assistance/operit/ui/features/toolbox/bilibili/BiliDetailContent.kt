package com.ai.assistance.operit.ui.features.toolbox.bilibili

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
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
    val clipboard = LocalClipboardManager.current
    var partIndex by rememberSaveable { mutableIntStateOf(detail.selectedPart) }
    val part = detail.parts.getOrNull(partIndex)
    val listState = rememberLazyListState()
    var streams by remember { mutableStateOf<BiliStreams?>(null) }
    var streamsError by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var subtitles by remember { mutableStateOf<List<BiliSubtitle>>(emptyList()) }
    var subtitleError by remember { mutableStateOf<String?>(null) }
    var subtitlesLoading by remember { mutableStateOf(true) }
    var subtitleVersion by remember { mutableIntStateOf(0) }
    var videoKey by rememberSaveable(part?.key) { mutableStateOf("") }
    var audioKey by rememberSaveable(part?.key) { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(BiliDownloadMode.MERGED) }
    var format by rememberSaveable { mutableStateOf(BiliSubtitleFormat.SRT) }
    var subtitleLanguage by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var actionJob by remember { mutableStateOf<Job?>(null) }
    var selectedParts by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batch by remember { mutableStateOf(false) }
    var selectPart by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message, busy) {
        val current = message
        if (!busy && current != null) {
            val result = snackbar.showSnackbar(current, actionLabel = if (current.contains("加入")) "查看下载" else null)
            if (result == SnackbarResult.ActionPerformed) onDownloads()
            if (message == current) message = null
        }
    }
    LaunchedEffect(part?.key, version, active) {
        streams = null; streamsError = null; message = null
        if (part == null || !active) return@LaunchedEffect
        try {
            val result = api.streams(part)
            videoKey = result.video.firstOrNull { it.key == videoKey }?.key
                ?: result.video.firstOrNull { it.id == result.quality && it.codec.startsWith("avc") }?.key
                ?: result.video.firstOrNull { it.id == result.quality }?.key ?: result.video.firstOrNull()?.key.orEmpty()
            audioKey = result.audio.firstOrNull { it.key == audioKey }?.key
                ?: result.audio.firstOrNull { it.id == 30280 }?.key ?: result.audio.firstOrNull()?.key.orEmpty()
            streams = result
        } catch (c: CancellationException) { throw c }
        catch (e: Exception) { streamsError = bangumiError(e) }
    }
    LaunchedEffect(part?.key, subtitleVersion, active) {
        if (part == null || !active) return@LaunchedEffect
        subtitles = emptyList(); subtitleError = null; subtitlesLoading = true
        try {
            subtitles = api.subtitles(part)
            subtitleLanguage = subtitles.firstOrNull { it.language == subtitleLanguage }?.language ?: subtitles.firstOrNull()?.language.orEmpty()
        }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { subtitleError = bangumiError(e) }
        finally { subtitlesLoading = false }
    }
    LaunchedEffect(active) { if (!active) { actionJob?.cancel(); busy = false; batch = false; selectPart = false } }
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
    Box(Modifier.fillMaxSize()) {
    LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            AsyncImage(detail.cover, null, Modifier.fillMaxWidth().heightIn(max = 240.dp).aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
            SelectionContainer { Text(detail.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp)) }
            if (detail.author.isNotBlank()) Text(detail.author, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            if (detail.statistics.isNotBlank()) Text(detail.statistics, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            part?.let { p ->
                Row {
                    TextButton(onClick = { clipboard.setText(AnnotatedString(if (p.epId > 0) "ep${p.epId}" else p.bvid)); message = "已复制资源编号" }) { Text(if (p.epId > 0) "ep${p.epId}" else p.bvid) }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(p.referer)); message = "已复制当前分集链接" }) { Text("复制链接") }
                }
            }
            var expanded by remember { mutableStateOf(false) }
            if (detail.description.isNotBlank()) {
                SelectionContainer { Text(detail.description, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起简介" else "展开简介") }
            }
        }
        if (part == null) item { Text("该内容没有可用分集", color = MaterialTheme.colorScheme.error) }
        else {
            item {
                OutlinedCard(onClick = { selectedParts = setOf(part.key); selectPart = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    ListItem(headlineContent = { Text(part.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        overlineContent = { Text("分 P / 分集 · ${partIndex + 1} / ${detail.parts.size}") },
                        supportingContent = { Text(part.section.ifBlank { "点击选择分集" }) }, trailingContent = { Text("选集", color = MaterialTheme.colorScheme.primary) })
                }
            }
            item {
            Text("播放与下载", style = MaterialTheme.typography.titleMedium)
                Text("选择清晰度、编码和音质，播放与下载使用同一组资源。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                if (streamsError != null) BiliError(streamsError!!) { version++ }
                else if (streams == null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val videos = streams!!.video
                    if (video?.preview == true || audio?.preview == true) Text("当前账号仅可试看，无法下载完整内容。请检查登录与会员权限。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    BiliChoice("清晰度", videos.distinctBy { it.id }, videos.firstOrNull { it.id == video?.id }, { it.label }, !busy) { choice ->
                        videoKey = (videos.firstOrNull { it.id == choice.id && it.codecFamily == video?.codecFamily } ?: choice).key
                    }
                    BiliChoice("视频编码", videos.filter { it.id == video?.id }, video, { it.codecLabel }, !busy) { videoKey = it.key }
                    BiliChoice("音质", streams!!.audio, audio, { "${it.label} · ${it.codecLabel}" }, !busy) { audioKey = it.key }
                    video?.let { v -> Text(listOf(if (v.width > 0) "${v.width} × ${v.height}" else "", v.frameRate.takeIf { it.isNotBlank() }?.let { "$it fps" }.orEmpty(), "${v.bandwidth / 1000} kbps").filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Button(onClick = { runAction { actions.play(detail, part, requireNotNull(video), audio); "已打开播放器" } }, enabled = !busy && video != null, modifier = Modifier.fillMaxWidth()) { Text("使用内置播放器播放") }
                    BiliChoice("下载内容", BiliDownloadMode.entries, mode, { it.label }, !busy) { mode = it }
                    val bitrate = (if (mode != BiliDownloadMode.AUDIO) video?.bandwidth ?: 0 else 0) + (if (mode != BiliDownloadMode.VIDEO) audio?.bandwidth ?: 0 else 0)
                    if (part.duration > 0 && bitrate > 0) Text("预计大小 ${biliSize(bitrate * part.duration / 8)} · 以实际文件为准", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = { runAction { actions.download(detail, part, mode, video, audio); "已加入下载任务" } },
                            enabled = !busy && video?.preview != true && audio?.preview != true && (if (mode == BiliDownloadMode.AUDIO) audio != null else video != null) && (mode != BiliDownloadMode.MERGED || audio != null), modifier = Modifier.weight(1f)) { Text("下载当前分集") }
                        OutlinedButton(onClick = { selectedParts = setOf(part.key); batch = true }, enabled = !busy && detail.parts.size > 1, modifier = Modifier.weight(1f)) { Text("批量选集") }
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
                    if (subtitles.size > 1) TextButton(onClick = { runAction {
                        var accepted = 0
                        for (subtitle in subtitles) {
                            actions.subtitle(detail, part, subtitle, format); accepted++
                            message = "已加入 $accepted / ${subtitles.size} 份字幕"
                        }
                        "全部 ${subtitles.size} 份字幕已加入下载"
                    } }, enabled = !busy) { Text("下载全部语言") }
                }
            }
        }
        item {
            TextButton(onClick = onDownloads) { Text("查看下载任务与已下载文件") }
        }
        if (part != null) item {
            HorizontalDivider()
            Text("附加资源", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { runAction { actions.cover(detail, part); "封面已加入下载" } }, enabled = !busy && detail.cover.isNotBlank()) { Text("下载封面") }
                OutlinedButton(onClick = { runAction { actions.danmaku(detail, part); "弹幕快照已加入下载" } }, enabled = !busy) { Text("弹幕 XML") }
            }
            Text("弹幕为当前分集的现有快照，不包含完整历史，也不会嵌入视频。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        if (busy) Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message ?: "正在处理…", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { actionJob?.cancel(); busy = false; message = "已停止，已加入的下载任务保留" }) { Text("停止") }
                }
            }
        }
        SnackbarHost(snackbar)
    }
    }
    if (selectPart && active) BiliPartSheet(detail.parts, selectedParts, false, { selectedParts = it }, { selectPart = false }) {
        partIndex = detail.parts.indexOfFirst { it.key in selectedParts }.coerceAtLeast(0)
        selectPart = false
    }
    if (batch && active) BiliPartSheet(detail.parts, selectedParts, true, { selectedParts = it }, { batch = false }) {
                batch = false
                val requested = detail.parts.filter { it.key in selectedParts }
                val chosenMode = mode; val chosenVideo = video; val chosenAudio = audio
                runAction {
                    var accepted = 0
                    for (p in requested) {
                        try {
                            val resolved = api.streams(p, chosenVideo?.id ?: 127)
                            val v = resolved.video.firstOrNull { chosenVideo != null && it.id == chosenVideo.id && it.codecFamily == chosenVideo.codecFamily }
                            val a = resolved.audio.firstOrNull { it.id == chosenAudio?.id }
                            actions.download(detail, p, chosenMode, v, a)
                            accepted++
                            message = "已加入 $accepted / ${requested.size} 个分集"
                        } catch (c: CancellationException) { throw c }
                        catch (e: Exception) { throw BangumiException("已加入 $accepted 个分集；${p.title}：${bangumiError(e)}") }
                    }
                    "已加入 $accepted 个下载任务"
                }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> BiliChoice(label: String, values: List<T>, selected: T?, text: (T) -> String, enabled: Boolean = true, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { if (enabled && values.isNotEmpty()) expanded = !expanded }) {
        OutlinedTextField(value = selected?.let(text) ?: "无可用选项", onValueChange = {}, readOnly = true,
            label = { Text(label) }, enabled = enabled && values.isNotEmpty(), singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth())
        ExposedDropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            values.forEach { value -> DropdownMenuItem(text = { Text(text(value)) }, onClick = { expanded = false; choose(value) }) }
        }
    }
}
