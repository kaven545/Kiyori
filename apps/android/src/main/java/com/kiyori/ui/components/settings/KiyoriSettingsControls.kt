package com.kiyori.ui.components.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriSwitch
import kotlin.math.abs

internal const val KIYORI_SETTINGS_ROW_MIN_HEIGHT_DP = 52
internal const val KIYORI_SETTINGS_ROW_TWO_LINE_MIN_HEIGHT_DP = 64
internal const val KIYORI_SETTINGS_ROW_COMPACT_MIN_HEIGHT_DP = 48
internal const val KIYORI_SETTINGS_ROW_COMPACT_TWO_LINE_MIN_HEIGHT_DP = 56
internal const val KIYORI_SETTINGS_SECTION_BOTTOM_SPACING_DP = 24
internal const val KIYORI_SETTINGS_SECTION_COMPACT_BOTTOM_SPACING_DP = 14
internal const val KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP = 10
internal const val KIYORI_SETTINGS_ROW_COMPACT_VERTICAL_PADDING_DP = 6
internal const val KIYORI_SETTINGS_ICON_SLOT_DP = 32
internal const val KIYORI_SETTINGS_ICON_GLYPH_DP = 18
internal const val KIYORI_SETTINGS_LINE_ICON_GLYPH_DP = 20

internal data class KiyoriSettingsDensityMetrics(
    val sectionBottomSpacingDp: Int,
    val rowVerticalPaddingDp: Int,
    val rowMinHeightDp: Int,
    val rowTwoLineMinHeightDp: Int,
)

internal fun resolveKiyoriSettingsDensityMetrics(compact: Boolean): KiyoriSettingsDensityMetrics =
    if (compact) {
        KiyoriSettingsDensityMetrics(
            sectionBottomSpacingDp = KIYORI_SETTINGS_SECTION_COMPACT_BOTTOM_SPACING_DP,
            rowVerticalPaddingDp = KIYORI_SETTINGS_ROW_COMPACT_VERTICAL_PADDING_DP,
            rowMinHeightDp = KIYORI_SETTINGS_ROW_COMPACT_MIN_HEIGHT_DP,
            rowTwoLineMinHeightDp = KIYORI_SETTINGS_ROW_COMPACT_TWO_LINE_MIN_HEIGHT_DP,
        )
    } else {
        KiyoriSettingsDensityMetrics(
            sectionBottomSpacingDp = KIYORI_SETTINGS_SECTION_BOTTOM_SPACING_DP,
            rowVerticalPaddingDp = KIYORI_SETTINGS_ROW_VERTICAL_PADDING_DP,
            rowMinHeightDp = KIYORI_SETTINGS_ROW_MIN_HEIGHT_DP,
            rowTwoLineMinHeightDp = KIYORI_SETTINGS_ROW_TWO_LINE_MIN_HEIGHT_DP,
        )
    }

@Composable
private fun rememberKiyoriSettingsDensityMetrics(): KiyoriSettingsDensityMetrics =
    resolveKiyoriSettingsDensityMetrics(
        compact = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true,
    )

/**
 * 全软件唯一的设置分组容器（对齐 dsh-Go SettingsSection 外置标题规范）：
 * 组标题外置在卡片上方，独立组距 24dp（紧凑模式 14dp），卡片 20dp 圆角、0dp 阴影 + 0.5dp 发丝描边 + 顶边高光，底部可选说明脚注。
 */
@Composable
internal fun KiyoriSettingsSection(
    title: String? = null,
    footer: String? = null,
    horizontalPadding: Dp = 16.dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val density = rememberKiyoriSettingsDensityMetrics()
    val textHorizontalPadding = horizontalPadding + 8.dp
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = density.sectionBottomSpacingDp.dp),
    ) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                color = colors.secondaryText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                modifier =
                    Modifier
                        .padding(
                            start = textHorizontalPadding,
                            end = textHorizontalPadding,
                            top = 6.dp,
                            bottom = 8.dp,
                        )
                        .semantics { heading() },
            )
        }
        KiyoriSettingsGroupCard(
            modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
            content = content,
        )
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                color = colors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
                modifier =
                    Modifier.padding(
                        start = textHorizontalPadding,
                        end = textHorizontalPadding,
                        top = 8.dp,
                    ),
            )
        }
    }
}

