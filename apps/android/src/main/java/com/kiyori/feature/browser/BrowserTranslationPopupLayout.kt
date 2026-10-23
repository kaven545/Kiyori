package com.kiyori.feature.browser

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

internal fun browserTranslationBarOffset(window: IntSize, content: IntSize, bottom: Int, collapsed: Boolean): IntOffset =
    IntOffset(if (collapsed) (window.width - content.width).coerceAtLeast(0) else ((window.width - content.width) / 2).coerceAtLeast(0),
        (window.height - bottom - content.height).coerceAtLeast(0))

internal fun browserTranslationMenuOffset(window: IntSize, content: IntSize, bar: IntSize, bottom: Int, anchorCenter: Int, gap: Int): IntOffset {
    val origin = browserTranslationBarOffset(window, bar, bottom, false)
    return IntOffset((origin.x + anchorCenter - content.width / 2).coerceIn(0, (window.width - content.width).coerceAtLeast(0)),
        (origin.y - gap - content.height).coerceAtLeast(0))
}
