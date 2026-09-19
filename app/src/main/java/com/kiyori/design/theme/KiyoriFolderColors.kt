package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** 文件夹使用固定金黄色；浅色主题加深线条，避免明黄色在白底上失去对比。 */
internal fun resolveKiyoriFolderColors(isDark: Boolean): KiyoriSemanticColors =
    if (isDark) KiyoriSemanticColors(Color(0xFFF6C85F), Color(0xFF3C3015))
    else KiyoriSemanticColors(Color(0xFFAD800F), Color(0xFFFFF4CE))

@Composable
internal fun kiyoriFolderColors(): KiyoriSemanticColors =
    resolveKiyoriFolderColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
