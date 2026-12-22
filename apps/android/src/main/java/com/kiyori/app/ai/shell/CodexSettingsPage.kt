package com.kiyori.app.ai.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.integration.ai.engines.EngineToolCatalog
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Codex Engine Settings Page:
 * 1. Status summary card with single primary CTA
 * 2. Connection (ChatGPT Workspace)
 * 3. New Conversation Defaults (Model & Effort, Permissions, Web Search, Supplementary Guidance)
 * 4. Advanced (Reasoning summary, verbosity, service tier, follow-up mode, V8 code mode, workspace, config preview, Tool Connections link)
 *
 * Tool visibility groups and drawing providers live solely in "扩展 → 引擎工具连接".
 * Normal new chats always start with Kiyori; settings here only apply to new Codex conversations.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexSettingsPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    onOpenEngineToolConnections: () -> Unit = onOpenToolPermissions,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()

    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val connector = remember(context) { RuntimeConnector(context) }

    val pref by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    var probe by remember { mutableStateOf(connector.inspectInstalledStatic()) }
    var probing by remember { mutableStateOf(false) }
    var showConfigPreview by remember { mutableStateOf(false) }
    var confirmFullAccessDefault by remember { mutableStateOf(false) }
    var catalogRefreshTick by remember { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf<AccountModelCatalog?>(null) }
    var loadingCatalog by remember { mutableStateOf(false) }

    val proxySummary = remember(context) { HostCodexProxyRelay.currentProxySummary(context) }
    val activeAccount = chatGptOverview.registrations.firstOrNull { it.connectionId.value == pref.registrationId }
        ?: chatGptOverview.activeRegistration

    LaunchedEffect(activeAccount?.connectionId, activeAccount?.grantEpoch, catalogRefreshTick) {
        val acc = activeAccount?.takeIf { it.hasInferenceGrant } ?: run {
            catalog = null
            return@LaunchedEffect
        }
        loadingCatalog = true
        val expectedId = acc.connectionId
        val expectedEpoch = acc.grantEpoch
        val fetched = withContext(Dispatchers.IO) {
            val cached = directory.cachedCatalog(expectedId)
            if (catalogRefreshTick == 0 && cached != null && !cached.isExpired(System.currentTimeMillis()) &&
                cached.grantEpoch == expectedEpoch
            ) cached
            else directory.chatGptOwner.refreshCatalog(expectedId).getOrNull()
        }
        // Discard stale callbacks if account or epoch switched while fetching.
        if (fetched == null || (fetched.connectionId == expectedId && fetched.grantEpoch == expectedEpoch)) {
            catalog = fetched
        }
        loadingCatalog = false
    }

    fun updatePreset(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        scope.launch(Dispatchers.IO) {
            assembly.bindingRepository.updateCodexPreset(transform = transform)
        }
    }

    var guidanceDraft by remember(pref.guidance) { mutableStateOf(pref.guidance) }
    var workspaceDraft by remember(pref.defaultWorkspaceDir) { mutableStateOf(pref.defaultWorkspaceDir) }

    if (confirmFullAccessDefault) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmFullAccessDefault = false },
            title = { Text("确认设为默认「完全访问」") },
            text = { Text("此后新建的 Codex 对话将在已授权范围内减少操作前询问。付费生图、系统授权、显式禁止工具与敏感路径限制仍然生效。") },
            confirmButton = {
                Button(onClick = {
                    confirmFullAccessDefault = false
                    updatePreset { it.copy(permissionPreset = CodexPermissionPreset.FULL_ACCESS.id) }
                }) { Text("确认启用") }
            },
            dismissButton = {
                TextButton(onClick = { confirmFullAccessDefault = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }

    if (showConfigPreview) {
        val preset = CodexPermissionPreset.parse(pref.permissionPreset)
        val previewToml = buildString {
            appendLine("# Kiyori 托管生效策略（只读检视）")
            appendLine("""approval_policy = "${preset.approvalPolicy}"""")
            preset.approvalsReviewer?.let { appendLine("""approvals_reviewer = "$it"""") }
            appendLine("""sandbox_mode = "${preset.sandboxMode}"""")
            appendLine("""web_search = "${pref.webSearch}"""")
            appendLine("""model_verbosity = "${pref.outputVerbosity}"""")
            appendLine("""reasoning_summary = "${pref.reasoningSummary}"""")
            appendLine("""service_tier = "${pref.serviceTier}"""")
            appendLine()
            appendLine("[features]")
            appendLine("shell_tool = false # 经由 Kiyori 宿主能力桥受控托管")
            appendLine("view_image = true")
            appendLine("code_mode = ${pref.codeModeEnabled}")
            appendLine()
            appendLine("[kiyori_tool_connections]")
            appendLine("enabled_groups = [${pref.tools.sorted().joinToString { "\"$it\"" }}]")
            appendLine("""image_source = "${pref.imageSourceMode}"""")
            appendLine("""image_provider = "${pref.imageProviderId.orEmpty()}"""")
            appendLine("""web_search_provider = "${pref.webSearchProviderId.orEmpty()}"""")
            appendLine("""network_route = "$proxySummary"""")
        }
        KiyoriAlertDialog(
            onDismissRequest = { showConfigPreview = false },
            title = { Text("当前生效 config.toml") },
            text = {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = previewToml,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showConfigPreview = false }) { Text(stringResource(android.R.string.ok)) }
            },
        )
    }

    KiyoriCollapsingSettingsPage(
        title = "Codex",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        // 1. Status Summary with single most effective CTA
        item(key = "codex_status_summary") {
            val triggerProbe: () -> Unit = {
                if (!probing) {
                    probing = true
                    scope.launch { try { probe = connector.probeLive() } finally { probing = false } }
                }
            }
            val refreshModels: () -> Unit = { catalogRefreshTick++ }
            val (statusSummary, ctaLabel, ctaAction) = when {
                probe.state == RuntimeInstallState.NOT_INSTALLED -> Triple("未安装 Codex 配套组件", "重新检测", triggerProbe)
                probe.issue?.stage == 2 -> Triple("配套组件签名不匹配，已阻断运行", "重新检测", triggerProbe)
                probe.state != RuntimeInstallState.READY -> Triple("配套组件待检测或未就绪", "重新检测", triggerProbe)
                activeAccount == null -> Triple("配套组件可用 · 账号未连接", "连接账号", onOpenAccounts)
                !activeAccount.hasInferenceGrant -> Triple("配套组件可用 · 仅身份登录，待授权套餐", "授权套餐使用", onOpenAccounts)
                catalog?.models.isNullOrEmpty() && !loadingCatalog -> Triple("配套组件与账号已就绪 · 模型目录待拉取", "刷新模型", refreshModels)
                else -> Triple("配套组件与 ChatGPT 套餐已就绪", "管理账号", onOpenAccounts)
            }

            CodexSettingsCard(
                title = "运行状态",
                subtitle = statusSummary,
                icon = Icons.Outlined.Terminal,
                tone = if (probe.state == RuntimeInstallState.READY && activeAccount?.hasInferenceGrant == true) {
                    KiyoriSemanticTone.GREEN
                } else {
                    KiyoriSemanticTone.ORANGE
                },
            ) {
                if (probing) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = probe.cliVersion?.let { "Codex CLI $it" } ?: "独立 UID Codex 运行时",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(proxySummary, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                    Button(
                        enabled = !probing,
                        onClick = ctaAction,
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) { Text(ctaLabel) }
                }
            }
        }

        // 2. Connection (ChatGPT Workspace selector)
        item(key = "codex_connection") {
            CodexSettingsCard(
                title = "连接",
                subtitle = "按工作区保存新对话默认值，仅持有引用不复制凭据",
                icon = Icons.Outlined.GppGood,
                tone = KiyoriSemanticTone.BLUE,
            ) {
                if (chatGptOverview.registrations.isEmpty()) {
                    OutlinedButton(onClick = onOpenAccounts, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("连接 ChatGPT 账号")
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        chatGptOverview.registrations.forEach { reg ->
                            val selected = activeAccount?.connectionId == reg.connectionId
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    updatePreset {
                                        it.copy(
                                            registrationId = reg.connectionId.value,
                                            grantEpoch = reg.grantEpoch,
                                        )
                                    }
                                },
                                label = { Text(reg.workspaceLabel ?: reg.maskedIdentity ?: reg.displayLabel) },
                            )
                        }
                    }
                }
            }
        }

        // 3. New Conversation Defaults
        item(key = "codex_new_chat_defaults") {
            val currentPreset = CodexPermissionPreset.parse(pref.permissionPreset)
            CodexSettingsCard(
                title = "新对话默认",
                subtitle = "仅用于之后新建的 Codex 对话，不改写普通新对话（默认 Kiyori）或已有对话",
                icon = Icons.Outlined.Tune,
                tone = KiyoriSemanticTone.PURPLE,
            ) {
                // 3.1 Model & Effort
                if (activeAccount != null && activeAccount.hasInferenceGrant) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("模型与思考强度", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(enabled = !loadingCatalog, onClick = { catalogRefreshTick++ }) { Text("刷新") }
                    }
                    if (loadingCatalog) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        val models = catalog?.models.orEmpty()
                        if (models.isEmpty()) {
                            Text("暂未获取到该账号的可用模型目录，请点击刷新。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                models.forEach { m ->
                                    FilterChip(
                                        selected = pref.modelId == m.slug,
                                        onClick = {
                                            updatePreset {
                                                it.copy(
                                                    registrationId = activeAccount.connectionId.value,
                                                    grantEpoch = activeAccount.grantEpoch,
                                                    modelId = m.slug,
                                                    effortId = it.effortId?.takeIf { e -> e in m.supportedEfforts },
                                                )
                                            }
                                        },
                                        label = { Text(m.displayName) },
                                    )
                                }
                            }
                            val selectedModel = models.firstOrNull { it.slug == pref.modelId }
                            if (selectedModel != null && selectedModel.supportedEfforts.isNotEmpty()) {
                                Text("默认思考强度", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    (listOf<String?>(null) + selectedModel.supportedEfforts).forEach { effort ->
                                        FilterChip(
                                            selected = pref.effortId == effort,
                                            onClick = { updatePreset { it.copy(effortId = effort) } },
                                            label = { Text(effort ?: "自动") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }

                // 3.2 Permission preset (ordered low -> high)
                Text("权限与执行策略", style = MaterialTheme.typography.titleSmall)
                val presets = listOf(
                    Triple(CodexPermissionPreset.READ_ONLY, "只读", "禁止写入与执行"),
                    Triple(CodexPermissionPreset.ASK, "按需询问（默认）", "重要操作先确认"),
                    Triple(CodexPermissionPreset.AUTO_REVIEW, "自动审查", "按规则审查低风险操作"),
                    Triple(CodexPermissionPreset.FULL_ACCESS, "完全访问", "减少操作前询问（需二次确认）"),
                )
                presets.forEach { (preset, title, desc) ->
                    val selected = currentPreset == preset
                    val isFull = preset == CodexPermissionPreset.FULL_ACCESS
                    Surface(
                        onClick = {
                            if (isFull && !selected) confirmFullAccessDefault = true
                            else updatePreset { it.copy(permissionPreset = preset.id) }
                        },
                        shape = KiyoriUiShapes.control,
                        color = when {
                            selected && isFull -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            selected -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (selected) 1.2.dp else 0.75.dp,
                            color = when {
                                selected && isFull -> MaterialTheme.colorScheme.error
                                selected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            },
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = when (preset) {
                                    CodexPermissionPreset.READ_ONLY -> Icons.Outlined.Lock
                                    CodexPermissionPreset.AUTO_REVIEW -> Icons.Outlined.AutoAwesome
                                    CodexPermissionPreset.FULL_ACCESS -> Icons.Outlined.WarningAmber
                                    CodexPermissionPreset.ASK -> Icons.Outlined.GppGood
                                },
                                contentDescription = null,
                                tint = if (isFull && selected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // 3.3 Single-choice Web Search routing
                Text("联网搜索", style = MaterialTheme.typography.titleSmall)
                val usingHostSearch = pref.webSearch == "disabled" && EngineToolCatalog.GROUP_WEB_SEARCH in pref.tools
                val selectedSearchRoute = when {
                    pref.webSearch == "live" -> "official_live"
                    pref.webSearch == "cached" -> "official_cached"
                    usingHostSearch -> "host_extension"
                    else -> "disabled"
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "official_live" to "官方实时",
                        "official_cached" to "官方缓存",
                        "host_extension" to "已连接的 Kiyori 搜索",
                        "disabled" to "关闭",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = selectedSearchRoute == id,
                            onClick = {
                                updatePreset { prev ->
                                    when (id) {
                                        "official_live" -> prev.copy(
                                            webSearch = "live",
                                            tools = prev.tools - EngineToolCatalog.GROUP_WEB_SEARCH,
                                        )
                                        "official_cached" -> prev.copy(
                                            webSearch = "cached",
                                            tools = prev.tools - EngineToolCatalog.GROUP_WEB_SEARCH,
                                        )
                                        "host_extension" -> prev.copy(
                                            webSearch = "disabled",
                                            tools = prev.tools + EngineToolCatalog.GROUP_WEB_SEARCH,
                                            toolsExplicitlyConfigured = true,
                                        )
                                        else -> prev.copy(
                                            webSearch = "disabled",
                                            tools = prev.tools - EngineToolCatalog.GROUP_WEB_SEARCH,
                                        )
                                    }
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }
                if (selectedSearchRoute == "host_extension") {
                    Text(
                        text = if (pref.webSearchProviderId.isNullOrBlank()) {
                            "尚未指定 Kiyori 搜索扩展，请前往「引擎工具连接」明确选择提供方。"
                        } else {
                            "当前 Kiyori 搜索提供方：${pref.webSearchProviderId}（可在「引擎工具连接」更改）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // 3.4 Supplementary Guidance (explicitly distinct from AGENTS.md)
                Text("补充指令", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = guidanceDraft,
                    onValueChange = { if (it.length <= 2000) guidanceDraft = it },
                    label = { Text("仅用于之后新建的 Codex 对话（不等同于 AGENTS.md）") },
                    placeholder = { Text("默认用中文，修改前先告诉我影响范围…") },
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        updatePreset {
                            it.copy(
                                guidance = guidanceDraft.trim(),
                                guidanceExplicitlySet = true,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("保存补充指令") }
            }
        }

        // 4. Advanced & External Tool Connections Entry
        item(key = "codex_advanced") {
            CodexSettingsCard(
                title = "高级",
                subtitle = "推理摘要、输出详细度、服务档位、追问方式、工作区来源与工具连接",
                icon = Icons.Outlined.Build,
                tone = KiyoriSemanticTone.CYAN,
            ) {
                Text("推理摘要", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("detailed" to "详细", "concise" to "简洁", "auto" to "自动", "none" to "关闭").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.reasoningSummary == id,
                            onClick = { updatePreset { it.copy(reasoningSummary = id) } },
                            label = { Text(label) },
                        )
                    }
                }
                Text("输出详细度", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("high" to "高", "medium" to "中", "low" to "低").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.outputVerbosity == id,
                            onClick = { updatePreset { it.copy(outputVerbosity = id) } },
                            label = { Text(label) },
                        )
                    }
                }
                Text("服务档位", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("standard" to "标准", "fast" to "快速").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.serviceTier == id,
                            onClick = { updatePreset { it.copy(serviceTier = id) } },
                            label = { Text(label) },
                        )
                    }
                }
                Text("追问方式", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("steer" to "实时引导（Steer）", "queue" to "排队等待（Queue）").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.followUpMode == id,
                            onClick = { updatePreset { it.copy(followUpMode = id) } },
                            label = { Text(label) },
                        )
                    }
                }
                CodexSwitchRow(
                    title = "内置 V8 代码执行模式",
                    subtitle = "允许 Codex 在独立沙箱中运行 JS 计算与验证",
                    checked = pref.codeModeEnabled,
                    onCheckedChange = { enabled -> updatePreset { it.copy(codeModeEnabled = enabled) } },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                val kiyoriUnifiedRoots = remember(context) {
                    runCatching { com.kiyori.platform.storage.KiyoriArtifactStoragePolicy.roots(context) }.getOrNull()
                }
                OutlinedTextField(
                    value = workspaceDraft,
                    onValueChange = { if (it.length <= 512) workspaceDraft = it },
                    label = { Text("默认工作区覆盖路径（留空则跟随 Kiyori 统一工作区）") },
                    placeholder = { Text(kiyoriUnifiedRoots?.android ?: "/storage/emulated/0/Download/Kiyori/workspace") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { updatePreset { it.copy(defaultWorkspaceDir = workspaceDraft.trim()) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp))
                    Text("保存工作区路径", Modifier.padding(start = 6.dp))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                OutlinedButton(
                    onClick = onOpenEngineToolConnections,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Build, null, Modifier.size(18.dp))
                    Text("引擎工具连接（文件 / 终端 / 搜索 / 绘图 / 扩展）", Modifier.padding(start = 8.dp))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showConfigPreview = true },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    ) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(16.dp))
                        Text("生效配置", Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(
                        onClick = onOpenToolPermissions,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    ) {
                        Icon(Icons.Outlined.Security, null, Modifier.size(16.dp))
                        Text("工具权限", Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CodexSettingsCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tone: KiyoriSemanticTone,
    content: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = tone,
                    contentDescription = null,
                    containerSize = 40.dp,
                    iconSize = 22.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
            }
            content()
        }
    }
}

@Composable
private fun CodexSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
