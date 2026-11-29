package com.kiyori.integration.ai.onboarding

import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.SettingsApplications
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.accessibility.KiyoriAccessibilityService
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import com.kiyori.runtime.tools.system.ShizukuStatusSnapshot
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val KIYORI_PERMISSION_SETTINGS_PAGE_TITLE = "权限管理"

private enum class PermissionStatusFilter(val label: String) {
    ALL("全部"),
    ACTION_REQUIRED("待开启"),
    GRANTED("已授权"),
}

internal fun kiyoriExecutionModeLabel(level: AndroidPermissionLevel?): String = when (level) {
    null, AndroidPermissionLevel.STANDARD -> "标准"
    AndroidPermissionLevel.ACCESSIBILITY -> "内置无障碍"
    AndroidPermissionLevel.DEBUGGER -> "Shizuku / ADB"
    AndroidPermissionLevel.ADMIN -> "管理员"
    AndroidPermissionLevel.ROOT -> "Root"
}

internal fun kiyoriPermissionActionLabel(action: KiyoriPermissionActionKind, status: KiyoriPermissionStatus): String? =
    when (action) {
        KiyoriPermissionActionKind.REQUEST_RUNTIME -> "请求授权"
        KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS -> "系统管理"
        KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS -> "查看设置"
        KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS ->
            if (status == KiyoriPermissionStatus.GRANTED) "系统管理" else "前往开启"
        KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "停用旧服务" else "前往启用"
        KiyoriPermissionActionKind.CONFIGURE_SHIZUKU ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "配置服务" else "请求授权"
        KiyoriPermissionActionKind.REQUEST_ROOT -> "请求授权"
        KiyoriPermissionActionKind.NONE -> null
    }

private data class ActiveCapabilitiesState(
    val accessibilityEnabled: Boolean,
    val accessibilityConnected: Boolean,
    val legacyAccessibilityEnabled: Boolean,
    val shizukuInstalled: Boolean,
    val shizukuSnapshot: ShizukuStatusSnapshot,
    val deviceRooted: Boolean,
    val rootGranted: Boolean,
)

private fun readActiveCapabilitiesState(context: Context): ActiveCapabilitiesState =
    ActiveCapabilitiesState(
        accessibilityEnabled = UIHierarchyManager.isServiceEnabled(context),
        accessibilityConnected = KiyoriAccessibilityService.connection.value != null,
        legacyAccessibilityEnabled = UIHierarchyManager.hasLegacyServiceEnabled(context),
        shizukuInstalled = ShizukuAuthorizer.isShizukuInstalled(context),
        shizukuSnapshot = ShizukuAuthorizer.getStatusSnapshot(),
        deviceRooted = RootAuthorizer.isRooted.value,
        rootGranted = RootAuthorizer.hasRootAccess.value,
    )

