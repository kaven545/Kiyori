package com.kiyori.feature.toolbox.screens.autoglm

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskLogStore
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskRecord
import com.kiyori.runtime.tools.agent.PhoneAutomationTaskStatus
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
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
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    state.status,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (state.success == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Text("第 ${state.step} / ${state.maxSteps} 步 · ${elapsed / 1000} 秒", style = MaterialTheme.typography.bodySmall)
                if (state.isLoading) LinearProgressIndicator(progress = { (state.step.toFloat() / state.maxSteps).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = logState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!state.isLoading) item {
                ToolboxSection {
                    KiyoriCompactTextField(
                        task, { task = it }, Modifier.fillMaxWidth(),
                        label = { Text("自动化任务与完成条件") },
                        placeholder = { Text("例如：打开哔哩哔哩，搜索“影视飓风”并播放最新发布的视频") },
                        minLines = 2, maxLines = 5,
                    )
                    KiyoriCompactTextField(
                        targetApp, { targetApp = it }, Modifier.fillMaxWidth(),
                        label = { Text("目标应用（可选）") },
                        placeholder = { Text("应用名/包名，或填 previous 接续上一个后台应用；留空则操作当前屏幕") },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "快速接续后台应用",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = { viewModel.refreshRecentApps() },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新后台应用", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (recentApps.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(recentApps, key = { it.packageName }) { app ->
                                val selected = targetApp.trim() == app.packageName
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        targetApp = app.packageName
                                        launchModeWire = PhoneAgentLaunchMode.RESUME.wireValue
                                    },
                                    label = {
                                        Text(
                                            text = app.appLabel.ifBlank { app.packageName },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "暂无可识别的后台应用（可点击右侧刷新，或直接输入包名 / previous）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "启动方式",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val modes = listOf(
                            PhoneAgentLaunchMode.RESUME to "继续后台页面",
                            PhoneAgentLaunchMode.CURRENT to "当前屏幕",
                            PhoneAgentLaunchMode.FRESH to "冷启首页",
                        )
                        modes.forEach { (mode, label) ->
                            FilterChip(
                                selected = launchMode == mode,
                                onClick = { launchModeWire = mode.wireValue },
                                label = { Text(label, maxLines = 1) },
                            )
                        }
                    }
                    Text(
                        text = when (launchMode) {
                            PhoneAgentLaunchMode.RESUME -> "优先原样恢复后台已停留页面（虚拟屏模式下自动迁移进小窗），不会重置回首页。"
                            PhoneAgentLaunchMode.CURRENT -> "不切换也不重新打开应用，直接从当前画面开始执行。"
                            PhoneAgentLaunchMode.FRESH -> "从应用桌面入口重新打开并回到首页开始执行。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KiyoriCompactTextField(
                        maxSteps, { maxSteps = it }, Modifier.fillMaxWidth(),
                        label = { Text("最大步数") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("在独立虚拟屏小窗运行", Modifier.weight(1f))
                        Switch(virtualScreen, { virtualScreen = it })
                    }
                    Text(
                        if (virtualScreen) "应用完全在独立悬浮小窗内运行，主屏可正常使用手机互不干涉；小窗支持拖动、缩放、直接触摸、贴边收起与一键移回主屏（需 Shizuku/Root）。"
                        else "使用手机主屏，运行时可在底部悬浮卡片随时补充指令、接管、暂停或停止。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (virtualWindowOpen) {
                        OutlinedButton(
                            onClick = { viewModel.closeVirtualScreen() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.Close, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("关闭当前虚拟屏小窗")
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("执行过程", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { details = !details }) { Text(if (details) "查看步骤" else "诊断详情") }
                    TextButton(
                        enabled = state.log.isNotBlank(),
                        onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("手机自动化", state.log))
                            feedback.show("已复制执行日志")
                        },
                    ) { Text("复制") }
                }
            }
            if (details) items(chunks) { chunk ->
                SelectionContainer { Text(chunk, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
            } else {
                if (state.steps.isEmpty()) item {
                    Text(
                        if (state.isLoading) "正在准备模型与屏幕…" else "执行后实时显示每一步标题与结果，全部记录同时保存至「任务日志」。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(state.steps, key = { it.number }) { step ->
                    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val heading = step.title.ifBlank { step.status }
                            Text(
                                "第 ${step.number} 步 · $heading · ${step.elapsedMs / 1000}秒",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (step.refreshRequired) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                            )
                            if (step.title.isNotBlank() && step.status != step.title) {
                                Text(
                                    step.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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
                enabled = !state.isCancelling && (state.isLoading || task.isNotBlank()),
                shape = KiyoriUiShapes.control,
            ) {
                if (!state.isLoading) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                Text(if (state.isCancelling) "正在取消…" else if (state.isLoading) "取消任务" else "执行任务")
            }
            OutlinedButton(onClick = { viewModel.clearResult() }, enabled = !state.isLoading, shape = KiyoriUiShapes.control) { Text("清除结果") }
        }
    }
    SnackbarHost(
        hostState = feedback.hostState,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
    )
    }
    if (active && confirmExit) KiyoriAlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("取消当前自动化任务？") },
        text = { Text("已完成的设备操作不会撤销，取消后可以返回工具箱。") },
        confirmButton = { TextButton(onClick = { confirmExit = false; leaveAfterCancel = true; viewModel.cancelTask() }) { Text("取消任务") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续执行") } },
    )
    LaunchedEffect(leaveAfterCancel, state.isLoading) {
        if (leaveAfterCancel && !state.isLoading) { leaveAfterCancel = false; onBack() }
    }
}

@Composable
internal fun AutoGlmTaskLogPage() {
    val context = LocalContext.current
    val store = remember(context) { PhoneAutomationTaskLogStore.getInstance(context) }
    val records by store.records.collectAsState()
    var expandedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var copiedTaskId by remember { mutableStateOf<String?>(null) }
    val timeFormatter = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    val hasCompletedRecords = records.any { it.status != PhoneAutomationTaskStatus.RUNNING }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "共 ${records.size} 条任务记录（含聊天与工具箱）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = { confirmClear = true },
                enabled = hasCompletedRecords,
            ) {
                Text("清空已完成")
            }
        }

        if (records.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("暂无自动化任务日志", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "无论是从聊天助手发起还是在工具箱执行手机自动化，每一步操作标题、用户补充/接管记录与最终核验结论都会实时记录在这里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(records, key = { it.id }) { record ->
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
                        },
                        onDelete = { store.deleteTask(record.id) },
                    )
                }
            }
        }
    }

    if (confirmClear) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空已完成的任务日志？") },
            text = { Text("正在执行的任务记录会保留，已结束的历史记录将被永久移除。") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; store.clearCompleted() }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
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
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(shape = KiyoriUiShapes.extraSmall, color = badgeBg) {
                    Text(
                        text = record.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Surface(
                    shape = KiyoriUiShapes.extraSmall,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = if (record.source == "toolbox") "工具箱" else "聊天助手",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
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

            AnimatedVisibility(visible = expanded) {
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
                            TextButton(onClick = onDelete) {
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
