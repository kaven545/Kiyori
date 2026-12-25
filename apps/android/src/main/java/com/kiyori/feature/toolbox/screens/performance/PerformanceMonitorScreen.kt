package com.kiyori.feature.toolbox.screens.performance

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.toolbox.screens.RuntimePerformanceScreen
import com.kiyori.runtime.performance.monitor.MonitorAccess
import com.kiyori.runtime.performance.monitor.MonitorConfig
import com.kiyori.runtime.performance.monitor.MonitorRecord
import com.kiyori.runtime.performance.monitor.MonitorState
import com.kiyori.runtime.performance.monitor.OverlayStyle
import com.kiyori.runtime.performance.monitor.PerformanceMonitor
import com.kiyori.runtime.performance.monitor.PerformanceRecords
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriGlassIconButton
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.KiyoriSwitch
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import kotlin.math.roundToInt

/**
 * Kiyori 企业级内置性能监控工作台（融合 Scene 监控体验与 Kiyori Material Design System）：
 * - 统一宿主顶栏、分组画布、形状与语义色令牌；
 * - 精炼常驻控制条替代重复冗余表单，支持独立开启 Scene 风格多档悬浮监控窗与后台记录；
 * - 四大工作区：概览（整机硬件/集群/热区/内存/功耗）、帧率（跨应用/游戏 FPS/直方图）、
 *   记录（时间轴回放分析/CSV/Markdown报告）、诊断（Kiyori 本机进程与 UID 流量）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PerformanceMonitorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val monitor = remember { PerformanceMonitor.get(context) }
    val state by monitor.state.collectAsStateWithLifecycle()
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var recordSelection by remember { mutableStateOf<MonitorRecord?>(null) }
    var showHudDialog by remember { mutableStateOf(false) }
    var showAccessDialog by remember { mutableStateOf(false) }
    var showIntervalDialog by remember { mutableStateOf(false) }

    val tabs = remember {
        listOf(
            "概览" to Icons.Outlined.Speed,
            "帧率" to Icons.Outlined.SportsEsports,
            "记录" to Icons.Outlined.History,
            "诊断" to Icons.Outlined.BugReport,
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().kiyoriMistBackdrop(mist),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.runtime_performance_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.recording) {
                            val red = performanceToneColors(KiyoriSemanticTone.RED)
                            KiyoriStatusBadge(
                                label = "REC · ${state.recordSamples}",
                                containerColor = red.container,
                                contentColor = red.icon,
                                leadingIcon = Icons.Outlined.FiberManualRecord,
                            )
                        } else if (state.overlay) {
                            val green = performanceToneColors(KiyoriSemanticTone.GREEN)
                            KiyoriStatusBadge(
                                label = "悬浮窗",
                                containerColor = green.container,
                                contentColor = green.icon,
                            )
                        }
                    }
                },
                navigationIcon = {
                    KiyoriGlassIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        onClick = {
                            if (tab == 2 && recordSelection != null) recordSelection = null
                            else onBack()
                        },
                    )
                },
                actions = {
                    KiyoriTopBarActions {
                        KiyoriTopBarIconButton(onClick = { showHudDialog = true }) {
                            Icon(
                                Icons.Outlined.PictureInPictureAlt,
                                contentDescription = "悬浮窗设置",
                                tint = if (state.overlay) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        KiyoriTopBarIconButton(onClick = { monitor.pauseOrResume() }) {
                            Icon(
                                if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                contentDescription = if (state.paused) "继续采样" else "暂停采样",
                            )
                        }
                        KiyoriTopBarIconButton(onClick = { showAccessDialog = true }) {
                            Icon(
                                Icons.Outlined.Tune,
                                contentDescription = "权限与采样设置",
                                tint = if (state.config.access == MonitorAccess.PRIVILEGED) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            // 统一晨雾玻璃分段胶囊标签栏
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                KiyoriSegmentedPill(
                    options = tabs.mapIndexed { index, (title, _) ->
                        KiyoriSegmentedOption(value = index, label = title)
                    },
                    selectedValue = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 精炼常驻控制条（前三个监控标签页共用，彻底告别每页重复大表单）
            if (tab in 0..2) {
                MonitorCommandRibbon(
                    state = state,
                    onToggleRecording = {
                        if (state.recording) {
                            PerformanceMonitorService.stopRecording(context)
                        } else {
                            PerformanceMonitorService.startRecording(context)
                        }
                    },
                    onToggleOverlay = {
                        if (state.overlay) {
                            PerformanceMonitorService.hideOverlay(context)
                        } else if (Settings.canDrawOverlays(context)) {
                            PerformanceMonitorService.showOverlay(context)
                        } else {
                            showHudDialog = true
                        }
                    },
                    onOpenAccess = { showAccessDialog = true },
                    onOpenInterval = { showIntervalDialog = true },
                )
            }

            // 明确的错误横幅（可重试、可关闭，绝不静默掩盖）
            AnimatedVisibility(
                visible = state.error != null,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                state.error?.let { error ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { monitor.retry() }) { Text("重试") }
                            TextButton(onClick = { monitor.dismissError() }) { Text("关闭") }
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = tab,
                transitionSpec = { KiyoriMotion.sharedHorizontalTransition(targetState >= initialState, reducedMotion) },
                label = "performanceTabContent",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { activeTab ->
                when (activeTab) {
                    0 -> MonitorOverviewTab(
                        state = state,
                        onOpenAccessDialog = { showAccessDialog = true },
                    )
                    1 -> MonitorAppGameTab(
                        monitor = monitor,
                        state = state,
                        onOpenAccessDialog = { showAccessDialog = true },
                    )
                    2 -> MonitorRecordsTab(
                        monitor = monitor,
                        state = state,
                        selected = recordSelection,
                        onSelect = { recordSelection = it },
                    )
                    else -> RuntimePerformanceScreen()
                }
            }
        }
    }

    if (showHudDialog) {
        PerformanceHudStudioDialog(
            monitor = monitor,
            state = state,
            onDismiss = { showHudDialog = false },
            onToggleOverlay = { enable ->
                if (enable) {
                    if (Settings.canDrawOverlays(context)) {
                        PerformanceMonitorService.showOverlay(context)
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                        )
                    }
                } else {
                    PerformanceMonitorService.hideOverlay(context)
                }
            },
        )
    }

    if (showAccessDialog) {
        PerformanceAccessSettingsDialog(
            monitor = monitor,
            state = state,
            onDismiss = { showAccessDialog = false },
        )
    }

    if (showIntervalDialog) {
        SamplingIntervalDialog(
            currentMs = state.config.intervalMs,
            locked = state.recording,
            onSelect = { interval ->
                showIntervalDialog = false
                monitor.configure(state.config.copy(intervalMs = interval))
            },
            onDismiss = { showIntervalDialog = false },
        )
    }
}

/**
 * 紧凑常驻工作台控制带：一屏直达记录开关、悬浮窗、权限模式与采样周期。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitorCommandRibbon(
    state: MonitorState,
    onToggleRecording: () -> Unit,
    onToggleOverlay: () -> Unit,
    onOpenAccess: () -> Unit,
    onOpenInterval: () -> Unit,
) {
    val red = performanceToneColors(KiyoriSemanticTone.RED)
    val green = performanceToneColors(KiyoriSemanticTone.GREEN)
    val intervalLabel = when (state.config.intervalMs) {
        500L -> "0.5s"
        else -> "${state.config.intervalMs / 1000}s"
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onToggleRecording,
                    shape = KiyoriUiShapes.control,
                    colors = if (state.recording) {
                        ButtonDefaults.buttonColors(
                            containerColor = red.icon,
                            contentColor = MaterialTheme.colorScheme.surface,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Icon(
                        if (state.recording) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.recording) "结束 (${state.recordSamples}/${PerformanceRecords.MAX_SAMPLES})" else "开始记录",
                        maxLines = 1,
                    )
                }

                Spacer(Modifier.weight(1f))

                // 快捷悬浮窗切换胶囊
                RibbonChip(
                    label = if (state.overlay) "悬浮窗开" else "悬浮窗",
                    icon = Icons.Outlined.PictureInPictureAlt,
                    active = state.overlay,
                    activeContainer = green.container,
                    activeContent = green.icon,
                    onClick = onToggleOverlay,
                )

                // 快捷权限模式切换
                RibbonChip(
                    label = if (state.config.access == MonitorAccess.PRIVILEGED) "特权" else "普通",
                    icon = Icons.Outlined.Security,
                    active = state.config.access == MonitorAccess.PRIVILEGED,
                    activeContainer = MaterialTheme.colorScheme.primaryContainer,
                    activeContent = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = onOpenAccess,
                )

                // 快捷采样频率
                RibbonChip(
                    label = intervalLabel,
                    icon = Icons.Outlined.Timer,
                    active = false,
                    activeContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
                    activeContent = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onOpenInterval,
                )
            }
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun RibbonChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    activeContainer: androidx.compose.ui.graphics.Color,
    activeContent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(
        shape = KiyoriUiShapes.control,
        color = if (active) activeContainer else mistColors.sunkenFill,
        contentColor = if (active) activeContent else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            KiyoriSurfaceTokens.outlineWidth,
            if (active) activeContent.copy(alpha = 0.35f) else mistColors.cardHairline,
        ),
        modifier = Modifier
            .clip(KiyoriUiShapes.control)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * Scene 风格悬浮监控窗定制工坊：实时预览三种 HUD 样式、不透明度、指标项与触摸穿透锁。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceHudStudioDialog(
    monitor: PerformanceMonitor,
    state: MonitorState,
    onDismiss: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val hasPermission = remember(state.overlay) { Settings.canDrawOverlays(context) }
    val cfg = state.overlayConfig

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("悬浮监控窗工坊", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 顶部开关与权限状态
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (state.overlay) "悬浮窗正在显示" else "开启悬浮监控窗",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (hasPermission) "无需先开始记录，可随时在游戏/应用上层实时查看与一键录制"
                                else "尚未授予系统悬浮窗权限，点击开关将跳转系统授权页",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        KiyoriSwitch(
                            checked = state.overlay,
                            onCheckedChange = { onToggleOverlay(it) },
                        )
                    }
                }

                // 实时效果预览盒
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("实时样式预览", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.control)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PerformanceHudCardPreview(state = state, config = cfg)
                    }
                }

                // 三档样式选择
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("外观模式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            OverlayStyle.MINI_BAR to "极简条",
                            OverlayStyle.COMPACT_CARD to "精简卡片",
                            OverlayStyle.FULL_HUD to "专业仪表盘",
                        ).forEach { (style, label) ->
                            KiyoriCapsuleChip(
                                label = label,
                                selected = cfg.style == style,
                                onClick = { monitor.updateOverlayConfig(cfg.copy(style = style)) },
                                compact = true,
                            )
                        }
                    }
                }

                // 不透明度滑块
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("背景不透明度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "${(cfg.opacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                    KiyoriSlider(
                        value = cfg.opacity,
                        onValueChange = { monitor.updateOverlayConfig(cfg.copy(opacity = it.coerceIn(0.45f, 1.0f))) },
                        valueRange = 0.45f..1.0f,
                    )
                }

                // 指标显示开关
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("显示指标项", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        KiyoriCapsuleChip(
                            label = "FPS",
                            selected = cfg.showFps,
                            onClick = { monitor.updateOverlayConfig(cfg.copy(showFps = !cfg.showFps)) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = "CPU",
                            selected = cfg.showCpu,
                            onClick = { monitor.updateOverlayConfig(cfg.copy(showCpu = !cfg.showCpu)) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = "GPU",
                            selected = cfg.showGpu,
                            onClick = { monitor.updateOverlayConfig(cfg.copy(showGpu = !cfg.showGpu)) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = "内存",
                            selected = cfg.showMemory,
                            onClick = { monitor.updateOverlayConfig(cfg.copy(showMemory = !cfg.showMemory)) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = "温度功耗",
                            selected = cfg.showTempPower,
                            onClick = { monitor.updateOverlayConfig(cfg.copy(showTempPower = !cfg.showTempPower)) },
                            compact = true,
                        )
                    }
                }

                // 行为开关（边缘吸附 + 防误触穿透锁定）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("拖动后自动吸附屏幕边缘", style = MaterialTheme.typography.bodyMedium)
                        Text("保持游戏操作视野整洁", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    KiyoriSwitch(
                        checked = cfg.snapToEdge,
                        onCheckedChange = { monitor.updateOverlayConfig(cfg.copy(snapToEdge = it)) },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, null, Modifier.size(15.dp))
                            Text("锁定位置（触摸穿透）", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("游戏防误触；可随时在通知栏或此处解锁", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    KiyoriSwitch(
                        checked = cfg.locked,
                        onCheckedChange = { monitor.updateOverlayConfig(cfg.copy(locked = it)) },
                    )
                }
            }
        },
        confirmButton = { KiyoriDialogConfirmButton("完成", onClick = onDismiss) },
    )
}

/**
 * 权限模式与 Shizuku / Root 实时授权诊断对话框。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceAccessSettingsDialog(
    monitor: PerformanceMonitor,
    state: MonitorState,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val hasRoot by RootAuthorizer.hasRootAccess.collectAsStateWithLifecycle()
    val isRooted by RootAuthorizer.isRooted.collectAsStateWithLifecycle()
    var shizukuRunning by remember { mutableStateOf(runCatching { ShizukuAuthorizer.isShizukuServiceRunning() }.getOrDefault(false)) }
    var shizukuGranted by remember { mutableStateOf(runCatching { ShizukuAuthorizer.hasShizukuPermission() }.getOrDefault(false)) }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("采集权限与通道", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("选择采集模式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KiyoriCapsuleChip(
                        label = "普通沙箱读取",
                        selected = state.config.access == MonitorAccess.BASIC,
                        enabled = !state.recording,
                        onClick = { monitor.configure(MonitorConfig(intervalMs = state.config.intervalMs)) },
                        compact = true,
                    )
                    KiyoriCapsuleChip(
                        label = "Shizuku / Root 特权",
                        selected = state.config.access == MonitorAccess.PRIVILEGED,
                        enabled = !state.recording,
                        onClick = { monitor.configure(state.config.copy(access = MonitorAccess.PRIVILEGED)) },
                        compact = true,
                    )
                }

                if (state.recording) {
                    Text(
                        text = "当前正在记录，请先结束记录再切换采集权限模式。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // 实时通道状态卡
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Kiyori 宿主特权状态", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Shizuku 服务", style = MaterialTheme.typography.bodySmall)
                            val tone = if (shizukuGranted) performanceToneColors(KiyoriSemanticTone.GREEN)
                            else if (shizukuRunning) performanceToneColors(KiyoriSemanticTone.ORANGE)
                            else performanceToneColors(KiyoriSemanticTone.RED)
                            KiyoriStatusBadge(
                                label = when {
                                    shizukuGranted -> "已授权可用"
                                    shizukuRunning -> "运行中 · 未授权"
                                    else -> "未启动"
                                },
                                containerColor = tone.container,
                                contentColor = tone.icon,
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Root (su) 权限", style = MaterialTheme.typography.bodySmall)
                            val tone = if (hasRoot) performanceToneColors(KiyoriSemanticTone.GREEN)
                            else if (isRooted) performanceToneColors(KiyoriSemanticTone.ORANGE)
                            else performanceToneColors(KiyoriSemanticTone.BLUE)
                            KiyoriStatusBadge(
                                label = when {
                                    hasRoot -> "已授权可用"
                                    isRooted -> "已检测 · 未授权"
                                    else -> "未检测"
                                },
                                containerColor = tone.container,
                                contentColor = tone.icon,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    ShizukuAuthorizer.requestShizukuPermission { granted ->
                                        shizukuRunning = runCatching { ShizukuAuthorizer.isShizukuServiceRunning() }.getOrDefault(false)
                                        shizukuGranted = granted
                                        if (granted) {
                                            if (!state.recording && state.config.access != MonitorAccess.PRIVILEGED) {
                                                monitor.configure(state.config.copy(access = MonitorAccess.PRIVILEGED))
                                            } else {
                                                monitor.retry()
                                            }
                                        } else {
                                            monitor.reportError("Shizuku 未授权：请先启动 Shizuku 服务后再授权")
                                        }
                                    }
                                },
                                shape = KiyoriUiShapes.control,
                            ) { Text("授权 Shizuku") }

                            OutlinedButton(
                                onClick = {
                                    RootAuthorizer.requestRootPermission(context) { granted ->
                                        if (granted) {
                                            if (!state.recording && state.config.access != MonitorAccess.PRIVILEGED) {
                                                monitor.configure(state.config.copy(access = MonitorAccess.PRIVILEGED))
                                            } else {
                                                monitor.retry()
                                            }
                                        } else {
                                            monitor.reportError("Root 未授权：请在 Root 管理器中允许 Kiyori")
                                        }
                                    }
                                },
                                shape = KiyoriUiShapes.control,
                            ) { Text("授权 Root") }
                        }
                    }
                }

                Text(
                    text = "说明：所有特权采集均为严格只读，复用 Kiyori 既有 AndroidShellExecutor 通道，不执行任何 CPU 调频、温控修改或系统写入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { KiyoriDialogConfirmButton("完成", onClick = onDismiss) },
    )
}

@Composable
private fun SamplingIntervalDialog(
    currentMs: Long,
    locked: Boolean,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        500L to ("0.5 秒（高频电竞模式）" to "适合高帧率游戏短时测试，有效防止 127 帧环形缓冲溢出"),
        1_000L to ("1 秒（标准推荐）" to "平衡采样精度与采集开销，适合日常与应用排查"),
        2_000L to ("2 秒（均衡持久）" to "适合中长时游戏发热与降频曲线监测"),
        5_000L to ("5 秒（极低开销长测）" to "适合数小时续航与后台温功耗监测（最长 5 小时）"),
    )
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("采样间隔设置", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (locked) {
                    Text("正在记录期间无法更改采样间隔，请先结束当前记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                options.forEach { (ms, desc) ->
                    val selected = ms == currentMs
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            KiyoriSurfaceTokens.outlineWidth,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.control)
                            .clickable(enabled = !locked) { onSelect(ms) },
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = desc.first,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = desc.second,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { KiyoriDialogDismissButton("关闭", onClick = onDismiss) },
    )
}
