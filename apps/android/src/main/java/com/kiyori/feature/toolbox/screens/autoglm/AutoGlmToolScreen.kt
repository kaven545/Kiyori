package com.kiyori.feature.toolbox.screens.autoglm

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.toolboxOutputChunks

@Composable
fun AutoGlmToolScreen(onBack: () -> Unit, onModelSettings: () -> Unit) {
    AutoGlmWorkbench(onBack = onBack, onModelSettings = onModelSettings)
}

@Composable
internal fun AutoGlmTaskPage(onBack: () -> Unit, viewModel: AutoGlmViewModel) {
    val state by viewModel.uiState.collectAsState()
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
    var confirmExit by remember { mutableStateOf(false) }
    var leaveAfterCancel by remember { mutableStateOf(false) }
    val active = LocalIsCurrentScreen.current
    val focus = LocalFocusManager.current
    val logState = rememberLazyListState()
    val chunks = remember(state.log) { toolboxOutputChunks(state.log) }
    // 系统与顶栏返回都先请求取消，旧任务退出前禁止启动另一条自动化链。
    RegisterRouteBackGuard {
        if (state.isLoading) { confirmExit = true; false } else true
    }
    BackHandler(active && state.isLoading) { confirmExit = true }
    LaunchedEffect(active) { if (!active && state.isLoading) viewModel.cancelTask() }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.status, style = MaterialTheme.typography.titleMedium,
                    color = if (state.success == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Text("第 ${state.step} / ${state.maxSteps} 步 · ${elapsed / 1000} 秒", style = MaterialTheme.typography.bodySmall)
                if (state.isLoading) LinearProgressIndicator(progress = { (state.step.toFloat()/state.maxSteps).coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = logState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!state.isLoading) item {
                ToolboxSection {
                    KiyoriCompactTextField(task, { task = it }, Modifier.fillMaxWidth(), label = { Text("自动化任务与完成条件") },
                        placeholder = { Text("打开目标应用，完成操作并确认结果") }, minLines = 2, maxLines = 5)
                    KiyoriCompactTextField(targetApp, { targetApp = it }, Modifier.fillMaxWidth(), label = { Text("目标应用（可选）") },
                        placeholder = { Text("应用名或包名；观察当前屏幕时留空") })
                    KiyoriCompactTextField(maxSteps, { maxSteps = it }, Modifier.fillMaxWidth(), label = { Text("最大步数") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("在独立虚拟屏运行", Modifier.weight(1f))
                        Switch(virtualScreen, { virtualScreen = it })
                    }
                    Text(if (virtualScreen) "需要特权通道；不会改用主屏执行。" else "使用手机主屏，执行时避免同时手动点击。", style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("执行过程", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { details = !details }) { Text(if (details) "查看步骤" else "诊断详情") }
                    TextButton(onClick = {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("手机自动化",state.log))
                    }) { Text("复制") }
                }
            }
            if (details) items(chunks) { chunk ->
                SelectionContainer { Text(chunk, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
            } else {
                if (state.steps.isEmpty()) item { Text(if (state.isLoading) "正在准备模型与屏幕…" else "执行后显示每一步的结果。", style = MaterialTheme.typography.bodyMedium) }
                items(state.steps, key = { it.number }) { step ->
                    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${step.number} · ${step.status} · ${step.elapsedMs / 1000}秒", style = MaterialTheme.typography.labelLarge,
                                color = if (step.refreshRequired) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface)
                            if (step.message.isNotBlank()) SelectionContainer { Text(step.message, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                if (!state.isLoading && state.startedAt != 0L) item {
                    SelectionContainer { Text(state.log.takeLast(1800), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { focus.clearFocus(); if (state.isLoading) viewModel.cancelTask() else viewModel.executeTask(task.trim(), virtualScreen, targetApp, maxSteps) },
                modifier = Modifier.weight(1f), enabled = !state.isCancelling && (state.isLoading || task.isNotBlank()), shape = KiyoriUiShapes.control) {
                if (!state.isLoading) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                Text(if (state.isCancelling) "正在取消…" else if (state.isLoading) "取消任务" else "执行任务")
            }
            OutlinedButton(onClick = { viewModel.clearResult() }, enabled = !state.isLoading) { Text("清除结果") }
        }
    }
    if (active && confirmExit) KiyoriAlertDialog(onDismissRequest = { confirmExit = false },
        title = { Text("取消当前自动化任务？") }, text = { Text("已完成的设备操作不会撤销，取消后可以返回工具箱。") },
        confirmButton = { TextButton(onClick = { confirmExit = false; leaveAfterCancel = true; viewModel.cancelTask() }) { Text("取消任务") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续执行") } })
    LaunchedEffect(leaveAfterCancel, state.isLoading) {
        if (leaveAfterCancel && !state.isLoading) { leaveAfterCancel = false; onBack() }
    }
}
