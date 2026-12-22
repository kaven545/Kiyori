package com.kiyori.feature.chat.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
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
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField

/** One workspace and one billing source are fixed for this conversation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineSelectionSheet(
    models: List<AccountModelEntry>,
    workspace: String,
    onDismiss: () -> Unit,
    onConfirmSelection: (String, String?) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredModels = remember(models, searchQuery) {
        val q = searchQuery.trim()
        models.filter { it.displayName.contains(q, ignoreCase = true) || it.slug.contains(q, ignoreCase = true) }
    }
    var selectedModelSlug by remember(models) { mutableStateOf(models.firstOrNull()?.slug.orEmpty()) }
    // Never submit a model hidden by the current filter.
    val selectedModel = filteredModels.singleOrNull { it.slug == selectedModelSlug }
    var selectedEffort by remember(selectedModelSlug) { mutableStateOf<String?>(null) }
    var confirm by remember(selectedModel) { mutableStateOf(false) }
    if (confirm && selectedModel != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_engines_confirm_plan_title),
            message = listOf(workspace, selectedModel.slug, selectedEffort.orEmpty())
                .filter { it.isNotBlank() }.joinToString(" · ") + "\n\n" +
                stringResource(R.string.kiyori_engines_confirm_plan_body),
            onConfirm = {
                confirm = false
                onConfirmSelection(selectedModel.slug, selectedEffort)
            },
            onDismiss = { confirm = false },
        )
    }

    KiyoriModalBottomDrawer(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = listOf("Codex", workspace).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.engine_choice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KiyoriSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
                modifier = Modifier.fillMaxWidth(),
            )
            if (filteredModels.isEmpty()) Text(stringResource(R.string.mnn_no_search_results))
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
                            .selectable(chosen, role = Role.RadioButton) { selectedModelSlug = model.slug },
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
                            onClick = { selectedEffort = if (selectedEffort == effort) null else effort },
                            label = { Text(effort) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Button(
                enabled = selectedModel != null,
                onClick = { confirm = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.kiyori_engines_selector_apply))
            }
        }
    }
}
