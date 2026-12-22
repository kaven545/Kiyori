package com.kiyori.ui.engines

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.launch
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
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
    RunningChats(execution, close)
    if (execution.bound && !codex) {
        BranchButton(execution, DefaultEnginePreference(), close)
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
private fun CodexOptions(execution: ConversationExecution, close: () -> Unit, defaults: Boolean = false) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val choice = execution.choice
    var chosen by remember(choice) { mutableStateOf(choice.registrationId) }
    val registration = chosen ?: overview.activeRegistration?.connectionId?.value
    val account = overview.registrations.firstOrNull { it.connectionId.value == registration }
    Text(stringResource(R.string.ex_plan), style = MaterialTheme.typography.titleSmall)
    if (!execution.bound && (overview.registrations.size > 1 || account == null)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            overview.registrations.forEach { item ->
                FilterChip(selected = registration == item.connectionId.value,
                    onClick = { chosen = item.connectionId.value },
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
    if (!defaults && execution.external) UsageDetails(execution.chatId)
    UsageLink()
    key(account.connectionId, account.grantEpoch) {
        CodexModelOptions(execution, account, directory, defaults, close)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexModelOptions(
    execution: ConversationExecution,
    account: com.kiyori.capability.accounts.ConnectionRegistrationSummary,
    directory: DefaultConnectionDirectory,
    defaults: Boolean,
    close: () -> Unit,
) {
    val registration = account.connectionId.value
    val choice = execution.choice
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
        return
    }
    val models = catalog?.models.orEmpty()
    if (models.isEmpty()) {
        Text(stringResource(R.string.account_catalog_failed), color = MaterialTheme.colorScheme.error)
        return
    }
    var query by remember { mutableStateOf("") }
    var slug by remember(models) { mutableStateOf(
        choice.modelId?.takeIf { choice.registrationId == registration } ?: models.first().slug) }
    val visible = models.filter { it.displayName.contains(query.trim(), true) || it.slug.contains(query.trim(), true) }
    val selected = models.singleOrNull { it.slug == slug }
    var effort by remember(slug) { mutableStateOf(choice.effortId?.takeIf { choice.modelId == slug }) }
    var choosing by remember(models) { mutableStateOf(selected == null || choice.modelId == null) }
    if (!choosing && selected != null) {
        Surface(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selected.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.ex_change), style = MaterialTheme.typography.labelLarge)
            }
        }
    } else {
    if (models.size > 5) KiyoriSearchField(value = query, onValueChange = { query = it },
        placeholder = stringResource(R.string.kiyori_engines_selector_search_hint))
    Column(Modifier.fillMaxWidth().heightIn(max = 264.dp)
        .verticalScroll(rememberScrollState()).selectableGroup()) {
        visible.forEach { model ->
            val checked = model == selected
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(checked, role = Role.RadioButton) {
                    slug = model.slug
                    choosing = false
                    query = ""
                }.padding(vertical = 6.dp),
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
    if (selected == null) Text(stringResource(R.string.ex_model_missing), color = MaterialTheme.colorScheme.error)
    if (selected != null) Text(stringResource(R.string.ex_selected, selected.displayName),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
    if (selected == null) return
    if (selected.supportedEfforts.isNotEmpty()) {
        Text(stringResource(R.string.kiyori_engines_selector_effort_step), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOf<String?>(null) + selected.supportedEfforts).forEach { level ->
                FilterChip(selected = effort == level, onClick = { effort = level },
                    label = { Text(level ?: stringResource(R.string.ex_auto)) })
            }
        }
    }
    var search by remember(slug) { mutableStateOf(
        if (selected.supportsWebSearch || !selected.searchDeclared) choice.webSearch else "disabled") }
    Text(stringResource(R.string.ex_search), style = MaterialTheme.typography.titleSmall)
    if (selected.supportsWebSearch || !selected.searchDeclared) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("disabled" to R.string.ex_off, "cached" to R.string.ex_cache,
                "live" to R.string.ex_live).forEach { (id, label) ->
                FilterChip(selected = search == id, onClick = { search = id },
                    label = { Text(stringResource(label)) })
            }
        }
    } else Text(stringResource(R.string.ex_no_search), style = MaterialTheme.typography.bodySmall)
    if (!selected.searchDeclared || !selected.visionDeclared)
        Text(stringResource(R.string.ex_unknown), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(if (selected.supportsVision || !selected.visionDeclared) R.string.ex_vision else R.string.ex_text),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var access by remember(choice, registration) { mutableStateOf(
        if (registration == choice.registrationId && account.grantEpoch == choice.grantEpoch)
            ToolAccess(choice.tools, choice.hostGrantId, choice.imageConfigId) else ToolAccess()
    ) }
    if (!defaults && selected.supportsTools && (execution.bound || !execution.history)) {
        ToolAccessPanel(execution, account.grantEpoch, access) { access = it }
    }
    var guidance by remember(choice) { mutableStateOf(choice.guidance) }
    OutlinedTextField(guidance, { if (it.length <= 2000) guidance = it }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.ex_guide)) },
        placeholder = { Text(stringResource(R.string.ex_guide_hint)) }, maxLines = 5)
    val panelContext = LocalContext.current
    val globalDefaults = remember(panelContext) { EngineAssembly.getInstance(panelContext).bindingRepository.defaultPreference.value }
    val baseChoice = if (choice.engineId == "codex") {
        choice
    } else {
        globalDefaults.copy(
            revision = choice.revision,
            parentChatId = choice.parentChatId,
            tools = globalDefaults.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS },
        )
    }
    val next = baseChoice.copy(
        engineId = "codex",
        fundingKind = "chatgpt_plan",
        registrationId = account.connectionId.value,
        modelId = selected.slug,
        effortId = effort?.takeIf { it in selected.supportedEfforts },
        grantEpoch = account.grantEpoch,
        firstChatGptPlanConfirmed = true,
        guidance = guidance.trim().ifBlank { baseChoice.guidance },
        webSearch = search,
        tools = if (selected.supportsTools && !defaults) baseChoice.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS } else baseChoice.tools,
        imageConfigId = access.config ?: baseChoice.imageConfigId,
        hostGrantId = access.grant,
    )
    if (!defaults && execution.history && !execution.bound) {
        BranchButton(execution, next, close)
        return
    }
    var default by remember { mutableStateOf(defaults) }
    if (!defaults) Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = default, onCheckedChange = { default = it })
        Text(stringResource(R.string.ex_saved), style = MaterialTheme.typography.bodyMedium)
    }
    Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = execution.editable, onClick = {
            execution.apply(next, default, close)
        }) { Text(stringResource(if (defaults) R.string.ex_default else R.string.ex_apply)) }
    if (!defaults && execution.bound) BranchButton(execution, next, close)
}

