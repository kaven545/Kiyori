package com.ai.assistance.operit.ui.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.ai.assistance.operit.core.player.*
import kotlinx.coroutines.delay

@Composable
internal fun PlayerTopControls(state: PlayerSessionState, networkSpeedBytesPerSecond: Long, batteryText: String,
    clockText: String, settings: PlayerSettings, isPortrait: Boolean,
    onBack: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit, modifier: Modifier = Modifier) {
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
            if (!isPortrait) PlayerPrimaryActions(settings, onPanel, onInteraction)
        }
        if (isPortrait) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PlayerPrimaryActions(settings, onPanel, onInteraction)
        }
    }
}

@Composable
private fun PlayerPrimaryActions(settings: PlayerSettings, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit) {
    Row {
        listOf(Triple(Icons.Outlined.Subtitles, "字幕", PlayerPanel.SUBTITLE), Triple(Icons.Outlined.ChatBubbleOutline, "弹幕", PlayerPanel.DANMAKU),
            Triple(Icons.Outlined.Audiotrack, "音轨", PlayerPanel.AUDIO), Triple(Icons.Outlined.MoreVert, "更多", PlayerPanel.MORE)).forEach { (icon, label, page) ->
            PlayerChromeButton(icon, label, settings.controls.buttonBackground) { onInteraction(); onPanel(page) }
        }
    }
}

@Composable
internal fun PlayerChromeButton(icon: ImageVector, label: String, background: Boolean = true, enabled: Boolean = true,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    // 热区保持 48dp；视觉衬底只有 32dp，避免四个入口形成大块深色胶囊。
    Box(modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).background(if (background) Color.Black.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = Color.White.copy(alpha = if (enabled) 1f else 0.32f))
        }
    }
}

@Composable
internal fun BoxScope.PlayerBottomControls(state: PlayerSessionState, settings: PlayerSettings, session: PlayerSession,
    isPortrait: Boolean, onRotate: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit,
    onPopupVisibilityChanged: (Boolean) -> Unit, onSeekInteractionChanged: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var draft by remember(state.loadGeneration) { mutableStateOf<Double?>(null) }
    val duration = state.durationSeconds.coerceAtLeast(0.0)
    val position = (draft ?: state.positionSeconds).coerceIn(0.0, duration.coerceAtLeast(0.01))
    val chapters = if (settings.chapterBarEnabled) state.chapters else emptyList()
    LaunchedEffect(draft, settings.seekbarThumbnailEnabled) {
        val target = draft
        if (target == null || !settings.seekbarThumbnailEnabled) session.clearSeekPreview()
        else { delay(120); session.requestSeekPreview(target) }
    }
    if (draft != null && settings.seekbarThumbnailEnabled) PlayerSeekPreviewCard(state.seekPreview, position,
        chapterAtPosition(chapters, position), Modifier.align(Alignment.BottomCenter).padding(bottom = 144.dp))
    PlayerBottomBarContainer(Modifier.align(Alignment.BottomCenter).then(modifier)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${formatPlayerTime(position)} / ${formatPlayerTime(duration)}", color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Text(chapterAtPosition(chapters, position)?.title.orEmpty(), Modifier.weight(1f), color = Color.White.copy(alpha = 0.72f),
                fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton({ onInteraction(); onPanel(PlayerPanel.QUEUE) }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("选集 ${state.queueIndex + 1}/${state.queueSize}", fontSize = 11.sp, maxLines = 1)
            }
        }
        LegacySeekBar(position, duration, chapters, { draft = it }, { target -> session.seekTo(target); draft = null; session.clearSeekPreview() },
            { draft = null; session.clearSeekPreview() }, { onSeekInteractionChanged(true); onInteraction() },
            { onSeekInteractionChanged(false); onInteraction() }, Modifier.fillMaxWidth().height(24.dp))
        PlayerTransportRow {
            if (!isPortrait) Anime4KTextControl(state.anime4KMode, session::setAnime4KMode, onInteraction, onPopupVisibilityChanged)
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                PlayerChromeButton(Icons.Outlined.SkipPrevious, "上一集", settings.controls.buttonBackground, enabled = state.hasPreviousQueueItem) { onInteraction(); session.playPrevious() }
                if (!isPortrait) PlayerChromeButton(Icons.Outlined.FastRewind, "后退 ${settings.seekStepSeconds} 秒", settings.controls.buttonBackground) { onInteraction(); session.seekBackward() }
                PlayerChromeButton(if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, if (state.paused) "播放" else "暂停", settings.controls.buttonBackground) { onInteraction(); session.togglePause() }
                if (!isPortrait) PlayerChromeButton(Icons.Outlined.FastForward, "前进 ${settings.seekStepSeconds} 秒", settings.controls.buttonBackground) { onInteraction(); session.seekForward() }
                PlayerChromeButton(Icons.Outlined.SkipNext, "下一集", settings.controls.buttonBackground, enabled = state.hasNextQueueItem) { onInteraction(); session.playNext() }
            }
            PlayerSpeedMenu(state.speed, session, onInteraction, onPopupVisibilityChanged, size = 48.dp, padding = 14.dp)
            PlayerChromeButton(Icons.Outlined.ScreenRotation, "旋转", settings.controls.buttonBackground, enabled = !settings.followGravityRotation) { onInteraction(); onRotate() }
        }
    }
}

@Composable
internal fun PlayerBottomBarContainer(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = 12.dp, vertical = 4.dp), content = content)
}

/** 横排有独立高度，任何菜单内部的 fillMaxSize 都不得反向撑高底栏。 */
@Composable
internal fun PlayerTransportRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun BoxScope.PlayerAuxiliaryControls(topBarHeight: Dp, bottomBarHeight: Dp, settings: PlayerSettings, downloadEnabled: Boolean, onScreenshot: () -> Unit,
    onLock: () -> Unit, onDownload: () -> Unit, onInteraction: () -> Unit, modifier: Modifier = Modifier) {
    if (topBarHeight <= 0.dp || bottomBarHeight <= 0.dp) return
    val actions: @Composable () -> Unit = {
        PlayerChromeButton(Icons.Outlined.Screenshot, "截图", settings.controls.buttonBackground) { onInteraction(); onScreenshot() }
        PlayerChromeButton(Icons.Outlined.LockOpen, "锁定控制", settings.controls.buttonBackground) { onInteraction(); onLock() }
        if (downloadEnabled) PlayerChromeButton(Icons.Outlined.Download, "下载视频", settings.controls.buttonBackground) { onInteraction(); onDownload() }
    }
    // 用实测高度扣除上下栏（包含安全区和字体），而不是猜测设备的横屏留白。
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = topBarHeight, bottom = bottomBarHeight)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(end = 8.dp)) {
        val verticalHeight = if (downloadEnabled) 148.dp else 98.dp
        if (maxHeight < verticalHeight) Row(Modifier.align(Alignment.CenterEnd).then(modifier), content = { actions() })
        else Column(Modifier.align(Alignment.CenterEnd).then(modifier), verticalArrangement = Arrangement.spacedBy(2.dp), content = { actions() })
    }
}
