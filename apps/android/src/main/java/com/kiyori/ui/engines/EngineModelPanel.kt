package com.kiyori.ui.engines

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRowIconKind
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.RuntimeLifecycleState
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogModel
import com.kiyori.engine.ipc.antigravity.Operation
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.StoppedFlagState
import com.kiyori.platform.engines.forManagedAccount
import com.kiyori.ui.components.KiyoriSearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Runtime + Model + Effort & Speed selector shared by Agent input bar,
 * Classic input bar, and `/model` slash command.
 *
 * Non-negotiable product invariants enforced here:
 * 1. **Browse-only tabs (F01)**: Clicking Kiyori / Codex / Antigravity / DSH tabs ONLY changes the
 *    browsing tab. It NEVER writes `DefaultEnginePreference`, NEVER auto-selects a model after
 *    catalog loading, and NEVER alters billing source until the user explicitly taps a valid model row
 *    (and confirms any required billing consent or branch creation).
 * 2. **Strict runtime purity & multi-account Codex isolation (zero cross-runtime leakage)**:
 *    - **Kiyori** tab shows ONLY Kiyori's own API & Local models — ZERO Codex models and ZERO
 *      "官方登录 / ChatGPT 套餐" clutter! Only an already-bound legacy `KIYORI + chatgpt_plan`
 *      conversation sees a compact read-only compatibility notice (with expired-grant warning and
 *      one-tap branch back to standard Kiyori API/Local models).
 *    - **Codex** tab defaults cleanly to **Codex Official Login** (`codex_managed`) with multi-account
 *      partition switching (explicit branch when changing identity) and NO two-level source toggle.
 *      Already-bound legacy `chatgpt_plan` Codex threads retain compatibility continuation and offer
 *      explicit inline branch upgrade.
 *    - **DSH** tab consumes [RuntimeStatusProjection.projectDsh] (single source of truth),
 *      separating local host connection, DeepSeek sign-in, and verified session protocol.
 *    - **Antigravity** tab uses the verified account model catalog.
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
            EngineId.ANTIGRAVITY to "Antigravity",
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
        RuntimeWarningBanner(text = execution.editBlockMessage() ?: stringResource(R.string.ex_busy))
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
            KiyoriPureHeaderSection(execution, close)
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
        selectedEngine == EngineId.ANTIGRAVITY -> {
            AntigravityUnifiedModelPanel(execution, close)
        }
    }
}

private fun engineDisplayName(id: EngineId): String = when (id) {
    EngineId.KIYORI -> "Kiyori"
    EngineId.CODEX -> "Codex"
    EngineId.DEEPSEEK_HARNESS -> "DSH"
    EngineId.ANTIGRAVITY -> "Antigravity"
    else -> id.value
}

/**
 * Pure Kiyori header inside the Kiyori tab:
 * - ZERO Codex models, ZERO "官方登录", ZERO ChatGPT OAuth clutter!
 * - Kiyori's own API & Local model list renders directly below in the host drawer.
 * - Only if the current chat is ALREADY bound to a legacy `KIYORI + chatgpt_plan` session,
 *   displays a clean compatibility banner + branch button so legacy history is never broken.
 * - When browsing Kiyori while currently drafting on an unbound external engine (e.g. Codex),
 *   shows an explicit context indicator ("当前使用 Codex") without writing anything until the user
 *   actually picks a Kiyori model below.
 */
