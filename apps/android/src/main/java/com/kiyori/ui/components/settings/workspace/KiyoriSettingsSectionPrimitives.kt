package com.kiyori.ui.components.settings.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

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
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(modifier = modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        if (title.isNotBlank() || subtitle.isNotBlank() || trailingHeader != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.secondaryText,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                trailingHeader?.invoke()
            }
        }
        KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth(), content = content)
        if (footerNote.isNotBlank()) {
            Text(
                text = footerNote,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
internal fun KiyoriSettingsSectionDivider(
    insetStart: Boolean = true,
) {
    HorizontalDivider(
        modifier = if (insetStart) Modifier.padding(start = 16.dp, end = 16.dp) else Modifier,
        color = kiyoriMistBackdropColors().rowDivider,
        thickness = KiyoriSurfaceTokens.outlineWidth,
    )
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
) {
    val colors = LocalKiyoriSettingsColors.current
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.45f)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column {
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
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                KiyoriCapsuleChip(
                    label = label,
                    selected = isSelected,
                    enabled = enabled,
                    onClick = { if (enabled) onSelect(value) },
                )
            }
        }
    }
}
