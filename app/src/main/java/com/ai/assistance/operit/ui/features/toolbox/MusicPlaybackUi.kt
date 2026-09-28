package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import kotlinx.coroutines.*

private fun toggleMusic(session: PlayerSession) {
    if (session.music.value.resolving || (session.state.value.presentation == PlayerPresentation.AUDIO_ONLY && !session.state.value.paused)) session.setPaused(true)
    else if (session.music.value.queue.isNotEmpty() && session.state.value.runtimeState != PlayerRuntimeState.CLOSING) session.resumeMusic()
}

@Composable
internal fun MusicBottomBar(session: PlayerSession, onOpen: () -> Unit, onQueue: () -> Unit) {
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    val current = music.queue.getOrNull(music.index)
    val track = MusicWorkspace.track(current)
    val owns = state.presentation == PlayerPresentation.AUDIO_ONLY && !music.resolving && state.request?.originalSource == current?.originalSource
    val playing = owns && !state.paused
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            if (music.resolving || (state.presentation == PlayerPresentation.AUDIO_ONLY && state.loading)) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { if (state.durationSeconds > 0 && owns) (state.positionSeconds / state.durationSeconds).toFloat().coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                MusicCover(track?.cover.orEmpty(), Modifier.size(44.dp).clip(CircleShape))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(current?.title ?: "未在播放", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(if (music.resolving) "正在解析音源…" else current?.artist ?: "选择喜欢的歌曲", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { toggleMusic(session) }, enabled = current != null) { Icon(if (playing) Icons.Filled.PauseCircle else Icons.Filled.PlayCircleOutline, if (playing) "暂停" else "播放") }
                IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.MusicSongPage(session: PlayerSession, workspace: MusicWorkspace, onBack: () -> Unit, onQueue: () -> Unit, onMenu: (MusicTrack) -> Unit) {
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    val request = music.queue.getOrNull(music.index)
    val track = MusicWorkspace.track(request)
    val owns = state.presentation == PlayerPresentation.AUDIO_ONLY && !music.resolving && state.request?.originalSource == request?.originalSource
    val playing = owns && !state.paused
    val pager = rememberPagerState { 2 }
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(view, lifecycle, pager.currentPage, workspace.flag("lyric.keepAwake")) {
        if (pager.currentPage == 1 && workspace.flag("lyric.keepAwake")) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            try { awaitCancellation() } finally { view.keepScreenOn = previous }
        }
    }
    var lyric by remember(track?.key) { mutableStateOf<Pair<String, String>?>(null) }
    var lyricError by remember(track?.key) { mutableStateOf<String?>(null) }
    var lyricRevision by remember { mutableIntStateOf(0) }
    var timer by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track?.key, lyricRevision) {
        if (track != null) try { lyric = workspace.lyrics(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { lyricError = "歌词加载失败，点此重试" }
    }
    TopAppBar(title = { Column {
        Text(request?.title ?: "歌曲详情", maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(request?.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1)
    } }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.KeyboardArrowDown, "返回音乐列表") } },
        actions = { IconButton(onClick = { track?.let(onMenu) }, enabled = track != null) { Icon(Icons.Filled.MoreVert, "歌曲操作") } })
    HorizontalPager(pager, Modifier.weight(1f)) { index ->
        if (index == 0) BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val coverSize = minOf(maxWidth * 0.72f, maxHeight * 0.72f, 340.dp)
            val rotation = remember { Animatable(0f) }
            LaunchedEffect(playing, workspace.flag("detail.spin")) {
                if (playing && workspace.flag("detail.spin")) while (isActive) {
                    rotation.animateTo(rotation.value + 360f, tween(24000, easing = LinearEasing))
                    rotation.snapTo(rotation.value % 360f)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MusicCover(track?.cover.orEmpty(), Modifier.size(coverSize).rotate(rotation.value).clip(CircleShape))
                Spacer(Modifier.height(24.dp))
                val previewLines = remember(lyric) { parseMusicLrc(lyric?.first.orEmpty()) }
                val previewPosition = (if (owns) state.positionSeconds else music.positionSeconds) + workspace.number("lyric.offset", 0.0)
                val preview = previewLines.lastOrNull { it.seconds <= previewPosition }?.text?.takeIf { it.isNotBlank() }
                Text(preview ?: "向左滑动查看歌词", Modifier.padding(horizontal = 24.dp).clickable { scope.launch { pager.animateScrollToPage(1) } }, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val lines = remember(lyric) { parseMusicLrc(lyric?.first.orEmpty()) }
            val translated = remember(lyric) { parseMusicLrc(lyric?.second.orEmpty()).associateBy { it.seconds } }
            val position = (if (owns) state.positionSeconds else music.positionSeconds) + workspace.number("lyric.offset", 0.0)
            val active = lines.indexOfLast { it.seconds <= position }
            val list = rememberLazyListState()
            var follow by remember(track?.key) { mutableStateOf(true) }
            LaunchedEffect(active, follow) { if (follow && active >= 0 && !list.isScrollInProgress) list.animateScrollToItem((active - 2).coerceAtLeast(0)) }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = { follow = !follow }) { Text(if (follow) "跟随歌词" else "恢复跟随") } }
                if (lines.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(lyricError ?: if (lyric == null && track != null) "正在加载歌词…" else lyric?.first?.takeIf { it.isNotBlank() } ?: "暂无歌词",
                        Modifier.padding(24.dp).clickable { lyricError = null; lyricRevision++ }, textAlign = TextAlign.Center)
                } else LazyColumn(state = list, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 64.dp)) {
                    itemsIndexed(lines) { i, line ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = owns) { session.seekTo((line.seconds - workspace.number("lyric.offset", 0.0)).coerceAtLeast(0.0)) }.padding(horizontal = 28.dp, vertical = 14.dp)) {
                            Text(line.text, Modifier.fillMaxWidth(), fontSize = workspace.number("lyric.size", 20.0).toFloat().sp,
                                color = if (i == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = if (workspace.flag("lyric.center")) TextAlign.Center else TextAlign.Start)
                            if (workspace.flag("lyric.translation")) translated[line.seconds]?.let { translation ->
                                Text(translation.text, Modifier.fillMaxWidth().padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium,
                                    textAlign = if (workspace.flag("lyric.center")) TextAlign.Center else TextAlign.Start)
                            }
                        }
                    }
                }
            }
        }
    }
    (music.error ?: state.error.takeIf { owns })?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
    Column(Modifier.padding(horizontal = 24.dp)) {
        val duration = if (owns) state.durationSeconds.coerceAtLeast(0.0) else track?.duration ?: 0.0
        var seek by remember(request?.requestId) { mutableStateOf<Float?>(null) }
        Slider(seek ?: (if (owns) state.positionSeconds else music.positionSeconds).toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
            onValueChange = { seek = it }, valueRange = 0f..duration.toFloat().coerceAtLeast(1f), enabled = owns && duration > 0,
            onValueChangeFinished = { seek?.let { session.seekTo(it.toDouble()) }; seek = null })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(musicTime(if (owns) state.positionSeconds else music.positionSeconds), style = MaterialTheme.typography.labelSmall)
            Text(if (music.resolving) "正在解析音源…" else musicTime(duration), style = MaterialTheme.typography.labelSmall)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { session.setMusicRepeat(MusicRepeatMode.entries[(music.repeat.ordinal + 1) % MusicRepeatMode.entries.size]) }) {
                Icon(when (music.repeat) { MusicRepeatMode.ONE -> Icons.Filled.RepeatOne; MusicRepeatMode.SHUFFLE -> Icons.Filled.Shuffle; else -> Icons.Filled.Repeat }, "播放模式：${music.repeat.label()}", tint = if (music.repeat == MusicRepeatMode.OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { if (music.index > 0) session.playMusicItem(music.index - 1) else session.playMusicItem(music.queue.lastIndex) }, enabled = music.queue.isNotEmpty() && (music.index > 0 || music.repeat != MusicRepeatMode.OFF)) { Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(32.dp)) }
            FilledIconButton(onClick = { toggleMusic(session) }, enabled = request != null, modifier = Modifier.size(64.dp)) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停" else "播放", Modifier.size(40.dp)) }
            IconButton(onClick = { nextMusicIndex(music.index, music.queue.size, if (music.repeat == MusicRepeatMode.ONE) MusicRepeatMode.ALL else music.repeat)?.let(session::playMusicItem) }, enabled = music.queue.isNotEmpty() && (music.index < music.queue.lastIndex || music.repeat != MusicRepeatMode.OFF)) { Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(32.dp)) }
            IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = { track?.let(workspace::toggleFavorite) }, enabled = track != null) { Icon(if (workspace.favorites.any { it.key == track?.key }) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "收藏歌曲") }
            IconButton(onClick = { track?.let(onMenu) }, enabled = track != null) { Icon(Icons.Filled.Download, "下载歌曲或歌词") }
            IconButton(onClick = { timer = true }) { Icon(Icons.Filled.Timer, "定时停止", tint = if (workspace.sleepDeadline > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
            IconButton(onClick = { workspace.tab = "设置"; onBack() }) { Icon(Icons.Filled.Tune, "播放设置") }
        }
    }
    if (timer) AlertDialog(onDismissRequest = { timer = false }, title = { Text("定时停止播放") }, text = {
        Column { listOf(0, 15, 30, 45, 60, 90).forEach { minutes -> TextButton(onClick = { workspace.sleep(minutes); timer = false }) { Text(if (minutes == 0) "关闭定时" else "$minutes 分钟后暂停") } } }
    }, confirmButton = {})
}

