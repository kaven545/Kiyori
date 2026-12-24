package com.kiyori.design.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

private val Material3Typography = Typography()

val KiyoriTypography =
    Typography(
        displayLarge = Material3Typography.displayLarge.copy(letterSpacing = 0.sp),
        displayMedium = Material3Typography.displayMedium.copy(letterSpacing = 0.sp),
        displaySmall = Material3Typography.displaySmall.copy(letterSpacing = 0.sp),
        headlineLarge = Material3Typography.headlineLarge.copy(letterSpacing = 0.sp),
        headlineMedium = Material3Typography.headlineMedium.copy(letterSpacing = 0.sp),
        headlineSmall = Material3Typography.headlineSmall.copy(letterSpacing = 0.sp),
        titleLarge = Material3Typography.titleLarge.copy(letterSpacing = 0.sp),
        titleMedium = Material3Typography.titleMedium.copy(letterSpacing = 0.sp),
        titleSmall = Material3Typography.titleSmall.copy(letterSpacing = 0.sp),
        bodyLarge = Material3Typography.bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = Material3Typography.bodyMedium.copy(letterSpacing = 0.sp),
        bodySmall = Material3Typography.bodySmall.copy(letterSpacing = 0.sp),
        labelLarge = Material3Typography.labelLarge.copy(letterSpacing = 0.sp),
        labelMedium = Material3Typography.labelMedium.copy(letterSpacing = 0.sp),
        labelSmall = Material3Typography.labelSmall.copy(letterSpacing = 0.sp),
    )

/** 将指定 FontFamily 一致地应用到完整 Material Typography。 */
fun applyFontFamilyToTypography(
    baseTypography: Typography,
    fontFamily: FontFamily?,
): Typography = applyFontFamilyAndScaleToTypography(baseTypography, fontFamily, 1.0f)

/** 将指定 FontFamily 与独立字号缩放一致地应用到完整 Material Typography。 */
fun applyFontFamilyAndScaleToTypography(
    baseTypography: Typography,
    fontFamily: FontFamily?,
    fontScale: Float,
): Typography {
    val safeScale = fontScale.coerceIn(0.75f, 1.6f)
    if (fontFamily == null && kotlin.math.abs(safeScale - 1.0f) < 0.001f) {
        return baseTypography
    }

    fun TextStyle.transform(): TextStyle =
        copy(
            fontFamily = fontFamily ?: this.fontFamily,
            fontSize = if (this.fontSize.isSpecified) this.fontSize * safeScale else this.fontSize,
            lineHeight = if (this.lineHeight.isSpecified) this.lineHeight * safeScale else this.lineHeight,
        )

    return Typography(
        displayLarge = baseTypography.displayLarge.transform(),
        displayMedium = baseTypography.displayMedium.transform(),
        displaySmall = baseTypography.displaySmall.transform(),
        headlineLarge = baseTypography.headlineLarge.transform(),
        headlineMedium = baseTypography.headlineMedium.transform(),
        headlineSmall = baseTypography.headlineSmall.transform(),
        titleLarge = baseTypography.titleLarge.transform(),
        titleMedium = baseTypography.titleMedium.transform(),
        titleSmall = baseTypography.titleSmall.transform(),
        bodyLarge = baseTypography.bodyLarge.transform(),
        bodyMedium = baseTypography.bodyMedium.transform(),
        bodySmall = baseTypography.bodySmall.transform(),
        labelLarge = baseTypography.labelLarge.transform(),
        labelMedium = baseTypography.labelMedium.transform(),
        labelSmall = baseTypography.labelSmall.transform(),
    )
}

/**
 * 面向中文与数据密集界面的语义文本修饰：
 * - [eyebrow]：外置分组小标题，依赖字号与 SemiBold 字重建立层级，不覆盖用户字体与缩放；
 * - [tabular]：开启等宽数字（tnum），用于 Token、百分比、文件大小与计时器，防止数字跳动；
 * - [mono]：代码、命令、路径与端点显示，关闭连字以保证符号精确可读。
 */
object KiyoriTextStyles {
    fun eyebrow(base: TextStyle): TextStyle =
        base.copy(fontWeight = FontWeight.SemiBold)

    fun tabular(style: TextStyle): TextStyle =
        style.copy(fontFeatureSettings = "tnum")

    fun mono(base: TextStyle): TextStyle =
        base.copy(
            fontFamily = FontFamily.Monospace,
            fontFeatureSettings = "calt 0, liga 0",
        )
}
