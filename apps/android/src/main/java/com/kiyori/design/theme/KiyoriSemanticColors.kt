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
        when (tone) {
            KiyoriSemanticTone.BLUE ->
                KiyoriSemanticColors(Color(0xFF90CAF9), Color(0xFF163044))
            KiyoriSemanticTone.GREEN ->
                KiyoriSemanticColors(Color(0xFF67D7A5), Color(0xFF17382D))
            KiyoriSemanticTone.PURPLE ->
                KiyoriSemanticColors(Color(0xFF8CB5FF), Color(0xFF26364F))
            KiyoriSemanticTone.ORANGE ->
                KiyoriSemanticColors(Color(0xFFFFB76A), Color(0xFF432B16))
            KiyoriSemanticTone.RED ->
                KiyoriSemanticColors(Color(0xFFFF8A8A), Color(0xFF472323))
            KiyoriSemanticTone.CYAN ->
                KiyoriSemanticColors(Color(0xFF65D3E8), Color(0xFF173942))
            KiyoriSemanticTone.PINK ->
                KiyoriSemanticColors(Color(0xFFF49AC0), Color(0xFF452336))
        }
    } else {
        when (tone) {
            KiyoriSemanticTone.BLUE ->
                KiyoriSemanticColors(Color(0xFF256DB0), Color(0xFFE8F3FE))
            KiyoriSemanticTone.GREEN ->
                KiyoriSemanticColors(Color(0xFF16734F), Color(0xFFE6F5EE))
            KiyoriSemanticTone.PURPLE ->
                KiyoriSemanticColors(Color(0xFF2B5FAF), Color(0xFFEAF1FF))
            KiyoriSemanticTone.ORANGE ->
                KiyoriSemanticColors(Color(0xFFA85A12), Color(0xFFFFF0DF))
            KiyoriSemanticTone.RED ->
                KiyoriSemanticColors(Color(0xFFBA3A42), Color(0xFFFDEAEA))
            KiyoriSemanticTone.CYAN ->
                KiyoriSemanticColors(Color(0xFF17768B), Color(0xFFE4F5F8))
            KiyoriSemanticTone.PINK ->
                KiyoriSemanticColors(Color(0xFFAE3B6D), Color(0xFFFCEAF2))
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
