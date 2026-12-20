package com.kiyori.feature.chat.components.visual

import java.math.BigDecimal
import java.math.RoundingMode

/** One scale for touch, keyboard and accessibility. The upper endpoint is reachable
 * even when the final interval is shorter than a regular step. */
internal class VisualSliderScale(val min: Double, val max: Double, private val step: Double?) {
    val span = max - min
    init {
        require(span.isFinite() && span > 0.0)
        require(step == null || (step.isFinite() && step > 0.0))
    }

    fun fraction(value: Double): Float = ((value - min) / span).coerceIn(0.0, 1.0).toFloat()

    fun at(fraction: Float): Double {
        require(fraction.isFinite())
        if (fraction <= 0f) return min
        if (fraction >= 1f) return max
        val value = (min + fraction * span).coerceIn(min, max)
        if (step == null) return value
        val lower = grid(value, RoundingMode.FLOOR, 0)
        val upper = grid(value, RoundingMode.FLOOR, 1)
        return if (value - lower < upper - value) lower else upper
    }

    fun move(value: Double, direction: Int): Double {
        require(direction == 1 || direction == -1)
        if (step == null) return (value + direction * (span / 20)).coerceIn(min, max)
        return grid(value, if (direction > 0) RoundingMode.FLOOR else RoundingMode.CEILING, direction)
    }

    // Decimal increments must not stall at e.g. 0.3 when computing the previous step.
    private fun grid(value: Double, rounding: RoundingMode, delta: Int): Double {
        val origin = BigDecimal.valueOf(min)
        val unit = BigDecimal.valueOf(requireNotNull(step))
        val index = BigDecimal.valueOf(value).subtract(origin).divide(unit, 0, rounding)
        return origin.add(unit.multiply(index.add(BigDecimal.valueOf(delta.toLong()))))
            .toDouble().coerceIn(min, max)
    }
}
