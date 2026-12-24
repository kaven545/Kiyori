package com.kiyori.feature.toolbox.screens.processlimit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTextOutput
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.DateFormat
import java.util.Date

data class ProcessLimitRecord(val action: ProcessLimitAction, val result: AndroidShellExecutor.CommandResult, val timestamp: Long = System.currentTimeMillis())
enum class ProcessLimitAction { REMOVE, RESTORE }

@Composable
fun ProcessLimitRemoverScreen(navController: NavController? = null) {
    val model: ProcessLimitViewModel = viewModel { ProcessLimitViewModel() }
    val active = LocalIsCurrentScreen.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()
    var pending by remember { mutableStateOf<ProcessLimitAction?>(null) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    val latestRecord = model.history.firstOrNull()
    var lastNotifiedTimestamp by remember { mutableLongStateOf(latestRecord?.timestamp ?: 0L) }
    LaunchedEffect(latestRecord?.timestamp) {
        if (latestRecord != null && latestRecord.timestamp != lastNotifiedTimestamp) {
            lastNotifiedTimestamp = latestRecord.timestamp
            val actionLabel = if (latestRecord.action == ProcessLimitAction.REMOVE) "解除进程限制" else "恢复默认限制"
            feedback.show(if (latestRecord.result.success) "$actionLabel 执行成功" else "$actionLabel 执行失败")
        }
    }
    val raw = model.status
    val status = when {
        model.busy && raw == null -> stringResource(R.string.process_limit_status_checking)
        raw == null -> stringResource(R.string.process_limit_status_unknown)
        raw == "null" -> stringResource(R.string.process_limit_status_default)
        raw == "2147483647" -> stringResource(R.string.process_limit_status_removed, raw)
        else -> stringResource(R.string.process_limit_status_limited, raw)
    }
    val mist = kiyoriMistBackdropColors()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Box(Modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
    LazyColumn(Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = com.kiyori.design.theme.KiyoriLayoutTokens.formMaxWidth),
        contentPadding = PaddingValues(com.kiyori.design.theme.KiyoriLayoutTokens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(com.kiyori.design.theme.KiyoriLayoutTokens.sectionGap)) {
        item {
            val isRemoved = raw == "2147483647"
            ToolboxSection(stringResource(R.string.process_limit_current_status), Icons.Outlined.Settings) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(status, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    KiyoriStatusBadge(
                        label = when {
                            model.busy && raw == null -> "检测中"
                            isRemoved -> "已解除"
                            raw == null -> "未知"
                            else -> "受限"
                        },
                        containerColor = if (isRemoved) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (isRemoved) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Text(stringResource(R.string.process_limit_subtitle), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pending = ProcessLimitAction.REMOVE }, enabled = !model.busy, shape = KiyoriUiShapes.control, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.process_limit_action_remove))
                    }
                    OutlinedButton(onClick = { pending = ProcessLimitAction.RESTORE }, enabled = !model.busy, shape = KiyoriUiShapes.control, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.process_limit_action_restore))
                    }
                    TextButton(onClick = model::refresh, enabled = !model.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.refresh))
                    }
                }
                if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                model.error?.let { ToolboxTextOutput(it) }
            }
        }
        item {
            ToolboxSection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(KiyoriUiShapes.control)
                        .clickable { help = !help }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.HelpOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        stringResource(R.string.process_limit_info_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (help) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (help) "收起说明" else "展开说明",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AnimatedVisibility(
                    visible = help,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.process_limit_what_is_desc), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.process_limit_benefits_desc), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.process_limit_warnings_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (model.history.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("操作记录 · ${model.history.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = { clear = true },
                        enabled = !model.busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.clear)) }
                }
            }
            itemsIndexed(
                items = model.history,
                key = { _, record -> "${record.timestamp}:${record.action.name}" },
            ) { _, record -> OperationRecordCard(record) }
        }
    }
    SnackbarHost(
        hostState = feedback.hostState,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
    )
    }
    }
    if (active && pending != null) KiyoriConfirmDialog(
        title = stringResource(if (pending == ProcessLimitAction.REMOVE) R.string.process_limit_action_remove else R.string.process_limit_action_restore),
        message = stringResource(R.string.process_limit_warnings_desc),
        confirmText = stringResource(R.string.confirm),
        destructive = true,
        confirmEnabled = !model.busy,
        onConfirm = { pending?.let(model::executeAction); pending = null },
        onDismiss = { pending = null },
    )
    if (active && clear) KiyoriConfirmDialog(
        title = "清空操作记录？",
        message = "仅清空当前会话的记录，系统配置保持当前值。",
        confirmText = stringResource(R.string.clear),
        destructive = true,
        confirmEnabled = !model.busy,
        onConfirm = {
            model.clearHistory()
            clear = false
            feedback.show("已清空操作记录")
        },
        onDismiss = { clear = false },
    )
}

@Composable
fun OperationRecordCard(record: ProcessLimitRecord) {
    var expanded by rememberSaveable(record.timestamp, record.action) { mutableStateOf(false) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    ToolboxSection {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (record.action == ProcessLimitAction.REMOVE) R.string.process_limit_action_remove else R.string.process_limit_action_restore), style = MaterialTheme.typography.titleSmall)
                Text(formatter.format(Date(record.timestamp)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            KiyoriStatusBadge(
                label = if (record.result.success) "成功" else "失败",
                containerColor = if (record.result.success) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                contentColor = if (record.result.success) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "详情") }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            ToolboxTextOutput(listOf("退出码：${record.result.exitCode}", record.result.stdout, record.result.stderr).filter(String::isNotBlank).joinToString("\n"))
        }
    }
}
