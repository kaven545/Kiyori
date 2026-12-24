package com.kiyori.feature.toolbox.screens.uidebugger

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.ai.assistance.operit.services.UIDebuggerService
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.ToolboxForm
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.launch

@Composable
fun UIDebuggerScreen(navController: NavController, viewModel: UIDebuggerViewModel = UIDebuggerViewModel.getInstance()) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val running by UIDebuggerService.isServiceRunning.collectAsState()
    var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var accessibilityEnabled by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.initialize(context.applicationContext)
        accessibilityEnabled = UIHierarchyManager.isAccessibilityServiceEnabled(context)
    }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayAllowed = Settings.canDrawOverlays(context)
                scope.launch {
                    accessibilityEnabled = UIHierarchyManager.isAccessibilityServiceEnabled(context)
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun perform(successMessage: String? = null, action: () -> Unit) {
        try {
            action()
            error = null
            successMessage?.let(feedback::show)
        } catch (failure: Exception) {
            AppLogger.e("UIDebugger", "Unable to change debugger service state", failure)
            val msg = "操作失败，请检查悬浮窗权限和系统服务限制后重试。"
            error = msg
            feedback.show(msg)
        }
    }
    val mist = kiyoriMistBackdropColors()
    Box(Modifier.fillMaxSize()) {
        ToolboxForm {
            Text(
                stringResource(R.string.ui_debugger_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToolboxSection("界面检查器", Icons.AutoMirrored.Outlined.OpenInNew) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (running) "悬浮检查器正在运行" else "检查器未启动",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    KiyoriStatusBadge(
                        label = if (running) "运行中" else "已停止",
                        containerColor = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "在其他应用上方查看控件树、属性与当前 Activity，所有操作沿用当前工具权限。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            perform("悬浮检查器已启动") {
                                ContextCompat.startForegroundService(context, Intent(context, UIDebuggerService::class.java))
                            }
                        },
                        enabled = overlayAllowed && !running,
                        shape = KiyoriUiShapes.pill,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("启动检查器")
                    }
                    OutlinedButton(
                        onClick = { perform("悬浮检查器已停止") { context.stopService(Intent(context, UIDebuggerService::class.java)) } },
                        enabled = running,
                        shape = KiyoriUiShapes.pill,
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("停止检查器")
                    }
                }
            }
            ToolboxSection("前置权限与通道", Icons.Outlined.Security) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = mist.sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("悬浮窗权限", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (overlayAllowed) "已允许显示在其他应用上层" else "启动前需要允许显示在其他应用上层",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        KiyoriStatusBadge(
                            label = if (overlayAllowed) "已授权" else "未授权",
                            containerColor = if (overlayAllowed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                            contentColor = if (overlayAllowed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = mist.sunkenFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("内置无障碍服务", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (accessibilityEnabled) "已连接，可读取目标页面控件树" else "开启后可实时抓取页面节点结构与属性",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        KiyoriStatusBadge(
                            label = if (accessibilityEnabled) "已连接" else "未开启",
                            containerColor = if (accessibilityEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (accessibilityEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = {
                            perform {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                            }
                        },
                        shape = KiyoriUiShapes.pill,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(if (overlayAllowed) "管理悬浮窗" else "授予悬浮窗") }
                    OutlinedButton(
                        onClick = { perform { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } },
                        shape = KiyoriUiShapes.pill,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.AccessibilityNew, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("无障碍设置")
                    }
                }
            }
            error?.let { message ->
                Surface(shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = { error = null }) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭错误提示", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}
