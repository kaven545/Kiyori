package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * 全应用主题统一由「设置 - 界面定制」全局接管：
 * 浏览器不再覆盖独立灰白配色或独立圆角，直接继承宿主当前全局 ColorScheme、字体与形状体系。
 */
@Composable
fun KiyoriBrowserTheme(content: @Composable () -> Unit) {
    val resolved = LocalKiyoriResolvedAppearance.current
    MaterialTheme(
        colorScheme = resolved?.colorScheme ?: MaterialTheme.colorScheme,
        typography = MaterialTheme.typography,
        shapes = resolved?.shapes ?: MaterialTheme.shapes,
        content = content,
    )
}
