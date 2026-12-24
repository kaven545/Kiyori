package com.kiyori.feature.settings.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import kotlin.math.roundToInt

/**
 * Local section navigation bar for AI Assistant settings workspaces.
 *
 * Automatically balances tabs evenly across the available width when all labels fit
 * without clipping, and gracefully transitions to smooth horizontal scrolling with
 * auto-centering when there are many tabs or large accessibility fonts.
 * An editor can veto a change until its pending writes complete.
 */
@Composable
internal fun AssistantSections(
    titles: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    if (titles.isEmpty()) return
    val focus = LocalFocusManager.current
    if (titles.size in 2..3) {
        KiyoriSegmentedPill(
            segments = titles.mapIndexed { index, title -> index to title },
            selected = selected.coerceIn(0, titles.lastIndex),
            enabled = enabled,
            onSelect = { index ->
                focus.clearFocus()
                onSelect(index)
            },
            modifier = modifier,
        )
        return
    }
    val scroll = rememberScrollState()
    val settingsColors = LocalKiyoriSettingsColors.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var center by remember(selected) { mutableIntStateOf(-1) }
    LaunchedEffect(center, scroll.viewportSize, reducedMotion) {
        if (center >= 0 && scroll.viewportSize > 0) {
            val target = (center - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue)
            if (reducedMotion) {
                scroll.scrollTo(target)
            } else {
                scroll.animateScrollTo(target)
            }
        }
    }
    val mistColors = kiyoriMistBackdropColors()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.pill,
        color = mistColors.sunkenFill,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
            val trackMaxWidthPx = constraints.maxWidth
            val spacingPx = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.roundToPx() }
            Layout(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scroll)
                    .selectableGroup(),
                content = {
                    titles.forEachIndexed { index, title ->
                        val active = selected == index
                        val containerColor by animateColorAsState(
                            targetValue = if (active) mistColors.chromeFill else Color.Transparent,
                            animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                            label = "assistantSectionContainer",
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (active) {
                                settingsColors.primaryText
                            } else {
                                settingsColors.secondaryText
                            },
                            animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                            label = "assistantSectionContent",
                        )
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = containerColor,
                            contentColor = contentColor,
                            border = if (active) BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.chromeHairline) else null,
                            modifier = Modifier
                                .onGloballyPositioned {
                                    if (active) center = it.positionInParent().x.toInt() + it.size.width / 2
                                }
                                .selectable(active, enabled = enabled, role = Role.Tab) {
                                    focus.clearFocus()
                                    if (!active) onSelect(index)
                                },
                        ) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                },
            ) { measurables, incomingConstraints ->
                val count = measurables.size
                val totalSpacing = spacingPx * (count - 1).coerceAtLeast(0)
                val intrinsicWidths = measurables.map { it.maxIntrinsicWidth(incomingConstraints.maxHeight) }
                val naturalTotalWidth = intrinsicWidths.sum() + totalSpacing
                val equalSlotWidth = if (count > 0) {
                    ((trackMaxWidthPx - totalSpacing) / count).coerceAtLeast(0)
                } else {
                    0
                }
                val canDistributeEvenly =
                    trackMaxWidthPx > 0 &&
                        naturalTotalWidth <= trackMaxWidthPx &&
                        intrinsicWidths.all { it <= equalSlotWidth }

                val placeables = if (canDistributeEvenly) {
                    val remainder = (trackMaxWidthPx - totalSpacing) - equalSlotWidth * count
                    measurables.mapIndexed { index, measurable ->
                        val slotWidth = equalSlotWidth + if (index < remainder) 1 else 0
                        measurable.measure(
                            Constraints(
                                minWidth = slotWidth,
                                maxWidth = slotWidth,
                                minHeight = 0,
                                maxHeight = incomingConstraints.maxHeight,
                            )
                        )
                    }
                } else {
                    val loose = Constraints(
                        minWidth = 0,
                        maxWidth = Constraints.Infinity,
                        minHeight = 0,
                        maxHeight = incomingConstraints.maxHeight,
                    )
                    measurables.map { it.measure(loose) }
                }

                val layoutHeight = placeables.maxOfOrNull { it.height } ?: 0
                val contentWidth = placeables.sumOf { it.width } + totalSpacing
                val layoutWidth = maxOf(contentWidth, trackMaxWidthPx)
                layout(layoutWidth, layoutHeight) {
                    var x = 0
                    placeables.forEachIndexed { index, placeable ->
                        val y = ((layoutHeight - placeable.height) / 2f).roundToInt()
                        placeable.placeRelative(x, y)
                        x += placeable.width
                        if (index != placeables.lastIndex) {
                            x += spacingPx
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AssistantSearch(
    query: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    KiyoriSearchField(
        value = query,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
        placeholder = placeholder,
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(enabled = enabled, onClick = { onChange("") }) {
                    Icon(Icons.Default.Close, stringResource(R.string.clear_search))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
internal fun AssistantHeading(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            color = if (emphasized) settingsColors.accent else settingsColors.primaryText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                color = settingsColors.secondaryText,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
internal fun AssistantNoMatches(
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.assistant_ws_nothing),
    description: String = stringResource(R.string.assistant_ws_nothing_hint),
    onReset: () -> Unit,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = KiyoriUiShapes.card,
        color = settingsColors.cardBackground,
    ) {
        KiyoriStateMessage(
            title = title,
            description = description,
            icon = Icons.Outlined.SearchOff,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            action = {
                FilledTonalButton(
                    onClick = onReset,
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(stringResource(R.string.clear_search))
                }
            },
        )
    }
}

@Composable
internal fun AssistantStatusPill(
    text: String,
    tone: KiyoriSemanticTone? = null,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val resolved = tone?.resolveColors()
    val containerColor = resolved?.container ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = resolved?.icon ?: MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.small,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(contentColor),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun AssistantScopeBanner(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = settingsColors.cardBackground,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = iconTone,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 19.dp,
                toneIsAuthoritative = true,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = settingsColors.primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = settingsColors.secondaryText,
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

@Composable
internal fun AssistantInlineBanner(
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    tone: KiyoriSemanticTone? = null,
    icon: ImageVector = if (isError || tone == KiyoriSemanticTone.RED) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val resolvedTone = tone?.resolveColors()
    val effectiveError = isError || tone == KiyoriSemanticTone.RED
    val containerColor = when {
        effectiveError -> MaterialTheme.colorScheme.errorContainer
        resolvedTone != null -> resolvedTone.container.copy(alpha = 0.55f)
        else -> settingsColors.cardBackground
    }
    val contentColor = when {
        effectiveError -> MaterialTheme.colorScheme.onErrorContainer
        else -> settingsColors.primaryText
    }
    val iconColor = when {
        effectiveError -> MaterialTheme.colorScheme.error
        resolvedTone != null -> resolvedTone.icon
        else -> settingsColors.accent
    }
    val borderColor = when {
        effectiveError -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
        resolvedTone != null -> resolvedTone.icon.copy(alpha = 0.25f)
        else -> settingsColors.divider
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(
                        text = actionLabel,
                        color = if (effectiveError) MaterialTheme.colorScheme.error else iconColor,
                    )
                }
            }
        }
    }
}
