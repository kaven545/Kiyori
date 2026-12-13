package com.kiyori.feature.chat.details

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.TaskPhase
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSearchField
import java.text.DateFormat
import java.util.Date

@Composable
internal fun workspaceTime(timestamp: Long): String =
    remember(timestamp, androidx.compose.ui.platform.LocalConfiguration.current.locales) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))
    }

@Composable
internal fun WorkspaceHeading(title: String) {
    Text(title, Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium)
}

/** 两栏沿用同一阅读与滚动顺序，紧凑窗把次要信息放在当前行动下方。 */
@Composable
internal fun WorkspaceOverview(
    main: @Composable ColumnScope.() -> Unit, related: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 1080.dp).fillMaxWidth()) {
        val wide = maxWidth >= 840.dp
        val scroll = rememberScrollState()
        val body = Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp)
        val spacing = Arrangement.spacedBy(12.dp)
        if (wide) {
            Row(body, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(Modifier.weight(1.2f), verticalArrangement = spacing, content = main)
                Column(Modifier.weight(1f), verticalArrangement = spacing, content = related)
            }
        } else {
            Column(body, verticalArrangement = spacing) {
                main()
                related()
            }
        }
    }
}

@Composable
internal fun WorkspaceMeta(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun WorkspaceSearch(query: String, label: Int, limit: Int = 80, change: (String) -> Unit) {
    val prompt = stringResource(label)
    val focus = LocalFocusManager.current
    KiyoriSearchField(
        query, { if (it.length <= limit || it.length < query.length) change(it) },
        Modifier.fillMaxWidth().semantics { contentDescription = prompt },
        placeholder = { Text(prompt, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(20.dp)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton({ change("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear_search)) }
        }),
    )
}

/** 短标题等宽对齐。按实际字体量取最长项，窄窗和长译文改用能自动定位选中项的可滚动页签。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> WorkspaceTabs(options: List<T>, selected: T, label: @Composable (T) -> String, select: (T) -> Unit) {
    val titles = options.map { label(it) }
    val index = options.indexOf(selected)
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val horizontalPadding = 12.dp
    val textWidths = remember(titles, style, measurer, density) {
        // 同时量取两种字重，预留取整余量，避免切换选中态时相邻页签来回移动。
        with(density) {
            val normal = style.copy(fontWeight = FontWeight.Normal)
            titles.map { title ->
                val width = maxOf(measurer.measure(title, style, maxLines = 1).size.width,
                    measurer.measure(title, normal, maxLines = 1).size.width)
                width.toDp() + 4.dp
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val tabs: @Composable () -> Unit = {
        options.forEachIndexed { i, option ->
            Tab(selected = i == index, onClick = {
                if (i != index) {
                    focus.clearFocus()
                    select(option)
                }
            }, selectedContentColor = colors.primary, unselectedContentColor = colors.onSurfaceVariant) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = horizontalPadding, vertical = 8.dp), Alignment.Center) {
                    // 滚动容器不限制横向最大宽度。给标题和无障碍文本布局同一有限宽度，
                    // 否则即使文字完整可见，语义段落仍可能按无限宽计算。
                    Text(titles[i], Modifier.width(textWidths[i]), textAlign = TextAlign.Center,
                        style = style, fontWeight = if (i == index) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widestTab = (textWidths.max() + horizontalPadding * 2).coerceAtLeast(48.dp)
        if (widestTab * options.size <= maxWidth) {
            PrimaryTabRow(index, containerColor = androidx.compose.ui.graphics.Color.Transparent, tabs = tabs)
        } else {
            PrimaryScrollableTabRow(index, edgePadding = 0.dp, minTabWidth = 52.dp,
                containerColor = androidx.compose.ui.graphics.Color.Transparent, tabs = tabs)
        }
    }
}

@Composable
internal fun <T> WorkspaceFilters(
    options: List<T>, selected: T, label: @Composable (T) -> String, select: (T) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val active = option == selected
            FilterChip(active, { if (!active) select(option) },
                label = { Text(label(option)) },
                leadingIcon = if (active) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null)
        }
    }
}

@Composable
internal fun WorkspaceProblem(message: String, retryLabel: Int = R.string.refresh, retry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = KiyoriUiShapes.card, color = colors.errorContainer, contentColor = colors.onErrorContainer) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(retry, Modifier.align(Alignment.End),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onErrorContainer)) {
                Text(stringResource(retryLabel))
            }
        }
    }
}

@Composable
internal fun WorkspaceGlyph(icon: ImageVector, emphasis: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = KiyoriUiShapes.control,
        color = if (emphasis) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (emphasis) colors.onPrimaryContainer else colors.onSurfaceVariant) {
        Icon(icon, null, Modifier.padding(10.dp).size(22.dp))
    }
}

@Composable
internal fun WorkspaceExpandableRow(
    expanded: Boolean, toggle: () -> Unit, header: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 摘要整行可展开。展开后把折叠手势限定到标题，选择正文、拖动选区或操作子按钮时不卸载正文。
    val click = Modifier.clickable(role = Role.Button, onClick = toggle)
    Column(Modifier.fillMaxWidth().then(if (expanded) Modifier else click)
        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().then(if (expanded) click else Modifier).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            AuditExpansionIcon(expanded)
        }
        content()
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun WorkspaceRow(
    title: String, icon: ImageVector, updated: Long?, onClick: (() -> Unit)?,
    emphasis: Boolean = false, trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(Modifier.fillMaxWidth().then(click).padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        WorkspaceGlyph(icon, emphasis)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            content()
            if (updated != null) Text(workspaceTime(updated), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
        if (trailing != null) trailing()
        else if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp),
            tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(start = 54.dp), color = colors.outlineVariant)
}

@Composable
internal fun TaskStatus(task: AgentTask) {
    val colors = MaterialTheme.colorScheme
    val (image, tone) = when (task.phase) {
        TaskPhase.UNKNOWN, TaskPhase.BLOCKED -> Icons.Outlined.ErrorOutline to colors.error
        TaskPhase.REVIEW -> Icons.Outlined.RateReview to colors.primary
        TaskPhase.COMPLETED -> Icons.Outlined.CheckCircle to colors.primary
        TaskPhase.CANCELLED -> Icons.Outlined.Cancel to colors.onSurfaceVariant
        TaskPhase.PAUSED, TaskPhase.STOPPING -> Icons.Outlined.PauseCircle to colors.onSurfaceVariant
        TaskPhase.READY -> Icons.Outlined.Schedule to colors.onSurfaceVariant
        TaskPhase.RUNNING -> Icons.Outlined.PlayCircle to colors.primary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(image, null, Modifier.size(18.dp), tint = tone)
        Text(stringResource(task.statusText()), color = tone, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun TaskProgress(task: AgentTask) {
    val steps = task.plan.steps
    val accepted = steps.count { it.acceptedRun != null }
    Text(stringResource(R.string.agent_center_progress, accepted, steps.size),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (steps.isNotEmpty()) LinearProgressIndicator(progress = { accepted.toFloat() / steps.size },
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small))
}

@Composable
internal fun WorkspaceTaskRow(
    task: AgentTask, owner: String, prominent: Boolean = false, expanded: Boolean? = null, open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val plan = task.plan
    val step = plan.next
    val preview = when {
        task.terminal -> null
        !task.running && task.phase != TaskPhase.REVIEW && plan.exhausted ->
            stringResource(if (plan.policy == null) R.string.agent_task_exhausted else R.string.agent_auto_exhausted)
        !task.running && task.phase != TaskPhase.REVIEW && task.needsReconciliation ->
            stringResource(R.string.agent_task_resume_hint)
        else -> step?.text
    }
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = if (prominent) 16.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { TaskStatus(task) }
                if (expanded != null) AuditExpansionIcon(expanded)
                else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
            Text(plan.goal, style = if (prominent) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!preview.isNullOrBlank() && preview != plan.goal) {
                Text(preview, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!task.terminal) TaskProgress(task)
            else WorkspaceMeta(stringResource(R.string.agent_center_progress, plan.steps.count { it.acceptedRun != null }, plan.steps.size))
            Text(listOf(owner, workspaceTime(task.updatedAt)).filter(String::isNotBlank).joinToString("  ·  "),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    if (prominent) {
        Surface(onClick = open, modifier = Modifier.padding(vertical = 4.dp), shape = KiyoriUiShapes.card,
            color = colors.surfaceContainerHigh, content = body)
    } else {
        Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)) { body() }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
internal fun DiscardWorkspaceChanges(discard: () -> Unit, stay: () -> Unit) {
    KiyoriConfirmDialog(title = stringResource(R.string.pkg_env_discard_title),
        message = stringResource(R.string.agent_discard_hint), destructive = true,
        confirmText = stringResource(R.string.pkg_env_discard), onConfirm = discard, onDismiss = stay)
}
