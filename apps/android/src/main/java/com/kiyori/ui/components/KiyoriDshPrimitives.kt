package com.kiyori.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

/** Only the overview row is an action. Detail content may contain independently clickable children. */
@Composable
internal fun KiyoriOverviewCard(
    title: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    summary: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    KiyoriSettingsGroupCard(
        modifier.fillMaxWidth().kiyoriPressScale(source).clip(KiyoriUiShapes.groupCard)
            .clickable(interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { leading() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                summary()
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun KiyoriPageHero(
    title: String,
    subtitle: String,
    leading: @Composable () -> Unit,
    status: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: @Composable ColumnScope.() -> Unit,
) {
    KiyoriSettingsGroupCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                leading()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold)
                    status()
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            supportingContent()
        }
    }
}

/** Short mutually exclusive choices. The selected value always comes from the caller. */
@Composable
internal fun <T> KiyoriSegmentedPill(
    segments: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f), shape = KiyoriUiShapes.pill, color = mist.sunkenFill) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            segments.forEach { (value, label) ->
                val active = value == selected
                val fill by animateColorAsState(
                    if (active) scheme.surfaceContainerLowest else Color.Transparent,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "segmentFill",
                )
                Surface(
                    modifier = Modifier.weight(1f).clip(KiyoriUiShapes.pill)
                        .selectable(selected = active, enabled = enabled, role = Role.RadioButton) {
                            if (!active) onSelect(value)
                        },
                    shape = KiyoriUiShapes.pill,
                    color = fill,
                    border = if (active) BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline) else null,
                ) {
                    Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                            color = if (active) scheme.onSurface else scheme.onSurfaceVariant,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
