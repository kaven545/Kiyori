package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Composable
internal fun kiyoriSemanticAccentColor(tone: KiyoriSemanticTone): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return resolveKiyoriSemanticColors(tone = tone, isDark = isDark).icon
}

enum class KiyoriSemanticTone {
    BLUE,
    GREEN,
    PURPLE,
    ORANGE,
    RED,
    CYAN,
    PINK,
}

internal fun kiyoriSemanticToneForStableId(stableId: String): KiyoriSemanticTone =
    KiyoriSemanticTone.entries[
        Math.floorMod(stableId.hashCode(), KiyoriSemanticTone.entries.size)
    ]

@Immutable
data class KiyoriSemanticColors(
    val icon: Color,
    val container: Color,
    /** 图标可以明亮；同色相小字号文字仍需单独保证对比度。 */
    val content: Color = icon,
)

internal fun resolveKiyoriSemanticColors(
    tone: KiyoriSemanticTone,
    isDark: Boolean,
): KiyoriSemanticColors =
    if (isDark) {
        // 对齐 Mist & Slate 柔和低饱和身份色阶（8 组容器/前景均 ≥ 8:1 对比度）。
        when (tone) {
            KiyoriSemanticTone.BLUE ->
                KiyoriSemanticColors(Color(0xFFC5DEF8), Color(0xFF243A50))
            KiyoriSemanticTone.GREEN ->
                KiyoriSemanticColors(Color(0xFFCEE2C4), Color(0xFF2D3E24))
            KiyoriSemanticTone.PURPLE ->
                KiyoriSemanticColors(Color(0xFFDBD6F7), Color(0xFF38334F))
            KiyoriSemanticTone.ORANGE ->
                KiyoriSemanticColors(Color(0xFFEED7BB), Color(0xFF47341A))
            KiyoriSemanticTone.RED ->
                KiyoriSemanticColors(Color(0xFFF7D0CD), Color(0xFF4E2E2D))
            KiyoriSemanticTone.CYAN ->
                KiyoriSemanticColors(Color(0xFFBAE3ED), Color(0xFF153E47))
            KiyoriSemanticTone.PINK ->
                KiyoriSemanticColors(Color(0xFFEFD0E7), Color(0xFF472E42))
        }
    } else {
        when (tone) {
            KiyoriSemanticTone.BLUE ->
                KiyoriSemanticColors(Color(0xFF173F65), Color(0xFFDAECFF))
            KiyoriSemanticTone.GREEN ->
                KiyoriSemanticColors(Color(0xFF2A4618), Color(0xFFE0EFD8))
            KiyoriSemanticTone.PURPLE ->
                KiyoriSemanticColors(Color(0xFF3E3463), Color(0xFFE9E6FF))
            KiyoriSemanticTone.ORANGE ->
                KiyoriSemanticColors(Color(0xFF563500), Color(0xFFF8E6D1))
            KiyoriSemanticTone.RED ->
                KiyoriSemanticColors(Color(0xFF602A2A), Color(0xFFFFE2E0))
            KiyoriSemanticTone.CYAN ->
                KiyoriSemanticColors(Color(0xFF004552), Color(0xFFD1F0F8))
            KiyoriSemanticTone.PINK ->
                KiyoriSemanticColors(Color(0xFF562B4E), Color(0xFFF9E1F3))
        }
    }

internal val KiyoriBottomNavigationSelectedFillColor = Color(0xFFFFC153)

internal fun resolveKiyoriWeatherSunColor(isDark: Boolean): Color =
    if (isDark) {
        Color(0xFFFFD166)
    } else {
        // 灰色页面画布上保持3:1图形对比度，底栏选中黄继续独立。
        Color(0xFFB87300)
    }
