package com.kiyori.feature.chat.components.visual

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

/** A child decides on Main before the card and list. Never turn a vertical scroll or cancellation into a tap. */
@Composable
internal fun Modifier.visualDrag(
    identity: Any,
    free: Boolean = false,
    onStart: (Offset) -> Unit = {},
    onFinish: (Boolean) -> Unit = {},
    onMove: (position: Offset, delta: Offset, bounds: IntSize) -> Unit,
): Modifier {
    val start by rememberUpdatedState(onStart)
    val finish by rememberUpdatedState(onFinish)
    val move by rememberUpdatedState(onMove)
    return pointerInput(identity, free) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            var dragging = false
            var committed = false
            try {
                while (true) {
                    val changes = awaitPointerEvent().changes
                    val pointer = changes.singleOrNull()?.takeIf { it.id == down.id && !it.isConsumed } ?: break
                    val delta = pointer.position - down.position
                    if (pointer.changedToUp()) {
                        if (!dragging && maxOf(abs(delta.x), abs(delta.y)) <= viewConfiguration.touchSlop) {
                            start(down.position)
                            move(pointer.position, Offset.Zero, size)
                        } else if (!dragging) break
                        pointer.consume()
                        committed = true
                        break
                    }
                    if (!pointer.pressed) break
                    if (!dragging && maxOf(abs(delta.x), abs(delta.y)) > viewConfiguration.touchSlop) {
                        if (!free && abs(delta.x) <= abs(delta.y)) break
                        dragging = true
                        start(down.position)
                    }
                    if (dragging) {
                        pointer.consume()
                        move(pointer.position, pointer.position - pointer.previousPosition, size)
                    } else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
                }
            } finally {
                finish(committed)
            }
        }
    }
}

/** The plot and hit testing must use the same projected X positions, including irregular time series. */
internal class VisualXAxis(count: Int, numeric: List<Double>?) {
    private val positions = FloatArray(count) { index ->
        when {
            count == 1 -> .5f
            numeric == null -> index.toFloat() / (count - 1)
            else -> plotFraction(numeric[index], numeric.first(), numeric.last())
        }
    }

    operator fun get(index: Int) = positions[index]

    fun nearest(fraction: Float): Int {
        val index = positions.binarySearch(fraction)
        if (index >= 0) return index
        val right = -index - 1
        return when {
            right == 0 -> 0
            right >= positions.size -> positions.lastIndex
            fraction - positions[right - 1] <= positions[right] - fraction -> right - 1
            else -> right
        }
    }
}

/** Equal observations sit on the centerline. Halve only overflowing ranges to keep finite inputs drawable. */
internal fun plotFraction(value: Double, low: Double, high: Double): Float {
    if (low == high) return .5f
    val range = high - low
    val ratio = if (range.isFinite()) (value - low) / range
        else (value / 2 - low / 2) / (high / 2 - low / 2)
    return ratio.toFloat().coerceIn(0f, 1f)
}
