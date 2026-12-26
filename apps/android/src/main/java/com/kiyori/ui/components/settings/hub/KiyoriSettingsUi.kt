package com.kiyori.ui.components.settings.hub

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriFeedbackContour
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.settings.KiyoriSearchCapsuleButton
import com.kiyori.ui.components.settings.KiyoriSettingsLineIcon
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection

internal const val KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP = 10
internal const val KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP = 48
internal const val KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP = 10
internal const val KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP = 21
internal const val KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP = 12
internal const val KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP = 18

internal enum class KiyoriSettingsRowKind {
    NAVIGATION,
    TOGGLE,
}

internal data class KiyoriSettingsSelectionOption(
    val label: String,
    val description: String? = null,
    val selected: Boolean,
    val onSelect: () -> Unit,
)

internal data class KiyoriSettingsSelection(
    val title: String,
    val currentValue: String,
    val options: List<KiyoriSettingsSelectionOption>,
)

@Composable
internal fun KiyoriSettingsGroupSection(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    KiyoriSettingsSection(
        title = title.ifBlank { null },
        footer = description.ifBlank { null },
        modifier = modifier,
        content = content,
    )
}

@Composable
internal fun KiyoriSettingsRow(
    title: String,
    description: String,
    kind: KiyoriSettingsRowKind,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    value: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val compactDensity = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true
    val rowVerticalPadding = if (compactDensity) 6.dp else KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp
    val interactionSource = remember { MutableInteractionSource() }
    val interaction = when (kind) {
        KiyoriSettingsRowKind.NAVIGATION -> Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        )
        KiyoriSettingsRowKind.TOGGLE -> Modifier.toggleable(
            value = checked,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { onClick() },
        )
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .alpha(if (enabled) 1f else 0.42f)
                .then(interaction)
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = rowVerticalPadding,
                    bottom = rowVerticalPadding,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            KiyoriSemanticIconBadge(it, iconTone, contentDescription = null,
                containerSize = 32.dp, iconSize = 20.dp, shape = CircleShape, toneIsAuthoritative = false)
            Spacer(Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Normal,
                color = colors.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                // 重要依赖与风险说明允许随字体自然增高，不为紧凑而截断。
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        when (kind) {
            KiyoriSettingsRowKind.NAVIGATION -> {
                value?.let { currentValue ->
                    Text(
                        text = currentValue,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 12.dp).widthIn(max = 148.dp),
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(18.dp),
                )
            }
            KiyoriSettingsRowKind.TOGGLE ->
                KiyoriSwitch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    accentColor = colors.accent,
                    modifier = Modifier.padding(start = 12.dp),
                )
        }
    }
}

@Composable
internal fun KiyoriSettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp),
        color = kiyoriMistBackdropColors().rowDivider,
        thickness = KiyoriSurfaceTokens.outlineWidth,
    )
}

/**
 * 标准动作 / 危险操作设置行：统一替代卡片内散装 FlowRow 按钮，支持行内加载态与红色危险操作语义。
 */
