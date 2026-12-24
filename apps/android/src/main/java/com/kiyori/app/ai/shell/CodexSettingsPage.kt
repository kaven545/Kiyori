package com.kiyori.app.ai.shell

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.kiyori.integration.ai.engines.CodexConnectionPlugin
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.engines.forManagedAccount
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.engines.PermissionPolicyDrawer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CodexSettingsModelItem(
    val slug: String,
    val displayName: String,
    val supportedEfforts: List<String>,
    val supportsPriorityTier: Boolean,
)

private data class CodexSheetOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null,
    val enabled: Boolean = true,
    val danger: Boolean = false,
)

private enum class CodexActiveSheet {
    MODEL,
    EFFORT,
    SPEED,
    PERMISSION,
    WEB_SEARCH,
    NATIVE_IMAGE,
    CODE_MODE,
    REASONING_SUMMARY,
    OUTPUT_VERBOSITY,
    FOLLOW_UP_MODE,
    GUIDANCE,
    WORKSPACE_PATH,
    CONFIG_PREVIEW,
}

/**
 * Codex Agent Runtime settings page.
 *
 * Follows Kiyori's unified modern settings hierarchy (aligned with AntigravitySettings):
 * - Runtime component status card with one-tap launch & verification
 * - Clean grouped setting rows; every preference opens a focused Material 3 bottom drawer
 *   (`KiyoriModalBottomDrawer`) for distraction-free selection and editing.
 */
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
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val managedOverview by assembly.managedCodexOwner.overview.collectAsStateWithLifecycle()
    val managedRec = managedOverview.active

    val stored by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val pref = stored.forManagedAccount(managedRec)

    val probe = inspection.result
    val probing = inspection.checking
    var activeSheet by remember { mutableStateOf<CodexActiveSheet?>(null) }
    var confirmNativeImageConsent by remember { mutableStateOf(false) }
    var catalogRefreshTick by remember { mutableIntStateOf(0) }
    var models by remember(managedRec?.partitionId, managedRec?.grantEpoch) {
        mutableStateOf<List<CodexSettingsModelItem>>(emptyList())
    }
    var loadingCatalog by remember(managedRec?.partitionId, managedRec?.grantEpoch) {
        mutableStateOf(false)
    }
    var saveFailed by remember { mutableStateOf(false) }

    val proxySummary = remember(context, inspection) { HostCodexProxyRelay.currentProxySummary(context) }
    val hasManagedSource = managedRec != null
    val requiresUpdate = probe.state == RuntimeInstallState.READY && "codex_managed" !in probe.supportedCapabilities
    val componentReady = probe.state == RuntimeInstallState.READY && !requiresUpdate
    val selectedModel = models.firstOrNull { it.slug == pref.modelId }
    val allReady = componentReady && hasManagedSource && !probing && !loadingCatalog &&
        models.any { pref.modelId == null || it.slug == pref.modelId }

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

    LaunchedEffect(managedRec?.partitionId, managedRec?.grantEpoch, catalogRefreshTick, probe.state) {
        models = emptyList()
        loadingCatalog = false
        if (managedRec == null || probe.state != RuntimeInstallState.READY || requiresUpdate) return@LaunchedEffect
        loadingCatalog = true
        val id = managedRec.partitionId
        models = withContext(Dispatchers.IO) {
            if (catalogRefreshTick > 0 || managedOverview.catalogFor(id) == null) {
                assembly.managedCodexOwner.checkConnection(id)
            }
            assembly.managedCodexOwner.overview.value.catalogFor(id)?.models.orEmpty().filterNot { it.hidden }.map { m ->
                CodexSettingsModelItem(m.model, m.displayName, m.supportedReasoningEfforts, m.supportsPriorityTier)
            }
        }
        loadingCatalog = false
    }

    fun updatePreset(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    assembly.bindingRepository.updateCodexPreset { current ->
                        check(assembly.managedCodexOwner.overview.value.directory.defaultId == managedRec?.partitionId)
                        transform(current.forManagedAccount(managedRec))
                    }
                }
                saveFailed = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                saveFailed = true
                Toast.makeText(context, "设置未保存，请重试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val currentPreset = CodexPermissionPreset.parse(pref.permissionPreset)
    val nativeImageOn = pref.imageSourceMode == CodexImageSourceMode.CODEX_OFFICIAL.id && hasManagedSource
    val enabledGroupsCount = CodexConnectionPlugin.expanded(pref.tools).size

    val triggerProbe: () -> Unit = {
        scope.launch {
            diagnostics.checkComponent(force = true)
            if (hasManagedSource) catalogRefreshTick++
        }
    }
    val launchSelfCheck: () -> Unit = {
        if (!diagnostics.beginSelfCheckLaunch()) {
            Toast.makeText(context, R.string.codex_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    KiyoriCollapsingSettingsPage(
        title = "Codex",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        // 1. Runtime Status Card
        item(key = "codex_status") {
            val statusSummary = when {
                allReady -> probe.cliVersion?.let { "组件与账号已就绪 · Codex CLI $it" } ?: "配套组件与账号已就绪"
                probing -> "正在校验配套组件…"
                probe.state == RuntimeInstallState.NOT_INSTALLED -> "未安装 Codex 配套组件"
                probe.issue?.stage == 2 -> "配套组件签名不匹配，已阻断运行"
                probe.issue != null -> stringResource(requireNotNull(probe.issue).explanation)
                probe.state != RuntimeInstallState.READY -> "组件尚未启动，可一键启动并校验"
                requiresUpdate -> "当前配套组件缺少官方登录能力，请更新"
                !hasManagedSource -> "配套组件就绪 · 请先设置 Codex 默认账号"
                loadingCatalog -> "正在读取可用模型目录…"
                models.isEmpty() -> "配套组件与账号已就绪 · 模型目录待刷新"
                else -> "默认模型已不在目录中，请重新选择"
            }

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
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = if (allReady) Icons.Outlined.CheckCircle else Icons.Outlined.Terminal,
                            tone = if (allReady) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                            contentDescription = null,
                            containerSize = 40.dp,
                            iconSize = 22.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "运行状态",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = statusSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (probe.issue != null) MaterialTheme.colorScheme.error else colors.secondaryText,
                            )
                            Text(
                                text = proxySummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (saveFailed) {
                        Text(
                            text = "部分更改未保存，请重新选择",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (probing || loadingCatalog) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val installed = probe.state != RuntimeInstallState.NOT_INSTALLED &&
                            probe.state != RuntimeInstallState.BINARY_NOT_BUNDLED
                        if (allReady) {
                            OutlinedButton(
                                enabled = !probing && installed,
                                onClick = if (probe.supportsSelfCheck) launchSelfCheck else triggerProbe,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("组件自检")
                            }
                            FilledTonalButton(
                                enabled = !probing,
                                onClick = triggerProbe,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                            ) {
                                Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("重新校验")
                            }
                        } else if (!hasManagedSource && componentReady) {
                            Button(
                                onClick = onOpenAccounts,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) { Text("前往登录账号") }
                            OutlinedButton(
                                enabled = !probing,
                                onClick = triggerProbe,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) { Text("校验组件") }
                        } else {
                            Button(
                                enabled = !probing && installed,
                                onClick = if (probe.supportsSelfCheck) launchSelfCheck else triggerProbe,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (probe.supportsSelfCheck) "一键启动" else "检测组件")
                            }
                            OutlinedButton(
                                enabled = !probing,
                                onClick = triggerProbe,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("一键校验")
                            }
                        }
                    }
                }
            }
        }

        // 2. Group 1: New Conversation Defaults
        item(key = "codex_group_defaults") {
            CodexSettingsGroupHeader("新对话默认")
            CodexSettingsGroupCard {
                CodexSettingRow(
                    label = "默认账号",
                    value = managedRec?.let { listOfNotNull(it.title, it.workspaceName).joinToString(" · ") } ?: "未设置",
                    onClick = onOpenAccounts,
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "默认模型",
                    value = when {
                        !hasManagedSource -> "需先登录账号"
                        loadingCatalog -> "读取中…"
                        selectedModel != null -> selectedModel.displayName
                        pref.modelId != null -> pref.modelId
                        else -> "未指定"
                    },
                    enabled = hasManagedSource && componentReady,
                    onClick = { activeSheet = CodexActiveSheet.MODEL },
                )
                if (selectedModel != null && selectedModel.supportedEfforts.isNotEmpty()) {
                    CodexRowDivider()
                    CodexSettingRow(
                        label = "思考强度",
                        value = pref.effortId ?: "自动",
                        enabled = !loadingCatalog,
                        onClick = { activeSheet = CodexActiveSheet.EFFORT },
                    )
                }
                CodexRowDivider()
                CodexSettingRow(
                    label = "响应速度",
                    value = if (pref.serviceTier == "fast" && selectedModel?.supportsPriorityTier == true) "快速" else "标准",
                    enabled = hasManagedSource && !loadingCatalog,
                    onClick = { activeSheet = CodexActiveSheet.SPEED },
                )
            }
            Text(
                text = "以下默认配置仅作用于此后新建的 Codex 对话，不会改写已有会话绑定。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }

        // 3. Group 2: Permissions & Capabilities
        item(key = "codex_group_capabilities") {
            CodexSettingsGroupHeader("权限与能力")
            CodexSettingsGroupCard {
                CodexSettingRow(
                    label = "默认权限",
                    value = when (currentPreset) {
                        CodexPermissionPreset.READ_ONLY -> "只读"
                        CodexPermissionPreset.ASK -> "按需询问"
                        CodexPermissionPreset.AUTO_REVIEW -> "自动审查"
                        CodexPermissionPreset.FULL_ACCESS -> "完全访问"
                    },
                    warning = currentPreset == CodexPermissionPreset.FULL_ACCESS,
                    onClick = { activeSheet = CodexActiveSheet.PERMISSION },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "原生联网搜索",
                    value = when (pref.webSearch) {
                        "live" -> "实时搜索"
                        "cached" -> "缓存搜索"
                        else -> "关闭"
                    },
                    onClick = { activeSheet = CodexActiveSheet.WEB_SEARCH },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "Codex 原生绘图",
                    value = when {
                        !hasManagedSource -> "需官方登录"
                        nativeImageOn -> "已开启"
                        else -> "关闭"
                    },
                    onClick = { activeSheet = CodexActiveSheet.NATIVE_IMAGE },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "V8 代码执行",
                    value = if (pref.codeModeEnabled) "已开启" else "关闭",
                    onClick = { activeSheet = CodexActiveSheet.CODE_MODE },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = stringResource(R.string.codex_connection_title),
                    value = if (pref.connectionEnabled) "已启用 · $enabledGroupsCount 项" else "已暂停",
                    onClick = onOpenEngineToolConnections,
                )
            }
        }

        // 4. Group 3: Reply & Follow-up
        item(key = "codex_group_reply") {
            CodexSettingsGroupHeader("回答与追问")
            CodexSettingsGroupCard {
                CodexSettingRow(
                    label = "推理摘要",
                    value = when (pref.reasoningSummary) {
                        "detailed" -> "详细"
                        "concise" -> "简洁"
                        "none" -> "关闭"
                        else -> "自动"
                    },
                    onClick = { activeSheet = CodexActiveSheet.REASONING_SUMMARY },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "输出详细度",
                    value = when (pref.outputVerbosity) {
                        "high" -> "高"
                        "low" -> "低"
                        else -> "中"
                    },
                    onClick = { activeSheet = CodexActiveSheet.OUTPUT_VERBOSITY },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "运行中追问方式",
                    value = if (pref.followUpMode == "queue") "排队等待" else "实时引导",
                    onClick = { activeSheet = CodexActiveSheet.FOLLOW_UP_MODE },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "补充指令",
                    value = if (pref.guidance.isBlank()) "未设置" else "${pref.guidance.length} 字符",
                    onClick = { activeSheet = CodexActiveSheet.GUIDANCE },
                )
            }
        }

        // 5. Group 4: Workspace & Diagnostics
        item(key = "codex_group_workspace") {
            CodexSettingsGroupHeader("工作区与诊断")
            CodexSettingsGroupCard {
                CodexSettingRow(
                    label = "默认工作区路径",
                    value = pref.defaultWorkspaceDir.ifBlank { "跟随 Kiyori" },
                    onClick = { activeSheet = CodexActiveSheet.WORKSPACE_PATH },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "新对话配置预览",
                    value = "TOML",
                    onClick = { activeSheet = CodexActiveSheet.CONFIG_PREVIEW },
                )
                CodexRowDivider()
                CodexSettingRow(
                    label = "全局工具权限",
                    value = "管理",
                    onClick = onOpenToolPermissions,
                )
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    // Native Image Generation explicit confirmation dialog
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

    // Bottom Sheets for every single Codex preference
    when (activeSheet) {
        CodexActiveSheet.MODEL -> {
            CodexModelPickerSheet(
                models = models,
                selectedSlug = pref.modelId,
                loading = loadingCatalog,
                onRefresh = { catalogRefreshTick++ },
                onSelect = { model ->
                    updatePreset {
                        it.copy(
                            modelId = model.slug,
                            effortId = it.effortId?.takeIf { e -> e in model.supportedEfforts },
                            serviceTier = if (model.supportsPriorityTier) it.serviceTier else "standard",
                        )
                    }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.EFFORT -> {
            val efforts = selectedModel?.supportedEfforts.orEmpty()
            CodexSingleChoiceBottomSheet(
                title = "默认思考强度",
                description = "控制新对话默认推理深度，对话内可按轮次临时调整。",
                selected = pref.effortId,
                options = listOf(CodexSheetOption<String?>(null, "自动", "由模型根据任务复杂度自行决定")) +
                    efforts.map { level -> CodexSheetOption(level, level) },
                onSelect = { level ->
                    updatePreset { it.copy(effortId = level) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.SPEED -> {
            val priorityAllowed = selectedModel?.supportsPriorityTier == true
            CodexSingleChoiceBottomSheet(
                title = "默认响应速度",
                description = if (priorityAllowed) {
                    "快速模式优先响应，可能按更高倍率消耗账号额度。"
                } else {
                    "当前所选默认模型仅支持标准速度。"
                },
                selected = if (pref.serviceTier == "fast" && priorityAllowed) "fast" else "standard",
                options = listOf(
                    CodexSheetOption("standard", "标准", "默认响应速率，平衡速度与额度"),
                    CodexSheetOption("fast", "快速（Priority）", "优先响应，可能消耗更多账号额度", enabled = priorityAllowed),
                ),
                onSelect = { tier ->
                    updatePreset { it.copy(serviceTier = tier) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.PERMISSION -> {
            PermissionPolicyDrawer(
                agy = false,
                forDefaults = true,
                canAuto = true,
                activePreset = currentPreset,
                editable = true,
                blockMessage = null,
                onDismiss = { activeSheet = null },
            ) { preset, dismiss ->
                updatePreset { it.copy(permissionPreset = preset.id) }
                dismiss()
            }
        }

        CodexActiveSheet.WEB_SEARCH -> {
            CodexSingleChoiceBottomSheet(
                title = "原生联网搜索",
                description = "控制 Codex 官方内置搜索模式，独立于 Kiyori 搜索扩展。",
                selected = pref.webSearch,
                options = listOf(
                    CodexSheetOption("live", "实时搜索", "优先联网检索最新公开信息"),
                    CodexSheetOption("cached", "缓存搜索", "优先使用索引缓存结果，响应更快"),
                    CodexSheetOption("disabled", "关闭", "不启用 Codex 原生联网搜索"),
                ),
                onSelect = { mode ->
                    updatePreset { it.copy(webSearch = mode) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.NATIVE_IMAGE -> {
            CodexSingleChoiceBottomSheet(
                title = "Codex 原生图片生成",
                description = if (hasManagedSource) {
                    "仅在 Codex 官方登录且非只读模式下生效，独立于 Kiyori 工具连接。"
                } else {
                    "需先在「我的账号 → Codex」完成 Codex 官方登录后才能开启。"
                },
                selected = nativeImageOn,
                options = listOf(
                    CodexSheetOption(false, "关闭", "不调用 Codex 原生生图通道"),
                    CodexSheetOption(
                        value = true,
                        title = "开启 Codex 官方原生绘图",
                        subtitle = "直接消耗官方账号额度，不再逐张弹窗确认",
                        enabled = hasManagedSource,
                    ),
                ),
                onSelect = { enable ->
                    activeSheet = null
                    if (enable && !nativeImageOn) {
                        confirmNativeImageConsent = true
                    } else if (!enable && nativeImageOn) {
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
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.CODE_MODE -> {
            CodexSingleChoiceBottomSheet(
                title = "V8 代码执行",
                description = "允许 Codex 在独立配套组件沙箱中运行 JavaScript 进行计算与验证。",
                selected = pref.codeModeEnabled,
                options = listOf(
                    CodexSheetOption(true, "开启", "启用内置 V8 沙箱代码宿主"),
                    CodexSheetOption(false, "关闭", "禁用配套组件内 V8 代码执行"),
                ),
                onSelect = { enabled ->
                    updatePreset { it.copy(codeModeEnabled = enabled) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.REASONING_SUMMARY -> {
            CodexSingleChoiceBottomSheet(
                title = "推理摘要",
                description = "控制模型思考过程摘要的展示粒度。",
                selected = pref.reasoningSummary,
                options = listOf(
                    CodexSheetOption("detailed", "详细", "输出完整推理步骤摘要"),
                    CodexSheetOption("concise", "简洁", "仅展示关键思路要点"),
                    CodexSheetOption("auto", "自动", "由服务端按模型默认策略输出"),
                    CodexSheetOption("none", "关闭", "不请求推理过程摘要"),
                ),
                onSelect = { value ->
                    updatePreset { it.copy(reasoningSummary = value) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.OUTPUT_VERBOSITY -> {
            CodexSingleChoiceBottomSheet(
                title = "输出详细度",
                description = "调整新对话中 Codex 回复正文的信息密度。",
                selected = pref.outputVerbosity,
                options = listOf(
                    CodexSheetOption("high", "高", "更详尽的解释与上下文说明"),
                    CodexSheetOption("medium", "中（默认）", "平衡完整性与阅读效率"),
                    CodexSheetOption("low", "低", "精简直给，减少额外铺垫"),
                ),
                onSelect = { value ->
                    updatePreset { it.copy(outputVerbosity = value) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.FOLLOW_UP_MODE -> {
            CodexSingleChoiceBottomSheet(
                title = "运行中追问方式",
                description = "决定当前回合仍在执行时发送文本消息的行为。",
                selected = pref.followUpMode,
                options = listOf(
                    CodexSheetOption("steer", "实时引导（Steer）", "向正在进行的回合直接补充指令（带附件自动转排队）"),
                    CodexSheetOption("queue", "排队等待（Queue）", "暂存到发送队列，本轮结束后自动作为下一轮发送"),
                ),
                onSelect = { value ->
                    updatePreset { it.copy(followUpMode = value) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.GUIDANCE -> {
            CodexGuidanceEditorSheet(
                initialText = pref.guidance,
                explicitlySet = pref.guidanceExplicitlySet,
                onSave = { text ->
                    updatePreset { it.copy(guidance = text, guidanceExplicitlySet = true) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.WORKSPACE_PATH -> {
            val kiyoriUnifiedRoots = remember(context) {
                runCatching { com.kiyori.platform.storage.KiyoriArtifactStoragePolicy.roots(context) }.getOrNull()
            }
            CodexWorkspacePathEditorSheet(
                initialPath = pref.defaultWorkspaceDir,
                placeholder = kiyoriUnifiedRoots?.android ?: "/storage/emulated/0/Download/Kiyori/workspace",
                onSave = { path ->
                    updatePreset { it.copy(defaultWorkspaceDir = path) }
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        CodexActiveSheet.CONFIG_PREVIEW -> {
            val previewToml = remember(pref, proxySummary) {
                val preset = CodexPermissionPreset.parse(pref.permissionPreset)
                buildString {
                    appendLine("# 新对话偏好，实际能力还取决于模型与账号权限")
                    appendLine("""source = "codex_managed"""")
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
            }
            CodexConfigPreviewSheet(
                toml = previewToml,
                onDismiss = { activeSheet = null },
            )
        }

        null -> Unit
    }
}

@Composable
private fun CodexSettingsGroupHeader(title: String) {
    val colors = LocalKiyoriSettingsColors.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = colors.secondaryText,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun CodexSettingsGroupCard(content: @Composable () -> Unit) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            content()
        }
    }
}

@Composable
private fun CodexRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

@Composable
private fun CodexSettingRow(
    label: String,
    value: String,
    enabled: Boolean = true,
    warning: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(0.45f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            modifier = Modifier.weight(0.55f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                warning -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 0.85f else 0.35f),
        )
    }
}

@Composable
private fun <T> CodexSingleChoiceBottomSheet(
    title: String,
    description: String?,
    selected: T,
    options: List<CodexSheetOption<T>>,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(title = title, onClose = dismiss, compact = true) {
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { opt ->
                    val isSelected = selected == opt.value
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = when {
                            isSelected && opt.danger -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            isSelected -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.2.dp else 0.75.dp,
                            color = when {
                                isSelected && opt.danger -> MaterialTheme.colorScheme.error
                                isSelected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .selectable(
                                selected = isSelected,
                                enabled = opt.enabled,
                                role = Role.RadioButton,
                            ) {
                                if (!isSelected) onSelect(opt.value)
                                dismiss()
                            },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RadioButton(selected = isSelected, onClick = null, enabled = opt.enabled)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = opt.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = when {
                                        !opt.enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                        opt.danger -> MaterialTheme.colorScheme.error
                                        isSelected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                if (!opt.subtitle.isNullOrBlank()) {
                                    Text(
                                        text = opt.subtitle,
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
    }
}

@Composable
private fun CodexModelPickerSheet(
    models: List<CodexSettingsModelItem>,
    selectedSlug: String?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onSelect: (CodexSettingsModelItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(
            title = "选择默认模型",
            onClose = dismiss,
            compact = true,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "共 ${models.size} 个可用模型",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    enabled = !loading,
                    onClick = onRefresh,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("刷新目录")
                }
            }
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (models.size > 6) {
                KiyoriSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.kiyori_engines_selector_search_hint),
                )
            }
            val trimmed = query.trim()
            val visible = models.filter {
                trimmed.isEmpty() || it.displayName.contains(trimmed, true) || it.slug.contains(trimmed, true)
            }
            if (visible.isEmpty() && !loading) {
                Text(
                    text = if (models.isEmpty()) "暂未获取到可用模型目录，请点击右上角刷新。" else stringResource(R.string.mnn_no_search_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    visible.forEach { model ->
                        val checked = selectedSlug == model.slug
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (checked) 1.2.dp else 0.75.dp,
                                color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .selectable(selected = checked, enabled = !loading, role = Role.RadioButton) {
                                    onSelect(model)
                                    dismiss()
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RadioButton(selected = checked, onClick = null, enabled = !loading)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = model.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    val detail = buildString {
                                        if (model.slug != model.displayName) append(model.slug)
                                        if (model.supportedEfforts.isNotEmpty()) {
                                            if (isNotEmpty()) append(" · ")
                                            append("思考强度")
                                        }
                                        if (model.supportsPriorityTier) {
                                            if (isNotEmpty()) append(" · ")
                                            append("支持快速")
                                        }
                                    }
                                    if (detail.isNotEmpty()) {
                                        Text(
                                            text = detail,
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
        }
    }
}

@Composable
private fun CodexGuidanceEditorSheet(
    initialText: String,
    explicitlySet: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(title = "补充指令", onClose = dismiss, compact = true) {
            Text(
                text = "仅作为新建 Codex 对话的默认附加说明，不影响已有对话。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 2000) draft = it },
                label = { Text("新对话补充指令") },
                supportingText = { Text("${draft.length} / 2000") },
                placeholder = { Text("默认用中文，修改前先告诉我影响范围…") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (draft.isNotBlank()) {
                    OutlinedButton(
                        onClick = { draft = "" },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    ) { Text("清空") }
                }
                Button(
                    enabled = draft.trim() != initialText || !explicitlySet,
                    onClick = {
                        onSave(draft.trim())
                        dismiss()
                    },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                ) { Text("保存指令") }
            }
        }
    }
}

@Composable
private fun CodexWorkspacePathEditorSheet(
    initialPath: String,
    placeholder: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialPath) { mutableStateOf(initialPath) }
    val valid = validWorkspacePreference(draft)
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(title = "默认工作区路径", onClose = dismiss, compact = true) {
            Text(
                text = "留空则自动跟随 Kiyori 统一工作区目录；仅接受绝对路径，禁止根目录或上级穿越。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 512) draft = it },
                label = { Text("工作区绝对路径") },
                isError = !valid,
                supportingText = {
                    Text(if (valid) "示例：$placeholder" else "请输入以 / 开头的有效绝对目录路径")
                },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = draft.isNotBlank(),
                    onClick = { draft = "" },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                ) { Text("跟随默认") }
                Button(
                    enabled = valid && draft.trim() != initialPath,
                    onClick = {
                        onSave(draft.trim())
                        dismiss()
                    },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                ) { Text("保存路径") }
            }
        }
    }
}

@Composable
private fun CodexConfigPreviewSheet(
    toml: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(
            title = "新对话配置预览",
            onClose = dismiss,
            compact = true,
            footer = {
                FilledTonalButton(
                    onClick = {
                        context.copyPlainTextToClipboard("Codex 配置预览", toml)
                        copied = true
                    },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (copied) "已复制配置预览" else "复制配置预览")
                }
            },
        ) {
            Surface(
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = toml,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                )
            }
        }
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
