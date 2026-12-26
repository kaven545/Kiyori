package com.kiyori.design.theme

import androidx.compose.ui.graphics.Color

/** 设置与其他内容表面共享同一功能色，避免相同入口跨页面换色。 */
internal fun resolveKiyoriSettingsIconColors(
    tone: KiyoriSemanticTone,
    isDark: Boolean,
): KiyoriSemanticColors = resolveKiyoriSemanticColors(tone, isDark)

internal fun resolveKiyoriSettingsThemeShortcutIconColor(isDark: Boolean): Color =
    resolveKiyoriIconColors(KiyoriIconRole.APPEARANCE, isDark).icon
