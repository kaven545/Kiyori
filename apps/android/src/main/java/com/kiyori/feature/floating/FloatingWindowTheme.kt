package com.kiyori.feature.floating

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import com.kiyori.design.theme.KiyoriLightColorScheme
import com.kiyori.design.theme.KiyoriMaterialShapes
import com.kiyori.design.theme.KiyoriTypography

/**
 * 为悬浮窗提供的独立主题
 * 使用静态颜色，避免对Activity上下文的依赖
 */
@Composable
fun FloatingWindowTheme(
    colorScheme: ColorScheme? = null,
    typography: Typography? = null,
    content: @Composable () -> Unit
) {
    val finalColorScheme = colorScheme ?: KiyoriLightColorScheme
    // 服务传入的是应用的用户字体快照；独立入口也使用同一套默认角色，不能缩小正文。
    val finalTypography = typography ?: KiyoriTypography
    
    MaterialTheme(
        colorScheme = finalColorScheme,
        typography = finalTypography,
        shapes = KiyoriMaterialShapes,
        content = content
    )
}
