package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** 使用用户参考图主体的黄色；浅深主题保持原色，只调整承托背景。 */
internal fun resolveKiyoriFolderColors(isDark: Boolean): KiyoriSemanticColors =
    KiyoriSemanticColors(Color(0xFFFFDA72), if (isDark) Color(0xFF3C3015) else Color(0xFFFFF4CE))

@Composable
internal fun kiyoriFolderColors(): KiyoriSemanticColors =
    resolveKiyoriFolderColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
