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
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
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
import androidx.compose.ui.unit.sp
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
            // 所有控制层尺寸使用同一比例；不能保留固定48dp底栏或单独钳制图标。
            val visualScale = playerFloatingControlScale(maxWidth.value, maxHeight.value)
            val edgeHeight = (PlayerControlGeometry.transportRow * visualScale).dp
            val handleSize = edgeHeight
            if (preparing && state.error == null) CircularProgressIndicator(
                Modifier.align(Alignment.Center).size((20 * visualScale).dp), color = Color.White, strokeWidth = (2 * visualScale).dp)
            val canSeek = state.durationSeconds.isFinite() && state.durationSeconds > 0 && !state.loading && state.error == null
            val showNext = state.hasNextQueueItem
            val resizeRatio by rememberUpdatedState(maxWidth.value / maxHeight.value.coerceAtLeast(1f))
            if (controls || state.error != null) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height((64 * visualScale).dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.60f), Color.Transparent))))
                if (state.error == null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((104 * visualScale).dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.52f)))))
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(edgeHeight).padding(horizontal = (4 * visualScale).dp)) {
                    PlayerFloatingButton(Icons.Outlined.Close, "关闭小窗并停止播放", Modifier.align(Alignment.CenterStart),
                        targetHeight = edgeHeight, targetWidth = edgeHeight, iconSize = (24 * visualScale).dp, onClick = onClose)
                    if (showNext && state.error == null) PlayerFloatingButton(Icons.Outlined.SkipNext, "下一集", Modifier.align(Alignment.Center),
                        targetHeight = edgeHeight, targetWidth = edgeHeight, iconSize = (22 * visualScale).dp) { session.playNext(); interact() }
                    PlayerFloatingButton(Icons.Outlined.Fullscreen, "恢复完整播放器", Modifier.align(Alignment.CenterEnd),
                        targetHeight = edgeHeight, targetWidth = edgeHeight, iconSize = (24 * visualScale).dp,
                        enabled = state.surfaceLease.phase == PlayerSurfaceTransferPhase.FLOATING_ACTIVE || state.surfaceLease.currentOwner == null,
                        onClick = onRestore)
                }
                if (state.error == null && !state.loading) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = (4 * visualScale).dp),
                    horizontalArrangement = Arrangement.spacedBy((16 * visualScale).dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayerFloatingButton(Icons.Rounded.FastRewind, "后退 ${settings.seekStepSeconds} 秒", iconSize = (PlayerControlGeometry.seekIcon * visualScale).dp,
                        targetHeight = edgeHeight, targetWidth = edgeHeight,
                        enabled = canSeek) { session.seekBackward(); interact() }
                    PlayerFloatingButton(if (state.paused) PlayerRoundedPlayIcon else PlayerRoundedPauseIcon,
                        if (state.paused) "播放" else "暂停", iconSize = (PlayerControlGeometry.playIcon * visualScale).dp,
                        targetHeight = edgeHeight, targetWidth = edgeHeight) { session.togglePause(); interact() }
                    PlayerFloatingButton(Icons.Rounded.FastForward, "前进 ${settings.seekStepSeconds} 秒", iconSize = (PlayerControlGeometry.seekIcon * visualScale).dp,
                        targetHeight = edgeHeight, targetWidth = edgeHeight,
                        enabled = canSeek) { session.seekForward(); interact() }
                }
                // 进度在底栏上方；手柄与三键使用相同比例和高度，右侧槽位始终独立。
                if (state.error == null) Box(Modifier.align(Alignment.BottomEnd).padding(bottom = (4 * visualScale).dp).size(handleSize)
                    .semantics { contentDescription = "拖动调整小窗大小" }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size((22 * visualScale).dp)) {
                        for (inset in listOf(5f, 11f, 17f)) drawLine(Color.White.copy(alpha = 0.82f),
                            Offset(size.width * inset / 22f, size.height - (2 * visualScale).dp.toPx()),
                            Offset(size.width - (2 * visualScale).dp.toPx(), size.height * inset / 22f),
                            strokeWidth = (1.6f * visualScale).dp.toPx(), cap = StrokeCap.Round)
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
                Text(message, Modifier.align(Alignment.Center).padding(start = (12 * visualScale).dp, end = (12 * visualScale).dp, top = edgeHeight, bottom = (8 * visualScale).dp),
                    color = Color.White, style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = (12 * visualScale).sp, lineHeight = (16 * visualScale).sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            key(state.request?.requestId, state.loadGeneration, state.runtimeGeneration, canSeek) {
                PlayerFloatingProgress(state, interactive = controls && state.error == null && !state.loading,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = if (controls || state.error != null) edgeHeight + (4 * visualScale).dp else 0.dp).fillMaxWidth(),
                    onActive = { seeking = it; interact() }, onSeek = { target ->
                        val live = session.state.value
                        // 触点属于按下时的媒体；切集、重连和错误后的迟到 UP 不能操作新视频。
                        if (live.request?.requestId == state.request?.requestId && live.loadGeneration == state.loadGeneration &&
                            live.runtimeGeneration == state.runtimeGeneration && !live.loading && live.error == null &&
                            live.durationSeconds.isFinite() && live.durationSeconds > 0.0) session.seekTo(target)
                    }, hitHeight = ((PlayerControlGeometry.timeRow + PlayerControlGeometry.seekRow) * visualScale).dp,
                    scale = visualScale, docked = !controls && state.error == null)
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
    targetWidth: Dp = 48.dp,
    onClick: () -> Unit,
) {
    val configuration = LocalViewConfiguration.current
    // 按当前比例分配真实槽位，禁止默认48dp扩展侵入相邻控件；无障碍动作由语义保留。
    CompositionLocalProvider(LocalViewConfiguration provides object : androidx.compose.ui.platform.ViewConfiguration by configuration {
        override val minimumTouchTargetSize = DpSize(targetWidth, targetHeight)
    }) {
        Box(modifier.size(width = targetWidth, height = targetHeight).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(iconSize),
                tint = Color.White.copy(alpha = if (enabled) 1f else 0.32f))
        }
    }
}
