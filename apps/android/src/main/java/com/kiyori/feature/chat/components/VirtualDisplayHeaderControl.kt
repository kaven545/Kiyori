package com.kiyori.feature.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStatus
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.ManagedVirtualDisplay
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.runtime.tools.system.ShizukuAuthorizer
import com.kiyori.ui.components.KiyoriModalBottomDrawer

/**
 * AI 对话顶栏第二行「子智能体」图标左侧的「AI 控屏 · 小窗管理」总控胶囊：
 * - 0 个存活虚拟屏：展示 32dp 轻盈线框图标，随时可点开查看状态、历史或新建小窗；
 * - >= 1 个存活虚拟屏（无论前台、收起或待命）：亮起柔和靛蓝胶囊并展示实时数量角标，
 *   有 AI 任务运行时附脉冲指示点，彻底消灭隐藏/孤儿虚拟屏。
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
    val colors = MaterialTheme.colorScheme
    val desc = if (count == 0) "AI 控屏小窗管理" else "AI 控屏小窗管理，当前 $count 个活跃虚拟屏"

    if (count == 0) {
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
    } else {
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
            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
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

    if (drawerOpen) {
        VirtualDisplayManagerDrawer(
            onDismiss = { drawerOpen = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VirtualDisplayManagerDrawer(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val displays by VirtualDisplayRegistry.displays.collectAsState()
    val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
    val historyStore = remember(context) { PhoneAutomationTaskLogStore.getInstance(context) }
    val recentRecords by historyStore.records.collectAsState()

    var statusNotice by remember { mutableStateOf<String?>(null) }
    var openingBlank by remember { mutableStateOf(false) }

    val shizukuReady = remember {
        val s = ShizukuAuthorizer.getStatusSnapshot()
        s.serviceRunning && s.binderAlive && s.permissionGranted
    }
    val rootReady = remember { RootAuthorizer.hasRootAccess.value }
    val a11yReady = remember { UIHierarchyManager.isServiceConnected() }

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.66f,
    ) { dismissDrawer ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 抽屉顶栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI 控屏 · 小窗管理",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = "已开启 ${displays.size}/${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS} 个独立虚拟屏 · 收起闲置 5 分钟自动回收",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (displays.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = {
                            VirtualDisplayRegistry.destroyAllDisplays(context)
                            statusNotice = "已关闭并销毁全部虚拟屏"
                        },
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                        ),
                    ) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("全部销毁", style = MaterialTheme.typography.labelMedium)
                    }
                }
                TextButton(onClick = dismissDrawer) {
                    Text("关闭")
                }
            }

            // 能力通道状态条
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CapabilityPill(
                    label = if (shizukuReady || rootReady) "小窗接管：就绪" else "小窗接管：需 Shizuku/Root",
                    ready = shizukuReady || rootReady,
                )
                CapabilityPill(
                    label = if (a11yReady) "主屏接管：无障碍已连接" else "主屏接管：未连接无障碍",
                    ready = a11yReady,
                )
            }

            statusNotice?.let { msg ->
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = colors.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.outlineVariant)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (displays.isEmpty()) {
                    item(key = "empty_displays") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = colors.surfaceContainerLow,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "当前没有运行中的虚拟屏小窗",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurface,
                                )
                                Text(
                                    text = "在对话中让 AI 使用小窗接管打开应用时，小窗会统一收纳在这里，随时切换、移回主屏或彻底销毁。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                                FilledTonalButton(
                                    onClick = {
                                        if (!openingBlank) {
                                            openingBlank = true
                                            statusNotice = "正在创建空白小窗…"
                                            VirtualDisplayRegistry.openBlankVirtualDisplay(context) { ok, msg ->
                                                openingBlank = false
                                                statusNotice = msg
                                                if (ok) dismissDrawer()
                                            }
                                        }
                                    },
                                    enabled = !openingBlank && (shizukuReady || rootReady),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    if (openingBlank) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("创建中…")
                                    } else {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("打开空白小窗")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(displays, key = { "${it.agentId}_${it.displayId}" }) { display ->
                        val activeSnap = display.activeRunId?.let { sessions[it] }
                        ManagedVirtualDisplayItemCard(
                            display = display,
                            isRunningAi = activeSnap?.isActive == true && activeSnap.controlState == ControlState.AI,
                            isHumanTakeOver = activeSnap?.isActive == true && activeSnap.controlState == ControlState.HUMAN,
                            onToggleShow = {
                                if (display.isFocusedFloating && !display.isDocked) {
                                    VirtualDisplayRegistry.dockDisplay(context, display.agentId)
                                    statusNotice = "已收起「${display.displayTitle}」，编码器已暂停省电"
                                } else {
                                    VirtualDisplayRegistry.focusFloatingDisplay(context, display.agentId)
                                    dismissDrawer()
                                }
                            },
                            onMoveToMain = {
                                VirtualDisplayRegistry.moveDisplayToMainAndDestroy(context, display.agentId) { _, msg ->
                                    statusNotice = msg
                                }
                            },
                            onStopTask = {
                                display.activeRunId?.let { rid ->
                                    PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
                                    statusNotice = "已停止「${display.displayTitle}」的 AI 任务"
                                }
                            },
                            onDestroy = {
                                VirtualDisplayRegistry.destroyDisplay(context, display.agentId)
                                statusNotice = "已销毁小窗 #${display.displayId}"
                            },
                        )
                    }

                    if (displays.size < VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS && (shizukuReady || rootReady)) {
                        item(key = "add_blank_btn") {
                            TextButton(
                                onClick = {
                                    if (!openingBlank) {
                                        openingBlank = true
                                        VirtualDisplayRegistry.openBlankVirtualDisplay(context) { ok, msg ->
                                            openingBlank = false
                                            statusNotice = msg
                                            if (ok) dismissDrawer()
                                        }
                                    }
                                },
                                enabled = !openingBlank,
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("新建空白小窗 (${displays.size}/${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS})")
                            }
                        }
                    }
                }

                // 最近控屏记录（精简只读）
                if (recentRecords.isNotEmpty()) {
                    item(key = "recent_header") {
                        Text(
                            text = "最近控屏记录",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(recentRecords.take(5), key = { it.id }) { rec ->
                        val modeLabel = if (rec.displayKind == "hosted") "小窗接管" else "主屏接管"
                        val statusLabel = when (rec.status) {
                            PhoneAutomationTaskStatus.VERIFIED -> "已完成"
                            PhoneAutomationTaskStatus.CANCELLED -> "已停止"
                            PhoneAutomationTaskStatus.FAILED -> "失败"
                            PhoneAutomationTaskStatus.RUNNING -> "进行中"
                            else -> "未确认"
                        }
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rec.intent,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "$modeLabel · ${rec.targetApp ?: "当前应用"} · ${rec.executedSteps}/${rec.maxSteps} 步",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = KiyoriUiShapes.pill,
                                    color = if (rec.status == PhoneAutomationTaskStatus.VERIFIED) {
                                        colors.primaryContainer
                                    } else {
                                        colors.surfaceContainerHighest
                                    },
                                ) {
                                    Text(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (rec.status == PhoneAutomationTaskStatus.VERIFIED) {
                                            colors.onPrimaryContainer
                                        } else {
                                            colors.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManagedVirtualDisplayItemCard(
    display: ManagedVirtualDisplay,
    isRunningAi: Boolean,
    isHumanTakeOver: Boolean,
    onToggleShow: () -> Unit,
    onMoveToMain: () -> Unit,
    onStopTask: () -> Unit,
    onDestroy: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val statusText = when {
        isRunningAi -> "AI 执行中"
        isHumanTakeOver -> "由你接管"
        display.isDocked -> "已收起·待命"
        display.lastOutcomeSuccess == true -> "已完成·待命"
        display.lastOutcomeSuccess == false -> "待命查看"
        else -> "显示中"
    }
    val statusBg = when {
        isRunningAi -> colors.primaryContainer
        isHumanTakeOver -> colors.tertiaryContainer
        else -> colors.secondaryContainer
    }
    val statusFg = when {
        isRunningAi -> colors.onPrimaryContainer
        isHumanTakeOver -> colors.onTertiaryContainer
        else -> colors.onSecondaryContainer
    }

    Surface(
        shape = KiyoriUiShapes.card,
        color = colors.surfaceContainerLow,
        border = BorderStroke(
            width = if (display.isFocusedFloating && !display.isDocked) 1.2.dp else 1.dp,
            color = if (display.isFocusedFloating && !display.isDocked) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant,
        ),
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
                Icon(
                    imageVector = Icons.Filled.Smartphone,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = display.displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "小窗 #${display.displayId} · ${display.agentId}${if (display.supportsSemanticTree) " · 语义" else ""}",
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
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            if (!display.lastOutcomeSummary.isNullOrBlank() && !isRunningAi) {
                Text(
                    text = display.lastOutcomeSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val isVisibleNow = display.isFocusedFloating && !display.isDocked
                FilledTonalButton(
                    onClick = onToggleShow,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = if (isVisibleNow) Icons.Filled.VisibilityOff else Icons.Filled.PictureInPictureAlt,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isVisibleNow) "收起" else "显示小窗", style = MaterialTheme.typography.labelMedium)
                }

                FilledTonalButton(
                    onClick = onMoveToMain,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("移回主屏", style = MaterialTheme.typography.labelMedium)
                }

                if (display.isBusy) {
                    FilledTonalButton(
                        onClick = onStopTask,
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("停止", style = MaterialTheme.typography.labelMedium)
                    }
                }

                FilledTonalButton(
                    onClick = onDestroy,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ),
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("销毁", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun CapabilityPill(label: String, ready: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = KiyoriUiShapes.pill,
        color = if (ready) colors.primaryContainer.copy(alpha = 0.7f) else colors.surfaceContainerHighest,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (ready) colors.onPrimaryContainer else colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
