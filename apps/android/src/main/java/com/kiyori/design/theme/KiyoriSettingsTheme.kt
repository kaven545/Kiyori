package com.kiyori.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class KiyoriSettingsColors(
    val pageBackground: Color,
    val cardBackground: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val mutedIcon: Color,
    val divider: Color,
    val accent: Color,
    val accentContent: Color,
    val disabledTrack: Color,
    val scrim: Color,
)

val LocalKiyoriSettingsColors =
    staticCompositionLocalOf<KiyoriSettingsColors> {
        error("KiyoriSettingsTheme is not available")
    }

/** 设置是根设计系统的语义投影。嵌套进入子页不能重置颜色、用户字体或字号。 */
@Composable
fun KiyoriSettingsTheme(content: @Composable () -> Unit) {
    val colors = resolveKiyoriSettingsColors(MaterialTheme.colorScheme)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalKiyoriSettingsColors provides colors,
        content = content,
    )
}

internal fun resolveKiyoriSettingsColors(scheme: ColorScheme): KiyoriSettingsColors =
    KiyoriSettingsColors(
        pageBackground = resolveKiyoriSurfaceColors(scheme).groupedPage,
        cardBackground = scheme.surfaceContainerLow,
        primaryText = scheme.onSurface,
        secondaryText = scheme.onSurfaceVariant,
        mutedIcon = scheme.onSurfaceVariant,
        divider = scheme.outlineVariant,
        accent = scheme.primary,
        accentContent = scheme.onPrimary,
        disabledTrack = scheme.outline,
        scrim = scheme.scrim.copy(alpha = KiyoriSurfaceTokens.modalScrimAlpha),
    )

/** 首启与离线校验只持有明暗输入，同样委派给唯一根色板，不维护另一套设置颜色。 */
internal fun resolveKiyoriSettingsColors(isDark: Boolean): KiyoriSettingsColors =
    resolveKiyoriSettingsColors(resolveKiyoriColorScheme(isDark))
