package com.kiyori.feature.extensions.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.integration.ai.engines.EngineToolCatalog
import com.kiyori.integration.ai.engines.HostProviderDiagnostic
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Built-in "引擎工具连接" management page inside Extensions Center.
 *
 * Only stores per-engine visibility scope and explicit provider references —
 * never creates a second copy of package installation, account, or permission state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EngineToolConnectionPage(
    onOpenToolPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()

    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }

    val codexPreset by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val configSummaries by modelConfigManager.configSummariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val officialImageConfigs = remember(configSummaries) {
        configSummaries.filter { CodexImageGeneration.official(it.apiProviderType.name, it.apiEndpoint) }
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    var loadingDiagnostics by remember { mutableStateOf(true) }
    var searchProviders by remember { mutableStateOf<List<HostProviderDiagnostic>>(emptyList()) }
    var imageProviders by remember { mutableStateOf<List<HostProviderDiagnostic>>(emptyList()) }

    LaunchedEffect(refreshTick) {
        loadingDiagnostics = true
        val (s, i) = withContext(Dispatchers.IO) {
            assembly.tools.diagnoseSearchProviders() to assembly.tools.diagnoseImageProviders()
        }
        searchProviders = s
        imageProviders = i
        loadingDiagnostics = false
    }

    fun updateCodex(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        scope.launch(Dispatchers.IO) {
            assembly.bindingRepository.updateCodexPreset { prev ->
                transform(prev).copy(toolsExplicitlyConfigured = true)
            }
        }
    }

    KiyoriCollapsingSettingsPage(
        title = "引擎工具连接",
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "engine_tool_header") {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Codex 连接 Kiyori 宿主能力", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        TextButton(enabled = !loadingDiagnostics, onClick = { refreshTick++ }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                            Text("刷新状态", Modifier.padding(start = 4.dp))
                        }
                    }
                    Text(
                        text = "只配置对 Codex 开放的可见范围与提供方引用；扩展启停、环境变量与工具禁用底线仍由原所有者管理。清空分组不会自动恢复默认工具。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                    if (loadingDiagnostics) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }

        // 1. Core host capability groups
        item(key = "engine_tool_groups") {
            ConnectionCard(
                title = "基础宿主能力范围",
                subtitle = "新对话按以下可见范围声明；已有线程缩权立即生效，扩权需新建分支",
                icon = Icons.Outlined.Build,
                tone = KiyoriSemanticTone.BLUE,
            ) {
                val groups = listOf(
                    Triple(EngineToolCatalog.GROUP_FILES, "文件与工作区", "读写对话或项目绑定的工作区目录，生成可撤销 Diff"),
                    Triple(EngineToolCatalog.GROUP_TERMINAL, "终端（Ubuntu PRoot）", "在 Kiyori 内置终端中执行命令，受当前权限模式约束"),
                    Triple(EngineToolCatalog.GROUP_PLAN, "计划同步", "将目标与任务清单同步到工作台进度胶囊"),
                    Triple(EngineToolCatalog.GROUP_MEMORY, "记忆库", "检索与写入当前激活记忆空间中 AI 可见的笔记"),
                    Triple(EngineToolCatalog.GROUP_WEB_OPEN, "网页读取（指定 URL）", "通过共享浏览器读取用户指定的单个网页，不连带开启关键词搜索"),
                    Triple(EngineToolCatalog.GROUP_EXTENSIONS, "已选扩展（MCP / Skills / ToolPkg）", "按本轮可用目录分页查询并调用已允许的扩展，禁止绕过被关闭能力"),
                )
                groups.forEachIndexed { idx, (key, title, desc) ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    val checked = key in codexPreset.tools || (key == EngineToolCatalog.GROUP_WEB_OPEN && EngineToolCatalog.GROUP_WEB_LEGACY in codexPreset.tools)
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(desc, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                        Switch(
                            checked = checked,
                            onCheckedChange = { on ->
                                updateCodex { prev ->
                                    val base = prev.tools - EngineToolCatalog.GROUP_WEB_LEGACY
                                    prev.copy(tools = if (on) base + key else base - key)
                                }
                            },
                        )
                    }
                }
            }
        }

        // 2. Host Web Search provider (explicit selection & live diagnostics)
        item(key = "engine_tool_web_search") {
            ConnectionCard(
                title = "Kiyori 宿主联网搜索提供方",
                subtitle = "当 Codex 设为「使用已连接的 Kiyori 搜索」时，仅调用下方显式选中的提供方",
                icon = Icons.Outlined.Language,
                tone = KiyoriSemanticTone.CYAN,
            ) {
                if (searchProviders.isEmpty() && !loadingDiagnostics) {
                    Text("未检测到可用的搜索扩展包。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                } else {
                    Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        searchProviders.forEach { diag ->
                            val selected = codexPreset.webSearchProviderId == diag.providerId ||
                                codexPreset.webSearchProviderId == diag.toolName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = selected,
                                        enabled = diag.callable,
                                        role = Role.RadioButton,
                                    ) {
                                        updateCodex { prev ->
                                            prev.copy(
                                                webSearchProviderId = diag.providerId,
                                                tools = prev.tools + EngineToolCatalog.GROUP_WEB_SEARCH,
                                            )
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RadioButton(selected = selected, onClick = null, enabled = diag.callable)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(diag.displayName, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        text = if (diag.callable) "已启用且配置通过 · ${diag.toolName}" else diag.diagnosticMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (diag.callable) colors.secondaryText else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Explicit Image Generation provider (no guessing, no fake ChatGPT plan claim)
        item(key = "engine_tool_image") {
            val currentMode = CodexImageSourceMode.parse(codexPreset.imageSourceMode)
            ConnectionCard(
                title = "绘图提供方",
                subtitle = "当前 ChatGPT 套餐通道不含原生绘图；需在此显式指定可验证的绘图扩展或独立 API",
                icon = Icons.Outlined.Image,
                tone = KiyoriSemanticTone.PURPLE,
            ) {
                if (currentMode == CodexImageSourceMode.CODEX_OFFICIAL || currentMode == CodexImageSourceMode.LOCAL_NIGHTMARE) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (currentMode == CodexImageSourceMode.CODEX_OFFICIAL) {
                                "旧配置「Codex 官方生图」在当前套餐通道不可用，请下方明确选择绘图服务或关闭。"
                            } else {
                                "旧配置未指定具体绘图扩展；系统不会猜测包名或自动扣费，请显式选择。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        CodexImageSourceMode.DISABLED to "关闭",
                        CodexImageSourceMode.KIYORI_EXTENSION to "Kiyori 绘图扩展",
                        CodexImageSourceMode.OPENAI_API to "OpenAI 独立 API（另计费）",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = currentMode == mode,
                            onClick = {
                                updateCodex { prev ->
                                    val nextTools = if (mode == CodexImageSourceMode.DISABLED) {
                                        prev.tools - EngineToolCatalog.GROUP_IMAGE
                                    } else {
                                        prev.tools + EngineToolCatalog.GROUP_IMAGE
                                    }
                                    prev.copy(imageSourceMode = mode.id, tools = nextTools)
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }

                if (currentMode == CodexImageSourceMode.KIYORI_EXTENSION) {
                    if (imageProviders.isEmpty() && !loadingDiagnostics) {
                        Text(
                            text = "未发现已安装的绘图扩展包（如 openai_draw / qwen_draw），请先在扩展中心安装并启用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            imageProviders.forEach { diag ->
                                val selected = codexPreset.imageProviderId == diag.providerId ||
                                    codexPreset.imageProviderId == diag.toolName
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .selectable(
                                            selected = selected,
                                            enabled = diag.callable,
                                            role = Role.RadioButton,
                                        ) {
                                            updateCodex { prev ->
                                                prev.copy(
                                                    imageSourceMode = CodexImageSourceMode.KIYORI_EXTENSION.id,
                                                    imageProviderId = diag.providerId,
                                                    tools = prev.tools + EngineToolCatalog.GROUP_IMAGE,
                                                )
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    RadioButton(selected = selected, onClick = null, enabled = diag.callable)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(diag.displayName, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            text = if (diag.callable) "已启用且配置通过 · ${diag.toolName}" else diag.diagnosticMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (diag.callable) colors.secondaryText else MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (currentMode == CodexImageSourceMode.OPENAI_API) {
                    if (officialImageConfigs.isEmpty()) {
                        Text(
                            text = "未找到官方 OpenAI 单密钥配置，请先在「模型与 API」中添加官方 OpenAI 单密钥。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text(
                            text = "每次生图均须人工确认并独立计费，不复用会话级批准。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            officialImageConfigs.forEach { cfg ->
                                FilterChip(
                                    selected = codexPreset.imageConfigId == cfg.id,
                                    onClick = {
                                        updateCodex { prev ->
                                            prev.copy(
                                                imageSourceMode = CodexImageSourceMode.OPENAI_API.id,
                                                imageConfigId = cfg.id,
                                                tools = prev.tools + EngineToolCatalog.GROUP_IMAGE,
                                            )
                                        }
                                    },
                                    label = { Text(cfg.name) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. DSH note + global ToolPermissionSystem entry
        item(key = "engine_tool_dsh_and_permissions") {
            ConnectionCard(
                title = "DeepSeek Harness 与统一权限底线",
                subtitle = "DSH 第一期仅使用主机自有工具与主机审批，不向其暴露 Kiyori 反向执行工具",
                icon = Icons.Outlined.Security,
                tone = KiyoriSemanticTone.ORANGE,
            ) {
                OutlinedButton(
                    onClick = onOpenToolPermissions,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Security, null, Modifier.size(18.dp))
                    Text("管理 Kiyori 全局工具权限（显式禁用对所有引擎生效）", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    content: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        border = BorderStroke(0.6.dp, colors.divider),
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
