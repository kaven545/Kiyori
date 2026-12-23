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
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.engines.EngineId
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Focused Runtime + Source + Model, Effort & Speed selector shared by Agent and Classic input bars.
 *
 * Design guarantees:
 * - Supports Kiyori (Existing API/Local OR ChatGPT Plan direct BuiltInPlan), Codex (ChatGPT Plan OR
 *   Codex Official Login), and DeepSeek Harness (paired local DSH Host).
 * - Never auto-sets `firstChatGptPlanConfirmed = true` without explicit user confirmation when entering
 *   a ChatGPT billing source for the first time.
 * - Speed tier (`标准` / `快速`) is only selectable when the chosen model declares `priority` support
 *   and displays a clear quota/speed note.
 * - No hardcoded fallback model IDs (e.g. removed legacy `"deepseek-chat"` fallback).
 */
@OptIn(ExperimentalLayoutApi::class)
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
    var switchRequested by remember(execution.chatId) { mutableStateOf(false) }

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        tabs.forEachIndexed { i, (engineId, title) ->
            SegmentedButton(
                selected = selectedEngine == engineId,
                enabled = execution.editable,
                onClick = {
                    switchRequested = engineId != execution.engineId
                    onSelectEngine(engineId)
                    if (engineId == EngineId.KIYORI && execution.usesHostedRunner && !execution.bound) {
                        execution.applyChoice(DefaultEnginePreference()) {}
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(title, maxLines = 1) }
        }
    }

    if (execution.isQuarantined) {
        Text(
            text = execution.quarantinedReason ?: "这条对话的登录来源需要核对，请检查原连接或新建对话。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    if (execution.unknownEngine) {
        Text(
            text = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        BranchButton(execution, DefaultEnginePreference(), close)
        return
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
        execution.bound && execution.usesHostedRunner && selectedEngine == EngineId.KIYORI -> {
            BranchButton(execution, DefaultEnginePreference(), close)
        }
        selectedEngine == EngineId.KIYORI -> {
            KiyoriSourceSelector(execution, close)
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

/**
 * Under Kiyori (built-in runtime), allows choosing between the user's Existing API/Local configs
 * and direct ChatGPT Plan (`BuiltInPlan`) when a verified ChatGPT Plan authorization exists.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KiyoriSourceSelector(execution: ConversationExecution, close: () -> Unit) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val activePlan = overview.activeRegistration?.takeIf { it.hasInferenceGrant }
        ?: overview.registrations.firstOrNull { it.hasInferenceGrant }
    val usingBuiltInPlan = execution.isKiyori && execution.choice.fundingKind == "chatgpt_plan"

    if (activePlan == null && !usingBuiltInPlan) return

    var showSwitchBackBranch by remember { mutableStateOf(false) }
    if (showSwitchBackBranch) {
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    var pendingConfirmChoice by remember { mutableStateOf<DefaultEnginePreference?>(null) }
    pendingConfirmChoice?.let { candidate ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingConfirmChoice = null },
            title = { Text(stringResource(R.string.kiyori_engines_confirm_plan_title)) },
            text = { Text(stringResource(R.string.kiyori_engines_confirm_plan_body)) },
            confirmButton = {
                Button(onClick = {
                    pendingConfirmChoice = null
                    execution.applyChoice(candidate.copy(firstChatGptPlanConfirmed = true)) {}
                }) { Text("确认使用") }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmChoice = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = !usingBuiltInPlan,
            enabled = execution.editable,
            onClick = {
                if (usingBuiltInPlan) {
                    if (execution.bound) {
                        showSwitchBackBranch = true
                    } else {
                        execution.applyChoice(
                            DefaultEnginePreference(
                                engineId = EngineId.KIYORI.value,
                                fundingKind = "existing_config",
                            ),
                        ) {}
                    }
                }
            },
            label = { Text("现有 API / 本地") },
            modifier = Modifier.heightIn(min = 40.dp),
        )
        if (activePlan != null) {
            FilterChip(
                selected = usingBuiltInPlan,
                enabled = execution.editable,
                onClick = {
                    if (!usingBuiltInPlan) {
                        val candidate = DefaultEnginePreference(
                            engineId = EngineId.KIYORI.value,
                            fundingKind = "chatgpt_plan",
                            registrationId = activePlan.connectionId.value,
                            grantEpoch = activePlan.grantEpoch,
                            modelId = execution.choice.modelId?.takeIf { execution.choice.fundingKind == "chatgpt_plan" },
                            firstChatGptPlanConfirmed = execution.choice.firstChatGptPlanConfirmed,
                        )
                        if (execution.choice.firstChatGptPlanConfirmed) {
                            execution.applyChoice(candidate) {}
                        } else {
                            pendingConfirmChoice = candidate
                        }
                    }
                },
                label = { Text("ChatGPT 套餐") },
                modifier = Modifier.heightIn(min = 40.dp),
            )
        }
    }

    if (!usingBuiltInPlan) return

    val account = overview.registrations.firstOrNull {
        it.connectionId.value == (execution.choice.registrationId ?: activePlan?.connectionId?.value)
    }
    if (account == null || !account.hasInferenceGrant) {
        Text(
            text = "ChatGPT 套餐授权已失效，请前往「设置 → 我的账号 → ChatGPT 登录」重新授权，或切回现有 API / 本地模型。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        return
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    var catalog by remember(account.connectionId, account.grantEpoch) {
        mutableStateOf(
            directory.cachedCatalog(account.connectionId)?.takeIf {
                it.grantEpoch == account.grantEpoch && !it.isExpired(System.currentTimeMillis())
            },
        )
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
            ) {
                cached
            } else {
                directory.chatGptOwner.refreshCatalog(expectedId).getOrNull()
            }
        }
        if (fetched != null && fetched.connectionId == expectedId && fetched.grantEpoch == expectedEpoch) {
            catalog = fetched
        }
        loading = false
    }

    val models = catalog?.models.orEmpty()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Kiyori 直连 · ChatGPT 套餐模型",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        TextButton(enabled = !loading && execution.editable, onClick = { refreshTick++ }) {
            Text(stringResource(R.string.ex_refresh))
        }
    }
    Text(
        text = "使用 Kiyori 内置工具与记忆直连 ChatGPT 套餐，不依赖 Codex 配套组件。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (models.isEmpty() && !loading) {
        Text(stringResource(R.string.account_catalog_failed), color = MaterialTheme.colorScheme.error)
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        models.forEach { model ->
            val checked = execution.choice.modelId == model.slug
            Surface(
                shape = KiyoriUiShapes.control,
                color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = checked, enabled = !loading && execution.editable, role = Role.RadioButton) {
                        val candidate = execution.choice.copy(
                            engineId = EngineId.KIYORI.value,
                            fundingKind = "chatgpt_plan",
                            registrationId = account.connectionId.value,
                            grantEpoch = account.grantEpoch,
                            configId = null,
                            modelId = model.slug,
                            effortId = execution.choice.effortId?.takeIf { it in model.supportedEfforts },
                        )
                        if (execution.choice.firstChatGptPlanConfirmed) {
                            execution.applyChoice(candidate) {}
                        } else {
                            pendingConfirmChoice = candidate
                        }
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
}

private enum class CodexPanelSource {
    CHATGPT_PLAN,
    CODEX_OFFICIAL,
}

private data class CodexSelectableModel(
    val slug: String,
    val displayName: String,
    val supportedEfforts: List<String>,
    val supportsPriorityTier: Boolean,
)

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
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val managedRec = managedOverview.active
    val codexPreset by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()

    val choice = execution.choice
    val current = choice.takeIf { execution.isCodex }

    val planAccount = overview.registrations.firstOrNull {
        it.connectionId.value == (current?.registrationId ?: codexPreset.registrationId ?: overview.activeRegistration?.connectionId?.value)
    }?.takeIf { it.hasInferenceGrant }
    val hasPlanSource = planAccount != null && (current == null || current.fundingKind != "chatgpt_plan" || current.grantEpoch == planAccount.grantEpoch)
    val hasManagedSource = managedOverview.isConnected && managedRec != null

    // Determine active Codex source: bound chats cannot switch funding source; unbound chats can pick any verified source.
    var selectedSource by remember(execution.chatId, current?.fundingKind, hasManagedSource, hasPlanSource) {
        mutableStateOf(
            when {
                current?.fundingKind == "codex_managed" -> CodexPanelSource.CODEX_OFFICIAL
                current?.fundingKind == "chatgpt_plan" -> CodexPanelSource.CHATGPT_PLAN
                codexPreset.fundingKind == "codex_managed" && hasManagedSource -> CodexPanelSource.CODEX_OFFICIAL
                hasPlanSource -> CodexPanelSource.CHATGPT_PLAN
                hasManagedSource -> CodexPanelSource.CODEX_OFFICIAL
                else -> CodexPanelSource.CHATGPT_PLAN
            },
        )
    }

    if (!execution.bound && hasPlanSource && hasManagedSource) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedSource == CodexPanelSource.CHATGPT_PLAN,
                enabled = execution.editable,
                onClick = { selectedSource = CodexPanelSource.CHATGPT_PLAN },
                label = { Text("ChatGPT 套餐") },
                modifier = Modifier.heightIn(min = 40.dp),
            )
            FilterChip(
                selected = selectedSource == CodexPanelSource.CODEX_OFFICIAL,
                enabled = execution.editable,
                onClick = { selectedSource = CodexPanelSource.CODEX_OFFICIAL },
                label = { Text("Codex 官方登录") },
                modifier = Modifier.heightIn(min = 40.dp),
            )
        }
    }

    val activeSourceReady = when (selectedSource) {
        CodexPanelSource.CHATGPT_PLAN -> hasPlanSource
        CodexPanelSource.CODEX_OFFICIAL -> hasManagedSource
    }

    if (!activeSourceReady) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (selectedSource == CodexPanelSource.CODEX_OFFICIAL) {
                        "Codex 官方登录尚未连接或已失效"
                    } else {
                        stringResource(R.string.ex_account)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = "请前往「设置 → 我的账号 → ChatGPT 登录」完成授权或设备码登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    var models by remember(selectedSource, planAccount?.connectionId, planAccount?.grantEpoch, managedRec?.partitionId) {
        mutableStateOf<List<CodexSelectableModel>>(emptyList())
    }
    var loading by remember(selectedSource, planAccount?.connectionId, planAccount?.grantEpoch, managedRec?.partitionId) {
        mutableStateOf(true)
    }

    LaunchedEffect(selectedSource, planAccount?.connectionId, planAccount?.grantEpoch, managedRec?.partitionId, refreshTick) {
        loading = true
        val fetched: List<CodexSelectableModel> = withContext(Dispatchers.IO) {
            when (selectedSource) {
                CodexPanelSource.CHATGPT_PLAN -> {
                    val acc = planAccount ?: return@withContext emptyList()
                    val cached = directory.cachedCatalog(acc.connectionId)
                    val catalog = if (refreshTick == 0 && cached != null && !cached.isExpired(System.currentTimeMillis()) &&
                        cached.grantEpoch == acc.grantEpoch
                    ) {
                        cached
                    } else {
                        directory.chatGptOwner.refreshCatalog(acc.connectionId).getOrNull()
                    }
                    catalog?.models.orEmpty().map { m: AccountModelEntry ->
                        CodexSelectableModel(
                            slug = m.slug,
                            displayName = m.displayName,
                            supportedEfforts = m.supportedEfforts,
                            supportsPriorityTier = m.supportsPriorityTier,
                        )
                    }
                }
                CodexPanelSource.CODEX_OFFICIAL -> {
                    val cached = managedOverview.catalog?.models.orEmpty()
                    val list = if (refreshTick == 0 && cached.isNotEmpty()) {
                        cached
                    } else {
                        assembly.managedCodexOwner.checkConnection()
                        assembly.managedCodexOwner.overview.value.catalog?.models.orEmpty()
                    }
                    list.filterNot { it.hidden }.map { m ->
                        CodexSelectableModel(
                            slug = m.model,
                            displayName = m.displayName,
                            supportedEfforts = m.supportedReasoningEfforts,
                            supportsPriorityTier = m.supportsPriorityTier,
                        )
                    }
                }
            }
        }
        models = fetched
        loading = false
    }

    var pendingConfirmChoice by remember { mutableStateOf<DefaultEnginePreference?>(null) }
    pendingConfirmChoice?.let { candidate ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingConfirmChoice = null },
            title = { Text("确认使用 Codex 对话") },
            text = {
                Text(
                    if (candidate.fundingKind == "codex_managed") {
                        "此对话将消耗你的 Codex 官方登录账号额度，与 Kiyori API 配置独立。"
                    } else {
                        stringResource(R.string.kiyori_engines_confirm_plan_body)
                    },
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingConfirmChoice = null
                    execution.applyChoice(candidate.copy(firstChatGptPlanConfirmed = true)) {}
                }) { Text("确认使用") }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmChoice = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    var pendingFastConfirm by remember { mutableStateOf<DefaultEnginePreference?>(null) }
    pendingFastConfirm?.let { candidate ->
        KiyoriAlertDialog(
            onDismissRequest = { pendingFastConfirm = null },
            title = { Text("开启快速模式？") },
            text = { Text("快速模式（priority）优先响应，可能按更高倍率消耗账号额度。你可以随时切回标准模式。") },
            confirmButton = {
                Button(onClick = {
                    pendingFastConfirm = null
                    execution.applyChoice(candidate) {}
                }) { Text("开启快速模式") }
            },
            dismissButton = {
                TextButton(onClick = { pendingFastConfirm = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Codex 模型、思考强度与速度",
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
    val selectedSpeed = if (base.serviceTier == "fast" && selectedModel.supportsPriorityTier) "fast" else "standard"
    val branch = !execution.isCodex && (execution.history || execution.bound)

    val next = when (selectedSource) {
        CodexPanelSource.CODEX_OFFICIAL -> {
            val activeManaged = managedRec?.takeIf { it.active && it.grantEpoch > 0L }
            if (activeManaged == null) {
                Text(
                    text = "Codex 官方登录未就绪或授权版本无效，请前往「设置 → 我的账号 → ChatGPT 登录」核对连接。",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                return
            }
            base.copy(
                engineId = EngineId.CODEX.value,
                fundingKind = "codex_managed",
                registrationId = null,
                // S08: Always bind real positive grantEpoch from the verified connection owner; never guess 1L.
                grantEpoch = activeManaged.grantEpoch,
                managedLoginId = activeManaged.partitionId,
                managedIdentity = activeManaged.displayLabel,
                modelId = selectedModel.slug,
                effortId = selectedEffort,
                serviceTier = selectedSpeed,
                firstChatGptPlanConfirmed = base.firstChatGptPlanConfirmed &&
                    execution.choice.fundingKind == "codex_managed" &&
                    execution.choice.managedLoginId == activeManaged.partitionId &&
                    execution.choice.grantEpoch == activeManaged.grantEpoch,
            )
        }
        CodexPanelSource.CHATGPT_PLAN -> {
            val acc = requireNotNull(planAccount)
            base.copy(
                engineId = EngineId.CODEX.value,
                fundingKind = "chatgpt_plan",
                registrationId = acc.connectionId.value,
                grantEpoch = acc.grantEpoch,
                managedLoginId = null,
                managedIdentity = null,
                modelId = selectedModel.slug,
                effortId = selectedEffort,
                serviceTier = selectedSpeed,
                firstChatGptPlanConfirmed = base.firstChatGptPlanConfirmed &&
                    execution.choice.fundingKind == "chatgpt_plan" &&
                    execution.choice.registrationId == acc.connectionId.value &&
                    execution.choice.grantEpoch == acc.grantEpoch,
            )
        }
    }

    // S03/§2: Consent is scoped strictly to the exact funding source + grantEpoch; switching
    // between Codex Official and ChatGPT Plan on an unbound chat requires explicit confirmation.
    val sameSourceAsCurrent = execution.isCodex &&
        execution.choice.fundingKind == next.fundingKind &&
        execution.choice.grantEpoch == next.grantEpoch &&
        if (next.fundingKind == "codex_managed") {
            execution.choice.managedLoginId == next.managedLoginId
        } else {
            execution.choice.registrationId == next.registrationId
        }

    fun applyWithConsent(candidate: DefaultEnginePreference) {
        if (candidate.firstChatGptPlanConfirmed || (execution.bound && sameSourceAsCurrent)) {
            execution.applyChoice(candidate.copy(firstChatGptPlanConfirmed = true)) {}
        } else {
            pendingConfirmChoice = candidate
        }
    }

    LaunchedEffect(switchRequested, loading, next, execution.editable) {
        if (switchRequested && execution.editable && !loading) {
            consumeSwitch()
            if (!branch && !execution.isCodex && (base.modelId == null || base.modelId == selectedModel.slug)) {
                applyWithConsent(next)
            }
        }
    }
    if (branch) {
        BranchButton(execution, next.copy(firstChatGptPlanConfirmed = true), close)
        return
    }
    if (base.modelId != null && base.modelId != selectedModel.slug) {
        Text(stringResource(R.string.ex_model_missing), color = MaterialTheme.colorScheme.error)
    }

    val identityCaption = when (selectedSource) {
        CodexPanelSource.CODEX_OFFICIAL -> listOfNotNull(
            "Codex 官方登录",
            managedRec?.workspaceName ?: managedRec?.displayLabel,
        ).joinToString(" · ")
        CodexPanelSource.CHATGPT_PLAN -> listOfNotNull(
            "ChatGPT 套餐",
            planAccount?.workspaceLabel ?: planAccount?.maskedIdentity ?: planAccount?.displayLabel,
        ).joinToString(" · ")
    }
    Text(identityCaption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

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

    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        visibleModels.forEach { model ->
            val checked = current?.modelId == model.slug &&
                ((selectedSource == CodexPanelSource.CODEX_OFFICIAL && current.fundingKind == "codex_managed") ||
                    (selectedSource == CodexPanelSource.CHATGPT_PLAN && current.fundingKind == "chatgpt_plan"))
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
                        if (!checked) {
                            applyWithConsent(
                                next.copy(
                                    modelId = model.slug,
                                    effortId = selectedEffort?.takeIf { it in model.supportedEfforts },
                                    serviceTier = if (model.supportsPriorityTier) selectedSpeed else "standard",
                                ),
                            )
                        }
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

    // Speed Tier row directly beneath Reasoning Effort.
    Text(
        text = "响应速度",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = selectedSpeed != "fast",
            enabled = execution.editable && !loading,
            onClick = {
                if (selectedSpeed == "fast") {
                    execution.applyChoice(next.copy(serviceTier = "standard")) {}
                }
            },
            label = { Text("标准") },
            modifier = Modifier.heightIn(min = 44.dp),
        )
        FilterChip(
            selected = selectedSpeed == "fast",
            enabled = execution.editable && !loading && selectedModel.supportsPriorityTier,
            onClick = {
                if (selectedSpeed != "fast" && selectedModel.supportsPriorityTier) {
                    pendingFastConfirm = next.copy(serviceTier = "fast")
                }
            },
            label = { Text("快速") },
            modifier = Modifier.heightIn(min = 44.dp),
        )
    }
    Text(
        text = if (selectedModel.supportsPriorityTier) {
            "仅对下一轮生效；快速模式可能消耗更多额度。"
        } else {
            "当前模型仅支持标准速度。"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
        Text("主机未返回可用模型，请在智能体运行时中检查连接。", color = MaterialTheme.colorScheme.error)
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
