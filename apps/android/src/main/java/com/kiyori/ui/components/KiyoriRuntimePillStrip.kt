package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.RuntimeBadgeAccent
import com.kiyori.capability.engines.RuntimeProfiles
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors

internal data class KiyoriRuntimePillItem(
    val id: String,
    val label: String,
    val accent: RuntimeBadgeAccent? = null,
    val count: Int? = null,
    val isActiveIndicator: Boolean = false,
    val contentDescription: String? = null,
)

internal fun RuntimeBadgeAccent.toSemanticTone(): KiyoriSemanticTone = when (this) {
    RuntimeBadgeAccent.BLUE -> KiyoriSemanticTone.BLUE
    RuntimeBadgeAccent.GREEN -> KiyoriSemanticTone.GREEN
    RuntimeBadgeAccent.PURPLE -> KiyoriSemanticTone.PURPLE
    RuntimeBadgeAccent.CYAN -> KiyoriSemanticTone.CYAN
    RuntimeBadgeAccent.NEUTRAL -> KiyoriSemanticTone.BLUE
}

/**
 * Shared horizontally scrollable semantic pill selector strip used across:
 * - Extensions -> Plugins engine ownership filter ("全部 / Kiyori / Codex / Antigravity / DSH")
 * - Model & Runtime bottom drawer ("Kiyori / Codex / Antigravity / DSH")
 *
 * Guarantees >= 48dp touch height, semantic runtime accent alignment with [RuntimeProfiles],
 * active-runtime status dot distinction, and clean pill geometry.
 */
@Composable
internal fun KiyoriRuntimePillStrip(
    items: List<KiyoriRuntimePillItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .selectableGroup()
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val isSelected = item.id == selectedId
            val semantic = item.accent?.let { it.toSemanticTone().resolveColors() }
            val containerColor = when {
                isSelected && semantic != null -> semantic.container
                isSelected -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
            val contentColor = when {
                isSelected && semantic != null -> semantic.content
                isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val borderColor = when {
                isSelected && semantic != null -> semantic.icon.copy(alpha = 0.55f)
                isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            }
            val dotColor = semantic?.icon ?: MaterialTheme.colorScheme.primary
            val a11yLabel = item.contentDescription ?: buildString {
                append(item.label)
                if (item.count != null) append("，${item.count} 项")
                if (isSelected) append("，已选中")
                if (item.isActiveIndicator) append("，当前对话使用中")
            }

            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(item.id) },
                    )
                    .semantics {
                        selected = isSelected
                        contentDescription = a11yLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = containerColor,
                    border = BorderStroke(if (isSelected) 1.dp else 0.75.dp, borderColor),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (item.isActiveIndicator) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                        }
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (item.count != null) {
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = item.count.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = contentColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact semantic badge displaying the active runtime anchored to the current conversation
 * (e.g., pinned in the top header of the Model & Runtime bottom drawer).
 */
@Composable
internal fun KiyoriActiveRuntimeChip(
    engineId: EngineId,
    prefix: String = "当前",
    modifier: Modifier = Modifier,
) {
    val profile = RuntimeProfiles.forEngine(engineId)
    val palette = profile.badgeAccent.toSemanticTone().resolveColors()
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.pill,
        color = palette.container,
        border = BorderStroke(0.75.dp, palette.icon.copy(alpha = 0.42f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.icon),
            )
            Text(
                text = if (prefix.isNotBlank()) "$prefix · ${profile.shortBadgeLabel}" else profile.shortBadgeLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
