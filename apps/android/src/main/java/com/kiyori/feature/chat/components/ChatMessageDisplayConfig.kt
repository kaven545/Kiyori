package com.kiyori.feature.chat.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.applyFontFamilyAndScaleToTypography
import com.kiyori.design.theme.resolveConfiguredFontFamily
import com.kiyori.platform.util.ChatMarkupRegex

/**
 * Stable per-render identity for messages in [ChatArea], distinguishing rare same-millisecond
 * messages without relying solely on raw timestamps (fixes BUG-08).
 */
@Immutable
data class MessageRenderKey(
    val timestamp: Long,
    val occurrence: Int = 0,
)

/**
 * Single-point hoisted display configuration for chat message rows (fixes BUG-02).
 *
 * Collected ONCE at the [ChatArea] root and provided via [LocalChatMessageDisplayConfig] so
 * individual AI/User message composables do not mount 12+ DataStore Flow collectors each.
 */
@Immutable
data class ChatMessageDisplayConfig(
    val showThinkingProcess: Boolean = true,
    val showStatusTags: Boolean = true,
    val showModelProvider: Boolean = false,
    val showModelName: Boolean = false,
    val showRoleName: Boolean = true,
    val toolCollapseMode: ToolCollapseMode = ToolCollapseMode.ALL,
    val bubbleShowAvatar: Boolean = true,
    val bubbleWideLayoutEnabled: Boolean = false,
    val bubbleAiShowBubble: Boolean = true,
    val avatarShape: String = UserPreferencesManager.AVATAR_SHAPE_CIRCLE,
    val avatarCornerRadius: Float = 8f,
    val aiTypography: Typography,
    val visualAnswersEnabled: Boolean = true,
)

val LocalChatMessageDisplayConfig = compositionLocalOf<ChatMessageDisplayConfig?> { null }

@Composable
fun rememberChatMessageDisplayConfig(): ChatMessageDisplayConfig {
    val context = LocalContext.current
    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val displayPreferencesManager = remember(context) { DisplayPreferencesManager.getInstance(context) }

    val showThinkingProcess by preferencesManager.showThinkingProcess.collectAsState(initial = true)
    val showStatusTags by preferencesManager.showStatusTags.collectAsState(initial = true)
    val showModelProvider by preferencesManager.showModelProvider.collectAsState(initial = false)
    val showModelName by preferencesManager.showModelName.collectAsState(initial = false)
    val showRoleName by preferencesManager.showRoleName.collectAsState(initial = true)
    val bubbleShowAvatar by preferencesManager.bubbleShowAvatar.collectAsState(initial = true)
    val bubbleWideLayoutEnabled by preferencesManager.bubbleWideLayoutEnabled.collectAsState(initial = false)
    val bubbleAiShowBubble by preferencesManager.bubbleAiShowBubble.collectAsState(initial = true)
    val avatarShape by preferencesManager.avatarShape.collectAsState(
        initial = UserPreferencesManager.AVATAR_SHAPE_CIRCLE,
    )
    val avatarCornerRadius by preferencesManager.avatarCornerRadius.collectAsState(initial = 8f)
    val bubbleAiUseCustomFont by preferencesManager.bubbleAiUseCustomFont.collectAsState(initial = false)
    val bubbleAiFontType by preferencesManager.bubbleAiFontType.collectAsState(
        initial = UserPreferencesManager.FONT_TYPE_SYSTEM,
    )
    val bubbleAiSystemFontName by preferencesManager.bubbleAiSystemFontName.collectAsState(
        initial = UserPreferencesManager.SYSTEM_FONT_DEFAULT,
    )
    val bubbleAiCustomFontPath by preferencesManager.bubbleAiCustomFontPath.collectAsState(initial = null)
    val bubbleAiFontScale by preferencesManager.bubbleAiFontScale.collectAsState(
        initial = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
    )
    val toolCollapseMode by displayPreferencesManager.toolCollapseMode.collectAsState(
        initial = ToolCollapseMode.ALL,
    )
    val visualAnswersEnabled by displayPreferencesManager.enableVisualAnswers.collectAsState(
        initial = true,
    )

    val baseTypography = MaterialTheme.typography
    val aiTypography =
        remember(
            context,
            bubbleAiUseCustomFont,
            bubbleAiFontType,
            bubbleAiSystemFontName,
            bubbleAiCustomFontPath,
            bubbleAiFontScale,
            baseTypography,
        ) {
            applyFontFamilyAndScaleToTypography(
                baseTypography = baseTypography,
                fontFamily =
                    resolveConfiguredFontFamily(
                        context = context,
                        useCustomFont = bubbleAiUseCustomFont,
                        fontType = bubbleAiFontType,
                        systemFontName = bubbleAiSystemFontName,
                        customFontPath = bubbleAiCustomFontPath,
                    ),
                fontScale = bubbleAiFontScale,
            )
        }

    return remember(
        showThinkingProcess,
        showStatusTags,
        showModelProvider,
        showModelName,
        showRoleName,
        toolCollapseMode,
        bubbleShowAvatar,
        bubbleWideLayoutEnabled,
        bubbleAiShowBubble,
        avatarShape,
        avatarCornerRadius,
        aiTypography,
        visualAnswersEnabled,
    ) {
        ChatMessageDisplayConfig(
            showThinkingProcess = showThinkingProcess,
            showStatusTags = showStatusTags,
            showModelProvider = showModelProvider,
            showModelName = showModelName,
            showRoleName = showRoleName,
            toolCollapseMode = toolCollapseMode,
            bubbleShowAvatar = bubbleShowAvatar,
            bubbleWideLayoutEnabled = bubbleWideLayoutEnabled,
            bubbleAiShowBubble = bubbleAiShowBubble,
            avatarShape = avatarShape,
            avatarCornerRadius = avatarCornerRadius,
            aiTypography = aiTypography,
            visualAnswersEnabled = visualAnswersEnabled,
        )
    }
}

