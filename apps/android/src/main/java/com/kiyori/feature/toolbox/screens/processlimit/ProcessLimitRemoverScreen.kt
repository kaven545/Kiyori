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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTextOutput
import java.text.DateFormat
import java.util.Date

data class ProcessLimitRecord(val action: ProcessLimitAction, val result: AndroidShellExecutor.CommandResult, val timestamp: Long = System.currentTimeMillis())
enum class ProcessLimitAction { REMOVE, RESTORE }

@Composable
fun ProcessLimitRemoverScreen(navController: NavController? = null) {
    val model: ProcessLimitViewModel = viewModel { ProcessLimitViewModel() }
    val active = LocalIsCurrentScreen.current
    var pending by remember { mutableStateOf<ProcessLimitAction?>(null) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    val raw = model.status
    val status = when {
        model.busy && raw == null -> stringResource(R.string.process_limit_status_checking)
        raw == null -> stringResource(R.string.process_limit_status_unknown)
        raw == "null" -> stringResource(R.string.process_limit_status_default)
        raw == "2147483647" -> stringResource(R.string.process_limit_status_removed, raw)
        else -> stringResource(R.string.process_limit_status_limited, raw)
    }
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
                    Button(onClick = { pending = ProcessLimitAction.REMOVE }, enabled = !model.busy, shape = KiyoriUiShapes.control) {
                        Text(stringResource(R.string.process_limit_action_remove))
                    }
                    OutlinedButton(onClick = { pending = ProcessLimitAction.RESTORE }, enabled = !model.busy, shape = KiyoriUiShapes.control) {
                        Text(stringResource(R.string.process_limit_action_restore))
                    }
                    TextButton(onClick = model::refresh, enabled = !model.busy) {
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
                    modifier = Modifier.fillMaxWidth().clickable { help = !help }.padding(vertical = 2.dp),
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
                AnimatedVisibility(visible = help) {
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
                    TextButton(onClick = { clear = true }, enabled = !model.busy) { Text(stringResource(R.string.clear)) }
                }
            }
            itemsIndexed(model.history) { _, record -> OperationRecordCard(record) }
        }
    }
    if (active && pending != null) KiyoriAlertDialog(onDismissRequest = { pending = null }, title = {
        Text(stringResource(if (pending == ProcessLimitAction.REMOVE) R.string.process_limit_action_remove else R.string.process_limit_action_restore))
    }, text = { Text(stringResource(R.string.process_limit_warnings_desc)) },
        confirmButton = { TextButton(onClick = { pending?.let(model::executeAction); pending = null }, enabled = !model.busy) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } })
    if (active && clear) KiyoriAlertDialog(onDismissRequest = { clear = false }, title = { Text("清空操作记录？") }, text = { Text("仅清空当前会话的记录，系统配置保持当前值。") },
        confirmButton = { TextButton(onClick = { model.clearHistory(); clear = false }, enabled = !model.busy, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.clear)) } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
fun OperationRecordCard(record: ProcessLimitRecord) {
    var expanded by rememberSaveable(record.timestamp, record.action) { mutableStateOf(false) }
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
        if (expanded) ToolboxTextOutput(listOf("退出码：${record.result.exitCode}", record.result.stdout, record.result.stderr).filter(String::isNotBlank).joinToString("\n"))
    }
}
