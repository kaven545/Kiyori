package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * 继承当前全局界面定制解析出的唯一 ColorScheme 与 Shapes，绝不回退或覆写回默认固定色板。
 */
@Composable
fun KiyoriAccentTheme(content: @Composable () -> Unit) {
    val resolved = LocalKiyoriResolvedAppearance.current
    MaterialTheme(
        colorScheme = resolved?.colorScheme ?: resolveKiyoriColorScheme(resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)),
        typography = MaterialTheme.typography,
        shapes = resolved?.shapes ?: MaterialTheme.shapes,
        content = content,
    )
}
