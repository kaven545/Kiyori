package com.kiyori.feature.bilibili

import com.kiyori.ui.components.KiyoriExposedDropdownMenu

import android.content.ClipData
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiException
import com.kiyori.platform.bilibili.BiliDetail
import com.kiyori.platform.bilibili.BiliDownloadMode
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliPart
import com.kiyori.platform.bilibili.BiliStreams
import com.kiyori.platform.bilibili.BiliSubtitle
import com.kiyori.platform.bilibili.BiliSubtitleFormat
import com.kiyori.platform.bilibili.bangumiError
import com.kiyori.platform.bilibili.biliSize
import com.kiyori.platform.bilibili.text
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliDetailContent(detail: BiliDetail, api: BiliLibraryApi, active: Boolean, onDownloads: () -> Unit,
    onComments: (BiliPart) -> Unit, onSeason: ((Long) -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = remember { BiliLibraryActions(context.applicationContext, api) }
    val clipboard = LocalClipboard.current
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
    var automaticallyPlayedPart by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(BiliDownloadMode.MERGED) }
    var format by rememberSaveable { mutableStateOf(BiliSubtitleFormat.SRT) }
    var subtitleLanguage by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var actionJob by remember { mutableStateOf<Job?>(null) }
    var actionGeneration by remember { mutableLongStateOf(0) }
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
            // 封面点击已经表达播放意图；只消费一次，不因账号刷新、画质选择或返回详情重播。
            if (automaticallyPlayedPart != part.key) {
                val video = result.video.firstOrNull { it.key == videoKey }
                if (video != null) {
                    automaticallyPlayedPart = part.key
                    try {
                        actions.play(detail, part, video, result.audio.firstOrNull { it.key == audioKey }, result,
                            com.kiyori.runtime.player.PlayerPresentation.FLOATING_PLAYER)
                    } catch (e: Exception) { message = bangumiError(e) }
                }
            }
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
    LaunchedEffect(active) { if (!active) { actionGeneration++; actionJob?.cancel(); busy = false; batch = false; selectPart = false } }
    val video = streams?.video?.firstOrNull { it.key == videoKey }
    val audio = streams?.audio?.firstOrNull { it.key == audioKey }
    val canDownload = !busy && video?.preview != true && audio?.preview != true &&
        (if (mode == BiliDownloadMode.AUDIO) audio != null else video != null) &&
        (mode != BiliDownloadMode.MERGED || audio != null)
    fun runAction(operation: suspend () -> String) {
        if (busy || !active) return
        busy = true; message = null
        val generation = ++actionGeneration
        actionJob = scope.launch {
            try { val result = operation(); if (generation == actionGeneration) message = result }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { if (generation == actionGeneration) message = if (e is IllegalStateException) "任务未能启动，请检查下载管理中的错误后重试" else bangumiError(e) }
            finally { if (generation == actionGeneration) busy = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(state = listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = if (busy) 96.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            if (detail.seasonId > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(detail.cover, null, Modifier.width(92.dp).aspectRatio(0.72f).clip(KiyoriUiShapes.control), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectionContainer { Text(detail.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    if (detail.subtitle.isNotBlank()) Text(detail.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    if (detail.metadata.isNotBlank()) Text(detail.metadata, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (detail.score.isNotBlank()) {
                            Icon(Icons.Outlined.StarOutline, null, Modifier.size(16.dp), tint = kiyoriIconColor(Icons.Outlined.StarOutline))
                            Text("${detail.score} 分 ·", style = MaterialTheme.typography.labelMedium)
                        }
                        Text("${detail.parts.size} 集可选", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                AsyncImage(detail.cover, null, Modifier.fillMaxWidth().heightIn(max = 200.dp).aspectRatio(16f / 9f).clip(KiyoriUiShapes.control), contentScale = ContentScale.Crop)
                SelectionContainer { Text(detail.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp)) }
            }
            if (detail.author.isNotBlank()) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.AccountCircle, null, Modifier.size(16.dp), tint = kiyoriIconColor(Icons.Outlined.AccountCircle))
                Text(detail.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (detail.statistics.isNotBlank()) Text(detail.statistics, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            part?.let { p ->
                Row {
                    TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", if (p.epId > 0) "ep${p.epId}" else p.bvid))); message = "已复制资源编号" } }) { Text(if (p.epId > 0) "ep${p.epId}" else p.bvid, style = MaterialTheme.typography.bodySmall) }
                    TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", p.referer))); message = "已复制当前分集链接" } }) {
                        Icon(Icons.Outlined.Link, null, Modifier.size(16.dp), tint = kiyoriIconColor(Icons.Outlined.Link))
                        Spacer(Modifier.width(4.dp)); Text("复制链接", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            var expanded by rememberSaveable { mutableStateOf(false) }
            var descriptionOverflow by remember { mutableStateOf(false) }
            if (detail.description.isNotBlank()) {
                SelectionContainer { Text(detail.description, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    onTextLayout = { if (!expanded) descriptionOverflow = it.hasVisualOverflow }) }
                if (expanded || descriptionOverflow) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起简介" else "展开简介", style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (detail.seasons.size > 1 && onSeason != null) item {
            Text("系列作品", style = MaterialTheme.typography.titleSmall)
            LazyRow(state = rememberLazyListState(initialFirstVisibleItemIndex = detail.seasons.indexOfFirst { it.id == detail.seasonId }.coerceAtLeast(0)),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(detail.seasons, key = { it.id }) { season ->
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = season.title,
                        selected = season.id == detail.seasonId,
                        enabled = !busy,
                        onClick = { if (season.id != detail.seasonId) onSeason(season.id) },
                        compact = true,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                }
            }
        }
        if (part == null) item { Text("该内容没有可用分集", color = MaterialTheme.colorScheme.error) }
        else {
            item {
                com.kiyori.ui.components.KiyoriGlassCard(onClick = { onComments(part) }, enabled = !busy && part.aid > 0, modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(20.dp), tint = kiyoriIconColor(Icons.Outlined.ChatBubbleOutline))
                        Column(Modifier.weight(1f)) {
                            Text("评论区", style = MaterialTheme.typography.titleSmall)
                            Text(if (part.aid > 0) part.title else "当前内容未提供评论标识", maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.ChevronRight, "查看评论", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                com.kiyori.ui.components.KiyoriGlassCard(onClick = { selectedParts = setOf(part.key); selectPart = true }, enabled = !busy && detail.parts.size > 1, modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.VideoLibrary, null, Modifier.size(20.dp), tint = kiyoriIconColor(Icons.Outlined.VideoLibrary))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("分集 ${partIndex + 1} / ${detail.parts.size}" + if (part.section.isNotBlank()) " · ${part.section}" else "",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(part.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (detail.parts.size > 1) {
                            Text("选集", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                BiliDetailHeading("播放与下载", Icons.Outlined.PlayCircle)
            }
            item {
                if (streamsError != null) BiliError(streamsError!!) { version++ }
                else if (streams == null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val videos = streams!!.video
                    Text("可选清晰度和音质取决于当前账号权限", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (video?.preview == true || audio?.preview == true) Text("当前账号仅可试看，无法下载完整内容。请检查登录与会员权限。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    BiliChoice("清晰度", videos.distinctBy { it.id }, videos.firstOrNull { it.id == video?.id }, { it.label }, !busy) { choice ->
                        videoKey = (videos.firstOrNull { it.id == choice.id && it.codecFamily == video?.codecFamily } ?: choice).key
                    }
                    BiliChoice("视频编码", videos.filter { it.id == video?.id }, video, { it.codecLabel }, !busy) { videoKey = it.key }
                    BiliChoice("音质", streams!!.audio, audio, { "${it.label} · ${it.codecLabel}" }, !busy) { audioKey = it.key }
                    video?.let { v -> Text(listOf(if (v.width > 0) "${v.width} × ${v.height}" else "", v.frameRate.takeIf { it.isNotBlank() }?.let { "$it fps" }.orEmpty(), "${v.bandwidth / 1000} kbps").filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Button(onClick = { runAction { actions.play(detail, part, requireNotNull(video), audio, requireNotNull(streams)); "已打开播放器" } }, enabled = !busy && video != null,
                        modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("使用内置播放器播放", style = MaterialTheme.typography.bodyMedium)
                    }
                    BiliChoice("下载内容", BiliDownloadMode.entries, mode, { it.label }, !busy) { mode = it }
                    val bitrate = (if (mode != BiliDownloadMode.AUDIO) video?.bandwidth ?: 0 else 0) + (if (mode != BiliDownloadMode.VIDEO) audio?.bandwidth ?: 0 else 0)
                    if (part.duration > 0 && bitrate > 0) Text("预计大小 ${biliSize(bitrate * part.duration / 8)} · 以实际文件为准", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { runAction { actions.download(detail, part, mode, video, audio); "已加入下载任务" } },
                            enabled = canDownload,
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("下载本集", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (detail.parts.size > 1) OutlinedButton(onClick = { selectedParts = setOf(part.key); batch = true }, enabled = canDownload,
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text("批量选集", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            item {
                HorizontalDivider()
                BiliDetailHeading("字幕下载", Icons.Outlined.Subtitles, Modifier.padding(top = 10.dp))
            }
            item {
                if (subtitleError != null) BiliError(subtitleError!!) { subtitleVersion++ }
                else if (subtitlesLoading) Text("正在读取字幕…", style = MaterialTheme.typography.bodySmall)
                else if (subtitles.isEmpty()) Text("当前分集没有可用字幕", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BiliChoice("字幕语言", subtitles, subtitles.firstOrNull { it.language == subtitleLanguage }, { it.title }, !busy) { subtitleLanguage = it.language }
                    BiliChoice("字幕格式", BiliSubtitleFormat.entries, format, { it.name }, !busy) { format = it }
                    OutlinedButton(onClick = { runAction {
                        actions.subtitle(detail, part, subtitles.first { it.language == subtitleLanguage }, format)
                        "字幕已加入下载任务"
                    } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("下载所选字幕") }
                    if (subtitles.size > 1) TextButton(onClick = { runAction {
                        var accepted = 0
                        for (subtitle in subtitles) {
                            currentCoroutineContext().ensureActive()
                            actions.subtitle(detail, part, subtitle, format); accepted++
                            message = "已加入 $accepted / ${subtitles.size} 份字幕"
                        }
                        "全部 ${subtitles.size} 份字幕已加入下载"
                    } }, enabled = !busy) { Text("下载全部语言") }
                }
            }
        }
        if (part != null) item {
            HorizontalDivider()
            BiliDetailHeading("附加资源", Icons.Outlined.Folder, Modifier.padding(top = 10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { runAction { actions.cover(detail, part); "封面已加入下载" } }, enabled = !busy && detail.cover.isNotBlank()) { Text("下载封面", style = MaterialTheme.typography.bodyMedium) }
                OutlinedButton(onClick = { runAction { actions.danmaku(detail, part); "弹幕快照已加入下载" } }, enabled = !busy) { Text("弹幕 XML", style = MaterialTheme.typography.bodyMedium) }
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
                    TextButton(onClick = { actionGeneration++; actionJob?.cancel(); busy = false; message = "已停止，已加入的下载任务保留" }) { Text("停止") }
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
                            currentCoroutineContext().ensureActive()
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
    LaunchedEffect(enabled, values) { if (!enabled || values.isEmpty()) expanded = false }
    ExposedDropdownMenuBox(expanded, { if (enabled && values.isNotEmpty()) expanded = !expanded }) {
        Surface(modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled && values.isNotEmpty()).fillMaxWidth(),
            shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(selected?.let(text) ?: "无可用选项", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled && values.isNotEmpty()) 1f else 0.38f))
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        KiyoriExposedDropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            values.forEach { value -> com.kiyori.ui.components.KiyoriMenuItem(text = { Text(text(value)) }, onClick = { expanded = false; choose(value) }) }
        }
    }
}

@Composable
private fun BiliDetailHeading(title: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = kiyoriIconColor(icon))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}
