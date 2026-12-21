package com.kiyori.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import kotlin.math.abs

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
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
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
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = kiyoriSettingsSwitchColors(),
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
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
                        style = MaterialTheme.typography.labelMedium,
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
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = {
                val finalValue = latestValue.coerceIn(latestRange.start, latestRange.endInclusive)
                latestOnFinished(finalValue)
            },
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            colors =
                SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = colors.disabledTrack,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
