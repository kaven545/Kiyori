package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_HORIZONTAL_PADDING_DP
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_TOP_PADDING_DP
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_BOTTOM_PADDING_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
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
    if (session.music.value.resolving || projectMusicSystem(session.state.value, session.music.value).controls.canPause) session.pauseMusic()
    else if (session.music.value.queue.isNotEmpty() && session.state.value.runtimeState != PlayerRuntimeState.CLOSING) session.resumeMusic()
}

@Composable
internal fun MusicBottomBar(session: PlayerSession, onOpen: () -> Unit, onQueue: () -> Unit) {
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    val current = music.queue.getOrNull(music.index)
    val track = MusicWorkspace.getInstance(LocalContext.current).localTrack(MusicWorkspace.track(current))
    val projection = projectMusicSystem(state, music)
    val owns = projection.ownsRuntime
    Surface(color = MaterialTheme.colorScheme.background, tonalElevation = 0.dp, shadowElevation = 0.dp, modifier = Modifier.fillMaxWidth()) {
        Box {
            // 系统安全区由父容器消费；内容高度与软件/浏览器底栏相同，细进度覆盖顶边，不额外增高。
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onOpen)
                .padding(horizontal = WEB_SESSION_BROWSER_BOTTOM_HORIZONTAL_PADDING_DP.dp)
                .padding(top = WEB_SESSION_BROWSER_BOTTOM_TOP_PADDING_DP.dp, bottom = WEB_SESSION_BROWSER_BOTTOM_BOTTOM_PADDING_DP.dp)
                .height(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp), verticalAlignment = Alignment.CenterVertically) {
                MusicCover(track?.cover.orEmpty(), Modifier.size(36.dp).clip(CircleShape))
                Column(Modifier.weight(1f).padding(start = 8.dp, end = 4.dp)) {
                    Text(track?.title ?: current?.title ?: "未在播放", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, lineHeight = 16.sp)
                    Text(music.error ?: state.error.takeIf { owns } ?: if (music.resolving) "正在解析音源…" else if (state.hasMedia && state.presentation != PlayerPresentation.AUDIO_ONLY && current != null) "视频播放中 · 点击播放恢复音乐" else current?.artist?.takeIf { it.isNotBlank() } ?: "选择喜欢的歌曲", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 10.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val actionModifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp)
                val iconModifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp)
                val colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = { toggleMusic(session) }, enabled = current != null && state.runtimeState != PlayerRuntimeState.CLOSING, modifier = actionModifier, colors = colors) {
                    Icon(if (music.resolving) Icons.Outlined.Close else if (projection.controls.canPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (music.resolving) "取消解析" else if (projection.controls.canPause) "暂停" else "播放", iconModifier)
                }
                IconButton(onClick = {
                    nextMusicIndex(music.index, music.queue.size, if (music.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else music.repeat)?.let(session::playMusicItem)
                }, enabled = music.queue.isNotEmpty() && (music.index < music.queue.lastIndex || music.repeat != MusicRepeatMode.OFF), modifier = actionModifier, colors = colors) {
                    Icon(Icons.Rounded.SkipNext, "下一首", iconModifier)
                }
                IconButton(onClick = onQueue, modifier = actionModifier, colors = colors) { Icon(Icons.AutoMirrored.Outlined.QueueMusic, "播放队列", iconModifier) }
            }
            }
            if (music.resolving || projection.status == MusicSystemStatus.BUFFERING) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter), color = MaterialTheme.colorScheme.primary)
            else LinearProgressIndicator(
                progress = { if (projection.metadata.durationMillis > 0) (projection.positionMillis.toDouble() / projection.metadata.durationMillis).toFloat().coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter), color = MaterialTheme.colorScheme.primary,
                gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.MusicSongPage(session: PlayerSession, workspace: MusicWorkspace, onBack: () -> Unit, onQueue: () -> Unit, onMenu: (MusicTrack) -> Unit, onDownload: (MusicTrack) -> Unit, onComments: (MusicTrack) -> Unit, visible: Boolean = true) {
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    val request = music.queue.getOrNull(music.index)
    val track = workspace.localTrack(MusicWorkspace.track(request))
    val projection = projectMusicSystem(state, music)
    val owns = projection.ownsRuntime
    val playing = projection.status == MusicSystemStatus.PLAYING
    val pager = rememberPagerState { 2 }
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(view, lifecycle, pager.currentPage, workspace.flag("lyric.keepAwake"), visible) {
        if (visible && pager.currentPage == 1 && workspace.flag("lyric.keepAwake")) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            try { awaitCancellation() } finally { view.keepScreenOn = previous }
        }
    }
    var lyric by remember(track?.key) { mutableStateOf<Pair<String, String>?>(null) }
    var lyricError by remember(track?.key) { mutableStateOf<String?>(null) }
    var lyricRevision by remember { mutableIntStateOf(0) }
    var timer by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var modeNotice by remember { mutableStateOf<String?>(null) }
    var modeRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(modeRevision) { if (modeNotice != null) { delay(2_000); modeNotice = null } }
    val lyricAlign = when (workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")) { "right" -> TextAlign.End; "center" -> TextAlign.Center; else -> TextAlign.Start }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track?.key, workspace.localDetails[track?.localUri], lyricRevision) {
        lyricError = null
        lyric = null
        if (track != null) try { lyric = workspace.lyrics(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { lyricError = "歌词加载失败，点此重试" }
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
    // 横屏/大字体时允许整页滚动，不能让固定控制区把歌词/封面压成零高度。
    val compact = maxHeight < 560.dp
    Column(Modifier.fillMaxSize().then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
    TopAppBar(title = { Column {
        key(track?.key, request?.title) {
            Text(track?.title ?: request?.title ?: "歌曲详情", modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, fontSize = 14.sp)
        }
        Text(track?.artist ?: request?.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1)
    } }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.KeyboardArrowDown, "返回音乐列表") } },
        actions = {
            IconButton(onClick = { timer = true }) { Icon(Icons.Outlined.Timer, "定时停止", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = { settings = true }) { Icon(Icons.Outlined.Tune, "播放器设置", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        })
    HorizontalPager(pager, if (compact) Modifier.height(280.dp).fillMaxWidth() else Modifier.weight(1f)) { index ->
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
            if (lines.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(lyricError ?: if (lyric == null && track != null) "正在加载歌词…" else lyric?.first?.takeIf { it.isNotBlank() } ?: "暂无歌词", textAlign = TextAlign.Center)
                    if (lyricError != null) TextButton(onClick = { lyricError = null; lyricRevision++ }) { Text("重试") }
                }
            } else MusicLyricsView(track?.key, lines, translated, active, workspace.number("lyric.size", 18.0).toFloat(),
                lyricAlign, workspace.flag("lyric.translation"), workspace.flag("lyric.seek"), projection.controls.canSeek,
                playing, visible && pager.currentPage == 1 && !settings && !timer,
                workspace.number("lyric.offset", 0.0), session::seekTo)
        }
    }
    if (track?.localUri?.isNotBlank() == true) MusicLocalMatchControl(track, workspace)
    (music.error ?: state.error.takeIf { owns })?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
    Column(Modifier.padding(horizontal = 24.dp)) {
        val duration = if (owns) state.durationSeconds.coerceAtLeast(0.0) else track?.duration ?: 0.0
        val loadedRequestId = state.request?.requestId
        var seek by remember(loadedRequestId, request?.requestId, projection.controls.canSeek) { mutableStateOf<Float?>(null) }
        MusicThinSlider(seek ?: (if (owns) state.positionSeconds else music.positionSeconds).toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
            change = { seek = it }, range = 0f..duration.toFloat().coerceAtLeast(1f), enabled = projection.controls.canSeek,
            modifier = Modifier.offset(y = 6.dp), keepThemeColor = true,
            finish = {
                // 拖动期间可能已切曲，旧指针抬起不能跳转新加载的歌曲。
                if (session.state.value.request?.requestId == loadedRequestId &&
                    projectMusicSystem(session.state.value, session.music.value).controls.canSeek) {
                    seek?.let { session.seekTo(it.toDouble()) }
                }
                seek = null
            })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(musicTime(seek?.toDouble() ?: if (owns) state.positionSeconds else music.positionSeconds), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            Text(musicPlaybackQualityLabel(music, track?.localUri?.isNotBlank() == true), Modifier.weight(2f),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(musicTime(duration), Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                val next = session.music.value.repeat.next()
                session.setMusicRepeat(next); modeNotice = next.label(); modeRevision++
            }) {
                Icon(when (music.repeat) { MusicRepeatMode.ONE -> Icons.Outlined.RepeatOne; MusicRepeatMode.SHUFFLE -> Icons.Outlined.Shuffle; MusicRepeatMode.SINGLE -> Icons.Outlined.LooksOne; MusicRepeatMode.OFF -> Icons.AutoMirrored.Outlined.PlaylistPlay; MusicRepeatMode.ALL -> Icons.Outlined.Repeat }, "播放模式：${music.repeat.label()}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary), onClick = { session.playMusicItem(if (music.index > 0) music.index - 1 else music.queue.lastIndex) }, enabled = music.queue.isNotEmpty() && (music.index > 0 || music.repeat != MusicRepeatMode.OFF)) { Icon(Icons.Rounded.SkipPrevious, "上一首", Modifier.size(36.dp)) }
            IconButton(colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary), onClick = { toggleMusic(session) }, enabled = request != null && state.runtimeState != PlayerRuntimeState.CLOSING, modifier = Modifier.size(60.dp)) { Icon(if (music.resolving) Icons.Outlined.Close else if (projection.controls.canPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (music.resolving) "取消解析" else if (projection.controls.canPause) "暂停" else "播放", Modifier.size(52.dp)) }
            IconButton(colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary), onClick = { nextMusicIndex(music.index, music.queue.size, if (music.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else music.repeat)?.let(session::playMusicItem) }, enabled = music.queue.isNotEmpty() && (music.index < music.queue.lastIndex || music.repeat != MusicRepeatMode.OFF)) { Icon(Icons.Rounded.SkipNext, "下一首", Modifier.size(36.dp)) }
            IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Outlined.QueueMusic, "播放队列", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    // 与软件/浏览器底栏共用 16dp 边距和五等分槽位，不受进度条的 24dp 内边距影响。
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = WEB_SESSION_BROWSER_BOTTOM_HORIZONTAL_PADDING_DP.dp)
        .padding(top = WEB_SESSION_BROWSER_BOTTOM_TOP_PADDING_DP.dp, bottom = WEB_SESSION_BROWSER_BOTTOM_BOTTOM_PADDING_DP.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { MusicDesktopLyricButton(workspace) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val favorite = workspace.favorites.any { it.key == track?.key }
            IconButton(modifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp), onClick = { track?.let(workspace::toggleFavorite) }, enabled = track != null && workspace.canEdit) {
                Icon(if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, if (favorite) "取消收藏" else "收藏歌曲", Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp),
                    tint = if (favorite) KiyoriSemanticTone.RED.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(modifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp), onClick = { track?.let(onDownload) }, enabled = track != null && track.localUri.isBlank()) { Icon(Icons.Outlined.FileDownload, "下载歌曲", Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(modifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp), onClick = { track?.let(onComments) }, enabled = track != null) { Icon(Icons.Outlined.ChatBubbleOutline, "歌曲评论", Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(modifier = Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp), onClick = { track?.let(onMenu) }, enabled = track != null) { Icon(Icons.Outlined.MoreHoriz, "更多歌曲操作", Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    }
    }
    modeNotice?.let { message ->
        Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 3.dp) { Text(message, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), fontSize = 12.sp) }
    }
    }
    if (settings) MusicPlayerSettingsDrawer(session, workspace) { settings = false }
    if (timer) MusicDrawer("定时停止播放", { timer = false }) { close ->
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { listOf(0, 15, 30, 45, 60, 90).forEach { minutes ->
            MusicActionRow(if (minutes == 0) "关闭定时" else "$minutes 分钟后暂停", Icons.Outlined.Timer) { workspace.sleep(minutes); close() }
        } }
    }
}

internal fun MusicRepeatMode.label(): String = when (this) { MusicRepeatMode.OFF -> "顺序播放"; MusicRepeatMode.ONE -> "单曲循环"; MusicRepeatMode.ALL -> "列表循环"; MusicRepeatMode.SHUFFLE -> "随机播放"; MusicRepeatMode.SINGLE -> "单曲播放" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicQueueSheet(session: PlayerSession, onDismiss: () -> Unit) {
    val music by session.music.collectAsState()
    MusicDrawer("播放队列 · ${music.queue.size}", onDismiss) { close ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(music.repeat.label(), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            TextButton(onClick = { session.stopMusic(); close() }) { Text("清空") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            if (music.queue.isEmpty()) item { Text("队列为空，选择歌曲开始播放", Modifier.padding(24.dp)) }
            itemsIndexed(music.queue, key = { i, request -> "$i:${request.requestId}" }) { index, request ->
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { session.playMusicItem(index) }.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}", Modifier.widthIn(min = 24.dp).padding(end = 4.dp), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(request.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (index == music.index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Text(request.artist.orEmpty(), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                        var menu by remember(request.requestId, index) { mutableStateOf(false) }
                        Row {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "调整${request.title}的队列位置") }
                                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("上移") }, enabled = index > 0,
                                        onClick = { menu = false; session.moveMusicItem(index, index - 1) })
                                    DropdownMenuItem(text = { Text("下移") }, enabled = index < music.queue.lastIndex,
                                        onClick = { menu = false; session.moveMusicItem(index, index + 1) })
                                }
                            }
                            IconButton(onClick = { session.removeMusicItem(index) }) { Icon(Icons.Filled.Close, "从队列移除${request.title}") }
                        }
                }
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
    var deleteTask by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(manager, lifecycle) { lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
        while (isActive) { tasks = manager.snapshotTasks().filter { it.sessionId == "kiyori.music" }; delay(1000) }
    } }
    LazyColumn(modifier) {
        error?.let { item { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
        if (tasks.isEmpty()) item { Text("暂无音乐下载任务", Modifier.padding(24.dp)) }
        itemsIndexed(tasks, key = { _, task -> task.id }) { _, task ->
            ListItem(headlineContent = { Text(task.fileName, maxLines = 2) }, supportingContent = {
                Text("${when (task.status) { BrowserDownloadStatus.QUEUED -> "排队中"; BrowserDownloadStatus.CONNECTING -> "连接中"; BrowserDownloadStatus.DOWNLOADING -> if (task.musicProcessing) "正在保存音频与附加信息" else "下载中"; BrowserDownloadStatus.PAUSED -> "已暂停"; BrowserDownloadStatus.COMPLETED -> "已完成"; BrowserDownloadStatus.FAILED -> "失败"; BrowserDownloadStatus.CANCELED -> "已取消" }} · ${task.downloadedBytes / 1024} KB" + (task.errorMessage?.let { "\n$it" } ?: ""))
            }, trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    error = null
                    try { when (task.status) {
                        BrowserDownloadStatus.COMPLETED -> if (!manager.openDownloadedFile(task.id)) error = "无法打开文件，请检查文件是否存在或是否有可用应用"
                        BrowserDownloadStatus.PAUSED, BrowserDownloadStatus.CANCELED -> manager.performAction(task.id, BrowserDownloadAction.RESUME)
                        BrowserDownloadStatus.FAILED -> manager.performAction(task.id, BrowserDownloadAction.RETRY)
                        else -> manager.performAction(task.id, BrowserDownloadAction.PAUSE)
                    } } catch (_: Exception) { error = "下载操作失败，请重试" }
                }) { Text(when (task.status) { BrowserDownloadStatus.COMPLETED -> "打开"; BrowserDownloadStatus.PAUSED -> "继续"; BrowserDownloadStatus.FAILED, BrowserDownloadStatus.CANCELED -> "重试"; else -> "暂停" }) }
                var menu by remember(task.id) { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "${task.fileName}的下载操作") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (task.status in setOf(BrowserDownloadStatus.QUEUED, BrowserDownloadStatus.CONNECTING, BrowserDownloadStatus.DOWNLOADING, BrowserDownloadStatus.PAUSED)) {
                            DropdownMenuItem(text = { Text("取消下载") }, onClick = {
                                menu = false
                                try { manager.performAction(task.id, BrowserDownloadAction.CANCEL) }
                                catch (_: Exception) { error = "取消失败，请重试" }
                            })
                        } else DropdownMenuItem(text = { Text("删除记录") }, onClick = { menu = false; deleteTask = task.id })
                    }
                }
                }
            })
        }
    }
    deleteTask?.let { id -> AlertDialog(onDismissRequest = { deleteTask = null }, title = { Text("删除下载记录？") },
        text = { Text("已下载的文件会保留，仅移除这条记录。") },
        confirmButton = { TextButton(onClick = {
            try { manager.performAction(id, BrowserDownloadAction.DELETE_RECORD); deleteTask = null }
            catch (_: Exception) { error = "删除记录失败，请重试"; deleteTask = null }
        }) { Text("删除记录") } }, dismissButton = { TextButton(onClick = { deleteTask = null }) { Text("取消") } }) }
}
