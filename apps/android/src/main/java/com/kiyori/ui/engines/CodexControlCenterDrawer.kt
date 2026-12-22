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
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.capability.engines.CodexPermissionPreset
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
 * whenever the current conversation is running on the Codex engine.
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
    var enabledTools by remember(choice.revision) { mutableStateOf(choice.tools) }
    var imageSourceMode by remember(choice.revision) { mutableStateOf(choice.imageSourceMode) }
    var imageConfigId by remember(choice.revision) { mutableStateOf(choice.imageConfigId) }
    var guidance by remember(choice.revision) { mutableStateOf(choice.guidance) }
    var compacting by remember { mutableStateOf(false) }

    val workspaceRoots by produceState<List<String>>(emptyList(), execution.chatId, execution.workspace) {
        value = withContext(Dispatchers.IO) {
            assembly.resolveWorkspaceRoots(execution.chatId, choice.defaultWorkspaceDir)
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
                            execution.apply(buildUpdatedPreference(), false, dismissDrawer)
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    ) {
                        Text("应用到当前对话")
                    }
                }
            },
        ) {
            // 分区 1：权限模式（请求批准 / 帮我批准 / 完全访问权限 / 仅只读）
            CodexDrawerSection(title = "权限与执行策略", icon = Icons.Outlined.Security) {
                val activePreset = CodexPermissionPreset.parse(permissionPreset)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        Triple(CodexPermissionPreset.ASK, Icons.Outlined.GppGood, "请求批准"),
                        Triple(CodexPermissionPreset.AUTO_REVIEW, Icons.Outlined.AutoAwesome, "帮我批准"),
                        Triple(CodexPermissionPreset.FULL_ACCESS, Icons.Outlined.WarningAmber, "完全访问"),
                    ).forEach { (preset, icon, label) ->
                        val selected = activePreset == preset
                        val isFull = preset == CodexPermissionPreset.FULL_ACCESS
                        Surface(
                            onClick = { permissionPreset = preset.id },
                            shape = KiyoriUiShapes.control,
                            color = when {
                                selected && isFull -> MaterialTheme.colorScheme.errorContainer
                                selected -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = if (selected) 1.dp else 0.75.dp,
                                color = when {
                                    selected && isFull -> MaterialTheme.colorScheme.error
                                    selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                },
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = when {
                                        selected && isFull -> MaterialTheme.colorScheme.onErrorContainer
                                        selected -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                val presetDesc = when (activePreset) {
                    CodexPermissionPreset.ASK -> "读取绑定工作区自动放行；写文件、执行终端等操作会在对话内请求你的批准。"
                    CodexPermissionPreset.AUTO_REVIEW -> "启用 Codex 风险评估自动审阅，常规读写放行，高危操作回落人工确认。"
                    CodexPermissionPreset.FULL_ACCESS -> "无需批准直接编辑工作区并运行终端（仍保留变更快照回滚与禁用工具硬底线）。"
                    CodexPermissionPreset.READ_ONLY -> "仅只读模式：禁止所有文件写入、删除和终端执行。"
                }
                Text(presetDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("切换为纯对话只读", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = activePreset == CodexPermissionPreset.READ_ONLY,
                        onCheckedChange = { ro -> permissionPreset = if (ro) "read_only" else "ask" },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Text("运行中发送新消息", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("steer" to "实时引导（Steer）", "queue" to "排队等待（Queue）").forEach { (id, label) ->
                        FilterChip(selected = followUpMode == id, onClick = { followUpMode = id }, label = { Text(label) })
                    }
                }
            }

            // 分区 2：联网搜索、推理摘要、输出详细程度与速度
            CodexDrawerSection(title = "联网搜索与输出控制", icon = Icons.Outlined.Tune) {
                Text("网页搜索", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("详细程度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("high" to "高", "medium" to "中", "low" to "低").forEach { (id, label) ->
                                FilterChip(selected = outputVerbosity == id, onClick = { outputVerbosity = id }, label = { Text(label) })
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("运行速度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("standard" to "标准", "fast" to "快速").forEach { (id, label) ->
                                FilterChip(selected = serviceTier == id, onClick = { serviceTier = id }, label = { Text(label) })
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("内置 V8 JavaScript 代码宿主", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = codeModeEnabled, onCheckedChange = { codeModeEnabled = it })
                }
            }

            // 分区 3：Kiyori 能力桥接与绑定工作区
            CodexDrawerSection(title = "Kiyori 能力与工作区", icon = Icons.Outlined.Build) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (workspaceRoots.isEmpty()) "尚未绑定项目/工作区文件夹" else "已自动挂载 ${workspaceRoots.size} 个目录",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (workspaceRoots.isEmpty()) "在左侧「项目」或右上角「工作台」绑定目录即可直接读写" else workspaceRoots.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "files" to "文件编辑",
                        "terminal" to "终端/Linux",
                        "memory" to "记忆库",
                        "plan" to "计划同步",
                        "extensions" to "MCP/Skills/子智能体",
                        "web" to "Kiyori 浏览器补位",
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
                Text("图片生成后端（默认 Codex 官方）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "codex_official" to "Codex 官方（默认）",
                        "openai_api" to "OpenAI 独立 API",
                        "local_nightmare" to "Kiyori 绘图扩展",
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
                Text("网络路由：$proxySummary", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