/**
 * Determines whether accumulated streaming text contains any user-visible content (not just
 * whitespace, hidden provider `<meta>` blocks, or `<think>` blocks when thinking display is off).
 * Prevents removing the loading indicator prematurely and exposing a blank AI row (fixes B12).
 */
internal fun hasVisibleStreamingContent(
    accumulated: String,
    showThinkingProcess: Boolean,
): Boolean {
    if (accumulated.isBlank()) return false
    var stripped =
        accumulated
            .let(ChatMarkupRegex::removeGeminiThoughtSignatureMeta)
            .let(ChatMarkupRegex::removeGeminiContentPartsMeta)
            .let(ChatMarkupRegex::removeOpenAiResponsesReasoningMeta)
            .let(ChatMarkupRegex::removeAnthropicContentBlocksMeta)
            .replace(Regex("""(?is)<meta\b[^>]*>[\s\S]*?</meta>"""), "")
            .replace(Regex("""(?is)<meta\b[^>]*/\s*>"""), "")
    // If an unclosed <meta ...> tag is still streaming at the tail, wait for visible content.
    val unclosedMetaIdx = stripped.lastIndexOf("<meta", ignoreCase = true)
    if (unclosedMetaIdx >= 0 && stripped.indexOf("</meta>", unclosedMetaIdx, ignoreCase = true) < 0) {
        stripped = stripped.substring(0, unclosedMetaIdx)
    }
    if (!showThinkingProcess) {
        stripped =
            stripped
                .replace(ChatMarkupRegex.thinkTag, "")
                .replace(ChatMarkupRegex.thinkSelfClosingTag, "")
        val unclosedThink =
            maxOf(
                stripped.lastIndexOf("<think>", ignoreCase = true),
                stripped.lastIndexOf("<thinking>", ignoreCase = true),
            )
        if (unclosedThink >= 0) {
            stripped = stripped.substring(0, unclosedThink)
        }
    }
    return stripped.isNotBlank()
}
