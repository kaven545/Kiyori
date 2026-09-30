package com.ai.assistance.operit.ui.features.websession.browser

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.features.player.*
import kotlinx.coroutines.delay

/** 浮窗只投影同一会话；小尺寸优先播放和进度，其余动作收进工具菜单。 */
@Composable
internal fun WebSessionFloatingPlayer(
    session: PlayerSession, state: PlayerSessionState, onTogglePause: () -> Unit,
    onFullscreen: () -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember(context) { PlayerSettingsStore.getInstance(context) }
    val settings by store.state.collectAsState()
    val companions by session.companions.state.collectAsState()
    val id = state.request?.requestId
    var visible by remember(id) { mutableStateOf(true) }
    var locked by remember(id) { mutableStateOf(false) }
    var menu by remember(id) { mutableStateOf(false) }
    var page by remember(id) { mutableStateOf("工具") }
    var popup by remember(id) { mutableStateOf(false) }
    var revision by remember(id) { mutableIntStateOf(0) }
    var draft by remember(id) { mutableStateOf<Double?>(null) }
    var preparing by remember(id) { mutableStateOf(false) }
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(state.loadGeneration) { draft = null; menu = false; popup = false }
    LaunchedEffect(state.companionError) { state.companionError?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }
    fun interact() { visible = true; revision++ }
    LaunchedEffect(visible, locked, menu, popup, draft, state.paused, state.loading, revision, settings.controls.autoHideSeconds) {
        if (visible && !menu && !popup && draft == null && (locked || (!state.paused && !state.loading))) {
            delay(if (locked) 3000L else settings.controls.autoHideSeconds * 1000L)
            visible = false
        }
    }
    LaunchedEffect(id, state.loading, state.buffering) {
        preparing = false
        if (state.loading || state.buffering) { delay(160); preparing = true }
    }
    PlayerCompactTheme(overlay = true) {
        Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
            AndroidView(factory = { createPlayerSurfaceView(it, session, PlayerSurfaceRole.FLOATING, mediaOverlay = true) }, modifier = Modifier.fillMaxSize())
            PlayerDanmakuLayer(state, companions, settings.danmaku)
            Box(Modifier.fillMaxSize().pointerInput(id, locked, settings.doubleTapAction, settings.doubleTapSeekSeconds) {
                detectTapGestures(onTap = { visible = !visible; revision++ }, onDoubleTap = { point -> if (!locked) {
                    when (settings.doubleTapAction) {
                        PlayerDoubleTapAction.PLAY_PAUSE -> onTogglePause()
                        else -> if (latestState.durationSeconds > 0 && !latestState.loading) session.seekTo((latestState.positionSeconds + if (point.x < size.width / 2) -settings.doubleTapSeekSeconds else settings.doubleTapSeekSeconds).coerceIn(0.0, latestState.durationSeconds.coerceAtLeast(0.0)))
                    }
                    interact()
                } })
            }.pointerInput(id, locked, state.durationSeconds) {
                if (!locked && state.durationSeconds > 0 && !state.loading) {
                    var start = 0.0
                    var delta = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { start = latestState.positionSeconds; delta = 0f; draft = start; interact() },
                        onHorizontalDrag = { change, distance -> change.consume(); delta += distance
                            draft = resolvePlayerHorizontalGestureSeekTarget(start, state.durationSeconds, delta, size.width) },
                        onDragEnd = { draft?.let(session::seekTo); draft = null; interact() },
                        onDragCancel = { draft = null; interact() },
                    )
                }
            })
            if (preparing && state.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), strokeWidth = 2.dp)
            state.error?.let {
                Text(it, Modifier.align(Alignment.Center).padding(horizontal = 16.dp).background(PlayerPopupBackground, RoundedCornerShape(8.dp)).padding(8.dp),
                    color = PlayerPopupText, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (locked && visible) PlayerChromeButton(Icons.Outlined.Lock, "解锁控制", background = false, modifier = Modifier.align(Alignment.CenterEnd)) { locked = false; interact() }
            if (!locked && visible) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.request?.title.orEmpty().ifBlank { "在线视频" }, Modifier.weight(1f), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box {
                        PlayerChromeButton(Icons.Outlined.MoreVert, "播放工具", background = false, modifier = Modifier.size(40.dp)) { page = "工具"; menu = true; interact() }
                        DropdownMenu(menu, { menu = false; interact() }, modifier = Modifier.widthIn(min = 184.dp, max = 244.dp).heightIn(max = 280.dp), containerColor = PlayerPopupBackground) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(page, Modifier.weight(1f), fontSize = 12.sp)
                                if (page != "工具") TextButton(onClick = { page = "工具" }, contentPadding = PaddingValues(4.dp)) { Text("返回", fontSize = 11.sp) }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                            if (page == "下载视频") {
                                val unavailable = playerDownloadUnavailableReason(state.request)
                                Text(unavailable ?: "保存当前画质，位置跟随播放器下载设置", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                                if (unavailable == null) FloatingPlayerMenuItem(text = { Text("开始下载") }, onClick = {
                                    state.request?.let { downloadPlayerMedia(context, it, store.current) }
                                    menu = false; interact()
                                })
                            } else if (page == "超分") {
                                Anime4KMode.entries.forEach { mode -> FloatingPlayerMenuItem(text = { Text((if (mode == state.anime4KMode) "✓ " else "") + mode.name.replace("_PLUS", "+")) }, onClick = {
                                    session.setAnime4KMode(mode); menu = false; interact()
                                }) }
                            } else if (page == "字幕" || page == "音轨") {
                                val subtitle = page == "字幕"
                                val tracks = if (subtitle) state.subtitleTracks else state.audioTracks
                                val selected = if (subtitle) state.selectedSubtitleTrackId else state.selectedAudioTrackId
                                if (tracks.isEmpty()) Text("没有可用轨道", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                                tracks.forEach { track -> FloatingPlayerMenuItem(text = { Text((if (track.id == selected) "✓ " else "") + track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = {
                                    if (subtitle) session.setSubtitleTrack(track.id) else session.setAudioTrack(track.id)
                                    menu = false; interact()
                                }) }
                                FloatingPlayerMenuItem(enabled = selected != null && selected != -1, text = { Text(if (subtitle) "关闭字幕" else "关闭音轨") }, onClick = {
                                    if (subtitle) session.setSubtitleTrack(null) else session.setAudioTrack(-1)
                                    menu = false; interact()
                                })
                            } else {
                                DropdownMenuItem(modifier = Modifier.heightIn(min = 36.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    text = { Text("听视频") }, leadingIcon = { Icon(Icons.Outlined.Headphones, null, Modifier.size(18.dp)) },
                                    enabled = canListenToVideo(state),
                                    onClick = { menu = false; openVideoListening(context, session) })
                                FloatingPlayerMenuItem(enabled = !state.loading && state.error == null, text = { Text("截图") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)) }, onClick = {
                                    menu = false; interact()
                                    session.captureScreenshot { result -> Toast.makeText(context, result.fold({ "截图已保存：$it" }, { "截图失败，请检查保存目录" }), Toast.LENGTH_SHORT).show() }
                                })
                                FloatingPlayerMenuItem(text = { Text("锁定控制") }, leadingIcon = { Icon(Icons.Outlined.LockOpen, null, Modifier.size(18.dp)) }, onClick = { menu = false; locked = true; interact() })
                                FloatingPlayerMenuItem(text = { Text("下载视频") }, leadingIcon = { Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)) }, onClick = { page = "下载视频" })
                                FloatingPlayerMenuItem(text = { Text("字幕") }, onClick = { page = "字幕" })
                                FloatingPlayerMenuItem(text = { Text("音轨") }, onClick = { page = "音轨" })
                                FloatingPlayerMenuItem(text = { Text("超分") }, onClick = { page = "超分" })
                                FloatingPlayerMenuItem(enabled = state.durationSeconds > 0 && !state.loading, text = { Text("后退 ${settings.seekStepSeconds} 秒") }, onClick = { session.seekBackward(); menu = false; interact() })
                                FloatingPlayerMenuItem(enabled = state.durationSeconds > 0 && !state.loading, text = { Text("前进 ${settings.seekStepSeconds} 秒") }, onClick = { session.seekForward(); menu = false; interact() })
                                FloatingPlayerMenuItem(text = { Text(if (settings.danmaku.enabled) "隐藏弹幕" else "显示弹幕") }, onClick = {
                                    store.setDanmaku(settings.danmaku.copy(enabled = !settings.danmaku.enabled)); menu = false; interact()
                                })
                                FloatingPlayerMenuItem(text = { Text("画面比例：${when (state.videoFitMode) { PlayerVideoFitMode.FIT -> "适应"; PlayerVideoFitMode.CROP -> "填充"; PlayerVideoFitMode.STRETCH -> "拉伸" }}") }, onClick = { session.cycleVideoFitMode() })
                                FloatingPlayerMenuItem(text = { Text("进入完整播放器") }, onClick = { menu = false; onFullscreen() })
                            }
                        }
                    }
                    PlayerChromeButton(Icons.Outlined.Close, "关闭小播放器", background = false, modifier = Modifier.size(40.dp)) { onClose() }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))).padding(horizontal = 10.dp)) {
                    Text("${formatPlayerTime(draft ?: state.positionSeconds)} / ${formatPlayerTime(state.durationSeconds)}", color = Color.White, fontSize = 10.sp)
                    LegacySeekBar(draft ?: state.positionSeconds, state.durationSeconds, emptyList(), { draft = it },
                        { session.seekTo(it); draft = null; interact() }, { draft = null; interact() }, { interact() }, { interact() }, Modifier.fillMaxWidth().height(20.dp), bufferedRange = playerBufferedFractionRange(state))
                    Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        PlayerChromeButton(Icons.Rounded.SkipPrevious, "上一集", enabled = state.hasPreviousQueueItem, background = false, modifier = Modifier.size(40.dp)) { session.playPrevious(); interact() }
                        PlayerChromeButton(if (state.paused) PlayerRoundedPlayIcon else PlayerRoundedPauseIcon, if (state.paused) "播放" else "暂停", iconSize = 28.dp, background = false, modifier = Modifier.size(40.dp)) { onTogglePause(); interact() }
                        PlayerChromeButton(Icons.Rounded.SkipNext, "下一集", enabled = state.hasNextQueueItem, background = false, modifier = Modifier.size(40.dp)) { session.playNext(); interact() }
                        PlayerSpeedMenu(state.speed, session, ::interact, { popup = it; interact() }, size = 40.dp)
                        PlayerChromeButton(Icons.Outlined.Fullscreen, "进入全屏播放器", background = false, modifier = Modifier.size(40.dp)) { onFullscreen() }
                    }
                }
            }
            if (!visible && settings.controls.persistentProgress && state.durationSeconds > 0) LinearProgressIndicator(
                progress = { (state.positionSeconds / state.durationSeconds).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp), color = Color(0xFF68A9FF), trackColor = Color(0xFF3D4555), gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

/** 小窗工具行不继承默认菜单的 48dp 高度；长标题和大字体仍按内容自然增高。 */
@Composable
private fun FloatingPlayerMenuItem(text: @Composable () -> Unit, onClick: () -> Unit,
    enabled: Boolean = true, leadingIcon: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = if (enabled) 1f else 0.38f)) {
            leadingIcon?.invoke()
            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { Box(Modifier.weight(1f)) { text() } }
        }
    }
}
