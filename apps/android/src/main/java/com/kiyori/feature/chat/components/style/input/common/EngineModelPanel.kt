package com.kiyori.feature.chat.components.style.input.common

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.ui.components.KiyoriSearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun EngineTabs(
    execution: ConversationExecution, codex: Boolean, onTab: (Boolean) -> Unit, close: () -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("Kiyori", "Codex").forEachIndexed { i, title ->
            SegmentedButton(
                selected = codex == (i == 1), onClick = { onTab(i == 1) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(title) }
        }
    }
    if (!execution.editable) Text(stringResource(R.string.ex_busy), style = MaterialTheme.typography.bodySmall)
    if (execution.bound && !codex || codex && execution.history && !execution.bound) {
        Text(stringResource(R.string.ex_bound))
    } else if (codex && execution.locked) {
        Text(stringResource(R.string.ex_locked))
    } else if (codex) {
        CodexOptions(execution, close)
    } else if (execution.choice.configId != null) {
        TextButton(enabled = execution.editable, onClick = { execution.apply(execution.choice, true, close) }) {
            Text(stringResource(R.string.ex_default))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexOptions(execution: ConversationExecution, close: () -> Unit) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val choice = execution.choice
    var registration by remember(choice) { mutableStateOf(choice.registrationId ?: overview.activeRegistration?.connectionId?.value) }
    val account = overview.registrations.firstOrNull { it.connectionId.value == registration }
    Text(stringResource(R.string.ex_plan), style = MaterialTheme.typography.titleSmall)
    if (!execution.bound && overview.registrations.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            overview.registrations.forEach { item ->
                FilterChip(selected = registration == item.connectionId.value,
                    onClick = { registration = item.connectionId.value },
                    label = { Text(item.workspaceLabel ?: item.maskedIdentity ?: item.displayLabel) })
            }
        }
    } else if (account != null) {
        Text(listOfNotNull(account.workspaceLabel, account.maskedIdentity).joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    if (account == null || !account.hasInferenceGrant ||
        execution.bound && choice.grantEpoch != account.grantEpoch) {
        Text(stringResource(R.string.ex_account), color = MaterialTheme.colorScheme.error)
        return
    }
    key(account.connectionId, account.grantEpoch) {
        var refresh by remember { mutableIntStateOf(0) }
        var catalog by remember { mutableStateOf<AccountModelCatalog?>(null) }
        var loading by remember { mutableStateOf(true) }
        LaunchedEffect(refresh) {
            loading = true
            catalog = withContext(Dispatchers.IO) {
                val cached = directory.cachedCatalog(account.connectionId)
                if (refresh == 0 && cached != null && !cached.isExpired(System.currentTimeMillis()) &&
                    cached.grantEpoch == account.grantEpoch) cached
                else directory.chatGptOwner.refreshCatalog(account.connectionId).getOrNull()
            }?.takeIf { it.grantEpoch == account.grantEpoch && it.connectionId == account.connectionId }
            loading = false
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ex_select), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(enabled = !loading, onClick = { refresh++ }) { Text(stringResource(R.string.ex_refresh)) }
        }
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@key
        }
        val models = catalog?.models.orEmpty()
        if (models.isEmpty()) {
            Text(stringResource(R.string.account_catalog_failed), color = MaterialTheme.colorScheme.error)
            return@key
        }
        var query by remember { mutableStateOf("") }
        var slug by remember(models) { mutableStateOf(
            choice.modelId?.takeIf { choice.registrationId == registration } ?: models.first().slug) }
        val visible = models.filter { it.displayName.contains(query.trim(), true) || it.slug.contains(query.trim(), true) }
        val selected = visible.singleOrNull { it.slug == slug }
        var effort by remember(slug) { mutableStateOf(choice.effortId?.takeIf { choice.modelId == slug }) }
        if (models.size > 5) KiyoriSearchField(value = query, onValueChange = { query = it },
            placeholder = stringResource(R.string.kiyori_engines_selector_search_hint))
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            visible.forEach { model ->
                val checked = model == selected
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(checked, role = Role.RadioButton) { slug = model.slug }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = checked, onClick = null)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(model.displayName, style = MaterialTheme.typography.bodyLarge)
                        if (model.slug != model.displayName) Text(model.slug, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (visible.isEmpty()) Text(stringResource(R.string.mnn_no_search_results))
        if (selected == null) return@key
        if (selected.supportedEfforts.isNotEmpty()) {
            Text(stringResource(R.string.kiyori_engines_selector_effort_step), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf<String?>(null) + selected.supportedEfforts).forEach { level ->
                    FilterChip(selected = effort == level, onClick = { effort = level },
                        label = { Text(level ?: stringResource(R.string.ex_auto)) })
                }
            }
        }
        var default by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = default, onCheckedChange = { default = it })
            Text(stringResource(R.string.ex_saved), style = MaterialTheme.typography.bodyMedium)
        }
        Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = execution.editable, onClick = {
                execution.apply(DefaultEnginePreference("codex", "chatgpt_plan", account.connectionId.value,
                    modelId = selected.slug, effortId = effort?.takeIf { it in selected.supportedEfforts },
                    grantEpoch = account.grantEpoch, firstChatGptPlanConfirmed = true), default, close)
            }) { Text(stringResource(R.string.ex_apply)) }
    }
}
