package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.browser.WebSessionMinimizedCloseAction
import com.kiyori.feature.browser.WebSessionMinimizedIndicator
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.browser.browser.BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_SIZE_DP
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorCloseEvent
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorClosePolicy
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorCloseState
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 与浏览器共用球体及手势；各自保存位置和会话，互不关闭或替换。 */
@Composable
internal fun KiyoriMusicMinimizedIndicator(
    onRestore: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var xFraction by rememberSaveable { mutableFloatStateOf(0.92f) }
    var yFraction by rememberSaveable { mutableFloatStateOf(0.76f) }
    var closeState by remember { mutableStateOf(BrowserMinimizedIndicatorCloseState()) }
    val scope = rememberCoroutineScope()
    var hideJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun closeEvent(event: BrowserMinimizedIndicatorCloseEvent) {
        val transition = BrowserMinimizedIndicatorClosePolicy.reduce(closeState, event)
        closeState = transition.state
        if (transition.cancelPendingHide) hideJob?.cancel()
        transition.scheduleHideAfterMillis?.let { timeout -> hideJob = scope.launch {
            delay(timeout); closeState = BrowserMinimizedIndicatorClosePolicy.reduce(closeState, BrowserMinimizedIndicatorCloseEvent.HIDE_TIMEOUT).state
        } }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val session = remember(context) { com.kiyori.runtime.player.PlayerSession.getInstance(context) }
    val state by session.state.collectAsState()
    val music by session.music.collectAsState()
    val isPlaying = com.kiyori.runtime.player.projectMusicSystem(state, music).status == com.kiyori.runtime.player.MusicSystemStatus.PLAYING
    val currentTitle = music.queue.getOrNull(music.index)?.title.orEmpty()
    KiyoriBrowserTheme {
        BoxWithConstraints(modifier.statusBarsPadding().navigationBarsPadding()) {
            val density = LocalDensity.current
            // 预留右上角关闭按钮的边界，靠边停靠时叉号仍可完整点击。
            val topInset = with(density) { 18.dp.toPx() }
            val maxX = with(density) { (maxWidth - 46.dp).toPx().coerceAtLeast(0f) }
            val maxY = with(density) { (maxHeight - 58.dp).toPx().coerceAtLeast(0f) }
            Box(Modifier.offset { IntOffset((xFraction * maxX).roundToInt(), (topInset + yFraction * maxY).roundToInt()) }.size(40.dp)) {
                WebSessionMinimizedIndicator(
                    contentDescription = if (currentTitle.isNotBlank()) "恢复音乐播放器：$currentTitle" else "恢复音乐播放器",
                    activeDownloadCount = 0,
                    hasFailedDownloads = false, downloadPrompt = null,
                    onOpenBrowser = { closeEvent(BrowserMinimizedIndicatorCloseEvent.RESET); onRestore() },
                    onDragBy = { dx, dy ->
                        if (maxX > 0) xFraction = (xFraction + dx / maxX).coerceIn(0f, 1f)
                        if (maxY > 0) yFraction = (yFraction + dy / maxY).coerceAtLeast(0f).coerceAtMost(1f)
                    },
                    onLongPress = { closeEvent(BrowserMinimizedIndicatorCloseEvent.LONG_PRESS_RECOGNIZED) },
                    onLongPressGestureFinished = { closeEvent(BrowserMinimizedIndicatorCloseEvent.GESTURE_FINISHED) },
                    onConfirmBrowserDownload = {}, onCancelBrowserDownload = {}, idleIcon = Icons.Outlined.Audiotrack,
                    accentColor = if (isPlaying) KiyoriSemanticTone.GREEN.resolveColors().icon else KiyoriSemanticTone.BLUE.resolveColors().icon,
                )
                if (closeState.isCloseActionVisible && !closeState.isLongPressGestureActive) Box(Modifier.offset(x = 18.dp, y = (-18).dp).size(BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_SIZE_DP.dp)) {
                    WebSessionMinimizedCloseAction("关闭音乐播放器", onClose)
                }
            }
        }
    }
}
