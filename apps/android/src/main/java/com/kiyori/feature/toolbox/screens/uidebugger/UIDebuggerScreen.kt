package com.kiyori.feature.toolbox.screens.uidebugger

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.ai.assistance.operit.services.UIDebuggerService
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.util.AppLogger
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
    var pending by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(pending, running) {
        val requested = pending ?: return@LaunchedEffect
        if (requested != running) {
            kotlinx.coroutines.delay(5000)
            if (UIDebuggerService.isServiceRunning.value != requested) error = "未收到检查器状态更新，请检查系统服务限制后重试。"
        }
        pending = null
    }
    fun perform(action: () -> Unit) {
        try {
            action()
            error = null

        } catch (failure: Exception) {
            AppLogger.e("UIDebugger", "Unable to change debugger service state", failure)
            val msg = "操作失败，请检查悬浮窗权限和系统服务限制后重试。"
            pending = null
            error = msg
            feedback.show(msg)
        }
    }
    fun manageOverlay() = perform {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }
    Box(Modifier.fillMaxSize()) {
        ToolboxForm {
            ToolboxSection("界面检查器", Icons.AutoMirrored.Outlined.OpenInNew) {
                Text("通过悬浮窗查看当前 Activity、控件树和属性，沿用已有工具权限。",
                    style = MaterialTheme.typography.bodyMedium)
                Button(
                    enabled = pending == null,
                    onClick = {
                        if (!running && !overlayAllowed) manageOverlay()
                        else perform {
                            val service = Intent(context, UIDebuggerService::class.java)
                            pending = !running
                            if (running) context.stopService(service) else ContextCompat.startForegroundService(context, service)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(if (running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(when {
                        pending == true -> "正在启动…"
                        pending == false -> "正在停止…"
                        running -> "停止检查器"
                        !overlayAllowed -> "授予悬浮窗权限"
                        else -> "启动检查器"
                    })
                }
            }
            ToolboxSection("权限与服务", Icons.Outlined.Security) {
                Surface(onClick = ::manageOverlay, color = androidx.compose.ui.graphics.Color.Transparent) {
                    ListItem(
                        supportingContent = { Text("用于在其他应用上方显示检查器") },
                        trailingContent = { Text(if (overlayAllowed) "已授权 ›" else "去授权 ›") },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    ) { Text("悬浮窗权限") }
                }
                HorizontalDivider()
                Surface(onClick = { perform { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } },
                    color = androidx.compose.ui.graphics.Color.Transparent) {
                    ListItem(
                        supportingContent = { Text("按需开启，读取控件树和节点属性") },
                        trailingContent = { Text(if (accessibilityEnabled) "已开启 ›" else "去设置 ›") },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    ) { Text("内置无障碍服务") }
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
