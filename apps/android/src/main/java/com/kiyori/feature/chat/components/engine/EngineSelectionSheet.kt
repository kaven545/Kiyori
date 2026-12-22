package com.kiyori.feature.chat.components.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.engines.EngineId
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField

data class EngineSelectionOption(
    val engineId: EngineId,
    val title: String,
    val enabled: Boolean,
    val disabledReason: String? = null,
)

data class FundingSelectionOption(
    val id: String,
    val kindId: String,
    val label: String,
    val subtitle: String,
    val models: List<AccountModelEntry>,
)

data class EngineSelectionResult(
    val engineId: EngineId,
    val fundingId: String,
    val fundingKind: String,
    val modelSlug: String,
    val effortId: String?,
    val startNewChat: Boolean,
)

/**
 * Compact 1-line trigger pill shared across Agent and Classic chat input bars.
 */
@Composable
fun EngineSelectorTriggerChip(
    engineLabel: String,
    modelLabel: String,
    fundingLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clickable(role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (engineLabel.contains("Codex", ignoreCase = true)) {
                    Icons.Outlined.Terminal
                } else {
                    Icons.Outlined.AutoAwesome
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "$engineLabel · $modelLabel",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (fundingLabel.isNotBlank()) {
                Text(
                    text = fundingLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Unified cascading selector: Engine -> Account & Billing -> Searchable Model -> Reasoning Effort.
 * Enforces explicit confirmation for first-time ChatGPT Plan use, Plan->API switches, and
 * switching engine/funding on conversations with existing history.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EngineSelectionSheet(
    visible: Boolean,
    hasExistingHistory: Boolean,
    currentEngineId: EngineId,
    currentFundingKind: String,
    firstChatGptPlanConfirmed: Boolean,
    engines: List<EngineSelectionOption>,
    fundingOptionsForEngine: (EngineId) -> List<FundingSelectionOption>,
    onDismiss: () -> Unit,
    onConfirmSelection: (EngineSelectionResult) -> Unit,
) {
    if (!visible) return

    var selectedEngine by remember(currentEngineId) { mutableStateOf(currentEngineId) }
    val fundings = remember(selectedEngine, engines) { fundingOptionsForEngine(selectedEngine) }
    var selectedFundingId by remember(selectedEngine, fundings) {
        mutableStateOf(fundings.firstOrNull()?.id.orEmpty())
    }
    val activeFunding = fundings.firstOrNull { it.id == selectedFundingId } ?: fundings.firstOrNull()
    var searchQuery by remember(selectedFundingId) { mutableStateOf("") }
    val filteredModels = remember(activeFunding, searchQuery) {
        val list = activeFunding?.models.orEmpty()
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) list else list.filter {
            it.displayName.lowercase().contains(q) || it.slug.lowercase().contains(q)
        }
    }
    var selectedModelSlug by remember(activeFunding) {
        mutableStateOf(activeFunding?.models?.firstOrNull()?.slug.orEmpty())
    }
    val selectedModel = activeFunding?.models?.firstOrNull { it.slug == selectedModelSlug }
    var selectedEffort by remember(selectedModelSlug) {
        mutableStateOf(selectedModel?.supportedEfforts?.firstOrNull())
    }

    var pendingConfirmDialog by remember { mutableStateOf<Pair<String, EngineSelectionResult>?>(null) }

    pendingConfirmDialog?.let { (message, pending) ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_engines_confirm_plan_title),
            message = message,
            onConfirm = {
                pendingConfirmDialog = null
                onConfirmSelection(pending)
            },
            onDismiss = { pendingConfirmDialog = null },
        )
    }

    val planConfirmBody = stringResource(R.string.kiyori_engines_confirm_plan_body)
    val planToApiBody = activeFunding?.let {
        stringResource(R.string.kiyori_engines_confirm_plan_to_api_body, it.label)
    }.orEmpty()

    KiyoriModalBottomDrawer(
        visible = visible,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.kiyori_engines_selector_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            // Step 1: Engine
            Text(
                text = stringResource(R.string.kiyori_engines_selector_engine_step),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                engines.forEach { engine ->
                    FilterChip(
                        selected = selectedEngine == engine.engineId,
                        onClick = { if (engine.enabled) selectedEngine = engine.engineId },
                        enabled = engine.enabled,
                        label = { Text(engine.title) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }

            // Step 2: Account & Billing Source
            Text(
                text = stringResource(R.string.kiyori_engines_selector_funding_step),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                fundings.forEach { funding ->
                    FilterChip(
                        selected = funding.id == activeFunding?.id,
                        onClick = { selectedFundingId = funding.id },
                        label = { Text(funding.label) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }

            // Step 3: Searchable Model List
            Text(
                text = stringResource(R.string.kiyori_engines_selector_model_step),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KiyoriSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filteredModels, key = { it.slug }) { model ->
                    val chosen = model.slug == selectedModelSlug
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.RadioButton) { selectedModelSlug = model.slug },
                        shape = KiyoriUiShapes.small,
                        color = if (chosen) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = model.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = model.slug,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (chosen) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            // Step 4: Optional Model-Supported Reasoning Efforts
            val efforts = selectedModel?.supportedEfforts.orEmpty()
            if (efforts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.kiyori_engines_selector_effort_step),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    efforts.forEach { effort ->
                        FilterChip(
                            selected = selectedEffort == effort,
                            onClick = { selectedEffort = effort },
                            label = { Text(effort) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            val requiresNewChat = hasExistingHistory &&
                (selectedEngine != currentEngineId || activeFunding?.kindId != currentFundingKind)
            Button(
                onClick = {
                    val funding = activeFunding ?: return@Button
                    val result = EngineSelectionResult(
                        engineId = selectedEngine,
                        fundingId = funding.id,
                        fundingKind = funding.kindId,
                        modelSlug = selectedModelSlug,
                        effortId = selectedEffort,
                        startNewChat = requiresNewChat,
                    )
                    when {
                        funding.kindId == "chatgpt_plan" && !firstChatGptPlanConfirmed -> {
                            pendingConfirmDialog = planConfirmBody to result
                        }
                        currentFundingKind == "chatgpt_plan" && funding.kindId == "existing_config" -> {
                            pendingConfirmDialog = planToApiBody to result
                        }
                        else -> onConfirmSelection(result)
                    }
                },
                enabled = activeFunding != null && selectedModelSlug.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = if (requiresNewChat) {
                        stringResource(R.string.kiyori_engines_selector_new_chat)
                    } else {
                        stringResource(R.string.kiyori_engines_selector_apply)
                    },
                )
            }
        }
    }
}
