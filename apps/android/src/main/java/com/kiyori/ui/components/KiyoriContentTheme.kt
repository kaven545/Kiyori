package com.kiyori.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor

/** 内容工具继承产品根主题，不能借用浏览器色板重置页面底色或用户强调色。 */
@Composable
internal fun KiyoriContentTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground,
        content = content)
}
