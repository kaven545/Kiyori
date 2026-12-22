package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.engines.CodexImageSourceMode
import com.kiyori.capability.engines.EngineId
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.CodexConnectionPlugin
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.integration.ai.engines.HostProviderDiagnostic
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.runtime.engines.codex.CodexEngineAdapter
import com.kiyori.runtime.engines.codex.ManagedCodexLogin
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EngineToolConnectionPage(
    onOpenToolPermissions: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val manager = remember(context) { ModelConfigManager(context.applicationContext) }
    val pref by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()
    val accounts by directory.chatGpt.collectAsStateWithLifecycle()
    val diagnostics = assembly.componentDiagnostics
    val inspection by diagnostics.inspection.collectAsStateWithLifecycle()
    val component = inspection.result
    val componentReady = component.state == com.kiyori.capability.engines.RuntimeInstallState.READY
    val supportsLogin = componentReady && "codex_managed" in component.supportedCapabilities
    androidx.lifecycle.compose.LifecycleResumeEffect(diagnostics) {
        val job = scope.launch { diagnostics.onResume() }
        onPauseOrDispose { job.cancel() }
    }
    val registration = pref.registrationId ?: accounts.activeRegistration?.connectionId?.value
    val account = accounts.registrations.firstOrNull { it.connectionId.value == registration }
    val summaries by manager.configSummariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var searches by remember { mutableStateOf<List<HostProviderDiagnostic>>(emptyList()) }
    var images by remember { mutableStateOf<List<HostProviderDiagnostic>>(emptyList()) }
    var configs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<String?>(null) }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val managed = pref.managedLoginId != null
    val enabled = pref.connectionEnabled
    val groups = CodexConnectionPlugin.expanded(pref.tools)
    val mode = CodexImageSourceMode.parse(pref.imageSourceMode)

    LaunchedEffect(refresh, summaries) {
        loading = true
        try {
            val result = withContext(Dispatchers.IO) {
                Triple(assembly.tools.diagnoseSearchProviders(), assembly.tools.diagnoseImageProviders(),
                    summaries.mapNotNull { summary ->
                        if (!CodexImageGeneration.official(summary.apiProviderType.name, summary.apiEndpoint)) return@mapNotNull null
                        val cfg = manager.getModelConfig(summary.id) ?: return@mapNotNull null
                        if (assembly.tools.images.accepts(CodexImageGeneration.Credentials(
                            cfg.apiProviderType.name, cfg.apiEndpoint, cfg.apiKey, cfg.useMultipleApiKeys,
                        ))) summary.id to summary.name else null
                    })
            }
            searches = result.first
            images = result.second
            configs = result.third
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            error = "无法读取服务配置，请刷新后重试。"
        } finally {
            loading = false
        }
    }

    fun save(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    assembly.bindingRepository.updateCodexPreset { old ->
                        transform(old.copy(tools = CodexConnectionPlugin.expanded(old.tools))).copy(toolsExplicitlyConfigured = true)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = "设置未保存，请重试。"
            }
        }
    }

    fun changeLogin(logout: Boolean) {
        if (loginJob != null) return
        val partition = pref.managedLoginId ?: UUID.randomUUID().toString()
        val target = account
        error = null
        loginJob = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val adapter = assembly.registry.get(EngineId.CODEX) as CodexEngineAdapter
                    val label = adapter.manageLogin(partition, logout) { challenge ->
                        withContext(Dispatchers.Main) { code = challenge }
                    }
                    // Finish the encrypted link write even when the browser transition disposes this page.
                    withContext(kotlinx.coroutines.NonCancellable) {
                        assembly.bindingRepository.updateCodexPreset { old ->
                            if (logout) {
                                check(old.managedLoginId == partition)
                                old.copy(
                                    managedLoginId = null, managedIdentity = null,
                                    imageSourceMode = if (old.imageSourceMode == "codex_official") "disabled" else old.imageSourceMode,
                                    tools = if (old.imageSourceMode == "codex_official") old.tools - "image" else old.tools,
                                )
                            } else {
                                check(target != null && old.managedLoginId == null &&
                                    (old.registrationId == null || old.registrationId == target.connectionId.value))
                                check(directory.chatGpt.value.registrations.any {
                                    it.connectionId == target.connectionId && it.grantEpoch == target.grantEpoch && it.hasInferenceGrant
                                })
                                old.copy(
                                    managedLoginId = partition, managedIdentity = label,
                                    // A legacy, unavailable source is not consent to spend a newly linked account's quota.
                                    imageSourceMode = if (old.imageSourceMode == "codex_official") "disabled" else old.imageSourceMode,
                                    tools = if (old.imageSourceMode == "codex_official") old.tools - "image" else old.tools,
                                    registrationId = target.connectionId.value, grantEpoch = target.grantEpoch,
                                    firstChatGptPlanConfirmed = false,
                                )
                            }
                        }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                error = "授权超时，请重新获取设备码。"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = when (failure.message) {
                    "CODEX_UPDATE_REQUIRED" -> "请先更新同签名的 Codex 配套组件。"
                    "CODEX_RUNTIME_BUSY" -> "Codex 正在运行，请在当前任务结束后再操作。"
                    else -> "操作未完成，请检查配套组件、账号设备码授权和网络后重试。"
                }
            } finally {
                code = null
                loginJob = null
            }
        }
    }

    if (confirmLogout) KiyoriAlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("退出 Codex 官方登录？") },
        text = { Text("此登录下的旧线程将无法续聊，本地消息保留。新对话将使用原套餐连接。") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; changeLogin(true) }) { Text("退出登录") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } },
    )

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.codex_connection_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item("status") {
            ConnectionCard("连接状态", "关闭后暂停 Kiyori 工具和原生绘图，保留登录和设置。官方搜索独立控制。",
                Icons.Outlined.Extension, KiyoriSemanticTone.BLUE) {
                ConnectionSwitch("连接 Kiyori 工具", if (enabled) "已启用" else "已暂停", enabled) { on ->
                    save { it.copy(connectionEnabled = on) }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { error = null; refresh++ }, enabled = !loading) {
                    Icon(Icons.Outlined.Refresh, null)
                    Text("重新检查本机配置")
                }
            }
        }
        item("official") {
            ConnectionCard("Codex 官方登录", pref.managedIdentity ?: "当前使用 Kiyori 的 ChatGPT 套餐连接，支持对话和按模型授权的搜索。",
                Icons.Outlined.Terminal, KiyoriSemanticTone.GREEN) {
                Text(if (managed) "新建 Codex 对话使用上方账号的额度，旧对话继续使用原连接。图片生成需在下方单独开启。"
                    else "原生绘图需由配套组件登录官方 Codex。请使用同一账号和工作区，登录后新建的 Codex 对话将使用该账号额度。凭据仅由配套组件保管。",
                    style = MaterialTheme.typography.bodyMedium)
                if (managed && (account?.hasInferenceGrant != true || account.grantEpoch != pref.grantEpoch)) {
                    Text("套餐授权已变化。请核对账号并重新关联官方登录。", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onOpenAccount) { Text("管理套餐账号") }
                }
                if (loginJob != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    code?.let { challenge ->
                        Text("请在本人设备输入下方授权码，请勿分享。")
                        Text(challenge, style = MaterialTheme.typography.headlineSmall)
                        Button(onClick = {
                            runCatching { uri.openUri(ManagedCodexLogin.DEVICE_URL) }
                                .onFailure { error = "请在浏览器打开 ${ManagedCodexLogin.DEVICE_URL}" }
                        }) { Text("打开官方授权页") }
                    }
                    TextButton(onClick = { loginJob?.cancel() }) { Text("取消") }
                } else if (inspection.checking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在检查配套组件…")
                } else if (!supportsLogin) {
                    val issue = component.issue
                    Text(when {
                        issue != null -> stringResource(issue.explanation)
                        componentReady -> "请更新同签名的配套组件，以支持官方登录。"
                        else -> "登录前请先检测配套组件。此检查不使用模型额度。"
                    }, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { scope.launch { diagnostics.checkComponent() } }) {
                        Text(if (issue == null) "检测组件" else "重新检测")
                    }
                } else if (managed) {
                    OutlinedButton(onClick = { confirmLogout = true }) { Text("退出官方登录") }
                } else if (account?.hasInferenceGrant == true) {
                    Text("套餐工作区 · ${account.workspaceLabel ?: account.maskedIdentity ?: account.displayLabel}",
                        style = MaterialTheme.typography.labelLarge)
                    Button(onClick = { changeLogin(false) }) { Text("获取设备码并登录") }
                } else {
                    Button(onClick = onOpenAccount) { Text("先连接 ChatGPT 套餐") }
                }
            }
        }
        item("search") {
            ConnectionCard("联网搜索", "每轮只使用一个来源。官方搜索取决于模型与工作区授权。",
                Icons.Outlined.Language, KiyoriSemanticTone.CYAN) {
                val host = pref.webSearch == "disabled" && "web_search" in groups
                Column(Modifier.selectableGroup()) {
                    listOf("live" to "官方实时", "cached" to "官方缓存", "disabled" to "关闭搜索").forEach { (id, label) ->
                        ConnectionOption(label, null, !host && pref.webSearch == id) {
                            save { it.copy(webSearch = id, tools = it.tools - "web_search") }
                        }
                    }
                    Text("Kiyori 搜索扩展", style = MaterialTheme.typography.labelLarge)
                    searches.forEach { provider ->
                        ConnectionOption(provider.displayName, provider.diagnosticMessage,
                            host && pref.webSearchProviderId in setOf(provider.providerId, provider.toolName),
                            enabled && provider.callable && !loading) {
                            save { it.copy(webSearch = "disabled", webSearchProviderId = provider.providerId, tools = it.tools + "web_search") }
                        }
                    }
                }
            }
        }
        item("images") {
            ConnectionCard("图片生成", "官方绘图使用 Codex 额度。扩展和独立 API 每次单独确认，可能另计费。",
                Icons.Outlined.Image, KiyoriSemanticTone.PURPLE) {
                Column(Modifier.selectableGroup()) {
                    ConnectionOption("关闭绘图", null, mode == CodexImageSourceMode.DISABLED) {
                        save { it.copy(imageSourceMode = "disabled", tools = it.tools - "image") }
                    }
                    ConnectionOption("Codex 原生绘图", if (managed) "开启后使用官方账号额度，不再逐张弹窗。只读模式下关闭" else "请先完成上方官方登录",
                        mode == CodexImageSourceMode.CODEX_OFFICIAL && managed && "image" in groups, enabled && managed) {
                        save { it.copy(imageSourceMode = "codex_official", tools = it.tools + "image") }
                    }
                    images.forEach { provider ->
                        ConnectionOption(provider.displayName, provider.diagnosticMessage,
                            mode == CodexImageSourceMode.KIYORI_EXTENSION && pref.imageProviderId in setOf(provider.providerId, provider.toolName),
                            enabled && provider.callable && !loading) {
                            save { it.copy(imageSourceMode = CodexImageSourceMode.KIYORI_EXTENSION.id,
                                imageProviderId = provider.providerId, tools = it.tools + "image") }
                        }
                    }
                    configs.forEach { (id, name) ->
                        ConnectionOption(name, "OpenAI 独立 API · 另计费",
                            mode == CodexImageSourceMode.OPENAI_API && pref.imageConfigId == id, enabled && !loading) {
                            save { it.copy(imageSourceMode = CodexImageSourceMode.OPENAI_API.id,
                                imageConfigId = id, tools = it.tools + "image") }
                        }
                    }
                }
                if (!loading && configs.isEmpty()) Text("如需独立 API，请在模型与 API 添加官方 OpenAI 单密钥配置。",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item("permissions") {
            ConnectionCard("工具授权", "关闭立即限制后续调用。新增工具请新建 Codex 对话。",
                Icons.Outlined.Security, KiyoriSemanticTone.ORANGE) {
                listOf(
                    Triple("files", "文件与工作区", "读取文件、提出修改并保留撤销记录"),
                    Triple("terminal", "终端", "在内置 Ubuntu 环境执行命令"),
                    Triple("plan", "任务计划", "同步目标与任务进度"),
                    Triple("memory", "记忆库", "查询和保存当前空间的记忆"),
                    Triple("web_open", "读取指定网页", "通过共享浏览器打开指定网址"),
                    Triple("extensions", "调用其他扩展", "仅显示已启用且有权限的工具"),
                ).forEach { (id, label, detail) ->
                    ConnectionSwitch(label, detail, id in groups, enabled) { on ->
                        save { it.copy(tools = if (on) it.tools + id else it.tools - id) }
                    }
                }
                OutlinedButton(onClick = onOpenToolPermissions, modifier = Modifier.fillMaxWidth()) {
                    Text("管理全局工具权限")
                }
            }
        }
    }
}

@Composable
private fun ConnectionOption(
    label: String, detail: String?, checked: Boolean, enabled: Boolean = true, choose: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(checked, enabled, Role.RadioButton, onClick = choose).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(checked, null, enabled = enabled)
        ConnectionLabels(label, detail, enabled)
    }
}

@Composable
private fun ConnectionSwitch(
    label: String, detail: String, checked: Boolean, enabled: Boolean = true, toggle: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
        .toggleable(checked, enabled, Role.Switch, onValueChange = toggle).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ConnectionLabels(label, detail, enabled)
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
private fun RowScope.ConnectionLabels(label: String, detail: String?, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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
