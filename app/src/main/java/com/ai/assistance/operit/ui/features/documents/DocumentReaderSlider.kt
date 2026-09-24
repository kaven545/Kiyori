package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** 按下即建立事务；松手由 Slider 提交，竖向接管、取消或离场统一回滚。 */
@Composable
internal fun DocumentReaderSlider(value: Float, onPreview: (Float) -> Unit, onCommit: () -> Unit,
    onCancel: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, onStart: () -> Unit = {}) {
    var active by remember { mutableStateOf(false) }
    val start by rememberUpdatedState(onStart)
    val cancel by rememberUpdatedState(onCancel)
    val latestEnabled by rememberUpdatedState(enabled)
    val preview by rememberUpdatedState(onPreview)
    val commit by rememberUpdatedState(onCommit)
    val range by rememberUpdatedState(valueRange)
    val rtl by rememberUpdatedState(LocalLayoutDirection.current == LayoutDirection.Rtl)
    fun begin() { if (!active) { active = true; start() } }
    fun finish() { if (active) { active = false; commit() } }
    DisposableEffect(Unit) { onDispose { if (active) { active = false; cancel() } } }
    Slider(value, { begin(); onPreview(it) }, modifier.pointerInput(Unit) {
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
    }, enabled = enabled, valueRange = valueRange, steps = steps,
        onValueChangeFinished = { finish() })
}
