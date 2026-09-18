package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.luminance

/**
 * 功能弹层恢复应用彩色 Material 色板，避免继承浏览器 chrome 的中性 primary。
 * 明暗及字体继续跟随当前宿主，不新增主题偏好或异步读取，防止首帧颜色跳变。
 * 应用与浏览器色板共用中性表面，只恢复按钮、开关、焦点等交互角色。
 */
@Composable
fun KiyoriAccentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = resolveKiyoriColorScheme(MaterialTheme.colorScheme.background.luminance() < 0.5f),
        typography = MaterialTheme.typography,
        shapes = KiyoriMaterialShapes,
        content = content,
    )
}