@Composable
internal fun KiyoriSettingsActionRow(
    title: String,
    description: String = "",
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    trailingText: String? = null,
    destructive: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val compactDensity = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true
    val rowVerticalPadding = if (compactDensity) 6.dp else KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP.dp
    val effectiveTone = if (destructive) KiyoriSemanticTone.RED else iconTone
    val titleColor = if (destructive) MaterialTheme.colorScheme.error else colors.primaryText
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled && !loading) 1f else 0.45f)
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = rowVerticalPadding,
                bottom = rowVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            KiyoriSemanticIconBadge(
                imageVector = it,
                tone = effectiveTone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 20.dp,
                toneIsAuthoritative = destructive,
                isSafetyStatus = destructive,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        when {
            loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.padding(start = 12.dp).size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
            !trailingText.isNullOrBlank() -> {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (destructive) MaterialTheme.colorScheme.error else colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            !destructive -> {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.mutedIcon,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun KiyoriSettingsSelectionSheet(
    selection: KiyoriSettingsSelection,
    onDismiss: () -> Unit,
    onSelect: (KiyoriSettingsSelectionOption) -> Unit,
    searchable: Boolean = false,
) {
    // Selection sheets are also opened from extension surfaces that are outside the Settings
    // route. Establish the settings palette at the component boundary so those callers cannot
    // read the strict CompositionLocal default and crash during the first frame.
    KiyoriSettingsTheme {
        KiyoriSettingsSelectionSheetContent(
            selection = selection,
            onDismiss = onDismiss,
            onSelect = onSelect,
            searchable = searchable,
        )
    }
}

@Composable
private fun KiyoriSettingsSelectionSheetContent(
    selection: KiyoriSettingsSelection,
    onDismiss: () -> Unit,
    onSelect: (KiyoriSettingsSelectionOption) -> Unit,
    searchable: Boolean,
) {
    val colors = LocalKiyoriSettingsColors.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var searchQuery by remember(selection.title) { mutableStateOf("") }
    val visibleOptions =
        if (!searchable || searchQuery.isBlank()) {
            selection.options
        } else {
            val query = searchQuery.trim().lowercase()
            selection.options.filter { option ->
                option.label.lowercase().contains(query) ||
                    option.description?.lowercase()?.contains(query) == true
            }
        }
    val adaptivePartialFraction =
        if (searchable) {
            null
        } else {
            val hasDescriptions = selection.options.any { !it.description.isNullOrBlank() }
            when (selection.options.size) {
                0, 1, 2 -> if (hasDescriptions) 0.44f else 0.38f
                3 -> if (hasDescriptions) 0.52f else 0.44f
                4 -> if (hasDescriptions) 0.58f else 0.50f
                else -> null
            }
        }
    val mist = kiyoriMistBackdropColors()
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = adaptivePartialFraction,
    ) { dismissDrawer ->
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            Text(
                text = selection.title,
                color = colors.primaryText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
            )
            Text(
                text = "当前：${selection.currentValue}",
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
            if (searchable) {
                KiyoriSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = "搜索名称",
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon =
                        if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                                }
                            }
                        } else {
                            null
                        },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(color = mist.chromeHairline, thickness = KiyoriSurfaceTokens.outlineWidth)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                itemsIndexed(visibleOptions) { index, option ->
                    val optionShape = when {
                        visibleOptions.size == 1 -> KiyoriUiShapes.groupCard
                        index == 0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                        index == visibleOptions.lastIndex -> RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                        else -> RectangleShape
                    }
                    val optionBackground by animateColorAsState(
                        targetValue =
                            if (option.selected) colors.accent.copy(alpha = 0.09f)
                            else Color.Transparent,
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "settingsOptionBg",
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = optionShape,
                        color = mist.cardFill,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = KIYORI_SETTINGS_SELECTION_OPTION_MIN_HEIGHT_DP.dp)
                                        .background(optionBackground)
                                        .selectable(selected = option.selected, role = Role.RadioButton) {
                                            onSelect(option)
                                            dismissDrawer()
                                        }
                                        .padding(
                                            horizontal = 16.dp,
                                            vertical =
                                                KIYORI_SETTINGS_SELECTION_OPTION_VERTICAL_PADDING_DP.dp,
                                        ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
                                    Text(
                                        text = option.label,
                                        color = if (option.selected) colors.accent else colors.primaryText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight =
                                            if (option.selected) FontWeight.SemiBold
                                            else FontWeight.Medium,
                                    )
                                    option.description?.let { description ->
                                        Text(
                                            text = description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }
                                }
                                if (option.selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier =
                                            Modifier.size(
                                                KIYORI_SETTINGS_SELECTION_CHECK_ICON_SIZE_DP.dp,
                                            ),
                                    )
                                }
                            }
                            if (index != visibleOptions.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = mist.rowDivider,
                                    thickness = KiyoriSurfaceTokens.outlineWidth,
                                )
                            }
                        }
                    }
                }
                if (visibleOptions.isEmpty()) {
                    item {
                        KiyoriStateMessage(
                            title = "没有匹配项",
                            icon = Icons.Outlined.Search,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(mist.chromeFill.copy(alpha = 0.72f)),
            ) {
                HorizontalDivider(color = mist.chromeHairline, thickness = KiyoriSurfaceTokens.outlineWidth)
                Text(
                    text = "取消",
                    color = colors.secondaryText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(onClick = dismissDrawer)
                            .padding(
                                vertical =
                                    KIYORI_SETTINGS_SELECTION_CANCEL_VERTICAL_PADDING_DP.dp,
                            ),
                )
            }
        }
    }
}

internal const val KIYORI_HUB_ROW_MIN_HEIGHT_DP = 52
internal const val KIYORI_HUB_ROW_TWO_LINE_MIN_HEIGHT_DP = 64
internal const val KIYORI_HUB_ICON_SLOT_DP = 32
internal const val KIYORI_HUB_ICON_GLYPH_DP = 18
internal const val KIYORI_HUB_LINE_ICON_GLYPH_DP = 20

/**
 * DSH Go 风格的设置分组容器：直接委托给唯一真源 [KiyoriSettingsSection]。
 */
@Composable
internal fun KiyoriHubSettingsSection(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    KiyoriSettingsSection(
        title = title,
        footer = footer,
        modifier = modifier,
        content = content,
    )
}

/**
 * 二级设置页使用的 20dp 无圆底线性图标：委托给唯一真源 [KiyoriSettingsLineIcon]。
 */
@Composable
internal fun KiyoriHubLineIcon(
    imageVector: ImageVector,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    KiyoriSettingsLineIcon(
        imageVector = imageVector,
        danger = danger,
        enabled = enabled,
    )
}

/**
 * DSH Go 风格目录/详情导航行：默认委托给唯一真源 [KiyoriSettingsNavRow]；
 * 当传入原色品牌图标槽 [leadingContent] 或分组轮廓 [contour] 时，保留原色呈现与严格圆角裁切反馈。
 */
