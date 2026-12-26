package com.kiyori.feature.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow as SharedKiyoriSettingsChoiceChipsRow
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsSectionCard as SharedKiyoriSettingsSectionCard
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsSectionDivider as SharedKiyoriSettingsSectionDivider

/**
 * 统一到 Mist & Slate 外置分组标题规范的卡片容器：
 * 组标题外置在 20dp 磨砂玻璃卡片上方，保留可选副标题、右侧操作与底部脚注。
 */
@Composable
internal fun KiyoriSettingsSectionCard(
    title: String = "",
    subtitle: String = "",
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    trailingHeader: (@Composable () -> Unit)? = null,
    footerNote: String = "",
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = SharedKiyoriSettingsSectionCard(
    title = title,
    subtitle = subtitle,
    icon = icon,
    iconTone = iconTone,
    trailingHeader = trailingHeader,
    footerNote = footerNote,
    modifier = modifier,
    content = content,
)

@Composable
internal fun KiyoriSettingsSectionDivider(
    insetStart: Boolean = true,
) = SharedKiyoriSettingsSectionDivider(insetStart = insetStart)

@Composable
internal fun KiyoriSettingsRadioRow(
    title: String,
    subtitle: String = "",
    selected: Boolean,
    onClick: () -> Unit,
    previewFontFamily: FontFamily? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .selectable(
                    selected = selected,
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style =
                    if (previewFontFamily != null) {
                        MaterialTheme.typography.bodyLarge.copy(fontFamily = previewFontFamily)
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) colors.accent else colors.primaryText,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> KiyoriSettingsChoiceChipsRow(
    title: String,
    description: String = "",
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) = SharedKiyoriSettingsChoiceChipsRow(
    title = title,
    description = description,
    options = options,
    selected = selected,
    onSelect = onSelect,
    enabled = enabled,
    modifier = modifier,
)

@Composable
internal fun KiyoriSettingsColorChip(
    title: String,
    color: Color,
    isCustom: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onReset: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier =
            modifier
                .alpha(if (enabled) 1f else 0.45f)
                .clip(KiyoriUiShapes.control)
                .clickable(enabled = enabled, onClick = onClick),
        shape = KiyoriUiShapes.control,
        color = mistColors.sunkenFill,
        border = BorderStroke(
            KiyoriSurfaceTokens.outlineWidth,
            if (isCustom) colors.accent.copy(alpha = 0.45f) else mistColors.cardHairline,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(1.5.dp, colors.divider, CircleShape),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isCustom) stringResource(R.string.theme_color_custom) else stringResource(R.string.theme_color_default),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCustom) colors.accent else colors.secondaryText,
                )
            }
            if (isCustom && onReset != null && enabled) {
                IconButton(
                    onClick = onReset,
                    modifier = Modifier.size(40.dp),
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
}
