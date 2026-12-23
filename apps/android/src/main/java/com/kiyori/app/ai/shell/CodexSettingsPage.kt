package com.kiyori.app.ai.shell

import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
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
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.CodexConnectionPlugin
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CodexSettingsSource(val id: String) {
    CHATGPT_PLAN("chatgpt_plan"),
    CODEX_OFFICIAL("codex_managed"),
}

private data class CodexSettingsModelItem(
    val slug: String,
    val displayName: String,
    val supportedEfforts: List<String>,
    val supportsPriorityTier: Boolean,
)

/**
 * Codex Agent Runtime settings page.
 *
 * Clear separation of responsibilities:
 * - Runtime component health (blocking card when broken; compact single row when ready)
 * - New-chat defaults (source: ChatGPT Plan or Codex Official Login; model; effort; speed)
 * - Native capabilities (Web Search + Native Image Generation with explicit consent dialog)
 * - Host tool bridge entry ("Codex 工具连接")
 * - Permission presets, guidance, reply/follow-up behavior, workspace & config preview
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
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val managedRec = managedOverview.active

    val pref by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val chatGptOverview by directory.chatGpt.collectAsStateWithLifecycle()

    val probe = inspection.result
    val probing = inspection.checking
    var showConfigPreview by remember { mutableStateOf(false) }
    var confirmFullAccessDefault by remember { mutableStateOf(false) }
    var confirmNativeImageConsent by remember { mutableStateOf(false) }
    var catalogRefreshTick by remember { mutableIntStateOf(0) }
    var models by remember { mutableStateOf<List<CodexSettingsModelItem>>(emptyList()) }
    var loadingCatalog by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }

    val proxySummary = remember(context, inspection) { HostCodexProxyRelay.currentProxySummary(context) }
    val activePlanAccount = if (pref.registrationId == null) {
        chatGptOverview.activeRegistration
    } else {
        chatGptOverview.registrations.firstOrNull { it.connectionId.value == pref.registrationId }
    }?.takeIf { it.hasInferenceGrant }
    val hasPlanSource = activePlanAccount != null
    val hasManagedSource = managedOverview.isConnected && managedRec != null

    val currentSource = when {
        pref.fundingKind == "codex_managed" && hasManagedSource -> CodexSettingsSource.CODEX_OFFICIAL
        pref.fundingKind == "chatgpt_plan" && hasPlanSource -> CodexSettingsSource.CHATGPT_PLAN
        hasManagedSource && !hasPlanSource -> CodexSettingsSource.CODEX_OFFICIAL
        else -> CodexSettingsSource.CHATGPT_PLAN
    }
    val hasActiveSource = when (currentSource) {
        CodexSettingsSource.CODEX_OFFICIAL -> hasManagedSource
        CodexSettingsSource.CHATGPT_PLAN -> hasPlanSource
    }
    val managedCapabilityMissing = probe.state == RuntimeInstallState.READY &&
        "codex_managed" !in probe.supportedCapabilities
    // §8.3: Missing `codex_managed` capability only restricts the Codex Official Login source;
    // when ChatGPT Plan is active and usable, do NOT mark the entire Codex page unavailable.
    val requiresUpdate = currentSource == CodexSettingsSource.CODEX_OFFICIAL &&
        hasManagedSource &&
        managedCapabilityMissing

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

    LaunchedEffect(currentSource, activePlanAccount?.connectionId, activePlanAccount?.grantEpoch, managedRec?.partitionId, catalogRefreshTick) {
        loadingCatalog = true
        models = withContext(Dispatchers.IO) {
            when (currentSource) {
                CodexSettingsSource.CHATGPT_PLAN -> {
                    val acc = activePlanAccount ?: return@withContext emptyList()
                    val cached = directory.cachedCatalog(acc.connectionId)
                    val catalog = if (catalogRefreshTick == 0 && cached != null &&
                        !cached.isExpired(System.currentTimeMillis()) &&
                        cached.grantEpoch == acc.grantEpoch
                    ) {
                        cached
                    } else {
                        directory.chatGptOwner.refreshCatalog(acc.connectionId).getOrNull()
                    }
                    catalog?.models.orEmpty().map { m ->
                        CodexSettingsModelItem(
                            slug = m.slug,
                            displayName = m.displayName,
                            supportedEfforts = m.supportedEfforts,
                            supportsPriorityTier = m.supportsPriorityTier,
                        )
                    }
                }
                CodexSettingsSource.CODEX_OFFICIAL -> {
                    if (!hasManagedSource) return@withContext emptyList()
                    if (catalogRefreshTick > 0 || managedOverview.catalog?.models.isNullOrEmpty()) {
                        assembly.managedCodexOwner.checkConnection()
                    }
                    assembly.managedCodexOwner.overview.value.catalog?.models.orEmpty().filterNot { it.hidden }.map { m ->
                        CodexSettingsModelItem(
                            slug = m.model,
                            displayName = m.displayName,
                            supportedEfforts = m.supportedReasoningEfforts,
                            supportsPriorityTier = m.supportsPriorityTier,
                        )
                    }
                }
            }
        }
        loadingCatalog = false
    }

    fun updatePreset(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { assembly.bindingRepository.updateCodexPreset(transform = transform) }
                saveFailed = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                saveFailed = true
                Toast.makeText(context, "设置未保存，请重试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var guidanceDraft by remember(pref.guidance) { mutableStateOf(pref.guidance) }
    var workspaceDraft by remember(pref.defaultWorkspaceDir) { mutableStateOf(pref.defaultWorkspaceDir) }

    if (confirmFullAccessDefault) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmFullAccessDefault = false },
            title = { Text("确认设为默认「完全访问」") },
            text = { Text("此后新建的 Codex 对话将在已授权范围内减少操作前询问。原生生图、系统授权、显式禁止工具与敏感路径限制仍然生效。") },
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

    if (confirmNativeImageConsent) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmNativeImageConsent = false },
            title = { Text("开启 Codex 原生图片生成？") },
            text = { Text("开启后，使用 Codex 官方登录的新建对话在具备视觉能力且非只读模式下，可直接调用官方原生图片生成并消耗该账号额度，不再逐张弹窗。此开关独立于 Kiyori 工具连接。") },
            confirmButton = {
                Button(onClick = {
                    confirmNativeImageConsent = false
                    updatePreset { it.copy(imageSourceMode = CodexImageSourceMode.CODEX_OFFICIAL.id) }
                }) { Text("确认开启") }
            },
            dismissButton = {
                TextButton(onClick = { confirmNativeImageConsent = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }

    if (showConfigPreview) {
        val preset = CodexPermissionPreset.parse(pref.permissionPreset)
        val previewToml = buildString {
            appendLine("# 新对话偏好，实际能力还取决于模型与账号权限")
            appendLine("""source = "${currentSource.id}"""")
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
            appendLine("""native_image = "${pref.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id}"""")
            appendLine()
            appendLine("[kiyori_tool_connections]")
            appendLine("enabled = ${pref.connectionEnabled}")
            appendLine("enabled_groups = [${CodexConnectionPlugin.expanded(pref.tools).sorted().joinToString { "\"$it\"" }}]")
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

    val componentReady = probe.state == RuntimeInstallState.READY && !requiresUpdate
    val allReady = componentReady && hasActiveSource && !probing && !loadingCatalog &&
        models.any { pref.modelId == null || it.slug == pref.modelId }

    KiyoriCollapsingSettingsPage(
        title = "Codex",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        // 1. Runtime Status: compact single row when ready; clear blocking card when action is needed.
        item(key = "codex_status") {
            val triggerProbe: () -> Unit = { scope.launch { diagnostics.checkComponent(force = true) } }
            val triggerRefresh: () -> Unit = { catalogRefreshTick++ }
            val launchSelfCheck: () -> Unit = {
                if (!diagnostics.beginSelfCheckLaunch()) {
                    Toast.makeText(context, R.string.codex_open_failed, Toast.LENGTH_SHORT).show()
                }
            }

            if (allReady) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.card,
                    color = colors.cardBackground,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = probe.cliVersion?.let { "组件就绪 · Codex CLI $it" } ?: "配套组件与账号已就绪",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(proxySummary, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                        TextButton(onClick = triggerProbe) { Text("复检") }
                    }
                }
            } else {
                val (statusSummary, ctaLabel, ctaAction) = when {
                    probing -> Triple("正在检测配套组件…", "检测中", triggerProbe)
                    probe.state == RuntimeInstallState.NOT_INSTALLED -> Triple("未安装 Codex 配套组件", "重新检测", triggerProbe)
                    probe.issue?.stage == 2 -> Triple("配套组件签名不匹配，已阻断运行", "重新检测", triggerProbe)
                    probe.issue != null -> Triple(stringResource(requireNotNull(probe.issue).explanation), "重新检测", triggerProbe)
                    probe.state != RuntimeInstallState.READY -> Triple("运行启动检查，验证签名、连接与协议", "检测组件", triggerProbe)
                    requiresUpdate -> Triple("当前配套组件缺少官方登录能力，请更新", "重新检测", triggerProbe)
                    !hasActiveSource -> Triple("配套组件就绪 · 请先连接 ChatGPT 套餐或 Codex 官方登录", "前往登录", onOpenAccounts)
                    loadingCatalog -> Triple("正在读取可用模型目录…", "管理账号", onOpenAccounts)
                    models.isEmpty() -> Triple("配套组件与账号已就绪 · 模型目录待拉取", "刷新模型", triggerRefresh)
                    else -> Triple("默认模型已不在目录中，请重新选择", "刷新模型", triggerRefresh)
                }

                CodexSettingsCard(
                    title = "运行状态",
                    subtitle = statusSummary,
                    icon = Icons.Outlined.Terminal,
                    tone = KiyoriSemanticTone.ORANGE,
                ) {
                    if (saveFailed) Text("部分更改未保存", color = MaterialTheme.colorScheme.error)
                    if (probing || loadingCatalog) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(proxySummary, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = !probing,
                            onClick = ctaAction,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(ctaLabel) }
                        if (!componentReady && probe.state != RuntimeInstallState.NOT_INSTALLED) {
                            OutlinedButton(
                                enabled = !probing,
                                onClick = launchSelfCheck,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.codex_open_self_check)) }
                        }
                    }
                }
            }
        }

        // 2. New Conversation Defaults (Source + Model + Effort + Speed)
        item(key = "codex_new_chat_defaults") {
            val sourceLabel = if (currentSource == CodexSettingsSource.CODEX_OFFICIAL) "Codex 官方登录" else "ChatGPT 套餐"
            val speedLabel = if (pref.serviceTier == "fast") "快速" else "标准"
            val summary = pref.modelId?.let { "$sourceLabel · $it · ${pref.effortId ?: "自动"} · $speedLabel" }
                ?: "$sourceLabel · 选择新对话默认模型"

            CodexSettingsCard(
                title = "新对话默认设置",
                subtitle = "$summary · 仅影响以后新建的 Codex 对话",
                expandable = true,
                initiallyExpanded = pref.modelId == null && hasActiveSource,
                icon = Icons.Outlined.Tune,
                tone = KiyoriSemanticTone.PURPLE,
            ) {
                Text(
                    text = "以下设置仅作用于此后新建的 Codex 对话，不会改写已有历史会话的绑定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                // 2.1 Account source selector (verified sources only)
                Text("账号来源", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = currentSource == CodexSettingsSource.CHATGPT_PLAN,
                        enabled = hasPlanSource,
                        onClick = {
                            val acc = activePlanAccount ?: return@FilterChip
                            updatePreset {
                                it.copy(
                                    fundingKind = "chatgpt_plan",
                                    registrationId = acc.connectionId.value,
                                    grantEpoch = acc.grantEpoch,
                                    managedLoginId = null,
                                    managedIdentity = null,
                                    modelId = null,
                                    effortId = null,
                                )
                            }
                        },
                        label = { Text(if (hasPlanSource) "ChatGPT 套餐" else "ChatGPT 套餐（未授权）") },
                    )
                    FilterChip(
                        selected = currentSource == CodexSettingsSource.CODEX_OFFICIAL,
                        enabled = hasManagedSource && !managedCapabilityMissing,
                        onClick = {
                            val rec = managedRec ?: return@FilterChip
                            updatePreset {
                                it.copy(
                                    fundingKind = "codex_managed",
                                    registrationId = null,
                                    grantEpoch = rec.grantEpoch,
                                    managedLoginId = rec.partitionId,
                                    managedIdentity = rec.displayLabel,
                                    modelId = null,
                                    effortId = null,
                                )
                            }
                        },
                        label = {
                            Text(
                                when {
                                    managedCapabilityMissing -> "Codex 官方登录（需更新组件）"
                                    hasManagedSource -> "Codex 官方登录"
                                    else -> "Codex 官方登录（未连接）"
                                },
                            )
                        },
                    )
                }
                OutlinedButton(onClick = onOpenAccounts, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text("在「我的账号」管理 ChatGPT 登录与额度")
                }

                if (hasActiveSource) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("默认模型", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(enabled = !loadingCatalog, onClick = { catalogRefreshTick++ }) { Text("刷新") }
                    }
                    if (loadingCatalog) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else if (models.isEmpty()) {
                        Text("暂未获取到可用模型目录，请点击刷新。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    } else {
                        Column(Modifier.selectableGroup()) {
                            models.forEach { m ->
                                CodexChoiceRow(
                                    title = m.displayName,
                                    detail = m.slug.takeIf { it != m.displayName },
                                    selected = pref.modelId == m.slug,
                                ) {
                                    updatePreset {
                                        it.copy(
                                            fundingKind = currentSource.id,
                                            registrationId = if (currentSource == CodexSettingsSource.CHATGPT_PLAN) activePlanAccount?.connectionId?.value else null,
                                            grantEpoch = if (currentSource == CodexSettingsSource.CHATGPT_PLAN) activePlanAccount?.grantEpoch else managedRec?.grantEpoch,
                                            managedLoginId = if (currentSource == CodexSettingsSource.CODEX_OFFICIAL) managedRec?.partitionId else null,
                                            managedIdentity = if (currentSource == CodexSettingsSource.CODEX_OFFICIAL) managedRec?.displayLabel else null,
                                            modelId = m.slug,
                                            effortId = it.effortId?.takeIf { e -> e in m.supportedEfforts },
                                            serviceTier = if (m.supportsPriorityTier) it.serviceTier else "standard",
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
                                        onClick = { updatePreset { it.copy(effortId = effort) } },
                                        label = { Text(effort ?: "自动") },
                                    )
                                }
                            }
                        }

                        Text("默认响应速度", style = MaterialTheme.typography.labelLarge)
                        val priorityAllowed = selectedModel == null || selectedModel.supportsPriorityTier
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = pref.serviceTier != "fast",
                                onClick = { updatePreset { it.copy(serviceTier = "standard") } },
                                label = { Text("标准") },
                            )
                            FilterChip(
                                selected = pref.serviceTier == "fast",
                                enabled = priorityAllowed,
                                onClick = { updatePreset { it.copy(serviceTier = "fast") } },
                                label = { Text("快速") },
                            )
                        }
                        if (!priorityAllowed) {
                            Text("当前模型仅支持标准速度。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                    }
                }
            }
        }

        // 3. Native Capabilities (Web Search & Native Image Generation — decoupled from Host Tool Bridge!)
        item(key = "codex_native_capabilities") {
            val searchSummary = when (pref.webSearch) {
                "live" -> "实时搜索"
                "cached" -> "缓存搜索"
                else -> "已关闭"
            }
            val nativeImageOn = pref.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id && hasManagedSource
            CodexSettingsCard(
                title = "原生能力",
                subtitle = "联网搜索 · $searchSummary   原生绘图 · ${if (nativeImageOn) "已开启" else "关闭"}",
                icon = Icons.Outlined.Image,
                tone = KiyoriSemanticTone.CYAN,
                expandable = true,
            ) {
                Text("原生联网搜索", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("live" to "实时搜索", "cached" to "缓存搜索", "disabled" to "关闭").forEach { (id, label) ->
                        FilterChip(
                            selected = pref.webSearch == id,
                            onClick = { updatePreset { it.copy(webSearch = id) } },
                            label = { Text(label) },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                CodexSwitchRow(
                    title = "Codex 原生图片生成",
                    subtitle = if (hasManagedSource) {
                        "仅在 Codex 官方登录 + 非只读模式下生效，独立于 Kiyori 工具连接"
                    } else {
                        "需先在「我的账号 → ChatGPT 登录」完成 Codex 官方登录"
                    },
                    checked = nativeImageOn,
                    enabled = hasManagedSource,
                ) { enabled ->
                    if (enabled) {
                        confirmNativeImageConsent = true
                    } else {
                        updatePreset {
                            it.copy(
                                imageSourceMode = if (it.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id) {
                                    CodexImageSourceMode.DISABLED.id
                                } else {
                                    it.imageSourceMode
                                },
                            )
                        }
                    }
                }
            }
        }

        // 4. Host Tool Bridge Link ("Codex 工具连接")
        item(key = "codex_tool_bridge") {
            val enabledGroupsCount = CodexConnectionPlugin.expanded(pref.tools).size
            CodexSettingsCard(
                title = stringResource(R.string.codex_connection_title),
                subtitle = if (pref.connectionEnabled) "已启用 · $enabledGroupsCount 项宿主工具类别" else "已暂停 · 不影响 Codex 原生能力",
                icon = Icons.Outlined.Extension,
                tone = KiyoriSemanticTone.BLUE,
            ) {
                OutlinedButton(
                    onClick = onOpenEngineToolConnections,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("管理宿主工具连接")
                }
            }
        }

        // 5. Permissions & Execution
        item(key = "codex_access") {
            val currentPreset = CodexPermissionPreset.parse(pref.permissionPreset)
            val accessSummary = when (currentPreset) {
                CodexPermissionPreset.READ_ONLY -> "只读 · 禁止写入与执行"
                CodexPermissionPreset.ASK -> "按需询问 · 重要操作先确认"
                CodexPermissionPreset.AUTO_REVIEW -> "自动审查 · 按规则处理低风险操作"
                CodexPermissionPreset.FULL_ACCESS -> "完全访问 · 已减少操作前询问"
            }
            CodexSettingsCard(
                title = "权限与执行",
                subtitle = accessSummary,
                icon = Icons.Outlined.Security,
                tone = if (currentPreset == CodexPermissionPreset.FULL_ACCESS) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.BLUE,
                expandable = true,
            ) {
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
                CodexSwitchRow(
                    title = "V8 代码执行",
                    subtitle = "在配套组件中运行 JavaScript 计算与验证",
                    checked = pref.codeModeEnabled,
                ) { enabled -> updatePreset { it.copy(codeModeEnabled = enabled) } }
            }
        }

        // 6. Guidance
        item(key = "codex_instructions") {
            CodexSettingsCard(
                title = "补充指令",
                subtitle = if (pref.guidance.isBlank()) "仅影响新建的 Codex 对话" else "已设置 · ${pref.guidance.length} 字符",
                icon = Icons.Outlined.Description,
                tone = KiyoriSemanticTone.BLUE,
                expandable = true,
            ) {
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
                        updatePreset { it.copy(guidance = text, guidanceExplicitlySet = true) }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("保存补充指令") }
            }
        }

        // 7. Reply & Follow-up
        item(key = "codex_advanced") {
            CodexSettingsCard(
                title = "回答与追问",
                subtitle = if (pref.followUpMode == "queue") "追问排队" else "实时引导",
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

        // 8. Workspace & Config Preview
        item(key = "codex_workspace") {
            CodexSettingsCard(
                title = "工作区与配置",
                subtitle = pref.defaultWorkspaceDir.ifBlank { "跟随 Kiyori 统一工作区" },
                icon = Icons.Outlined.Folder,
                tone = KiyoriSemanticTone.CYAN,
                expandable = true,
            ) {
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
                if (expandable) Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = colors.secondaryText,
                )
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
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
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
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    !enabled -> colors.onSurfaceVariant
                    danger -> colors.error
                    selected -> colors.primary
                    else -> colors.onSurface
                },
            )
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        RadioButton(selected, onClick = null, enabled = enabled)
    }
}
