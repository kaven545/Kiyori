package com.kiyori.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors

/** 内容浏览共用中性表面与蓝色操作强调，不引入文件或浏览器页面状态。 */
@Composable
internal fun KiyoriContentTheme(content: @Composable () -> Unit) {
    KiyoriBrowserTheme {
        val accent = KiyoriSemanticTone.BLUE.resolveColors()
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
            primary = accent.icon,
            onPrimary = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF102A43) else Color.White,
            primaryContainer = accent.container, onPrimaryContainer = accent.icon,
            secondary = accent.icon, secondaryContainer = accent.container, onSecondaryContainer = accent.icon,
        ), content = content)
    }
}
