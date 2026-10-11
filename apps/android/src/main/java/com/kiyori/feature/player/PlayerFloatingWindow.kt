package com.kiyori.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.runtime.player.PlayerSurfaceRole
import com.kiyori.runtime.player.PlayerSurfaceTransferPhase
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
    var seeking by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var preparing by remember { mutableStateOf(false) }
    val move by rememberUpdatedState(onMove)
    val resize by rememberUpdatedState(onResize)
    val accessibleMove = with(LocalDensity.current) { 48.dp.toPx() }
    fun interact() { controls = true; revision++ }
    LaunchedEffect(state.paused, state.loading, state.error) {
        if (state.paused || state.loading || state.error != null) controls = true
    }
    LaunchedEffect(controls, revision, dragging, seeking, state.paused, state.loading, state.error, settings.controls.autoHideSeconds) {
        if (controls && !dragging && !seeking && !state.paused && !state.loading && state.error == null) {
            delay(settings.controls.autoHideSeconds * 1000L)
            controls = false
        }
    }
    LaunchedEffect(state.loading, state.buffering) {
        preparing = false
        if (state.loading || state.buffering) { delay(160); preparing = true }
    }
    KiyoriBrowserTheme { PlayerCompactTheme(overlay = true) {
        val shape = RoundedCornerShape(PLAYER_FLOATING_CORNER_DP.dp)
        BoxWithConstraints(Modifier.fillMaxSize().clip(shape).background(Color.Black)
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape).semantics {
            customActions = listOf(
                CustomAccessibilityAction("放大小窗") { onScale(1.15f); true },
                CustomAccessibilityAction("缩小小窗") { onScale(1f / 1.15f); true },
                CustomAccessibilityAction("向左移动") { move(-accessibleMove, 0f); true },
                CustomAccessibilityAction("向右移动") { move(accessibleMove, 0f); true },
                CustomAccessibilityAction("向上移动") { move(0f, -accessibleMove); true },
                CustomAccessibilityAction("向下移动") { move(0f, accessibleMove); true },
            )
        }) {
            AndroidView(factory = { createPlayerFloatingSurfaceView(it, session) }, modifier = Modifier.fillMaxSize())
            PlayerDanmakuLayer(state, companions, settings.danmaku)
            AndroidView(factory = { PlayerFloatingTouchView(it) }, modifier = Modifier.fillMaxSize(), update = {
                it.onDelta = { dx, dy -> move(dx, dy) }
                it.onGestureActive = { active -> dragging = active; if (!active) revision++ }
                it.onTap = { controls = !controls; revision++ }
            })
            if (preparing && state.error == null) CircularProgressIndicator(
                Modifier.align(Alignment.Center).size(20.dp), color = Color.White, strokeWidth = 2.dp)
            // 112dp 最小高度无法容纳三条 48dp 热区；底栏保留 48dp，上栏/进度各分配 32dp。
            // 正常窗口仍用 48dp。图标随画框缩小，触摸目标不能反过来放大图标。
            val compact = maxHeight < 144.dp
            val edgeHeight = if (compact) ((maxHeight - 48.dp) / 2).coerceIn(24.dp, 32.dp) else 48.dp
            val narrow = maxWidth < 192.dp
            val visualScale = minOf(maxWidth.value / 320f, maxHeight.value / 180f).coerceIn(0.75f, 1f)
            val handleSize = if (maxWidth >= 240.dp) 48.dp else 24.dp
            val canSeek = state.durationSeconds.isFinite() && state.durationSeconds > 0 && !state.loading && state.error == null
            val showNext = state.hasNextQueueItem && !narrow
            val resizeRatio by rememberUpdatedState(maxWidth.value / maxHeight.value.coerceAtLeast(1f))
            if (controls || state.error != null) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(64.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.60f), Color.Transparent))))
                if (maxHeight >= 100.dp && state.error == null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(edgeHeight + 48.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.52f)))))
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(edgeHeight).padding(horizontal = 4.dp)) {
                    PlayerFloatingButton(Icons.Outlined.Close, "关闭小窗并停止播放", Modifier.align(Alignment.CenterStart),
                        targetHeight = edgeHeight, iconSize = (20 * visualScale).dp, onClick = onClose)
                    if (showNext && state.error == null) PlayerFloatingButton(Icons.Outlined.SkipNext, "下一集", Modifier.align(Alignment.Center),
                        targetHeight = edgeHeight, iconSize = (20 * visualScale).dp) { session.playNext(); interact() }
                    PlayerFloatingButton(Icons.Outlined.Fullscreen, "恢复完整播放器", Modifier.align(Alignment.CenterEnd),
                        targetHeight = edgeHeight, iconSize = (20 * visualScale).dp,
                        enabled = state.surfaceLease.phase == PlayerSurfaceTransferPhase.FLOATING_ACTIVE || state.surfaceLease.currentOwner == null,
                        onClick = onRestore)
                }
                if (state.error == null && !state.loading) Row(Modifier.align(Alignment.BottomCenter), verticalAlignment = Alignment.CenterVertically) {
                    if (!narrow) PlayerFloatingButton(Icons.Outlined.FastRewind, "后退 ${settings.seekStepSeconds} 秒", iconSize = (24 * visualScale).dp,
                        enabled = canSeek) { session.seekBackward(); interact() }
                    PlayerFloatingButton(if (state.paused) PlayerRoundedPlayIcon else PlayerRoundedPauseIcon,
                        if (state.paused) "播放" else "暂停", iconSize = (28 * visualScale).dp) { session.togglePause(); interact() }
                    if (!narrow) PlayerFloatingButton(Icons.Outlined.FastForward, "前进 ${settings.seekStepSeconds} 秒", iconSize = (24 * visualScale).dp,
                        enabled = canSeek) { session.seekForward(); interact() }
                }
                // 进度在底栏上方；手柄与三键同一行、靠右，窄窗只缩小手柄而不挤占三键热区。
                if (maxHeight >= 100.dp && state.error == null) Box(Modifier.align(Alignment.BottomEnd).width(handleSize).height(48.dp)
                    .semantics { contentDescription = "拖动调整小窗大小" }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(if (handleSize < 48.dp) 16.dp else 22.dp)) {
                        for (inset in listOf(5f, 11f, 17f)) drawLine(Color.White.copy(alpha = 0.82f),
                            Offset(size.width * inset / 22f, size.height - 2.dp.toPx()),
                            Offset(size.width - 2.dp.toPx(), size.height * inset / 22f),
                            strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    }
                    AndroidView(factory = { PlayerFloatingTouchView(it) }, modifier = Modifier.fillMaxSize(), update = {
                        it.onDelta = { dx, dy ->
                            resize((dx + dy / resizeRatio) / (1f + 1f / (resizeRatio * resizeRatio)))
                        }
                        it.onGestureActive = { active -> dragging = active; interact() }
                    })
                }
            }
            state.error?.let { message ->
                Text(message, Modifier.align(Alignment.Center).padding(start = 12.dp, end = 12.dp, top = 48.dp, bottom = 8.dp),
                    color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            key(state.request?.requestId, state.loadGeneration, state.runtimeGeneration, canSeek) {
                PlayerFloatingProgress(state, interactive = controls && state.error == null && !state.loading && maxHeight >= 100.dp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp).fillMaxWidth(),
                    onActive = { seeking = it; interact() }, onSeek = { target ->
                        val live = session.state.value
                        // 触点属于按下时的媒体；切集、重连和错误后的迟到 UP 不能操作新视频。
                        if (live.request?.requestId == state.request?.requestId && live.loadGeneration == state.loadGeneration &&
                            live.runtimeGeneration == state.runtimeGeneration && !live.loading && live.error == null &&
                            live.durationSeconds.isFinite() && live.durationSeconds > 0.0) session.seekTo(target)
                    }, hitHeight = edgeHeight)
            }
        }
    } }
}

/** 只画图标，不用圆形衬底遮挡视频；视觉尺寸和触摸区域分别控制。 */
@Composable
private fun PlayerFloatingButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Dp = 20.dp,
    targetHeight: Dp = 48.dp,
    onClick: () -> Unit,
) {
    val configuration = LocalViewConfiguration.current
    // Compose 默认扩到 48dp；短窗的顶栏必须限制到实际分配区域，不能隐式吞掉中央键。
    CompositionLocalProvider(LocalViewConfiguration provides object : androidx.compose.ui.platform.ViewConfiguration by configuration {
        override val minimumTouchTargetSize = DpSize(48.dp, targetHeight)
    }) {
        Box(modifier.size(width = 48.dp, height = targetHeight).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(iconSize),
                tint = Color.White.copy(alpha = if (enabled) 1f else 0.32f))
        }
    }
}
