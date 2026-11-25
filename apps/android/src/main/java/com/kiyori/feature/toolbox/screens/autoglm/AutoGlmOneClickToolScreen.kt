package com.kiyori.feature.toolbox.screens.autoglm

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 保留旧导航身份；配置不再创建供应商专属模型，也不覆盖用户密钥。 */
@Composable
fun AutoGlmOneClickToolScreen(
    navController: NavController,
    onNavigateToModelConfig: () -> Unit,
    onBack: () -> Unit = { navController.popBackStack() },
) {
    AutoGlmWorkbench(onBack, onNavigateToModelConfig, startWithConfiguration = true)
}

private data class ChannelReadinessItem(
    val title: String,
    val detail: String,
    val ready: Boolean,
    val badge: String,
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun AutoGlmConfiguration(onNavigateToModelConfig: () -> Unit, onBusyChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val configs = remember { ModelConfigManager(context) }
    val bindings = remember { FunctionalConfigManager(context) }
    var models by remember { mutableStateOf<List<ModelConfigSummary>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var channels by remember { mutableStateOf<List<ChannelReadinessItem>>(emptyList()) }
    var overlayReady by remember { mutableStateOf(false) }
    var packageEnabled by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { onBusyChange(false) } }
    LaunchedEffect(refresh) {
        busy = true; onBusyChange(true)
        try {
            configs.initializeIfNeeded(); bindings.initializeIfNeeded()
            models = configs.getAllConfigSummaries()
            val binding = bindings.getConfigMappingForFunction(FunctionType.UI_CONTROLLER)
            selected = binding.configId
            selectedIndex = binding.modelIndex
            val a11yReady = UIHierarchyManager.isAccessibilityServiceEnabled(context)
            overlayReady = Settings.canDrawOverlays(context)
            val shizukuStatus = com.kiyori.runtime.tools.system.ShizukuAuthorizer.getStatusSnapshot()
            val shizukuReady = shizukuStatus.serviceRunning && shizukuStatus.binderAlive && shizukuStatus.permissionGranted
            val rootReady = com.kiyori.runtime.tools.system.RootAuthorizer.hasRootAccess.value
            val pkgManager = PackageManager.getInstance(context, AIToolHandler.getInstance(context))
            packageEnabled = pkgManager.isPackageEnabled("automatic_ui_base")
            channels = buildList {
                add(
                    ChannelReadinessItem(
                        title = "内置无障碍",
                        detail = if (a11yReady) "主屏观察、节点抓取与手势执行可用" else "开启后可在主屏自动识别与点击",
                        ready = a11yReady,
                        badge = if (a11yReady) "已连接" else "未就绪",
                    ),
                )
                add(
                    ChannelReadinessItem(
                        title = "悬浮窗权限",
                        detail = if (overlayReady) "底部进度卡片与点击反馈浮层可用" else "授权后可显示任务进度浮层与接管按钮",
                        ready = overlayReady,
                        badge = if (overlayReady) "已授权" else "未授权",
                    ),
                )
                add(
                    ChannelReadinessItem(
                        title = "Shizuku",
                        detail = when {
                            shizukuReady -> "UID ${shizukuStatus.uid ?: 2000} · 支持虚拟屏小窗与系统命令"
                            shizukuStatus.serviceRunning -> "服务运行中，等待授权"
                            else -> "未启动（可选，用于独立虚拟屏小窗）"
                        },
                        ready = shizukuReady,
                        badge = when {
                            shizukuReady -> "已授权"
                            shizukuStatus.serviceRunning -> "待授权"
                            else -> "未启动"
                        },
                    ),
                )
                if (rootReady) {
                    add(
                        ChannelReadinessItem(
                            title = "Root 权限",
                            detail = "高权限执行通道已就绪",
                            ready = true,
                            badge = "已授权",
                        ),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            AppLogger.e("PhoneAutomation", "Cannot read configuration", failure)
            feedback.show("读取设置失败：${failure.message}")
        } finally {
            busy = false; onBusyChange(false)
        }
    }

    val selectedLabel = models.firstOrNull { it.id == selected }?.let { "${it.name} · ${it.modelName}" } ?: ""

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ToolboxSection("手机操作模型", Icons.Outlined.SmartToy) {
                Text(
                    "选择支持图片理解与界面定位的视觉模型。AutoGLM 可作为候选，也可绑定其他已配置的视觉模型；聊天与工具箱共用同一模型配置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { if (!busy && models.isNotEmpty()) expanded = !expanded },
                ) {
                    KiyoriCompactTextField(
                        value = selectedLabel.ifBlank { "选择已有模型配置" },
                        onValueChange = {},
                        readOnly = true,
                        enabled = !busy,
                        label = { Text("当前绑定模型") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        models.forEach { model ->
                            val isSelected = model.id == selected
                            DropdownMenuItem(
                                text = { Text("${model.name} · ${model.modelName}") },
                                trailingIcon = if (isSelected) { { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) } } else null,
                                onClick = { selected = model.id; selectedIndex = model.modelIndex; expanded = false },
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && selected.isNotBlank(),
                        shape = KiyoriUiShapes.control,
                        onClick = {
                            busy = true; onBusyChange(true)
                            scope.launch {
                                try {
                                    val config = checkNotNull(configs.getModelConfig(selected)) { "模型配置已被移除" }
                                    check(config.enableDirectImageProcessing) { "请先在模型设置启用该模型的图片理解能力" }
                                    bindings.setConfigForFunction(FunctionType.UI_CONTROLLER, selected, selectedIndex)
                                    EnhancedAIService.refreshServiceForFunction(context, FunctionType.UI_CONTROLLER)
                                    feedback.show("手机操作模型已保存")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    AppLogger.e("PhoneAutomation", "Cannot save model binding", failure)
                                    feedback.show("保存未完成：${failure.message}")
                                } finally {
                                    busy = false; onBusyChange(false)
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.Save, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "正在保存…" else "保存模型配置")
                    }
                    TextButton(onClick = onNavigateToModelConfig, enabled = !busy) { Text("管理模型与识图能力") }
                }
            }

            ToolboxSection("执行通道与悬浮窗", Icons.Outlined.VerifiedUser) {
                channels.forEach { item ->
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall)
                                Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            KiyoriStatusBadge(
                                label = item.badge,
                                containerColor = if (item.ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (item.ready) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    "内置无障碍、Shizuku 与 Root 独立并存，授权后即时生效；主屏观察与点击优先走内置无障碍，虚拟屏与高权限命令走 Shizuku/Root。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        enabled = !busy,
                        shape = KiyoriUiShapes.control,
                    ) { Text("系统无障碍") }
                    if (!overlayReady) {
                        FilledTonalButton(
                            onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                                )
                            },
                            enabled = !busy,
                            shape = KiyoriUiShapes.control,
                        ) { Text("授权悬浮窗") }
                    }
                    OutlinedButton(onClick = { refresh++ }, enabled = !busy, shape = KiyoriUiShapes.control) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("刷新状态")
                    }
                }
            }

            ToolboxSection("统一手机自动化工具", Icons.Outlined.Extension) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("工具包 · automatic_ui_base", style = MaterialTheme.typography.titleSmall)
                    KiyoriStatusBadge(
                        label = if (packageEnabled) "已启用" else "未启用",
                        containerColor = if (packageEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                        contentColor = if (packageEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                Text(
                    "聊天助手调用 run_task 与工具箱任务页共用同一执行器和任务日志。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    enabled = !busy,
                    shape = KiyoriUiShapes.control,
                    onClick = {
                        busy = true; onBusyChange(true)
                        scope.launch {
                            try {
                                PackageManager.getInstance(context, AIToolHandler.getInstance(context)).enablePackage("automatic_ui_base")
                                packageEnabled = true
                                feedback.show("已启用统一手机自动化工具")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                AppLogger.e("PhoneAutomation", "Cannot enable automation package", failure)
                                feedback.show("启用失败：${failure.message}")
                            } finally {
                                busy = false; onBusyChange(false)
                            }
                        }
                    },
                ) { Text(if (packageEnabled) "重新确认启用" else "启用统一工具") }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}
