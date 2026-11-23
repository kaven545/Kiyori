package com.kiyori.feature.toolbox.screens.autoglm

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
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
    LaunchedEffect(chunks.size, state.log.length) {
        if (!logState.isScrollInProgress && !logState.canScrollForward) logState.scrollToItem((chunks.size - 1).coerceAtLeast(0))
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().padding(16.dp)) {
    val formMaxHeight = maxHeight * .65f
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 横屏或键盘压缩视口时，表单独立滚动，执行日志仍保留可见空间。
        Column(Modifier.heightIn(max = formMaxHeight).verticalScroll(rememberScrollState())) {
        ToolboxSection {
            Text(state.status + if (state.step > 0) " · 第${state.step}步" else "", style = MaterialTheme.typography.titleSmall,
                color = if (state.success == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            KiyoriCompactTextField(task, { task = it }, Modifier.fillMaxWidth(), label = { Text("自动化任务") },
                placeholder = { Text("描述要在手机上完成的操作") }, minLines = 2, maxLines = 4, enabled = !state.isLoading)
            KiyoriCompactTextField(targetApp, { targetApp = it }, Modifier.fillMaxWidth(), label = { Text("目标应用（可选）") },
                placeholder = { Text("应用名称或包名；观察当前屏幕时留空") }, enabled = !state.isLoading)
            KiyoriCompactTextField(maxSteps, { maxSteps = it }, Modifier.fillMaxWidth(), label = { Text("最大步数") }, enabled = !state.isLoading)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.autoglm_virtual_screen), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(virtualScreen, { virtualScreen = it }, enabled = !state.isLoading)
            }
            Button(onClick = { focus.clearFocus(); if (state.isLoading) viewModel.cancelTask() else viewModel.executeTask(task.trim(), virtualScreen, targetApp, maxSteps) },
                enabled = !state.isCancelling && (state.isLoading || task.isNotBlank()), shape = KiyoriUiShapes.control) {
                if (!state.isLoading) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                Text(if (state.isCancelling) "正在取消…" else if (state.isLoading) "取消任务" else "执行任务")
            }
            if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        }
        Text("执行日志", style = MaterialTheme.typography.titleSmall)
        Surface(Modifier.weight(1f).fillMaxWidth(), shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            SelectionContainer {
                LazyColumn(state = logState, contentPadding = PaddingValues(12.dp)) {
                    items(chunks) { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
                }
            }
        }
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