/** 统一 0.5dp 发丝行分隔线：有前导 32dp 图标槽时缩进至正文起点（60dp），无图标时缩进 16dp。 */
@Composable
internal fun KiyoriSettingsRowDivider(
    hasLeadingIcon: Boolean = false,
) {
    HorizontalDivider(
        modifier = Modifier.padding(start = if (hasLeadingIcon) 60.dp else 16.dp, end = 16.dp),
        color = kiyoriMistBackdropColors().rowDivider,
        thickness = KiyoriSurfaceTokens.outlineWidth,
    )
}

/** 二级设置页使用的 20dp 无圆底线性图标，居中于统一的 32dp 图标槽。 */
@Composable
internal fun KiyoriSettingsLineIcon(
    imageVector: ImageVector,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = LocalKiyoriSettingsColors.current
    val tint = if (danger) MaterialTheme.colorScheme.error else colors.secondaryText
    Box(
        modifier = Modifier.size(KIYORI_SETTINGS_ICON_SLOT_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = tint.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(KIYORI_SETTINGS_LINE_ICON_GLYPH_DP.dp),
        )
    }
}

/**
 * 全软件统一的设置导航/详情行：
 * - [tinted] = true 用于一级目录（32dp 圆底语义色徽章 + 18dp 图标）；
 * - [tinted] = false 用于二级详情（20dp 线性图标）；
 * - 大字体或超长右值自动下沉换行，保证主标题不被挤压。
 */
