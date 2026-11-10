package com.kiyori.design.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

/** 工具表单只声明字段模式；字体、形状、颜色和动效始终继承产品根主题。 */
internal val LocalCompactToolboxForms = staticCompositionLocalOf { false }

@Composable
internal fun KiyoriToolboxTheme(enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    CompositionLocalProvider(LocalCompactToolboxForms provides true, content = content)
}
