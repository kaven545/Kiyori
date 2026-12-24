package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * 全应用主题统一由「设置 - 界面定制」全局接管：
 * 浏览器不再覆盖独立灰白配色方案，直接继承宿主当前全局 ColorScheme 与字体体系，保持全软件视觉一致。
 */
@Composable
fun KiyoriBrowserTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        typography = MaterialTheme.typography,
        shapes = KiyoriMaterialShapes,
        content = content,
    )
}
