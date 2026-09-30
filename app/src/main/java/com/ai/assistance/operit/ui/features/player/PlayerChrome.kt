package com.ai.assistance.operit.ui.features.player

import androidx.compose.foundation.background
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
import com.ai.assistance.operit.core.player.*
import kotlinx.coroutines.delay

@Composable
internal fun PlayerTopControls(state: PlayerSessionState, networkSpeedBytesPerSecond: Long, batteryText: String,
    clockText: String, session: PlayerSession, settings: PlayerSettings, isPortrait: Boolean,
    onBack: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit, onPopupVisibilityChanged: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerChromeButton(Icons.AutoMirrored.Outlined.ArrowBack, "返回", settings.controls.buttonBackground, onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.request?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = if (isPortrait) 2 else 1, overflow = TextOverflow.Ellipsis)
                val status = buildList {
                    if (settings.controls.showClock) add(clockText)
                    if (settings.controls.showBattery) add("电量 $batteryText")
                    if (settings.controls.showNetworkSpeed) { val speed = formatPlayerNetworkSpeed(networkSpeedBytesPerSecond); add(speed.first + " " + speed.second) }
                }.joinToString("  ·  ")
                if (status.isNotBlank()) Text(status, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!isPortrait) PlayerPrimaryActions(settings, onPanel, onInteraction)
        }
        if (isPortrait) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            PlayerPrimaryActions(settings, onPanel, onInteraction)
        }
    }
}

@Composable
private fun PlayerPrimaryActions(settings: PlayerSettings, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(Triple(Icons.Outlined.Subtitles, "字幕", PlayerPanel.SUBTITLE), Triple(Icons.Outlined.ChatBubbleOutline, "弹幕", PlayerPanel.DANMAKU),
            Triple(Icons.Outlined.Audiotrack, "音轨", PlayerPanel.AUDIO), Triple(Icons.Outlined.MoreVert, "更多", PlayerPanel.MORE)).forEach { (icon, label, page) ->
            PlayerChromeButton(icon, label, settings.controls.buttonBackground) { onInteraction(); onPanel(page) }
        }
    }
}

@Composable
internal fun PlayerChromeButton(icon: ImageVector, label: String, background: Boolean = true, enabled: Boolean = true,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(48.dp)
        .background(if (background) Color.Black.copy(alpha = 0.25f) else Color.Transparent, RoundedCornerShape(16.dp))) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp), tint = Color.White.copy(alpha = if (enabled) 1f else 0.32f))
    }
}

@Composable
internal fun BoxScope.PlayerBottomControls(state: PlayerSessionState, settings: PlayerSettings, session: PlayerSession,
    isPortrait: Boolean, onRotate: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteraction: () -> Unit,
    onPopupVisibilityChanged: (Boolean) -> Unit, onSeekInteractionChanged: (Boolean) -> Unit) {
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
        chapterAtPosition(chapters, position), Modifier.align(Alignment.BottomCenter).padding(bottom = 174.dp))
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${formatPlayerTime(position)} / ${formatPlayerTime(duration)}", color = Color.White, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(12.dp))
            Text(chapterAtPosition(chapters, position)?.title.orEmpty(), Modifier.weight(1f), color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton({ onInteraction(); onPanel(PlayerPanel.QUEUE) }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null, Modifier.size(20.dp)); Spacer(Modifier.width(4.dp)); Text("选集 ${state.queueIndex + 1}/${state.queueSize}")
            }
        }
        LegacySeekBar(position, duration, chapters, { draft = it }, { target -> session.seekTo(target); draft = null; session.clearSeekPreview() },
            { draft = null; session.clearSeekPreview() }, { onSeekInteractionChanged(true); onInteraction() },
            { onSeekInteractionChanged(false); onInteraction() }, Modifier.fillMaxWidth().height(32.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            if (!isPortrait) Anime4KTextControl(state.anime4KMode, session, onInteraction, onPopupVisibilityChanged)
            Row(modifier = if (isPortrait) Modifier.weight(1f) else Modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (isPortrait) 0.dp else 8.dp)) {
                PlayerChromeButton(Icons.Outlined.SkipPrevious, "上一集", settings.controls.buttonBackground, enabled = state.hasPreviousQueueItem) { onInteraction(); session.playPrevious() }
                if (!isPortrait) PlayerChromeButton(Icons.Outlined.FastRewind, "后退 ${settings.seekStepSeconds} 秒", settings.controls.buttonBackground) { onInteraction(); session.seekBackward() }
                FilledIconButton(onClick = { onInteraction(); session.togglePause() }, modifier = Modifier.size(56.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) {
                    Icon(if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, if (state.paused) "播放" else "暂停", Modifier.size(30.dp))
                }
                if (!isPortrait) PlayerChromeButton(Icons.Outlined.FastForward, "前进 ${settings.seekStepSeconds} 秒", settings.controls.buttonBackground) { onInteraction(); session.seekForward() }
                PlayerChromeButton(Icons.Outlined.SkipNext, "下一集", settings.controls.buttonBackground, enabled = state.hasNextQueueItem) { onInteraction(); session.playNext() }
            }
            PlayerSpeedMenu(state.speed, session, onInteraction, onPopupVisibilityChanged, size = 48.dp, padding = 10.dp)
            PlayerChromeButton(Icons.Outlined.ScreenRotation, "旋转", settings.controls.buttonBackground, enabled = !settings.followGravityRotation) { onInteraction(); onRotate() }
        }
    }
}

@Composable
internal fun PlayerSideActions(settings: PlayerSettings, downloadEnabled: Boolean, onScreenshot: () -> Unit,
    onLock: () -> Unit, onDownload: () -> Unit, onInteraction: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayerChromeButton(Icons.Outlined.Screenshot, "截图", settings.controls.buttonBackground) { onInteraction(); onScreenshot() }
        PlayerChromeButton(Icons.Outlined.LockOpen, "锁定控制", settings.controls.buttonBackground) { onInteraction(); onLock() }
        if (downloadEnabled) PlayerChromeButton(Icons.Outlined.Download, "下载视频", settings.controls.buttonBackground) { onInteraction(); onDownload() }
    }
}
