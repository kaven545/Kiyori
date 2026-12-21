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
        CompositionLocalProvider(
            LocalAiMarkdownTextLayoutSettings provides settings.forChat(),
            content = content,
        )
    }
}

// Keep editor previews and both chat renderers on the same Canvas baseline.
internal fun AiMarkdownTextLayoutSettings.forChat() = copy(
    lineHeightMultiplier = lineHeightMultiplier * 1.12f,
    paragraphSpacingDp = paragraphSpacingDp + 4f,
)
