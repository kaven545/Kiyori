package com.kiyori.integration.ai.onboarding

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors

/** 两个入口投影同一系统快照；概览不把待处理数量或用户选择当成已授权。 */
@Composable
internal fun KiyoriPermissionSummaryCard(
    snapshot: KiyoriPermissionSnapshot,
    modifier: Modifier = Modifier,
    refreshing: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val summary = summarizeKiyoriPermissions(snapshot)
    val totalConfigurable = (summary.readyCount + summary.actionRequiredCount).coerceAtLeast(1)
    val progressFraction = (summary.readyCount.toFloat() / totalConfigurable.toFloat()).coerceIn(0f, 1f)
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    val orangeColors = KiyoriSemanticTone.ORANGE.resolveColors()
    Surface(modifier = modifier.fillMaxWidth(), shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("权限，由你决定", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
                Surface(shape = KiyoriUiShapes.small, color = greenColors.container) {
                    Text(
                        "${(progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = greenColors.icon,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Text("按功能开启，无需全部授权。已开启的权限也可随时调整。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
                color = greenColors.icon,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            val metrics = listOf(
                Triple("已授权", summary.readyCount, greenColors.icon),
                Triple("可选开启", summary.actionRequiredCount, if (summary.actionRequiredCount > 0) orangeColors.icon else MaterialTheme.colorScheme.onSurface),
                Triple("使用时确认", summary.onDemandCount, MaterialTheme.colorScheme.primary),
            )
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // 大字体改成纵向统计，避免为了保留三列而截断状态说明。
                if (maxWidth < 280.dp || fontScale > 1.3f) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        metrics.forEach { (label, value, tint) -> PermissionMetric(label, value, tint) }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        metrics.forEach { (label, value, tint) -> PermissionMetric(label, value, tint, Modifier.weight(1f)) }
                    }
                }
            }
            if (summary.notApplicableCount > 0) {
                Text("另有 ${summary.notApplicableCount} 项在当前系统无需单独授权。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (refreshing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在更新系统权限状态…", style = MaterialTheme.typography.bodySmall)
            }
            content()
        }
    }
}

@Composable
private fun PermissionMetric(label: String, value: Int, valueColor: Color, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
) {
    val context = LocalContext.current
    val metadata = kiyoriPermissionMetadata(permissionId)
    val selectable = status in listOf(KiyoriPermissionStatus.PARTIAL,
        KiyoriPermissionStatus.NOT_GRANTED, KiyoriPermissionStatus.REQUIRES_SETUP)
    val statusColors = kiyoriPermissionStatusTone(status).resolveColors()
    val actionLabel = kiyoriPermissionActionLabel(resolveKiyoriPermissionAction(permissionId, status), status)
    val itemModifier = if (selected != null && selectable) {
        Modifier.toggleable(value = selected, enabled = enabled, role = Role.Checkbox,
            onValueChange = { onClick() })
    } else Modifier
    Surface(modifier = itemModifier.fillMaxWidth(), shape = KiyoriUiShapes.card,
        color = if (selected == true && selectable) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface) {
        val statusText = if (selected == true && selectable) {
            if (status == KiyoriPermissionStatus.PARTIAL) "已选 · 等待补充授权" else "已选 · 尚未授权"
        } else if (permissionId == KiyoriPermissionId.REMOVE_RESTRICTED_SETTINGS &&
            status == KiyoriPermissionStatus.ON_DEMAND
        ) {
            "遇到拦截时处理"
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = metadata.tone.resolveColors().container,
                    modifier = Modifier.padding(top = 2.dp).size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        com.kiyori.ui.components.KiyoriFolderIcon(
                            metadata.icon,
                            null,
                            Modifier.size(20.dp),
                            tint = metadata.tone.resolveColors().icon,
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            metadata.title(context),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false),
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
                    Text(metadata.description(context), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val actionKind = resolveKiyoriPermissionAction(permissionId, status)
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
                            Text(if (active) "处理中…" else actionLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    } else {
                        TextButton(
                            onClick = onClick,
                            enabled = enabled && !active,
                            modifier = Modifier.heightIn(min = 40.dp),
                        ) {
                            Text(if (active) "处理中…" else actionLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (onManageRuntime != null && actionKind == KiyoriPermissionActionKind.REQUEST_RUNTIME) {
                        IconButton(onClick = onManageRuntime, enabled = enabled && !active) {
                            Icon(Icons.Outlined.Settings, contentDescription = "系统管理",
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            // 普通字号复用设置行密度；窄屏/大字体把管理动作放下方，正文始终完整。
            if (selected == null && (maxWidth < 280.dp || fontScale > 1.3f)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    details()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { controls() }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { details() }
                    Column(Modifier.widthIn(max = 148.dp)) { controls() }
                }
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
    val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "permissionDisclosure")
    val applicableIds = snapshot?.let { snap ->
        group.permissionIds.filter { snap.status(it) != KiyoriPermissionStatus.NOT_APPLICABLE }
    } ?: group.permissionIds
    val grantedInGroup = snapshot?.let { snap ->
        applicableIds.count { snap.status(it) == KiyoriPermissionStatus.GRANTED }
    }
    Column(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics {
                heading()
                stateDescription = buildString {
                    append(if (expanded) "已展开" else "已折叠")
                    append("，${applicableIds.size} 项")
                    grantedInGroup?.let { append("，已授权 $it 项") }
                    snapshot?.let { append("，${group.permissionIds.count(it::canSelect)} 项可选") }
                    if (selectedCount > 0) append("，已选 $selectedCount 项")
                }
            }.clickable(role = Role.Button, onClickLabel = if (expanded) "折叠分组" else "展开分组") {
                expanded = !expanded
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
            )
            Column(
                Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(group.title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                    val countLabel = when {
                        selectedCount > 0 -> "${applicableIds.size} 项 · 已选 $selectedCount"
                        grantedInGroup != null -> "已授权 $grantedInGroup/${applicableIds.size}"
                        else -> "${group.permissionIds.size} 项"
                    }
                    Text(
                        countLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selectedCount > 0 || (grantedInGroup != null && grantedInGroup == applicableIds.size && applicableIds.isNotEmpty())) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Text(
                    group.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Default.ExpandMore, null, Modifier.padding(horizontal = 10.dp).size(20.dp).rotate(angle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (expanded) content()
    }
}

@Composable
internal fun KiyoriPermissionScopeNote(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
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
                Text("关于授权与撤销", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "• 系统声明：联网、网络状态、前台服务和唤醒锁等由 Android 管理，无需在这里逐项开启。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "• 按次提供：照片和文档可通过系统选择器选择；屏幕捕获在使用时确认。网站访问与 AI 工具执行仍需各自授权，同意协议不会自动开启它们。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "• 随时调整：拒绝可选权限仍可进入应用，对应功能可能受限。清空选择或停止处理不撤销已授予的权限；撤销请到系统设置或 Shizuku、Root 管理器操作。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
