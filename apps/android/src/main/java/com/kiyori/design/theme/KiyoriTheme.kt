package com.kiyori.design.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Kiyori 的纯 Material 根主题。
 *
 * 调用方必须先解析颜色、字体和背景效果；这里仅保持统一的 MaterialTheme 与根背景组合顺序。
 */
@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun KiyoriTheme(
    colorScheme: ColorScheme,
    modifier: Modifier = Modifier,
    typography: Typography = KiyoriTypography,
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = typography,
        shapes = KiyoriMaterialShapes,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(colorScheme.background)
                    .then(modifier),
        ) {
            // MaterialTheme 本身不提供正文颜色。独立页面/弹层没有 Scaffold 时，也必须
            // 继承当前背景的前景色，避免暗色模式下默认黑字落到暗背景。
            CompositionLocalProvider(LocalContentColor provides colorScheme.onBackground) {
                content()
            }
        }
    }
}
