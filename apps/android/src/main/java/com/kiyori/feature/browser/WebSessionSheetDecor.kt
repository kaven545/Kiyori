package com.kiyori.feature.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge

internal const val WEB_SESSION_DRAWER_HEADER_HEIGHT_DP = 52
internal const val WEB_SESSION_DRAWER_HEADER_START_PADDING_DP = 18
internal const val WEB_SESSION_DRAWER_HEADER_END_PADDING_DP = 8
internal const val WEB_SESSION_DRAWER_HEADER_ICON_SIZE_DP = 34
internal const val WEB_SESSION_DRAWER_HEADER_TITLE_GAP_DP = 8
internal const val WEB_SESSION_DRAWER_TITLE_ACTION_SIZE_DP = 40
internal const val WEB_SESSION_DRAWER_ACTION_MIN_HEIGHT_DP = 32
internal val WebSessionDrawerTitleActionShape = KiyoriUiShapes.control
internal val WebSessionDrawerTitleActionContentAlignment = Alignment.Center

@Composable
internal fun WebSessionDrawerHeader(
    title: String,
    leadingIcon: ImageVector,
    tone: WebSessionBrowserMenuTone,
    modifier: Modifier = Modifier,
    countText: String? = null,
    keepActionsWithTitle: Boolean = false,
    navigationIcon: (@Composable () -> Unit)? = null,
    accentTone: KiyoriSemanticTone? = null,
    titleActions: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val mist = kiyoriMistBackdropColors()
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        // 常规字号保持标题和动作同行；大字窄屏必须优先保留标题及完整操作。
        val compact = maxWidth < 380.dp * fontScale && (!keepActionsWithTitle || fontScale > 1.3f)
        val actionsMaxWidth = maxWidth * 0.55f
        val titleContent: @Composable RowScope.() -> Unit = {
            navigationIcon?.invoke()
            if (accentTone != null) KiyoriSemanticIconBadge(
                imageVector = leadingIcon,
                tone = accentTone,
                toneIsAuthoritative = true,
                contentDescription = null,
                containerSize = WEB_SESSION_DRAWER_HEADER_ICON_SIZE_DP.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.control,
            ) else WebSessionBrowserMenuIconBadge(
                imageVector = leadingIcon,
                tone = tone,
                contentDescription = null,
                containerSize = WEB_SESSION_DRAWER_HEADER_ICON_SIZE_DP.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.control,
            )
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = WEB_SESSION_DRAWER_HEADER_TITLE_GAP_DP.dp)
                        .weight(1f, fill = false),
                )
                titleActions()
            }
        }
        val controls: @Composable RowScope.() -> Unit = {
            if (!countText.isNullOrBlank()) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = mist.pillFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.padding(end = 6.dp).widthIn(max = 112.dp),
                ) {
                    Text(
                        text = countText,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
            actions()
        }
        val rowModifier = Modifier.fillMaxWidth()
            .heightIn(min = WEB_SESSION_DRAWER_HEADER_HEIGHT_DP.dp)
            .padding(
                start = if (navigationIcon == null) WEB_SESSION_DRAWER_HEADER_START_PADDING_DP.dp else 4.dp,
                end = WEB_SESSION_DRAWER_HEADER_END_PADDING_DP.dp,
                top = 2.dp,
                bottom = 2.dp,
            )
        Column {
            Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
                titleContent()
                if (keepActionsWithTitle && !compact) {
                    // 常规字号保持同行；动作横向滚动时仍可触达全部操作。
                    Row(
                        modifier = Modifier.widthIn(max = actionsMaxWidth)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { controls() }
                } else if (!compact) controls()
            }
            if (compact) {
                // 窄屏/大字时让标题独占首行，计数和操作始终成组同一行且可横向到达。
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { controls() }
            }
        }
    }
}

