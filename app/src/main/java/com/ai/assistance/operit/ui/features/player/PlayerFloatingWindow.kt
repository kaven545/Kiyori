package com.ai.assistance.operit.ui.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriBrowserTheme
import kotlinx.coroutines.delay

/** 系统小窗只显示必要操作；全套工具保留在完整播放器，避免弹窗越过小窗边界。 */
@Composable
internal fun PlayerFloatingWindow(
    session: PlayerSession,
    state: PlayerSessionState,
    onMove: (Float, Float) -> Unit,
    onResize: (Float) -> Unit,
    onScale: (Float) -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
) {
    val settings by PlayerSettingsStore.getInstance(androidx.compose.ui.platform.LocalContext.current).state.collectAsState()
    val companions by session.companions.state.collectAsState()
    var controls by remember { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var preparing by remember { mutableStateOf(false) }
    val move by rememberUpdatedState(onMove)
    val resize by rememberUpdatedState(onResize)
    val hostView = LocalView.current
    val accessibleMove = with(LocalDensity.current) { 48.dp.toPx() }
    var resizeOrigin by remember { mutableStateOf(Offset.Zero) }
    // 窗口在 MOVE 后改变原点。把每次采样投影到屏幕坐标，避免局部坐标反向抵消导致拖动抖动。
    fun screenPoint(local: Offset): Offset {
        val location = IntArray(2)
        hostView.getLocationOnScreen(location)
        return local + Offset(location[0].toFloat(), location[1].toFloat())
    }
    fun interact() { controls = true; revision++ }
    LaunchedEffect(state.paused, state.loading, state.error) {
        if (state.paused || state.loading || state.error != null) controls = true
    }
    LaunchedEffect(controls, revision, dragging, state.paused, state.loading, state.error, settings.controls.autoHideSeconds) {
        if (controls && !dragging && !state.paused && !state.loading && state.error == null) {
            delay(settings.controls.autoHideSeconds * 1000L)
            controls = false
        }
    }
    LaunchedEffect(state.loading, state.buffering) {
        preparing = false
        if (state.loading || state.buffering) { delay(160); preparing = true }
    }
    KiyoriBrowserTheme { PlayerCompactTheme(overlay = true) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).semantics {
            customActions = listOf(
                CustomAccessibilityAction("放大小窗") { onScale(1.15f); true },
                CustomAccessibilityAction("缩小小窗") { onScale(1f / 1.15f); true },
                CustomAccessibilityAction("向左移动") { move(-accessibleMove, 0f); true },
                CustomAccessibilityAction("向右移动") { move(accessibleMove, 0f); true },
                CustomAccessibilityAction("向上移动") { move(0f, -accessibleMove); true },
                CustomAccessibilityAction("向下移动") { move(0f, accessibleMove); true },
            )
        }) {
            AndroidView(factory = { createPlayerSurfaceView(it, session, PlayerSurfaceRole.FLOATING) }, modifier = Modifier.fillMaxSize())
            PlayerDanmakuLayer(state, companions, settings.danmaku)
            Box(Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { controls = !controls; revision++ }) }
                .pointerInput(Unit) {
                    var previous = Offset.Zero
                    detectDragGestures(onDragStart = { previous = screenPoint(it); dragging = true }, onDragEnd = { dragging = false; revision++ },
                        onDragCancel = { dragging = false }) { change, _ ->
                        change.consume()
                        val point = screenPoint(change.position)
                        val amount = point - previous
                        previous = point
                        move(amount.x, amount.y)
                    }
                })
            if (preparing && state.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = Color.White, strokeWidth = 2.dp)
            val compact = maxHeight < 168.dp
            // 横屏中的竖视频可能只有约 120dp 宽；不能把三颗 48dp 按钮硬塞进一行。
            val narrow = maxWidth < 144.dp
            val playInTopBar = compact && !narrow
            val showNext = state.hasNextQueueItem && maxWidth >= 248.dp
            val resizeRatio by rememberUpdatedState(maxWidth.value / maxHeight.value.coerceAtLeast(1f))
            if (controls || state.error != null) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent))),
                    verticalAlignment = Alignment.CenterVertically) {
                    PlayerChromeButton(Icons.Outlined.Close, "关闭小窗并停止播放", background = false, onClick = onClose)
                    Spacer(Modifier.weight(1f))
                    if (playInTopBar) PlayerChromeButton(if (state.paused) PlayerRoundedPlayIcon else PlayerRoundedPauseIcon,
                        if (state.paused) "播放" else "暂停", background = false, enabled = state.error == null) { session.togglePause(); interact() }
                    PlayerChromeButton(Icons.Outlined.OpenInFull, "恢复完整播放器", background = false,
                        enabled = state.surfaceLease.phase == PlayerSurfaceTransferPhase.FLOATING_ACTIVE || state.surfaceLease.currentOwner == null,
                        onClick = onRestore)
                }
                if (!playInTopBar && state.error == null && !preparing) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                    if (!narrow) PlayerChromeButton(Icons.Outlined.FastRewind, "后退 ${settings.seekStepSeconds} 秒", enabled = state.durationSeconds > 0 && !state.loading) { session.seekBackward(); interact() }
                    PlayerChromeButton(if (state.paused) PlayerRoundedPlayIcon else PlayerRoundedPauseIcon,
                        if (state.paused) "播放" else "暂停", iconSize = 30.dp) { session.togglePause(); interact() }
                    if (!narrow) PlayerChromeButton(Icons.Outlined.FastForward, "前进 ${settings.seekStepSeconds} 秒", enabled = state.durationSeconds > 0 && !state.loading) { session.seekForward(); interact() }
                }
                if (maxHeight >= 100.dp && !narrow && state.error == null) Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(end = 48.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))), verticalAlignment = Alignment.CenterVertically) {
                    PlayerChromeButton(Icons.Outlined.Remove, "缩小小窗", background = false) { onScale(1f / 1.15f); interact() }
                    PlayerChromeButton(Icons.Outlined.Add, "放大小窗", background = false) { onScale(1.15f); interact() }
                    if (showNext) PlayerChromeButton(Icons.Outlined.SkipNext, "下一集", background = false) { session.playNext(); interact() }
                }
                if (maxHeight >= 100.dp && state.error == null) Box(Modifier.align(Alignment.BottomEnd).size(48.dp)
                    .onGloballyPositioned { resizeOrigin = it.positionInRoot() }.pointerInput(Unit) {
                    var previous = Offset.Zero
                    detectDragGestures(onDragStart = { previous = screenPoint(resizeOrigin + it); dragging = true }, onDragEnd = { dragging = false; revision++ },
                        onDragCancel = { dragging = false }) { change, _ ->
                        change.consume()
                        // 手柄自身也会随尺寸移动，必须以手指的绝对位置计算，不累计局部位移。
                        val point = screenPoint(resizeOrigin + change.position)
                        val delta = point - previous
                        previous = point
                        resize((delta.x + delta.y / resizeRatio) / (1f + 1f / (resizeRatio * resizeRatio)))
                        interact()
                    }
                }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.OpenInFull, "拖动调整小窗大小", tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
            state.error?.let { message ->
                Text(message, Modifier.align(Alignment.Center).padding(start = 12.dp, end = 12.dp, top = 48.dp, bottom = 8.dp),
                    color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (state.durationSeconds > 0) LinearProgressIndicator(
                progress = { (state.positionSeconds / state.durationSeconds).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary, trackColor = Color.White.copy(alpha = 0.22f),
                gapSize = 0.dp, drawStopIndicator = {},
            )
        }
    } }
}
