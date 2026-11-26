package com.kiyori.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.canListenToVideo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

@Composable
internal fun PlayerTopControls(state: PlayerSessionState, networkSpeedBytesPerSecond: Long, batteryText: String,
    clockText: String, settings: PlayerSettings, isPortrait: Boolean,
    onBack: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit, modifier: Modifier = Modifier,
    onListen: (() -> Unit)? = null, onFloating: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(horizontal = 8.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerChromeButton(Icons.AutoMirrored.Outlined.ArrowBack, "返回", settings.controls.buttonBackground, onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(state.request?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium,
                    fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = buildList {
                    if (settings.controls.showClock) add(clockText)
                    if (settings.controls.showBattery) add("电量 $batteryText")
                    if (settings.controls.showNetworkSpeed) { val speed = formatPlayerNetworkSpeed(networkSpeedBytesPerSecond); add(speed.first + " " + speed.second) }
                }.joinToString("  ·  ")
                if (status.isNotBlank()) Text(status, color = Color.White.copy(alpha = 0.68f), fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!isPortrait) PlayerPrimaryActions(onPanel, onInteraction, onListen, state, onFloating)
        }
        if (isPortrait) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val actionCount =
                5 +
                    (if (state.request?.resolveQuality != null) 1 else 0) +
                    (if (onFloating != null) 1 else 0) +
                    (if (onListen != null) 1 else 0)
            // 竖屏窄宽度下最多 8 个操作项；按可用宽度自适应槽宽，防止顶部“插帧”或“更多”被挤出屏幕。
            val slotWidth =
                if (actionCount * 48f > maxWidth.value) {
                    (maxWidth / actionCount).coerceAtLeast(36.dp)
                } else {
                    48.dp
                }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PlayerPrimaryActions(onPanel, onInteraction, onListen, state, onFloating, slotWidth = slotWidth)
            }
        }
    }
}

@Composable
private fun PlayerPrimaryActions(
    onPanel: (PlayerPanel) -> Unit,
    onInteraction: () -> Unit,
    onListen: (() -> Unit)?,
    state: PlayerSessionState,
    onFloating: (() -> Unit)?,
    slotWidth: Dp = 48.dp,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.request?.resolveQuality != null) PlayerChromeButton(Icons.Outlined.HighQuality, "画质", background = false, slotWidth = slotWidth) {
            onInteraction(); onPanel(PlayerPanel.QUALITY)
        }
        if (onFloating != null) PlayerChromeButton(Icons.Outlined.PictureInPictureAlt, "小窗播放", background = false, slotWidth = slotWidth) { onInteraction(); onFloating() }
        if (onListen != null) PlayerChromeButton(Icons.Outlined.Headphones, "听视频", background = false,
            enabled = canListenToVideo(state), slotWidth = slotWidth) { onInteraction(); onListen() }
        PlayerFrameInterpolationTopButton(state.frameInterpolation, slotWidth = slotWidth) { onInteraction(); onPanel(PlayerPanel.FRAME_INTERPOLATION) }
        listOf(Triple(Icons.Outlined.Subtitles, "字幕", PlayerPanel.SUBTITLE), Triple(Icons.Outlined.Bookmarks, "章节", PlayerPanel.CHAPTERS),
            Triple(Icons.Outlined.Audiotrack, "音轨", PlayerPanel.AUDIO), Triple(Icons.Outlined.MoreVert, "更多", PlayerPanel.MORE)).forEach { (icon, label, page) ->
            PlayerChromeButton(icon, label, background = false, slotWidth = slotWidth) { onInteraction(); onPanel(page) }
        }
    }
}

