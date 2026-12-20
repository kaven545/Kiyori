package com.kiyori.feature.knowledge.screens.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemorySearchDebugCandidate
import com.ai.assistance.operit.data.model.MemorySearchDebugInfo
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MemorySearchSimulationDialog(
    query: String,
    usesCloud: Boolean,
    isRunning: Boolean,
    result: MemorySearchDebugInfo?,
    payloadPreview: String = "",
    error: String?,
    onQueryChange: (String) -> Unit,
    onRun: () -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by rememberSaveable { mutableIntStateOf(0) }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.memory_search_simulation_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = dismissDrawer) {
                        Text(stringResource(R.string.memory_close))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onRun,
                        enabled = !isRunning && query.isNotBlank(),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.memory_search_simulation_run))
                    }
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "query", contentType = "query") {
                    KiyoriCompactTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.memory_search_simulation_query)) },
                        minLines = 2,
                        maxLines = 4,
                        readOnly = isRunning,
                        shape = KiyoriUiShapes.field,
                    )
                    Text(
                        text = stringResource(if (usesCloud) R.string.memory_trial_cloud else R.string.memory_trial_local),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                if (isRunning) {
                    item(key = "progress", contentType = "progress") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                    }
                }

                if (!error.isNullOrBlank()) {
                    item(key = "error", contentType = "error") {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                if (result != null) {
                    item(key = "tabs", contentType = "tabs") {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(R.string.library_sim_tab_scores, R.string.library_sim_tab_payload).forEachIndexed { idx, labelRes ->
                                SegmentedButton(
                                    selected = activeTab == idx,
                                    onClick = { activeTab = idx },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                    icon = {},
                                ) {
                                    Text(stringResource(labelRes), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    if (activeTab == 0) {
                        item(key = "summary", contentType = "summary") { SummaryCard(result = result) }
                        if (result.lexicalTokens.isNotEmpty()) {
                            item(key = "tokens", contentType = "tokens") { TokensCard(result = result) }
                        }
                        val topCandidates = result.candidates.take(30)
                        val maxTotal = topCandidates.maxOfOrNull { it.totalScore }?.coerceAtLeast(0.0001) ?: 1.0
                        item(key = "counts", contentType = "counts") {
                            Text(
                                text = stringResource(
                                    R.string.memory_search_simulation_top_candidates,
                                    topCandidates.size,
                                    result.candidates.size,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        itemsIndexed(topCandidates, key = { _, item -> item.memoryId }, contentType = { _, _ -> "candidate" }) { index, candidate ->
                            CandidateScoreCard(index = index, candidate = candidate, maxTotal = maxTotal)
                        }
                    } else {
                        item(key = "payload", contentType = "payload") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.card,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = payloadPreview.ifBlank { stringResource(R.string.library_no_results) },
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(result: MemorySearchDebugInfo) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = stringResource(R.string.memory_search_simulation_summary), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.memory_search_simulation_scope_count, result.memoriesInScopeCount),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(
                    R.string.memory_search_simulation_match_count,
                    result.keywordMatchesCount,
                    result.tagMatchesCount,
                    result.reverseContainmentMatchesCount,
                    result.semanticMatchesCount,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(
                    R.string.memory_search_simulation_result_count,
                    result.scoredCount,
                    result.passedThresholdCount,
                    result.relevanceThreshold,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(
                    R.string.memory_search_simulation_weight_line,
                    result.effectiveKeywordWeight,
                    result.effectiveTagWeight,
                    result.effectiveSemanticWeight,
                    result.effectiveEdgeWeight,
                    result.semanticKeywordNormFactor,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TokensCard(result: MemorySearchDebugInfo) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.memory_search_simulation_fragments), style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                result.lexicalTokens.take(18).forEach { token ->
                    Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            text = token,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateScoreCard(
    index: Int,
    candidate: MemorySearchDebugCandidate,
    maxTotal: Double,
) {
    val lexSum = (candidate.keywordScore + candidate.tagScore + candidate.reverseContainmentScore).coerceAtLeast(0.0)
    val sem = candidate.semanticScore.coerceAtLeast(0.0)
    val edge = candidate.edgeScore.coerceAtLeast(0.0)
    val cogPos = candidate.cognitiveScore.coerceAtLeast(0.0)
    val denom = maxTotal.coerceAtLeast(0.0001)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.extraSmall,
                    color = if (candidate.passedThreshold) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        text = "#${index + 1} ${if (candidate.passedThreshold) "PASS" else "DROP"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (candidate.passedThreshold) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = candidate.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = String.format(Locale.US, "%.3f", candidate.totalScore),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // 多通道叠加得分可视化条（词法 / 语义 / 图谱 / 认知）
            val totalRatio = (candidate.totalScore / denom).toFloat().coerceIn(0.03f, 1f)
            val channelSum = (lexSum + sem + edge + cogPos).coerceAtLeast(0.0001)
            Row(
                modifier = Modifier
                    .fillMaxWidth(totalRatio)
                    .height(6.dp)
                    .clip(KiyoriUiShapes.pill),
            ) {
                if (lexSum > 0.0) {
                    Box(Modifier.weight((lexSum / channelSum).toFloat().coerceAtLeast(0.01f)).height(6.dp).background(MaterialTheme.colorScheme.primary))
                }
                if (sem > 0.0) {
                    Box(Modifier.weight((sem / channelSum).toFloat().coerceAtLeast(0.01f)).height(6.dp).background(MaterialTheme.colorScheme.tertiary))
                }
                if (edge > 0.0) {
                    Box(Modifier.weight((edge / channelSum).toFloat().coerceAtLeast(0.01f)).height(6.dp).background(MaterialTheme.colorScheme.secondary))
                }
                if (cogPos > 0.0) {
                    Box(Modifier.weight((cogPos / channelSum).toFloat().coerceAtLeast(0.01f)).height(6.dp).background(MaterialTheme.colorScheme.onSurfaceVariant))
                }
            }

            Text(
                text = stringResource(
                    R.string.library_sim_cognitive_line,
                    lexSum,
                    sem,
                    edge,
                    candidate.cognitiveScore,
                    candidate.activationScore * 100.0,
                ) + buildString {
                    if (candidate.isPinned) append(" · ").append(stringResource(R.string.library_pinned_core))
                    val temporalLabel = when (candidate.temporalStatus) {
                        MemoryCognitivePolicy.TEMPORAL_EXPIRED -> R.string.library_temporal_expired
                        MemoryCognitivePolicy.TEMPORAL_UPCOMING -> R.string.library_temporal_upcoming
                        MemoryCognitivePolicy.TEMPORAL_SUPERSEDED -> R.string.library_temporal_superseded
                        else -> null
                    }
                    if (temporalLabel != null) append(" · ").append(stringResource(temporalLabel))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
