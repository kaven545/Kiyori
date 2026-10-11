package com.kiyori.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kiyori.runtime.player.PlayerSessionState

/** 草稿只属于当前 UI 手势，播放和最终跳转仍由 PlayerSession 持有。 */
@Composable
internal fun PlayerFloatingProgress(
    state: PlayerSessionState,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    onActive: (Boolean) -> Unit,
    onSeek: (Double) -> Unit,
) {
    var draft by remember { mutableStateOf<Double?>(null) }
    var gestureDuration by remember { mutableDoubleStateOf(0.0) }
    val active by rememberUpdatedState(onActive)
    val seek by rememberUpdatedState(onSeek)
    DisposableEffect(Unit) { onDispose { if (draft != null) active(false) } }
    val duration = state.durationSeconds
    if (!duration.isFinite() || duration <= 0.0) return
    val displayDuration = if (draft != null) gestureDuration else duration
    val position = (draft ?: state.positionSeconds).takeIf { it.isFinite() }?.coerceIn(0.0, displayDuration) ?: 0.0
    val fraction = (position / displayDuration).toFloat().coerceIn(0f, 1f)
    val accent = Color(0xFF68A9FF)
    if (!interactive) {
        Canvas(modifier.height(2.dp).padding(horizontal = PLAYER_FLOATING_CORNER_DP.dp)) {
            drawLine(Color.White.copy(alpha = 0.22f), Offset.Zero, Offset(size.width, 0f), strokeWidth = size.height)
            drawLine(accent, Offset.Zero, Offset(size.width * fraction, 0f), strokeWidth = size.height)
        }
        return
    }
    val inset = with(LocalDensity.current) { 8.dp.toPx() }
    // 右端 56dp 留给缩放手柄；进度与手柄从测量到触摸均互不重叠。
    Box(modifier.height(48.dp).padding(start = 8.dp, end = 56.dp).semantics(mergeDescendants = true) {
        contentDescription = "播放进度"
        stateDescription = "${formatPlayerTime(position)} / ${formatPlayerTime(displayDuration)}"
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        setProgress { requested ->
            if (!requested.isFinite()) false else {
                active(true)
                seek(duration * requested.coerceIn(0f, 1f))
                active(false)
                true
            }
        }
    }) {
        Text(if (draft != null) formatPlayerTime(position) else "${formatPlayerTime(position)} / ${formatPlayerTime(duration)}",
            Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 2.dp),
            color = Color.White.copy(alpha = 0.90f), fontSize = 10.sp, lineHeight = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Canvas(Modifier.fillMaxSize()) {
            val width = (size.width - 2f * inset).coerceAtLeast(0f)
            val y = size.height * 0.65f
            fun segment(start: Float, end: Float, color: Color) {
                if (end > start) drawLine(color, Offset(inset + width * start, y), Offset(inset + width * end, y),
                    strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            segment(0f, 1f, Color(0xFF3D4555))
            playerBufferedFractionRange(state)?.let {
                val scale = (duration / displayDuration).toFloat()
                segment((it.start * scale).coerceIn(0f, 1f), (it.endInclusive * scale).coerceIn(0f, 1f), Color(0xFF91A4BF))
            }
            segment(0f, fraction, accent)
            drawCircle(accent, radius = (if (draft != null) 7.dp else 5.dp).toPx(), center = Offset(inset + width * fraction, y))
        }
        AndroidView(factory = { PlayerFloatingSeekView(it) }, modifier = Modifier.fillMaxSize(),
            onRelease = { it.cancelGesture() }, update = { view ->
                view.trackInsetPx = inset
                view.onPreview = { value ->
                    if (draft == null) { gestureDuration = duration; active(true) }
                    draft = gestureDuration * value
                }
                view.onFinish = { value ->
                    if (value != null) seek(gestureDuration * value)
                    draft = null
                    active(false)
                }
            })
    }
}