@Composable
private fun KiyoriPureHeaderSection(execution: ConversationExecution, close: () -> Unit) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val usingLegacyBuiltInPlan = execution.isKiyori && execution.choice.fundingKind == "chatgpt_plan"
    val activeLegacyPlan = if (usingLegacyBuiltInPlan && execution.bound) {
        overview.registrations.firstOrNull {
            it.hasInferenceGrant &&
                it.connectionId.value == execution.choice.registrationId &&
                it.grantEpoch == execution.choice.grantEpoch
        }
    } else null
    var showBranchConfirm by remember(execution.chatId) { mutableStateOf(false) }

    if (showBranchConfirm) {
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    RuntimeContextSummaryBar(
        summaryText = "Kiyori 原生运行时 · 自有 API 与本地模型",
        activeEngineBadge = if (!execution.isKiyori) "当前使用 ${engineDisplayName(execution.engineId)}" else null,
    )

    if (usingLegacyBuiltInPlan && execution.bound) {
        if (activeLegacyPlan == null) {
            RuntimeWarningBanner(
                text = "当前对话沿用的旧版 ChatGPT 套餐授权已失效，请前往「设置 → 我的账号 → ChatGPT 历史授权」重新授权，或新建分支改用下方 Kiyori 自有 API / 本地模型。",
                isError = true,
            )
        } else {
            RuntimeWarningBanner(
                text = "当前对话沿用旧版直连会话（${execution.choice.modelId ?: "ChatGPT"}）。如需改用下方 Kiyori 自有 API 或本地模型，可新建分支切换。",
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { showBranchConfirm = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("新建 Kiyori 标准模型分支")
        }
        Spacer(Modifier.height(6.dp))
    }
}

/**
 * Unified Antigravity ACP model picker panel (single-layer Material 3 sheet):
 * - Strictly browse-only on tab switch and catalog load (zero silent writes).
 * - Displays real Google account state & companion session capability from [AntigravityAccountOwner].
 * - Supports first-time blank confirmation and existing-history branch creation (with editable
 *   draft preview & mode selector) inline inside the same sheet without stacking AlertDialogs.
 * - Dynamically renders model-reported `thought_level` options when an Antigravity model is active.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AntigravityUnifiedModelPanel(
    execution: ConversationExecution,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val owner = remember(context) { AntigravityAccountOwner.get(context) }
    val overview by owner.overview.collectAsStateWithLifecycle()
    val configured by com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context)
        .bindingRepository.antigravityPreset.collectAsStateWithLifecycle()
    val defaults = com.kiyori.integration.ai.engines.AntigravityConnectionPlugin.forAccount(configured, overview)
    val openAntigravityAccount = com.kiyori.app.ai.navigation.LocalOpenAntigravityAccount.current
    var installCheckTick by remember { mutableIntStateOf(0) }
    val installed = remember(context, overview.checkedAtMillis, overview.sessionServiceSupported, installCheckTick) {
        owner.connector.inspectInstallation()
    }
    val sessionSupported = installed.supportsSession || overview.sessionServiceSupported
    val componentCheckLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        installCheckTick++
        if (result.resultCode != Activity.RESULT_CANCELED) {
            owner.componentChecked(result.resultCode == Activity.RESULT_OK)
        }
    }

    // Refresh catalog once on panel entry only when companion supports session service & cache is absent/expired.
    LaunchedEffect(sessionSupported, overview.connected, overview.registrationId, overview.grantEpoch) {
        if (installed.issue == null && sessionSupported && !overview.report.busy) {
            val cat = overview.catalog
            val expired = cat == null || cat.isExpired(System.currentTimeMillis())
            if (expired && !overview.catalogLoading) {
                owner.refreshCatalog(forceRefresh = false)
            }
        }
    }

    val status = RuntimeStatusProjection.projectAntigravity(
        checking = overview.report.busy,
        componentIssue = installed.issue ?: overview.failure,
        sessionServiceSupported = sessionSupported,
        signedIn = overview.connected,
        catalogLoading = overview.catalogLoading,
        modelCount = overview.catalog?.models?.size ?: 0,
        catalogError = overview.catalogError,
        cliVersion = overview.cliVersion,
    )

    val choice = execution.choice
    val current = choice.takeIf { execution.isAntigravity }
    val catalog = overview.catalog

    var pendingFirstUse by remember(execution.chatId, catalog?.registrationId, catalog?.grantEpoch) {
        mutableStateOf<Pair<AntigravityCatalogModel, DefaultEnginePreference>?>(null)
    }
    var pendingBranch by remember(execution.chatId, catalog?.registrationId, catalog?.grantEpoch) {
        mutableStateOf<Pair<AntigravityCatalogModel, DefaultEnginePreference>?>(null)
    }
    var branchMode by remember(pendingBranch) { mutableIntStateOf(0) }
    var branchDraftText by remember(pendingBranch) { mutableStateOf("") }
    var branchDraftEdited by remember(pendingBranch) { mutableStateOf(false) }

    // Inline review 1: First-time blank conversation confirmation
    pendingFirstUse?.let { (model, candidate) ->
        val thoughtLabel = candidate.effortId?.let { eff ->
            catalog?.levelsFor(model.value)?.firstOrNull { it.value == eff }?.displayName ?: eff
        } ?: "由模型决定"
        InlinePickerReviewSubpage(
            title = "在本对话使用 Antigravity",
            details = listOf(
                "模型" to model.displayName,
                "思考强度" to thoughtLabel,
                "账号来源" to "Google 账号",
                "权限" to antigravityPermissionTitle(CodexPermissionPreset.parse(candidate.permissionPreset)),
                "宿主工具" to if (defaults.connectionEnabled) "按 Antigravity 工具连接设置开放" else "未连接，仅使用原生工具",
            ),
            bodyText = "发送后可能使用当前 Google 账号额度。本次操作不会发送消息。",
            primaryLabel = "使用此模型",
            onConfirm = {
                pendingFirstUse = null
                execution.applyChoice(candidate.copy(firstChatGptPlanConfirmed = true)) { close() }
            },
            onBack = { pendingFirstUse = null },
        )
        return
    }

    // Inline review 2: Existing history branch creation (preserves original conversation!)
    pendingBranch?.let { (model, candidate) ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            InlinePickerReviewSubpage(
                title = "在新分支使用 Antigravity",
                details = listOf(
                    "目标模型" to model.displayName,
                    "权限" to antigravityPermissionTitle(CodexPermissionPreset.parse(candidate.permissionPreset)),
                    "账号来源" to "Google 账号",
                    "原对话处理" to "原对话将完整保留，不带入原历史或工作区",
                ),
                bodyText = "选择要带入新分支的文字内容（创建后仅填入草稿，不会自动发送）。",
                primaryLabel = "创建分支",
                onConfirm = {
                    pendingBranch = null
                    execution.branch?.invoke(candidate.copy(firstChatGptPlanConfirmed = true), branchDraftText)
                    close()
                },
                onBack = { pendingBranch = null },
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    0 to stringResource(R.string.ex_empty),
                    1 to stringResource(R.string.ex_recent),
                    2 to stringResource(R.string.ex_excerpt),
                ).forEach { (idx, label) ->
                    FilterChip(
                        selected = branchMode == idx,
                        onClick = {
                            branchMode = idx
                            if (!branchDraftEdited || branchDraftText.isBlank()) {
                                branchDraftText = branchDraft(execution.messages, idx)
                                branchDraftEdited = false
                            } else {
                                branchDraftText = branchDraft(execution.messages, idx)
                                branchDraftEdited = false
                            }
                        },
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                }
            }
            OutlinedTextField(
                value = branchDraftText,
                onValueChange = {
                    if (it.length <= 12000) {
                        branchDraftText = it
                        branchDraftEdited = true
                    }
                },
                label = { Text("新分支草稿") },
                placeholder = { Text("可编辑需要带入的文字") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 5,
            )
        }
        return
    }

    // Active engine context summary
    RuntimeContextSummaryBar(
        summaryText = "本对话使用 ${engineDisplayName(execution.engineId)}",
        activeEngineBadge = null,
    )

    // In-drawer one-tap launch & verification control card for Antigravity runtime
    val agyBusy = overview.report.busy || overview.catalogLoading
    val agyNeedsWake = installed.issue == null && (
        installed.stopped ||
            overview.canCheckComponent ||
            overview.catalogError?.contains("无法连接") == true ||
            overview.failure?.contains("启动") == true
        )
    val agyBadgeText = when {
        agyBusy -> "校验中…"
        installed.issue != null -> "组件异常"
        !sessionSupported -> "需更新"
        overview.connected && overview.hasUsableCatalog -> "已就绪 · ${overview.catalog?.models?.size ?: 0} 模型"
        overview.connected -> "已连接"
        overview.failed || overview.catalogError != null -> "待排查"
        overview.checkedAtMillis == null -> "未校验"
        else -> "未登录"
    }
    val agyCardSubtitle = when {
        installed.issue != null -> installed.issue
        !sessionSupported -> "当前配套组件不支持会话服务，请更新后使用"
        overview.failure != null -> overview.failure
        overview.catalogError != null -> overview.catalogError
        overview.connected -> overview.cliVersion?.let { "Google 账号已连接 · CLI $it" } ?: "Google 账号与会话服务运行中"
        overview.checkedAtMillis == null -> "可一键启动并校验配套组件，无需进入设置页"
        else -> "组件正常，登录后即可查看当前 Google 账号可用模型"
    }
    RuntimeQuickControlCard(
        title = "Antigravity 运行时",
        subtitle = agyCardSubtitle,
        badgeText = agyBadgeText,
        icon = Icons.Outlined.RocketLaunch,
        isReady = installed.issue == null && sessionSupported && overview.connected && overview.catalogError == null,
        isError = installed.issue != null || overview.failed || overview.catalogError != null,
        busy = agyBusy,
        primaryLabel = when {
            installed.supportsCheck && agyNeedsWake -> "一键启动"
            installed.supportsCheck -> "启动组件"
            else -> "启动并校验"
        },
        primaryEnabled = !agyBusy && installed.issue == null,
        onPrimaryClick = {
            installCheckTick++
            if (installed.supportsCheck) {
                owner.openComponentCheck(
                    launch = { componentCheckLauncher.launch(it) },
                    forceAllowWhenInstalled = true,
                )
            } else {
                owner.start(Operation.CHECK)
            }
        },
        secondaryLabel = "一键校验",
        secondaryEnabled = !agyBusy && installed.issue == null,
        onSecondaryClick = {
            installCheckTick++
            if (overview.connected && sessionSupported && !agyNeedsWake) {
                owner.refreshCatalog(forceRefresh = true)
            } else {
                owner.start(Operation.CHECK)
            }
        },
        manageLabel = if (openAntigravityAccount != null) "账号与设置" else null,
        onManageClick = openAntigravityAccount?.let { open -> { close(); open() } },
    )
    Spacer(Modifier.height(6.dp))

    // State 1: Component missing or untrusted
    if (installed.issue != null) {
        return
    }

    // State 2: Companion installed but old account-only APK without session service
    if (!sessionSupported) {
        return
    }

    // State 3: Not signed in (and not currently loading catalog)
    if (!overview.connected && !overview.catalogLoading && catalog == null) {
        if (overview.checkedAtMillis != null && overview.failure == null && overview.catalogError == null && openAntigravityAccount != null) {
            Button(
                onClick = { close(); openAntigravityAccount() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                shape = KiyoriUiShapes.control,
            ) {
                Text("前往登录 Google 账号")
            }
        }
        return
    }

    // Header row: Available models + explicit Refresh
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "可用模型",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            enabled = !overview.catalogLoading && !overview.report.busy,
            onClick = { owner.refreshCatalog(forceRefresh = true) },
        ) {
            Text(stringResource(R.string.ex_refresh))
        }
    }

    if (overview.catalogLoading || overview.report.busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }

    val models = catalog?.models.orEmpty()
    if (models.isEmpty() && !overview.catalogLoading && !overview.report.busy) {
        Spacer(Modifier.height(4.dp))
        RuntimeWarningBanner(
            text = overview.catalogError ?: status.detailReason ?: "此登录未返回可用模型，请点击刷新重试。",
            isError = overview.catalogError != null,
        )
        return
    }

    var query by remember(catalog?.registrationId) { mutableStateOf("") }
    if (models.size > 6) {
        KiyoriSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
        )
        Spacer(Modifier.height(4.dp))
    }

    val trimmed = query.trim()
    val visibleModels = models.filter {
        trimmed.isEmpty() ||
            it.displayName.contains(trimmed, ignoreCase = true) ||
            it.value.contains(trimmed, ignoreCase = true) ||
            it.groupName.orEmpty().contains(trimmed, ignoreCase = true)
    }

    val regId = catalog?.registrationId ?: overview.registrationId
    val grantEpoch = catalog?.grantEpoch ?: overview.grantEpoch
    val sameBoundIdentity = execution.isAntigravity &&
        current?.registrationId == regId &&
        current?.grantEpoch == grantEpoch
    val needsBranch = (!execution.isAntigravity || !sameBoundIdentity) && (execution.history || execution.bound)
    val supportedEfforts = catalog?.levelsFor(current?.modelId).orEmpty()

    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        var lastGroup: String? = null
        visibleModels.sortedByDescending { it.value == defaults.modelId }.forEach { model ->
            val supportedEfforts = catalog?.levelsFor(model.value).orEmpty()
            val groupLabel = model.groupName?.takeIf { it.isNotBlank() }
            if (groupLabel != null && groupLabel != lastGroup) {
                lastGroup = groupLabel
                Text(
                    text = groupLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp),
                )
            }
            val checked = sameBoundIdentity && current?.modelId == model.value
            val subtitle = buildString {
                if (model.value == defaults.modelId) append("首选模型 · ")
                append("原生工具")
                if (supportedEfforts.isNotEmpty()) append(" · 可选思考强度")
                model.description?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            }
            val candidate = DefaultEnginePreference(
                engineId = EngineId.ANTIGRAVITY.value,
                fundingKind = "host_account",
                registrationId = regId,
                grantEpoch = grantEpoch,
                modelId = model.value,
                effortId = (if (sameBoundIdentity && current?.modelId == model.value) current.effortId
                    else defaults.effortId?.takeIf { defaults.modelId == model.value })
                    ?.takeIf { eff -> supportedEfforts.any { it.value == eff } },
                permissionPreset = if (sameBoundIdentity) choice.permissionPreset else defaults.permissionPreset,
                firstChatGptPlanConfirmed = sameBoundIdentity && choice.firstChatGptPlanConfirmed,
                tools = emptySet(),
                toolsExplicitlyConfigured = true,
                webSearch = "live",
                revision = choice.revision,
                parentChatId = choice.parentChatId,
            )
            UnifiedModelRowItem(
                title = model.displayName,
                subtitle = subtitle,
                iconKind = ModelRowIconKind.SPARK,
                selected = checked,
                enabled = !overview.catalogLoading && execution.editable && !regId.isNullOrBlank() && grantEpoch > 0L,
                onClick = {
                    if (checked) {
                        close()
                        return@UnifiedModelRowItem
                    }
                    when {
                        needsBranch -> {
                            branchMode = 0
                            branchDraftText = ""
                            branchDraftEdited = false
                            pendingBranch = model to candidate
                        }
                        candidate.firstChatGptPlanConfirmed -> {
                            execution.applyChoice(candidate) { close() }
                        }
                        else -> {
                            pendingFirstUse = model to candidate
                        }
                    }
                },
            )
        }
    }

    if (visibleModels.isEmpty() && models.isNotEmpty()) {
        Text(stringResource(R.string.mnn_no_search_results), style = MaterialTheme.typography.bodyMedium)
    }

    // Dynamic thought_level selector when an Antigravity model is active on this conversation
    if (sameBoundIdentity && current?.modelId != null && supportedEfforts.isNotEmpty()) {
        val activeEffort = current.effortId?.takeIf { eff -> supportedEfforts.any { it.value == eff } }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))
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
            FilterChip(
                selected = activeEffort == null,
                enabled = execution.editable && !overview.catalogLoading,
                onClick = {
                    if (activeEffort != null) {
                        execution.applyChoice(current.copy(effortId = null)) {}
                    }
                },
                label = { Text("由模型决定") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            supportedEfforts.forEach { level ->
                val isSelected = activeEffort == level.value
                FilterChip(
                    selected = isSelected,
                    enabled = execution.editable && !overview.catalogLoading,
                    onClick = {
                        if (!isSelected) {
                            execution.applyChoice(current.copy(effortId = level.value)) {}
                        }
                    },
                    label = { Text(level.displayName) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(
        text = "发送时使用当前 Google 账号额度。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private data class CodexSelectableModel(
    val slug: String,
    val displayName: String,
    val supportedEfforts: List<String>,
    val supportsPriorityTier: Boolean,
)

/**
 * Unified Codex panel (Chapter 03.1 & 04.1 / B03-04 / B03-05):
 * - New chats see ONLY Codex Official Login (`codex_managed`) models (zero two-level source toggle!).
 * - Already-bound legacy `chatgpt_plan` Codex threads retain compatibility continuation AND
 *   show an explicit banner explaining that selecting an Official Login model creates a new branch.
 * - Shows a compact native capability status line (Web Search / Native Image / Permission Preset).
 * - Zero automatic selection on tab click or catalog arrival (F01).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexUnifiedModelPanel(
    execution: ConversationExecution,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val diagnostics = assembly.componentDiagnostics
    val overview by directory.chatGpt.collectAsStateWithLifecycle()
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val codexPreset by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()

    LaunchedEffect(diagnostics) {
        diagnostics.onDetailEntered()
    }
    LifecycleResumeEffect(diagnostics) {
        val job = scope.launch { diagnostics.onResume() }
        onPauseOrDispose {
            job.cancel()
            diagnostics.onHostPaused()
        }
    }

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
    val openCodexSettings = com.kiyori.app.ai.navigation.LocalOpenCodexSettings.current
    val caption = managedRec?.let { listOfNotNull(it.title, it.workspaceName).joinToString(" · ") }
    var refreshTick by remember { mutableIntStateOf(0) }

    val codexStatus = RuntimeStatusProjection.projectCodex(
        checking = inspection.checking,
        probe = inspection.result,
        hasOfficialLogin = hasManagedSource,
        hasLegacyPlanOnly = !hasManagedSource && overview.registrations.any { it.hasInferenceGrant },
        activeWorkspaceLabel = managedRec?.workspaceName ?: managedRec?.displayLabel,
    )

    // In-drawer one-tap launch & verification control card for Codex runtime
    val probe = inspection.result
    val installState = probe.state
    val codexInstalled = installState != RuntimeInstallState.NOT_INSTALLED &&
        installState != RuntimeInstallState.BINARY_NOT_BUNDLED
    val codexReady = installState == RuntimeInstallState.READY && probe.issue == null
    val codexBadgeText = when {
        inspection.checking -> "校验中…"
        codexReady -> probe.cliVersion?.let { "已就绪 · $it" } ?: "已就绪"
        !codexInstalled -> "未安装"
        probe.issue != null -> "需排查"
        installState == RuntimeInstallState.VERIFYING -> "未启动"
        else -> "异常"
    }
    val probeIssue = probe.issue
    val codexCardSubtitle = when {
        !codexInstalled -> "请安装与主应用同签名的 Codex 配套组件"
        probeIssue != null -> stringResource(probeIssue.explanation)
        codexReady && hasManagedSource -> "官方登录 · ${caption ?: "已连接"}"
        codexReady && isLegacyBoundPlanThread -> "组件就绪 · 当前会话使用历史套餐连接"
        codexReady -> "组件就绪 · 请先在账号页完成 Codex 官方登录"
        probe.stoppedFlag == StoppedFlagState.STOPPED -> "配套组件处于停止状态，点击一键启动唤醒并校验"
        else -> "可在抽屉内一键启动组件并校验连接与模型目录"
    }
    RuntimeQuickControlCard(
        title = "Codex 运行时",
        subtitle = codexCardSubtitle,
        badgeText = codexBadgeText,
        icon = Icons.Outlined.Terminal,
        isReady = codexReady && (hasManagedSource || isLegacyBoundPlanThread),
        isError = !codexInstalled || probe.issue != null || installState == RuntimeInstallState.INCOMPATIBLE_VERSION,
        busy = inspection.checking,
        primaryLabel = if (probe.supportsSelfCheck) "一键启动" else "启动并校验",
        primaryEnabled = !inspection.checking && codexInstalled,
        onPrimaryClick = {
            if (probe.supportsSelfCheck) {
                if (!diagnostics.beginSelfCheckLaunch()) {
                    Toast.makeText(context, R.string.codex_open_failed, Toast.LENGTH_SHORT).show()
                }
            } else {
                scope.launch {
                    diagnostics.checkComponent(force = true)
                    if (hasManagedSource) refreshTick++
                }
            }
        },
        secondaryLabel = "一键校验",
        secondaryEnabled = !inspection.checking && codexInstalled,
        onSecondaryClick = {
            scope.launch {
                diagnostics.checkComponent(force = true)
                if (hasManagedSource) refreshTick++
            }
        },
        manageLabel = when {
            openAccounts != null && !hasManagedSource -> "前往登录"
            openCodexSettings != null -> "设置"
            openAccounts != null -> "管理账号"
            else -> null
        },
        onManageClick = when {
            openAccounts != null && !hasManagedSource -> ({ close(); openAccounts() })
            openCodexSettings != null -> ({ close(); openCodexSettings() })
            openAccounts != null -> ({ close(); openAccounts() })
            else -> null
        },
    )
    Spacer(Modifier.height(6.dp))

    // Component install / signature check gate
    if (!codexInstalled || installState == RuntimeInstallState.INCOMPATIBLE_VERSION || probe.issue != null) {
        return
    }

    // Inline review states (single-layer sheet, no stacked AlertDialog)
    var pendingConsent by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) { mutableStateOf<Pair<CodexSelectableModel, DefaultEnginePreference>?>(null) }
    var pendingBranch by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) { mutableStateOf<Pair<CodexSelectableModel, DefaultEnginePreference>?>(null) }
    var pendingFastConfirm by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) { mutableStateOf<DefaultEnginePreference?>(null) }

    pendingConsent?.let { (model, candidate) ->
        InlinePickerReviewSubpage(
            title = "确认使用 Codex",
            details = listOf(
                "目标模型" to model.displayName,
                "账号来源" to "Codex 官方登录 · ${caption ?: "未连接"}",
                "作用范围" to "仅当前对话（不修改新对话默认）",
            ),
            bodyText = "本轮将使用 Codex 独立运行时与官方登录账号额度，与 Kiyori 自有 API 配置独立。",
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
                "账号来源" to "Codex 官方登录 · ${caption ?: "未连接"}",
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
            else -> codexStatus.statusSummary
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
            text = "请在「设置 → 我的账号 → Codex」添加账号，或选择已连接的账号。",
        )
        return
    }

    var managedModels by remember(managedRec?.partitionId, managedRec?.grantEpoch) {
        mutableStateOf<List<CodexSelectableModel>>(emptyList())
    }
    var legacyModels by remember(planAccount?.connectionId, planAccount?.grantEpoch) {
        mutableStateOf<List<CodexSelectableModel>>(emptyList())
    }
    var loading by remember(managedRec?.partitionId, planAccount?.connectionId) {
        mutableStateOf(true)
    }

    LaunchedEffect(managedRec?.partitionId, managedRec?.grantEpoch, planAccount?.connectionId, planAccount?.grantEpoch, refreshTick, probe.state) {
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
    if (managedRec != null) {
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
                        append(wsCaption)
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

    // Compact live native capability summary strip (read-only facts from active choice)
    val searchStateLabel = when (nextBase.webSearch) {
        "live" -> "实时"
        "cached" -> "缓存"
        else -> "关闭"
    }
    val nativeImageLabel = if (
        nextBase.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id &&
        nextBase.fundingKind == "codex_managed" &&
        CodexPermissionPreset.parse(nextBase.permissionPreset) != CodexPermissionPreset.READ_ONLY
    ) "已开启" else "关闭"
    val presetLabel = when (CodexPermissionPreset.parse(nextBase.permissionPreset)) {
        CodexPermissionPreset.READ_ONLY -> "只读"
        CodexPermissionPreset.ASK -> "按需询问"
        CodexPermissionPreset.AUTO_REVIEW -> "自动审查"
        CodexPermissionPreset.FULL_ACCESS -> "完全访问"
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = "联网搜索 $searchStateLabel · 原生绘图 $nativeImageLabel · 权限 $presetLabel",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Unified DSH panel consuming [RuntimeStatusProjection.projectDsh] (single source of truth):
 * - Separates local runtime/host connection, DeepSeek sign-in, and verified session protocol.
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

    val status = RuntimeStatusProjection.projectDsh(
        checking = loading,
        hostAvailable = deepSeekOverview.hostAvailable,
        accountSignedIn = deepSeekOverview.activeRegistration?.hasInferenceGrant == true,
        probe = probe,
    )

    RuntimeContextSummaryBar(
        summaryText = status.statusSummary,
        activeEngineBadge = if (!execution.isDsh) "当前使用 ${engineDisplayName(execution.engineId)}" else null,
    )

    if (loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }

    val currentProbe = probe
    val activeReg = deepSeekOverview.activeRegistration
    if (status.lifecycleState != RuntimeLifecycleState.READY || currentProbe == null || activeReg == null) {
        RuntimeWarningBanner(
            text = status.detailReason ?: status.statusSummary,
            isError = status.lifecycleState == RuntimeLifecycleState.LOGIN_REQUIRED,
        )
        return
    }

    val models = currentProbe.availableModels
    val needsBranch = !execution.isDsh && (execution.history || execution.bound)
    var pendingBranchModel by remember(execution.chatId) { mutableStateOf<Pair<String, DefaultEnginePreference>?>(null) }

    pendingBranchModel?.let { (modelId, candidate) ->
        InlinePickerReviewSubpage(
            title = "另开 DSH 对话分支",
            details = listOf(
                "目标模型" to modelId,
                "运行方式" to "DeepSeek Harness · 本机服务",
                "原对话处理" to "保持不变",
            ),
            bodyText = "将新建一条绑定至 DeepSeek Harness 的独立分支，原对话与历史记录不受影响。",
            primaryLabel = "新建分支",
            onConfirm = {
                pendingBranchModel = null
                execution.branch?.invoke(candidate, "")
                close()
            },
            onBack = { pendingBranchModel = null },
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        models.forEach { modelId ->
            val checked = execution.isDsh && execution.choice.modelId == modelId
            val nextChoice = DefaultEnginePreference(
                engineId = EngineId.DEEPSEEK_HARNESS.value,
                fundingKind = "host_account",
                registrationId = activeReg.connectionId.value,
                grantEpoch = activeReg.grantEpoch,
                modelId = modelId,
                tools = emptySet(),
                toolsExplicitlyConfigured = true,
            )
            UnifiedModelRowItem(
                title = modelId,
                subtitle = "DeepSeek Harness · 已验证会话协议",
                iconKind = ModelRowIconKind.HOST,
                selected = checked,
                enabled = execution.editable,
                onClick = {
                    if (checked) {
                        close()
                    } else if (needsBranch) {
                        pendingBranchModel = modelId to nextChoice
                    } else {
                        execution.applyChoice(nextChoice) { close() }
                    }
                },
            )
        }
    }
}

/**
 * Compact in-drawer runtime health & one-tap launch/verify control card shared by Codex and
 * Antigravity tabs inside the "模型与运行时" bottom sheet.
 * Strictly browse-only: launching or verifying the companion never mutates the chat's model choice.
 */
@Composable
private fun RuntimeQuickControlCard(
    title: String,
    subtitle: String?,
    badgeText: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isReady: Boolean,
    isError: Boolean,
    busy: Boolean,
    primaryLabel: String,
    primaryEnabled: Boolean,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String,
    secondaryEnabled: Boolean,
    onSecondaryClick: () -> Unit,
    manageLabel: String? = null,
    onManageClick: (() -> Unit)? = null,
) {
    val containerColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
        isReady -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = when {
        isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
        isReady -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }
    Surface(
        shape = KiyoriUiShapes.card,
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = when {
                        isError -> MaterialTheme.colorScheme.error
                        isReady -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = when {
                        isReady -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isReady && !busy) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = when {
                                isReady -> MaterialTheme.colorScheme.primary
                                isError -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }

            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isReady) {
                    OutlinedButton(
                        enabled = primaryEnabled,
                        onClick = onPrimaryClick,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(primaryLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    FilledTonalButton(
                        enabled = secondaryEnabled,
                        onClick = onSecondaryClick,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(secondaryLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                } else {
                    Button(
                        enabled = primaryEnabled,
                        onClick = onPrimaryClick,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(primaryLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    OutlinedButton(
                        enabled = secondaryEnabled,
                        onClick = onSecondaryClick,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(secondaryLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                if (!manageLabel.isNullOrBlank() && onManageClick != null) {
                    TextButton(
                        onClick = onManageClick,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 38.dp),
                    ) {
                        Icon(Icons.Outlined.Settings, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(manageLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