@Composable
private fun PlayerFrameInterpolationTopButton(
    interpolation: PlayerFrameInterpolationSettings,
    slotWidth: Dp = 48.dp,
    onClick: () -> Unit,
) {
    val active = interpolation.enabled
    val description =
        if (active) "二倍插帧，当前 ${interpolation.mode.displayName}" else "二倍插帧，当前关闭"
    Box(
        modifier =
            Modifier
                .width(slotWidth)
                .height(48.dp)
                .clip(KiyoriUiShapes.control)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .clip(KiyoriUiShapes.small)
                    .background(if (active) PlayerAccent.copy(alpha = 0.20f) else Color.Transparent)
                    .padding(horizontal = if (slotWidth < 44.dp) 2.dp else 4.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "插帧",
                color = if (active) PlayerAccent else Color.White,
                fontSize = if (slotWidth < 44.dp) 10.sp else 11.sp,
                lineHeight = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                // 极窄竖屏与大字体下省去 "2×" 前缀，确保两字档位名（极致/动画等）完整显示不裁切。
                text = when {
                    !active -> "关"
                    slotWidth < 44.dp -> interpolation.mode.shortLabel
                    else -> "2×${interpolation.mode.shortLabel}"
                },
                color = if (active) PlayerAccent else Color.White.copy(alpha = 0.72f),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun PlayerChromeButton(icon: ImageVector, label: String, background: Boolean = true, enabled: Boolean = true,
    modifier: Modifier = Modifier, tint: Color = Color.White, iconSize: Dp = 20.dp, slotWidth: Dp = 48.dp, onClick: () -> Unit) {
    // 热区保持 48dp 高；视觉衬底只有 32dp，避免四个入口形成大块深色胶囊。
    Box(modifier.width(slotWidth).height(48.dp).clip(KiyoriUiShapes.control).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(maxOf(32.dp, iconSize)).background(if (background) Color.Black.copy(alpha = 0.18f) else Color.Transparent, KiyoriUiShapes.control), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(iconSize), tint = tint.copy(alpha = if (enabled) 1f else 0.32f))
        }
    }
}

@Composable
internal fun BoxScope.PlayerBottomControls(state: PlayerSessionState, settings: PlayerSettings, session: PlayerSession,
    isPortrait: Boolean, onRotate: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit,
    onSeekInteractionChanged: (Boolean) -> Unit, modifier: Modifier = Modifier, gestureSeekPreview: Double? = null) {
    var draft by remember(state.loadGeneration) { mutableStateOf<Double?>(null) }
    val duration = state.durationSeconds.coerceAtLeast(0.0)
    val position = (draft ?: gestureSeekPreview ?: state.positionSeconds).coerceIn(0.0, duration.coerceAtLeast(0.01))
    val chapters = if (settings.chapterBarEnabled) state.chapters else emptyList()
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(settings.seekbarThumbnailEnabled, state.loadGeneration) {
        snapshotFlow { draft to latestState.bufferedPositionSeconds }.conflate().collect { (target, _) ->
            if (target == null || !settings.seekbarThumbnailEnabled) session.clearSeekPreview()
            else {
                session.requestSeekPreview(target)
                // 首次立即请求；持续拖动也发布最新目标，不重置 debounce 而永远等不到提帧。
                delay(50)
            }
        }
    }
    if (draft != null && settings.seekbarThumbnailEnabled) PlayerSeekPreviewCard(state.seekPreview, position,
        chapterAtPosition(chapters, position), Modifier.align(Alignment.BottomCenter).padding(bottom = 144.dp))
    PlayerBottomBarContainer(Modifier.align(Alignment.BottomCenter).then(modifier),
        horizontalPadding = if (!isPortrait && with(androidx.compose.ui.platform.LocalDensity.current) {
            androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() < 340.dp
        }) 60.dp else 12.dp) {
        Row(Modifier.fillMaxWidth().heightIn(min = PlayerControlGeometry.timeRow.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${formatPlayerTime(position)} / ${formatPlayerTime(duration)}", color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Text(chapterAtPosition(chapters, position)?.title.orEmpty(), Modifier.weight(1f), color = Color.White.copy(alpha = 0.72f),
                fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.clip(KiyoriUiShapes.small).clickable(role = Role.Button) { onInteraction(); onPanel(PlayerPanel.QUEUE) }
                .padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null, Modifier.size(18.dp), tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text(if (state.queueSize > 0) "选集 ${state.queueIndex + 1}/${state.queueSize}" else "选集", color = Color.White, fontSize = 11.sp, maxLines = 1)
            }
        }
        LegacySeekBar(position, duration, chapters, { draft = it }, { target -> session.seekTo(target); draft = null; session.clearSeekPreview() },
            { draft = null; session.clearSeekPreview() }, { onSeekInteractionChanged(true); onInteraction() },
            { onSeekInteractionChanged(false); onInteraction() }, Modifier.fillMaxWidth().height(PlayerControlGeometry.seekRow.dp), bufferedRange = playerBufferedFractionRange(state))
        PlayerNineControlRow(listOf(
            { Anime4KTextControl(state.anime4KMode, { onInteraction(); onPanel(PlayerPanel.ANIME4K) }) },
            { PlayerDanmakuButton(settings.danmaku.enabled) { onInteraction(); onPanel(PlayerPanel.DANMAKU) } },
            { PlayerChromeButton(Icons.Rounded.SkipPrevious, "上一集", background = false, iconSize = 22.dp, enabled = state.hasPreviousQueueItem) { onInteraction(); session.playPrevious() } },
            { PlayerChromeButton(Icons.Rounded.FastRewind, "后退 ${settings.seekStepSeconds} 秒", background = false, iconSize = PlayerControlGeometry.seekIcon.dp, enabled = duration > 0 && !state.loading) { onInteraction(); session.seekBackward() } },
            { PlayerChromeButton(if (state.paused) PlayerRoundedPlayIcon else PlayerRoundedPauseIcon, if (state.paused) "播放" else "暂停", background = false, iconSize = PlayerControlGeometry.playIcon.dp,
                tint = Color.White) { onInteraction(); session.togglePause() } },
            { PlayerChromeButton(Icons.Rounded.FastForward, "前进 ${settings.seekStepSeconds} 秒", background = false, iconSize = PlayerControlGeometry.seekIcon.dp, enabled = duration > 0 && !state.loading) { onInteraction(); session.seekForward() } },
            { PlayerChromeButton(Icons.Rounded.SkipNext, "下一集", background = false, iconSize = 22.dp, enabled = state.hasNextQueueItem) { onInteraction(); session.playNext() } },
            { PlayerSpeedControl(state.speed) { onInteraction(); onPanel(PlayerPanel.SPEED) } },
            { PlayerChromeButton(Icons.Outlined.ScreenRotation, if (settings.followGravityRotation) "自动旋转已开启" else "旋转", settings.controls.buttonBackground, enabled = !settings.followGravityRotation) { onInteraction(); onRotate() } },
        ))
    }
}

@Composable
internal fun PlayerBottomBarContainer(modifier: Modifier = Modifier, horizontalPadding: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = horizontalPadding, vertical = 4.dp), content = content)
}

