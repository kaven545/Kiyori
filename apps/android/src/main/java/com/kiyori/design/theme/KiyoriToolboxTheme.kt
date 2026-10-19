package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.sp

/** 工具表单沿用产品主题，只收紧排版；不影响阅读正文、播放器、终端或系统字体缩放。 */
internal val LocalCompactToolboxForms = staticCompositionLocalOf { false }

@Composable
internal fun KiyoriToolboxTheme(enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val base = MaterialTheme.typography
    MaterialTheme(
        typography = base.copy(
            headlineMedium = base.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp),
            headlineSmall = base.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
            titleLarge = base.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
            titleMedium = base.titleMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
            titleSmall = base.titleSmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
            bodyLarge = base.bodyLarge.copy(fontSize = 14.sp, lineHeight = 21.sp),
            bodyMedium = base.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp),
            bodySmall = base.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
            labelLarge = base.labelLarge.copy(fontSize = 13.sp, lineHeight = 19.sp),
        ),
        content = { CompositionLocalProvider(LocalCompactToolboxForms provides true, content = content) },
    )
}
