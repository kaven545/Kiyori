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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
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
    hitHeight: Dp = 48.dp,
    scale: Float = 1f,
    docked: Boolean = false,
) {
    var draft by remember { mutableStateOf<Double?>(null) }
    var gestureDuration by remember { mutableDoubleStateOf(0.0) }
    val active by rememberUpdatedState(onActive)
    val seek by rememberUpdatedState(onSeek)
    DisposableEffect(Unit) { onDispose { if (draft != null) active(false) } }
    val duration = state.durationSeconds
    val validDuration = duration.isFinite() && duration > 0.0
    LaunchedEffect(interactive, validDuration) {
        if ((!interactive || !validDuration) && draft != null) { draft = null; active(false) }
    }
    if (!duration.isFinite() || duration <= 0.0) return
    val displayDuration = if (draft != null) gestureDuration else duration
    val position = (draft ?: state.positionSeconds).takeIf { it.isFinite() }?.coerceIn(0.0, displayDuration) ?: 0.0
    val fraction = (position / displayDuration).toFloat().coerceIn(0f, 1f)
    val accent = Color(0xFF68A9FF)
    if (!interactive) {
        Canvas(modifier.height(if (docked) (2 * scale).dp else hitHeight)) {
            val y = if (docked) size.height / 2 else size.height - (PlayerControlGeometry.seekRow / 2 * scale).dp.toPx()
            drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), strokeWidth = (2 * scale).dp.toPx())
            drawLine(accent, Offset(0f, y), Offset(size.width * fraction, y), strokeWidth = (2 * scale).dp.toPx())
        }
        return
    }
    // 轨道使用完整宽度，圆点单独夹紧；两端都能精确定位到 0%/100%。
    Box(modifier.height(hitHeight).semantics(mergeDescendants = true) {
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
            Modifier.align(Alignment.TopStart).height((PlayerControlGeometry.timeRow * scale).dp)
                .wrapContentHeight(Alignment.CenterVertically).padding(start = (12 * scale).dp),
            color = Color.White.copy(alpha = 0.90f), fontSize = (11 * scale).sp, lineHeight = (14 * scale).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Canvas(Modifier.fillMaxSize()) {
            val width = size.width
            val y = size.height - (PlayerControlGeometry.seekRow / 2 * scale).dp.toPx()
            fun segment(start: Float, end: Float, color: Color) {
                if (end > start) drawLine(color, Offset(width * start, y), Offset(width * end, y),
                    strokeWidth = (3 * scale).dp.toPx(), cap = StrokeCap.Round)
            }
            segment(0f, 1f, Color(0xFF3D4555))
            playerBufferedFractionRange(state)?.let {
                val scale = (duration / displayDuration).toFloat()
                segment((it.start * scale).coerceIn(0f, 1f), (it.endInclusive * scale).coerceIn(0f, 1f), Color(0xFF91A4BF))
            }
            segment(0f, fraction, accent)
            val radius = ((if (draft != null) 6f else 5f) * scale).dp.toPx().coerceAtMost(width / 2)
            drawCircle(accent, radius = radius, center = Offset((width * fraction).coerceIn(radius, width - radius), y))
        }
        AndroidView(factory = { PlayerFloatingSeekView(it) }, modifier = Modifier.fillMaxSize(),
            onRelease = { it.cancelGesture() }, update = { view ->
                view.trackInsetPx = 0f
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
