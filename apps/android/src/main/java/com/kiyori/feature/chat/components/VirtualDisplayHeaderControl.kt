package com.kiyori.feature.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ScreenControlFinishBehavior
import com.kiyori.data.preferences.SmallWindowSizePreset
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskRecord
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStatus
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.LaunchableAppEntry
import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.VirtualDisplayAppCatalog
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * AI 对话顶栏第二行「子智能体」图标左侧的「AI 控屏」总控入口：
 * - 空闲态：32dp 轻盈圆钮，随时点开进入分段式控屏控制中心；
 * - 存在存活小窗：亮起清透蓝色胶囊并展示实时数量与运行指示点；
 * - 主屏接管运行中（无小窗）：亮起暖琥珀状态胶囊，方便随时点开急停或管理。
 */
@Composable
fun VirtualDisplayHeaderCapsule(
    modifier: Modifier = Modifier,
) {
    val displays by VirtualDisplayRegistry.displays.collectAsState()
    val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
    var drawerOpen by rememberSaveable { mutableStateOf(false) }

    val count = displays.size
    val hasRunningDisplay = remember(displays, sessions) {
        displays.any { d -> d.isBusy || (d.activeRunId != null && sessions[d.activeRunId]?.isActive == true) }
    }
    val activePrimaryRun = remember(sessions) {
        sessions.values.firstOrNull { it.isActive && !it.isHostedDisplay }
    }
    val colors = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    val desc = when {
        count > 0 -> "AI 控屏管理，当前 $count 个活跃小窗"
        activePrimaryRun != null -> "AI 控屏管理，主屏接管运行中"
        else -> "AI 控屏控制中心"
    }

    when {
        count > 0 -> {
            Surface(
                onClick = { drawerOpen = true },
                modifier = modifier
                    .height(32.dp)
                    .semantics {
                        contentDescription = desc
                        role = Role.Button
                    },
                shape = KiyoriUiShapes.pill,
                color = colors.primaryContainer,
                border = BorderStroke(0.9.dp, colors.primary.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (hasRunningDisplay) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.primary),
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                    )
                }
            }
        }
        activePrimaryRun != null -> {
            val amberBg = if (isDark) Color(0xFF422A0D) else Color(0xFFFFF3E0)
            val amberFg = if (isDark) Color(0xFFFFCA7A) else Color(0xFFB45309)
            val amberAccent = if (isDark) Color(0xFFFFB74D) else Color(0xFFD97706)
            Surface(
                onClick = { drawerOpen = true },
                modifier = modifier
                    .height(32.dp)
                    .semantics {
                        contentDescription = desc
                        role = Role.Button
                    },
                shape = KiyoriUiShapes.pill,
                color = amberBg,
                border = BorderStroke(0.9.dp, amberAccent.copy(alpha = 0.45f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(amberAccent),
                    )
                    Text(
                        text = "主屏",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = amberFg,
                    )
                }
            }
        }
        else -> {
            Surface(
                onClick = { drawerOpen = true },
                modifier = modifier
                    .requiredSize(32.dp)
                    .semantics {
                        contentDescription = desc
                        role = Role.Button
                    },
                shape = CircleShape,
                color = colors.surfaceContainerHighest.copy(alpha = 0.55f),
                border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.7f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }

    if (drawerOpen) {
        VirtualDisplayManagerDrawer(
            onDismiss = { drawerOpen = false },
        )
    }
}

private enum class ScreenControlDrawerTab(val title: String) {
    WINDOWS_AND_LAUNCHER("小窗与启动"),
    SETTINGS_AND_HISTORY("设置与记录"),
}

private data class ChannelHealthSnapshot(
    val shizukuRunning: Boolean,
    val shizukuGranted: Boolean,
    val rootGranted: Boolean,
    val accessibilityConnected: Boolean,
    val overlayGranted: Boolean,
) {
    val smallWindowReady: Boolean get() = (shizukuRunning && shizukuGranted) || rootGranted
    val hasAttentionItem: Boolean get() = (!smallWindowReady && !accessibilityConnected) || !overlayGranted
}

private fun inspectChannelHealth(context: Context): ChannelHealthSnapshot {
    val shizuku = runCatching { ShizukuAuthorizer.getStatusSnapshot() }.getOrNull()
    val shizukuRunning = shizuku != null && shizuku.serviceRunning && shizuku.binderAlive
    val shizukuGranted = shizukuRunning && shizuku!!.permissionGranted
    val rootGranted = runCatching { RootAuthorizer.hasRootAccess.value }.getOrDefault(false)
    val a11yConnected = runCatching { UIHierarchyManager.isServiceConnected() }.getOrDefault(false)
    val overlayGranted = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(true)
    return ChannelHealthSnapshot(
        shizukuRunning = shizukuRunning,
        shizukuGranted = shizukuGranted,
        rootGranted = rootGranted,
        accessibilityConnected = a11yConnected,
        overlayGranted = overlayGranted,
    )
}

