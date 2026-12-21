package com.kiyori.feature.settings.screens.theme

import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.applyFontFamilyAndScaleToTypography
import com.kiyori.feature.chat.components.ChatStyle
import com.kiyori.feature.chat.components.style.bubble.BubbleImageBackgroundSurface
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlin.math.roundToInt

/**
 * 实时气泡、字体与字号预览面板。
 * 固定在“聊天”标签顶部（可折叠），调整颜色、字体、字号、边框开关、圆角、头像与材质时立即生效。
 */
@Composable
internal fun StickyChatStylePreviewCard(
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    chatStyle: ChatStyle,
    userShowBubble: Boolean,
    aiShowBubble: Boolean,
    userColor: Color,
    aiColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    userLiquidGlass: Boolean,
    userWaterGlass: Boolean,
    aiLiquidGlass: Boolean,
    aiWaterGlass: Boolean,
    userFontFamily: FontFamily?,
    aiFontFamily: FontFamily?,
    userFontScale: Float,
    aiFontScale: Float,
    userImageStyle: BubbleImageStyleConfig?,
    aiImageStyle: BubbleImageStyleConfig?,
    bubbleShowAvatar: Boolean,
    bubbleWideLayoutEnabled: Boolean,
    bubbleUserRoundedCornersEnabled: Boolean,
    bubbleAiRoundedCornersEnabled: Boolean,
    bubbleUserContentPaddingLeft: Float,
    bubbleUserContentPaddingRight: Float,
    bubbleAiContentPaddingLeft: Float,
    bubbleAiContentPaddingRight: Float,
    userAvatarUri: String?,
    aiAvatarUri: String?,
    avatarShapePref: String,
    avatarCornerRadius: Float,
    userName: String?,
    roleName: String?,
    showUserName: Boolean,
    showRoleName: Boolean,
    backgroundImageUri: String?,
    useBackgroundImage: Boolean,
    backgroundImageOpacity: Float,
    useBackgroundBlur: Boolean,
    backgroundBlurRadius: Float,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val baseTypography = MaterialTheme.typography
    val userTypography =
        remember(userFontFamily, userFontScale, baseTypography) {
            applyFontFamilyAndScaleToTypography(baseTypography, userFontFamily, userFontScale)
        }
    val aiTypography =
        remember(aiFontFamily, aiFontScale, baseTypography) {
            applyFontFamilyAndScaleToTypography(baseTypography, aiFontFamily, aiFontScale)
        }
    val avatarShape: Shape =
        remember(avatarShapePref, avatarCornerRadius) {
            if (avatarShapePref == UserPreferencesManager.AVATAR_SHAPE_SQUARE) {
                RoundedCornerShape(avatarCornerRadius.dp)
            } else {
                CircleShape
            }
        }
    val styleSummary =
        buildString {
            append(
                if (chatStyle == ChatStyle.BUBBLE) {
                    stringResource(R.string.chat_style_bubble)
                } else {
                    stringResource(R.string.chat_style_cursor)
                },
            )
            append(" · ")
            append("${(userFontScale * 100).roundToInt()}%/${(aiFontScale * 100).roundToInt()}%")
            if (!userShowBubble || !aiShowBubble) {
                append(" · ")
                append(stringResource(R.string.theme_preview_borderless_tag))
            }
        }

    KiyoriSettingsGroupCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Visibility,
                tone = KiyoriSemanticTone.PURPLE,
                contentDescription = null,
                containerSize = 30.dp,
                iconSize = 17.dp,
                toneIsAuthoritative = true,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.chat_style_preview_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Text(
                    text = styleSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(20.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            val canvasBg = MaterialTheme.colorScheme.background
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(canvasBg)
                        .border(1.dp, colors.divider, KiyoriUiShapes.control),
            ) {
                if (useBackgroundImage && !backgroundImageUri.isNullOrBlank()) {
                    val blurModifier =
                        if (useBackgroundBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier.blur(backgroundBlurRadius.coerceIn(1f, 24f).dp)
                        } else {
                            Modifier
                        }
                    Image(
                        painter = rememberAsyncImagePainter(Uri.parse(backgroundImageUri)),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier
                                .matchParentSize()
                                .then(blurModifier)
                                .alpha(backgroundImageOpacity.coerceIn(0.1f, 1f)),
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (chatStyle == ChatStyle.CURSOR) {
                        CursorStylePreviewMessages(
                            userShowBubble = userShowBubble,
                            userColor = userColor,
                            userTextColor = userTextColor,
                            aiTextColor = aiTextColor,
                            userLiquidGlass = userLiquidGlass,
                            userWaterGlass = userWaterGlass,
                            userTypography = userTypography,
                            aiTypography = aiTypography,
                            roleName = roleName,
                            showRoleName = showRoleName,
                        )
                    } else {
                        BubbleStylePreviewMessages(
                            userShowBubble = userShowBubble,
                            aiShowBubble = aiShowBubble,
                            userColor = userColor,
                            aiColor = aiColor,
                            userTextColor = userTextColor,
                            aiTextColor = aiTextColor,
                            userLiquidGlass = userLiquidGlass,
                            userWaterGlass = userWaterGlass,
                            aiLiquidGlass = aiLiquidGlass,
                            aiWaterGlass = aiWaterGlass,
                            userTypography = userTypography,
                            aiTypography = aiTypography,
                            userImageStyle = userImageStyle,
                            aiImageStyle = aiImageStyle,
                            bubbleShowAvatar = bubbleShowAvatar,
                            bubbleWideLayoutEnabled = bubbleWideLayoutEnabled,
                            bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabled,
                            bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabled,
                            bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft,
                            bubbleUserContentPaddingRight = bubbleUserContentPaddingRight,
                            bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft,
                            bubbleAiContentPaddingRight = bubbleAiContentPaddingRight,
                            userAvatarUri = userAvatarUri,
                            aiAvatarUri = aiAvatarUri,
                            avatarShape = avatarShape,
                            userName = userName,
                            roleName = roleName,
                            showUserName = showUserName,
                            showRoleName = showRoleName,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CursorStylePreviewMessages(
    userShowBubble: Boolean,
    userColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    userLiquidGlass: Boolean,
    userWaterGlass: Boolean,
    userTypography: androidx.compose.material3.Typography,
    aiTypography: androidx.compose.material3.Typography,
    roleName: String?,
    showRoleName: Boolean,
) {
    val userGlassPreview = userShowBubble && (userLiquidGlass || userWaterGlass)
    val userShape = KiyoriUiShapes.small
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (userGlassPreview) {
                        Modifier.previewGlassChrome(
                            shape = userShape,
                            tintColor = userColor,
                            isWaterGlass = userWaterGlass,
                        )
                    } else {
                        Modifier
                    },
                ),
        shape = userShape,
        color =
            when {
                !userShowBubble || userGlassPreview -> Color.Transparent
                else -> userColor
            },
        tonalElevation = if (userShowBubble && !userGlassPreview) 1.dp else 0.dp,
    ) {
        Column(
            modifier =
                Modifier.padding(
                    horizontal = if (userShowBubble) 12.dp else 4.dp,
                    vertical = if (userShowBubble) 10.dp else 4.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Prompt",
                style = MaterialTheme.typography.labelSmall,
                color = userTextColor.copy(alpha = 0.7f),
            )
            Text(
                text = stringResource(R.string.chat_style_preview_user_message),
                style = userTypography.bodyLarge.let { it.copy(lineHeight = it.fontSize * 1.45f) },
                color = userTextColor,
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Response",
                style = MaterialTheme.typography.labelSmall,
                color = aiTextColor.copy(alpha = 0.7f),
            )
            if (showRoleName && !roleName.isNullOrBlank()) {
                Text(
                    text = roleName,
                    style = MaterialTheme.typography.labelSmall,
                    color = aiTextColor.copy(alpha = 0.55f),
                )
            }
        }
        Text(
            text = stringResource(R.string.chat_style_preview_ai_message),
            style = aiTypography.bodyLarge.let { it.copy(lineHeight = it.fontSize * 1.45f) },
            color = aiTextColor,
        )
    }
}

@Composable
private fun BubbleStylePreviewMessages(
    userShowBubble: Boolean,
    aiShowBubble: Boolean,
    userColor: Color,
    aiColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    userLiquidGlass: Boolean,
    userWaterGlass: Boolean,
    aiLiquidGlass: Boolean,
    aiWaterGlass: Boolean,
    userTypography: androidx.compose.material3.Typography,
    aiTypography: androidx.compose.material3.Typography,
    userImageStyle: BubbleImageStyleConfig?,
    aiImageStyle: BubbleImageStyleConfig?,
    bubbleShowAvatar: Boolean,
    bubbleWideLayoutEnabled: Boolean,
    bubbleUserRoundedCornersEnabled: Boolean,
    bubbleAiRoundedCornersEnabled: Boolean,
    bubbleUserContentPaddingLeft: Float,
    bubbleUserContentPaddingRight: Float,
    bubbleAiContentPaddingLeft: Float,
    bubbleAiContentPaddingRight: Float,
    userAvatarUri: String?,
    aiAvatarUri: String?,
    avatarShape: Shape,
    userName: String?,
    roleName: String?,
    showUserName: Boolean,
    showRoleName: Boolean,
) {
    val maxBubbleWidth = if (bubbleWideLayoutEnabled) 290.dp else 236.dp
    val userBubbleShape =
        if (bubbleUserRoundedCornersEnabled) {
            RoundedCornerShape(18.dp, 4.dp, 18.dp, 18.dp)
        } else {
            RoundedCornerShape(0.dp)
        }
    val aiBubbleShape =
        if (bubbleAiRoundedCornersEnabled) {
            RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp)
        } else {
            RoundedCornerShape(0.dp)
        }
    val effectiveUserName =
        userName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.chat_style_preview_user_name)
    val effectiveAiName =
        roleName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.chat_style_preview_ai_name)

    // User message row
    if (bubbleWideLayoutEnabled) {
        if (bubbleShowAvatar || showUserName) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showUserName) {
                    Text(
                        text = effectiveUserName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (bubbleShowAvatar) {
                    if (showUserName) Spacer(modifier = Modifier.width(6.dp))
                    PreviewChatAvatar(
                        avatarUri = userAvatarUri,
                        shape = avatarShape,
                        isAi = false,
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PreviewMessageBubbleSurface(
                text = stringResource(R.string.chat_style_preview_user_message),
                showBubble = userShowBubble,
                bubbleColor = userColor,
                textColor = userTextColor,
                liquidGlass = userLiquidGlass,
                waterGlass = userWaterGlass,
                imageStyle = userImageStyle,
                shape = userBubbleShape,
                paddingLeft = bubbleUserContentPaddingLeft,
                paddingRight = bubbleUserContentPaddingRight,
                textStyle = userTypography.bodyMedium,
                modifier = Modifier.widthIn(max = maxBubbleWidth),
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f, fill = false),
                horizontalAlignment = Alignment.End,
            ) {
                if (showUserName) {
                    Text(
                        text = effectiveUserName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 2.dp, end = 4.dp),
                    )
                }
                PreviewMessageBubbleSurface(
                    text = stringResource(R.string.chat_style_preview_user_message),
                    showBubble = userShowBubble,
                    bubbleColor = userColor,
                    textColor = userTextColor,
                    liquidGlass = userLiquidGlass,
                    waterGlass = userWaterGlass,
                    imageStyle = userImageStyle,
                    shape = userBubbleShape,
                    paddingLeft = bubbleUserContentPaddingLeft,
                    paddingRight = bubbleUserContentPaddingRight,
                    textStyle = userTypography.bodyMedium,
                    modifier = Modifier.widthIn(max = maxBubbleWidth),
                )
            }
            if (bubbleShowAvatar) {
                Spacer(modifier = Modifier.width(8.dp))
                PreviewChatAvatar(avatarUri = userAvatarUri, shape = avatarShape, isAi = false)
            }
        }
    }

    // AI message row
    if (bubbleWideLayoutEnabled) {
        if (bubbleShowAvatar || showRoleName) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (bubbleShowAvatar) {
                    PreviewChatAvatar(avatarUri = aiAvatarUri, shape = avatarShape, isAi = true)
                    if (showRoleName) Spacer(modifier = Modifier.width(6.dp))
                }
                if (showRoleName) {
                    Text(
                        text = effectiveAiName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            PreviewMessageBubbleSurface(
                text = stringResource(R.string.chat_style_preview_ai_message),
                showBubble = aiShowBubble,
                bubbleColor = aiColor,
                textColor = aiTextColor,
                liquidGlass = aiLiquidGlass,
                waterGlass = aiWaterGlass,
                imageStyle = aiImageStyle,
                shape = aiBubbleShape,
                paddingLeft = bubbleAiContentPaddingLeft,
                paddingRight = bubbleAiContentPaddingRight,
                textStyle = aiTypography.bodyMedium,
                modifier = Modifier.widthIn(max = maxBubbleWidth),
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top,
        ) {
            if (bubbleShowAvatar) {
                PreviewChatAvatar(avatarUri = aiAvatarUri, shape = avatarShape, isAi = true)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f, fill = false)) {
                if (showRoleName) {
                    Text(
                        text = effectiveAiName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 2.dp, start = 4.dp),
                    )
                }
                PreviewMessageBubbleSurface(
                    text = stringResource(R.string.chat_style_preview_ai_message),
                    showBubble = aiShowBubble,
                    bubbleColor = aiColor,
                    textColor = aiTextColor,
                    liquidGlass = aiLiquidGlass,
                    waterGlass = aiWaterGlass,
                    imageStyle = aiImageStyle,
                    shape = aiBubbleShape,
                    paddingLeft = bubbleAiContentPaddingLeft,
                    paddingRight = bubbleAiContentPaddingRight,
                    textStyle = aiTypography.bodyMedium,
                    modifier = Modifier.widthIn(max = maxBubbleWidth),
                )
            }
        }
    }
}

@Composable
private fun PreviewMessageBubbleSurface(
    text: String,
    showBubble: Boolean,
    bubbleColor: Color,
    textColor: Color,
    liquidGlass: Boolean,
    waterGlass: Boolean,
    imageStyle: BubbleImageStyleConfig?,
    shape: Shape,
    paddingLeft: Float,
    paddingRight: Float,
    textStyle: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
) {
    if (!showBubble) {
        Text(
            text = text,
            style = textStyle,
            color = textColor,
            modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        return
    }

    val isGlass = liquidGlass || waterGlass
    val sizedModifier = modifier.defaultMinSize(minHeight = 38.dp)
    if (!isGlass && imageStyle != null) {
        BubbleImageBackgroundSurface(
            imageStyle = imageStyle,
            shape = shape,
            modifier = sizedModifier,
            contentPadding =
                PaddingValues(
                    start = paddingLeft.dp,
                    top = 10.dp,
                    end = paddingRight.dp,
                    bottom = 10.dp,
                ),
        ) {
            Text(text = text, style = textStyle, color = textColor)
        }
    } else {
        Surface(
            modifier =
                sizedModifier.then(
                    if (isGlass) {
                        Modifier.previewGlassChrome(
                            shape = shape,
                            tintColor = bubbleColor,
                            isWaterGlass = waterGlass,
                        )
                    } else {
                        Modifier
                    },
                ),
            shape = shape,
            color = if (isGlass) Color.Transparent else bubbleColor,
            tonalElevation = if (isGlass) 0.dp else 1.5.dp,
        ) {
            Text(
                text = text,
                style = textStyle,
                color = textColor,
                modifier =
                    Modifier.padding(
                        start = paddingLeft.dp,
                        top = 10.dp,
                        end = paddingRight.dp,
                        bottom = 10.dp,
                    ),
            )
        }
    }
}

private fun Modifier.previewGlassChrome(
    shape: Shape,
    tintColor: Color,
    isWaterGlass: Boolean,
): Modifier {
    val isLight = tintColor.luminance() >= 0.5f
    val fillAlpha = if (isWaterGlass) 0.24f else 0.30f
    // 玻璃拟态的高光描边与顶部反光属于材质效果，不随主题语义色变化：在浅色和深色底上
    // 都用白色半透明叠加模拟真实玻璃反射；唯一随主题变化的是用户气泡的 tintColor 填充。
    val borderColor =
        if (isLight) Color.White.copy(alpha = if (isWaterGlass) 0.55f else 0.42f)
        else Color.White.copy(alpha = if (isWaterGlass) 0.30f else 0.22f)
    val sheenTop = Color.White.copy(alpha = if (isLight) 0.22f else 0.12f)
    val sheenBottom = Color.White.copy(alpha = 0.02f)
    return this
        .clip(shape)
        .background(tintColor.copy(alpha = fillAlpha), shape)
        .background(Brush.verticalGradient(listOf(sheenTop, sheenBottom)), shape)
        .border(if (isWaterGlass) 1.dp else 0.6.dp, borderColor, shape)
}

@Composable
private fun PreviewChatAvatar(
    avatarUri: String?,
    shape: Shape,
    isAi: Boolean,
) {
    Box(
        modifier =
            Modifier
                .size(28.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarUri.isNullOrBlank()) {
            Image(
                painter = rememberAsyncImagePainter(Uri.parse(avatarUri)),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = if (isAi) Icons.Default.Assistant else Icons.Default.Person,
                contentDescription = null,
                tint = if (isAi) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 全局字体与字号实时预览卡片（位于“主题与字体”标签）。
 */
@Composable
internal fun GlobalFontLivePreviewCard(
    fontFamily: FontFamily?,
    fontScale: Float,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val baseTypography = com.kiyori.design.theme.KiyoriTypography
    val previewTypography =
        remember(fontFamily, fontScale, baseTypography) {
            applyFontFamilyAndScaleToTypography(baseTypography, fontFamily, fontScale)
        }
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = KiyoriUiShapes.control,
        color = colors.pageBackground,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.theme_font_preview_label),
                style = MaterialTheme.typography.labelSmall,
                color = colors.accent,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.theme_font_preview_headline),
                style = previewTypography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryText,
            )
            Text(
                text = stringResource(R.string.theme_font_preview_body),
                style = previewTypography.bodyMedium,
                color = colors.secondaryText,
            )
            Text(
                text = "AaBbCc 0123456789 · Kiyori",
                style = previewTypography.labelMedium,
                color = colors.primaryText.copy(alpha = 0.8f),
            )
        }
    }
}

/**
 * 输入栏样式实时预览卡片（位于“输入栏”标签）。
 */
@Composable
internal fun InputBarLivePreviewCard(
    inputStyle: String,
    transparent: Boolean,
    floating: Boolean,
    liquidGlass: Boolean,
    waterGlass: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val isAgent = inputStyle == UserPreferencesManager.INPUT_STYLE_AGENT
    val barShape = if (floating) KiyoriUiShapes.pill else KiyoriUiShapes.control
    val useGlass = transparent && (liquidGlass || waterGlass)
    val baseSurfaceColor =
        when {
            useGlass -> Color.Transparent
            transparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }

    KiyoriSettingsGroupCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.theme_input_preview_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.control)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                                ),
                            ),
                        )
                        .padding(
                            horizontal = if (floating) 14.dp else 0.dp,
                            vertical = if (floating) 12.dp else 8.dp,
                        ),
            ) {
                Surface(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (useGlass) {
                                    Modifier.previewGlassChrome(
                                        shape = barShape,
                                        tintColor = MaterialTheme.colorScheme.surface,
                                        isWaterGlass = waterGlass,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    shape = barShape,
                    color = baseSurfaceColor,
                    tonalElevation = if (transparent) 0.dp else 2.dp,
                    shadowElevation = if (floating && !useGlass) 4.dp else 0.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text =
                                if (isAgent) {
                                    stringResource(R.string.theme_input_preview_agent_placeholder)
                                } else {
                                    stringResource(R.string.theme_input_preview_classic_placeholder)
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.accent,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = colors.accentContent,
                                modifier = Modifier.padding(6.dp).size(15.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
