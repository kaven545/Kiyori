package com.kiyori.feature.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.ui.chat.receiptLabel
import com.kiyori.ui.chat.screenObservationLabel
import com.kiyori.runtime.tools.agent.session.TaskState
import com.kiyori.ui.chat.timingLabel
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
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
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSubagentIcons
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.runtime.extensions.plugins.screencontrol.NativeScreenControlPlugin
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
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * AI 对话顶栏第二行「子智能体」图标左侧的「AI 控屏」统一风格入口：
 * - 与「历史」「悬浮窗」「子智能体」严格对齐：32dp 高度 + `KiyoriUiShapes.control` + 18dp 统一细线矢量图标；
 * - 常态完全透明无底色无边框（清透克制），采用专属 `KiyoriSubagentIcons.ScreenControl` 图标；
 * - 活跃小窗或主屏接管运行中时，平滑亮起统一的 `KiyoriUiShapes.control` 柔和语义色胶囊与呼吸点。
 */
@Composable
fun VirtualDisplayHeaderCapsule(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember(context) { DisplayPreferencesManager.getInstance(context) }
    val pluginEnabled by prefs.enableScreenControlPlugin.collectAsState(initial = true)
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
    val barHeight = KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp

    val desc = when {
        count > 0 -> "AI 控屏控制中心，当前 $count 个活跃小窗"
        activePrimaryRun != null -> "AI 控屏控制中心，主屏接管运行中"
        !pluginEnabled -> "AI 控屏控制中心（插件已关闭）"
        else -> "AI 控屏控制中心"
    }

    when {
        count > 0 -> {
            Surface(
                onClick = { drawerOpen = true },
                modifier = modifier
                    .height(barHeight)
                    .semantics {
                        contentDescription = desc
                        role = Role.Button
                    },
                shape = KiyoriUiShapes.control,
                color = colors.primaryContainer.copy(alpha = if (hasRunningDisplay) 0.92f else 0.78f),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = KiyoriSubagentIcons.ScreenControl,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(17.dp),
                        )
                        if (hasRunningDisplay) {
                            ScreenControlPulseDot(
                                color = colors.primary,
                                modifier = Modifier.align(Alignment.TopEnd),
                            )
                        }
                    }
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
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
                    .height(barHeight)
                    .semantics {
                        contentDescription = desc
                        role = Role.Button
                    },
                shape = KiyoriUiShapes.control,
                color = amberBg,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = KiyoriSubagentIcons.ScreenControl,
                            contentDescription = null,
                            tint = amberAccent,
                            modifier = Modifier.size(17.dp),
                        )
                        ScreenControlPulseDot(
                            color = amberAccent,
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    }
                    Text(
                        text = "主屏",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = amberFg,
                        maxLines = 1,
                    )
                }
            }
        }
        else -> {
            val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
            val useSemanticColor = resolvedAppearance?.config?.topBarIconTintMode == com.kiyori.design.theme.KiyoriTopBarIconTintMode.SEMANTIC_COLOR
            val screenControlColors = resolveKiyoriIconColors(KiyoriIconRole.DOWNLOAD, colors)
            val idleInk = if (useSemanticColor) screenControlColors.icon else com.kiyori.design.theme.kiyoriTopBarIconSecondary()
            com.kiyori.ui.components.KiyoriActionTooltip(desc) {
                Surface(
                    onClick = { drawerOpen = true },
                    modifier = modifier
                        .requiredSize(barHeight)
                        .semantics {
                            contentDescription = desc
                            role = Role.Button
                        },
                    shape = KiyoriUiShapes.control,
                    color = Color.Transparent,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = KiyoriSubagentIcons.ScreenControl,
                            contentDescription = null,
                            tint = if (pluginEnabled) idleInk else idleInk.copy(alpha = 0.42f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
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

@Composable
private fun ScreenControlPulseDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val alpha = if (reducedMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "ScreenControlDotPulse")
        val value by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ScreenControlDotAlpha",
        )
        value
    }
    Box(
        modifier = modifier
            .size(6.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color),
    )
}

private enum class ScreenControlDrawerTab(val title: String) {
    WINDOWS_AND_LAUNCHER("小窗与启动"),
    SETTINGS_AND_HISTORY("设置与记录"),
}

private enum class LauncherAppFilter(val label: String) {
    ALL("全部"),
    RECENT("常用"),
    USER("用户应用"),
    SYSTEM("系统应用"),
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
    val pluginEnabled by prefs.enableScreenControlPlugin.collectAsState(initial = true)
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
    var selectedFilter by rememberSaveable { mutableStateOf(LauncherAppFilter.ALL) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var healthRefreshTick by remember { mutableIntStateOf(0) }
    val health = remember(healthRefreshTick) { inspectChannelHealth(context) }

    var installedApps by remember { mutableStateOf<List<LaunchableAppEntry>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var appQuery by rememberSaveable { mutableStateOf("") }
    var switchingTargetAgentId by remember { mutableStateOf<String?>(null) }
    var launchingPackage by remember { mutableStateOf<String?>(null) }
    var restartingService by remember { mutableStateOf(false) }
    var showDestroyAllConfirm by remember { mutableStateOf(false) }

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

    val filteredApps = remember(installedApps, appQuery, selectedFilter) {
        val base = VirtualDisplayAppCatalog.filterApps(installedApps, appQuery)
        when (selectedFilter) {
            LauncherAppFilter.ALL -> base
            LauncherAppFilter.RECENT -> base.filter { it.isRecent }.ifEmpty { base.take(16) }
            LauncherAppFilter.USER -> base.filter { !it.isSystemApp }
            LauncherAppFilter.SYSTEM -> base.filter { it.isSystemApp }
        }
    }

    val subtitle = when {
        activePrimaryRun != null -> "主屏接管运行中 · ${activePrimaryRun.executedSteps}/${activePrimaryRun.maxSteps} 步"
        displays.isNotEmpty() -> "已开启 ${displays.size}/${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS} 个独立小窗 · 收起闲置 5 分钟自动回收"
        !pluginEnabled -> "原生 AI 控屏插件已关闭 · 可在「设置与记录」随时重新开启"
        health.smallWindowReady -> "小窗与主屏接管均已就绪 · 点选下方应用即可直启小窗"
        health.accessibilityConnected -> "主屏接管已就绪 · 授权 Shizuku 或 Root 可解锁小窗接管"
        else -> "点开「设置与记录」快速完成授权配置"
    }

    // 使用标准 KiyoriDrawerScaffold(scrollableContent = false) + weight(1f) 铺满动态视口，彻底消除拉满后的底部空白
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = if (displays.isNotEmpty()) "AI 控屏（${displays.size}）" else "AI 控屏",
            onClose = dismissDrawer,
            scrollableContent = false,
            compact = true,
            showScrollHandle = false,
            headerAction = {
                if (displays.isNotEmpty()) {
                    TextButton(
                        onClick = { showDestroyAllConfirm = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "全部销毁",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.error,
                        )
                    }
                }
            },
        ) {
            // 固定顶部副标题、分段切换与操作回执区
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                SegmentedDrawerTabBar(
                    selected = selectedTab,
                    activeWindowCount = displays.size,
                    showSettingsAttentionDot = health.hasAttentionItem || !pluginEnabled,
                    onSelect = { selectedTab = it },
                )

                AnimatedVisibility(
                    visible = statusNotice != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    statusNotice?.let { msg ->
                        Surface(
                            shape = com.kiyori.design.theme.KiyoriUiShapes.card,
                            color = colors.primaryContainer.copy(alpha = 0.72f),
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
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 动态填充剩余全部视口高度（半展开 / 全展开均零底部留白）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when (selectedTab) {
                    ScreenControlDrawerTab.WINDOWS_AND_LAUNCHER -> {
                        WindowsAndLauncherTabContent(
                            displays = displays,
                            sessions = sessions,
                            activePrimaryRun = activePrimaryRun,
                            health = health,
                            installedApps = filteredApps,
                            allRecentApps = remember(installedApps) { installedApps.filter { it.isRecent }.take(4) },
                            loadingApps = loadingApps,
                            appQuery = appQuery,
                            selectedFilter = selectedFilter,
                            switchingTargetAgentId = switchingTargetAgentId,
                            launchingPackage = launchingPackage,
                            isDark = isDark,
                            onAppQueryChange = { appQuery = it },
                            onSelectFilter = { selectedFilter = it },
                            onRefreshApps = {
                                scope.launch {
                                    loadingApps = true
                                    installedApps = VirtualDisplayAppCatalog.loadLaunchableApps(context, forceRefresh = true)
                                    loadingApps = false
                                }
                            },
                            onGoToPermissions = {
                                selectedTab = ScreenControlDrawerTab.SETTINGS_AND_HISTORY
                                statusNotice = "请先完成 Shizuku 或 Root 授权，随后即可直启小窗"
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
                                VirtualDisplayRegistry.moveDisplayToMainAndDestroy(context, display.agentId, display.sessionHandle) { _, msg ->
                                    scope.launch { statusNotice = msg }
                                }
                            },
                            onStopDisplayTask = { display ->
                                display.activeRunId?.let { rid ->
                                    if (PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)) {
                                        statusNotice = "已停止「${display.displayTitle}」的 AI 任务"
                                    }
                                }
                            },
                            onDestroyDisplay = { display ->
                                statusNotice = "正在释放小窗 #${display.displayId}…"
                                VirtualDisplayRegistry.destroyDisplay(context, display.agentId, display.sessionHandle) { ok ->
                                    scope.launch {
                                        statusNotice = if (ok) "已销毁小窗 #${display.displayId}"
                                            else "小窗 #${display.displayId} 已变化或尚未确认释放。"
                                    }
                                }
                            },
                            onLaunchApp = { app ->
                                if (!health.smallWindowReady) {
                                    selectedTab = ScreenControlDrawerTab.SETTINGS_AND_HISTORY
                                    statusNotice = "小窗模式需要 Shizuku 或 Root 授权，请点击下方卡片完成配置"
                                    return@WindowsAndLauncherTabContent
                                }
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
                            pluginEnabled = pluginEnabled,
                            health = health,
                            finishBehavior = finishBehavior,
                            sizePreset = sizePreset,
                            auraGlowEnabled = auraGlowEnabled,
                            virtualDisplayEnabled = virtualDisplayEnabled,
                            restartingService = restartingService,
                            recentRecords = recentRecords,
                            isDark = isDark,
                            onTogglePluginEnabled = { enabled ->
                                NativeScreenControlPlugin.setEnabledAsync(context, enabled)
                                statusNotice = if (enabled) "AI 控屏原生插件已开启" else "AI 控屏原生插件已关闭"
                            },
                            onRefreshHealth = {
                                healthRefreshTick++
                                statusNotice = "已刷新运行环境状态"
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

    if (showDestroyAllConfirm) {
        val activeTaskCount = displays.count { it.isBusy }
        KiyoriAlertDialog(
            onDismissRequest = { showDestroyAllConfirm = false },
            title = { Text("销毁全部小窗？") },
            text = {
                val extra = if (activeTaskCount > 0) "，并立即停止其中 $activeTaskCount 个运行中的 AI 控屏任务" else ""
                Text("将关闭并销毁当前全部 ${displays.size} 个独立小窗$extra。此操作不会影响主屏应用。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDestroyAllConfirm = false
                        statusNotice = "正在销毁全部小窗…"
                        VirtualDisplayRegistry.destroyAllDisplaysWithReport(context) { destroyed, failed ->
                            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                statusNotice = if (failed == 0) {
                                    "已关闭并销毁 $destroyed 个小窗"
                                } else {
                                    "已销毁 $destroyed 个小窗，另有 $failed 个未能确认释放"
                                }
                            }
                        }
                    },
                ) {
                    Text("确认销毁", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDestroyAllConfirm = false }) {
                    Text("取消")
                }
            },
        )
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
        shape = com.kiyori.design.theme.KiyoriUiShapes.card,
        color = colors.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            ScreenControlDrawerTab.entries.forEach { tab ->
                val isSelected = tab == selected
                Surface(
                    onClick = { onSelect(tab) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (isSelected) colors.surfaceContainerLowest else Color.Transparent,
                    shadowElevation = if (isSelected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp),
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
    allRecentApps: List<LaunchableAppEntry>,
    loadingApps: Boolean,
    appQuery: String,
    selectedFilter: LauncherAppFilter,
    switchingTargetAgentId: String?,
    launchingPackage: String?,
    isDark: Boolean,
    onAppQueryChange: (String) -> Unit,
    onSelectFilter: (LauncherAppFilter) -> Unit,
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
    val listState = rememberLazyListState()
    val showRecentStrip = appQuery.isBlank() && selectedFilter == LauncherAppFilter.ALL && allRecentApps.isNotEmpty()
    val remainingApps = remember(installedApps, allRecentApps, showRecentStrip) {
        if (showRecentStrip) {
            val recentPkgs = allRecentApps.map { it.packageName }.toSet()
            installedApps.filterNot { it.packageName in recentPkgs }
        } else {
            installedApps
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridColumns = ((maxWidth.value - 32f) / 80f).toInt().coerceIn(3, 5)
        val appRows = remember(remainingApps, gridColumns) { remainingApps.chunked(gridColumns) }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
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

            // B. 活跃小窗列表（仅在有存活小窗时展示，无多余占位空框）
            if (displays.isNotEmpty()) {
                item(key = "active_displays_header") {
                    Text(
                        text = "活跃小窗（${displays.size}/${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS}）",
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
            }

            // C. 小窗应用启动器标题与切换状态
            item(key = "launcher_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (displays.isNotEmpty()) 4.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val targetDisplay = displays.firstOrNull { it.agentId == switchingTargetAgentId }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (targetDisplay != null) {
                                "为「${targetDisplay.displayTitle}」切换应用"
                            } else {
                                "小窗启动应用"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (targetDisplay != null) colors.primary else colors.onSurface,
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

            // 未授权提示横条（点击直达权限设置）
            if (!health.smallWindowReady) {
                item(key = "permission_warning") {
                    val warnBg = if (isDark) Color(0xFF3E290F) else Color(0xFFFFF7ED)
                    val warnFg = if (isDark) Color(0xFFFFCA7A) else Color(0xFFB45309)
                    Surface(
                        onClick = onGoToPermissions,
                        shape = com.kiyori.design.theme.KiyoriUiShapes.card,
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
                                modifier = Modifier.size(17.dp),
                            )
                            Text(
                                text = "小窗模式需要 Shizuku 或 Root 授权",
                                style = MaterialTheme.typography.bodySmall,
                                color = warnFg,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "去配置",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = warnFg,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = warnFg,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            // 搜索栏 + 分类胶囊筛选
            item(key = "launcher_search_and_filter") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = com.kiyori.design.theme.KiyoriUiShapes.card,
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
                                        text = "搜索应用名称或包名（计算器、笔记、微信…）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LauncherAppFilter.entries.forEach { filter ->
                            val active = filter == selectedFilter
                            Surface(
                                onClick = { onSelectFilter(filter) },
                                shape = KiyoriUiShapes.pill,
                                color = if (active) colors.primaryContainer else colors.surfaceContainerHigh.copy(alpha = 0.7f),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = filter.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (loadingApps) {
                item(key = "launcher_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.2.dp)
                    }
                }
            } else {
                // 最近使用分组
                if (showRecentStrip) {
                    item(key = "recent_strip_label") {
                        Text(
                            text = "最近在小窗使用",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    item(key = "recent_strip_row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            allRecentApps.take(gridColumns).forEach { app ->
                                AppLauncherGridItem(
                                    app = app,
                                    isLaunching = launchingPackage == app.packageName,
                                    enabled = launchingPackage == null,
                                    dimmed = !health.smallWindowReady,
                                    onClick = { onLaunchApp(app) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat((gridColumns - allRecentApps.take(gridColumns).size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    item(key = "all_apps_label") {
                        Text(
                            text = "全部应用",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                if (appRows.isEmpty() && !showRecentStrip) {
                    item(key = "launcher_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (appQuery.isNotBlank()) "没有匹配「$appQuery」的可启动应用" else "当前分类下暂无应用",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            if (appQuery.isNotBlank()) {
                                TextButton(onClick = { onAppQueryChange("") }) {
                                    Text("清除搜索")
                                }
                            }
                        }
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
                                    enabled = launchingPackage == null,
                                    dimmed = !health.smallWindowReady,
                                    onClick = { onLaunchApp(app) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat((gridColumns - rowApps.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        KiyoriLazyListScrollHandle(
            listState = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 4.dp),
        )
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
    val progress = if (snapshot.maxSteps > 0) {
        (snapshot.executedSteps.toFloat() / snapshot.maxSteps.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = com.kiyori.design.theme.KiyoriUiShapes.groupCard,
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
                ScreenControlPulseDot(color = amberAccent)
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
            LinearProgressIndicator(
                progress = { progress },
                color = amberAccent,
                trackColor = amberAccent.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape),
            )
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
internal fun ManagedVirtualDisplayCard(
    display: ManagedVirtualDisplay,
    activeSnapshot: AutomationSessionSnapshot?,
    isSwitchTarget: Boolean,
    onToggleShow: () -> Unit,
    onSwitchApp: () -> Unit,
    onMoveToMain: () -> Unit,
    onStopTask: () -> Unit,
    onDestroy: () -> Unit,
    onChangeControl: (AutomationSessionSnapshot) -> Unit = { snapshot ->
        PhoneAutomationCoordinator.togglePause(snapshot.runId, snapshot.controlEpoch)
    },
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val tokens = rememberKiyoriUiTokens()
    val appIcon = remember(display.packageName) {
        VirtualDisplayAppCatalog.loadAppIconBitmap(context, display.packageName, 96)
    }

    val isRunningAi = activeSnapshot?.isActive == true && activeSnapshot.controlState == ControlState.AI
    val isHumanTakeOver = activeSnapshot?.isActive == true && activeSnapshot.controlState == ControlState.HUMAN
    val isVisibleNow = display.isFocusedFloating && !display.isDocked

    val active = activeSnapshot?.takeIf { it.isActive && it.runId == display.activeRunId }
    val channel = active?.observationChannel ?: when {
        display.sessionHandle.startsWith("legacy_") -> "COMPAT_VISUAL"
        display.supportsSemanticTree -> "HOSTED_SEMANTIC"
        else -> "HOSTED_VISUAL"
    }
    val countdown = display.autoDockRemainingSec
    val statusText = when {
        isHumanTakeOver -> stringResource(R.string.screen_control_status_human)
        active?.controlState == ControlState.REVOKING -> stringResource(R.string.screen_control_pausing)
        active?.controlState == ControlState.PAUSED -> stringResource(R.string.screen_control_status_paused)
        active?.taskState == TaskState.VERIFYING -> stringResource(R.string.screen_control_verifying)
        isRunningAi -> stringResource(R.string.screen_control_status_running)
        countdown != null -> stringResource(
            if (display.autoDestroyPending) R.string.screen_control_close_in else R.string.screen_control_dock_in, countdown,
        )
        display.isDocked -> stringResource(R.string.screen_control_status_docked)
        display.lastOutcomeSuccess == true -> stringResource(R.string.screen_control_verified)
        display.lastOutcomeSuccess == false -> stringResource(R.string.screen_control_unverified)
        else -> stringResource(R.string.screen_control_status_open)
    }
    val (statusBg, statusFg) = when {
        isRunningAi -> colors.primaryContainer to colors.onPrimaryContainer
        isHumanTakeOver -> colors.tertiaryContainer to colors.onTertiaryContainer
        display.autoDestroyPending -> colors.errorContainer to colors.onErrorContainer
        else -> colors.surfaceContainerHigh to colors.onSurfaceVariant
    }
    var confirmClose by remember(display.sessionHandle) { mutableStateOf(false) }
    if (confirmClose) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(stringResource(R.string.screen_control_close_title, display.displayId)) },
            text = { Text(stringResource(R.string.screen_control_close_body)) },
            confirmButton = {
                TextButton(onClick = { confirmClose = false; onDestroy() }) {
                    Text(stringResource(R.string.screen_control_close_window), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClose = false }) { Text(stringResource(R.string.screen_control_keep)) }
            },
        )
    }

    Surface(
        shape = com.kiyori.design.theme.KiyoriUiShapes.groupCard,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(
            width = if (isSwitchTarget || isVisibleNow) 1.dp else 0.75.dp,
            color = when {
                isSwitchTarget -> colors.primary
                isVisibleNow -> colors.primary.copy(alpha = 0.35f)
                else -> colors.outlineVariant.copy(alpha = 0.7f)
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
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleShow),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(com.kiyori.design.theme.KiyoriUiShapes.card)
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
                            imageVector = KiyoriSubagentIcons.ScreenControl,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(display.displayTitle, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Surface(shape = KiyoriUiShapes.pill, color = statusBg) {
                            Text(statusText, style = MaterialTheme.typography.labelMedium,
                                color = statusFg, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    Text("#${display.displayId}  ·  ${screenObservationLabel(channel)}",
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }

            if (channel.endsWith("_VISUAL")) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = tokens.colors.warningContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = tokens.colors.warning,
                            modifier = Modifier.padding(top = 1.dp).size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.screen_control_visual_hint),
                            color = colors.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (activeSnapshot != null && activeSnapshot.isActive && activeSnapshot.maxSteps > 0) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.screen_control_rounds, activeSnapshot.executedSteps, activeSnapshot.maxSteps),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    activeSnapshot.confirmedKeys?.let { keys ->
                        Text(stringResource(R.string.screen_control_keys, keys),
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                LinearProgressIndicator(
                    progress = { (activeSnapshot.executedSteps.toFloat() / activeSnapshot.maxSteps).coerceIn(0f, 1f) },
                    color = colors.primary,
                    trackColor = colors.primaryContainer.copy(alpha = 0.5f),
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                )
            } else if (!display.lastOutcomeSummary.isNullOrBlank()) {
                Text(display.lastOutcomeSummary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (display.isBusy) {
                    if (active != null && active.controlState in setOf(ControlState.AI, ControlState.HUMAN, ControlState.PAUSED)) {
                        CompactCardActionButton(
                            icon = if (isRunningAi) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            label = stringResource(when (active.controlState) {
                                ControlState.AI -> R.string.pause
                                ControlState.HUMAN -> R.string.screen_control_hand_back
                                else -> R.string.continue_action
                            }),
                            onClick = { onChangeControl(active) },
                            highlighted = !isRunningAi,
                        )
                    }
                    CompactCardActionButton(
                        icon = Icons.Filled.Stop,
                        label = stringResource(R.string.screen_control_stop_task),
                        onClick = onStopTask,
                        destructive = true,
                    )
                } else if (countdown != null) {
                    TextButton(onClick = { VirtualDisplayRegistry.cancelAutoFinish(display.agentId, display.sessionHandle) },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.screen_control_keep))
                    }
                }
                CompactCardActionButton(
                    icon = if (isVisibleNow) Icons.Filled.VisibilityOff else Icons.Filled.PictureInPictureAlt,
                    label = stringResource(if (isVisibleNow) R.string.screen_control_dock else R.string.screen_control_show),
                    highlighted = !isVisibleNow,
                    onClick = onToggleShow,
                )
                if (!display.isBusy) {
                    CompactCardActionButton(
                        icon = Icons.Filled.Apps,
                        label = stringResource(if (isSwitchTarget) R.string.screen_control_switching else R.string.screen_control_switch),
                        highlighted = isSwitchTarget,
                        onClick = onSwitchApp,
                    )
                }
                if (!display.packageName.isNullOrBlank()) {
                    CompactCardActionButton(
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        label = stringResource(R.string.screen_control_move),
                        onClick = onMoveToMain,
                    )
                }
                IconButton(onClick = {
                    VirtualDisplayRegistry.cancelAutoFinish(display.agentId, display.sessionHandle)
                    confirmClose = true
                }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.DeleteOutline, stringResource(R.string.screen_control_close_window),
                        tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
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
    val (bg, fg, borderColor) = when {
        destructive -> Triple(colors.errorContainer.copy(alpha = 0.78f), colors.onErrorContainer, colors.error.copy(alpha = 0.2f))
        highlighted -> Triple(colors.primaryContainer.copy(alpha = 0.85f), colors.onPrimaryContainer, colors.primary.copy(alpha = 0.25f))
        else -> Triple(colors.surfaceContainerLow, colors.onSurface, colors.outlineVariant.copy(alpha = 0.6f))
    }
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.control,
        color = bg,
        border = BorderStroke(0.7.dp, borderColor),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = fg,
            )
        }
    }
}

@Composable
private fun AppLauncherGridItem(
    app: LaunchableAppEntry,
    isLaunching: Boolean,
    enabled: Boolean,
    dimmed: Boolean,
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
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 3.dp)
            .alpha(if (dimmed) 0.58f else 1f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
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
        Text(
            text = app.label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SettingsAndHistoryTabContent(
    pluginEnabled: Boolean,
    health: ChannelHealthSnapshot,
    finishBehavior: ScreenControlFinishBehavior,
    sizePreset: SmallWindowSizePreset,
    auraGlowEnabled: Boolean,
    virtualDisplayEnabled: Boolean,
    restartingService: Boolean,
    recentRecords: List<PhoneAutomationTaskRecord>,
    isDark: Boolean,
    onTogglePluginEnabled: (Boolean) -> Unit,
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
    val listState = rememberLazyListState()
    var expandedRecordId by remember { mutableStateOf<String?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 22.dp),
        ) {
            // 1. 原生 AI 控屏插件总控卡片
            item(key = "plugin_master_card") {
                Surface(
                    shape = com.kiyori.design.theme.KiyoriUiShapes.groupCard,
                    color = if (pluginEnabled) colors.primaryContainer.copy(alpha = 0.42f) else colors.surfaceContainerLow,
                    border = BorderStroke(
                        width = 0.85.dp,
                        color = if (pluginEnabled) colors.primary.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.75f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTogglePluginEnabled(!pluginEnabled) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (pluginEnabled) colors.primaryContainer else colors.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = KiyoriSubagentIcons.ScreenControl,
                                contentDescription = null,
                                tint = if (pluginEnabled) colors.primary else colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AI 对话原生控屏插件",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = if (pluginEnabled) {
                                    "已接入对话：AI 原生直呼小窗与主屏接管工具"
                                } else {
                                    "已关闭：对话中隐藏控屏工具，不占用上下文"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        com.kiyori.ui.components.KiyoriSwitch(
                            checked = pluginEnabled,
                            onCheckedChange = onTogglePluginEnabled,
                        )
                    }
                }
            }

            // 2. 环境与通道诊断（每项可点授权）
            item(key = "env_diagnostics") {
                Surface(
                    shape = com.kiyori.design.theme.KiyoriUiShapes.groupCard,
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, colors.outlineVariant.copy(alpha = 0.75f)),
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

            // 3. 小窗交互偏好分组卡
            item(key = "behavior_prefs") {
                Surface(
                    shape = com.kiyori.design.theme.KiyoriUiShapes.groupCard,
                    color = colors.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, colors.outlineVariant.copy(alpha = 0.75f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "小窗与交互偏好",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )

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

                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))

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

                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))

                        PreferenceSwitchRow(
                            title = "AI 执行内缘流光",
                            subtitle = "AI 操作小窗时在画面内缘显示柔和呼吸流光",
                            checked = auraGlowEnabled,
                            onCheckedChange = onToggleAuraGlow,
                        )

                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))

                        PreferenceSwitchRow(
                            title = "优先使用小窗接管",
                            subtitle = "关闭后所有控屏任务仅使用主屏接管",
                            checked = virtualDisplayEnabled,
                            onCheckedChange = onToggleVirtualDisplay,
                        )
                    }
                }
            }

            // 4. 最近控屏记录（可展开步骤时间线）
            item(key = "history_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "最近控屏记录（${recentRecords.size}）",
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
                items(recentRecords.take(20), key = { it.id }) { rec ->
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

        KiyoriLazyListScrollHandle(
            listState = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 4.dp),
        )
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
        shape = com.kiyori.design.theme.KiyoriUiShapes.card,
        color = if (ready) okColor.copy(alpha = 0.08f) else colors.surfaceContainerHigh,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (ready) okColor.copy(alpha = 0.32f) else colors.outlineVariant.copy(alpha = 0.65f),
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
                    modifier = Modifier.weight(1f),
                )
                if (!ready) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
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
                    shape = com.kiyori.design.theme.KiyoriUiShapes.small,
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
        com.kiyori.ui.components.KiyoriSwitch(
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
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val isHosted = record.displayKind == "hosted"
    val modeLabel = if (isHosted) "小窗" else "主屏"
    val resolvedAppTitle = remember(record.targetApp) {
        val raw = record.targetApp?.trim()?.takeIf { it.isNotEmpty() }
        when {
            raw == null -> "当前应用"
            !raw.contains('.') -> raw
            else -> runCatching {
                val info = context.packageManager.getApplicationInfo(raw, 0)
                context.packageManager.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
            }.getOrNull() ?: raw
        }
    }
    val appIconBmp = remember(record.targetApp) {
        record.targetApp?.takeIf { it.contains('.') }?.let { pkg ->
            VirtualDisplayAppCatalog.loadAppIconBitmap(context, pkg, 72)
        }
    }
    val statusLabel = when (record.status) {
        PhoneAutomationTaskStatus.VERIFIED -> "已核验"
        PhoneAutomationTaskStatus.CANCELLED -> "已停止"
        PhoneAutomationTaskStatus.FAILED -> "失败"
        PhoneAutomationTaskStatus.RUNNING -> "运行中"
        else -> "未确认"
    }
    val (statusBg, statusColor) = when (record.status) {
        PhoneAutomationTaskStatus.VERIFIED -> Pair(Color(0xFF10B981).copy(alpha = 0.14f), Color(0xFF10B981))
        PhoneAutomationTaskStatus.FAILED -> Pair(colors.errorContainer.copy(alpha = 0.8f), colors.error)
        PhoneAutomationTaskStatus.RUNNING -> Pair(colors.primaryContainer.copy(alpha = 0.8f), colors.primary)
        else -> Pair(colors.surfaceContainerHigh, colors.onSurfaceVariant)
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
        color = colors.surfaceContainerLowest,
        border = BorderStroke(0.75.dp, colors.outlineVariant.copy(alpha = 0.68f)),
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.primaryContainer.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (appIconBmp != null) {
                        Image(bitmap = appIconBmp, contentDescription = null, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(
                            imageVector = KiyoriSubagentIcons.ScreenControl,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = record.intent,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$resolvedAppTitle · $modeLabel · ${record.executedSteps} 步 · $durationSec · $timeText",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(shape = KiyoriUiShapes.pill, color = statusBg) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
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
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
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
                                    Column(Modifier.weight(1f)) {
                                        Text(step.title, style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                                        Text(step.receiptLabel() + " · " + step.timingLabel(),
                                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                    }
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
