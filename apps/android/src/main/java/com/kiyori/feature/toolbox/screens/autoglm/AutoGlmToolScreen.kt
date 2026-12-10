package com.kiyori.feature.toolbox.screens.autoglm

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskRecord
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStatus
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.toolboxOutputChunks
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun AutoGlmToolScreen(onBack: () -> Unit, onModelSettings: () -> Unit) {
    AutoGlmWorkbench(onBack = onBack, onModelSettings = onModelSettings)
}

@Composable
internal fun AutoGlmTaskPage(onBack: () -> Unit, viewModel: AutoGlmViewModel) {
    val state by viewModel.uiState.collectAsState()
    val recentApps by viewModel.recentApps.collectAsState()
    val virtualWindowOpen by viewModel.virtualWindowOpen.collectAsState()
    val context = LocalContext.current
    var details by rememberSaveable { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0) }
    LaunchedEffect(state.isLoading, state.startedAt, state.elapsedMs) {
        elapsed = state.elapsedMs
        while (state.isLoading) { elapsed = (System.nanoTime() / 1_000_000) - state.startedAt; delay(500) }
    }
    var task by rememberSaveable { mutableStateOf("") }
    var targetApp by rememberSaveable { mutableStateOf("") }
    var maxSteps by rememberSaveable { mutableStateOf("20") }
    val parsedMaxSteps = maxSteps.toIntOrNull()
    val maxStepsInvalid = maxSteps.isNotBlank() && (parsedMaxSteps == null || parsedMaxSteps !in 1..200)
    var virtualScreen by rememberSaveable { mutableStateOf(false) }
    var launchModeWire by rememberSaveable { mutableStateOf(PhoneAgentLaunchMode.RESUME.wireValue) }
    val launchMode = remember(launchModeWire) {
        runCatching { PhoneAgentLaunchMode.parse(launchModeWire, hasTargetApp = true) }
            .getOrDefault(PhoneAgentLaunchMode.RESUME)
    }
    var confirmExit by remember { mutableStateOf(false) }
    var leaveAfterCancel by remember { mutableStateOf(false) }
    val active = LocalIsCurrentScreen.current
    val focus = LocalFocusManager.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val logState = rememberLazyListState()
    val chunks = remember(state.log) { toolboxOutputChunks(state.log) }
    LaunchedEffect(active) {
        if (active && !state.isLoading) {
            viewModel.refreshRecentApps()
        }
    }
    // 系统与顶栏返回都先请求取消，旧任务退出前禁止启动另一条自动化链。
    RegisterRouteBackGuard {
        if (state.isLoading) { confirmExit = true; false } else true
    }
    BackHandler(active && state.isLoading) { confirmExit = true }
    LaunchedEffect(active) { if (!active && state.isLoading) viewModel.cancelTask() }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        state.status,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.success == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${state.step}/${state.maxSteps} 步 · ${elapsed / 1000}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.isLoading) LinearProgressIndicator(progress = { (state.step.toFloat() / state.maxSteps.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = logState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!state.isLoading) item {
                ToolboxSection {
                    KiyoriCompactTextField(
                        task, { task = it }, Modifier.fillMaxWidth(),
                        label = { Text("任务指令") },
                        placeholder = { Text("描述目标与完成条件，如打开某应用并执行操作") },
                        trailingIcon = if (task.isNotEmpty()) {
                            {
                                IconButton(onClick = { task = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清空任务指令", modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        minLines = 2, maxLines = 4,
                    )
                    KiyoriCompactTextField(
                        targetApp, { targetApp = it }, Modifier.fillMaxWidth(),
                        label = { Text("目标应用（可选）") },
                        placeholder = { Text("应用名/包名/previous，留空操作当前屏") },
                        trailingIcon = if (targetApp.isNotEmpty()) {
                            {
                                IconButton(onClick = { targetApp = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清空目标应用", modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "后台应用",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = { viewModel.refreshRecentApps() },
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新后台应用", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (recentApps.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(recentApps, key = { it.packageName }) { app ->
                                val selected = targetApp.trim() == app.packageName
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        targetApp = if (selected) "" else app.packageName
                                        if (!selected) launchModeWire = PhoneAgentLaunchMode.RESUME.wireValue
                                    },
                                    label = {
                                        Text(
                                            text = app.appLabel.ifBlank { app.packageName },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    shape = KiyoriUiShapes.control,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            PhoneAgentLaunchMode.RESUME to "继续后台",
                            PhoneAgentLaunchMode.CURRENT to "当前屏幕",
                            PhoneAgentLaunchMode.FRESH to "冷启首页",
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = launchMode == mode,
                                onClick = { launchModeWire = mode.wireValue },
                                label = { Text(label, maxLines = 1) },
                                shape = KiyoriUiShapes.control,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KiyoriCompactTextField(
                            maxSteps, { maxSteps = it.filter(Char::isDigit).take(3) }, Modifier.width(108.dp),
                            label = { Text("最大步数") },
                            isError = maxStepsInvalid,
                            supportingText = if (maxStepsInvalid) { { Text("1–200") } } else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(KiyoriUiShapes.control)
                                .toggleable(
                                    value = virtualScreen,
                                    role = Role.Switch,
                                    onValueChange = { virtualScreen = it },
                                )
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text("虚拟屏小窗", style = MaterialTheme.typography.bodyMedium)
                                Text(if (virtualScreen) "需 Shizuku/Root" else "主屏执行", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = virtualScreen, onCheckedChange = null)
                        }
                    }
                    if (virtualWindowOpen) {
                        OutlinedButton(
                            onClick = { viewModel.closeVirtualScreen() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.Close, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("关闭虚拟屏小窗")
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("执行过程", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { details = !details }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (details) "步骤" else "详情") }
                    TextButton(
                        enabled = state.log.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("手机自动化", state.log))
                            feedback.show("已复制日志")
                        },
                    ) { Text("复制") }
                }
            }
            if (details) items(chunks) { chunk ->
                SelectionContainer { Text(chunk, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
            } else {
                if (state.steps.isEmpty()) item {
                    KiyoriStateMessage(
                        title = if (state.isLoading) "正在准备执行环境" else "等待执行任务",
                        description = if (state.isLoading) "正在准备模型与屏幕…" else "执行后在此实时展示每一步结果。",
                        icon = Icons.Outlined.SmartToy,
                    )
                }
                items(state.steps, key = { it.number }) { step ->
                    Surface(shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            val heading = step.title.ifBlank { step.status }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "#${step.number} · $heading",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (step.refreshRequired) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text("${step.elapsedMs / 1000}s", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (step.title.isNotBlank() && step.status != step.title) {
                                Text(step.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (step.message.isNotBlank()) {
                                SelectionContainer { Text(step.message, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
                if (!state.isLoading && state.startedAt != 0L) item {
                    SelectionContainer { Text(state.log.takeLast(1800), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    focus.clearFocus()
                    if (state.isLoading) {
                        viewModel.cancelTask()
                    } else {
                        viewModel.executeTask(task.trim(), virtualScreen, targetApp, maxSteps, launchMode)
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !state.isCancelling && (state.isLoading || (task.isNotBlank() && !maxStepsInvalid)),
                shape = KiyoriUiShapes.control,
                colors = if (state.isLoading) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            ) {
                if (!state.isLoading) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                Text(if (state.isCancelling) "取消中…" else if (state.isLoading) "停止任务" else "执行任务")
            }
            OutlinedButton(onClick = { viewModel.clearResult() }, enabled = !state.isLoading, shape = KiyoriUiShapes.control) { Text("清除") }
        }
    }
    SnackbarHost(
        hostState = feedback.hostState,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
    )
    }
    if (active && confirmExit) KiyoriConfirmDialog(
        title = "取消当前自动化任务？",
        message = "已完成的设备操作不会撤销，取消后可以返回工具箱。",
        confirmText = "取消任务",
        dismissText = "继续执行",
        destructive = true,
        onConfirm = { confirmExit = false; leaveAfterCancel = true; viewModel.cancelTask() },
        onDismiss = { confirmExit = false },
    )
    LaunchedEffect(leaveAfterCancel, state.isLoading) {
        if (leaveAfterCancel && !state.isLoading) { leaveAfterCancel = false; onBack() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutoGlmTaskLogPage() {
    val context = LocalContext.current
    val store = remember(context) { PhoneAutomationTaskLogStore.getInstance(context) }
    val records by store.records.collectAsState()
    val feedback = rememberKiyoriSnackbarFeedback()
    var expandedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var statusFilter by rememberSaveable { mutableIntStateOf(0) } // 0=全部 1=成功 2=异常
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var deleteRecord by remember { mutableStateOf<PhoneAutomationTaskRecord?>(null) }
    var copiedTaskId by remember { mutableStateOf<String?>(null) }
    val timeFormatter = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    val hasCompletedRecords = records.any { it.status != PhoneAutomationTaskStatus.RUNNING }
    val filteredRecords = remember(records, statusFilter) {
        when (statusFilter) {
            1 -> records.filter { it.status == PhoneAutomationTaskStatus.VERIFIED }
            2 -> records.filter { it.status == PhoneAutomationTaskStatus.FAILED || it.status == PhoneAutomationTaskStatus.UNVERIFIED || it.status == PhoneAutomationTaskStatus.CANCELLED }
            else -> records
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(0 to "全部 (${records.size})", 1 to "已完成", 2 to "异常/取消").forEach { (code, label) ->
                    FilterChip(selected = statusFilter == code, onClick = { statusFilter = code }, label = { Text(label) }, shape = KiyoriUiShapes.control)
                }
                TextButton(
                    onClick = { confirmClear = true },
                    enabled = hasCompletedRecords,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("清空")
                }
            }

            if (filteredRecords.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    KiyoriStateMessage(
                        title = if (records.isEmpty()) "暂无任务日志" else "当前筛选下无记录",
                        description = if (records.isEmpty()) "执行手机自动化任务后会在此自动记录每步状态。" else "试试切换上方的状态筛选查看全部记录。",
                        icon = Icons.Outlined.History,
                        action = if (records.isNotEmpty() && statusFilter != 0) {
                            { TextButton(onClick = { statusFilter = 0 }) { Text("查看全部") } }
                        } else null,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredRecords, key = { it.id }) { record ->
                        TaskLogRecordCard(
                            record = record,
                            expanded = expandedTaskId == record.id,
                            copied = copiedTaskId == record.id,
                            formattedTime = timeFormatter.format(Date(record.startedAtMs)),
                            onToggleExpand = {
                                expandedTaskId = if (expandedTaskId == record.id) null else record.id
                            },
                            onCopy = {
                                val text = store.formatRecordForCopy(record)
                                context.getSystemService(ClipboardManager::class.java)
                                    .setPrimaryClip(ClipData.newPlainText("手机自动化任务日志", text))
                                copiedTaskId = record.id
                                feedback.show("已复制任务日志")
                            },
                            onDelete = { deleteRecord = record },
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }

    if (confirmClear) {
        KiyoriConfirmDialog(
            title = "清空已完成的任务日志？",
            message = "正在执行的任务记录会保留，已结束的历史记录将被永久移除。",
            confirmText = "清空",
            destructive = true,
            onConfirm = {
                confirmClear = false
                store.clearCompleted()
                feedback.show("已清空历史任务日志")
            },
            onDismiss = { confirmClear = false },
        )
    }
    deleteRecord?.let { target ->
        KiyoriConfirmDialog(
            title = "删除这条任务日志？",
            message = "删除后无法恢复该任务的执行记录。",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                store.deleteTask(target.id)
                if (expandedTaskId == target.id) expandedTaskId = null
                deleteRecord = null
                feedback.show("已删除任务日志")
            },
            onDismiss = { deleteRecord = null },
        )
    }
}

@Composable
private fun TaskLogRecordCard(
    record: PhoneAutomationTaskRecord,
    expanded: Boolean,
    copied: Boolean,
    formattedTime: String,
    onToggleExpand: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val (badgeBg, badgeFg) = when (record.status) {
        PhoneAutomationTaskStatus.VERIFIED ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        PhoneAutomationTaskStatus.RUNNING ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        PhoneAutomationTaskStatus.CANCELLED ->
            MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        PhoneAutomationTaskStatus.UNVERIFIED,
        PhoneAutomationTaskStatus.FAILED ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        onClick = onToggleExpand,
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KiyoriStatusBadge(
                    label = record.status.label,
                    containerColor = badgeBg,
                    contentColor = badgeFg,
                )
                KiyoriStatusBadge(
                    label = if (record.source == "toolbox") "工具箱" else "聊天助手",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "收起详情" else "展开详情",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = record.intent,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = if (expanded) 6 else 2,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = buildString {
                    append("${record.executedSteps}/${record.maxSteps} 步 · ${record.durationMs / 1000}秒")
                    record.targetApp?.let { append(" · 目标：$it") }
                    if (record.agentId != "default") append(" · 虚拟屏")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (record.finalMessage.isNotBlank()) {
                Text(
                    text = record.finalMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = if (expanded) 10 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (record.steps.isEmpty()) {
                        Text(
                            "暂无细粒度步骤记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        record.steps.forEach { step ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${step.number}. ${step.title}（${step.action} · ${step.elapsedMs / 1000}秒）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (step.success) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                )
                                if (step.message.isNotBlank()) {
                                    SelectionContainer {
                                        Text(
                                            text = step.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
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
                        TextButton(onClick = onCopy) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (copied) "已复制" else "复制日志")
                        }
                        if (record.status != PhoneAutomationTaskStatus.RUNNING) {
                            TextButton(
                                onClick = onDelete,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("删除")
                            }
                        }
                    }
                }
            }
        }
    }
}