@Composable
internal fun KiyoriPermissionsSettingsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val accessibilityConnection by KiyoriAccessibilityService.connection.collectAsState()
    val rootGrantedState by RootAuthorizer.hasRootAccess.collectAsState()
    val deviceRootedState by RootAuthorizer.isRooted.collectAsState()
    var snapshot by remember(context) { mutableStateOf(readKiyoriPermissionSnapshot(context)) }
    var capabilities by remember(context) { mutableStateOf(readActiveCapabilitiesState(context)) }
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

    // 监听无障碍连接与 Root 状态变化，自动刷新页面状态。
    LaunchedEffect(accessibilityConnection, rootGrantedState, deviceRootedState) {
        requestRefresh()
    }

    LaunchedEffect(refreshRequestId) {
        if (refreshRequestId == 0L) return@LaunchedEffect
        refreshing = true
        try {
            val (nextSnapshot, nextCapabilities) = withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                readKiyoriPermissionSnapshot(appContext) to readActiveCapabilitiesState(appContext)
            }
            snapshot = nextSnapshot
            capabilities = nextCapabilities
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
        val shizukuListener: () -> Unit = { requestRefresh() }
        ShizukuAuthorizer.addStateChangeListener(shizukuListener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Root/Shizuku 弹窗等待结果回调，不能因 ON_RESUME 提前解锁并接收旧结果。
                if (waitingForActivityReturn) finishOperation(operationGeneration) else requestRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            operationGeneration++
            ShizukuAuthorizer.removeStateChangeListener(shizukuListener)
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
                    kiyoriRuntimePermissionsForSdk(Build.VERSION.SDK_INT, setOf(permissionId)).toTypedArray(),
                )
                KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS,
                KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS,
                -> launchKiyoriApplicationPermissionSettings(context)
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
    var statusFilter by rememberSaveable { mutableStateOf(PermissionStatusFilter.ALL) }
    val summary = remember(snapshot) { summarizeKiyoriPermissions(snapshot) }
    val settingsColors = LocalKiyoriSettingsColors.current
    KiyoriCollapsingSettingsPage(
        title = KIYORI_PERMISSION_SETTINGS_PAGE_TITLE,
        onBack = onBack,
        modifier = modifier,
        headerActionWidth = (KiyoriTopBarGeometry.action * 2).dp,
        headerAction = {
            Row {
                KiyoriTopBarIconButton(
                    onClick = { launchKiyoriApplicationPermissionSettings(context) },
                    enabled = !operationActive,
                ) {
                    Icon(Icons.Outlined.SettingsApplications, "打开系统应用权限设置")
                }
                KiyoriTopBarIconButton(
                    onClick = ::requestRefresh,
                    enabled = !refreshing && !operationActive,
                ) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Refresh, "重新检查权限状态")
                }
            }
        },
    ) {
        item(key = "kiyori_permissions_summary") {
            KiyoriPermissionSummaryCard(snapshot, Modifier.padding(horizontal = 16.dp), refreshing) {
                Text(
                    when {
                        refreshFailed -> "更新失败，当前显示上次状态。请点击右上角重新检查。"
                        activePermission != null -> "正在处理「${kiyoriPermissionMetadata(activePermission).title(context)}」。返回后自动刷新状态。"
                        else -> "各项能力独立授权、并行生效，无需在无障碍与 Shizuku 之间切换。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (refreshFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "kiyori_active_capabilities") {
            KiyoriActiveCapabilitiesCard(
                capabilities = capabilities,
                enabled = !operationActive && !refreshing,
                activePermission = activePermission,
                onAction = { permissionId -> requestPermission(permissionId) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item(key = "kiyori_permissions_filter") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PermissionStatusFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        PermissionStatusFilter.ALL -> summary.readyCount + summary.actionRequiredCount + summary.onDemandCount
                        PermissionStatusFilter.ACTION_REQUIRED -> summary.actionRequiredCount
                        PermissionStatusFilter.GRANTED -> summary.readyCount
                    }
                    val selected = statusFilter == filter
                    FilterChip(
                        selected = selected,
                        onClick = { statusFilter = filter },
                        label = {
                            Text(
                                "${filter.label} ($count)",
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = settingsColors.accent.copy(alpha = 0.14f),
                            selectedLabelColor = settingsColors.accent,
                        ),
                    )
                }
            }
        }
        var renderedAnyGroup = false
        kiyoriPermissionGroups.forEach { group ->
            val visibleIds = group.permissionIds.filter { id ->
                val status = snapshot.status(id)
                if (status == KiyoriPermissionStatus.NOT_APPLICABLE) return@filter false
                when (statusFilter) {
                    PermissionStatusFilter.ALL -> true
                    PermissionStatusFilter.ACTION_REQUIRED -> status in setOf(
                        KiyoriPermissionStatus.NOT_GRANTED,
                        KiyoriPermissionStatus.PARTIAL,
                        KiyoriPermissionStatus.REQUIRES_SETUP,
                    )
                    PermissionStatusFilter.GRANTED -> status == KiyoriPermissionStatus.GRANTED
                }
            }
            if (visibleIds.isNotEmpty()) {
                renderedAnyGroup = true
                item(key = "kiyori_permissions_group_${group.id.name}_${statusFilter.name}") {
                    val defaultExpanded = statusFilter != PermissionStatusFilter.ALL || group.id in setOf(
                        KiyoriPermissionGroupId.ADVANCED_CAPABILITIES,
                        KiyoriPermissionGroupId.FILES_AND_BACKGROUND,
                        KiyoriPermissionGroupId.DAILY,
                    )
                    KiyoriPermissionDisclosure(
                        group = group,
                        modifier = Modifier.padding(horizontal = 16.dp),
                        snapshot = snapshot,
                        defaultExpanded = defaultExpanded,
                    ) {
                        visibleIds.forEach { permissionId ->
                            KiyoriPermissionItem(
                                permissionId = permissionId,
                                status = snapshot.status(permissionId),
                                enabled = !operationActive && !refreshing,
                                active = activePermission == permissionId,
                                onClick = { requestPermission(permissionId) },
                                onManageRuntime = { requestPermission(permissionId, manageRuntime = true) },
                            )
                        }
                    }
                }
            }
        }
        if (!renderedAnyGroup) {
            item(key = "kiyori_permissions_filter_empty") {
                KiyoriSettingsGroupCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    KiyoriStateMessage(
                        title = if (statusFilter == PermissionStatusFilter.ACTION_REQUIRED) "常用权限均已就绪" else "暂无匹配的权限项",
                        description = if (statusFilter == PermissionStatusFilter.ACTION_REQUIRED) {
                            "当前没有待开启的可选权限；如需调整，可切换到「全部」或点击右上角进入系统应用设置。"
                        } else {
                            "切换筛选条件可查看全部设备权限状态。"
                        },
                        badge = {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = KiyoriSemanticTone.GREEN.resolveColors().icon,
                                modifier = Modifier.size(28.dp),
                            )
                        },
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
        item(key = "permission_scope") { KiyoriPermissionScopeNote(Modifier.padding(horizontal = 16.dp)) }
    }
}

@Composable
private fun KiyoriActiveCapabilitiesCard(
    capabilities: ActiveCapabilitiesState,
    enabled: Boolean,
    activePermission: KiyoriPermissionId?,
    onAction: (KiyoriPermissionId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val a11yReady = capabilities.accessibilityEnabled && capabilities.accessibilityConnected &&
        !capabilities.legacyAccessibilityEnabled
    val a11yStatusText = when {
        capabilities.legacyAccessibilityEnabled -> "需先停用旧版服务"
        a11yReady -> "已连接就绪"
        capabilities.accessibilityEnabled -> "已开启 · 等待连接"
        else -> "未开启"
    }
    val a11yTone = when {
        a11yReady -> KiyoriSemanticTone.GREEN
        capabilities.legacyAccessibilityEnabled -> KiyoriSemanticTone.RED
        capabilities.accessibilityEnabled -> KiyoriSemanticTone.ORANGE
        else -> KiyoriSemanticTone.BLUE
    }
    val a11yActionLabel = when {
        capabilities.legacyAccessibilityEnabled -> "停用旧服务"
        !a11yReady -> "前往开启"
        else -> null
    }

    val shizukuSnap = capabilities.shizukuSnapshot
    val shizukuReady = shizukuSnap.serviceRunning && shizukuSnap.binderAlive && shizukuSnap.permissionGranted
    val shizukuStatusText = when {
        shizukuReady -> {
            val uidLabel = when (shizukuSnap.uid) {
                0 -> "UID 0 (Root)"
                2000 -> "UID 2000 (ADB)"
                null -> "已就绪"
                else -> "UID ${shizukuSnap.uid}"
            }
            "已授权 · $uidLabel"
        }
        shizukuSnap.serviceRunning -> "服务运行中 · 待授权"
        capabilities.shizukuInstalled -> "已安装 · 服务未启动"
        else -> "未安装"
    }
    val shizukuTone = when {
        shizukuReady -> KiyoriSemanticTone.GREEN
        shizukuSnap.serviceRunning -> KiyoriSemanticTone.ORANGE
        capabilities.shizukuInstalled -> KiyoriSemanticTone.PURPLE
        else -> KiyoriSemanticTone.BLUE
    }
    val shizukuActionLabel = when {
        shizukuReady -> null
        shizukuSnap.serviceRunning -> "请求授权"
        capabilities.shizukuInstalled -> "打开 Shizuku"
        else -> "安装 Shizuku"
    }

    val rootStatusText = when {
        capabilities.rootGranted -> "已授权"
        capabilities.deviceRooted -> "已 Root · 待授权"
        else -> "未检测到"
    }
    val rootTone = when {
        capabilities.rootGranted -> KiyoriSemanticTone.GREEN
        capabilities.deviceRooted -> KiyoriSemanticTone.ORANGE
        else -> KiyoriSemanticTone.BLUE
    }
    val rootActionLabel = if (capabilities.deviceRooted && !capabilities.rootGranted) "请求授权" else null

    val readyChannels = listOf(a11yReady, shizukuReady, capabilities.rootGranted).count { it }
    val readyBadgeColors = (if (readyChannels > 0) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE).resolveColors()

    KiyoriSettingsGroupCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "核心能力并存状态",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = LocalKiyoriSettingsColors.current.accent,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(shape = KiyoriUiShapes.small, color = readyBadgeColors.container) {
                        Text(
                            text = "$readyChannels/3 已就绪",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = readyBadgeColors.icon,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Text(
                    "无障碍负责屏幕读取与点击，Shizuku 负责系统命令、文件管理受限目录与虚拟屏，授权后各自立即生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(thickness = 0.6.dp, color = LocalKiyoriSettingsColors.current.divider)
            CapabilityChannelRow(
                icon = Icons.Default.AccessibilityNew,
                iconTone = KiyoriSemanticTone.GREEN,
                title = "内置无障碍",
                subtitle = "界面节点观察、精准点击、输入与手势",
                statusText = a11yStatusText,
                statusTone = a11yTone,
                actionLabel = a11yActionLabel,
                enabled = enabled,
                active = activePermission == KiyoriPermissionId.ACCESSIBILITY,
                onAction = { onAction(KiyoriPermissionId.ACCESSIBILITY) },
            )
            HorizontalDivider(thickness = 0.6.dp, color = LocalKiyoriSettingsColors.current.divider)
            CapabilityChannelRow(
                icon = Icons.Default.Android,
                iconTone = KiyoriSemanticTone.BLUE,
                title = "Shizuku",
                subtitle = "Shell 命令、文件管理受限目录与虚拟屏",
                statusText = shizukuStatusText,
                statusTone = shizukuTone,
                actionLabel = shizukuActionLabel,
                enabled = enabled,
                active = activePermission == KiyoriPermissionId.SHIZUKU,
                onAction = { onAction(KiyoriPermissionId.SHIZUKU) },
            )
            HorizontalDivider(thickness = 0.6.dp, color = LocalKiyoriSettingsColors.current.divider)
            CapabilityChannelRow(
                icon = Icons.Default.Shield,
                iconTone = KiyoriSemanticTone.RED,
                title = "Root",
                subtitle = "最高系统级命令与底层文件访问",
                statusText = rootStatusText,
                statusTone = rootTone,
                actionLabel = rootActionLabel,
                enabled = enabled,
                active = activePermission == KiyoriPermissionId.ROOT,
                onAction = { onAction(KiyoriPermissionId.ROOT) },
            )
        }
    }
}

@Composable
private fun CapabilityChannelRow(
    icon: ImageVector,
    iconTone: KiyoriSemanticTone,
    title: String,
    subtitle: String,
    statusText: String,
    statusTone: KiyoriSemanticTone,
    actionLabel: String?,
    enabled: Boolean,
    active: Boolean,
    onAction: () -> Unit,
) {
    val iconColors = iconTone.resolveColors()
    val statusColors = statusTone.resolveColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = KiyoriUiShapes.control,
            color = iconColors.container,
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                KiyoriFolderIcon(icon, null, Modifier.size(20.dp), tint = iconColors.icon)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Surface(shape = KiyoriUiShapes.small, color = statusColors.container) {
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = statusColors.icon,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel != null) {
            FilledTonalButton(
                onClick = onAction,
                enabled = enabled && !active,
                shape = KiyoriUiShapes.control,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 36.dp),
            ) {
                Text(if (active) "处理中…" else actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
