package com.kiyori.integration.ai.onboarding

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriFolderIcon

/** 两个入口投影同一系统快照；概览不把待处理数量或用户选择当成已授权。 */
@Composable
internal fun KiyoriPermissionSummaryCard(
    snapshot: KiyoriPermissionSnapshot,
    modifier: Modifier = Modifier,
    refreshing: Boolean = false,
    onMetricClick: ((Int) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val summary = summarizeKiyoriPermissions(snapshot)
    val totalConfigurable = (summary.readyCount + summary.actionRequiredCount).coerceAtLeast(1)
    val progressFraction = (summary.readyCount.toFloat() / totalConfigurable.toFloat()).coerceIn(0f, 1f)
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val orangeColors = KiyoriSemanticTone.ORANGE.resolveColors()
    val blueColors = KiyoriSemanticTone.BLUE.resolveColors()
    val settingsColors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, settingsColors.divider.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = greenColors.container,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        KiyoriFolderIcon(
                            Icons.Default.VerifiedUser,
                            null,
                            Modifier.size(21.dp),
                            tint = greenColors.icon,
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "权限，由你决定",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "按功能按需开启，已授权项可随时在系统设置调整",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(shape = KiyoriUiShapes.small, color = greenColors.container) {
                    Text(
                        "${(progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = greenColors.icon,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
                color = greenColors.icon,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            val metrics = listOf(
                Triple("已授权", summary.readyCount, greenColors.icon),
                Triple(
                    "待开启",
                    summary.actionRequiredCount,
                    if (summary.actionRequiredCount > 0) orangeColors.icon else MaterialTheme.colorScheme.onSurface,
                ),
                Triple("使用时确认", summary.onDemandCount, blueColors.icon),
            )
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // 大字体改成纵向统计，避免为了保留三列而截断状态说明。
                if (maxWidth < 280.dp || fontScale > 1.3f) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        metrics.forEachIndexed { index, (label, value, tint) ->
                            PermissionMetric(
                                label = label,
                                value = value,
                                valueColor = tint,
                                onClick = onMetricClick?.let { cb -> { cb(index) } },
                            )
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        metrics.forEachIndexed { index, (label, value, tint) ->
                            PermissionMetric(
                                label = label,
                                value = value,
                                valueColor = tint,
                                modifier = Modifier.weight(1f),
                                onClick = onMetricClick?.let { cb -> { cb(index) } },
                            )
                        }
                    }
                }
            }
            if (summary.notApplicableCount > 0) {
                Text(
                    "另有 ${summary.notApplicableCount} 项在当前 Android 版本中无需单独授权。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (refreshing) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(KiyoriUiShapes.pill),
                )
                Text(
                    "正在实时检测设备权限与 Root / Shizuku 状态…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            content()
        }
    }
}

@Composable
private fun PermissionMetric(
    label: String,
    value: Int,
    valueColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(KiyoriUiShapes.control).clickable(onClick = onClick) else Modifier),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = valueColor,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 选择是本次授权意图，状态是系统事实。选择模式只提供 checkbox，管理模式只提供动作按钮。 */
@Composable
internal fun KiyoriPermissionItem(
    permissionId: KiyoriPermissionId,
    status: KiyoriPermissionStatus,
    enabled: Boolean,
    onClick: () -> Unit,
    selected: Boolean? = null,
    active: Boolean = false,
    onManageRuntime: (() -> Unit)? = null,
    showDivider: Boolean = false,
) {
    val context = LocalContext.current
    val metadata = kiyoriPermissionMetadata(permissionId)
    val selectable = status in listOf(
        KiyoriPermissionStatus.PARTIAL,
        KiyoriPermissionStatus.NOT_GRANTED,
        KiyoriPermissionStatus.REQUIRES_SETUP,
    )
    val statusColors = kiyoriPermissionStatusTone(status).resolveColors()
    val actionKind = resolveKiyoriPermissionAction(permissionId, status)
    val actionLabel = kiyoriPermissionActionLabel(actionKind, status)
    val settingsColors = LocalKiyoriSettingsColors.current
    val itemModifier = if (selected != null && selectable) {
        Modifier.toggleable(
            value = selected,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = { onClick() },
        )
    } else Modifier

    val containerColor = if (selected == true && selectable) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        Color.Transparent
    }

    Surface(
        modifier = itemModifier.fillMaxWidth(),
        color = containerColor,
    ) {
        Column(Modifier.fillMaxWidth()) {
            val statusText = if (selected == true && selectable) {
                if (status == KiyoriPermissionStatus.PARTIAL) "已选 · 待补充" else "已选 · 待授权"
            } else if (permissionId == KiyoriPermissionId.REMOVE_RESTRICTED_SETTINGS &&
                status == KiyoriPermissionStatus.ON_DEMAND
            ) {
                "遇拦截时处理"
            } else {
                kiyoriPermissionStatusLabel(status)
            }
            val statusPillContainer = if (selected == true && selectable) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            } else {
                statusColors.container
            }
            val statusPillContent = if (selected == true && selectable) {
                MaterialTheme.colorScheme.primary
            } else {
                statusColors.icon
            }
            val details: @Composable () -> Unit = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = metadata.tone.resolveColors().container,
                        modifier = Modifier.padding(top = 2.dp).size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            KiyoriFolderIcon(
                                metadata.icon,
                                null,
                                Modifier.size(19.dp),
                                tint = metadata.tone.resolveColors().icon,
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                metadata.title(context),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = statusPillContainer,
                            ) {
                                Text(
                                    statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = statusPillContent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            metadata.description(context),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val isPrimaryGrantAction = status != KiyoriPermissionStatus.GRANTED &&
                actionKind != KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS &&
                actionKind != KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS
            val controls: @Composable () -> Unit = {
                if (selected != null && selectable) {
                    Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
                } else if (selected == null && actionLabel != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (isPrimaryGrantAction) {
                            FilledTonalButton(
                                onClick = onClick,
                                enabled = enabled && !active,
                                shape = KiyoriUiShapes.control,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 36.dp),
                            ) {
                                Text(
                                    if (active) "处理中…" else actionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        } else {
                            TextButton(
                                onClick = onClick,
                                enabled = enabled && !active,
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Text(
                                    if (active) "处理中…" else actionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        if (onManageRuntime != null && actionKind == KiyoriPermissionActionKind.REQUEST_RUNTIME) {
                            IconButton(onClick = onManageRuntime, enabled = enabled && !active) {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "打开系统应用设置",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                // 普通字号复用设置行密度；窄屏/大字体把管理动作放下方，正文始终完整。
                if (selected == null && (maxWidth < 280.dp || fontScale > 1.3f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        details()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { controls() }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) { details() }
                        Column(Modifier.widthIn(max = 152.dp)) { controls() }
                    }
                }
            }
            if (showDivider) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 64.dp, end = 16.dp),
                    thickness = 0.6.dp,
                    color = settingsColors.divider.copy(alpha = 0.7f),
                )
            }
        }
    }
}

/** 首启与设置仅共享展示状态；授权事实和动作继续由原有 owner 提供。 */
@Composable
internal fun KiyoriPermissionDisclosure(
    group: KiyoriPermissionGroupSpec,
    modifier: Modifier = Modifier,
    selectedCount: Int = 0,
    autoExpandWhenSelected: Boolean = true,
    snapshot: KiyoriPermissionSnapshot? = null,
    defaultExpanded: Boolean? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(group.id.name) {
        mutableStateOf((defaultExpanded ?: group.initiallyExpanded) || (autoExpandWhenSelected && selectedCount > 0))
    }
    val reducedMotion = rememberKiyoriReducedMotion()
    val angle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "permissionDisclosure",
    )
    val applicableIds = snapshot?.let { snap ->
        group.permissionIds.filter { snap.status(it) != KiyoriPermissionStatus.NOT_APPLICABLE }
    } ?: group.permissionIds
    val grantedInGroup = snapshot?.let { snap ->
        applicableIds.count { snap.status(it) == KiyoriPermissionStatus.GRANTED }
    }
    val allGranted = grantedInGroup != null && grantedInGroup == applicableIds.size && applicableIds.isNotEmpty()
    val badgeTone = when {
        selectedCount > 0 -> KiyoriSemanticTone.BLUE
        allGranted -> KiyoriSemanticTone.GREEN
        else -> KiyoriSemanticTone.BLUE
    }
    val badgeColors = badgeTone.resolveColors()
    val settingsColors = LocalKiyoriSettingsColors.current

    Surface(
        modifier = modifier.fillMaxWidth().animateContentSize(
            animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        ),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, settingsColors.divider.copy(alpha = 0.7f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .semantics {
                        heading()
                        stateDescription = buildString {
                            append(if (expanded) "已展开" else "已折叠")
                            append("，${applicableIds.size} 项")
                            grantedInGroup?.let { append("，已授权 $it 项") }
                            snapshot?.let { append("，${group.permissionIds.count(it::canSelect)} 项可选") }
                            if (selectedCount > 0) append("，已选 $selectedCount 项")
                        }
                    }
                    .clickable(role = Role.Button, onClickLabel = if (expanded) "折叠分组" else "展开分组") {
                        expanded = !expanded
                    }
                    .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            group.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val countLabel = when {
                            selectedCount > 0 -> "已选 $selectedCount / ${applicableIds.size}"
                            grantedInGroup != null -> "$grantedInGroup/${applicableIds.size} 已授权"
                            else -> "${group.permissionIds.size} 项"
                        }
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = if (selectedCount > 0 || allGranted) badgeColors.container
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                countLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (selectedCount > 0 || allGranted) badgeColors.icon
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        group.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp).rotate(angle),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = settingsColors.divider.copy(alpha = 0.7f),
                )
                content()
            }
        }
    }
}

@Composable
internal fun KiyoriPermissionScopeNote(modifier: Modifier = Modifier) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, settingsColors.divider.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    "关于权限边界与撤销",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                "• 系统声明权限：联网、网络状态、前台服务与唤醒锁由 Android 自动管理，无需手动逐项开启。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "• 按次与场景确认：照片、文档可通过系统选择器单次授权，屏幕捕获每次由系统弹窗确认；网站权限与 AI 工具执行均独立授权。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "• 随时修改与撤销：拒绝可选权限不影响进入应用。撤销已授予权限请前往 Android 系统应用设置，或在 Shizuku / Magisk / KernelSU / APatch 管理器中操作。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