/**
 * 底部抽屉头部统一的“带边框按键”样式：历史/网络日志的删除与清空、下载抽屉的新增/全选/批量操作
 * 共用同一视觉与最小尺寸，避免同一行内出现纯文字链接和有边框按键混搭。
 * [tone] 为空时使用中性描边（全选/新增等非破坏性操作）；传入 [KiyoriSemanticTone.RED] 等语义色
 * 表示删除/清空一类的破坏性操作，描边与文字使用该语义色，禁用时统一回退到中性灰。
 */
@Composable
internal fun WebSessionHeaderOutlinedActionButton(
    title: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: KiyoriSemanticTone? = null,
    onClick: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val toneColors = tone?.resolveColors()
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = KiyoriUiShapes.pill,
        elevation = null,
        border =
            BorderStroke(
                KiyoriSurfaceTokens.outlineWidth,
                when {
                    !enabled -> mist.pillHairline
                    toneColors != null -> toneColors.icon.copy(alpha = 0.42f)
                    else -> mist.pillHairline
                },
            ),
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = if (toneColors != null) toneColors.container.copy(alpha = 0.65f) else mist.pillFill,
                contentColor = toneColors?.content ?: MaterialTheme.colorScheme.onSurface,
                disabledContainerColor = mist.pillFill.copy(alpha = 0.48f),
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
        // 只缩窄可见描边，不关闭 Material 的最小交互面积；大字体允许内容自然增高。
        modifier = modifier
            .kiyoriPressScale(interactionSource, enabled = enabled)
            .defaultMinSize(minWidth = 48.dp, minHeight = WEB_SESSION_DRAWER_ACTION_MIN_HEIGHT_DP.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun WebSessionSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    placeholder: String,
    tone: KiyoriSemanticTone,
    modifier: Modifier = Modifier,
) {
    WebSessionSearchFieldContent(
        value = value,
        onValueChange = onValueChange,
        onClear = onClear,
        placeholder = placeholder,
        modifier = modifier,
    )
}

@Composable
internal fun WebSessionSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    placeholder: String,
    tone: WebSessionBrowserMenuTone,
    modifier: Modifier = Modifier,
) {
    WebSessionSearchFieldContent(
        value = value,
        onValueChange = onValueChange,
        onClear = onClear,
        placeholder = placeholder,
        modifier = modifier,
    )
}

@Composable
private fun WebSessionSearchFieldContent(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    placeholder: String,
    modifier: Modifier,
) {
    KiyoriSearchField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = placeholder,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        },
        trailingIcon = {
            if (value.isNotBlank()) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
    )
}

@Composable
internal fun WebSessionFilterChip(
    label: String,
    selected: Boolean,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = tone.resolveColors()
    WebSessionFilterChipContent(
        label = label,
        selected = selected,
        iconColor = colors.content,
        borderTint = colors.icon,
        containerColor = colors.container,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun WebSessionFilterChip(
    label: String,
    selected: Boolean,
    tone: WebSessionBrowserMenuTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = tone.resolveColors()
    WebSessionFilterChipContent(
        label = label,
        selected = selected,
        iconColor = colors.content,
        borderTint = colors.icon,
        containerColor = colors.container,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun WebSessionFilterChipContent(
    label: String,
    selected: Boolean,
    iconColor: Color,
    borderTint: Color,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        targetValue = if (selected) containerColor else mist.pillFill,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "webSessionFilterChipFill",
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) iconColor else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "webSessionFilterChipText",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) borderTint.copy(alpha = 0.45f) else mist.pillHairline,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "webSessionFilterChipBorder",
    )
    // 外层保证 48dp 无障碍垂直触控区，内层呈现紧凑晨雾胶囊与按压缩放反馈。
    Box(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.pill)
                .selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .kiyoriPressScale(interaction)
                    .defaultMinSize(minHeight = 34.dp)
                    .clip(KiyoriUiShapes.pill)
                    .indication(interaction, ripple()),
            shape = KiyoriUiShapes.pill,
            color = fill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, borderColor),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Text(
                text = label,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
internal fun WebSessionSheetScaffold(
    title: String,
    subtitle: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val mist = kiyoriMistBackdropColors()
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(mist.sheetFallbackFill)
                .kiyoriMistBackdrop(mist, glow = false)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            navigationIcon?.invoke()
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
        content()
    }
}

@Composable
internal fun WebSessionSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
) {
    val colors = tone.resolveColors()
    WebSessionSectionLabelContent(
        text = text,
        color = colors.content,
        modifier = modifier,
    )
}

