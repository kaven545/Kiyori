package com.kiyori.feature.toolbox.screens.autoglm

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.androidPermissionPreferences
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.platform.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 保留旧导航身份；配置不再创建供应商专属模型，也不覆盖用户密钥。 */
@Composable
fun AutoGlmOneClickToolScreen(navController: NavController, onNavigateToModelConfig: () -> Unit,
    onBack: () -> Unit = { navController.popBackStack() }) {
    AutoGlmWorkbench(onBack, onNavigateToModelConfig, startWithConfiguration = true)
}

@Composable
internal fun AutoGlmConfiguration(onNavigateToModelConfig: () -> Unit, onBusyChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configs = remember { ModelConfigManager(context) }
    val bindings = remember { FunctionalConfigManager(context) }
    var models by remember { mutableStateOf<List<ModelConfigSummary>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var readiness by remember { mutableStateOf("") }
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
            val shizukuStatus = com.kiyori.runtime.tools.system.ShizukuAuthorizer.getStatusSnapshot()
            val shizukuReady = shizukuStatus.serviceRunning && shizukuStatus.binderAlive && shizukuStatus.permissionGranted
            val rootReady = com.kiyori.runtime.tools.system.RootAuthorizer.hasRootAccess.value
            val shizukuText = when {
                shizukuReady -> "已授权 (UID ${shizukuStatus.uid ?: 2000})"
                shizukuStatus.serviceRunning -> "服务运行中（待授权）"
                else -> "未启动"
            }
            readiness = buildString {
                append("内置无障碍：").append(if (a11yReady) "已连接（主屏观察与点击）" else "未就绪")
                append("\nShizuku：").append(shizukuText)
                if (rootReady) append("\nRoot：已授权")
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AppLogger.e("PhoneAutomation", "Cannot read configuration", failure); message = "读取设置失败：${failure.message}" }
        finally { busy = false; onBusyChange(false) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ToolboxSection {
            Text("手机操作模型", style = MaterialTheme.typography.titleMedium)
            Text("选择支持图片理解和界面定位的模型。AutoGLM 可作为候选，也可使用已配置的其他视觉模型；实际准确性需要设备任务验证。", style = MaterialTheme.typography.bodyMedium)
            Text("聊天模型负责理解任务，手机操作模型负责逐步观察与执行；任务页和聊天使用同一配置。")
            Box {
                OutlinedButton(onClick = { expanded = true }, enabled = !busy) { Text(models.firstOrNull { it.id == selected }?.let { "${it.name} · ${it.modelName}" } ?: "选择已有模型配置") }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    models.forEach { model -> DropdownMenuItem(text = { Text("${model.name} · ${model.modelName}") },
                        onClick = { selected = model.id; selectedIndex = model.modelIndex; expanded = false }) }
                }
            }
            TextButton(onClick = onNavigateToModelConfig, enabled = !busy) { Text("管理模型与识图能力") }
            Button(enabled = !busy && selected.isNotBlank(), onClick = {
                busy = true; onBusyChange(true)
                scope.launch {
                    try {
                        val config = checkNotNull(configs.getModelConfig(selected)) { "模型配置已被移除" }
                        check(config.enableDirectImageProcessing) { "请先在模型设置启用该模型的图片理解能力" }
                        bindings.setConfigForFunction(FunctionType.UI_CONTROLLER, selected, selectedIndex)
                        EnhancedAIService.refreshServiceForFunction(context, FunctionType.UI_CONTROLLER)
                        message = "手机操作模型已保存。现有供应商配置与密钥保持原值。"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { AppLogger.e("PhoneAutomation", "Cannot save model binding", failure); message = "保存未完成：${failure.message}" }
                    finally { busy = false; onBusyChange(false) }
                }
            }) { Text(if (busy) "正在保存…" else "保存手机操作模型") }
        }
        ToolboxSection {
            Text("屏幕与执行器", style = MaterialTheme.typography.titleMedium)
            Text(readiness)
            Text("主屏使用当前选择的执行器；虚拟屏需要对应的特权通道。启用系统无障碍后，仍需在权限管理中明确选择执行模式。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, enabled = !busy) { Text("系统无障碍") }
                TextButton(onClick = { refresh++ }, enabled = !busy) { Text("刷新状态") }
            }
        }
        ToolboxSection {
            Text("统一自动化工具", style = MaterialTheme.typography.titleMedium)
            Text("聊天与工具箱共用一个手机自动化执行器。完整任务使用 run_task，虚拟屏通过屏幕选择指定。")
            OutlinedButton(enabled = !busy, onClick = {
                busy = true; onBusyChange(true)
                scope.launch {
                    try {
                        PackageManager.getInstance(context, AIToolHandler.getInstance(context)).enablePackage("automatic_ui_base")
                        message = "已启用手机自动化，可在任务页或聊天中使用。"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { AppLogger.e("PhoneAutomation", "Cannot enable automation package", failure); message = "启用失败：${failure.message}" }
                    finally { busy = false; onBusyChange(false) }
                }
            }) { Text("启用统一工具") }
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}
