package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriPressableMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface

/** 固定内容行与安全区分开测量；外层已消费安全区的页面传入零 inset。 */
@Composable
internal fun KiyoriBottomBarRow(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    horizontalPadding: Dp = KiyoriBottomBarGeometry.horizontalPadding.dp,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: @Composable RowScope.() -> Unit,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides KiyoriBottomBarGeometry.actionHeight.dp) {
        Row(
            modifier.fillMaxWidth().windowInsetsPadding(windowInsets)
                .height(KiyoriBottomBarGeometry.contentHeight.dp).padding(horizontal = horizontalPadding),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** 整个等分格可点；图案位置沿用44dp视觉行，底部6dp留白也响应操作。 */
@Composable
internal fun RowScope.KiyoriBottomBarItem(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    weight: Float = 1f,
    selected: Boolean? = null,
    role: Role = Role.Button,
    enabled: Boolean = true,
    visualEnabled: Boolean = enabled,
    contentColor: Color = LocalContentColor.current,
    iconSize: Dp = (if (label == null) KiyoriBottomBarGeometry.icon else KiyoriBottomBarGeometry.labeledIcon).dp,
    icon: @Composable (Modifier) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusColor = MaterialTheme.colorScheme.primary
    val visualShape = if (label == null) KiyoriUiShapes.pill else RoundedCornerShape(14.dp)
    Box(
        modifier.weight(weight).height(KiyoriBottomBarGeometry.contentHeight.dp)
            .clickable(
                enabled = enabled,
                role = role,
                interactionSource = interaction,
                // 整格保持完整触控热区，而水波纹与按压反馈收束在内部胶囊/圆角视觉区，消除矩形槽位阴影。
                indication = null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                // 有标签时由Text提供完整名称；仅额外原因或纯图标需要contentDescription，避免重复播报。
                if (label == null || contentDescription != label) this.contentDescription = contentDescription
                if (selected != null) this.selected = selected
            }
            .alpha(if (visualEnabled) 1f else .38f),
        contentAlignment = if (label == null) Alignment.TopCenter else Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (label == null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(KiyoriBottomBarGeometry.actionHeight.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(width = 56.dp, height = 38.dp)
                            .kiyoriPressableScale(interactionSource = interaction, enabled = enabled)
                            .clip(visualShape)
                            .indication(interaction, ripple(bounded = true, color = contentColor))
                            .drawWithContent {
                                drawContent()
                                if (focused && enabled) {
                                    val strokePx = KiyoriPressableMotion.FOCUS_RING_WIDTH_DP.dp.toPx()
                                    val half = strokePx / 2f
                                    val radius = size.height / 2f
                                    drawRoundRect(
                                        color = focusColor,
                                        topLeft = Offset(half, half),
                                        size = Size(
                                            (size.width - strokePx).coerceAtLeast(0f),
                                            (size.height - strokePx).coerceAtLeast(0f),
                                        ),
                                        cornerRadius = CornerRadius(radius, radius),
                                        style = Stroke(width = strokePx),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        icon(Modifier.size(iconSize))
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp)
                        .kiyoriPressableScale(interactionSource = interaction, enabled = enabled)
                        .clip(visualShape)
                        .indication(interaction, ripple(bounded = true, color = contentColor))
                        .drawWithContent {
                            drawContent()
                            if (focused && enabled) {
                                val strokePx = KiyoriPressableMotion.FOCUS_RING_WIDTH_DP.dp.toPx()
                                val half = strokePx / 2f
                                val radius = (14.dp.toPx() - half).coerceAtLeast(0f)
                                drawRoundRect(
                                    color = focusColor,
                                    topLeft = Offset(half, half),
                                    size = Size(
                                        (size.width - strokePx).coerceAtLeast(0f),
                                        (size.height - strokePx).coerceAtLeast(0f),
                                    ),
                                    cornerRadius = CornerRadius(radius, radius),
                                    style = Stroke(width = strokePx),
                                )
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    KiyoriBottomBarLabeledContent(label, selected == true, iconSize, Modifier.fillMaxSize(), icon)
                }
            }
        }
    }
}

/**
 * 先按真实字体测量文字，再分配图标空间。只固定栏高会在大字体下把图标与标签互相覆盖；
 * 标签保持用户字体缩放，图标与文字使用整个50dp槽位（上下至少2dp），五格与纯图标栏始终等高。
 */
@Composable
private fun KiyoriBottomBarLabeledContent(
    label: String,
    selected: Boolean,
    iconSize: Dp,
    modifier: Modifier,
    icon: @Composable (Modifier) -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val edge = KiyoriBottomBarGeometry.labeledVerticalPadding.dp.roundToPx()
        val gap = KiyoriBottomBarGeometry.iconLabelGap.dp.roundToPx()
        val text = subcompose("label") {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = KiyoriBottomBarGeometry.labelSize.sp,
                    lineHeight = KiyoriBottomBarGeometry.labelLineHeight.sp,
                    letterSpacing = 0.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }.single().measure(constraints.copy(minWidth = 0, minHeight = 0,
            maxWidth = (constraints.maxWidth - edge * 2).coerceAtLeast(0),
            maxHeight = (constraints.maxHeight - edge * 2).coerceAtLeast(0)))
        val size = minOf(iconSize.roundToPx(), constraints.maxWidth,
            (constraints.maxHeight - edge * 2 - text.height - gap).coerceAtLeast(0))
        val image = subcompose("icon") { icon(Modifier.size(size.toDp())) }
            .single().measure(androidx.compose.ui.unit.Constraints.fixed(size, size))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val top = (constraints.maxHeight - image.height - gap - text.height) / 2
            image.placeRelative((constraints.maxWidth - image.width) / 2, top)
            text.placeRelative((constraints.maxWidth - text.width) / 2, top + image.height + gap)
        }
    }
}

internal const val KIYORI_ACTION_BAR_ICON_SIZE_DP = 21

/**
 * 中性通用底栏自定义槽位（供浏览器、文件管理器等模块共享，消除跨 feature 导入耦合）。
 */
@Composable
internal fun RowScope.KiyoriActionBarSlot(
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    iconSize: Dp = KIYORI_ACTION_BAR_ICON_SIZE_DP.dp,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    label: String? = null,
    selected: Boolean? = null,
    content: @Composable (Modifier) -> Unit,
) {
    KiyoriBottomBarItem(
        contentDescription = contentDescription,
        onClick = onClick,
        label = label,
        selected = selected,
        enabled = enabled,
        visualEnabled = enabled,
        contentColor = contentColor,
        iconSize = iconSize,
        icon = content,
    )
}

/**
 * 中性通用底栏图标操作按钮（供浏览器、文件管理器、多选编辑栏等共享）。
 */
@Composable
internal fun RowScope.KiyoriActionBarAction(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    iconSize: Dp = KIYORI_ACTION_BAR_ICON_SIZE_DP.dp,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    label: String? = null,
    selected: Boolean? = null,
) {
    KiyoriActionBarSlot(
        contentDescription = contentDescription,
        enabled = enabled,
        onClick = onClick,
        iconSize = iconSize,
        contentColor = contentColor,
        label = label,
        selected = selected,
    ) { iconModifier ->
        Icon(imageVector = icon, contentDescription = null, modifier = iconModifier)
    }
}

/**
 * 悬浮式圆角胶囊底栏容器（支持 4–5 个槽位，5 个图标时每格均可完整显示 4 个汉字标签）。
 * 使用自绘柔和外光晕而非半透明表面上的硬件 shadowElevation，避免底层发灰脏框。
 */
@Composable
internal fun KiyoriFloatingCapsuleBottomBar(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    horizontalMargin: Dp = KiyoriBottomBarGeometry.floatingHorizontalMargin.dp,
    bottomMargin: Dp = KiyoriBottomBarGeometry.floatingBottomMargin.dp,
    topPadding: Dp = 0.dp,
    capsuleHeight: Dp = KiyoriBottomBarGeometry.floatingCapsuleHeight.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val colorScheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(colorScheme)
    val capsuleFill = if (isDark) {
        mistColors.cardFallbackFill.copy(alpha = 0.94f)
    } else {
        Color(0xF5FFFFFF)
    }
    val capsuleBorder = if (isDark) {
        mistColors.sheetHairline
    } else {
        Color(0x1A1E293B)
    }
    val ambientGlowOuter = if (isDark) {
        Color.Black.copy(alpha = 0.28f)
    } else {
        Color(0xFF1E293B).copy(alpha = 0.055f)
    }
    val ambientGlowInner = if (isDark) {
        Color.Black.copy(alpha = 0.16f)
    } else {
        Color(0xFF1E293B).copy(alpha = 0.045f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(windowInsets)
            .padding(
                start = horizontalMargin,
                end = horizontalMargin,
                top = topPadding,
                bottom = bottomMargin,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .height(capsuleHeight)
                .drawBehind {
                    val radius = size.height / 2f
                    val spreadOuter = 8.dp.toPx()
                    drawRoundRect(
                        color = ambientGlowOuter,
                        topLeft = Offset(-spreadOuter / 2f, 4.dp.toPx()),
                        size = Size(size.width + spreadOuter, size.height + 2.dp.toPx()),
                        cornerRadius = CornerRadius(radius + spreadOuter / 2f, radius + spreadOuter / 2f),
                    )
                    val spreadInner = 3.dp.toPx()
                    drawRoundRect(
                        color = ambientGlowInner,
                        topLeft = Offset(-spreadInner / 2f, 2.dp.toPx()),
                        size = Size(size.width + spreadInner, size.height + 1.dp.toPx()),
                        cornerRadius = CornerRadius(radius + spreadInner / 2f, radius + spreadInner / 2f),
                    )
                },
            shape = CircleShape,
            color = capsuleFill,
            contentColor = colorScheme.onSurface,
            border = BorderStroke(0.75.dp, capsuleBorder),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}

/**
 * 悬浮胶囊底栏的单个槽位：选中时展示柔和浅主题色圆角胶囊高亮背板，
 * 5 格并排时也能保证图标下稳定展示最多 4 个汉字而不截断或碰撞。
 */
@Composable
internal fun RowScope.KiyoriFloatingCapsuleBottomBarItem(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    weight: Float = 1f,
    selected: Boolean? = null,
    role: Role = Role.Button,
    enabled: Boolean = true,
    visualEnabled: Boolean = enabled,
    contentColor: Color = if (selected == true) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    },
    selectedPillColor: Color = MaterialTheme.colorScheme.primary.copy(
        alpha = if (resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)) 0.22f else 0.12f,
    ),
    iconSize: Dp = (if (label == null) 22 else 21).dp,
    icon: @Composable (Modifier) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusColor = MaterialTheme.colorScheme.primary
    val pillShape = CircleShape

    Box(
        modifier = modifier
            .weight(weight)
            .fillMaxHeight()
            .kiyoriPressableScale(interactionSource = interaction, enabled = enabled)
            .clip(pillShape)
            .background(if (selected == true) selectedPillColor else Color.Transparent)
            .clickable(
                enabled = enabled,
                role = role,
                interactionSource = interaction,
                indication = ripple(bounded = true, color = contentColor),
                onClick = onClick,
            )
            .drawWithContent {
                drawContent()
                if (focused && enabled) {
                    val strokePx = KiyoriPressableMotion.FOCUS_RING_WIDTH_DP.dp.toPx()
                    val half = strokePx / 2f
                    val radius = size.height / 2f
                    drawRoundRect(
                        color = focusColor,
                        topLeft = Offset(half, half),
                        size = Size(
                            (size.width - strokePx).coerceAtLeast(0f),
                            (size.height - strokePx).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(width = strokePx),
                    )
                }
            }
            .semantics(mergeDescendants = true) {
                if (label == null || contentDescription != label) {
                    this.contentDescription = contentDescription
                }
                if (selected != null) this.selected = selected
            }
            .alpha(if (visualEnabled) 1f else 0.38f),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (label == null) {
                icon(Modifier.size(iconSize))
            } else {
                KiyoriFloatingCapsuleLabeledContent(
                    label = label,
                    selected = selected == true,
                    iconSize = iconSize,
                    modifier = Modifier.fillMaxSize(),
                    icon = icon,
                )
            }
        }
    }
}

@Composable
private fun KiyoriFloatingCapsuleLabeledContent(
    label: String,
    selected: Boolean,
    iconSize: Dp,
    modifier: Modifier,
    icon: @Composable (Modifier) -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val edgeV = 3.dp.roundToPx()
        val edgeH = 2.dp.roundToPx()
        val gap = 2.dp.roundToPx()
        val maxTextWidth = (constraints.maxWidth - edgeH * 2).coerceAtLeast(0)
        // 针对 5 槽位场景精细调校字号与字距，确保 320dp–430dp 宽度下 4 个汉字单行完整呈现。
        val preferredFontSp = if (label.length >= 4 && maxTextWidth < 60.dp.roundToPx()) 10f else 10.5f
        val text = subcompose("label") {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = preferredFontSp.sp,
                    lineHeight = (preferredFontSp + 2f).sp,
                    letterSpacing = (-0.2).sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }.single().measure(
            constraints.copy(
                minWidth = 0,
                minHeight = 0,
                maxWidth = maxTextWidth,
                maxHeight = (constraints.maxHeight - edgeV * 2).coerceAtLeast(0),
            ),
        )
        val availableIconHeight = (constraints.maxHeight - edgeV * 2 - text.height - gap).coerceAtLeast(0)
        val measuredIconSize = minOf(iconSize.roundToPx(), constraints.maxWidth, availableIconHeight)
        val image = subcompose("icon") {
            icon(Modifier.size(measuredIconSize.toDp()))
        }.single().measure(androidx.compose.ui.unit.Constraints.fixed(measuredIconSize, measuredIconSize))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val top = (constraints.maxHeight - image.height - gap - text.height) / 2
            image.placeRelative((constraints.maxWidth - image.width) / 2, top)
            text.placeRelative((constraints.maxWidth - text.width) / 2, top + image.height + gap)
        }
    }
}
