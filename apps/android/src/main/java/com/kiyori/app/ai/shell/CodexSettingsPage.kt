package com.kiyori.app.ai.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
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
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.AccountModelCatalog
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.FundingRef
import com.kiyori.runtime.engines.codex.CodexEngineAdapter
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only engine defaults live here. The connection plugin owns provider selection. */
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
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()

    val pref by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    val probe = inspection.result
    val probing = inspection.checking
    var showConfigPreview by remember { mutableStateOf(false) }
    var confirmFullAccessDefault by remember { mutableStateOf(false) }
    var catalogRefreshTick by remember { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf<AccountModelCatalog?>(null) }
    var loadingCatalog by remember { mutableStateOf(false) }

    val proxySummary = remember(context, inspection) { HostCodexProxyRelay.currentProxySummary(context) }
    val activeAccount = if (pref.registrationId == null) chatGptOverview.activeRegistration
        else chatGptOverview.registrations.firstOrNull { it.connectionId.value == pref.registrationId }
    val managedId = pref.managedLoginId
    var verifyingModels by remember(managedId, activeAccount, catalog) { mutableStateOf(false) }
    var recognition by remember(managedId, activeAccount, catalog) { mutableStateOf<Set<String>?>(null) }
    var verificationError by remember(managedId, activeAccount, catalog) { mutableStateOf<String?>(null) }
    val requiresUpdate = managedId != null && probe.state == RuntimeInstallState.READY &&
        "codex_managed" !in probe.supportedCapabilities
    var saveFailed by remember { mutableStateOf(false) }

    androidx.lifecycle.compose.LifecycleResumeEffect(diagnostics) {
        val job = scope.launch { diagnostics.onResume() }
        onPauseOrDispose { job.cancel() }
    }

    LaunchedEffect(activeAccount?.connectionId, activeAccount?.grantEpoch, catalogRefreshTick) {
        catalog = null
        loadingCatalog = false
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
        scope.launch {
            try {
                withContext(Dispatchers.IO) { assembly.bindingRepository.updateCodexPreset(transform = transform) }
                saveFailed = false
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                saveFailed = true
                android.widget.Toast.makeText(context, "设置未保存，请重试", android.widget.Toast.LENGTH_SHORT).show()
            }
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
            appendLine("# 新对话偏好，实际能力还取决于模型和权限")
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
            appendLine("enabled = ${pref.connectionEnabled}")
            appendLine("official_login = ${pref.managedLoginId != null}")
            appendLine("enabled_groups = [${pref.tools.sorted().joinToString { "\"$it\"" }}]")
            appendLine("""image_source = "${pref.imageSourceMode}"""")
            appendLine("""image_provider = "${pref.imageProviderId.orEmpty()}"""")
            appendLine("""web_search_provider = "${pref.webSearchProviderId.orEmpty()}"""")
            appendLine("""network_route = "$proxySummary"""")
        }
        KiyoriAlertDialog(
            onDismissRequest = { showConfigPreview = false },
            title = { Text("新对话配置预览") },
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
            val triggerProbe: () -> Unit = { scope.launch { diagnostics.checkComponent() } }
            val refreshModels: () -> Unit = { catalogRefreshTick++ }
            val (statusSummary, ctaLabel, ctaAction) = when {
                probing -> Triple("正在检测配套组件…", "检测中", triggerProbe)
                probe.state == RuntimeInstallState.NOT_INSTALLED -> Triple("未安装 Codex 配套组件", "重新检测", triggerProbe)
                probe.issue?.stage == 2 -> Triple("配套组件签名不匹配，已阻断运行", "重新检测", triggerProbe)
                probe.issue != null -> Triple(stringResource(requireNotNull(probe.issue).explanation), "重新检测", triggerProbe)
                probe.state != RuntimeInstallState.READY -> Triple("运行启动检查，验证签名、连接与协议", "检测组件", triggerProbe)
                requiresUpdate -> Triple("当前配套组件缺少官方登录能力，请更新", "重新检测", triggerProbe)
                activeAccount == null -> Triple("配套组件可用 · 账号未连接", "连接账号", onOpenAccounts)
                !activeAccount.hasInferenceGrant -> Triple("配套组件可用 · 仅身份登录，待授权套餐", "授权套餐使用", onOpenAccounts)
                managedId != null && pref.grantEpoch != activeAccount.grantEpoch ->
                    Triple("套餐授权已更新，请重新关联官方登录", "管理登录", onOpenEngineToolConnections)
                loadingCatalog -> Triple("正在读取账号模型…", "管理账号", onOpenAccounts)
                catalog?.models.isNullOrEmpty() -> Triple("配套组件与账号已就绪 · 模型目录待拉取", "刷新模型", refreshModels)
                pref.modelId != null && catalog?.models?.none { it.slug == pref.modelId } == true ->
                    Triple("默认模型已不在目录中，请重新选择", "刷新模型", refreshModels)
                managedId != null -> Triple("配套组件可用 · 可在下方校验官方模型", "管理登录", onOpenEngineToolConnections)
                else -> Triple("组件正常 · 套餐已授权", "重新检测", triggerProbe)
            }

            CodexSettingsCard(
                title = "运行状态",
                subtitle = statusSummary,
                icon = Icons.Outlined.Terminal,
                tone = if (probe.state == RuntimeInstallState.READY && activeAccount?.hasInferenceGrant == true &&
                    !requiresUpdate && catalog?.models?.any { pref.modelId == null || it.slug == pref.modelId } == true
                ) {
                    KiyoriSemanticTone.GREEN
                } else {
                    KiyoriSemanticTone.ORANGE
                },
            ) {
                if (saveFailed) Text("部分更改未保存", color = MaterialTheme.colorScheme.error)
                if (!probing && probe.state == RuntimeInstallState.READY && probe.cliVersion != null) {
                    Text("签名、服务、协议与程序启动检查通过", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                if (probing || loadingCatalog) LinearProgressIndicator(Modifier.fillMaxWidth())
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
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(ctaLabel) }
                }
            }
        }

        // 2. Connection (ChatGPT Workspace selector)
        item(key = "codex_connection") {
            CodexSettingsCard(
                title = "账号与工作区",
                subtitle = if (pref.managedLoginId != null) "已连接官方 Codex，切换工作区前请在插件中退出官方登录。"
                    else "选择新对话使用的 ChatGPT 工作区",
                icon = Icons.Outlined.GppGood,
                tone = KiyoriSemanticTone.BLUE,
            ) {
                Column(Modifier.selectableGroup()) {
                    chatGptOverview.registrations.forEach { reg ->
                        val selected = activeAccount?.connectionId == reg.connectionId
                        val label = reg.workspaceLabel ?: reg.maskedIdentity ?: reg.displayLabel
                        val description = listOfNotNull(
                            reg.maskedIdentity?.takeIf { it != label },
                            if (reg.hasInferenceGrant) "套餐已授权" else "需要套餐授权",
                        ).joinToString(" · ")
                        CodexChoiceRow(label, description, selected,
                            enabled = managedId == null && reg.hasInferenceGrant && !chatGptOverview.busy) {
                            if (!selected || pref.grantEpoch != reg.grantEpoch) updatePreset {
                                check(it.managedLoginId == null)
                                it.copy(modelId = null, effortId = null, firstChatGptPlanConfirmed = false,
                                    registrationId = reg.connectionId.value, grantEpoch = reg.grantEpoch)
                            }
                        }
                    }
                }
                OutlinedButton(onClick = onOpenAccounts, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (activeAccount == null) "连接 ChatGPT 账号" else "管理账号与用量")
                }
            }
        }

        item("connection_plugin") {
            val search = when (pref.webSearch) {
                "live" -> "官方实时"
                "cached" -> "官方缓存"
                else -> if (pref.connectionEnabled && "web_search" in pref.tools) pref.webSearchProviderId ?: "未选择" else "关闭"
            }
            val image = if (!pref.connectionEnabled || "image" !in pref.tools) "关闭" else when (pref.imageSourceMode) {
                "codex_official" -> if (pref.managedLoginId != null) "Codex 原生" else "待登录"
                "kiyori_extension" -> pref.imageProviderId ?: "未选择"
                "openai_api" -> "OpenAI 独立 API"
                else -> "关闭"
            }
            CodexSettingsCard(
                title = stringResource(R.string.codex_connection_title),
                subtitle = pref.managedIdentity ?: "ChatGPT 套餐连接",
                icon = Icons.Outlined.Build,
                tone = KiyoriSemanticTone.PURPLE,
            ) {
                Text("联网搜索 · $search\n图片生成 · $image", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onOpenEngineToolConnections, modifier = Modifier.fillMaxWidth()) {
                    Text("管理登录与工具")
                }
            }
        }

        // 3. New Conversation Defaults
        item(key = "codex_new_chat_defaults") {
            CodexSettingsCard(
                title = "默认模型与思考强度",
                subtitle = pref.modelId?.let { "$it · ${pref.effortId ?: "自动"}" } ?: "选择新 Codex 对话使用的模型",
                expandable = true,
                initiallyExpanded = pref.modelId == null && activeAccount?.hasInferenceGrant == true,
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
                        val models = catalog?.takeIf { it.connectionId == activeAccount.connectionId && it.grantEpoch == activeAccount.grantEpoch }?.models.orEmpty()
                        if (models.isEmpty()) {
                            Text("暂未获取到该账号的可用模型目录，请点击刷新。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        } else {
                            if (managedId != null) {
                                OutlinedButton(enabled = !verifyingModels && !requiresUpdate, onClick = {
                                    verifyingModels = true
                                    verificationError = null
                                    recognition = null
                                    scope.launch {
                                        try {
                                            val funding = FundingRef.ChatGptPlan(activeAccount.connectionId, activeAccount.grantEpoch, "ChatGPT")
                                            recognition = withContext(Dispatchers.IO) {
                                                val adapter = assembly.registry.get(EngineId.CODEX) as CodexEngineAdapter
                                                adapter.listRuntimeRecognizedModels(funding, managedId).getOrThrow()
                                            }
                                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                                            throw cancel
                                        } catch (failure: Exception) {
                                            verificationError = when (failure.message) {
                                                "CODEX_RUNTIME_BUSY" -> "当前会话正在运行，请稍后校验。"
                                                "CODEX_MANAGED_SIGN_IN_REQUIRED" -> "官方登录失效，请在插件中重新登录。"
                                                else -> "校验失败，请检查配套组件与网络。"
                                            }
                                        } finally {
                                            verifyingModels = false
                                        }
                                    }
                                }) { Text(if (verifyingModels) "正在校验…" else "校验官方模型") }
                                verificationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                recognition?.let { ids ->
                                    val matching = models.count { it.slug in ids }
                                    Text("运行时识别 $matching / ${models.size} 个目录模型。校验不发送对话，不验证额度。",
                                        style = MaterialTheme.typography.bodySmall)
                                    if (pref.modelId != null && pref.modelId !in ids) {
                                        Text("当前默认模型未通过校验，请核对工作区或重新选择。", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            Column(Modifier.selectableGroup()) {
                                models.forEach { m ->
                                    val recognized = recognition?.contains(m.slug) != false
                                    CodexChoiceRow(m.displayName,
                                        if (!recognized) "官方运行时未识别" else m.slug.takeIf { it != m.displayName },
                                        selected = pref.modelId == m.slug, enabled = recognized) {
                                        updatePreset {
                                            check(it.registrationId == null || it.registrationId == activeAccount.connectionId.value)
                                            check(it.managedLoginId == managedId)
                                            check(managedId == null || it.grantEpoch == activeAccount.grantEpoch)
                                            it.copy(
                                                registrationId = activeAccount.connectionId.value, grantEpoch = activeAccount.grantEpoch,
                                                modelId = m.slug, effortId = it.effortId?.takeIf { e -> e in m.supportedEfforts },
                                            )
                                        }
                                    }
                                }
                            }
                            val selectedModel = models.firstOrNull { it.slug == pref.modelId }
                            if (selectedModel != null && selectedModel.supportedEfforts.isNotEmpty()) {
                                Text("默认思考强度", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    (listOf<String?>(null) + selectedModel.supportedEfforts).forEach { effort ->
                                        FilterChip(
                                            selected = pref.effortId == effort,
                                            onClick = { updatePreset {
                                                check(it.modelId == selectedModel.slug)
                                                it.copy(effortId = effort)
                                            } },
                                            label = { Text(effort ?: "自动") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    TextButton(onClick = onOpenAccounts) { Text("请先授权 ChatGPT 套餐") }
                }
            }
        }

        item("codex_access") {
            val currentPreset = CodexPermissionPreset.parse(pref.permissionPreset)
            val accessSummary = when (currentPreset) {
                CodexPermissionPreset.READ_ONLY -> "只读 · 禁止写入与执行"
                CodexPermissionPreset.ASK -> "按需询问 · 重要操作先确认"
                CodexPermissionPreset.AUTO_REVIEW -> "自动审查 · 按规则处理低风险操作"
                CodexPermissionPreset.FULL_ACCESS -> "完全访问 · 已减少操作前询问"
            }
            CodexSettingsCard("权限与执行", accessSummary, Icons.Outlined.Security,
                if (currentPreset == CodexPermissionPreset.FULL_ACCESS) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
                expandable = true) {
                val presets = listOf(
                    Triple(CodexPermissionPreset.READ_ONLY, "只读", "禁止写入与执行"),
                    Triple(CodexPermissionPreset.ASK, "按需询问（默认）", "重要操作先确认"),
                    Triple(CodexPermissionPreset.AUTO_REVIEW, "自动审查", "按规则审查低风险操作"),
                    Triple(CodexPermissionPreset.FULL_ACCESS, "完全访问", "减少操作前询问（需二次确认）"),
                )
                Column(Modifier.selectableGroup()) {
                    presets.forEach { (preset, title, desc) ->
                        val selected = currentPreset == preset
                        CodexChoiceRow(title, desc, selected, danger = preset == CodexPermissionPreset.FULL_ACCESS) {
                            if (!selected) {
                                if (preset == CodexPermissionPreset.FULL_ACCESS) confirmFullAccessDefault = true
                                else updatePreset { it.copy(permissionPreset = preset.id) }
                            }
                        }
                    }
                }
                HorizontalDivider()
                CodexSwitchRow("V8 代码执行", "在配套组件中运行 JavaScript 计算与验证",
                    pref.codeModeEnabled) { enabled -> updatePreset { it.copy(codeModeEnabled = enabled) } }
            }
        }

        item("codex_instructions") {
            CodexSettingsCard("补充指令",
                if (pref.guidance.isBlank()) "仅影响新建的 Codex 对话" else "已设置 · ${pref.guidance.length} 字符",
                Icons.Outlined.Description, KiyoriSemanticTone.BLUE, expandable = true) {
                OutlinedTextField(
                    value = guidanceDraft,
                    onValueChange = { if (it.length <= 2000) guidanceDraft = it },
                    label = { Text("新对话指令") },
                    supportingText = { Text("${guidanceDraft.length} / 2000") },
                    placeholder = { Text("默认用中文，修改前先告诉我影响范围…") },
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = guidanceDraft.trim() != pref.guidance || !pref.guidanceExplicitlySet,
                    onClick = {
                        val text = guidanceDraft.trim()
                        updatePreset {
                            it.copy(
                                guidance = text,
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
                title = "回答与追问",
                subtitle = (if (pref.serviceTier == "fast") "快速服务" else "标准服务") +
                    if (pref.followUpMode == "queue") " · 追问排队" else " · 实时引导",
                expandable = true,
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
            }
        }

        item("codex_workspace") {
            CodexSettingsCard("工作区与配置", pref.defaultWorkspaceDir.ifBlank { "跟随 Kiyori 统一工作区" },
                Icons.Outlined.Folder, KiyoriSemanticTone.CYAN, expandable = true) {
                val validPath = validWorkspacePreference(workspaceDraft)
                val kiyoriUnifiedRoots = remember(context) {
                    runCatching { com.kiyori.platform.storage.KiyoriArtifactStoragePolicy.roots(context) }.getOrNull()
                }
                OutlinedTextField(
                    value = workspaceDraft,
                    onValueChange = { if (it.length <= 512) workspaceDraft = it },
                    label = { Text("默认工作区路径") },
                    isError = !validPath,
                    supportingText = { Text(if (validPath) "留空跟随 Kiyori 的工作区" else "请输入绝对目录，不允许根目录或上级跳转") },
                    placeholder = { Text(kiyoriUnifiedRoots?.android ?: "/storage/emulated/0/Download/Kiyori/workspace") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = validPath && workspaceDraft.trim() != pref.defaultWorkspaceDir,
                    onClick = {
                        val path = workspaceDraft.trim()
                        updatePreset { it.copy(defaultWorkspaceDir = path) }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp))
                    Text("保存工作区路径", Modifier.padding(start = 6.dp))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showConfigPreview = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(16.dp))
                        Text("配置预览", Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(
                        onClick = onOpenToolPermissions,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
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
    expandable: Boolean = false,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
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
                modifier = if (!expandable) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .clickable(role = Role.Button, onClickLabel = if (expanded) "收起" else "展开") { expanded = !expanded },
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
                if (expandable) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null, tint = colors.secondaryText)
            }
            if (!expandable || expanded) content()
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

internal fun validWorkspacePreference(raw: String): Boolean {
    val path = raw.trim()
    if (path.isEmpty()) return true
    if (!path.startsWith('/') || path.any { it.isISOControl() || it == '\\' }) return false
    val segments = path.split('/').filter { it.isNotEmpty() }
    return segments.isNotEmpty() && segments.none { it == "." || it == ".." } &&
        segments.first() !in setOf("proc", "dev", "sys")
}

@Composable
private fun CodexChoiceRow(
    title: String,
    detail: String?,
    selected: Boolean,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = when {
                    !enabled -> colors.onSurfaceVariant
                    danger -> colors.error
                    selected -> colors.primary
                    else -> colors.onSurface
                })
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        RadioButton(selected, onClick = null, enabled = enabled)
    }
}
