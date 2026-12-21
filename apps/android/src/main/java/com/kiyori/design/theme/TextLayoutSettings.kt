package com.kiyori.design.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.kiyori.data.preferences.ChatLayoutProfile
import com.kiyori.data.preferences.UserPreferencesManager

/**
 * AI Markdown 文本布局设置。
 *
 * - lineHeightMultiplier：额外行距倍率，1f 为默认值
 * - letterSpacingSp：额外字距，单位 sp
 * - paragraphSpacingDp：段落之间额外增加的间距，单位 dp
 */
data class AiMarkdownTextLayoutSettings(
    val lineHeightMultiplier: Float = 1f,
    val letterSpacingSp: Float = 0f,
    val paragraphSpacingDp: Float = 12f
)

val LocalAiMarkdownTextLayoutSettings = compositionLocalOf {
    AiMarkdownTextLayoutSettings()
}

@Composable
fun ProvideAiMarkdownTextLayoutSettings(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val layout by preferencesManager.chatLayoutProfile.collectAsState(initial = ChatLayoutProfile())
    val settings = remember(layout) { layout.markdownSettings() }
    CompositionLocalProvider(LocalAiMarkdownTextLayoutSettings provides settings, content = content)
}

internal fun ChatLayoutProfile.markdownSettings() = AiMarkdownTextLayoutSettings(
    lineHeightMultiplier = lineHeight,
    letterSpacingSp = letterSpacing,
    paragraphSpacingDp = paragraphSpacing,
)
