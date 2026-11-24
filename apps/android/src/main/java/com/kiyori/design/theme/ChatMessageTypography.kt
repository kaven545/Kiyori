package com.kiyori.design.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle

/** 默认对话正文使用 bodyLarge（默认 16sp），沿用用户字体与字号缩放。 */
@Composable
internal fun chatMessageTextStyle(): TextStyle =
    MaterialTheme.typography.bodyLarge.let { it.copy(lineHeight = it.fontSize * 1.6f) }

@Composable
internal fun ProvideChatMessageTextLayout(content: @Composable () -> Unit) {
    ProvideAiMarkdownTextLayoutSettings {
        val settings = LocalAiMarkdownTextLayoutSettings.current
        // Canvas 的原始行距为 1.3；阅读基线适度放松，用户行距/段距仍在此基础上生效。
        CompositionLocalProvider(
            LocalAiMarkdownTextLayoutSettings provides settings.copy(
                lineHeightMultiplier = settings.lineHeightMultiplier * 1.12f,
                paragraphSpacingDp = settings.paragraphSpacingDp + 4f,
            ),
            content = content,
        )
    }
}
