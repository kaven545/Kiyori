package com.kiyori.feature.settings.screens.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.ThemePreferenceSnapshot
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.getTextColorForBackground
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.feature.chat.components.ChatStyle

/** Only apply portable presentation fields. Never dereference paths or avatar/network URIs in a preset. */
@Composable
internal fun ThemeSnapshotPreview(snapshot: ThemePreferenceSnapshot, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val dark = if (snapshot.useSystemTheme) isSystemInDarkTheme()
        else snapshot.themeMode == UserPreferencesManager.THEME_MODE_DARK
    val scheme = resolveKiyoriColorScheme(dark)
    val bubble = snapshot.chatStyle == UserPreferencesManager.CHAT_STYLE_BUBBLE
    val user = when {
        bubble -> snapshot.bubbleUserBubbleColor
        !snapshot.cursorUserBubbleFollowTheme -> snapshot.cursorUserBubbleColor
        else -> null
    }?.let { Color(it) } ?: scheme.primaryContainer
    val ai = snapshot.bubbleAiBubbleColor?.let { Color(it) } ?: scheme.surface
    val userText = when {
        bubble && snapshot.bubbleUserTextColor != null -> Color(snapshot.bubbleUserTextColor)
        !snapshot.bubbleUserShowBubble -> scheme.onSurface
        !bubble && snapshot.cursorUserBubbleFollowTheme -> scheme.onPrimaryContainer
        else -> getTextColorForBackground(user)
    }
    val aiText = when {
        !bubble -> scheme.onSurface
        snapshot.bubbleAiTextColor != null -> Color(snapshot.bubbleAiTextColor)
        !snapshot.bubbleAiShowBubble -> scheme.onSurface
        else -> getTextColorForBackground(ai)
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
        StickyChatStylePreviewCard(
            expanded = expanded,
            onToggleExpanded = { expanded = !expanded },
            chatStyle = if (bubble) ChatStyle.BUBBLE else ChatStyle.CURSOR,
            userShowBubble = snapshot.bubbleUserShowBubble,
            aiShowBubble = snapshot.bubbleAiShowBubble,
            userColor = user,
            aiColor = ai,
            userTextColor = userText,
            aiTextColor = aiText,
            userLiquidGlass = false,
            userWaterGlass = false,
            aiLiquidGlass = false,
            aiWaterGlass = false,
            userFontFamily = null,
            aiFontFamily = null,
            userFontScale = snapshot.bubbleUserFontScale,
            aiFontScale = snapshot.bubbleAiFontScale,
            userImageStyle = null,
            aiImageStyle = null,
            bubbleShowAvatar = snapshot.bubbleShowAvatar,
            bubbleWideLayoutEnabled = snapshot.bubbleWideLayoutEnabled,
            bubbleUserRoundedCornersEnabled = snapshot.bubbleUserRoundedCornersEnabled,
            bubbleAiRoundedCornersEnabled = snapshot.bubbleAiRoundedCornersEnabled,
            bubbleUserContentPaddingLeft = snapshot.bubbleUserContentPaddingLeft,
            bubbleUserContentPaddingRight = snapshot.bubbleUserContentPaddingRight,
            bubbleAiContentPaddingLeft = snapshot.bubbleAiContentPaddingLeft,
            bubbleAiContentPaddingRight = snapshot.bubbleAiContentPaddingRight,
            userAvatarUri = null,
            aiAvatarUri = null,
            avatarShapePref = snapshot.avatarShape,
            avatarCornerRadius = snapshot.avatarCornerRadius,
            userName = stringResource(R.string.chat_style_preview_user_name),
            roleName = stringResource(R.string.chat_style_preview_ai_name),
            showUserName = snapshot.showUserName,
            showRoleName = snapshot.showRoleName,
            backgroundImageUri = null,
            useBackgroundImage = false,
            backgroundImageOpacity = 0f,
            useBackgroundBlur = false,
            backgroundBlurRadius = 0f,
            modifier = modifier,
        )
    }
}
