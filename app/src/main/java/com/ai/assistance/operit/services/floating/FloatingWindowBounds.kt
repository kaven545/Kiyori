package com.ai.assistance.operit.services.floating

/** 持久化尺寸必须有效；小屏或多窗口时下界不能超过屏幕允许的上界。 */
internal object FloatingWindowBounds {
    fun dimension(value: Float, screenSize: Float, preferredMinimum: Float): Float {
        require(value.isFinite() && value > 0f) { "Invalid floating window dimension: $value" }
        require(screenSize.isFinite() && screenSize > 0f) { "Invalid display dimension: $screenSize" }
        val maximum = screenSize * 0.8f
        return value.coerceIn(minOf(preferredMinimum, maximum), maximum)
    }

    fun scale(value: Float): Float {
        require(value.isFinite()) { "Invalid floating window scale: $value" }
        return value.coerceIn(0.3f, 1f)
    }
}
