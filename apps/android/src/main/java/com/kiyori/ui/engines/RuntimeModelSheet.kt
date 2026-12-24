package com.kiyori.ui.engines

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRowIconKind
import com.kiyori.capability.engines.RuntimeProfiles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriRuntimePillItem
import com.kiyori.ui.components.KiyoriRuntimePillStrip
import com.kiyori.ui.components.toSemanticTone
import com.kiyori.design.theme.resolveColors

/**
 * Shared Material 3 building blocks for the unified Model & Runtime Bottom Sheet:
 * - Horizontally scrollable semantic pill strip ("Kiyori / Codex / Antigravity / DSH")
 *   consistent with the left history drawer and extensions filter bar
 * - Unified section card container ([RuntimeSectionCard]) ensuring all four runtimes share
 *   identical modern card geometry, spacing, header rhythm, and visual polish
 * - Clean 60dp+ model rows with semantic accent tinting, icon badge, subtitle, and checkmark
 * - Inline subpage chrome retained for explicit high-cost / carry-summary confirmations
 */

@Composable
internal fun RuntimeBrowseTabRow(
    tabs: List<Pair<EngineId, String>>,
    browseEngine: EngineId,
    activeEngine: EngineId,
    onSelectBrowseTab: (EngineId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = remember(tabs, activeEngine) {
        tabs.map { (engineId, label) ->
            val profile = RuntimeProfiles.forEngine(engineId)
            val isActive = engineId == activeEngine
            KiyoriRuntimePillItem(
                id = engineId.value,
                label = label,
                accent = profile.badgeAccent,
                isActiveIndicator = isActive,
                contentDescription = buildString {
                    append(label)
                    if (isActive) append("，当前对话使用中")
                },
            )
        }
    }
    KiyoriRuntimePillStrip(
        items = items,
        selectedId = browseEngine.value,
        onSelect = { id ->
            tabs.firstOrNull { it.first.value == id }?.first?.let(onSelectBrowseTab)
        },
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
        modifier = modifier,
    )
}

/**
 * Unified modern Material 3 section card shared across Kiyori, Codex, Antigravity, and DSH
 * inside the Model & Runtime bottom drawer.
 */
@Composable
internal fun RuntimeSectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    badgeText: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            maxLines = 1,
                        )
                    }
                }
                trailingAction?.invoke()
            }
            content()
        }
    }
}

@Composable
internal fun RuntimeContextSummaryBar(
    summaryText: String,
    activeEngineBadge: String?,
    trailingActionLabel: String? = null,
    onTrailingAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!activeEngineBadge.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = activeEngineBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            if (!trailingActionLabel.isNullOrBlank() && onTrailingAction != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = trailingActionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(KiyoriUiShapes.small)
                        .clickable(onClick = onTrailingAction)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
internal fun RuntimeWarningBanner(
    text: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val container = if (isError) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    }
    val content = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = KiyoriUiShapes.control,
        color = container,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp).padding(top = 1.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = content,
            )
        }
    }
}

@Composable
internal fun UnifiedModelRowItem(
    title: String,
    subtitle: String,
    iconKind: ModelRowIconKind,
    selected: Boolean,
    enabled: Boolean,
    unavailableReason: String? = null,
    engineId: EngineId? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentColors = engineId?.let { RuntimeProfiles.forEngine(it).badgeAccent.toSemanticTone().resolveColors() }
    val primaryTint = accentColors?.icon ?: MaterialTheme.colorScheme.primary
    val containerColor = when {
        selected && accentColors != null -> accentColors.container.copy(alpha = 0.72f)
        selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        selected -> primaryTint.copy(alpha = 0.48f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
    }
    val badgeBg = if (selected) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val iconTint = when {
        iconKind == ModelRowIconKind.WARNING || unavailableReason != null -> MaterialTheme.colorScheme.error
        selected -> primaryTint
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val a11yText = buildString {
        append(title).append("，").append(subtitle)
        if (selected) append("，已选中")
        if (!unavailableReason.isNullOrBlank()) append("，不可用：").append(unavailableReason)
    }

    Surface(
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(if (selected) 1.dp else 0.65.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = a11yText
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconForKind(iconKind),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (enabled) {
                        if (selected) primaryTint else MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = unavailableReason ?: subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (unavailableReason != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = when {
                    selected -> Icons.Outlined.Check
                    !enabled -> Icons.Outlined.Lock
                    else -> Icons.AutoMirrored.Outlined.KeyboardArrowRight
                },
                contentDescription = null,
                tint = if (selected) primaryTint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
                modifier = Modifier.size(if (!enabled && !selected) 16.dp else 19.dp),
            )
        }
    }
}

/**
 * Single-layer inline confirmation / carry-summary review panel inside the Model & Runtime sheet.
 */
@Composable
internal fun InlinePickerReviewSubpage(
    title: String,
    details: List<Pair<String, String>>,
    bodyText: String,
    primaryLabel: String,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                details.forEach { (k, v) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = v,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }
            }

            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text("取消")
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(primaryLabel)
                }
            }
        }
    }
}

private fun iconForKind(kind: ModelRowIconKind): ImageVector = when (kind) {
    ModelRowIconKind.CLOUD -> Icons.Outlined.Cloud
    ModelRowIconKind.SPARK -> Icons.Outlined.AutoAwesome
    ModelRowIconKind.DEVICE -> Icons.Outlined.Smartphone
    ModelRowIconKind.CODE -> Icons.Outlined.Code
    ModelRowIconKind.HOST -> Icons.Outlined.Hub
    ModelRowIconKind.WARNING -> Icons.Outlined.WarningAmber
}
