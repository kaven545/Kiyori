package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** 设置与其他内容表面共享同一功能色，避免相同入口跨页面换色。 */
internal fun resolveKiyoriSettingsIconColors(
    tone: KiyoriSemanticTone,
    isDark: Boolean,
): KiyoriSemanticColors = resolveKiyoriSemanticColors(tone, isDark)

@Composable
internal fun KiyoriSemanticTone.resolveSettingsIconColors(): KiyoriSemanticColors {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return resolveKiyoriSettingsIconColors(this, isDark)
}

internal fun resolveKiyoriSettingsThemeShortcutIconColor(isDark: Boolean): Color =
    resolveKiyoriIconColors(KiyoriIconRole.APPEARANCE, isDark).icon