@Composable
private fun UsageLink() {
    val context = LocalContext.current
    val openInAppBrowser = com.kiyori.app.ai.navigation.LocalOpenUrlInBrowser.current
    Text(stringResource(R.string.ex_official), style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = {
        val url = "https://chatgpt.com/settings/usage"
        if (openInAppBrowser != null && com.kiyori.platform.engines.HostCodexProxyRelay.isEmbeddedProxyPreferredForBrowser(context)) {
            openInAppBrowser(url)
        } else {
            val link = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            try {
                context.startActivity(link)
            } catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(context, R.string.account_no_browser, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }) { Text(stringResource(R.string.kiyori_account_detail_usage_portal)) }
}

@Composable
private fun UsageDetails(chatId: String) {
    val context = LocalContext.current
    val engine = remember(context) { EngineAssembly.getInstance(context) }
    val all by engine.externalTurnRunner.activityByChat.collectAsStateWithLifecycle()
    val activity = all[chatId]
    val stored by produceState<com.kiyori.capability.engines.EngineUsageReport?>(null, chatId) {
        value = withContext(Dispatchers.IO) { engine.bindingRepository.getResolvedBinding(chatId)?.localLink?.usage }
    }
    (activity?.usage ?: stored)?.let { usage ->
        @Composable fun row(label: Int, input: Int?, output: Int?, cached: Int?) {
            Text(stringResource(R.string.ex_tokens, stringResource(label), input?.toString() ?: "—",
                output?.toString() ?: "—", cached?.toString() ?: "—"), style = MaterialTheme.typography.bodySmall)
        }
        Text("Tokens", style = MaterialTheme.typography.labelLarge)
        row(R.string.ex_last, usage.lastInputTokens, usage.lastOutputTokens, usage.lastCachedInputTokens)
        row(R.string.ex_total, usage.totalInputTokens, usage.totalOutputTokens, usage.totalCachedInputTokens)
    }
    val message = when (activity?.errorCode) {
        null -> null
        "USAGE_LIMIT" -> R.string.ex_limit
        "USAGE_UNAVAILABLE", "USAGE_STORAGE_FAILED" -> R.string.ex_unavailable
        else -> R.string.ex_engine_hint
    }
    if (message != null) Text(stringResource(message), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun CodexDefaultsDrawer(close: () -> Unit) {
    val context = LocalContext.current
    val repo = remember(context) { EngineAssembly.getInstance(context).bindingRepository }
    val choice by repo.defaultPreference.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun save(value: DefaultEnginePreference) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.updateDefaultPreference {
                        value.copy(tools = value.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS })
                    }
                }
                close()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }
    KiyoriModalBottomDrawer(onDismissRequest = close) { dismiss ->
        KiyoriDrawerScaffold(title = stringResource(R.string.ex_settings), onClose = dismiss, compact = true) {
            Text(stringResource(R.string.ex_defaults), style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(if (choice.engineId == "codex") "Codex" else "Kiyori", choice.modelId).joinToString(" · "))
            if (failed) Text(stringResource(R.string.ex_changed), color = MaterialTheme.colorScheme.error)
            CodexOptions(ConversationExecution("", choice, false, false, false, !saving, true) { value, _, _ ->
                save(value)
            }, dismiss, defaults = true)
            TextButton(onClick = { save(DefaultEnginePreference()) }, enabled = !saving) {
                Text(stringResource(R.string.ex_clear_default))
            }
        }
    }
}
