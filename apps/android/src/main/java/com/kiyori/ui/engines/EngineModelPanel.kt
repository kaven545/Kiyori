package com.kiyori.ui.engines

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.EngineId
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.ui.components.KiyoriSearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Focused Engine + Model & Effort selector shared by Agent and Classic input bars.
 *
 * Strictly scoped to:
 * - Engine tab selection (Kiyori / Codex / DeepSeek Harness)
 * - Under Codex: direct full model list (no click-to-expand / no 264dp nested scroll) +
 *   radio effort group restricted to the selected model's valid efforts. Each explicit choice is persisted immediately.
 * - Account management, web search, images, usage, guidance, and default checkboxes are removed.
 */
@Composable
internal fun EngineTabs(
    execution: ConversationExecution,
    selectedEngine: EngineId,
    onSelectEngine: (EngineId) -> Unit,
    close: () -> Unit,
) {
    val tabs = listOf(
        EngineId.KIYORI to "Kiyori",
        EngineId.CODEX to "Codex",
        EngineId.DEEPSEEK_HARNESS to "DSH",
    )
    val context = LocalContext.current
    val repository = remember(context) { EngineAssembly.getInstance(context).bindingRepository }
    val preset by repository.codexPreset.collectAsStateWithLifecycle()
    var switchRequested by remember(execution.chatId) { mutableStateOf(false) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        tabs.forEachIndexed { i, (engineId, title) ->
            SegmentedButton(
                selected = selectedEngine == engineId,
                enabled = execution.editable,
                onClick = {
                    switchRequested = engineId != execution.engineId
                    onSelectEngine(engineId)
                    if (engineId == EngineId.KIYORI && execution.external && !execution.bound) {
                        execution.applyChoice(DefaultEnginePreference()) {}
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(title, maxLines = 1) }
        }
    }
    if (!execution.external && !execution.locked) {
        val source = preset.managedIdentity ?: "ChatGPT 套餐"
        Text("选择 Codex 后，发送消息将使用 $source 的额度。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!execution.editable) {
        Text(
            text = stringResource(R.string.ex_busy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    RunningChats(execution, close)

    when {
        execution.bound && selectedEngine == EngineId.KIYORI -> {
            BranchButton(execution, DefaultEnginePreference(), close)
        }
        selectedEngine != EngineId.KIYORI && execution.locked -> {
            Text(
                text = stringResource(R.string.ex_locked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        selectedEngine == EngineId.CODEX -> {
            CodexModelAndEffortPanel(execution, switchRequested, { switchRequested = false }, close)
        }
        selectedEngine == EngineId.DEEPSEEK_HARNESS -> {
            DshModelPanel(execution, switchRequested, { switchRequested = false }, close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexModelAndEffortPanel(
    execution: ConversationExecution,
    switchRequested: Boolean,
    consumeSwitch: () -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val codexPreset by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()

    val choice = execution.choice
    val current = choice.takeIf { execution.isCodex }
    val registration = current?.registrationId ?: codexPreset.registrationId ?: overview.activeRegistration?.connectionId?.value
    val account = overview.registrations.firstOrNull { it.connectionId.value == registration }

    if (account == null || !account.hasInferenceGrant ||
        (current != null && current.grantEpoch != account.grantEpoch)
    ) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.ex_account),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = "请前往「设置 → 我的账号 → ChatGPT」连接并授权套餐后使用 Codex。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    var catalog by remember(account.connectionId, account.grantEpoch) {
        mutableStateOf(directory.cachedCatalog(account.connectionId)?.takeIf {
            it.grantEpoch == account.grantEpoch && !it.isExpired(System.currentTimeMillis())
        })
    }
    var loading by remember(account.connectionId, account.grantEpoch) { mutableStateOf(catalog == null) }

    LaunchedEffect(account.connectionId, account.grantEpoch, refreshTick) {
        val expectedId = account.connectionId
        val expectedEpoch = account.grantEpoch
        loading = true
        val fetched = withContext(Dispatchers.IO) {
            val cached = directory.cachedCatalog(expectedId)
            if (refreshTick == 0 && cached != null && !cached.isExpired(System.currentTimeMillis()) &&
                cached.grantEpoch == expectedEpoch
            ) cached
            else directory.chatGptOwner.refreshCatalog(expectedId).getOrNull()
        }
        if (fetched != null && fetched.connectionId == expectedId && fetched.grantEpoch == expectedEpoch) {
            catalog = fetched
        } else {
            catalog = null
        }
        loading = false
    }

    val models = catalog?.models.orEmpty()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Codex 模型与思考强度",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        TextButton(enabled = !loading && execution.editable, onClick = { refreshTick++ }) {
            Text(stringResource(R.string.ex_refresh))
        }
    }
    if (loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (models.isEmpty()) {
        if (!loading) {
            Text(
                text = stringResource(R.string.account_catalog_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    var query by remember { mutableStateOf("") }
    val base = current ?: codexPreset.copy(revision = choice.revision, parentChatId = choice.parentChatId)
    val selectedModel = models.firstOrNull { it.slug == base.modelId } ?: models.first()
    val selectedEffort = base.effortId?.takeIf { it in selectedModel.supportedEfforts && base.modelId == selectedModel.slug }
    val branch = !execution.isCodex && (execution.history || execution.bound)
    val next = base.copy(
        engineId = EngineId.CODEX.value, fundingKind = "chatgpt_plan",
        registrationId = account.connectionId.value, grantEpoch = account.grantEpoch,
        modelId = selectedModel.slug, effortId = selectedEffort,
        firstChatGptPlanConfirmed = true,
    )
    // Only an explicit tab tap can initiate a switch. A refresh or reopening the drawer cannot.
    LaunchedEffect(switchRequested, loading, next, execution.editable) {
        if (switchRequested && execution.editable && !loading) {
            consumeSwitch()
            if (!branch && !execution.isCodex && (base.modelId == null || base.modelId == selectedModel.slug)) {
                execution.applyChoice(next) {}
            }
        }
    }
    if (branch) {
        BranchButton(execution, next, close)
        return
    }
    if (base.modelId != null && base.modelId != selectedModel.slug) {
        Text(stringResource(R.string.ex_model_missing), color = MaterialTheme.colorScheme.error)
    }
    Text(base.managedIdentity ?: account.workspaceLabel ?: account.maskedIdentity ?: account.displayLabel,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (models.size > 6) {
        KiyoriSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
        )
    }

    val trimmed = query.trim()
    val visibleModels = remember(models, trimmed) {
        if (trimmed.isEmpty()) models
        else models.filter { it.displayName.contains(trimmed, true) || it.slug.contains(trimmed, true) }
    }

    // Continuous single-level list showing ALL models directly without click-to-expand or nested 264dp scroll.
    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        visibleModels.forEach { model ->
            val checked = current?.modelId == model.slug
            Surface(
                shape = KiyoriUiShapes.control,
                color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = checked,
                        enabled = !loading && execution.editable,
                        role = Role.RadioButton,
                    ) {
                        if (!checked) execution.applyChoice(next.copy(
                            modelId = model.slug,
                            effortId = selectedEffort?.takeIf { it in model.supportedEfforts },
                        )) {}
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = checked, onClick = null, enabled = !loading)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(
                            text = model.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (model.slug != model.displayName) {
                            Text(
                                text = model.slug,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
    if (visibleModels.isEmpty()) {
        Text(stringResource(R.string.mnn_no_search_results), style = MaterialTheme.typography.bodyMedium)
    }

    if (current?.modelId != selectedModel.slug) return
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

    // Reasoning effort radio group restricted strictly to the selected model's valid levels.
    Text(
        text = stringResource(R.string.kiyori_engines_selector_effort_step),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    if (selectedModel.supportedEfforts.isEmpty()) {
        Text(
            text = "由模型决定",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (listOf<String?>(null) + selectedModel.supportedEfforts).forEach { level ->
                val isSelected = selectedEffort == level
                FilterChip(
                    selected = isSelected,
                    enabled = execution.editable && !loading,
                    onClick = { if (!isSelected) execution.applyChoice(next.copy(effortId = level)) {} },
                    label = { Text(level ?: stringResource(R.string.ex_auto)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }

}

@Composable
private fun DshModelPanel(
    execution: ConversationExecution,
    switchRequested: Boolean,
    consumeSwitch: () -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val deepSeekOverview by directory.deepSeek.collectAsStateWithLifecycle()
    var probe by remember { mutableStateOf<DshSessionCapabilityProbe?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(deepSeekOverview.activeRegistration?.grantEpoch) {
        loading = true
        probe = withContext(Dispatchers.IO) {
            directory.deepSeekBridge.probeSessionCapability()
        }
        loading = false
    }

    Text(
        text = "DeepSeek Harness（本机 DSH Host）",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    if (loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val currentProbe = probe
    val activeReg = deepSeekOverview.activeRegistration
    if (currentProbe == null || !currentProbe.hostPaired) {
        Text(
            text = "尚未配对本机 DSH Host。请前往「设置 → 我的账号 → DeepSeek」输入 dsh web 启动链接完成配对。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    if (!currentProbe.accountSignedIn || activeReg == null) {
        Text(
            text = "本机 DSH Host 已配对，但 DeepSeek 账号尚未登录。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        return
    }
    if (!currentProbe.sessionProtocolSupported) {
        Text(
            text = "已登录，但当前本机 DSH Host 不支持会话协议，无法发送对话。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        return
    }

    val models = currentProbe.availableModels
    if (models.isEmpty()) {
        Text("主机未返回可用模型，请在引擎管理中检查连接。", color = MaterialTheme.colorScheme.error)
        return
    }
    val draftModel = execution.choice.modelId?.takeIf { execution.isDsh && it in models } ?: models.first()
    val next = DefaultEnginePreference(
        engineId = EngineId.DEEPSEEK_HARNESS.value,
        fundingKind = "host_account",
        registrationId = activeReg.connectionId.value,
        grantEpoch = activeReg.grantEpoch,
        modelId = draftModel,
        revision = execution.choice.revision,
        parentChatId = execution.choice.parentChatId,
        tools = emptySet(),
        toolsExplicitlyConfigured = true,
    )
    if (!execution.isDsh && (execution.history || execution.bound)) {
        BranchButton(execution, next, close)
        return
    }
    LaunchedEffect(switchRequested, next, execution.editable) {
        if (switchRequested && execution.editable) {
            consumeSwitch()
            if (!execution.isDsh) execution.applyChoice(next) {}
        }
    }
    Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        models.forEach { modelId ->
            val checked = execution.isDsh && execution.choice.modelId == modelId
            Surface(
                shape = KiyoriUiShapes.control,
                color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = checked, enabled = execution.editable, role = Role.RadioButton) {
                        if (!checked) execution.applyChoice(next.copy(modelId = modelId)) {}
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = checked, onClick = null)
                    Text(modelId, modifier = Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

}
