package com.kiyori.ui.engines

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRowIconKind
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.forManagedAccount
import com.kiyori.ui.components.KiyoriSearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified Runtime + Model + Effort & Speed selector shared by Agent input bar,
 * Classic input bar, and `/model` slash command (Chapter 03 & 04 / F01 / F18).
 *
 * Non-negotiable product invariants enforced here:
 * 1. **Browse-only tabs (F01)**: Clicking Kiyori / Codex / DSH tabs ONLY changes the browsing
 *    tab. It NEVER writes `DefaultEnginePreference`, NEVER auto-selects a model after catalog
 *    loading, and NEVER alters billing source until the user explicitly taps a valid model row
 *    (and confirms any required billing consent or branch creation).
 * 2. **No two-level source toggles (F18)**:
 *    - Under **Kiyori**, existing API/Local models and already-bound legacy models live
 *      in one unified list with unmistakable source subtitles.
 *    - Under **Codex**, new chats default straight to **Codex Official Login** (`codex_managed`).
 *      Legacy `chatgpt_plan` Codex threads appear ONLY as a compatibility banner/row for chats
 *      already bound to one, offering explicit continue vs new official branch (B03-04 / B03-05).
 *    - Under **DSH**, paired-but-unverified hosts explicitly show "已连接本机服务，尚未验证会话协议"
 *      and never falsely claim chat readiness (B10-02).
 * 3. **Single-layer inline review**: Billing consent and branch creation render inline inside the
 *    same sheet (`InlinePickerReviewSubpage`) instead of stacking a second modal dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineTabs(
    execution: ConversationExecution,
    selectedEngine: EngineId,
    onSelectEngine: (EngineId) -> Unit,
    close: () -> Unit,
) {
    val tabs = remember {
        listOf(
            EngineId.KIYORI to "Kiyori",
            EngineId.CODEX to "Codex",
            EngineId.DEEPSEEK_HARNESS to "DSH",
        )
    }

    RuntimeBrowseTabRow(
        tabs = tabs,
        browseEngine = selectedEngine,
        activeEngine = execution.engineId,
        onSelectBrowseTab = { engineId ->
            // Strictly browse-only (F01): zero writes on tab switch!
            onSelectEngine(engineId)
        },
    )

    if (execution.isQuarantined) {
        Spacer(Modifier.height(8.dp))
        RuntimeWarningBanner(
            text = execution.quarantinedReason ?: "这条对话的登录来源需要核对，请检查原连接或新建对话。",
            isError = true,
        )
        Spacer(Modifier.height(8.dp))
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    if (execution.unknownEngine) {
        Spacer(Modifier.height(8.dp))
        RuntimeWarningBanner(
            text = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
            isError = true,
        )
        Spacer(Modifier.height(8.dp))
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    if (!execution.editable) {
        Spacer(Modifier.height(6.dp))
        RuntimeWarningBanner(text = stringResource(R.string.ex_busy))
    }
    RunningChats(execution, close)

    when {
        execution.bound && execution.usesHostedRunner && selectedEngine == EngineId.KIYORI -> {
            Spacer(Modifier.height(8.dp))
            RuntimeContextSummaryBar(
                summaryText = "当前对话已绑定 ${engineDisplayName(execution.engineId)}，切换至 Kiyori 将新建独立分支。",
                activeEngineBadge = "当前使用 ${engineDisplayName(execution.engineId)}",
            )
            BranchButton(execution, DefaultEnginePreference(), close)
        }
        selectedEngine == EngineId.KIYORI -> {
            KiyoriModelSection(execution, close)
        }
        selectedEngine != EngineId.KIYORI && execution.locked -> {
            Spacer(Modifier.height(8.dp))
            RuntimeWarningBanner(text = stringResource(R.string.ex_locked))
        }
        selectedEngine == EngineId.CODEX -> {
            CodexUnifiedModelPanel(execution, close)
        }
        selectedEngine == EngineId.DEEPSEEK_HARNESS -> {
            DshUnifiedModelPanel(execution, close)
        }
    }
}

private fun engineDisplayName(id: EngineId): String = when (id) {
    EngineId.KIYORI -> "Kiyori"
    EngineId.CODEX -> "Codex"
    EngineId.DEEPSEEK_HARNESS -> "DSH"
    else -> id.value
}

/**
 * Unified Kiyori section showing ChatGPT Plan direct models seamlessly below/alongside
 * existing API & Local model configs — zero two-level source toggle (F18 / Chapter 03.1).
 *
 * When the chat is currently running on an unbound external engine (e.g. Codex), tapping
 * "使用 Kiyori 现有 API / 本地模型" explicitly commits switching back to Kiyori; merely
 * browsing the Kiyori tab performs 0 writes!
 */
@Composable
private fun KiyoriModelSection(execution: ConversationExecution, close: () -> Unit) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val activePlan = overview.registrations.firstOrNull {
        execution.bound && it.hasInferenceGrant && it.connectionId.value == execution.choice.registrationId &&
            it.grantEpoch == execution.choice.grantEpoch
    }
    val usingBuiltInPlan = execution.isKiyori && execution.choice.fundingKind == "chatgpt_plan"
    val usingExistingKiyori = execution.isKiyori && execution.choice.fundingKind != "chatgpt_plan"

    var pendingConsent by remember(execution.chatId) { mutableStateOf<Pair<AccountModelEntry, DefaultEnginePreference>?>(null) }
    var showSwitchBackBranch by remember(execution.chatId) { mutableStateOf(false) }

    if (showSwitchBackBranch) {
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    pendingConsent?.let { (model, candidate) ->
        InlinePickerReviewSubpage(
            title = "确认使用来源",
            details = listOf(
                "目标模型" to model.displayName,
                "费用来源" to "ChatGPT 套餐 · ${activePlan?.workspaceLabel ?: "个人"}",
                "作用范围" to "仅当前对话（不修改新对话默认）",
            ),
            bodyText = "本轮将使用 Kiyori 原生工具与记忆直连 ChatGPT 套餐，不依赖 Codex 配套组件。",
            primaryLabel = "确认选择",
            onConfirm = {
                pendingConsent = null
                execution.applyChoice(candidate.copy(firstChatGptPlanConfirmed = true)) { close() }
            },
            onBack = { pendingConsent = null },
        )
        return
    }

    RuntimeContextSummaryBar(
        summaryText = "选择本轮使用的模型",
        activeEngineBadge = if (!execution.isKiyori) "当前使用 ${engineDisplayName(execution.engineId)}" else null,
    )

    // When currently on an unbound external engine or on BuiltInPlan, offer one explicit row to switch to Kiyori API/Local
    if (!usingExistingKiyori) {
        UnifiedModelRowItem(
            title = "Kiyori 现有 API / 本地模型",
            subtitle = if (usingBuiltInPlan && execution.bound) {
                "另开分支切回普通 API / 本地配置"
            } else {
                "使用你在 Kiyori 中配置的 API 接口或本地模型"
            },
            iconKind = ModelRowIconKind.CLOUD,
            selected = false,
            enabled = execution.editable,
            onClick = {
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
            },
        )
        Spacer(Modifier.height(6.dp))
    }

    if (!usingBuiltInPlan || !execution.bound) return
    val account = activePlan
    if (account == null || !account.hasInferenceGrant) {
        RuntimeWarningBanner(
            text = "ChatGPT 套餐授权已失效，请前往「设置 → 我的账号 → ChatGPT 历史授权」重新授权，或选用上方现有 API / 本地模型。",
            isError = true,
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
    val wsLabel = account.workspaceLabel?.takeIf { it.isNotBlank() } ?: "个人"
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "ChatGPT 套餐 · Kiyori 直连",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(enabled = !loading && execution.editable, onClick = { refreshTick++ }) {
            Text(stringResource(R.string.ex_refresh))
        }
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (models.isEmpty() && !loading) {
        RuntimeWarningBanner(text = stringResource(R.string.account_catalog_failed), isError = true)
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        models.forEach { model ->
            val checked = usingBuiltInPlan && execution.choice.modelId == model.slug
            UnifiedModelRowItem(
                title = model.displayName,
                subtitle = buildString {
                    append("ChatGPT 套餐 · ").append(wsLabel)
                    if (model.slug != model.displayName) append(" · ").append(model.slug)
                },
                iconKind = ModelRowIconKind.SPARK,
                selected = checked,
                enabled = !loading && execution.editable,
                onClick = {
                    if (checked) {
                        close()
                        return@UnifiedModelRowItem
                    }
                    val candidate = execution.choice.copy(
                        engineId = EngineId.KIYORI.value,
                        fundingKind = "chatgpt_plan",
                        registrationId = account.connectionId.value,
                        grantEpoch = account.grantEpoch,
                        configId = null,
                        modelId = model.slug,
                        effortId = execution.choice.effortId?.takeIf { it in model.supportedEfforts },
                    )
                    if (usingBuiltInPlan && execution.choice.firstChatGptPlanConfirmed) {
                        execution.applyChoice(candidate) { close() }
                    } else {
                        pendingConsent = model to candidate
                    }
                },
            )
        }
    }
}

private data class CodexSelectableModel(
    val slug: String,
    val displayName: String,
    val supportedEfforts: List<String>,
    val supportsPriorityTier: Boolean,
)

/**
 * Unified Codex panel (Chapter 03.1 & 04.1 / B03-04 / B03-05):
 * - New chats see ONLY Codex Official Login (`codex_managed`) models (no two-level source toggle!).
 * - Already-bound legacy `chatgpt_plan` Codex threads retain compatibility continuation AND
 *   show an explicit banner explaining that selecting an Official Login model creates a new branch.
 * - Zero automatic selection on tab click or catalog arrival (F01).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexUnifiedModelPanel(
    execution: ConversationExecution,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val inspection by assembly.componentDiagnostics.inspection.collectAsStateWithLifecycle()
    val codexPreset by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()

    val choice = execution.choice
    val current = choice.takeIf { execution.isCodex }
    val isLegacyBoundPlanThread = execution.bound && execution.isCodex && choice.fundingKind == "chatgpt_plan"

    val planAccount = if (isLegacyBoundPlanThread) {
        overview.registrations.firstOrNull {
            it.connectionId.value == choice.registrationId && it.hasInferenceGrant && it.grantEpoch == choice.grantEpoch
        }
    } else null
    val pinnedId = current?.managedLoginId
    var browsingId by remember(execution.chatId, pinnedId) { mutableStateOf(pinnedId) }
    val accountId = browsingId ?: managedOverview.directory.defaultId
    val managedRec = managedOverview.directory.find(accountId)?.takeIf { it.authorized }
    val hasManagedSource = managedRec != null
    val switchIdentity = pinnedId != null && pinnedId != managedRec?.partitionId
    val openAccounts = com.kiyori.app.ai.navigation.LocalOpenCodexAccounts.current
    val caption = managedRec?.let { listOfNotNull(it.title, it.workspaceName).joinToString(" · ") }
    if (openAccounts != null) {
        TextButton(onClick = { close(); openAccounts() }) { Text("管理 Codex 账号") }
    }

    // Component install / signature check banner (Chapter 04.4 / B04-04)
    val installState = inspection.result.state
    if (installState == RuntimeInstallState.NOT_INSTALLED || installState == RuntimeInstallState.BINARY_NOT_BUNDLED) {
        Spacer(Modifier.height(8.dp))
        RuntimeWarningBanner(
            text = "使用 Codex 需要安装配套组件。现有对话和草稿会保留。",
            isError = true,
        )
        return
    }
    if (installState == RuntimeInstallState.INCOMPATIBLE_VERSION || inspection.result.issue != null) {
        Spacer(Modifier.height(8.dp))
        RuntimeWarningBanner(
            text = "组件无法验证，请检查安装来源和版本（设置 → AI 助手 → 智能体运行时 → Codex）。",
            isError = true,
        )
        return
    }

    // Inline review states (single-layer sheet, no stacked AlertDialog)
    var pendingConsent by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) { mutableStateOf<Pair<CodexSelectableModel, DefaultEnginePreference>?>(null) }
    var pendingBranch by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) { mutableStateOf<Pair<CodexSelectableModel, DefaultEnginePreference>?>(null) }
    var pendingFastConfirm by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) { mutableStateOf<DefaultEnginePreference?>(null) }

    pendingConsent?.let { (model, candidate) ->
        InlinePickerReviewSubpage(
            title = "确认使用来源",
            details = listOf(
                "目标模型" to model.displayName,
                "费用来源" to "Codex 官方登录 · ${caption ?: "未连接"}",
                "作用范围" to "仅当前对话（不修改新对话默认）",
            ),
            bodyText = "本轮将使用 Codex 官方登录账号及对应额度，与 Kiyori API 配置独立。",
            primaryLabel = "确认选择",
            onConfirm = {
                pendingConsent = null
                execution.applyChoice(candidate.copy(firstChatGptPlanConfirmed = true)) { close() }
            },
            onBack = { pendingConsent = null },
        )
        return
    }

    pendingBranch?.let { (model, candidate) ->
        InlinePickerReviewSubpage(
            title = "另开对话分支",
            details = listOf(
                "目标模型" to model.displayName,
                "费用来源" to "Codex 官方登录 · ${caption ?: "未连接"}",
                "原对话处理" to "保持不变，不跨身份续接原线程",
            ),
            bodyText = "只带入当前未发送的草稿。历史、附件、权限及原线程不会自动带入。",
            primaryLabel = "新建分支并选择",
            onConfirm = {
                pendingBranch = null
                execution.branch?.invoke(candidate.copy(firstChatGptPlanConfirmed = true), "")
                close()
            },
            onBack = { pendingBranch = null },
        )
        return
    }

    pendingFastConfirm?.let { candidate ->
        InlinePickerReviewSubpage(
            title = "开启快速模式",
            details = listOf(
                "响应速度" to "快速（priority）",
                "生效范围" to "仅对下一轮生效",
            ),
            bodyText = "快速模式优先响应，可能按更高倍率消耗账号额度。你可以随时切回标准模式。",
            primaryLabel = "开启快速模式",
            onConfirm = {
                pendingFastConfirm = null
                execution.applyChoice(candidate) {}
            },
            onBack = { pendingFastConfirm = null },
        )
        return
    }

    // Context summary header
    val wsCaption = caption ?: "未连接"
    val available = managedOverview.directory.records.filter { it.authorized }
    if (available.size > 1 || (available.isNotEmpty() && managedRec == null)) {
        Text("本次使用的账号", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            available.forEach { account ->
                FilterChip(
                    selected = account.partitionId == accountId,
                    onClick = { browsingId = account.partitionId },
                    label = {
                        Text(listOfNotNull(account.title, account.workspaceName,
                            "默认".takeIf { account.partitionId == managedOverview.directory.defaultId },
                        ).joinToString(" · "))
                    },
                )
            }
        }
        if (switchIdentity && (execution.bound || execution.history)) {
            Text("选择模型后将另开分支，原对话继续使用原账号。", style = MaterialTheme.typography.bodySmall)
        }
    }
    RuntimeContextSummaryBar(
        summaryText = when {
            isLegacyBoundPlanThread -> "当前会话 · 原套餐连接（兼容模式）"
            hasManagedSource -> "$wsCaption · 官方登录"
            else -> "尚未选择可用账号"
        },
        activeEngineBadge = if (!execution.isCodex) "当前使用 ${engineDisplayName(execution.engineId)}" else null,
    )

    if (isLegacyBoundPlanThread) {
        RuntimeWarningBanner(
            text = "此对话沿用原套餐连接，仍可继续对话。选择官方登录模型会另开分支，原对话保持不变。",
        )
        Spacer(Modifier.height(6.dp))
    }

    // If neither official login nor legacy bound plan is ready, show clean empty state (Chapter 04.4)
    if (!hasManagedSource && !isLegacyBoundPlanThread) {
        RuntimeWarningBanner(
            text = "请在「我的账号 → OpenAI → Codex」添加账号，或选择已连接的账号。",
        )
        return
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    var managedModels by remember(managedRec?.partitionId, managedRec?.grantEpoch) {
        mutableStateOf<List<CodexSelectableModel>>(emptyList())
    }
    var legacyModels by remember(planAccount?.connectionId, planAccount?.grantEpoch) {
        mutableStateOf<List<CodexSelectableModel>>(emptyList())
    }
    var loading by remember(managedRec?.partitionId, planAccount?.connectionId) {
        mutableStateOf(true)
    }

    LaunchedEffect(managedRec?.partitionId, managedRec?.grantEpoch, planAccount?.connectionId, planAccount?.grantEpoch, refreshTick) {
        loading = true
        val (fetchedManaged, fetchedLegacy) = withContext(Dispatchers.IO) {
            val mList = if (hasManagedSource) {
                val cached = managedOverview.catalogFor(accountId)?.models.orEmpty()
                val raw = if (refreshTick == 0 && cached.isNotEmpty()) {
                    cached
                } else {
                    assembly.managedCodexOwner.checkConnection(accountId)
                    assembly.managedCodexOwner.overview.value.catalogFor(accountId)?.models.orEmpty()
                }
                raw.filterNot { it.hidden }.map { m ->
                    CodexSelectableModel(
                        slug = m.model,
                        displayName = m.displayName,
                        supportedEfforts = m.supportedReasoningEfforts,
                        supportsPriorityTier = m.supportsPriorityTier,
                    )
                }
            } else {
                emptyList()
            }

            val lList = if (isLegacyBoundPlanThread && planAccount != null) {
                val cached = directory.cachedCatalog(planAccount.connectionId)
                val cat = if (refreshTick == 0 && cached != null && !cached.isExpired(System.currentTimeMillis()) &&
                    cached.grantEpoch == planAccount.grantEpoch
                ) {
                    cached
                } else {
                    directory.chatGptOwner.refreshCatalog(planAccount.connectionId).getOrNull()
                }
                cat?.models.orEmpty().map { m: AccountModelEntry ->
                    CodexSelectableModel(
                        slug = m.slug,
                        displayName = m.displayName,
                        supportedEfforts = m.supportedEfforts,
                        supportsPriorityTier = m.supportsPriorityTier,
                    )
                }
            } else {
                emptyList()
            }
            mList to lList
        }
        managedModels = fetchedManaged
        legacyModels = fetchedLegacy
        loading = false
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (isLegacyBoundPlanThread) "兼容会话与官方模型" else "可用模型",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(enabled = !loading && execution.editable, onClick = { refreshTick++ }) {
            Text(stringResource(R.string.ex_refresh))
        }
    }
    if (loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }

    val allModels = if (isLegacyBoundPlanThread) legacyModels + managedModels else managedModels
    if (allModels.isEmpty() && !loading) {
        RuntimeWarningBanner(text = stringResource(R.string.account_catalog_failed), isError = true)
        return
    }

    var query by remember(accountId) { mutableStateOf("") }
    if (allModels.size > 6) {
        KiyoriSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
        )
        Spacer(Modifier.height(4.dp))
    }

    val base = if (current == null || switchIdentity || isLegacyBoundPlanThread) {
        codexPreset.forManagedAccount(managedRec).copy(revision = choice.revision, parentChatId = choice.parentChatId)
    } else current
    val needsBranchForSwitch = (!execution.isCodex || switchIdentity) && (execution.history || execution.bound)
    val trimmed = query.trim()

    // 1. Legacy bound compatibility rows (ONLY when this conversation is already bound to legacy chatgpt_plan)
    if (isLegacyBoundPlanThread && planAccount != null) {
        val visibleLegacy = legacyModels.filter {
            trimmed.isEmpty() || it.displayName.contains(trimmed, true) || it.slug.contains(trimmed, true)
        }
        Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            visibleLegacy.forEach { model ->
                val checked = current?.fundingKind == "chatgpt_plan" && current.modelId == model.slug
                UnifiedModelRowItem(
                    title = model.displayName,
                    subtitle = "原套餐连接 · 兼容会话",
                    iconKind = ModelRowIconKind.CODE,
                    selected = checked,
                    enabled = !loading && execution.editable,
                    onClick = {
                        if (checked) {
                            close()
                            return@UnifiedModelRowItem
                        }
                        val nextPref = choice.copy(
                            engineId = EngineId.CODEX.value,
                            fundingKind = "chatgpt_plan",
                            registrationId = planAccount.connectionId.value,
                            grantEpoch = planAccount.grantEpoch,
                            managedLoginId = null,
                            managedIdentity = null,
                            modelId = model.slug,
                            effortId = choice.effortId?.takeIf { it in model.supportedEfforts },
                            serviceTier = if (model.supportsPriorityTier) choice.serviceTier else "standard",
                            firstChatGptPlanConfirmed = true,
                        )
                        execution.applyChoice(nextPref) { close() }
                    },
                )
            }
        }
    }

    // 2. Codex Official Login models (primary path for all new chats & official upgrade branches)
    if (hasManagedSource && managedRec != null) {
        val visibleManaged = managedModels.filter {
            trimmed.isEmpty() || it.displayName.contains(trimmed, true) || it.slug.contains(trimmed, true)
        }
        if (isLegacyBoundPlanThread && visibleManaged.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "升级到官方登录（新建分支）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
        }
        Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            visibleManaged.forEach { model ->
                val checked = current?.fundingKind == "codex_managed" &&
                    current.managedLoginId == managedRec.partitionId && current.grantEpoch == managedRec.grantEpoch &&
                    current.modelId == model.slug
                val candidate = base.copy(
                    engineId = EngineId.CODEX.value,
                    fundingKind = "codex_managed",
                    registrationId = null,
                    // S08: Always bind authoritative positive grantEpoch; never guess 1L.
                    grantEpoch = managedRec.grantEpoch,
                    managedLoginId = managedRec.partitionId,
                    managedIdentity = managedRec.displayLabel,
                    hostGrantId = base.hostGrantId.takeUnless { switchIdentity || isLegacyBoundPlanThread },
                    permissionPreset = if (switchIdentity || isLegacyBoundPlanThread) "ask" else base.permissionPreset,
                    modelId = model.slug,
                    effortId = base.effortId?.takeIf { it in model.supportedEfforts },
                    serviceTier = if (model.supportsPriorityTier && base.serviceTier == "fast") "fast" else "standard",
                    firstChatGptPlanConfirmed = base.firstChatGptPlanConfirmed &&
                        execution.isCodex &&
                        execution.choice.fundingKind == "codex_managed" &&
                        execution.choice.managedLoginId == managedRec.partitionId &&
                        execution.choice.grantEpoch == managedRec.grantEpoch,
                )
                UnifiedModelRowItem(
                    title = model.displayName,
                    subtitle = buildString {
                        append("官方登录 · ").append(wsCaption)
                        if (model.slug != model.displayName) append(" · ").append(model.slug)
                    },
                    iconKind = ModelRowIconKind.CODE,
                    selected = checked,
                    enabled = !loading && execution.editable,
                    onClick = {
                        if (checked) {
                            close()
                            return@UnifiedModelRowItem
                        }
                        when {
                            isLegacyBoundPlanThread || needsBranchForSwitch -> {
                                pendingBranch = model to candidate
                            }
                            candidate.firstChatGptPlanConfirmed -> {
                                execution.applyChoice(candidate) { close() }
                            }
                            else -> {
                                pendingConsent = model to candidate
                            }
                        }
                    },
                )
            }
        }
        if (visibleManaged.isEmpty() && !isLegacyBoundPlanThread) {
            Text(stringResource(R.string.mnn_no_search_results), style = MaterialTheme.typography.bodyMedium)
        }
    }

    // Effort & Speed footer — shown ONLY when a Codex model is actively selected on this conversation
    if (switchIdentity || (current?.fundingKind == "codex_managed" && current.grantEpoch != managedRec?.grantEpoch)) return
    val activeModel = (if (isLegacyBoundPlanThread) legacyModels else managedModels)
        .firstOrNull { current?.modelId == it.slug } ?: return
    val activeEffort = current?.effortId?.takeIf { it in activeModel.supportedEfforts }
    val activeSpeed = if (current?.serviceTier == "fast" && activeModel.supportsPriorityTier) "fast" else "standard"
    val nextBase = current ?: return

    Spacer(Modifier.height(10.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    Spacer(Modifier.height(8.dp))

    if (activeModel.supportedEfforts.isNotEmpty()) {
        Text(
            text = stringResource(R.string.kiyori_engines_selector_effort_step),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (listOf<String?>(null) + activeModel.supportedEfforts).forEach { level ->
                val isSelected = activeEffort == level
                FilterChip(
                    selected = isSelected,
                    enabled = execution.editable && !loading,
                    onClick = { if (!isSelected) execution.applyChoice(nextBase.copy(effortId = level)) {} },
                    label = { Text(level ?: stringResource(R.string.ex_auto)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }

    if (activeModel.supportsPriorityTier) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = "响应速度",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = activeSpeed != "fast",
                enabled = execution.editable && !loading,
                onClick = {
                    if (activeSpeed == "fast") {
                        execution.applyChoice(nextBase.copy(serviceTier = "standard")) {}
                    }
                },
                label = { Text("标准") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            FilterChip(
                selected = activeSpeed == "fast",
                enabled = execution.editable && !loading,
                onClick = {
                    if (activeSpeed != "fast") {
                        pendingFastConfirm = nextBase.copy(serviceTier = "fast")
                    }
                },
                label = { Text("快速") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
        Text(
            text = "仅对下一轮生效；快速模式可能消耗更多额度。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Unified DSH panel (Chapter 04.4 & 09.3 / F01 / B10-02):
 * - Separates local pairing, account sign-in, and verified session protocol.
 * - NEVER auto-commits a model when browsing the DSH tab!
 */
@Composable
private fun DshUnifiedModelPanel(
    execution: ConversationExecution,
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

    RuntimeContextSummaryBar(
        summaryText = "DeepSeek Harness · 本机实验连接",
        activeEngineBadge = if (!execution.isDsh) "当前使用 ${engineDisplayName(execution.engineId)}" else null,
    )

    if (loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }

    val currentProbe = probe
    val activeReg = deepSeekOverview.activeRegistration
    if (currentProbe == null || !currentProbe.hostPaired) {
        RuntimeWarningBanner(
            text = "尚未连接本机 DSH 服务。请前往「设置 → 我的账号 → DeepSeek」输入启动链接完成连接。",
        )
        return
    }
    if (!currentProbe.accountSignedIn || activeReg == null) {
        RuntimeWarningBanner(
            text = "已连接本机服务，但 DeepSeek 账号尚未登录。",
            isError = true,
        )
        return
    }
    if (!currentProbe.sessionProtocolSupported || !currentProbe.sessionTransportVerified) {
        RuntimeWarningBanner(
            text = "已连接本机服务，尚未验证会话协议。完成连接后仍需验证选模、事件流和恢复能力，当前不可发送对话。",
        )
        return
    }

    val models = currentProbe.availableModels
    if (models.isEmpty()) {
        RuntimeWarningBanner(text = "主机未返回可用模型，请在智能体运行时中检查连接。", isError = true)
        return
    }

    val needsBranch = !execution.isDsh && (execution.history || execution.bound)
    var pendingBranchModel by remember(execution.chatId) { mutableStateOf<String?>(null) }

    pendingBranchModel?.let { modelId ->
        val next = DefaultEnginePreference(
            engineId = EngineId.DEEPSEEK_HARNESS.value,
            fundingKind = "host_account",
            registrationId = activeReg.connectionId.value,
            grantEpoch = activeReg.grantEpoch,
            modelId = modelId,
            revision = execution.choice.revision,
            parentChatId = execution.choice.parentChatId,
            tools = emptySet(),
            toolsExplicitlyConfigured = true,
        )
        InlinePickerReviewSubpage(
            title = "另开对话分支",
            details = listOf(
                "目标模型" to modelId,
                "费用来源" to "本机 DSH 服务",
            ),
            bodyText = "只带入当前草稿，原对话保持不变。历史、附件和权限不会自动带入。",
            primaryLabel = "新建分支并选择",
            onConfirm = {
                pendingBranchModel = null
                execution.branch?.invoke(next, "")
                close()
            },
            onBack = { pendingBranchModel = null },
        )
        return
    }

    Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        models.forEach { modelId ->
            val checked = execution.isDsh && execution.choice.modelId == modelId
            UnifiedModelRowItem(
                title = modelId,
                subtitle = "本机 DSH · 已验证会话协议",
                iconKind = ModelRowIconKind.HOST,
                selected = checked,
                enabled = execution.editable,
                onClick = {
                    if (checked) {
                        close()
                        return@UnifiedModelRowItem
                    }
                    if (needsBranch) {
                        pendingBranchModel = modelId
                    } else {
                        val next = DefaultEnginePreference(
                            engineId = EngineId.DEEPSEEK_HARNESS.value,
                            fundingKind = "host_account",
                            registrationId = activeReg.connectionId.value,
                            grantEpoch = activeReg.grantEpoch,
                            modelId = modelId,
                            revision = execution.choice.revision,
                            parentChatId = execution.choice.parentChatId,
                            tools = emptySet(),
                            toolsExplicitlyConfigured = true,
                        )
                        execution.applyChoice(next) { close() }
                    }
                },
            )
        }
    }
}
