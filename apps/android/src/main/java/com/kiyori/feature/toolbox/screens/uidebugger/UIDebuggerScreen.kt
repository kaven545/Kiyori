package com.kiyori.feature.toolbox.screens.uidebugger

import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.platform.util.AppLogger

@Composable
fun UIDebuggerScreen(navController: NavController, viewModel: UIDebuggerViewModel = UIDebuggerViewModel.getInstance()) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val running by UIDebuggerService.isServiceRunning.collectAsState()
    var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(viewModel) { viewModel.initialize(context.applicationContext) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) overlayAllowed = Settings.canDrawOverlays(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun perform(action: () -> Unit) {
        try { action(); error = null }
        catch (failure: Exception) {
            AppLogger.e("UIDebugger", "Unable to change debugger service state", failure)
            error = "操作失败，请检查悬浮窗权限和系统服务限制后重试。"
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.ui_debugger_description), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ToolboxSection("界面检查器", Icons.AutoMirrored.Outlined.OpenInNew) {
            Text(if (running) "悬浮检查器正在运行" else "检查器未启动", style = MaterialTheme.typography.titleSmall)
            Text("在其他应用上方查看控件树、属性与 Activity，所有操作沿用当前工具权限。", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { perform { context.startService(Intent(context, UIDebuggerService::class.java)) } },
                    enabled = overlayAllowed && !running, shape = KiyoriUiShapes.control) { Text("启动检查器") }
                OutlinedButton(onClick = { perform { context.stopService(Intent(context, UIDebuggerService::class.java)) } },
                    enabled = running, shape = KiyoriUiShapes.control) { Text("停止检查器") }
            }
        }
        ToolboxSection("悬浮窗权限", Icons.Outlined.Security) {
            Text(if (overlayAllowed) "已允许显示在其他应用上层" else "启动前需要允许显示在其他应用上层。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { perform {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            } }) { Text(if (overlayAllowed) "管理权限" else "授予权限") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
