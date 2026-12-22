package com.kiyori.ui.engines

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.CodexWorkspaceRoot
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Codex-dedicated bottom control center drawer triggered from the input bar's Tune button
 * (in both Agent and Classic input layouts) whenever the current conversation runs on Codex.
 * Houses the full-width four-tier permission selector, runtime/path overview, Codex native
 * controls, and Kiyori capability bridge toggles without crowding the narrow input bar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexControlCenterDrawer(
    visible: Boolean,
    execution: ConversationExecution,
    onOpenFullCodexSettings: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val configSummaries by modelConfigManager.configSummariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val officialImageConfigs = remember(configSummaries) {
        configSummaries.filter { CodexImageGeneration.official(it.apiProviderType.name, it.apiEndpoint) }
    }

    val choice = execution.choice
    var permissionPreset by remember(choice.revision) { mutableStateOf(choice.permissionPreset) }
    var webSearch by remember(choice.revision) { mutableStateOf(choice.webSearch) }
    var reasoningSummary by remember(choice.revision) { mutableStateOf(choice.reasoningSummary) }
    var outputVerbosity by remember(choice.revision) { mutableStateOf(choice.outputVerbosity) }
    var serviceTier by remember(choice.revision) { mutableStateOf(choice.serviceTier) }
    var followUpMode by remember(choice.revision) { mutableStateOf(choice.followUpMode) }
    var codeModeEnabled by remember(choice.revision) { mutableStateOf(choice.codeModeEnabled) }
    var enabledTools by remember(choice.revision) { mutableStateOf(choice.tools.ifEmpty { DefaultEnginePreference.DEFAULT_CODEX_TOOL_GROUPS }) }
    var imageSourceMode by remember(choice.revision) { mutableStateOf(choice.imageSourceMode) }
    var imageConfigId by remember(choice.revision) { mutableStateOf(choice.imageConfigId) }
    var guidance by remember(choice.revision) { mutableStateOf(choice.guidance) }
    var alsoSaveAsDefault by remember(choice.revision) { mutableStateOf(false) }
    var compacting by remember { mutableStateOf(false) }

    val workspaceBindings by produceState<List<CodexWorkspaceRoot>>(emptyList(), execution.chatId, execution.workspace) {
        value = withContext(Dispatchers.IO) {
            assembly.resolveWorkspaceBindings(execution.chatId, choice.defaultWorkspaceDir)
        }
    }
    val proxySummary = remember(context) { HostCodexProxyRelay.currentProxySummary(context) }

    fun buildUpdatedPreference(): DefaultEnginePreference = choice.copy(
        permissionPreset = permissionPreset,
        webSearch = webSearch,
        reasoningSummary = reasoningSummary,
        outputVerbosity = outputVerbosity,
        serviceTier = serviceTier,
        followUpMode = followUpMode,
        codeModeEnabled = codeModeEnabled,
        tools = enabledTools,
        imageSourceMode = imageSourceMode,
        imageConfigId = imageConfigId,
        guidance = guidance.trim(),
    )

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "Codex 会话控制中心",
            onClose = dismissDrawer,
            compact = true,
            showScrollHandle = true,
            footer = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = alsoSaveAsDefault,
                            onCheckedChange = { alsoSaveAsDefault = it },
                        )
                        Text(
                            text = "同时保存为后续新 Codex 对话的默认策略",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onOpenFullCodexSettings != null) {
                            OutlinedButton(
                                onClick = {
                                    dismissDrawer()
                                    onOpenFullCodexSettings()
                                },
                                modifier = Modifier.heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Outlined.Settings, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("完整设置")
                            }
                        }
                        Button(
                            enabled = execution.editable,
                            onClick = {
                                execution.apply(buildUpdatedPreference(), alsoSaveAsDefault, dismissDrawer)
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        ) {
                            Text("应用到当前对话")
                        }
                    }
                }
            },
        ) {
            // 分区 0：运行环境与 Android/Ubuntu 路径映射概览
            CodexDrawerSection(title = "运行环境与工作区路径", icon = Icons.Outlined.Terminal) {
                val primary = workspaceBindings.firstOrNull()
                val envLabel = when {
                    primary == null -> "尚未获取可写工作区"
                    primary.isDefaultPolicy -> "跟随 Kiyori 默认工作区"
                    primary.environment == "linux" -> "已绑定 Ubuntu Linux 工作区"
                    else -> "已绑定 Android 项目目录"
                }
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "$envLabel${if (workspaceBindings.size > 1) "（共 ${workspaceBindings.size} 个目录）" else ""}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (workspaceBindings.isNotEmpty()) {
                            workspaceBindings.take(3).forEach { ws ->
                                val tag = if (ws.environment == "linux") "Ubuntu" else "Android"
                                Text(
                                    text = "[$tag] ${ws.displayPath}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = if (primary?.isDefaultPolicy == true) {
                                    "与 Kiyori 文件管理及内置 Ubuntu 终端共用同一默认工作区；可在「项目」或「工作台」单独绑定文件夹。"
                                } else {
                                    "Kiyori 文件工具与内置 Ubuntu 终端自动共用此绑定目录，修改生成可撤销 Diff。"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = "请先在系统设置授予存储权限，或在「项目 / 工作台」绑定文件夹。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Text(
                            text = "网络代理：$proxySummary（由 Kiyori 统一托管）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 分区 1：权限与执行策略（全宽四档卡片，彻底消除窄屏挤压截断）
            CodexDrawerSection(title = "权限与执行策略", icon = Icons.Outlined.Security) {
                val activePreset = CodexPermissionPreset.parse(permissionPreset)
                val presetItems = listOf(
                    Triple(
                        CodexPermissionPreset.ASK,
                        "请求批准" to Icons.Outlined.GppGood,
                        "默认安全：工作区只读自动放行，写文件与执行 Ubuntu 终端命令前在对话内征求批准。",
                    ),
                    Triple(
                        CodexPermissionPreset.AUTO_REVIEW,
                        "帮我批准" to Icons.Outlined.AutoAwesome,
                        "智能审阅：启用 Codex 风险评估自动审阅（auto_review），常规操作放行，删除/高危操作人工确认。",
                    ),
                    Triple(
                        CodexPermissionPreset.FULL_ACCESS,
                        "完全访问权限" to Icons.Outlined.WarningAmber,
                        "免审批执行：直接编辑工作区文件与运行终端命令（仍保留 Diff 撤销与禁用工具硬底线）。",
                    ),
                    Triple(
                        CodexPermissionPreset.READ_ONLY,
                        "仅只读" to Icons.Outlined.Lock,
                        "纯对话与只读检索：禁止任何文件写入、删除与终端命令执行。",
                    ),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presetItems.forEach { (preset, titleIcon, desc) ->
                        val (label, icon) = titleIcon
                        val selected = activePreset == preset
                        val isFull = preset == CodexPermissionPreset.FULL_ACCESS
                        Surface(
                            onClick = { permissionPreset = preset.id },
                            shape = KiyoriUiShapes.control,
                            color = when {
                                selected && isFull -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                                selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else -> MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = if (selected) 1.2.dp else 0.75.dp,
                                color = when {
                                    selected && isFull -> MaterialTheme.colorScheme.error
                                    selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = when {
                                        isFull && selected -> MaterialTheme.colorScheme.error
                                        selected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isFull && selected) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = when {
                                        isFull && selected -> MaterialTheme.colorScheme.error
                                        selected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outline
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Text("运行中发送新消息", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("steer" to "实时引导（Steer）", "queue" to "排队等待（Queue）").forEach { (id, label) ->
                        FilterChip(selected = followUpMode == id, onClick = { followUpMode = id }, label = { Text(label) })
                    }
                }
            }

            // 分区 2：Codex 官方引擎选项（联网搜索、推理摘要、输出详细程度、速度、V8）
            CodexDrawerSection(title = "Codex 官方引擎控制", icon = Icons.Outlined.Tune) {
                Text("官方网页搜索（默认实时）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("live" to "实时", "cached" to "缓存", "disabled" to "关闭").forEach { (id, label) ->
                        FilterChip(selected = webSearch == id, onClick = { webSearch = id }, label = { Text(label) })
                    }
                }
                Text("推理摘要", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("detailed" to "详细", "concise" to "简洁", "auto" to "自动", "none" to "关闭").forEach { (id, label) ->
                        FilterChip(selected = reasoningSummary == id, onClick = { reasoningSummary = id }, label = { Text(label) })
                    }
                }
                Text("输出详细程度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("high" to "高", "medium" to "中", "low" to "低").forEach { (id, label) ->
                        FilterChip(selected = outputVerbosity == id, onClick = { outputVerbosity = id }, label = { Text(label) })
                    }
                }
                Text("运行速度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("standard" to "标准", "fast" to "快速").forEach { (id, label) ->
                        FilterChip(selected = serviceTier == id, onClick = { serviceTier = id }, label = { Text(label) })
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("内置 V8 JavaScript 代码宿主", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "在 Codex 独立沙箱中运行 JS 计算与验证",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = codeModeEnabled, onCheckedChange = { codeModeEnabled = it })
                }
            }

            // 分区 3：Kiyori 宿主能力桥接（工具组 + 生图后端）
            CodexDrawerSection(title = "Kiyori 宿主能力桥接", icon = Icons.Outlined.Build) {
                Text(
                    text = if (execution.bound) {
                        "按需开放给 Codex 调用的 Kiyori 能力（已开线程新增工具需新建对话或创建分支后生效）"
                    } else {
                        "按需开放给 Codex 调用的 Kiyori 能力（未勾选的工具不会暴露给模型）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "files" to "工作区文件读写",
                        "terminal" to "Ubuntu 终端",
                        "memory" to "记忆库",
                        "plan" to "计划同步",
                        "extensions" to "MCP/Skills/子智能体",
                        "web" to "Kiyori 搜索补位",
                    ).forEach { (id, label) ->
                        val active = id in enabledTools
                        FilterChip(
                            selected = active,
                            onClick = {
                                enabledTools = if (active) enabledTools - id else enabledTools + id
                            },
                            label = { Text(label) },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Text("图片生成后端", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "codex_official" to "Codex 官方（默认）",
                        "local_nightmare" to "Kiyori 绘图扩展",
                        "openai_api" to "OpenAI 独立 API",
                        "disabled" to "关闭",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = imageSourceMode == id,
                            onClick = {
                                imageSourceMode = id
                                enabledTools = if (id == "openai_api" || id == "local_nightmare") enabledTools + "image" else enabledTools - "image"
                            },
                            label = { Text(label) },
                        )
                    }
                }
                val imgHint = when (imageSourceMode) {
                    "codex_official" -> "默认优先走 Codex 官方通道；若当前 ChatGPT 套餐通道未下发原生生图工具，可随时切换为「Kiyori 绘图扩展」或「OpenAI 独立 API」。"
                    "local_nightmare" -> "自动调用 Kiyori 已启用的绘图扩展包（如 openai_draw / nanobanana_draw / qwen_draw）并内联展示。"
                    "openai_api" -> "使用下方选中的官方 OpenAI 单密钥配置直接调用生图 API（独立计费，每次确认）。"
                    else -> "当前会话关闭图片生成能力。"
                }
                Text(imgHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (imageSourceMode == "openai_api") {
                    if (officialImageConfigs.isEmpty()) {
                        Text("缺少官方 OpenAI 单密钥配置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            officialImageConfigs.forEach { cfg ->
                                FilterChip(
                                    selected = imageConfigId == cfg.id,
                                    onClick = { imageConfigId = cfg.id },
                                    label = { Text(cfg.name) },
                                )
                            }
                        }
                    }
                }
            }

            // 分区 4：补充指令与线程维护
            CodexDrawerSection(title = "指令与线程维护", icon = Icons.Outlined.Compress) {
                OutlinedTextField(
                    value = guidance,
                    onValueChange = { if (it.length <= 2000) guidance = it },
                    label = { Text("本对话补充指令") },
                    placeholder = { Text("为当前 Codex 对话附加专属约束或背景…") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (execution.bound) {
                    FilledTonalButton(
                        enabled = !compacting,
                        onClick = {
                            compacting = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { assembly.compactCodexChat(execution.chatId) }
                                compacting = false
                                Toast.makeText(
                                    context,
                                    if (ok) "已向 Codex 发起上下文压缩" else "当前无法压缩，请稍后重试",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Outlined.Compress, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (compacting) "正在压缩上下文…" else "立即压缩 Codex 会话上下文")
                    }
                }
            }
        }
    }
}

@Composable
private fun CodexDrawerSection(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}