@Composable
internal fun KiyoriSettingsNavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    tinted: Boolean = false,
    value: String? = null,
    valueTone: KiyoriSemanticTone? = null,
    tabularValue: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    chevron: Boolean = true,
    highlighted: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val density = rememberKiyoriSettingsDensityMetrics()
    val reducedMotion = rememberKiyoriReducedMotion()
    val highlightColor by animateColorAsState(
        targetValue = if (highlighted) colors.accent.copy(alpha = 0.10f) else Color.Transparent,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "settings_nav_row_highlight",
    )
    val valueColor = when {
        valueTone == KiyoriSemanticTone.RED || danger -> MaterialTheme.colorScheme.error
        valueTone != null -> valueTone.resolveColors().icon
        else -> colors.secondaryText
    }
    val clickableMod = if (onClick != null) {
        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    val titleStyle = MaterialTheme.typography.bodyLarge
    val valueStyle =
        if (tabularValue) {
            KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium)
        } else {
            MaterialTheme.typography.bodyMedium
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(highlightColor)
                .heightIn(
                    min =
                        if (!subtitle.isNullOrBlank()) {
                            density.rowTwoLineMinHeightDp.dp
                        } else {
                            density.rowMinHeightDp.dp
                        },
                )
                .alpha(if (enabled) 1f else 0.42f)
                .then(clickableMod)
                .padding(horizontal = 16.dp, vertical = density.rowVerticalPaddingDp.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            if (tinted) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = if (danger) KiyoriSemanticTone.RED else iconTone,
                    contentDescription = null,
                    containerSize = KIYORI_SETTINGS_ICON_SLOT_DP.dp,
                    iconSize = KIYORI_SETTINGS_ICON_GLYPH_DP.dp,
                    shape = CircleShape,
                    enabled = enabled,
                    toneIsAuthoritative = danger,
                    isSafetyStatus = danger,
                )
            } else {
                KiyoriSettingsLineIcon(imageVector = icon, danger = danger, enabled = enabled)
            }
            Spacer(Modifier.width(12.dp))
        }

        SettingsLabelValue(
            value = value,
            valueStyle = valueStyle,
            valueColor = valueColor,
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title,
                style = titleStyle,
                fontWeight = FontWeight.Normal,
                color = if (danger) MaterialTheme.colorScheme.error else colors.primaryText,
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

/** 统一只读键值行：用于引擎/诊断/版本/路径等只读信息展示，按真实文本测量宽度自动折行。 */
@Composable
internal fun KiyoriSettingsInfoRow(
    label: String,
    value: String,
    mono: Boolean = false,
    tabular: Boolean = false,
    valueTone: KiyoriSemanticTone? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val density = rememberKiyoriSettingsDensityMetrics()
    val labelStyle = MaterialTheme.typography.bodyMedium
    val baseValueStyle = MaterialTheme.typography.bodyMedium
    val valueStyle = when {
        mono -> KiyoriTextStyles.mono(baseValueStyle)
        tabular -> KiyoriTextStyles.tabular(baseValueStyle)
        else -> baseValueStyle
    }
    val valueColor = when (valueTone) {
        null -> colors.primaryText
        KiyoriSemanticTone.RED -> MaterialTheme.colorScheme.error
        else -> valueTone.resolveColors().icon
    }

    SettingsLabelValue(
        value = value,
        valueStyle = valueStyle.copy(fontWeight = FontWeight.Medium),
        valueColor = valueColor,
        modifier = modifier.fillMaxWidth()
            .heightIn(min = density.rowMinHeightDp.dp)
            .padding(horizontal = 16.dp, vertical = density.rowVerticalPaddingDp.dp),
        valueFraction = 0.55f,
    ) {
        Text(label, style = labelStyle, color = colors.secondaryText)
    }
}

// Row 先测量真实的图标与尾部控件。只在剩余宽度中决定值的位置，避免预估开关宽度或截断路径。
@Composable
private fun SettingsLabelValue(
    value: String?,
    valueStyle: androidx.compose.ui.text.TextStyle,
    valueColor: Color,
    modifier: Modifier,
    valueFraction: Float = 0.45f,
    label: @Composable () -> Unit,
) {
    if (value.isNullOrBlank()) {
        Column(modifier) { label() }
        return
    }
    val density = rememberKiyoriSettingsDensityMetrics()
    val stackedMinContentDp = density.rowTwoLineMinHeightDp - (density.rowVerticalPaddingDp * 2)
    Layout(
        modifier = modifier,
        content = {
            Column { label() }
            Text(value, style = valueStyle, color = valueColor)
        },
    ) { (key, detail), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 12.dp.roundToPx()
        val detailWidth = detail.maxIntrinsicWidth(Constraints.Infinity)
        val stacked = '\n' in value ||
            detailWidth > loose.maxWidth * valueFraction ||
            key.maxIntrinsicWidth(Constraints.Infinity) + gap >
                loose.maxWidth - detailWidth
        val end = detail.measure(loose)
        val start = key.measure(
            if (stacked) loose else loose.copy(maxWidth = (loose.maxWidth - end.width - gap).coerceAtLeast(0)),
        )
        val separation = 2.dp.roundToPx()
        val contentHeight = if (stacked) start.height + separation + end.height else maxOf(start.height, end.height)
        val minHeight = if (stacked) stackedMinContentDp.dp.roundToPx() else 0
        val height = maxOf(contentHeight, minHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else
            maxOf(constraints.minWidth, if (stacked) maxOf(start.width, end.width) else start.width + gap + end.width)
        layout(width, height) {
            if (stacked) {
                val top = (height - contentHeight) / 2
                start.placeRelative(0, top)
                end.placeRelative(0, top + start.height + separation)
            } else {
                start.placeRelative(0, (height - start.height) / 2)
                end.placeRelative(width - end.width, (height - end.height) / 2)
            }
        }
    }
}

/**
 * 统一页首状态摘要卡（Mist & Slate 规范）：替代各设置页手绘的彩色大卡，
 * 承载运行态/策略态/连接态的图标、标题、状态胶囊、可选进度条与下方补充槽。
 */
@Composable
internal fun KiyoriSettingsStatusBanner(
    title: String,
    subtitle: String? = null,
    statusText: String? = null,
    tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    icon: ImageVector? = null,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = LocalKiyoriSettingsColors.current
    val toneColors = tone.resolveColors()
    KiyoriSettingsGroupCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                icon?.let {
                    KiyoriSemanticIconBadge(
                        imageVector = it,
                        tone = tone,
                        contentDescription = null,
                        containerSize = 40.dp,
                        iconSize = 22.dp,
                        shape = CircleShape,
                        toneIsAuthoritative = true,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
                if (!statusText.isNullOrBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = toneColors.container,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, toneColors.icon.copy(alpha = 0.25f)),
                    ) {
                        Text(
                            text = statusText,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                            fontWeight = FontWeight.SemiBold,
                            color = toneColors.icon,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            extraContent?.invoke(this)
        }
    }
}

/** 统一分组卡内可折叠行：用于收纳高级参数、诊断检查与网络路径，遵守减速动效。 */
@Composable
internal fun KiyoriSettingsExpandableRow(
    title: String,
    summary: String? = null,
    summaryTone: KiyoriSemanticTone? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    expandContentDescription: String = "展开详情",
    collapseContentDescription: String = "收起详情",
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val density = rememberKiyoriSettingsDensityMetrics()
    val summaryColor = when (summaryTone) {
        null -> colors.secondaryText
        KiyoriSemanticTone.RED -> MaterialTheme.colorScheme.error
        else -> summaryTone.resolveColors().icon
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = density.rowMinHeightDp.dp)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = density.rowVerticalPaddingDp.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
                modifier = Modifier.weight(1f),
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge),
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) collapseContentDescription else expandContentDescription,
                tint = colors.secondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
        val reducedMotion = rememberKiyoriReducedMotion()
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(KiyoriMotion.collapseEffectsSpec(reducedMotion)) +
                expandVertically(KiyoriMotion.collapseEffectsSpec(reducedMotion)),
            exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                shrinkVertically(KiyoriMotion.collapseEffectsSpec(reducedMotion)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun kiyoriSettingsOutlinedTextFieldColors() =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = LocalKiyoriSettingsColors.current.pageBackground,
        unfocusedContainerColor = LocalKiyoriSettingsColors.current.pageBackground,
        focusedBorderColor = LocalKiyoriSettingsColors.current.accent,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = LocalKiyoriSettingsColors.current.accent,
        unfocusedLabelColor = LocalKiyoriSettingsColors.current.secondaryText,
        cursorColor = LocalKiyoriSettingsColors.current.accent,
    )

@Composable
internal fun kiyoriSettingsSwitchColors() =
    SwitchDefaults.colors(
        checkedThumbColor = LocalKiyoriSettingsColors.current.accentContent,
        checkedTrackColor = LocalKiyoriSettingsColors.current.accent,
        uncheckedThumbColor = LocalKiyoriSettingsColors.current.cardBackground,
        uncheckedTrackColor = LocalKiyoriSettingsColors.current.disabledTrack,
        uncheckedBorderColor = Color.Transparent,
    )

@Composable
internal fun KiyoriSettingsSwitchRow(
    title: String,
    description: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val density = rememberKiyoriSettingsDensityMetrics()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = density.rowMinHeightDp.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(horizontal = 16.dp, vertical = density.rowVerticalPaddingDp.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Normal,
                color = colors.primaryText,
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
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
        )
    }
}

/**
 * 统一的滑块配置行：拖动只更新本地预览草稿，松手时再持久化；外部重置时自动同步。
 */
@Composable
internal fun KiyoriSettingsSliderRow(
    title: String,
    description: String = "",
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    steps: Int = 0,
    enabled: Boolean = true,
    defaultValue: Float? = null,
    onReset: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val density = rememberKiyoriSettingsDensityMetrics()
    val latestValue by rememberUpdatedState(value)
    val latestRange by rememberUpdatedState(valueRange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val canReset =
        defaultValue != null &&
            onReset != null &&
            enabled &&
            abs(value - defaultValue) > 0.005f

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.45f)
                .padding(horizontal = 16.dp, vertical = density.rowVerticalPaddingDp.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = colors.primaryText,
                )
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = colors.accent.copy(alpha = 0.12f),
                ) {
                    Text(
                        text = valueLabel,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (canReset) {
                    IconButton(
                        onClick = { onReset?.invoke() },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = stringResource(R.string.reset_to_default),
                            tint = colors.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        KiyoriSlider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = {
                val finalValue = latestValue.coerceIn(latestRange.start, latestRange.endInclusive)
                latestOnFinished(finalValue)
            },
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            accentColor = colors.accent,
            inactiveTrackColor = colors.disabledTrack,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 静止下沉半透明胶囊搜索入口（严格对齐 dsh-Go SearchCapsuleButton）：
 * 无描边、48dp 最小触控高度、44dp 前导图标槽 + 4dp 间距 + 44dp 尾部预留清除槽，
 * 激活真实搜索输入框时图标与提示文本完全同轴不跳位。
 */
@Composable
internal fun KiyoriSearchCapsuleButton(
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = CircleShape,
        color = mistColors.sunkenFill,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(44.dp).heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(44.dp))
        }
    }
}