@Composable
private fun VirtualDisplayManagerDrawer(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()

    val prefs = remember(context) { DisplayPreferencesManager.getInstance(context) }
    val finishBehavior by prefs.screenControlFinishBehavior.collectAsState(initial = ScreenControlFinishBehavior.AUTO_DOCK)
    val sizePreset by prefs.smallWindowSizePreset.collectAsState(initial = SmallWindowSizePreset.STANDARD)
    val auraGlowEnabled by prefs.enableSmallWindowAuraGlow.collectAsState(initial = true)
    val virtualDisplayEnabled by prefs.enableExperimentalVirtualDisplay.collectAsState(initial = true)

    val displays by VirtualDisplayRegistry.displays.collectAsState()
    val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
    val activePrimaryRun = remember(sessions) {
        sessions.values.firstOrNull { it.isActive && !it.isHostedDisplay }
    }
    val historyStore = remember(context) { PhoneAutomationTaskLogStore.getInstance(context) }
    val recentRecords by historyStore.records.collectAsState()

    var selectedTab by rememberSaveable { mutableStateOf(ScreenControlDrawerTab.WINDOWS_AND_LAUNCHER) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var healthRefreshTick by remember { mutableIntStateOf(0) }
    val health = remember(healthRefreshTick) { inspectChannelHealth(context) }

    // 应用启动器状态
    var installedApps by remember { mutableStateOf<List<LaunchableAppEntry>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var appQuery by rememberSaveable { mutableStateOf("") }
    var switchingTargetAgentId by remember { mutableStateOf<String?>(null) }
    var launchingPackage by remember { mutableStateOf<String?>(null) }
    var restartingService by remember { mutableStateOf(false) }

    // 如果切换目标小窗已被销毁，自动清除切换状态
    LaunchedEffect(displays, switchingTargetAgentId) {
        if (switchingTargetAgentId != null && displays.none { it.agentId == switchingTargetAgentId }) {
            switchingTargetAgentId = null
        }
    }

    LaunchedEffect(Unit) {
        loadingApps = true
        installedApps = VirtualDisplayAppCatalog.loadLaunchableApps(context)
        loadingApps = false
    }

    val filteredApps = remember(installedApps, appQuery) {
        VirtualDisplayAppCatalog.filterApps(installedApps, appQuery)
    }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.78f,
    ) { dismissDrawer ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 顶部标题与全局收口栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI 控屏",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = when {
                            activePrimaryRun != null -> "主屏接管运行中 · 第 ${activePrimaryRun.executedSteps}/${activePrimaryRun.maxSteps} 步"
                            displays.isNotEmpty() -> "已开启 ${displays.size}/${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS} 个独立小窗 · 收起闲置 5 分钟自动回收"
                            else -> "独立小窗与主屏接管总控中心"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (displays.isNotEmpty()) {
                    Surface(
                        onClick = {
                            VirtualDisplayRegistry.destroyAllDisplays(context)
                            statusNotice = "已关闭并销毁全部小窗"
                        },
                        shape = KiyoriUiShapes.pill,
                        color = colors.errorContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                tint = colors.onErrorContainer,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "全部销毁",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.onErrorContainer,
                            )
                        }
                    }
                }
                Surface(
                    onClick = dismissDrawer,
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭抽屉",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // 2. 分段切换控制栏（小窗与启动 / 设置与记录）
            SegmentedDrawerTabBar(
                selected = selectedTab,
                activeWindowCount = displays.size,
                showSettingsAttentionDot = health.hasAttentionItem,
                onSelect = { selectedTab = it },
            )

            // 3. 轻量操作回执条
            AnimatedVisibility(
                visible = statusNotice != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                statusNotice?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭提示",
                                tint = colors.onPrimaryContainer.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { statusNotice = null },
                            )
                        }
                    }
                }
            }

            // 4. 分段主体内容区
            when (selectedTab) {
                ScreenControlDrawerTab.WINDOWS_AND_LAUNCHER -> {
                    WindowsAndLauncherTabContent(
                        displays = displays,
                        sessions = sessions,
                        activePrimaryRun = activePrimaryRun,
                        health = health,
                        installedApps = filteredApps,
                        loadingApps = loadingApps,
                        appQuery = appQuery,
                        switchingTargetAgentId = switchingTargetAgentId,
                        launchingPackage = launchingPackage,
                        isDark = isDark,
                        onAppQueryChange = { appQuery = it },
                        onRefreshApps = {
                            scope.launch {
                                loadingApps = true
                                installedApps = VirtualDisplayAppCatalog.loadLaunchableApps(context, forceRefresh = true)
                                loadingApps = false
                            }
                        },
                        onGoToPermissions = {
                            selectedTab = ScreenControlDrawerTab.SETTINGS_AND_HISTORY
                        },
                        onToggleShowDisplay = { display ->
                            if (display.isFocusedFloating && !display.isDocked) {
                                VirtualDisplayRegistry.dockDisplay(context, display.agentId)
                                statusNotice = "已收起「${display.displayTitle}」，编码器已暂停省电"
                            } else {
                                VirtualDisplayRegistry.focusFloatingDisplay(context, display.agentId)
                                dismissDrawer()
                            }
                        },
                        onRequestSwitchApp = { display ->
                            switchingTargetAgentId = if (switchingTargetAgentId == display.agentId) null else display.agentId
                        },
                        onClearSwitchTarget = { switchingTargetAgentId = null },
                        onMoveToMain = { display ->
                            VirtualDisplayRegistry.moveDisplayToMainAndDestroy(context, display.agentId) { _, msg ->
                                scope.launch { statusNotice = msg }
                            }
                        },
                        onStopDisplayTask = { display ->
                            display.activeRunId?.let { rid ->
                                PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
                                statusNotice = "已停止「${display.displayTitle}」的 AI 任务"
                            }
                        },
                        onDestroyDisplay = { display ->
                            VirtualDisplayRegistry.destroyDisplay(context, display.agentId)
                            statusNotice = "已销毁小窗 #${display.displayId}"
                        },
                        onLaunchApp = { app ->
                            if (launchingPackage == null) {
                                launchingPackage = app.packageName
                                val targetId = switchingTargetAgentId
                                VirtualDisplayRegistry.launchAppInVirtualDisplay(
                                    context = context,
                                    packageName = app.packageName,
                                    appLabel = app.label,
                                    targetAgentId = targetId,
                                ) { ok, msg ->
                                    scope.launch {
                                        launchingPackage = null
                                        switchingTargetAgentId = null
                                        statusNotice = msg
                                        if (ok) {
                                            installedApps = VirtualDisplayAppCatalog.loadLaunchableApps(context)
                                            dismissDrawer()
                                        }
                                    }
                                }
                            }
                        },
                    )
                }

                ScreenControlDrawerTab.SETTINGS_AND_HISTORY -> {
                    SettingsAndHistoryTabContent(
                        health = health,
                        finishBehavior = finishBehavior,
                        sizePreset = sizePreset,
                        auraGlowEnabled = auraGlowEnabled,
                        virtualDisplayEnabled = virtualDisplayEnabled,
                        restartingService = restartingService,
                        recentRecords = recentRecords,
                        isDark = isDark,
                        onRefreshHealth = {
                            healthRefreshTick++
                            statusNotice = "已刷新环境通道状态"
                        },
                        onRestartService = {
                            if (!restartingService) {
                                restartingService = true
                                statusNotice = "正在重启小窗后台服务…"
                                VirtualDisplayRegistry.restartShowerService(context) { _, msg ->
                                    scope.launch {
                                        restartingService = false
                                        healthRefreshTick++
                                        statusNotice = msg
                                    }
                                }
                            }
                        },
                        onActionShizuku = {
                            if (health.shizukuRunning) {
                                ShizukuAuthorizer.requestShizukuPermission { granted ->
                                    scope.launch {
                                        healthRefreshTick++
                                        statusNotice = if (granted) "Shizuku 已授权就绪" else "Shizuku 授权未通过"
                                    }
                                }
                            } else {
                                val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                                if (launch != null) {
                                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(launch) }
                                    statusNotice = "已打开 Shizuku，启动服务后返回点击刷新即可"
                                } else {
                                    statusNotice = "未检测到 Shizuku 应用，请先安装并启动 Shizuku 或使用 Root 授权"
                                }
                            }
                        },
                        onActionRoot = {
                            RootAuthorizer.requestRootPermission(context) { granted ->
                                scope.launch {
                                    healthRefreshTick++
                                    statusNotice = if (granted) "Root 权限已就绪" else "未获得 Root 授权"
                                }
                            }
                        },
                        onActionAccessibility = {
                            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }
                            statusNotice = "请在系统无障碍列表中开启 Kiyori 辅助服务"
                        },
                        onActionOverlay = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }
                            statusNotice = "请允许 Kiyori 显示在其他应用上层"
                        },
                        onSelectFinishBehavior = { selected ->
                            scope.launch { prefs.saveDisplaySettings(screenControlFinishBehavior = selected) }
                        },
                        onSelectSizePreset = { selected ->
                            scope.launch { prefs.saveDisplaySettings(smallWindowSizePreset = selected) }
                        },
                        onToggleAuraGlow = { enabled ->
                            scope.launch { prefs.saveDisplaySettings(enableSmallWindowAuraGlow = enabled) }
                        },
                        onToggleVirtualDisplay = { enabled ->
                            scope.launch { prefs.saveDisplaySettings(enableExperimentalVirtualDisplay = enabled) }
                        },
                        onClearCompletedHistory = {
                            historyStore.clearCompleted()
                            statusNotice = "已清空历史控屏记录"
                        },
                        onCopyRecord = { rec ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("AI 控屏记录", historyStore.formatRecordForCopy(rec)))
                            statusNotice = "已复制执行记录到剪贴板"
                        },
                        onDeleteRecord = { rec ->
                            historyStore.deleteTask(rec.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedDrawerTabBar(
    selected: ScreenControlDrawerTab,
    activeWindowCount: Int,
    showSettingsAttentionDot: Boolean,
    onSelect: (ScreenControlDrawerTab) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ScreenControlDrawerTab.entries.forEach { tab ->
                val isSelected = tab == selected
                Surface(
                    onClick = { onSelect(tab) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) colors.surfaceContainerLowest else Color.Transparent,
                    shadowElevation = if (isSelected) 1.5.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        )
                        if (tab == ScreenControlDrawerTab.WINDOWS_AND_LAUNCHER && activeWindowCount > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = CircleShape,
                                color = colors.primaryContainer,
                            ) {
                                Text(
                                    text = activeWindowCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                        if (tab == ScreenControlDrawerTab.SETTINGS_AND_HISTORY && showSettingsAttentionDot) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFF59E0B)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowsAndLauncherTabContent(
    displays: List<ManagedVirtualDisplay>,
    sessions: Map<String, AutomationSessionSnapshot>,
    activePrimaryRun: AutomationSessionSnapshot?,
    health: ChannelHealthSnapshot,
    installedApps: List<LaunchableAppEntry>,
    loadingApps: Boolean,
    appQuery: String,
    switchingTargetAgentId: String?,
    launchingPackage: String?,
    isDark: Boolean,
    onAppQueryChange: (String) -> Unit,
    onRefreshApps: () -> Unit,
    onGoToPermissions: () -> Unit,
    onToggleShowDisplay: (ManagedVirtualDisplay) -> Unit,
    onRequestSwitchApp: (ManagedVirtualDisplay) -> Unit,
    onClearSwitchTarget: () -> Unit,
    onMoveToMain: (ManagedVirtualDisplay) -> Unit,
    onStopDisplayTask: (ManagedVirtualDisplay) -> Unit,
    onDestroyDisplay: (ManagedVirtualDisplay) -> Unit,
    onLaunchApp: (LaunchableAppEntry) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val appRows = remember(installedApps) { installedApps.chunked(4) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        // A. 主屏接管运行态置顶控制卡
        if (activePrimaryRun != null) {
            item(key = "active_primary_card") {
                ActivePrimaryTakeoverBannerCard(
                    snapshot = activePrimaryRun,
                    isDark = isDark,
                )
            }
        }

        // B. 活跃小窗列表
        if (displays.isNotEmpty()) {
            item(key = "active_displays_header") {
                Text(
                    text = "活跃小窗 (${displays.size}/${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                )
            }
            items(displays, key = { "${it.agentId}_${it.displayId}" }) { display ->
                val activeSnap = display.activeRunId?.let { sessions[it] }
                ManagedVirtualDisplayCard(
                    display = display,
                    activeSnapshot = activeSnap,
                    isSwitchTarget = switchingTargetAgentId == display.agentId,
                    onToggleShow = { onToggleShowDisplay(display) },
                    onSwitchApp = { onRequestSwitchApp(display) },
                    onMoveToMain = { onMoveToMain(display) },
                    onStopTask = { onStopDisplayTask(display) },
                    onDestroy = { onDestroyDisplay(display) },
                )
            }
        } else {
            item(key = "empty_displays_hint") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.primaryContainer.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Devices,
                                contentDescription = null,
                                tint = colors.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "当前没有运行中的独立小窗",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "直接点击下方应用即可在小窗打开，或让 AI 在对话中自动接管",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // C. 内置「小窗应用启动器」
        item(key = "launcher_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val targetDisplay = displays.firstOrNull { it.agentId == switchingTargetAgentId }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (targetDisplay != null) {
                            "为「${targetDisplay.displayTitle}」切换应用"
                        } else {
                            "小窗应用启动器"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (targetDisplay != null) colors.primary else colors.onSurface,
                    )
                    Text(
                        text = if (targetDisplay != null) {
                            "点击下方应用将直接在该小窗内打开"
                        } else {
                            "点选任意应用即可新建独立小窗并立即启动"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (targetDisplay != null) {
                    Surface(
                        onClick = onClearSwitchTarget,
                        shape = KiyoriUiShapes.pill,
                        color = colors.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "取消切换",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                Surface(
                    onClick = onRefreshApps,
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "刷新应用列表",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (!health.smallWindowReady) {
            item(key = "permission_warning") {
                val warnBg = if (isDark) Color(0xFF3E290F) else Color(0xFFFFF7ED)
                val warnFg = if (isDark) Color(0xFFFFCA7A) else Color(0xFFB45309)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = warnBg,
                    border = BorderStroke(0.8.dp, warnFg.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = warnFg,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "小窗模式需要 Shizuku 或 Root 授权",
                            style = MaterialTheme.typography.bodySmall,
                            color = warnFg,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onGoToPermissions,
                            shape = KiyoriUiShapes.pill,
                            color = warnFg.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = "去配置",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = warnFg,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }

        // 搜索栏
        item(key = "launcher_search") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (appQuery.isEmpty()) {
                            Text(
                                text = "搜索已安装应用（计算器、笔记、微信…）",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = appQuery,
                            onValueChange = onAppQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(color = colors.onSurface, fontSize = 13.sp),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (appQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "清除搜索",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onAppQueryChange("") },
                        )
                    }
                }
            }
        }

        if (loadingApps) {
            item(key = "launcher_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.2.dp)
                }
            }
        } else if (appRows.isEmpty()) {
            item(key = "launcher_empty") {
                Text(
                    text = "没有匹配「$appQuery」的可启动应用",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                )
            }
        } else {
            items(
                items = appRows,
                key = { row -> row.joinToString("|") { it.packageName } },
            ) { rowApps ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowApps.forEach { app ->
                        AppLauncherGridItem(
                            app = app,
                            isLaunching = launchingPackage == app.packageName,
                            enabled = health.smallWindowReady && launchingPackage == null,
                            onClick = { onLaunchApp(app) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat((4 - rowApps.size).coerceAtLeast(0)) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivePrimaryTakeoverBannerCard(
    snapshot: AutomationSessionSnapshot,
    isDark: Boolean,
) {
    val amberBg = if (isDark) Color(0xFF32210D) else Color(0xFFFFF8ED)
    val amberAccent = if (isDark) Color(0xFFFFB74D) else Color(0xFFD97706)
    val amberText = if (isDark) Color(0xFFFFE0B2) else Color(0xFF7C2D12)
    val isPaused = snapshot.controlState == ControlState.PAUSED
    val isHuman = snapshot.controlState == ControlState.HUMAN

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = amberBg,
        border = BorderStroke(1.dp, amberAccent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(amberAccent),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "主屏接管 · ${snapshot.targetAppLabel?.takeIf { it.isNotBlank() } ?: "当前屏幕"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = amberText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${snapshot.currentStatusText} · ${snapshot.executedSteps}/${snapshot.maxSteps} 步",
                        style = MaterialTheme.typography.labelSmall,
                        color = amberText.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CompactCardActionButton(
                    icon = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    label = if (isPaused) "继续" else "暂停",
                    onClick = {
                        if (isPaused) PhoneAutomationCoordinator.resumeOrHandBack(snapshot.runId)
                        else PhoneAutomationCoordinator.pause(snapshot.runId)
                    },
                    modifier = Modifier.weight(1f),
                )
                CompactCardActionButton(
                    icon = if (isHuman) Icons.Filled.SmartToy else Icons.Filled.PanTool,
                    label = if (isHuman) "交还AI" else "接管",
                    onClick = {
                        if (isHuman) PhoneAutomationCoordinator.resumeOrHandBack(snapshot.runId)
                        else PhoneAutomationCoordinator.takeOver(snapshot.runId)
                    },
                    modifier = Modifier.weight(1f),
                )
                CompactCardActionButton(
                    icon = Icons.Filled.Stop,
                    label = "急停",
                    destructive = true,
                    onClick = { PhoneAutomationCoordinator.stop(snapshot.runId, StopReason.USER_STOPPED) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ManagedVirtualDisplayCard(
    display: ManagedVirtualDisplay,
    activeSnapshot: AutomationSessionSnapshot?,
    isSwitchTarget: Boolean,
    onToggleShow: () -> Unit,
    onSwitchApp: () -> Unit,
    onMoveToMain: () -> Unit,
    onStopTask: () -> Unit,
    onDestroy: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val appIcon = remember(display.packageName) {
        VirtualDisplayAppCatalog.loadAppIconBitmap(context, display.packageName, 96)
    }

    val isRunningAi = activeSnapshot?.isActive == true && activeSnapshot.controlState == ControlState.AI
    val isHumanTakeOver = activeSnapshot?.isActive == true && activeSnapshot.controlState == ControlState.HUMAN
    val isVisibleNow = display.isFocusedFloating && !display.isDocked

    val statusText = when {
        isRunningAi -> "AI 执行中"
        isHumanTakeOver -> "由你接管"
        display.autoDockRemainingSec != null -> "${display.autoDockRemainingSec}s 后收起"
        display.isDocked -> "已收起 · 省电"
        display.lastOutcomeSuccess == true -> "已完成"
        else -> "显示中"
    }
    val statusBg = when {
        isRunningAi -> colors.primaryContainer
        isHumanTakeOver -> Color(0xFF10B981).copy(alpha = 0.16f)
        else -> colors.surfaceContainerHigh
    }
    val statusFg = when {
        isRunningAi -> colors.onPrimaryContainer
        isHumanTakeOver -> Color(0xFF059669)
        else -> colors.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(
            width = if (isSwitchTarget || isVisibleNow) 1.2.dp else 0.8.dp,
            color = when {
                isSwitchTarget -> colors.primary
                isVisibleNow -> colors.primary.copy(alpha = 0.45f)
                else -> colors.outlineVariant.copy(alpha = 0.8f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (appIcon != null) {
                        Image(
                            bitmap = appIcon,
                            contentDescription = display.displayTitle,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = display.displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append("#${display.displayId}")
                            append(if (display.supportsSemanticTree) " · 语义定位" else " · 视觉定位")
                            if (activeSnapshot != null && activeSnapshot.isActive) {
                                append(" · ${activeSnapshot.executedSteps}/${activeSnapshot.maxSteps}步")
                            } else if (!display.lastOutcomeSummary.isNullOrBlank()) {
                                append(" · ${display.lastOutcomeSummary}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(shape = KiyoriUiShapes.pill, color = statusBg) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            // 单行等宽精准操作栏（永不折行拥挤）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactCardActionButton(
                    icon = if (isVisibleNow) Icons.Filled.VisibilityOff else Icons.Filled.PictureInPictureAlt,
                    label = if (isVisibleNow) "收起" else "显示",
                    highlighted = !isVisibleNow,
                    onClick = onToggleShow,
                    modifier = Modifier.weight(1f),
                )
                CompactCardActionButton(
                    icon = Icons.Filled.Apps,
                    label = if (isSwitchTarget) "选择中" else "换应用",
                    highlighted = isSwitchTarget,
                    onClick = onSwitchApp,
                    modifier = Modifier.weight(1f),
                )
                CompactCardActionButton(
                    icon = Icons.Filled.OpenInNew,
                    label = "移主屏",
                    onClick = onMoveToMain,
                    modifier = Modifier.weight(1f),
                )
                if (display.isBusy) {
                    Surface(
                        onClick = onStopTask,
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceContainerHigh,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Stop,
                                contentDescription = "停止任务",
                                tint = colors.error,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                Surface(
                    onClick = onDestroy,
                    shape = RoundedCornerShape(10.dp),
                    color = colors.errorContainer,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "销毁小窗",
                            tint = colors.onErrorContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactCardActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    destructive: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val bg = when {
        destructive -> colors.errorContainer
        highlighted -> colors.primaryContainer
        else -> colors.surfaceContainerHigh
    }
    val fg = when {
        destructive -> colors.onErrorContainer
        highlighted -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        modifier = modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AppLauncherGridItem(
    app: LaunchableAppEntry,
    isLaunching: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val iconBmp = remember(app.packageName) {
        VirtualDisplayAppCatalog.loadAppIconBitmap(context, app.packageName, 96)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier.size(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (isLaunching) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else if (iconBmp != null) {
                    Image(
                        bitmap = iconBmp,
                        contentDescription = app.label,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Apps,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (app.isRecent && !isLaunching) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
        }
        Text(
            text = app.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.55f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SettingsAndHistoryTabContent(
    health: ChannelHealthSnapshot,
    finishBehavior: ScreenControlFinishBehavior,
    sizePreset: SmallWindowSizePreset,
    auraGlowEnabled: Boolean,
    virtualDisplayEnabled: Boolean,
    restartingService: Boolean,
    recentRecords: List<PhoneAutomationTaskRecord>,
    isDark: Boolean,
    onRefreshHealth: () -> Unit,
    onRestartService: () -> Unit,
    onActionShizuku: () -> Unit,
    onActionRoot: () -> Unit,
    onActionAccessibility: () -> Unit,
    onActionOverlay: () -> Unit,
    onSelectFinishBehavior: (ScreenControlFinishBehavior) -> Unit,
    onSelectSizePreset: (SmallWindowSizePreset) -> Unit,
    onToggleAuraGlow: (Boolean) -> Unit,
    onToggleVirtualDisplay: (Boolean) -> Unit,
    onClearCompletedHistory: () -> Unit,
    onCopyRecord: (PhoneAutomationTaskRecord) -> Unit,
    onDeleteRecord: (PhoneAutomationTaskRecord) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expandedRecordId by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 14.dp),
    ) {
        // 1. 环境与通道诊断（每项均可点击授权或操作）
        item(key = "env_diagnostics") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerLow,
                border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.8f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "运行环境与授权",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onRefreshHealth,
                            shape = KiyoriUiShapes.pill,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
                                Text("刷新", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Surface(
                            onClick = onRestartService,
                            enabled = !restartingService,
                            shape = KiyoriUiShapes.pill,
                            color = colors.primaryContainer.copy(alpha = 0.8f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                if (restartingService) {
                                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp)
                                } else {
                                    Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(13.dp))
                                }
                                Text("重启服务", style = MaterialTheme.typography.labelSmall, color = colors.onPrimaryContainer)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DiagnosticTile(
                            title = "Shizuku",
                            subtitle = when {
                                health.shizukuGranted -> "已授权 · 小窗可用"
                                health.shizukuRunning -> "点击授权"
                                else -> "未运行 · 去打开"
                            },
                            ready = health.shizukuGranted,
                            onClick = onActionShizuku,
                            modifier = Modifier.weight(1f),
                        )
                        DiagnosticTile(
                            title = "Root 权限",
                            subtitle = if (health.rootGranted) "已授权 · 完整能力" else "未授权 · 点此申请",
                            ready = health.rootGranted,
                            onClick = onActionRoot,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DiagnosticTile(
                            title = "无障碍服务",
                            subtitle = if (health.accessibilityConnected) "已连接 · 主屏可用" else "未开启 · 去设置",
                            ready = health.accessibilityConnected,
                            onClick = onActionAccessibility,
                            modifier = Modifier.weight(1f),
                        )
                        DiagnosticTile(
                            title = "悬浮窗权限",
                            subtitle = if (health.overlayGranted) "已允许 · 小窗显示" else "未开启 · 去允许",
                            ready = health.overlayGranted,
                            onClick = onActionOverlay,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 2. 控屏行为偏好卡片
        item(key = "behavior_prefs") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerLow,
                border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.8f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "控屏行为偏好",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )

                    // 任务完成后小窗收尾策略
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "任务完成后小窗收尾",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                        InlineOptionStrip(
                            options = ScreenControlFinishBehavior.entries.map { it to it.label },
                            selected = finishBehavior,
                            onSelect = onSelectFinishBehavior,
                        )
                        Text(
                            text = finishBehavior.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }

                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

                    // 默认小窗尺寸预设
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "小窗默认尺寸",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                        InlineOptionStrip(
                            options = SmallWindowSizePreset.entries.map { it to it.label },
                            selected = sizePreset,
                            onSelect = onSelectSizePreset,
                        )
                    }

                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

                    // AI 执行内缘流光动效开关
                    PreferenceSwitchRow(
                        title = "AI 执行内缘流光",
                        subtitle = "AI 操作小窗时在画面内缘显示柔和呼吸流光",
                        checked = auraGlowEnabled,
                        onCheckedChange = onToggleAuraGlow,
                    )

                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

                    // 独立小窗通道总开关
                    PreferenceSwitchRow(
                        title = "启用小窗独立虚拟屏",
                        subtitle = "关闭后控屏任务将仅使用主屏接管",
                        checked = virtualDisplayEnabled,
                        onCheckedChange = onToggleVirtualDisplay,
                    )
                }
            }
        }

        // 3. 可展开的最近控屏记录
        item(key = "history_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "最近控屏记录 (${recentRecords.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                if (recentRecords.any { it.status != PhoneAutomationTaskStatus.RUNNING }) {
                    Text(
                        text = "清空记录",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(KiyoriUiShapes.pill)
                            .clickable(onClick = onClearCompletedHistory)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        if (recentRecords.isEmpty()) {
            item(key = "history_empty") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "暂无控屏执行记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                    )
                }
            }
        } else {
            items(recentRecords.take(15), key = { it.id }) { rec ->
                ExpandableHistoryRecordCard(
                    record = rec,
                    expanded = expandedRecordId == rec.id,
                    isDark = isDark,
                    onToggleExpand = {
                        expandedRecordId = if (expandedRecordId == rec.id) null else rec.id
                    },
                    onCopy = { onCopyRecord(rec) },
                    onDelete = { onDeleteRecord(rec) },
                )
            }
        }
    }
}

@Composable
private fun DiagnosticTile(
    title: String,
    subtitle: String,
    ready: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val okColor = Color(0xFF10B981)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (ready) okColor.copy(alpha = 0.08f) else colors.surfaceContainerHigh,
        border = BorderStroke(
            width = 0.8.dp,
            color = if (ready) okColor.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.7f),
        ),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = if (ready) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = if (ready) okColor else Color(0xFFF59E0B),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun <T> InlineOptionStrip(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val active = value == selected
                Surface(
                    onClick = { onSelect(value) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) colors.surfaceContainerLowest else Color.Transparent,
                    shadowElevation = if (active) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) colors.primary else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun ExpandableHistoryRecordCard(
    record: PhoneAutomationTaskRecord,
    expanded: Boolean,
    isDark: Boolean,
    onToggleExpand: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isHosted = record.displayKind == "hosted"
    val modeLabel = if (isHosted) "小窗" else "主屏"
    val modeBg = if (isHosted) {
        colors.primaryContainer.copy(alpha = 0.8f)
    } else {
        if (isDark) Color(0xFF422A0D) else Color(0xFFFFF3E0)
    }
    val modeFg = if (isHosted) {
        colors.onPrimaryContainer
    } else {
        if (isDark) Color(0xFFFFCA7A) else Color(0xFFB45309)
    }
    val statusLabel = when (record.status) {
        PhoneAutomationTaskStatus.VERIFIED -> "已完成"
        PhoneAutomationTaskStatus.CANCELLED -> "已停止"
        PhoneAutomationTaskStatus.FAILED -> "失败"
        PhoneAutomationTaskStatus.RUNNING -> "运行中"
        else -> "未确认"
    }
    val statusColor = when (record.status) {
        PhoneAutomationTaskStatus.VERIFIED -> Color(0xFF10B981)
        PhoneAutomationTaskStatus.FAILED -> colors.error
        PhoneAutomationTaskStatus.RUNNING -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val timeText = remember(record.startedAtMs) {
        runCatching {
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(record.startedAtMs))
        }.getOrDefault("")
    }
    val durationSec = String.format(Locale.US, "%.1fs", record.durationMs / 1000.0)

    Surface(
        onClick = onToggleExpand,
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(0.8.dp, colors.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(shape = KiyoriUiShapes.pill, color = modeBg) {
                    Text(
                        text = modeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = modeFg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.intent,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${record.targetApp ?: "当前应用"} · ${record.executedSteps}/${record.maxSteps}步 · $durationSec · $timeText",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起详情" else "展开详情",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    if (record.finalMessage.isNotBlank()) {
                        Text(
                            text = record.finalMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                        )
                    }
                    if (record.steps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            record.steps.takeLast(8).forEach { step ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${step.number}.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "[${step.action}] ${step.title}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (step.success) colors.onSurface else colors.error,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1fs", step.elapsedMs / 1000.0),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onCopy,
                            shape = KiyoriUiShapes.pill,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
                                Text("复制详情", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            onClick = onDelete,
                            shape = KiyoriUiShapes.pill,
                            color = colors.errorContainer.copy(alpha = 0.8f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = colors.onErrorContainer, modifier = Modifier.size(13.dp))
                                Text("删除", style = MaterialTheme.typography.labelSmall, color = colors.onErrorContainer)
                            }
                        }
                    }
                }
            }
        }
    }
}
