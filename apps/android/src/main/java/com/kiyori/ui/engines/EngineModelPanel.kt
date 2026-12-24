package com.kiyori.ui.engines

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.kiyori.capability.engines.RuntimeProfiles
import com.kiyori.capability.engines.RuntimeStatusProjection
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.engine.ipc.antigravity.AntigravityCatalogModel
import com.kiyori.engine.ipc.antigravity.Operation
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.StoppedFlagState
import com.kiyori.platform.engines.forManagedAccount
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.toSemanticTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Runtime + Model + Reasoning selector shared across Agent input bar, Classic input bar,
 * and `/model` slash command.
 *
 * Product invariants enforced here:
 * 1. **Browse-only semantic pill strip**: Switching between Kiyori / Codex / Antigravity / DSH
 *    pills NEVER writes preferences or mutates the current conversation.
 * 2. **Always-visible catalogs across all ready runtimes**: Even while an active conversation is
 *    bound to Codex / Antigravity / DSH, switching to Kiyori (or any other runtime pill) shows its
 *    full model list and settings cards without blocking behind a wall.
 * 3. **One-tap selection with zero redundant confirmation subpages**:
 *    - Blank/new conversation: tapping any runtime's model immediately applies that runtime + model.
 *    - Existing conversation on the SAME runtime/account: tapping another model switches in-place.
 *    - Existing conversation on a DIFFERENT runtime/account: tapping any model immediately opens a
 *      new conversation on that runtime + model while preserving the original conversation.
 *    - Explicit confirmation is reserved strictly for high-cost priority speed ("快速模式").
 * 4. **Unified 3-card layout across all 4 runtimes**:
 *    Card 1: Runtime status & quick control card (Kiyori / Codex / Antigravity / DSH).
 *    Card 2: Available models card (`RuntimeSectionCard`).
 *    Card 3: Reasoning / capability parameters card (`RuntimeSectionCard`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineTabs(
    execution: ConversationExecution,
    selectedEngine: EngineId,
    onSelectEngine: (EngineId) -> Unit,
    close: () -> Unit,
    kiyoriModelSummary: String? = null,
    kiyoriContextSummary: String? = null,
    onManageKiyoriModels: (() -> Unit)? = null,
) {
    val tabs = remember {
        listOf(
            EngineId.KIYORI to RuntimeProfiles.KIYORI.shortBadgeLabel,
            EngineId.CODEX to RuntimeProfiles.CODEX.shortBadgeLabel,
            EngineId.ANTIGRAVITY to RuntimeProfiles.ANTIGRAVITY.shortBadgeLabel,
            EngineId.DEEPSEEK_HARNESS to RuntimeProfiles.DEEPSEEK_HARNESS.shortBadgeLabel,
        )
    }

    RuntimeBrowseTabRow(
        tabs = tabs,
        browseEngine = selectedEngine,
        activeEngine = execution.engineId,
        onSelectBrowseTab = onSelectEngine,
    )

    if (execution.isQuarantined) {
        RuntimeWarningBanner(
            text = execution.quarantinedReason ?: "这条对话的登录来源需要核对，请检查原连接或新建对话。",
            isError = true,
        )
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    if (execution.unknownEngine) {
        RuntimeWarningBanner(
            text = "无法识别此对话的运行方式，你可以查看历史记录或新建对话。",
            isError = true,
        )
        BranchButton(execution, DefaultEnginePreference(), close)
        return
    }

    if (!execution.editable) {
        val crossRuntimeHint = if (selectedEngine != execution.engineId && execution.branch != null) {
            "当前对话执行中；点击下方 ${engineDisplayName(selectedEngine)} 模型可直接新建独立对话，不影响当前任务。"
        } else {
            execution.editBlockMessage() ?: stringResource(R.string.ex_busy)
        }
        RuntimeWarningBanner(text = crossRuntimeHint)
    }
    RunningChats(execution, close)

    when {
        selectedEngine == EngineId.KIYORI -> {
            KiyoriRuntimeHeaderCard(
                execution = execution,
                modelSummary = kiyoriModelSummary,
                contextSummary = kiyoriContextSummary,
                onManageModels = onManageKiyoriModels,
                close = close,
            )
        }
        selectedEngine != EngineId.KIYORI && execution.locked -> {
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

internal fun engineDisplayName(id: EngineId): String = RuntimeProfiles.forEngine(id).shortBadgeLabel

@Composable
private fun runtimeAccentColor(id: EngineId): Color =
    RuntimeProfiles.forEngine(id).badgeAccent.toSemanticTone().resolveColors().icon

/**
 * Unified Kiyori status card (Card 1) aligned visually with Codex / Antigravity / DSH status cards.
 * Never hides Kiyori's model list when the current conversation belongs to an external runtime:
 * instead informs the user clearly that selecting any Kiyori model below will start a new Kiyori
 * conversation while keeping the original conversation intact.
 */
@Composable
private fun KiyoriRuntimeHeaderCard(
    execution: ConversationExecution,
    modelSummary: String?,
    contextSummary: String?,
    onManageModels: (() -> Unit)?,
    close: () -> Unit,
) {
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
    val isCrossRuntimeExisting = (!execution.isKiyori || usingLegacyBuiltInPlan) && (execution.bound || execution.history)
    var showCarrySummary by remember(execution.chatId) { mutableStateOf(false) }

    if (showCarrySummary) {
        InlineCarrySummarySubpage(
            execution = execution,
            targetLabel = "Kiyori",
            candidate = DefaultEnginePreference(),
            onBack = { showCarrySummary = false },
            close = close,
        )
        return
    }

    val subtitle = when {
        isCrossRuntimeExisting && !execution.isKiyori ->
            "当前对话使用 ${engineDisplayName(execution.engineId)}。点击下方任意 Kiyori 模型将自动新建 Kiyori 对话，原对话完整保留。"
        usingLegacyBuiltInPlan && execution.bound ->
            "当前对话沿用旧版直连会话（${execution.choice.modelId ?: "ChatGPT"}）。点击下方自有模型将新建标准 Kiyori 对话。"
        !modelSummary.isNullOrBlank() && !contextSummary.isNullOrBlank() ->
            "$modelSummary · 上下文 $contextSummary"
        !modelSummary.isNullOrBlank() ->
            "当前模型：$modelSummary"
        else ->
            "内置默认运行时 · 支持自有 API 与本地离线模型"
    }

    RuntimeQuickControlCard(
        engineId = EngineId.KIYORI,
        title = "Kiyori 原生运行时",
        subtitle = subtitle,
        badgeText = if (execution.isKiyori) "当前使用 · 就绪" else "内置就绪",
        icon = Icons.Outlined.DataObject,
        isReady = true,
        isError = false,
        busy = false,
        primaryLabel = if (isCrossRuntimeExisting && execution.branch != null) "带摘要新建" else null,
        primaryEnabled = isCrossRuntimeExisting && execution.branch != null,
        onPrimaryClick = { showCarrySummary = true },
        secondaryLabel = null,
        secondaryEnabled = false,
        onSecondaryClick = {},
        manageLabel = if (onManageModels != null) "管理配置" else null,
        onManageClick = onManageModels?.let { open -> { close(); open() } },
    )

    if (usingLegacyBuiltInPlan && execution.bound && activeLegacyPlan == null) {
        RuntimeWarningBanner(
            text = "当前对话沿用的旧版 ChatGPT 套餐授权已失效，请前往「设置 → 我的账号 → ChatGPT 历史授权」重新授权，或直接选择下方 Kiyori 模型新建对话。",
            isError = true,
        )
    }
}

/**
 * Unified Antigravity ACP model picker panel (3-card layout, one-tap selection):
 * - Card 1: Antigravity runtime status & one-tap launch/verify control card
 * - Card 2: Available models card (`RuntimeSectionCard`)
 * - Card 3: Thought level & native capabilities card (`RuntimeSectionCard`)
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
    val configured by EngineAssembly.getInstance(context)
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
    val regId = catalog?.registrationId ?: overview.registrationId
    val grantEpoch = catalog?.grantEpoch ?: overview.grantEpoch
    val sameBoundIdentity = execution.isAntigravity &&
        current?.registrationId == regId &&
        current?.grantEpoch == grantEpoch
    val needsNewConversation = !sameBoundIdentity && (execution.history || execution.bound)
    var carrySummaryTarget by remember(execution.chatId, regId, grantEpoch) {
        mutableStateOf<DefaultEnginePreference?>(null)
    }

    carrySummaryTarget?.let { candidate ->
        InlineCarrySummarySubpage(
            execution = execution,
            targetLabel = "Antigravity",
            candidate = candidate,
            onBack = { carrySummaryTarget = null },
            close = close,
        )
        return
    }

    // Card 1: Antigravity runtime status & quick control card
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
        overview.connected && needsNewConversation ->
            "Google 账号就绪${overview.cliVersion?.let { " · CLI $it" }.orEmpty()} · 点击下方模型将新建 Antigravity 对话并保留原对话"
        overview.connected ->
            overview.cliVersion?.let { "Google 账号已连接 · CLI $it · 消耗当前账号额度" } ?: "Google 账号与会话服务运行中"
        overview.checkedAtMillis == null -> "可一键启动并校验配套组件，无需进入设置页"
        else -> "组件正常，登录后即可查看当前 Google 账号可用模型"
    }
    RuntimeQuickControlCard(
        engineId = EngineId.ANTIGRAVITY,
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
        manageLabel = if (openAntigravityAccount != null) "账号设置" else null,
        onManageClick = openAntigravityAccount?.let { open -> { close(); open() } },
    )

    if (installed.issue != null || !sessionSupported) return

    if (!overview.connected && !overview.catalogLoading && catalog == null) {
        if (overview.checkedAtMillis != null && overview.failure == null && overview.catalogError == null && openAntigravityAccount != null) {
            Button(
                onClick = { close(); openAntigravityAccount() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                shape = KiyoriUiShapes.control,
            ) {
                Text("前往登录 Google 账号")
            }
        }
        return
    }

    val models = catalog?.models.orEmpty()
    val agyAccent = runtimeAccentColor(EngineId.ANTIGRAVITY)

    // Card 2: Available models card
    RuntimeSectionCard(
        title = "可用模型",
        icon = Icons.Outlined.AutoAwesome,
        accentColor = agyAccent,
        badgeText = if (models.isNotEmpty()) "${models.size}" else null,
        trailingAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (needsNewConversation && models.isNotEmpty() && execution.branch != null && !regId.isNullOrBlank() && grantEpoch > 0L) {
                    val preferredModel = models.firstOrNull { it.value == defaults.modelId } ?: models.first()
                    TextButton(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        onClick = {
                            carrySummaryTarget = DefaultEnginePreference(
                                engineId = EngineId.ANTIGRAVITY.value,
                                fundingKind = "host_account",
                                registrationId = regId,
                                grantEpoch = grantEpoch,
                                modelId = preferredModel.value,
                                effortId = defaults.effortId?.takeIf { defaults.modelId == preferredModel.value },
                                permissionPreset = defaults.permissionPreset,
                                firstChatGptPlanConfirmed = true,
                                tools = emptySet(),
                                toolsExplicitlyConfigured = true,
                                webSearch = "live",
                            )
                        },
                    ) {
                        Text("带摘要新建", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(
                    enabled = !overview.catalogLoading && !overview.report.busy,
                    onClick = { owner.refreshCatalog(forceRefresh = true) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.ex_refresh),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
    ) {
        if (overview.catalogLoading || overview.report.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        if (models.isEmpty() && !overview.catalogLoading && !overview.report.busy) {
            RuntimeWarningBanner(
                text = overview.catalogError ?: status.detailReason ?: "此登录未返回可用模型，请点击刷新重试。",
                isError = overview.catalogError != null,
            )
        } else if (models.isNotEmpty()) {
            var query by remember(catalog?.registrationId) { mutableStateOf("") }
            if (models.size > 5) {
                KiyoriSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
                )
            }

            val trimmed = query.trim()
            val visibleModels = models.filter {
                trimmed.isEmpty() ||
                    it.displayName.contains(trimmed, ignoreCase = true) ||
                    it.value.contains(trimmed, ignoreCase = true) ||
                    it.groupName.orEmpty().contains(trimmed, ignoreCase = true)
            }
            val canClickModel = !overview.catalogLoading &&
                !regId.isNullOrBlank() &&
                grantEpoch > 0L &&
                (execution.editable || (needsNewConversation && execution.branch != null))

            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                var lastGroup: String? = null
                visibleModels.sortedByDescending { it.value == defaults.modelId }.forEach { model ->
                    val modelEfforts = catalog?.levelsFor(model.value).orEmpty()
                    val groupLabel = model.groupName?.takeIf { it.isNotBlank() }
                    if (groupLabel != null && groupLabel != lastGroup) {
                        lastGroup = groupLabel
                        Text(
                            text = groupLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 1.dp, start = 4.dp),
                        )
                    }
                    val checked = sameBoundIdentity && current?.modelId == model.value
                    val subtitle = buildString {
                        if (model.value == defaults.modelId) append("首选模型 · ")
                        append("原生工具")
                        if (modelEfforts.isNotEmpty()) append(" · 可调思考强度")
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
                            ?.takeIf { eff -> modelEfforts.any { it.value == eff } },
                        permissionPreset = if (sameBoundIdentity) choice.permissionPreset else defaults.permissionPreset,
                        firstChatGptPlanConfirmed = true,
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
                        enabled = canClickModel,
                        engineId = EngineId.ANTIGRAVITY,
                        onClick = {
                            if (checked) {
                                close()
                            } else {
                                execution.commitModelSelection(
                                    candidate = candidate,
                                    sameRuntimeIdentity = sameBoundIdentity,
                                    close = close,
                                )
                            }
                        },
                    )
                }
            }

            if (visibleModels.isEmpty()) {
                Text(
                    text = stringResource(R.string.mnn_no_search_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // Card 3: Thought level & runtime capabilities card
    val activeEfforts = if (sameBoundIdentity) catalog?.levelsFor(current?.modelId).orEmpty() else emptyList()
    if (models.isNotEmpty()) {
        RuntimeSectionCard(
            title = "思考强度与能力",
            icon = Icons.Outlined.Psychology,
            accentColor = agyAccent,
        ) {
            if (sameBoundIdentity && current?.modelId != null && activeEfforts.isNotEmpty()) {
                val activeEffort = current.effortId?.takeIf { eff -> activeEfforts.any { it.value == eff } }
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
                        modifier = Modifier.heightIn(min = 42.dp),
                    )
                    activeEfforts.forEach { level ->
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
                            modifier = Modifier.heightIn(min = 42.dp),
                        )
                    }
                }
            }
            val permLabel = antigravityPermissionTitle(
                CodexPermissionPreset.parse(if (sameBoundIdentity) choice.permissionPreset else defaults.permissionPreset),
            )
            val bridgeLabel = if (defaults.connectionEnabled) "已开放工具连接" else "仅原生工具"
            Text(
                text = "权限 $permLabel · $bridgeLabel · 发送消耗当前 Google 账号额度",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
 * Unified Codex panel (3-card layout, one-tap selection):
 * - Card 1: Codex runtime status, multi-account partition pills, one-tap launch/verify
 * - Card 2: Available models card (`RuntimeSectionCard`)
 * - Card 3: Reasoning effort, response speed & native capabilities card (`RuntimeSectionCard`)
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

    var pendingFastConfirm by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) {
        mutableStateOf<DefaultEnginePreference?>(null)
    }
    var carrySummaryTarget by remember(execution.chatId, managedRec?.partitionId, managedRec?.grantEpoch) {
        mutableStateOf<DefaultEnginePreference?>(null)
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

    carrySummaryTarget?.let { candidate ->
        InlineCarrySummarySubpage(
            execution = execution,
            targetLabel = "Codex",
            candidate = candidate,
            onBack = { carrySummaryTarget = null },
            close = close,
        )
        return
    }

    val probe = inspection.result
    val installState = probe.state
    val codexInstalled = installState != RuntimeInstallState.NOT_INSTALLED &&
        installState != RuntimeInstallState.BINARY_NOT_BUNDLED
    val codexReady = installState == RuntimeInstallState.READY && probe.issue == null
    val needsNewConversation = (!execution.isCodex || switchIdentity || isLegacyBoundPlanThread) &&
        (execution.history || execution.bound)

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
        codexReady && hasManagedSource && needsNewConversation ->
            "${caption ?: "官方登录"} · 点击下方模型将新建 Codex 对话并保留原对话"
        codexReady && hasManagedSource -> "官方登录 · ${caption ?: "已连接"}"
        codexReady && isLegacyBoundPlanThread -> "组件就绪 · 当前会话使用历史套餐连接"
        codexReady -> "组件就绪 · 请先在账号页完成 Codex 官方登录"
        probe.stoppedFlag == StoppedFlagState.STOPPED -> "配套组件处于停止状态，点击一键启动唤醒并校验"
        else -> "可在抽屉内一键启动组件并校验连接与模型目录"
    }

    val availableAccounts = managedOverview.directory.records.filter { it.authorized }

    // Card 1: Codex runtime status & quick control card (with integrated multi-account selector)
    RuntimeQuickControlCard(
        engineId = EngineId.CODEX,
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
        extraContent = if (availableAccounts.size > 1 || (availableAccounts.isNotEmpty() && managedRec == null)) {
            {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "选择 Codex 账号",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        availableAccounts.forEach { account ->
                            FilterChip(
                                selected = account.partitionId == accountId,
                                onClick = { browsingId = account.partitionId },
                                label = {
                                    Text(
                                        listOfNotNull(
                                            account.title,
                                            account.workspaceName,
                                            "默认".takeIf { account.partitionId == managedOverview.directory.defaultId },
                                        ).joinToString(" · "),
                                    )
                                },
                            )
                        }
                    }
                    if (switchIdentity && (execution.bound || execution.history)) {
                        Text(
                            text = "已切换账号视图，点击下方模型将新建该账号对话并保留原对话。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else null,
    )

    if (!codexInstalled || installState == RuntimeInstallState.INCOMPATIBLE_VERSION || probe.issue != null) {
        return
    }

    if (isLegacyBoundPlanThread) {
        RuntimeWarningBanner(
            text = "此对话沿用原套餐连接，仍可继续对话。点击下方官方登录模型将自动新建官方对话，原对话保持不变。",
        )
    }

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
            } else emptyList()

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
            } else emptyList()
            mList to lList
        }
        managedModels = fetchedManaged
        legacyModels = fetchedLegacy
        loading = false
    }

    val allModels = if (isLegacyBoundPlanThread) legacyModels + managedModels else managedModels
    val base = if (current == null || switchIdentity || isLegacyBoundPlanThread) {
        codexPreset.forManagedAccount(managedRec).copy(revision = choice.revision, parentChatId = choice.parentChatId)
    } else current
    val wsCaption = caption ?: "未连接"
    val codexAccent = runtimeAccentColor(EngineId.CODEX)

    // Card 2: Available models card
    RuntimeSectionCard(
        title = if (isLegacyBoundPlanThread) "兼容会话与官方模型" else "可用模型",
        icon = Icons.Outlined.AutoAwesome,
        accentColor = codexAccent,
        badgeText = if (allModels.isNotEmpty()) "${allModels.size}" else null,
        trailingAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (needsNewConversation && managedRec != null && managedModels.isNotEmpty() && execution.branch != null) {
                    val firstModel = managedModels.first()
                    TextButton(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        onClick = {
                            carrySummaryTarget = base.copy(
                                engineId = EngineId.CODEX.value,
                                fundingKind = "codex_managed",
                                registrationId = null,
                                grantEpoch = managedRec.grantEpoch,
                                managedLoginId = managedRec.partitionId,
                                managedIdentity = managedRec.displayLabel,
                                hostGrantId = null,
                                permissionPreset = "ask",
                                modelId = firstModel.slug,
                                effortId = base.effortId?.takeIf { it in firstModel.supportedEfforts },
                                serviceTier = "standard",
                                firstChatGptPlanConfirmed = true,
                            )
                        },
                    ) {
                        Text("带摘要新建", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(
                    enabled = !loading,
                    onClick = { refreshTick++ },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.ex_refresh),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
    ) {
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        if (allModels.isEmpty() && !loading) {
            RuntimeWarningBanner(text = stringResource(R.string.account_catalog_failed), isError = true)
        } else if (allModels.isNotEmpty()) {
            var query by remember(accountId) { mutableStateOf("") }
            if (allModels.size > 5) {
                KiyoriSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
                )
            }
            val trimmed = query.trim()

            // Legacy compatibility models (if current thread is bound to legacy chatgpt_plan)
            if (isLegacyBoundPlanThread && planAccount != null) {
                val visibleLegacy = legacyModels.filter {
                    trimmed.isEmpty() || it.displayName.contains(trimmed, true) || it.slug.contains(trimmed, true)
                }
                Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    visibleLegacy.forEach { model ->
                        val checked = current?.fundingKind == "chatgpt_plan" && current.modelId == model.slug
                        UnifiedModelRowItem(
                            title = model.displayName,
                            subtitle = "原套餐连接 · 兼容会话",
                            iconKind = ModelRowIconKind.CODE,
                            selected = checked,
                            enabled = !loading && execution.editable,
                            engineId = EngineId.CODEX,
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

            // Codex official login models
            if (managedRec != null) {
                val visibleManaged = managedModels.filter {
                    trimmed.isEmpty() || it.displayName.contains(trimmed, true) || it.slug.contains(trimmed, true)
                }
                if (isLegacyBoundPlanThread && visibleManaged.isNotEmpty()) {
                    Text(
                        text = "官方登录模型（点击新建官方对话）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                val sameOfficialIdentity = execution.isCodex &&
                    !switchIdentity &&
                    !isLegacyBoundPlanThread &&
                    current?.fundingKind == "codex_managed" &&
                    current.managedLoginId == managedRec.partitionId &&
                    current.grantEpoch == managedRec.grantEpoch
                val canClickManaged = !loading && (execution.editable || (needsNewConversation && execution.branch != null))

                Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    visibleManaged.forEach { model ->
                        val checked = sameOfficialIdentity && current?.modelId == model.slug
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
                            firstChatGptPlanConfirmed = true,
                        )
                        UnifiedModelRowItem(
                            title = model.displayName,
                            subtitle = buildString {
                                append(wsCaption)
                                if (model.slug != model.displayName) append(" · ").append(model.slug)
                            },
                            iconKind = ModelRowIconKind.CODE,
                            selected = checked,
                            enabled = canClickManaged,
                            engineId = EngineId.CODEX,
                            onClick = {
                                if (checked) {
                                    close()
                                } else {
                                    execution.commitModelSelection(
                                        candidate = candidate,
                                        sameRuntimeIdentity = sameOfficialIdentity || (!execution.bound && !execution.history),
                                        close = close,
                                    )
                                }
                            },
                        )
                    }
                }
                if (visibleManaged.isEmpty() && !isLegacyBoundPlanThread) {
                    Text(
                        text = stringResource(R.string.mnn_no_search_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // Card 3: Reasoning effort, response speed & native capabilities card (when active Codex model matches)
    if (switchIdentity || (current?.fundingKind == "codex_managed" && current.grantEpoch != managedRec?.grantEpoch)) return
    val activeModel = (if (isLegacyBoundPlanThread) legacyModels else managedModels)
        .firstOrNull { current?.modelId == it.slug } ?: return
    val activeEffort = current?.effortId?.takeIf { it in activeModel.supportedEfforts }
    val activeSpeed = if (current?.serviceTier == "fast" && activeModel.supportsPriorityTier) "fast" else "standard"
    val nextBase = current ?: return

    RuntimeSectionCard(
        title = "推理强度与运行参数",
        icon = Icons.Outlined.Tune,
        accentColor = codexAccent,
    ) {
        if (activeModel.supportedEfforts.isNotEmpty()) {
            Text(
                text = stringResource(R.string.kiyori_engines_selector_effort_step),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                        modifier = Modifier.heightIn(min = 42.dp),
                    )
                }
            }
        }

        if (activeModel.supportsPriorityTier) {
            Text(
                text = "响应速度",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                    modifier = Modifier.heightIn(min = 42.dp),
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
                    modifier = Modifier.heightIn(min = 42.dp),
                )
            }
        }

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
        Text(
            text = "联网搜索 $searchStateLabel · 原生绘图 $nativeImageLabel · 权限 $presetLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Unified DSH panel (Card 1 status card + Card 2 models card, one-tap selection).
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
    var probeTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(deepSeekOverview.activeRegistration?.grantEpoch, probeTick) {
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
    val dshReady = status.lifecycleState == RuntimeLifecycleState.READY
    val dshAccent = runtimeAccentColor(EngineId.DEEPSEEK_HARNESS)
    val needsNewConversation = !execution.isDsh && (execution.history || execution.bound)

    // Card 1: DSH runtime status & quick probe card
    RuntimeQuickControlCard(
        engineId = EngineId.DEEPSEEK_HARNESS,
        title = "DeepSeek Harness 运行时",
        subtitle = if (dshReady && needsNewConversation) {
            "${status.statusSummary} · 点击下方模型将新建 DSH 对话并保留原对话"
        } else {
            status.detailReason ?: status.statusSummary
        },
        badgeText = when {
            loading -> "检测中…"
            dshReady -> "已就绪 · ${probe?.availableModels?.size ?: 0} 模型"
            status.lifecycleState == RuntimeLifecycleState.LOGIN_REQUIRED -> "待登录"
            status.lifecycleState == RuntimeLifecycleState.PROTOCOL_UNVERIFIED -> "协议待验"
            else -> "未配对"
        },
        icon = Icons.Outlined.Hub,
        isReady = dshReady,
        isError = status.lifecycleState == RuntimeLifecycleState.LOGIN_REQUIRED,
        busy = loading,
        primaryLabel = "重新检测",
        primaryEnabled = !loading,
        onPrimaryClick = { probeTick++ },
        secondaryLabel = null,
        secondaryEnabled = false,
        onSecondaryClick = {},
    )

    val currentProbe = probe
    val activeReg = deepSeekOverview.activeRegistration
    if (loading || !dshReady || currentProbe == null || activeReg == null) {
        return
    }

    val models = currentProbe.availableModels
    val sameDshIdentity = execution.isDsh &&
        execution.choice.registrationId == activeReg.connectionId.value &&
        execution.choice.grantEpoch == activeReg.grantEpoch
    val canClickDsh = execution.editable || (needsNewConversation && execution.branch != null)

    // Card 2: Available models card
    RuntimeSectionCard(
        title = "可用模型",
        icon = Icons.Outlined.AutoAwesome,
        accentColor = dshAccent,
        badgeText = "${models.size}",
        trailingAction = {
            IconButton(
                enabled = !loading,
                onClick = { probeTick++ },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.ex_refresh), modifier = Modifier.size(18.dp))
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            models.forEach { modelId ->
                val checked = sameDshIdentity && execution.choice.modelId == modelId
                val nextChoice = DefaultEnginePreference(
                    engineId = EngineId.DEEPSEEK_HARNESS.value,
                    fundingKind = "host_account",
                    registrationId = activeReg.connectionId.value,
                    grantEpoch = activeReg.grantEpoch,
                    modelId = modelId,
                    tools = emptySet(),
                    toolsExplicitlyConfigured = true,
                    firstChatGptPlanConfirmed = true,
                )
                UnifiedModelRowItem(
                    title = modelId,
                    subtitle = "DeepSeek Harness · 本机已验证会话协议",
                    iconKind = ModelRowIconKind.HOST,
                    selected = checked,
                    enabled = canClickDsh,
                    engineId = EngineId.DEEPSEEK_HARNESS,
                    onClick = {
                        if (checked) {
                            close()
                        } else {
                            execution.commitModelSelection(
                                candidate = nextChoice,
                                sameRuntimeIdentity = sameDshIdentity || (!execution.bound && !execution.history),
                                close = close,
                            )
                        }
                    },
                )
            }
        }
    }
}

/**
 * Optional carry-summary branch helper invoked ONLY when the user explicitly taps "带摘要新建".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineCarrySummarySubpage(
    execution: ConversationExecution,
    targetLabel: String,
    candidate: DefaultEnginePreference,
    onBack: () -> Unit,
    close: () -> Unit,
) {
    var branchMode by remember(execution.chatId, targetLabel) { mutableIntStateOf(1) }
    var branchDraftText by remember(execution.chatId, targetLabel) {
        mutableStateOf(branchDraft(execution.messages, 1))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        InlinePickerReviewSubpage(
            title = "携带摘要新建 $targetLabel 对话",
            details = listOf(
                "目标运行时" to targetLabel,
                "原对话处理" to "原对话完整保留，新对话草稿待你确认后发送",
            ),
            bodyText = "可选择带入最近可见消息或提问摘录作为新对话草稿，不会自动发送。",
            primaryLabel = "创建新对话",
            onConfirm = {
                execution.branch?.invoke(candidate.copy(firstChatGptPlanConfirmed = true), branchDraftText)
                close()
            },
            onBack = onBack,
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
                        branchDraftText = branchDraft(execution.messages, idx)
                    },
                    label = { Text(label) },
                    modifier = Modifier.heightIn(min = 40.dp),
                )
            }
        }
        KiyoriOutlinedTextField(
            value = branchDraftText,
            onValueChange = { if (it.length <= 12000) branchDraftText = it },
            label = { Text("新对话草稿") },
            placeholder = { Text("可编辑需要带入的文字") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 5,
        )
    }
}

/**
 * Unified modern Material 3 runtime status & quick control card shared across ALL four runtimes
 * (Kiyori / Codex / Antigravity / DSH) inside the Model & Runtime bottom drawer.
 */
@Composable
private fun RuntimeQuickControlCard(
    engineId: EngineId,
    title: String,
    subtitle: String?,
    badgeText: String,
    icon: ImageVector,
    isReady: Boolean,
    isError: Boolean,
    busy: Boolean,
    primaryLabel: String?,
    primaryEnabled: Boolean,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String?,
    secondaryEnabled: Boolean,
    onSecondaryClick: () -> Unit,
    manageLabel: String? = null,
    onManageClick: (() -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
) {
    val palette = RuntimeProfiles.forEngine(engineId).badgeAccent.toSemanticTone().resolveColors()
    val containerColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
        isReady -> palette.container.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = when {
        isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.38f)
        isReady -> palette.icon.copy(alpha = 0.32f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f)
    }
    val accentTint = when {
        isError -> MaterialTheme.colorScheme.error
        isReady -> palette.icon
        else -> MaterialTheme.colorScheme.onSurfaceVariant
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
                    tint = accentTint,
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
                        isReady -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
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
                                tint = palette.icon,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                isReady -> palette.content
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
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            extraContent?.invoke()

            val hasActions = !primaryLabel.isNullOrBlank() || !secondaryLabel.isNullOrBlank() ||
                (!manageLabel.isNullOrBlank() && onManageClick != null)
            if (hasActions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!primaryLabel.isNullOrBlank()) {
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
                        }
                    }
                    if (!secondaryLabel.isNullOrBlank()) {
                        if (isReady) {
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
}
