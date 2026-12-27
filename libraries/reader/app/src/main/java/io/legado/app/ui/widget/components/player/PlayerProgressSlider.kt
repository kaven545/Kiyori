package io.legado.app.ui.widget.components.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme

/**
 * 播放器通用的进度条：拖动时放大轨道、松手提交进度。
 */
@Composable
fun PlayerProgressSlider(
    value: Float,
    /** 返回是否提交，调用方换算后若仍是同一毫秒则不应报告调节成功。 */
    onValueChange: (Float) -> Boolean,
    valueRange: ClosedFloatingPointRange<Float>,
    label: String,
    valueText: @Composable (Float) -> String,
    canSeek: Boolean,
    modifier: Modifier = Modifier,
    integerValues: Boolean = false,
    /** 压在深色画面（视频播放器浮层）上时传浅色，默认跟随主题。 */
    activeColor: Color = LegadoTheme.colorScheme.onSurface,
    inactiveColor: Color = LegadoTheme.colorScheme.onSurface.copy(alpha = 0.38f),
) {
    val length = valueRange.endInclusive - valueRange.start
    val valid = length.isFinite() && length > 0f && value.isFinite()
    val enabled = canSeek && valid
    val current = if (valid) value.coerceIn(valueRange) else 0f
    // 只有拖动时保留预览。播放心跳继续更新 current，取消时直接恢复最新外部值。
    var preview by remember(valueRange, enabled, integerValues) { mutableStateOf<Float?>(null) }
    var attached by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { attached = false } }
    val displayed = preview ?: current
    val description = valueText(displayed)
    val fraction = if (valid) ((displayed - valueRange.start) / length).coerceIn(0f, 1f) else 0f
    // 音频和朗读的实际目标是整数。先按调用方相同的截断规则去重，视频则保留比例。
    fun targetOf(request: Float): Float {
        val bounded = request.coerceIn(valueRange)
        return if (integerValues) bounded.toInt().toFloat() else bounded
    }
    val submit by rememberUpdatedState<(Float) -> Boolean> { request ->
        if (!attached || !enabled || preview != null || !request.isFinite()) {
            false
        } else {
            val target = targetOf(request)
            target != current && onValueChange(target)
        }
    }
    val trackScale by animateFloatAsState(
        targetValue = if (preview != null) 1.35f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "player_progress_track_scale",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                contentDescription = label
                stateDescription = description
                progressBarRangeInfo = if (valid) {
                    // 短章按字符递增，否则系统默认的 5% 增量可能截断成原位置。
                    val steps = if (integerValues && length < 20f) (length.toInt() - 1).coerceAtLeast(0) else 0
                    ProgressBarRangeInfo(displayed, valueRange, steps)
                } else {
                    ProgressBarRangeInfo.Indeterminate
                }
                if (enabled) setProgress { submit(it) } else disabled()
            }
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = (length / 20f).coerceAtLeast(if (integerValues) 1f else 0f)
                when (event.key) {
                    Key.DirectionLeft -> submit(current - step)
                    Key.DirectionRight -> submit(current + step)
                    Key.MoveHome -> submit(valueRange.start)
                    Key.MoveEnd -> submit(valueRange.endInclusive)
                    else -> false
                }
            }
            .focusable(enabled)
            .pointerInput(valueRange, enabled, integerValues) {
                if (!enabled) return@pointerInput
                fun updatePreview(x: Float) {
                    preview = if (x.isFinite() && size.width > 0) {
                        targetOf(valueRange.start + (x / size.width).coerceIn(0f, 1f) * length)
                    } else null
                }
                try {
                    detectHorizontalDragGestures(
                        onDragStart = { updatePreview(it.x) },
                        onDragEnd = {
                            val target = preview
                            preview = null
                            if (target != null) submit(target)
                        },
                        onDragCancel = { preview = null },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            updatePreview(change.position.x)
                        },
                    )
                } finally {
                    preview = null
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        PlayerProgressTrack(fraction, trackScale, activeColor, inactiveColor)
    }
}

@Composable
private fun PlayerProgressTrack(
    fraction: Float,
    trackScale: Float,
    activeColor: Color,
    inactiveColor: Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp)
            .graphicsLayer { scaleY = trackScale },
    ) {
        val centerY = size.height / 2f
        val progressX = size.width * fraction
        val trackHeight = 2.dp.toPx()
        val trackRadius = trackHeight / 2f
        val trackClip = Path().apply {
            addRoundRect(
                RoundRect(
                    left = 0f,
                    top = centerY - trackRadius,
                    right = size.width,
                    bottom = centerY + trackRadius,
                    cornerRadius = CornerRadius(trackRadius),
                )
            )
        }
        val tickSpacing = 4.dp.toPx()
        val tickHeight = 2.dp.toPx()
        clipPath(trackClip) {
            var tickX = 0f
            while (tickX <= size.width) {
                drawLine(
                    color = inactiveColor,
                    start = Offset(tickX, centerY - tickHeight / 2f),
                    end = Offset(tickX, centerY + tickHeight / 2f),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                tickX += tickSpacing
            }
            if (progressX > 0f) {
                drawLine(
                    color = activeColor,
                    start = Offset(0f, centerY),
                    end = Offset(progressX, centerY),
                    strokeWidth = trackHeight,
                    cap = StrokeCap.Butt,
                )
            }
        }
    }
}
