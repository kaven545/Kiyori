package com.kiyori.feature.toolbox.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.*

private fun toggleMusic(session: PlayerSession) {
    if (session.music.value.resolving || projectMusicSystem(session.state.value, session.music.value).controls.canPause) session.pauseMusic()
    else if (session.music.value.queue.isNotEmpty() && session.state.value.runtimeState != PlayerRuntimeState.CLOSING) session.resumeMusic()
}

/** 歌曲详情页柔和氛围渐变背景（根据主题与当前歌曲身份生成低饱和度多点光晕，保证高可读性）。 */
@Composable
private fun MusicAmbientBackdrop(seed: String, enabled: Boolean, modifier: Modifier = Modifier) {
    if (!enabled) return
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val secondary = MaterialTheme.colorScheme.secondary
    val hash = remember(seed) { abs(seed.hashCode()) }
    val x1 = 0.18f + (hash % 25) / 100f
    val y1 = 0.14f + ((hash / 7) % 18) / 100f
    val x2 = 0.82f - ((hash / 13) % 22) / 100f
    val y2 = 0.68f + ((hash / 19) % 18) / 100f
    Canvas(modifier.fillMaxSize()) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(size.width * x1, size.height * y1),
                radius = size.minDimension * 0.85f,
            ),
            radius = size.minDimension * 0.85f,
            center = Offset(size.width * x1, size.height * y1),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiary.copy(alpha = 0.11f), secondary.copy(alpha = 0.04f), Color.Transparent),
                center = Offset(size.width * x2, size.height * y2),
                radius = size.minDimension * 0.9f,
            ),
            radius = size.minDimension * 0.9f,
            center = Offset(size.width * x2, size.height * y2),
        )
    }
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
            // 音乐摘要包含两行内容：默认沿用底栏高度，大字体允许增高，动作保持独立48dp。
            // 系统安全区由父容器消费，进度覆盖顶边。
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpen)
                        .padding(horizontal = KiyoriBottomBarGeometry.horizontalPadding.dp)
                        .heightIn(min = KiyoriBottomBarGeometry.contentHeight.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MusicCover(track?.cover.orEmpty(), Modifier.size(36.dp).clip(CircleShape), track?.localUri.orEmpty())
                    Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
                        Text(
                            track?.title ?: current?.title ?: "未在播放",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        val subError = music.error ?: state.error.takeIf { owns }
                        Text(
                            subError
                                ?: if (music.resolving) "正在解析音源…"
                                else if (state.hasMedia && state.presentation != PlayerPresentation.AUDIO_ONLY && current != null) "视频播放中 · 点击播放恢复音乐"
                                else current?.artist?.takeIf { it.isNotBlank() } ?: "选择喜欢的歌曲",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (subError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val actionModifier = Modifier.size(48.dp)
                    val iconModifier = Modifier.size(KiyoriBottomBarGeometry.icon.dp)
                    val colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(
                        onClick = { toggleMusic(session) },
                        enabled = current != null && state.runtimeState != PlayerRuntimeState.CLOSING,
                        modifier = actionModifier,
                        colors = colors,
                    ) {
                        Icon(
                            if (music.resolving) Icons.Outlined.Close else if (projection.controls.canPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (music.resolving) "取消解析" else if (projection.controls.canPause) "暂停" else "播放",
                            iconModifier,
                            tint = if (projection.controls.canPause) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            nextMusicIndex(
                                music.index,
                                music.queue.size,
                                if (music.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else music.repeat,
                            )?.let(session::playMusicItem)
                        },
                        enabled = music.canNext(),
                        modifier = actionModifier,
                        colors = colors,
                    ) {
                        Icon(Icons.Rounded.SkipNext, "下一首", iconModifier)
                    }
                    IconButton(onClick = onQueue, modifier = actionModifier, colors = colors) {
                        Icon(Icons.AutoMirrored.Outlined.QueueMusic, "播放队列", iconModifier)
                    }
                }
            }
            if (music.resolving || projection.status == MusicSystemStatus.BUFFERING) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter), color = MaterialTheme.colorScheme.primary)
            } else {
                LinearProgressIndicator(
                    progress = {
                        if (projection.metadata.durationMillis > 0) (projection.positionMillis.toDouble() / projection.metadata.durationMillis).toFloat().coerceIn(0f, 1f) else 0f
                    },
                    modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter),
                    color = MaterialTheme.colorScheme.primary,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.MusicSongPage(
    session: PlayerSession,
    workspace: MusicWorkspace,
    onBack: () -> Unit,
    onVideoOpened: () -> Unit,
    onQueue: () -> Unit,
    onMenu: (MusicTrack) -> Unit,
    onDownload: (MusicTrack) -> Unit,
    onComments: (MusicTrack) -> Unit,
    visible: Boolean = true,
    onFeedback: ((String) -> Unit)? = null,
) {
    val state by session.state.collectAsState()
    val reducedMotion = rememberKiyoriReducedMotion()
    val music by session.music.collectAsState()
    val request = music.queue.getOrNull(music.index)
    val track = workspace.localTrack(MusicWorkspace.track(request))
    val projection = projectMusicSystem(state, music)
    val owns = projection.ownsRuntime
    val playing = projection.status == MusicSystemStatus.PLAYING
    val listening = request?.isVideoListening == true
    val pager = rememberPagerState(initialPage = if (listening) 1 else 0) { 2 }
    LaunchedEffect(request?.requestId) { if (listening) pager.scrollToPage(1) }
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(view, lifecycle, pager.currentPage, workspace.flag("lyric.keepAwake"), visible) {
        if (visible && pager.currentPage == 1 && workspace.flag("lyric.keepAwake")) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                val previous = view.keepScreenOn
                view.keepScreenOn = true
                try { awaitCancellation() } finally { view.keepScreenOn = previous }
            }
        }
    }
    var sleepRemainingSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(workspace.sleepDeadline, visible) {
        if (workspace.sleepDeadline > 0 && visible) {
            while (isActive) {
                val rem = ((workspace.sleepDeadline - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                sleepRemainingSec = rem
                if (rem <= 0L) break
                delay(1000)
            }
        } else {
            sleepRemainingSec = 0L
        }
    }
    var lyric by remember(track?.key) { mutableStateOf<MusicLyrics?>(null) }
    var lyricError by remember(track?.key) { mutableStateOf<String?>(null) }
    var lyricRevision by remember { mutableIntStateOf(0) }
    var timer by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var qualityPicker by remember { mutableStateOf(false) }
    var modeNotice by remember { mutableStateOf<String?>(null) }
    var modeRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(modeRevision) { if (modeNotice != null) { delay(2_000); modeNotice = null } }
    val lyricAlign = when (workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")) {
        "right" -> TextAlign.End
        "center" -> TextAlign.Center
        else -> TextAlign.Start
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track?.key, workspace.localDetails[track?.localUri], lyricRevision) {
        lyricError = null
        lyric = null
        if (track != null) try { lyric = workspace.lyricsFull(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { lyricError = "歌词加载失败，点此重试" }
    }
    val showRomanized = workspace.flag("lyric.romanized", false)
    val showTranslation = workspace.flag("lyric.translation")
    val ambientEnabled = workspace.flag("detail.ambient", true)
    val spinCover = workspace.flag("detail.spin")

    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        MusicAmbientBackdrop(
            seed = track?.key ?: request?.title ?: "default",
            enabled = ambientEnabled,
        )
        // 横屏/大字体时允许整页滚动，不能让固定控制区把歌词/封面压成零高度。
        val compact = maxHeight < 560.dp
        Column(Modifier.fillMaxSize().then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Column {
                        key(track?.key, request?.title) {
                            Text(
                                track?.title ?: request?.title ?: "歌曲详情",
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            track?.source?.takeIf { !listening }?.let { MusicSourceBadge(it) }
                            Text(
                                track?.artist ?: request?.artist.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.KeyboardArrowDown, if (listening) "返回来源页面" else "返回音乐列表")
                    }
                },
                actions = {
                    KiyoriTopBarActions {
                        if (listening) {
                            val context = LocalContext.current
                            KiyoriTopBarIconButton(
                                enabled = !state.listeningTransition && state.surfaceLease.nativeState == PlayerNativeSurfaceState.DETACHED,
                                onClick = { com.kiyori.feature.player.returnFromVideoListening(context, session, onVideoOpened) },
                            ) { Icon(Icons.Outlined.OndemandVideo, "返回视频") }
                        }
                        if (sleepRemainingSec > 0L) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { timer = true },
                            ) {
                                Text(
                                    "%d:%02d".format(sleepRemainingSec / 60, sleepRemainingSec % 60),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        } else {
                            KiyoriTopBarIconButton(onClick = { timer = true }) {
                                Icon(Icons.Outlined.Timer, "定时停止", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        KiyoriTopBarIconButton(onClick = { settings = true }) {
                            Icon(Icons.Outlined.Tune, "播放器设置", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
            )
            // 简洁双页指示点（封面 / 歌词）
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(2) { idx ->
                    val activeDot = pager.currentPage == idx
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .width(if (activeDot) 16.dp else 6.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(
                                if (activeDot) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                            )
                            .clickable { scope.launch { pager.animateScrollToPage(idx) } },
                    )
                }
            }

            HorizontalPager(pager, if (compact) Modifier.height(280.dp).fillMaxWidth() else Modifier.weight(1f)) { index ->
                if (index == 0) BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val coverSize = minOf(maxWidth * 0.72f, maxHeight * 0.68f, 320.dp)
                    val rotation = remember { Animatable(0f) }
                    LaunchedEffect(playing, spinCover, reducedMotion) {
                        if (playing && spinCover && !reducedMotion) while (isActive) {
                            rotation.animateTo(rotation.value + 360f, tween(24000, easing = LinearEasing))
                            rotation.snapTo(rotation.value % 360f)
                        }
                    }
                    val coverShape = if (spinCover) CircleShape else RoundedCornerShape(24.dp)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(coverSize)
                                .shadow(if (playing) 18.dp else 8.dp, coverShape, clip = false)
                                .rotate(if (spinCover) rotation.value else 0f)
                                .clip(coverShape),
                        ) {
                            MusicCover(track?.cover.orEmpty(), Modifier.fillMaxSize(), track?.localUri.orEmpty())
                        }
                        Spacer(Modifier.height(18.dp))
                        val previewLines = remember(lyric) { parseMusicLrc(lyric?.original.orEmpty()) }
                        val previewTrans = remember(lyric) { parseMusicLrc(lyric?.translation.orEmpty()).associateBy { it.seconds } }
                        val previewPosition = (if (owns) state.positionSeconds else music.positionSeconds) + workspace.number("lyric.offset", 0.0)
                        val previewLine = previewLines.lastOrNull { it.seconds <= previewPosition }
                        val previewText = previewLine?.text?.takeIf { it.isNotBlank() }
                        val previewTransText = if (showTranslation) previewLine?.let { previewTrans[it.seconds]?.text }?.takeIf { it.isNotBlank() } else null
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .heightIn(min = 48.dp)
                                .clip(KiyoriUiShapes.small)
                                .clickable { scope.launch { pager.animateScrollToPage(1) } }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    (if (listening) state.subtitleText.takeIf { it.isNotBlank() } else previewText) ?: "向左滑动查看歌词",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (previewText != null) FontWeight.Medium else FontWeight.Normal,
                                    color = if (previewText != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (previewTransText != null && !listening) {
                                    Text(
                                        previewTransText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else if (listening) {
                    VideoListeningLyrics(state, session, owns, workspace)
                } else {
                    val lines = remember(lyric) { parseMusicLrc(lyric?.original.orEmpty()) }
                    val translated = remember(lyric) { parseMusicLrc(lyric?.translation.orEmpty()).associateBy { it.seconds } }
                    val romanized = remember(lyric) { parseMusicLrc(lyric?.romanized.orEmpty()).associateBy { it.seconds } }
                    val position = (if (owns) state.positionSeconds else music.positionSeconds) + workspace.number("lyric.offset", 0.0)
                    val active = lines.indexOfLast { it.seconds <= position }
                    Box(Modifier.fillMaxSize()) {
                        if (lines.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    lyricError ?: if (lyric == null && track != null) "正在加载歌词…" else lyric?.original?.takeIf { it.isNotBlank() } ?: "暂无歌词",
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (lyricError != null) TextButton(onClick = { lyricError = null; lyricRevision++ }) { Text("重试") }
                            }
                        } else MusicLyricsView(
                            identity = track?.key,
                            lines = lines,
                            translated = translated,
                            active = active,
                            fontSize = workspace.number("lyric.size", 18.0).toFloat(),
                            align = lyricAlign,
                            showTranslation = showTranslation,
                            allowSeek = workspace.flag("lyric.seek"),
                            canSeek = projection.controls.canSeek,
                            playing = playing,
                            visible = visible && pager.currentPage == 1 && !settings && !timer,
                            offset = workspace.number("lyric.offset", 0.0),
                            seek = session::seekTo,
                            romanized = romanized,
                            showRomanized = showRomanized,
                        )
                        // 歌词快捷浮动控制胶囊（有译文/罗马音时显示一键切换）
                        if (lines.isNotEmpty() && (translated.isNotEmpty() || romanized.isNotEmpty())) {
                            Row(
                                Modifier.align(Alignment.BottomEnd).padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (translated.isNotEmpty()) {
                                    LyricMiniChip("译", showTranslation) { workspace.setting("lyric.translation", !showTranslation) }
                                }
                                if (romanized.isNotEmpty()) {
                                    LyricMiniChip("音", showRomanized) { workspace.setting("lyric.romanized", !showRomanized) }
                                }
                            }
                        }
                    }
                }
            }
            if (track?.localUri?.isNotBlank() == true) MusicLocalMatchControl(track, workspace)
            (music.error ?: state.error.takeIf { owns } ?: state.companionError.takeIf { listening })?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                ) {
                    Text(
                        it,
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Column(Modifier.padding(horizontal = 24.dp)) {
                val duration = if (owns) state.durationSeconds.coerceAtLeast(0.0) else track?.duration ?: 0.0
                val loadedRequestId = state.request?.requestId
                var seek by remember(loadedRequestId, request?.requestId, projection.controls.canSeek) { mutableStateOf<Float?>(null) }
                MusicThinSlider(
                    seek ?: (if (owns) state.positionSeconds else music.positionSeconds).toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
                    change = { seek = it },
                    range = 0f..duration.toFloat().coerceAtLeast(1f),
                    enabled = projection.controls.canSeek,
                    modifier = Modifier.offset(y = 6.dp),
                    keepThemeColor = true,
                    finish = {
                        // 拖动期间可能已切曲，旧指针抬起不能跳转新加载的歌曲。
                        if (session.state.value.request?.requestId == loadedRequestId &&
                            projectMusicSystem(session.state.value, session.music.value).controls.canSeek
                        ) {
                            seek?.let { session.seekTo(it.toDouble()) }
                        }
                        seek = null
                    },
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        musicTime(seek?.toDouble() ?: if (owns) state.positionSeconds else music.positionSeconds),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val canSwitchQuality = track != null && track.localUri.isBlank() && !listening && workspace.sourceEnabled && workspace.canEdit
                    val qualityLabel = musicPlaybackQualityLabel(music, track?.localUri?.isNotBlank() == true)
                    val speedSuffix = if (owns && !listening && abs(state.speed - 1.0) > 0.01) " · ${String.format(Locale.ROOT, "%.2gx", state.speed)}" else ""
                    Box(Modifier.weight(2f), contentAlignment = Alignment.Center) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = canSwitchQuality) { qualityPicker = true },
                        ) {
                            Text(
                                qualityLabel + speedSuffix,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canSwitchQuality) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        musicTime(duration),
                        Modifier.weight(1f),
                        textAlign = TextAlign.End,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(enabled = !listening, onClick = {
                        val next = session.music.value.repeat.next()
                        session.setMusicRepeat(next); modeNotice = next.label(); modeRevision++
                    }) {
                        Icon(
                            when (music.repeat) {
                                MusicRepeatMode.ONE -> Icons.Outlined.RepeatOne
                                MusicRepeatMode.SHUFFLE -> Icons.Outlined.Shuffle
                                MusicRepeatMode.SINGLE -> Icons.Outlined.LooksOne
                                MusicRepeatMode.OFF -> Icons.AutoMirrored.Outlined.PlaylistPlay
                                MusicRepeatMode.ALL -> Icons.Outlined.Repeat
                            },
                            "播放模式：${music.repeat.label()}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                        onClick = { session.playMusicItem(if (music.index > 0) music.index - 1 else music.queue.lastIndex) },
                        enabled = music.canPrevious(),
                    ) { Icon(Icons.Rounded.SkipPrevious, "上一首", Modifier.size(36.dp)) }
                    FilledIconButton(
                        onClick = { toggleMusic(session) },
                        enabled = request != null && state.runtimeState != PlayerRuntimeState.CLOSING,
                        modifier = Modifier.size(62.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            if (music.resolving) Icons.Outlined.Close else if (projection.controls.canPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (music.resolving) "取消解析" else if (projection.controls.canPause) "暂停" else "播放",
                            Modifier.size(34.dp),
                        )
                    }
                    IconButton(
                        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                        onClick = {
                            nextMusicIndex(
                                music.index,
                                music.queue.size,
                                if (music.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else music.repeat,
                            )?.let(session::playMusicItem)
                        },
                        enabled = music.canNext(),
                    ) { Icon(Icons.Rounded.SkipNext, "下一首", Modifier.size(36.dp)) }
                    IconButton(onClick = onQueue) {
                        Icon(Icons.AutoMirrored.Outlined.QueueMusic, "播放队列", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // 与软件/浏览器底栏共用 16dp 边距和五等分槽位，不受进度条的 24dp 内边距影响。
            KiyoriBottomBarRow(windowInsets = WindowInsets(0, 0, 0, 0)) {
                MusicDesktopLyricButton(workspace, onFeedback = onFeedback)
                val favorite = workspace.favorites.any { it.key == track?.key }
                KiyoriBottomBarItem(
                    if (favorite) "取消收藏" else "收藏歌曲",
                    { track?.let(workspace::toggleFavorite) },
                    enabled = track != null && workspace.canEdit,
                    contentColor = if (favorite) KiyoriSemanticTone.RED.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, null, it)
                }
                KiyoriBottomBarItem(
                    "下载歌曲",
                    { track?.let(onDownload) },
                    enabled = track != null && track.localUri.isBlank(),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(Icons.Outlined.FileDownload, null, it)
                }
                KiyoriBottomBarItem(
                    "歌曲评论",
                    { track?.let(onComments) },
                    enabled = track != null,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, it)
                }
                KiyoriBottomBarItem(
                    "更多歌曲操作",
                    { track?.let(onMenu) },
                    enabled = track != null,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(Icons.Outlined.MoreHoriz, null, it)
                }
            }
        }
        modeNotice?.let { message ->
            Surface(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 3.dp,
            ) { Text(message, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (settings) MusicPlayerSettingsDrawer(session, workspace) { settings = false }
    if (timer) MusicDrawer("定时停止播放", { timer = false }) { close ->
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (sleepRemainingSec > 0L) {
                Text(
                    "当前定时剩余 ${sleepRemainingSec / 60} 分 ${sleepRemainingSec % 60} 秒",
                    Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            listOf(0, 10, 15, 30, 45, 60, 90, 120).forEach { minutes ->
                MusicActionRow(
                    if (minutes == 0) "关闭定时" else "$minutes 分钟后暂停",
                    Icons.Outlined.Timer,
                    tone = if (minutes == 0) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE,
                ) {
                    workspace.sleep(minutes)
                    onFeedback?.invoke(if (minutes == 0) "已关闭睡眠定时" else "已设置 $minutes 分钟后暂停播放")
                    close()
                }
            }
        }
    }
    if (qualityPicker && track != null) {
        val available = remember(track.key, workspace.activeSource) { workspace.availablePlayQualities(track) }
        val currentPreferred = workspace.text("player.quality", "320k")
        MusicDrawer("切换播放音质", { qualityPicker = false }) { close ->
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(
                    "选择由当前音源「${workspace.sourceName}」支持的音质，切换后将按当前进度重新解析本曲。",
                    Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (available.isEmpty()) {
                    Text("当前音源未声明该平台的可用音质", Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error)
                } else {
                    available.forEach { q ->
                        MusicActionRow(
                            title = q.label,
                            icon = Icons.Outlined.HighQuality,
                            tone = KiyoriSemanticTone.GREEN,
                            subtitle = q.bytes?.let { android.text.format.Formatter.formatFileSize(LocalContext.current, it) },
                            selected = q.id == (music.requestedQuality ?: currentPreferred),
                        ) {
                            workspace.setting("player.quality", q.id)
                            val latest = session.music.value
                            if (latest.queue.isNotEmpty() && latest.index in latest.queue.indices) {
                                val pos = if (owns) state.positionSeconds else latest.positionSeconds
                                session.playMusic(latest.queue, latest.index, latest.repeat, latest.volume, pos.coerceAtLeast(0.0))
                            }
                            onFeedback?.invoke("已切换至 ${q.label}")
                            close()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricMiniChip(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        border = BorderStroke(0.5.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun MusicRepeatMode.label(): String = when (this) {
    MusicRepeatMode.OFF -> "顺序播放"
    MusicRepeatMode.ONE -> "单曲循环"
    MusicRepeatMode.ALL -> "列表循环"
    MusicRepeatMode.SHUFFLE -> "随机播放"
    MusicRepeatMode.SINGLE -> "单曲播放"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicQueueSheet(session: PlayerSession, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    val music by session.music.collectAsState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var saveListName by remember { mutableStateOf<String?>(null) }

    val indexedItems = remember(music.queue, filter) {
        val term = filter.trim()
        music.queue.mapIndexed { idx, req -> idx to req }.filter { (_, req) ->
            term.isEmpty() || req.title.contains(term, ignoreCase = true) || req.artist.orEmpty().contains(term, ignoreCase = true)
        }
    }

    MusicDrawer("播放队列 · ${music.queue.size}", onDismiss) { close ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(
                onClick = { session.setMusicRepeat(music.repeat.next()) },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(
                    when (music.repeat) {
                        MusicRepeatMode.ONE -> Icons.Outlined.RepeatOne
                        MusicRepeatMode.SHUFFLE -> Icons.Outlined.Shuffle
                        MusicRepeatMode.SINGLE -> Icons.Outlined.LooksOne
                        MusicRepeatMode.OFF -> Icons.AutoMirrored.Outlined.PlaylistPlay
                        MusicRepeatMode.ALL -> Icons.Outlined.Repeat
                    },
                    null,
                    Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(music.repeat.label(), style = MaterialTheme.typography.labelMedium)
            }
            if (music.index in music.queue.indices && filter.isBlank()) {
                TextButton(
                    onClick = { scope.launch { listState.animateScrollToItem(music.index.coerceAtLeast(0)) } },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("定位当前", style = MaterialTheme.typography.labelMedium) }
            }
            Spacer(Modifier.weight(1f))
            if (music.queue.isNotEmpty() && workspace.canEdit) {
                TextButton(
                    onClick = { saveListName = "播放队列" },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("存为歌单", style = MaterialTheme.typography.labelMedium) }
            }
            TextButton(
                onClick = { if (music.queue.isNotEmpty()) confirmClear = true else close() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) { Text("清空", style = MaterialTheme.typography.labelMedium) }
        }
        if (music.queue.size > 6) {
            KiyoriCompactTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("在队列中筛选歌曲或歌手") },
                singleLine = true,
                trailingIcon = if (filter.isNotEmpty()) {
                    { IconButton(onClick = { filter = "" }) { Icon(Icons.Outlined.Close, "清空筛选", Modifier.size(18.dp)) } }
                } else null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
            if (indexedItems.isEmpty()) {
                item {
                    Text(
                        if (music.queue.isEmpty()) "队列为空，选择歌曲开始播放" else "队列中没有匹配的歌曲",
                        Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(indexedItems, key = { _, (origIdx, req) -> "$origIdx:${req.requestId}" }) { _, (index, request) ->
                val isCurrent = index == music.index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { session.playMusicItem(index) }
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isCurrent) {
                        MusicPlayingWave(playing = true, modifier = Modifier.padding(end = 10.dp))
                    } else {
                        Text(
                            "${index + 1}",
                            Modifier.widthIn(min = 26.dp).padding(end = 6.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            request.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            request.artist.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    var menu by remember(request.requestId, index) { mutableStateOf(false) }
                    Row {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "调整${request.title}的队列位置") }
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("移至顶部") }, enabled = index > 0,
                                    onClick = { menu = false; session.moveMusicItem(index, 0) })
                                DropdownMenuItem(text = { Text("上移") }, enabled = index > 0,
                                    onClick = { menu = false; session.moveMusicItem(index, index - 1) })
                                DropdownMenuItem(text = { Text("下移") }, enabled = index < music.queue.lastIndex,
                                    onClick = { menu = false; session.moveMusicItem(index, index + 1) })
                            }
                        }
                        IconButton(onClick = { session.removeMusicItem(index) }) {
                            Icon(Icons.Filled.Close, "从队列移除${request.title}", Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        if (confirmClear) {
            KiyoriConfirmDialog(
                title = "清空播放队列？",
                message = "将停止当前播放并移除队列中的 ${music.queue.size} 首歌曲，不影响收藏和本地文件。",
                confirmText = "清空",
                destructive = true,
                onConfirm = { confirmClear = false; session.stopMusic(); close() },
                onDismiss = { confirmClear = false },
            )
        }
        saveListName?.let { name ->
            KiyoriAlertDialog(
                onDismissRequest = { saveListName = null },
                title = { Text("保存队列为歌单") },
                text = {
                    KiyoriCompactTextField(name, { saveListName = it.take(80) }, singleLine = true, label = { Text("歌单名称") })
                },
                confirmButton = {
                    TextButton(
                        enabled = name.isNotBlank() && workspace.canEdit,
                        onClick = {
                            val tracks = music.queue.mapNotNull(MusicWorkspace::track)
                            if (tracks.isNotEmpty()) {
                                workspace.createList(name)
                                workspace.playlists.lastOrNull()?.let { created ->
                                    workspace.addTracksToLibrary(created.id, tracks)
                                }
                            }
                            saveListName = null
                        },
                    ) { Text("保存") }
                },
                dismissButton = { TextButton(onClick = { saveListName = null }) { Text("取消") } },
            )
        }
    }
}
