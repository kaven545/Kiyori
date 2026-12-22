package com.kiyori.feature.chat.components.engine

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddTask
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.EnginePlanStep
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.services.core.EngineActivitySnapshot

/**
 * Single stable execution region keyed by `(chatId, runId)`.
 * Never auto-expands or auto-collapses when new tool items stream in, eliminating scroll jitter.
 * Renders a pinned approval callout whenever the engine pauses waiting for user confirmation.
 */
@Composable
fun EngineActivityPanel(
    snapshot: EngineActivitySnapshot,
    onOpenApproval: (PendingRequestRef) -> Unit,
    onImportPlanStep: ((EnginePlanStep) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Keyed strictly by (chatId, runId) so user expansion preference stays rock-steady across 200+ events.
    var expanded by rememberSaveable(snapshot.chatId, snapshot.runId.value) { mutableStateOf(false) }

    val completedCount = snapshot.items.count { it.state == "COMPLETED" }
    val summaryLine = when {
        snapshot.stopping -> stringResource(R.string.kiyori_engines_activity_stopping)
        snapshot.phase == EngineRunPhase.WAITING_APPROVAL ->
            snapshot.pendingApproval?.summary ?: stringResource(R.string.kiyori_engines_approval_title)
        snapshot.phase == EngineRunPhase.UNCERTAIN ->
            stringResource(R.string.kiyori_engines_activity_uncertain)
        else -> "${snapshot.engineId.uppercase()} · ${snapshot.phase.name} · $completedCount/${snapshot.items.size}"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when (snapshot.phase) {
                        EngineRunPhase.COMPLETED -> Icons.Outlined.CheckCircle
                        EngineRunPhase.FAILED, EngineRunPhase.UNCERTAIN -> Icons.Outlined.ErrorOutline
                        EngineRunPhase.WAITING_APPROVAL -> Icons.Outlined.GppMaybe
                        else -> Icons.Outlined.Terminal
                    },
                    contentDescription = null,
                    tint = when (snapshot.phase) {
                        EngineRunPhase.FAILED, EngineRunPhase.UNCERTAIN -> MaterialTheme.colorScheme.error
                        EngineRunPhase.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Pinned approval bar remains reachable even while activity details are collapsed.
            snapshot.pendingApproval?.let { pending ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = pending.summary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = { onOpenApproval(pending) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_engines_approval_title))
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    snapshot.items.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.summary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = item.state,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (snapshot.planSteps.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        snapshot.planSteps.forEach { step ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "• ${step.title} (${step.status})",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                if (onImportPlanStep != null) {
                                    TextButton(onClick = { onImportPlanStep(step) }) {
                                        Icon(Icons.Outlined.AddTask, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = stringResource(R.string.kiyori_engines_activity_add_to_plan),
                                            modifier = Modifier.padding(start = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (snapshot.terminalOutputTail.isNotBlank()) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = snapshot.terminalOutputTail.takeLast(1200),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(10.dp),
                                maxLines = 12,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
