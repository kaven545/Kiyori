package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** 按下即建立事务；松手由 Slider 提交，竖向接管、取消或离场统一回滚。 */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
internal fun DocumentReaderSlider(value: Float, onPreview: (Float) -> Unit, onCommit: () -> Unit,
    onCancel: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, compact: Boolean = false, onStart: () -> Unit = {}) {
    var active by remember { mutableStateOf(false) }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val start by rememberUpdatedState(onStart)
    val cancel by rememberUpdatedState(onCancel)
    val latestEnabled by rememberUpdatedState(enabled)
    val preview by rememberUpdatedState(onPreview)
    val commit by rememberUpdatedState(onCommit)
    val range by rememberUpdatedState(valueRange)
    val rtl by rememberUpdatedState(LocalLayoutDirection.current == LayoutDirection.Rtl)
    // 外部阅读事务仍是值的唯一所有者；范围/步数变化重建控件状态，普通进度更新直接同步。
    val sliderState = remember(valueRange, steps) { SliderState(value = value, steps = steps, trackRange = valueRange) }
    sliderState.value = value
    fun begin() { if (!active) { active = true; start() } }
    fun finish() { if (active) { active = false; commit() } }
    DisposableEffect(Unit) { onDispose { if (active) { active = false; cancel() } } }
    Slider(sliderState, { begin(); onPreview(it) }, modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!latestEnabled) return@awaitEachGesture
            // 完整触摸由滑条拥有，纵向/斜向移动不交给底层阅读页或抽屉拖拽。
            // 在 Initial 阶段消费，Material Slider 只保留绘制、键盘及无障碍值设置。
            down.consume()
            begin()
            fun move(x: Float) {
                val inset = 10.dp.toPx().coerceAtMost(size.width / 2f)
                val fraction = ((x - inset) / (size.width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                preview(range.start + (range.endInclusive - range.start) * if (rtl) 1f - fraction else fraction)
            }
            try {
                move(down.position.x)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    event.changes.forEach { it.consume() }
                    if (!pointer.pressed) { finish(); break }
                    move(pointer.position.x)
                }
            } finally {
                if (active) { active = false; cancel() }
            }
        }
    }, enabled = enabled, interactionSource = interaction,
        thumb = {
            if (compact) Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            else SliderDefaults.Thumb(interactionSource = interaction, enabled = enabled)
        },
        track = { state -> SliderDefaults.Track(state, modifier = if (compact) Modifier.height(3.dp) else Modifier,
            thumbTrackGapSize = if (compact) 0.dp else 6.dp, drawStopIndicator = null) },
        onValueChangeFinished = { finish() })
}
