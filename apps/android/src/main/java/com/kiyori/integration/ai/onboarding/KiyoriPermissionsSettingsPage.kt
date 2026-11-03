package com.kiyori.integration.ai.onboarding

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.ui.components.KiyoriTopBarIconButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val KIYORI_PERMISSION_SETTINGS_PAGE_TITLE = "权限管理"

internal fun kiyoriPermissionActionLabel(action: KiyoriPermissionActionKind, status: KiyoriPermissionStatus): String? =
    when (action) {
        KiyoriPermissionActionKind.REQUEST_RUNTIME -> "请求授权"
        KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS -> "系统管理"
        KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS -> "查看设置"
        KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS ->
            if (status == KiyoriPermissionStatus.GRANTED) "系统管理" else "前往开启"
        KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "配置组件" else "前往启用"
        KiyoriPermissionActionKind.CONFIGURE_SHIZUKU ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "配置服务" else "请求授权"
        KiyoriPermissionActionKind.REQUEST_ROOT -> "请求授权"
        KiyoriPermissionActionKind.NONE -> null
    }

@Composable
internal fun KiyoriPermissionsSettingsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var snapshot by remember(context) { mutableStateOf(readKiyoriPermissionSnapshot(context)) }
    var refreshRequestId by remember { mutableLongStateOf(0L) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshFailed by remember { mutableStateOf(false) }
    var activePermissionId by remember { mutableStateOf<KiyoriPermissionId?>(null) }
    var waitingForActivityReturn by remember { mutableStateOf(false) }
    var operationGeneration by remember { mutableLongStateOf(0L) }

    fun requestRefresh() {
        refreshing = true
        refreshRequestId += 1L
    }

    fun finishOperation(generation: Long) {
        if (generation != operationGeneration) return
        activePermissionId = null
        waitingForActivityReturn = false
        requestRefresh()
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { finishOperation(operationGeneration) }

    LaunchedEffect(refreshRequestId) {
        if (refreshRequestId == 0L) return@LaunchedEffect
        refreshing = true
        try {
            snapshot = withContext(Dispatchers.IO) { readKiyoriPermissionSnapshot(context.applicationContext) }
            refreshFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            refreshFailed = true
            KiyoriLogger.e("KiyoriPermissionsSettings", "刷新设备权限状态失败", error)
        } finally {
            refreshing = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Root/Shizuku 弹窗等待结果回调，不能因 ON_RESUME 提前解锁并接收旧结果。
                if (waitingForActivityReturn) finishOperation(operationGeneration) else requestRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            operationGeneration++
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun requestPermission(permissionId: KiyoriPermissionId, manageRuntime: Boolean = false) {
        if (activePermissionId != null || refreshing) return
        val action = if (manageRuntime) KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS
            else resolveKiyoriPermissionAction(permissionId, snapshot.status(permissionId))
        if (action == KiyoriPermissionActionKind.NONE) return
        operationGeneration++
        val generation = operationGeneration
        activePermissionId = permissionId
        waitingForActivityReturn = kiyoriPermissionReturnsViaActivity(action, snapshot.status(permissionId))
        try {
            when (action) {
                KiyoriPermissionActionKind.REQUEST_RUNTIME -> runtimePermissionLauncher.launch(
                    kiyoriRuntimePermissionsForSdk(Build.VERSION.SDK_INT, setOf(permissionId)).toTypedArray())
                KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS,
                KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS -> launchKiyoriApplicationPermissionSettings(context)
                KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS -> launchKiyoriPermissionSettings(context, permissionId)
                KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY -> performKiyoriAccessibilityAction(context)
                KiyoriPermissionActionKind.CONFIGURE_SHIZUKU -> {
                    waitingForActivityReturn = performKiyoriShizukuAction(context) { granted ->
                        scope.launch {
                            if (generation != operationGeneration) return@launch
                            try {
                                if (granted) activateKiyoriShizukuExecution()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                KiyoriLogger.e("KiyoriPermissionsSettings", "Shizuku execution activation failed", error)
                                showKiyoriPermissionActionFailure(context, permissionId)
                            }
                            finishOperation(generation)
                        }
                    }
                }
                KiyoriPermissionActionKind.REQUEST_ROOT -> RootAuthorizer.requestRootPermission {
                    scope.launch { finishOperation(generation) }
                }
                KiyoriPermissionActionKind.NONE -> Unit
            }
        } catch (error: Exception) {
            KiyoriLogger.e("KiyoriPermissionsSettings", "无法请求权限: $permissionId", error)
            finishOperation(generation)
            showKiyoriPermissionActionFailure(context, permissionId)
        }
    }

    // Lazy 子组合使用同一帧的活动项，避免旧 operationActive 与新 null 状态混用。
    val activePermission = activePermissionId
    val operationActive = activePermission != null
    KiyoriCollapsingSettingsPage(
        title = KIYORI_PERMISSION_SETTINGS_PAGE_TITLE, onBack = onBack, modifier = modifier,
        headerAction = {
            KiyoriTopBarIconButton(onClick = ::requestRefresh, enabled = !refreshing && !operationActive,
                modifier = Modifier.size(40.dp)) {
                if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh, "重新检查权限状态")
            }
        },
    ) {
        item(key = "kiyori_permissions_summary") {
            KiyoriPermissionSummaryCard(snapshot, Modifier.padding(horizontal = 15.dp), refreshing) {
                Text(when {
                    refreshFailed -> "更新失败，当前显示上次状态。请点击右上角重新检查。"
                    activePermission != null -> "正在处理「${kiyoriPermissionMetadata(activePermission).title(context)}」。返回后更新状态。"
                    else -> "展开下方分组，查看用途与当前状态，再逐项开启。"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        kiyoriPermissionGroups.forEach { group ->
            item(key = "kiyori_permissions_group_${group.id.name}") {
                KiyoriPermissionDisclosure(group, Modifier.padding(horizontal = 15.dp), snapshot = snapshot) {
                    group.permissionIds.forEach { permissionId ->
                        KiyoriPermissionItem(permissionId, snapshot.status(permissionId),
                            enabled = !operationActive && !refreshing, active = activePermission == permissionId,
                            onClick = { requestPermission(permissionId) },
                            onManageRuntime = { requestPermission(permissionId, manageRuntime = true) })
                    }
                }
            }
        }
        item(key = "permission_scope") { KiyoriPermissionScopeNote(Modifier.padding(horizontal = 15.dp)) }
    }
}
