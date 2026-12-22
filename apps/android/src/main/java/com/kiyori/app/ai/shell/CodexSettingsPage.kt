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
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Language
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
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.RuntimeConnector
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexSettingsPage(
    onOpenAccounts: () -> Unit,
    onOpenToolPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()

    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val connector = remember(context) { RuntimeConnector(context) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }

    val pref by assembly.bindingRepository.defaultPreference.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()
    val configSummaries by modelConfigManager.configSummariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val officialImageConfigs = remember(configSummaries) {
        configSummaries.filter { CodexImageGeneration.official(it.apiProviderType.name, it.apiEndpoint) }
    }

    var probe by remember { mutableStateOf(connector.inspectInstalledStatic()) }
    var probing by remember { mutableStateOf(false) }
    var showConfigPreview by remember { mutableStateOf(false) }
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
        catalog = withContext(Dispatchers.IO) {
            val cached = directory.cachedCatalog(acc.connectionId)
            if (catalogRefreshTick == 0 && cached != null && !cached.isExpired(System.currentTimeMillis()) &&
                cached.grantEpoch == acc.grantEpoch
            ) cached
            else directory.chatGptOwner.refreshCatalog(acc.connectionId).getOrNull()
        }
        loadingCatalog = false
    }

    fun updatePref(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        scope.launch(Dispatchers.IO) {
            assembly.bindingRepository.updateDefaultPreference(transform)
        }
    }

    var guidanceDraft by remember(pref.guidance) { mutableStateOf(pref.guidance) }
    var workspaceDraft by remember(pref.defaultWorkspaceDir) { mutableStateOf(pref.defaultWorkspaceDir) }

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
            appendLine("shell_tool = false # 通过 Kiyori 终端能力桥安全托管")
            appendLine("view_image = true")
            appendLine("code_mode = ${pref.codeModeEnabled}")
            appendLine()
            appendLine("[kiyori_bridge]")
            appendLine("enabled_groups = [${pref.tools.sorted().joinToString { "\"$it\"" }}]")
            appendLine("""follow_up_mode = "${pref.followUpMode}"""")
            appendLine("""image_source = "${pref.imageSourceMode}"""")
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
                TextButton(onClick = { showConfigPreview = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

    KiyoriCollapsingSettingsPage(
        title = "Codex 配置",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        // 1. 运行时、代理与配置文件检视
        item(key = "codex_runtime_status") {
            CodexSettingsCard(
                title = "智能体运行环境",
                subtitle = "配套组件状态、代理路由与生效策略",
                icon = Icons.Outlined.Terminal,
                tone = KiyoriSemanticTone.GREEN,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = probe.cliVersion?.let { "Codex CLI $it" } ?: "独立 UID Codex 运行时",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = proxySummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                    OutlinedButton(onClick = { showConfigPreview = true }) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(16.dp))
                        Text("config.toml", Modifier.padding(start = 6.dp))
                    }
                }
                if (probing) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = !probing,
                        onClick = {
                            probing = true
                            scope.launch {
                                try {
                                    probe = connector.probeLive()
                                } finally {
                                    probing = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                        Text("诊断组件", Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(
                        onClick = onOpenAccounts,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (activeAccount?.hasInferenceGrant == true) "管理 ChatGPT" else "授权 ChatGPT")
                    }
                }
                if (probe.state == RuntimeInstallState.READY) {
                    val hasHost = "code_mode_host" in probe.supportedCapabilities
                    val hasProxy = "host_proxy_relay" in probe.supportedCapabilities
                    Text(
                        text = buildString {
                            append(if (hasHost) "✓ V8 代码执行宿主就绪" else "⚠ 请更新配套包以启用代码宿主")
                            append(" · ")
                            append(if (hasProxy) "✓ 已支持内置代理中继" else "⚠ 需更新配套包以启用内置代理中继")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }

        // 2. 权限与沙盒（请求批准 / 帮我批准 / 完全访问权限 / 仅只读）
        item(key = "codex_permissions") {
            val currentPreset = CodexPermissionPreset.parse(pref.permissionPreset)
            CodexSettingsCard(
                title = "权限与沙盒策略",
                subtitle = "控制 Codex 执行终端命令、编辑文件及调用 Kiyori 宿主能力的审批方式",
                icon = Icons.Outlined.Security,
                tone = if (currentPreset == CodexPermissionPreset.FULL_ACCESS) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
            ) {
                val presets = listOf(
                    Triple(CodexPermissionPreset.ASK, "请求批准", "默认安全模式：读取工作区放行，写文件与执行命令前在对话内征求你的批准。"),
                    Triple(CodexPermissionPreset.AUTO_REVIEW, "帮我批准", "智能审阅模式：启用 Codex 风险评估审阅（auto_review），常规操作自动放行，高危操作仍需确认。"),
                    Triple(CodexPermissionPreset.FULL_ACCESS, "完全访问权限", "无需审批即可编辑绑定工作区文件与执行终端命令（仍记录可撤销 Diff，且严格遵守禁用工具底线）。"),
                    Triple(CodexPermissionPreset.READ_ONLY, "仅只读", "只允许纯对话、联网检索、V8 计算与只读查看，禁止任何文件写入与终端执行。"),
                )
                presets.forEach { (preset, title, desc) ->
                    val selected = currentPreset == preset
                    val isFull = preset == CodexPermissionPreset.FULL_ACCESS
                    Surface(
                        onClick = { updatePref { it.copy(permissionPreset = preset.id) } },
                        shape = KiyoriUiShapes.control,
                        color = when {
                            selected && isFull -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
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
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = when (preset) {
                                    CodexPermissionPreset.FULL_ACCESS -> Icons.Outlined.WarningAmber
                                    CodexPermissionPreset.AUTO_REVIEW -> Icons.Outlined.AutoAwesome
                                    else -> Icons.Outlined.GppGood
                                },
                                contentDescription = null,
                                tint = if (isFull && selected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                        }
                    }
                }
            }
        }

        // 3. 智能体默认设置（模型、推理强度、网页搜索、推理摘要、输出详细程度、速度、后续消息处理）
        item(key = "codex_agent_defaults") {
            CodexSettingsCard(
                title = "智能体默认设置",
                subtitle = "新对话默认参数，单次对话可在底部控制抽屉独立覆盖",
                icon = Icons.Outlined.Tune,
                tone = KiyoriSemanticTone.PURPLE,
            ) {
                if (activeAccount != null && activeAccount.hasInferenceGrant) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "默认模型（${activeAccount.workspaceLabel ?: activeAccount.maskedIdentity ?: "ChatGPT"}）",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(enabled = !loadingCatalog, onClick = { catalogRefreshTick++ }) {
                            Text("刷新")
                        }
                    }
                    if (loadingCatalog) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        val models = catalog?.models.orEmpty()
                        if (models.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                models.forEach { m ->
                                    FilterChip(
                                        selected = pref.modelId == m.slug,
                                        onClick = {
                                            updatePref {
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
                                Text("默认推理强度", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    (listOf<String?>(null) + selectedModel.supportedEfforts).forEach { effort ->
                                        FilterChip(
                                            selected = pref.effortId == effort,
                                            onClick = { updatePref { it.copy(effortId = effort) } },
                                            label = { Text(effort ?: "自动") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }

                // 网页搜索
                Text("网页搜索", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("live" to "实时", "cached" to "缓存", "disabled" to "关闭").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.webSearch == id,
                            onClick = { updatePref { it.copy(webSearch = id) } },
                            label = { Text(label) },
                        )
                    }
                }

                // 推理摘要
                Text("推理摘要", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("detailed" to "详细", "concise" to "简洁", "auto" to "自动", "none" to "关闭").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.reasoningSummary == id,
                            onClick = { updatePref { it.copy(reasoningSummary = id) } },
                            label = { Text(label) },
                        )
                    }
                }

                // 输出详细程度
                Text("输出详细程度", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("high" to "高", "medium" to "中", "low" to "低").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.outputVerbosity == id,
                            onClick = { updatePref { it.copy(outputVerbosity = id) } },
                            label = { Text(label) },
                        )
                    }
                }

                // 速度 & 后续消息处理方式
                Text("运行速度", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("standard" to "标准", "fast" to "快速").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.serviceTier == id,
                            onClick = { updatePref { it.copy(serviceTier = id) } },
                            label = { Text(label) },
                        )
                    }
                }

                Text("运行中后续消息处理方式", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("steer" to "引导（实时介入当前回合）", "queue" to "排队（等待本轮结束）").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.followUpMode == id,
                            onClick = { updatePref { it.copy(followUpMode = id) } },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                CodexSwitchRow(
                    title = "内置 V8 代码执行宿主",
                    subtitle = "允许 Codex 在隔离沙箱中直接运行 JavaScript 进行精确计算、数据清洗与制图",
                    checked = pref.codeModeEnabled,
                    onCheckedChange = { enabled -> updatePref { it.copy(codeModeEnabled = enabled) } },
                )
                CodexSwitchRow(
                    title = "显示上下文使用情况",
                    subtitle = "在聊天顶栏与模型抽屉显示当前线程的 Token 占用与一键压缩入口",
                    checked = pref.showContextUsage,
                    onCheckedChange = { enabled -> updatePref { it.copy(showContextUsage = enabled) } },
                )
                CodexSwitchRow(
                    title = "默认以 Codex 开启新空白对话",
                    subtitle = "仅影响之后手动新建的普通对话，不改变已有对话与角色卡绑定",
                    checked = pref.engineId == "codex",
                    onCheckedChange = { enabled ->
                        if (enabled && activeAccount?.hasInferenceGrant == true) {
                            updatePref {
                                it.copy(
                                    engineId = "codex",
                                    fundingKind = "chatgpt_plan",
                                    registrationId = activeAccount.connectionId.value,
                                    grantEpoch = activeAccount.grantEpoch,
                                    modelId = it.modelId ?: catalog?.models?.firstOrNull()?.slug,
                                    firstChatGptPlanConfirmed = true,
                                )
                            }
                        } else if (!enabled) {
                            updatePref { it.copy(engineId = "kiyori", fundingKind = "existing_config") }
                        }
                    },
                )
            }
        }

        // 4. Kiyori 宿主能力桥接（文件/终端/联网/记忆/生图/MCP与Skills/计划）
        item(key = "codex_kiyori_bridge") {
            CodexSettingsCard(
                title = "Kiyori 能力桥接",
                subtitle = "允许 Codex 在权限体系治理下直接调用 Kiyori 现有能力",
                icon = Icons.Outlined.Build,
                tone = KiyoriSemanticTone.CYAN,
            ) {
                val groups = listOf(
                    Triple("files", "工作区文件读写与搜索", "优先使用对话/项目绑定目录；未绑定时自动跟随 Kiyori 统一工作区（Android 与 Ubuntu），修改自动生成可撤销 Diff"),
                    Triple("terminal", "Ubuntu 终端执行", "接入 Kiyori 内置 Ubuntu PRoot 终端，自动定位到当前工作区目录，解锁 Python、Node.js、git 与编译工具"),
                    Triple("web", "Kiyori 联网搜索与浏览器补位（可选）", "默认优先使用上方 Codex 官方联网搜索；按需开启此项以接入 Kiyori 多引擎搜索与共享浏览器"),
                    Triple("memory", "记忆库语义检索与保存", "读写当前激活记忆空间中允许 AI 访问的笔记"),
                    Triple("plan", "对话目标与任务计划同步", "将 Codex 计划实时同步到工作台进度胶囊与任务清单"),
                    Triple("extensions", "MCP / Skills / 扩展包与子智能体", "按需发现并调用 Kiyori 已安装的 MCP、Skills、ToolPkg 与子智能体"),
                )
                groups.forEachIndexed { idx, (key, title, desc) ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    CodexSwitchRow(
                        title = title,
                        subtitle = desc,
                        checked = key in pref.tools,
                        onCheckedChange = { on ->
                            updatePref {
                                it.copy(tools = if (on) it.tools + key else it.tools - key)
                            }
                        },
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Text("图片生成后端", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "默认走 Codex 官方通道；若当前 ChatGPT 套餐通道未下发原生生图工具，可在此或对话控制抽屉切换为「Kiyori 绘图扩展」或「OpenAI 独立生图 API」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "codex_official" to "Codex 官方生图（默认）",
                        "openai_api" to "OpenAI 独立生图 API",
                        "local_nightmare" to "Kiyori 绘图扩展",
                        "disabled" to "关闭生图",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = pref.imageSourceMode == id,
                            onClick = {
                                updatePref {
                                    val nextTools = if (id == "openai_api" || id == "local_nightmare") it.tools + "image" else it.tools - "image"
                                    it.copy(imageSourceMode = id, tools = nextTools)
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }
                if (pref.imageSourceMode == "openai_api") {
                    if (officialImageConfigs.isEmpty()) {
                        Text(
                            text = "未找到官方 OpenAI 单密钥配置，请先在「模型与 API」中添加官方 OpenAI 配置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            officialImageConfigs.forEach { cfg ->
                                FilterChip(
                                    selected = pref.imageConfigId == cfg.id,
                                    onClick = { updatePref { it.copy(imageConfigId = cfg.id) } },
                                    label = { Text(cfg.name) },
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onOpenToolPermissions,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Security, null, Modifier.size(16.dp))
                    Text("管理 Kiyori 统一工具权限（显式禁用对 Codex 生效）", Modifier.padding(start = 6.dp))
                }
            }
        }

        // 5. 工作空间、自动归档与补充指令
        item(key = "codex_workspace_and_guidance") {
            CodexSettingsCard(
                title = "工作空间与常规",
                subtitle = "默认目录、不活跃聊天自动归档与补充指令",
                icon = Icons.Outlined.Folder,
                tone = KiyoriSemanticTone.ORANGE,
            ) {
                val kiyoriUnifiedRoots = remember(context) {
                    runCatching { com.kiyori.platform.storage.KiyoriArtifactStoragePolicy.roots(context) }.getOrNull()
                }
                if (kiyoriUnifiedRoots != null) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text("Kiyori 当前统一默认工作区（未绑定项目时自动跟随）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text("Android: ${kiyoriUnifiedRoots.android}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = colors.secondaryText)
                            Text("Ubuntu:  ${kiyoriUnifiedRoots.linux}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = colors.secondaryText)
                        }
                    }
                }
                OutlinedTextField(
                    value = workspaceDraft,
                    onValueChange = { if (it.length <= 512) workspaceDraft = it },
                    label = { Text("自定义覆盖工作区路径（留空则自动跟随 Kiyori 工作区）") },
                    placeholder = { Text(kiyoriUnifiedRoots?.android ?: "/storage/emulated/0/Download/Kiyori/workspace") },
                    supportingText = { Text("支持 Android 或 Ubuntu Linux 绝对路径；文件工具与内置 Ubuntu 终端自动共用。") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("自动归档不活跃的 Codex 聊天", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "永不", 7 to "7 天", 30 to "30 天", 90 to "90 天").forEach { (days, label) ->
                        FilterChip(
                            selected = pref.autoArchiveDays == days,
                            onClick = { updatePref { it.copy(autoArchiveDays = days) } },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = guidanceDraft,
                    onValueChange = { if (it.length <= 2000) guidanceDraft = it },
                    label = { Text("默认补充开发者指令") },
                    placeholder = { Text("例如：优先用中文回答，修改代码前先给出最小改动方案…") },
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        updatePref {
                            it.copy(
                                guidance = guidanceDraft.trim(),
                                defaultWorkspaceDir = workspaceDraft.trim(),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("保存文本偏好")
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
