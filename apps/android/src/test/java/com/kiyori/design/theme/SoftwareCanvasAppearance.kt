package com.kiyori.design.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Bitmap 的软件 Canvas 无法绘制 AGSL RuntimeShader。只在手绘帧的组合树内指定非实时玻璃。 */
@Composable
internal fun softwareCanvasAppearance(dark: Boolean) = LocalKiyoriResolvedAppearance provides remember(dark) {
    resolveKiyoriAppearance(
        KiyoriGlobalAppearanceConfig(darkTheme = dark, liquidGlass = KiyoriLiquidGlassConfig(enabled = false)),
        isDark = dark,
    )
}
