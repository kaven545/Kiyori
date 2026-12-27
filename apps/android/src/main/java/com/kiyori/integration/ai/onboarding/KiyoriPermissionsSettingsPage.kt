package com.kiyori.integration.ai.onboarding

import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.CheckCircle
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
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.ui.platform.LocalDensity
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
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val KIYORI_PERMISSION_SETTINGS_PAGE_TITLE = "权限"

private enum class PermissionStatusFilter(val label: String) {
    ALL("全部"),
    ACTION_REQUIRED("待开启"),
    GRANTED("已授权"),
    ON_DEMAND("使用时确认"),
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
        KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS -> "查看指引"
        KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS ->
            if (status == KiyoriPermissionStatus.GRANTED) "系统管理" else "前往开启"
        KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "停用旧服务" else "前往启用"
        KiyoriPermissionActionKind.CONFIGURE_SHIZUKU ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "配置服务" else "请求授权"
        KiyoriPermissionActionKind.REQUEST_ROOT ->
            if (status == KiyoriPermissionStatus.REQUIRES_SETUP) "尝试授权" else "请求授权"
        KiyoriPermissionActionKind.NONE -> null
    }

internal data class ActiveCapabilitiesState(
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

internal data class PermissionReading(
    val snapshot: KiyoriPermissionSnapshot,
    val capabilities: ActiveCapabilitiesState,
)

// 页面主线程持有刷新资格，授权结果另按操作代认领。返回前台只能结束跳转设置的操作。
internal class PermissionSnapshotRefresh {
    var refreshRequestId by mutableLongStateOf(0L)
        private set
    var reading by mutableStateOf<PermissionReading?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var refreshFailed by mutableStateOf(false)
        private set
    var activePermissionId by mutableStateOf<KiyoriPermissionId?>(null)
        private set
    private var ownerActive = false
    private var rootProbePending = false
    private var operationGeneration = 0L
    private var waitingForActivityReturn = false

    fun resume() {
        ownerActive = true
        if (waitingForActivityReturn) finishOperation(operationGeneration) else requestRefresh()
    }

    fun pause() {
        ownerActive = false
        refreshRequestId++
        refreshing = false
    }

    fun dispose() {
        pause()
        operationGeneration++
        activePermissionId = null
        waitingForActivityReturn = false
    }

    fun requestRefresh(probeRoot: Boolean = true) {
        if (!ownerActive) return
        rootProbePending = rootProbePending || probeRoot
        refreshing = true
        refreshRequestId++
    }

    suspend fun read(
        request: Long,
        onFailure: (Exception) -> Unit,
        load: suspend (probeRoot: Boolean) -> PermissionReading,
    ) {
        fun current() = ownerActive && request == refreshRequestId
        if (!current() || !refreshing) return
        val probeRoot = rootProbePending
        rootProbePending = false
        try {
            val next = load(probeRoot)
            currentCoroutineContext().ensureActive()
            if (current()) {
                reading = next
                refreshFailed = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (current()) {
                refreshFailed = true
                onFailure(error)
            }
        } finally {
            if (current()) refreshing = false
        }
    }

    fun beginOperation(permissionId: KiyoriPermissionId, returnsViaActivity: Boolean): Long? {
        if (!ownerActive || refreshing || reading == null || activePermissionId != null) return null
        activePermissionId = permissionId
        waitingForActivityReturn = returnsViaActivity
        return ++operationGeneration
    }

    fun ownsOperation(generation: Long) = activePermissionId != null && generation == operationGeneration

    fun setActivityReturn(generation: Long, expected: Boolean) {
        if (ownsOperation(generation)) waitingForActivityReturn = expected
    }

    fun finishOperation(generation: Long) {
        if (!ownsOperation(generation)) return
        activePermissionId = null
        waitingForActivityReturn = false
        requestRefresh()
    }
}

@Composable
internal fun KiyoriPermissionsSettingsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val accessibilityConnection by KiyoriAccessibilityService.connection.collectAsState()
    val rootGrantedState by RootAuthorizer.hasRootAccess.collectAsState()
    val deviceRootedState by RootAuthorizer.isRooted.collectAsState()
    val refresh = remember(context, lifecycleOwner) { PermissionSnapshotRefresh() }
    var runtimeGeneration by remember(refresh) { mutableStateOf<Long?>(null) }
    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        runtimeGeneration?.let(refresh::finishOperation)
        runtimeGeneration = null
    }

    LaunchedEffect(refresh, accessibilityConnection, rootGrantedState, deviceRootedState) {
        // 连接变化只请求重读，避免 Root 探测自己触发下一轮探测。
        refresh.requestRefresh(probeRoot = false)
    }
    val request = refresh.refreshRequestId
    LaunchedEffect(refresh, request) {
        refresh.read(request, onFailure = { error ->
            KiyoriLogger.e("KiyoriPermissionsSettings", "刷新设备权限状态失败", error)
        }) { probeRoot ->
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                if (probeRoot) RootAuthorizer.checkRootStatus(appContext)
                PermissionReading(readKiyoriPermissionSnapshot(appContext), readActiveCapabilitiesState(appContext))
            }
        }
    }

    DisposableEffect(lifecycleOwner, refresh) {
        val shizukuListener: () -> Unit = { refresh.requestRefresh() }
        ShizukuAuthorizer.addStateChangeListener(shizukuListener)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> refresh.resume()
                Lifecycle.Event.ON_PAUSE -> refresh.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            refresh.dispose()
            ShizukuAuthorizer.removeStateChangeListener(shizukuListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun requestPermission(permissionId: KiyoriPermissionId, manageRuntime: Boolean = false) {
        val snapshot = refresh.reading?.snapshot ?: return
        val action = if (manageRuntime) KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS
            else resolveKiyoriPermissionAction(permissionId, snapshot.status(permissionId))
        if (action == KiyoriPermissionActionKind.NONE) return
        val generation = refresh.beginOperation(
            permissionId,
            kiyoriPermissionReturnsViaActivity(action, snapshot.status(permissionId)),
        ) ?: return
        try {
            when (action) {
                KiyoriPermissionActionKind.REQUEST_RUNTIME -> {
                    runtimeGeneration = generation
                    runtimePermissionLauncher.launch(
                        kiyoriRuntimePermissionsForSdk(Build.VERSION.SDK_INT, setOf(permissionId)).toTypedArray(),
                    )
                }
                KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS,
                KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS,
                -> launchKiyoriApplicationPermissionSettings(context)
                KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS -> launchKiyoriPermissionSettings(context, permissionId)
                KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY -> performKiyoriAccessibilityAction(context)
                KiyoriPermissionActionKind.CONFIGURE_SHIZUKU -> {
                    val openedActivity = performKiyoriShizukuAction(context) { granted ->
                        scope.launch {
                            if (!refresh.ownsOperation(generation)) return@launch
                            try {
                                if (granted) {
                                    activateKiyoriShizukuExecution()
                                    feedback.show("Shizuku 权限已授予")
                                } else {
                                    feedback.show("未获得 Shizuku 授权")
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                KiyoriLogger.e("KiyoriPermissionsSettings", "Shizuku execution activation failed", error)
                                showKiyoriPermissionActionFailure(context, permissionId)
                            } finally {
                                refresh.finishOperation(generation)
                            }
                        }
                    }
                    refresh.setActivityReturn(generation, openedActivity)
                }
                KiyoriPermissionActionKind.REQUEST_ROOT -> {
                    RootAuthorizer.requestRootPermission(context.applicationContext) { granted ->
                        scope.launch {
                            if (!refresh.ownsOperation(generation)) return@launch
                            feedback.show(
                                if (granted) {
                                    "Root 超级用户权限已授予并生效"
                                } else {
                                    "未获得 Root 授权，请在 Magisk / KernelSU / APatch 中检查授权规则"
                                },
                            )
                            refresh.finishOperation(generation)
                        }
                    }
                }
                KiyoriPermissionActionKind.NONE -> Unit
            }
        } catch (cancelled: CancellationException) {
            if (runtimeGeneration == generation) runtimeGeneration = null
            refresh.finishOperation(generation)
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.e("KiyoriPermissionsSettings", "无法请求权限: $permissionId", error)
            if (runtimeGeneration == generation) runtimeGeneration = null
            refresh.finishOperation(generation)
            showKiyoriPermissionActionFailure(context, permissionId)
        }
    }

    // Lazy 子组合使用同一帧的活动项，避免旧 operationActive 与新 null 状态混用。
    val reading = refresh.reading
    val refreshing = refresh.refreshing
    val refreshFailed = refresh.refreshFailed
    val activePermission = refresh.activePermissionId
    val operationActive = activePermission != null
    var statusFilter by rememberSaveable { mutableStateOf(PermissionStatusFilter.ALL) }
    val settingsColors = LocalKiyoriSettingsColors.current

    Box(modifier = modifier.fillMaxSize()) {
        KiyoriCollapsingSettingsPage(
            title = KIYORI_PERMISSION_SETTINGS_PAGE_TITLE,
            onBack = onBack,
            modifier = Modifier.fillMaxSize(),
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
                        onClick = { refresh.requestRefresh() },
                        enabled = !refreshing && !operationActive,
                    ) {
                        if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Refresh, "重新检查权限状态")
                    }
                }
            },
        ) {
            if (reading == null) {
                item(key = "kiyori_permissions_unconfirmed") {
                    KiyoriStateMessage(
                        title = if (refreshing) "正在检查权限状态" else "权限状态尚未确认",
                        description = if (refreshFailed) "读取失败，请点击右上角重新检查。" else "",
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                item(key = "permission_scope") { KiyoriPermissionScopeNote(Modifier.padding(horizontal = 16.dp)) }
                return@KiyoriCollapsingSettingsPage
            }
            val snapshot = reading.snapshot
            val summary = summarizeKiyoriPermissions(snapshot)
            item(key = "kiyori_permissions_summary") {
                KiyoriPermissionSummaryCard(
                    snapshot = snapshot,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    refreshing = refreshing,
                    onMetricClick = { metricIndex ->
                        statusFilter = when (metricIndex) {
                            0 -> PermissionStatusFilter.GRANTED
                            1 -> PermissionStatusFilter.ACTION_REQUIRED
                            else -> PermissionStatusFilter.ON_DEMAND
                        }
                    },
                ) {
                    Text(
                        when {
                            refreshFailed -> "状态更新失败，当前显示上次结果。请点击右上角重新检查。"
                            activePermission != null -> "正在处理「${kiyoriPermissionMetadata(activePermission).title(context)}」，完成后将自动刷新状态。"
                            else -> "点击上方统计数字可快速筛选对应项；各项高级能力相互独立、可同时生效。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (refreshFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "kiyori_active_capabilities") {
                KiyoriActiveCapabilitiesCard(
                    capabilities = reading.capabilities,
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
                            PermissionStatusFilter.ON_DEMAND -> summary.onDemandCount
                        }
                        val selected = statusFilter == filter
                        FilterChip(
                            selected = selected,
                            onClick = { statusFilter = filter },
                            label = {
                                Text(
                                    "${filter.label} $count",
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
                        PermissionStatusFilter.ON_DEMAND -> status == KiyoriPermissionStatus.ON_DEMAND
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
                            visibleIds.forEachIndexed { idx, permissionId ->
                                KiyoriPermissionItem(
                                    permissionId = permissionId,
                                    status = snapshot.status(permissionId),
                                    enabled = !operationActive && !refreshing,
                                    active = activePermission == permissionId,
                                    onClick = { requestPermission(permissionId) },
                                    onManageRuntime = { requestPermission(permissionId, manageRuntime = true) },
                                    showDivider = idx != visibleIds.lastIndex,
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
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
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
        capabilities.legacyAccessibilityEnabled -> "需停用旧版服务"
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
                0 -> "UID 0 · Root"
                2000 -> "UID 2000 · ADB"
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
        capabilities.deviceRooted -> "已检测到 · 待授权"
        else -> "未检测到"
    }
    val rootTone = when {
        capabilities.rootGranted -> KiyoriSemanticTone.GREEN
        capabilities.deviceRooted -> KiyoriSemanticTone.ORANGE
        else -> KiyoriSemanticTone.BLUE
    }
    // 即使在 KernelSU / APatch / Magisk 隐藏 su 场景下未探测到二进制路径，仍允许用户主动尝试拉起 Root 授权。
    val rootActionLabel = when {
        capabilities.rootGranted -> null
        capabilities.deviceRooted -> "请求授权"
        else -> "尝试授权"
    }
    val rootSubtitle = when {
        capabilities.rootGranted -> "已获得超级用户权限，可用于底层命令与受保护目录访问"
        capabilities.deviceRooted -> "已检测到 Root 环境，点击请求授权将拉起管理器确认"
        else -> "支持 Magisk、KernelSU、APatch；若已隐藏 su 仍可直接尝试授权"
    }

    val readyChannels = listOf(a11yReady, shizukuReady, capabilities.rootGranted).count { it }
    val readyBadgeColors = (if (readyChannels > 0) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE).resolveColors()
    val settingsColors = LocalKiyoriSettingsColors.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, settingsColors.divider.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "核心执行能力",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = settingsColors.accent,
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
                    "内置无障碍、Shizuku 与 Root 各自独立并行生效，无需互斥切换；授权后对应通道立即可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(thickness = 0.6.dp, color = settingsColors.divider.copy(alpha = 0.7f))
            val a11ySubtitle = when {
                capabilities.legacyAccessibilityEnabled -> "检测到旧版无障碍服务冲突，请先在系统设置中停用旧服务"
                a11yReady && Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> "节点读取与点击已就绪；当前系统低于 Android 11，截屏需配合屏幕录制或 Shizuku"
                a11yReady -> "主屏节点读取、精准点击、无剪贴板文本输入与手势操作已就绪"
                capabilities.accessibilityEnabled -> "系统开关已开启但服务尚未绑定，请在系统无障碍页面关闭后重新开启"
                else -> "开启后可在主屏执行精准节点读取、点击、文本输入与手势操作"
            }
            CapabilityChannelRow(
                icon = Icons.Default.AccessibilityNew,
                iconTone = KiyoriSemanticTone.GREEN,
                title = "内置无障碍",
                subtitle = a11ySubtitle,
                statusText = a11yStatusText,
                statusTone = a11yTone,
                ready = a11yReady,
                actionLabel = a11yActionLabel,
                enabled = enabled,
                active = activePermission == KiyoriPermissionId.ACCESSIBILITY,
                onAction = { onAction(KiyoriPermissionId.ACCESSIBILITY) },
            )
            HorizontalDivider(thickness = 0.6.dp, color = settingsColors.divider.copy(alpha = 0.7f))
            CapabilityChannelRow(
                icon = Icons.Default.Android,
                iconTone = KiyoriSemanticTone.BLUE,
                title = "Shizuku / ADB",
                subtitle = "ADB 级 Shell 命令、独立虚拟屏（支持后台语义定位）与受限目录访问",
                statusText = shizukuStatusText,
                statusTone = shizukuTone,
                ready = shizukuReady,
                actionLabel = shizukuActionLabel,
                enabled = enabled,
                active = activePermission == KiyoriPermissionId.SHIZUKU,
                onAction = { onAction(KiyoriPermissionId.SHIZUKU) },
            )
            HorizontalDivider(thickness = 0.6.dp, color = settingsColors.divider.copy(alpha = 0.7f))
            CapabilityChannelRow(
                icon = Icons.Default.Shield,
                iconTone = KiyoriSemanticTone.RED,
                title = "Root 超级用户",
                subtitle = rootSubtitle,
                statusText = rootStatusText,
                statusTone = rootTone,
                ready = capabilities.rootGranted,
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
    ready: Boolean,
    actionLabel: String?,
    enabled: Boolean,
    active: Boolean,
    onAction: () -> Unit,
) {
    val iconColors = iconTone.resolveColors()
    val statusColors = statusTone.resolveColors()
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val fontScale = LocalDensity.current.fontScale

    val actionControl: @Composable () -> Unit = {
        when {
            actionLabel != null -> {
                FilledTonalButton(
                    onClick = onAction,
                    enabled = enabled && !active,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    if (active) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp).padding(end = 4.dp),
                            strokeWidth = 2.dp,
                        )
                        Text("处理中…", style = MaterialTheme.typography.labelMedium)
                    } else {
                        Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            ready -> {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "已就绪",
                    tint = greenColors.icon,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }

    val infoBlock: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = iconColors.container,
                modifier = Modifier.padding(top = 2.dp).size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    KiyoriFolderIcon(icon, null, Modifier.size(20.dp), tint = iconColors.icon)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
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
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        if (actionLabel != null && (maxWidth < 300.dp || fontScale > 1.3f)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                infoBlock()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    actionControl()
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.weight(1f)) { infoBlock() }
                actionControl()
            }
        }
    }
}