@Composable
internal fun KiyoriHubSettingsRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    tinted: Boolean = true,
    value: String? = null,
    valueTone: KiyoriSemanticTone? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    chevron: Boolean = true,
    highlighted: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null,
    contour: KiyoriFeedbackContour? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    if (leadingContent == null) {
        val clippedModifier = if (contour != null) modifier.clip(contour.toShape()) else modifier
        KiyoriSettingsNavRow(
            title = title,
            subtitle = subtitle,
            icon = icon,
            iconTone = iconTone,
            tinted = tinted,
            value = value,
            valueTone = valueTone,
            danger = danger,
            enabled = enabled,
            chevron = chevron,
            highlighted = highlighted,
            trailing = trailing,
            onClick = onClick,
            modifier = clippedModifier,
        )
        return
    }

    val colors = LocalKiyoriSettingsColors.current
    val compactDensity = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true
    val rowVerticalPadding = if (compactDensity) 6.dp else 10.dp
    val reducedMotion = rememberKiyoriReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val highlightColor by animateColorAsState(
        targetValue = if (highlighted) colors.accent.copy(alpha = 0.10f) else Color.Transparent,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "hub_brand_row_highlight",
    )
    val valueColor = when {
        valueTone == KiyoriSemanticTone.RED || danger -> MaterialTheme.colorScheme.error
        valueTone != null -> valueTone.resolveColors().icon
        else -> colors.secondaryText
    }
    val clipModifier = if (contour != null) Modifier.clip(contour.toShape()) else Modifier
    val clickModifier = if (onClick != null) {
        Modifier
            .kiyoriPressableScale(
                interactionSource = interactionSource,
                enabled = enabled,
                inScrollable = true,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clipModifier)
            .background(highlightColor)
            .heightIn(
                min = if (!subtitle.isNullOrBlank()) {
                    if (compactDensity) 56.dp else KIYORI_HUB_ROW_TWO_LINE_MIN_HEIGHT_DP.dp
                } else {
                    if (compactDensity) 48.dp else KIYORI_HUB_ROW_MIN_HEIGHT_DP.dp
                },
            )
            .alpha(if (enabled) 1f else 0.42f)
            .then(clickModifier)
            .padding(horizontal = 16.dp, vertical = rowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(KIYORI_HUB_ICON_SLOT_DP.dp),
            contentAlignment = Alignment.Center,
        ) {
            leadingContent()
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Normal,
                color = if (danger) MaterialTheme.colorScheme.error else colors.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 12.dp).widthIn(max = 156.dp),
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        } else if (chevron && onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.mutedIcon,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * 整行可切换的开关行：遵循无障碍 Role.Switch，使用单一 InteractionSource 与 [KiyoriSwitch]，
 * 杜绝整行与开关的双重水波纹叠加。
 */
@Composable
internal fun KiyoriHubSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    tinted: Boolean = false,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    contour: KiyoriFeedbackContour? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val compactDensity = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true
    val rowVerticalPadding = if (compactDensity) 6.dp else 10.dp
    val reducedMotion = rememberKiyoriReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val highlightColor by animateColorAsState(
        targetValue = if (highlighted) colors.accent.copy(alpha = 0.10f) else Color.Transparent,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "hub_switch_highlight",
    )
    val clipModifier = if (contour != null) Modifier.clip(contour.toShape()) else Modifier
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clipModifier)
            .background(highlightColor)
            .heightIn(
                min = if (subtitle.isNullOrBlank()) {
                    if (compactDensity) 48.dp else KIYORI_HUB_ROW_MIN_HEIGHT_DP.dp
                } else {
                    if (compactDensity) 56.dp else KIYORI_HUB_ROW_TWO_LINE_MIN_HEIGHT_DP.dp
                },
            )
            .alpha(if (enabled) 1f else 0.42f)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = rowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            if (tinted) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = iconTone,
                    contentDescription = null,
                    containerSize = KIYORI_HUB_ICON_SLOT_DP.dp,
                    iconSize = KIYORI_HUB_ICON_GLYPH_DP.dp,
                    shape = CircleShape,
                    enabled = enabled,
                    toneIsAuthoritative = false,
                )
            } else {
                KiyoriHubLineIcon(imageVector = icon, enabled = enabled)
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        KiyoriSwitch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            accentColor = colors.accent,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** 与标题起边对齐的结构分割线：委托给唯一真源 [KiyoriSettingsRowDivider]。 */
@Composable
internal fun KiyoriHubRowDivider(hasLeadingIcon: Boolean = true) {
    KiyoriSettingsRowDivider(hasLeadingIcon = hasLeadingIcon)
}

/** 静止下沉半透明胶囊搜索入口（对标 dsh-Go SearchCapsuleButton），委托给唯一真源 [KiyoriSearchCapsuleButton]。 */
@Composable
internal fun KiyoriHubSearchCapsule(
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriSearchCapsuleButton(
        placeholder = placeholder,
        onClick = onClick,
        modifier = modifier,
    )
}