/** 横排有独立高度，任何菜单内部的 fillMaxSize 都不得反向撑高底栏。 */
@Composable
internal fun PlayerTransportRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().height(PlayerControlGeometry.transportRow.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** 全屏与小窗共用控制层规格；小窗只投影一个比例，不维护独立的尺寸断点。 */
internal object PlayerControlGeometry {
    const val timeRow = 28f
    const val seekRow = 24f
    const val transportRow = 48f
    const val playIcon = 36f
    const val seekIcon = 28f
}

internal fun playerFloatingControlScale(widthDp: Float, heightDp: Float): Float =
    minOf(widthDp / 360f, heightDp / 202.5f)

/** 每项拥有独立且不相交的槽位，窄竖屏仍完整显示九项，子项不能挤走后面的控件。 */
@Composable
internal fun PlayerNineControlRow(items: List<@Composable () -> Unit>, modifier: Modifier = Modifier) {
    require(items.size == 9)
    PlayerTransportRow(modifier) {
        items.forEach { item -> Box(Modifier.weight(1f).height(48.dp).clip(KiyoriUiShapes.small), contentAlignment = Alignment.Center) { item() } }
    }
}

@Composable
internal fun PlayerDanmakuButton(enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(KiyoriUiShapes.control).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (enabled) PlayerDanmakuOnIcon else PlayerDanmakuOffIcon, if (enabled) "弹幕设置，显示已开启" else "弹幕设置，显示已关闭",
            Modifier.size(24.dp), tint = Color.White)
    }
}

// Material PlayArrow 的留白使 36dp 图标实际小于 28dp 快进；显式圆角轮廓保证视觉层级。
internal val PlayerRoundedPlayIcon = ImageVector.Builder("PlayerRoundedPlay", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.White)) {
        moveTo(6f, 2.7f)
        quadTo(3.5f, 1.25f, 3.5f, 4.2f)
        lineTo(3.5f, 19.8f)
        quadTo(3.5f, 22.75f, 6f, 21.3f)
        lineTo(20.1f, 13.45f)
        quadTo(22.6f, 12f, 20.1f, 10.55f)
        close()
    }
}.build()

internal val PlayerRoundedPauseIcon = ImageVector.Builder("PlayerRoundedPause", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.White)) {
        for (left in listOf(4f, 15f)) {
            moveTo(left + 1.5f, 3f); lineTo(left + 3.5f, 3f); quadTo(left + 5f, 3f, left + 5f, 4.5f)
            lineTo(left + 5f, 19.5f); quadTo(left + 5f, 21f, left + 3.5f, 21f)
            lineTo(left + 1.5f, 21f); quadTo(left, 21f, left, 19.5f)
            lineTo(left, 4.5f); quadTo(left, 3f, left + 1.5f, 3f); close()
        }
    }
}.build()

@Composable
internal fun BoxScope.PlayerAuxiliaryControls(topBarHeight: Dp, bottomBarHeight: Dp, settings: PlayerSettings, downloadEnabled: Boolean, onScreenshot: () -> Unit,
    onLock: () -> Unit, onDownload: () -> Unit, onInteraction: () -> Unit, modifier: Modifier = Modifier) {
    if (topBarHeight <= 0.dp || bottomBarHeight <= 0.dp) return
    // 锁定按钮以整个画面的中心为锚点，不能跟随不对称的上下栏移动。
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(end = 8.dp)) {
        val gap = 52.dp
        Column(Modifier.align(Alignment.CenterEnd).then(modifier).width(48.dp).height(gap * 2 + 48.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PlayerChromeButton(Icons.Outlined.PhotoCamera, "截图", background = false, iconSize = 26.dp) { onInteraction(); onScreenshot() }
            PlayerChromeButton(Icons.Outlined.LockOpen, "锁定控制", background = false, iconSize = 26.dp) { onInteraction(); onLock() }
            PlayerChromeButton(Icons.Outlined.Download, if (downloadEnabled) "下载视频" else "视频下载说明", background = false,
                iconSize = 26.dp) { onInteraction(); onDownload() }
        }
    }
}

@Composable
internal fun BoxScope.PlayerUnlockControl(settings: PlayerSettings, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(end = 8.dp)) {
        PlayerChromeButton(Icons.Outlined.Lock, "解锁控制", background = false,
            modifier = Modifier.align(Alignment.CenterEnd).then(modifier), iconSize = 26.dp, onClick = onUnlock)
    }
}
