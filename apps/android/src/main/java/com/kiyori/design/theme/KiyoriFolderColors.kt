package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** 金色文件夹在浅色表面使用深金前景，暗色表面使用亮金，保证小图标轮廓可读。 */
internal fun resolveKiyoriFolderColors(isDark: Boolean): KiyoriSemanticColors =
    resolveKiyoriIconColors(KiyoriIconRole.FOLDER, isDark)

@Composable
internal fun kiyoriFolderColors(): KiyoriSemanticColors =
    resolveKiyoriFolderColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