@Composable
internal fun WebSessionSectionLabel(
    text: String,
    tone: WebSessionBrowserMenuTone,
    modifier: Modifier = Modifier,
) {
    val colors = tone.resolveColors()
    WebSessionSectionLabelContent(
        text = text,
        color = colors.content,
        modifier = modifier,
    )
}

@Composable
private fun WebSessionSectionLabelContent(
    text: String,
    color: Color,
    modifier: Modifier,
) {
    Text(
        text = text,
        style = KiyoriTextStyles.eyebrow(MaterialTheme.typography.labelMedium),
        color = color,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
internal fun WebSessionItemCard(
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    highlightTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = highlightTone.resolveColors()
    WebSessionItemCardContent(
        onClick = onClick,
        highlighted = highlighted,
        highlightIconColor = colors.icon,
        highlightContainerColor = colors.container,
        modifier = modifier,
        content = content,
    )
}

@Composable
internal fun WebSessionItemCard(
    highlightTone: WebSessionBrowserMenuTone,
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = highlightTone.resolveColors()
    WebSessionItemCardContent(
        onClick = onClick,
        highlighted = highlighted,
        highlightIconColor = colors.icon,
        highlightContainerColor = colors.container,
        modifier = modifier,
        content = content,
    )
}

@Composable
private fun WebSessionItemCardContent(
    onClick: (() -> Unit)?,
    highlighted: Boolean,
    highlightIconColor: Color,
    highlightContainerColor: Color,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val shape = KiyoriUiShapes.card
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier
                            .kiyoriPressScale(interactionSource, enabled = true)
                            .clip(shape)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(),
                                onClick = onClick,
                            )
                    } else {
                        Modifier.clip(shape)
                    }
                )
                .then(
                    if (highlighted) {
                        Modifier
                    } else {
                        Modifier.kiyoriGlassCardEdge(cornerRadius = 14.dp, colors = mist)
                    }
                ),
        shape = shape,
        color =
            if (highlighted) {
                highlightContainerColor
            } else {
                mist.cardFill
            },
        contentColor = MaterialTheme.colorScheme.onSurface,
        border =
            if (highlighted) {
                BorderStroke(
                    width = KiyoriSurfaceTokens.outlineWidth,
                    color = highlightIconColor.copy(alpha = 0.40f),
                )
            } else {
                null
            },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        content()
    }
}

@Composable
internal fun WebSessionEmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
) {
    WebSessionEmptyStateContent(
        title = title,
        message = message,
        modifier = modifier,
        badge = {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 48.dp,
                iconSize = 24.dp,
                shape = CircleShape,
            )
        },
    )
}

@Composable
internal fun WebSessionEmptyState(
    icon: ImageVector,
    title: String,
    tone: WebSessionBrowserMenuTone,
    modifier: Modifier = Modifier,
    message: String? = null,
) {
    WebSessionEmptyStateContent(
        title = title,
        message = message,
        modifier = modifier,
        badge = {
            WebSessionBrowserMenuIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 48.dp,
                iconSize = 24.dp,
                shape = CircleShape,
            )
        },
    )
}

@Composable
private fun WebSessionEmptyStateContent(
    title: String,
    message: String?,
    modifier: Modifier,
    badge: @Composable () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.groupCard)
            .kiyoriGlassCardEdge(cornerRadius = 20.dp, colors = mist),
        shape = KiyoriUiShapes.groupCard,
        color = mist.cardFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        com.kiyori.ui.components.KiyoriStateMessage(
            title = title,
            description = message.orEmpty(),
            badge = badge,
        )
    }
}