internal fun MusicRepeatMode.label(): String = when (this) { MusicRepeatMode.OFF -> "顺序播放"; MusicRepeatMode.ONE -> "单曲循环"; MusicRepeatMode.ALL -> "列表循环"; MusicRepeatMode.SHUFFLE -> "随机播放" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicQueueSheet(session: PlayerSession, onDismiss: () -> Unit) {
    val music by session.music.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放队列 · ${music.queue.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { session.stopMusic(); onDismiss() }) { Text("清空") }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(music.queue, key = { i, request -> "$i:${request.requestId}" }) { index, request ->
                ListItem(headlineContent = { Text(request.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (index == music.index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                    supportingContent = { Text(request.artist.orEmpty()) }, leadingContent = { Text("${index + 1}") },
                    trailingContent = { IconButton(onClick = { session.removeMusicItem(index) }) { Icon(Icons.Filled.Close, "从队列移除${request.title}") } },
                    modifier = Modifier.clickable { session.playMusicItem(index) })
            }
        }
    }
}

@Composable
internal fun MusicDownloads(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    var tasks by remember { mutableStateOf(manager.snapshotTasks().filter { it.sessionId == "kiyori.music" }) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(manager) { while (isActive) { tasks = manager.snapshotTasks().filter { it.sessionId == "kiyori.music" }; delay(1000) } }
    LazyColumn(modifier) {
        error?.let { item { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
        if (tasks.isEmpty()) item { Text("暂无音乐下载任务", Modifier.padding(24.dp)) }
        itemsIndexed(tasks, key = { _, task -> task.id }) { _, task ->
            ListItem(headlineContent = { Text(task.fileName, maxLines = 2) }, supportingContent = {
                Text("${when (task.status) { BrowserDownloadStatus.QUEUED -> "排队中"; BrowserDownloadStatus.CONNECTING -> "连接中"; BrowserDownloadStatus.DOWNLOADING -> "下载中"; BrowserDownloadStatus.PAUSED -> "已暂停"; BrowserDownloadStatus.COMPLETED -> "已完成"; BrowserDownloadStatus.FAILED -> "失败"; BrowserDownloadStatus.CANCELED -> "已取消" }} · ${task.downloadedBytes / 1024} KB" + (task.errorMessage?.let { "\n$it" } ?: ""))
            }, trailingContent = {
                TextButton(onClick = {
                    try { when (task.status) {
                        BrowserDownloadStatus.COMPLETED -> manager.openDownloadedFile(task.id)
                        BrowserDownloadStatus.PAUSED -> manager.performAction(task.id, BrowserDownloadAction.RESUME)
                        BrowserDownloadStatus.FAILED, BrowserDownloadStatus.CANCELED -> manager.performAction(task.id, BrowserDownloadAction.RETRY)
                        else -> manager.performAction(task.id, BrowserDownloadAction.PAUSE)
                    } } catch (_: Exception) { error = "下载操作失败，请重试" }
                }) { Text(when (task.status) { BrowserDownloadStatus.COMPLETED -> "打开"; BrowserDownloadStatus.PAUSED -> "继续"; BrowserDownloadStatus.FAILED, BrowserDownloadStatus.CANCELED -> "重试"; else -> "暂停" }) }
            })
        }
    }
}
