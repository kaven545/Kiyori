package com.kiyori.feature.toolbox.screens.logcat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalIsCurrentScreen
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.toolboxOutputChunks
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.KiyoriSearchField

@Composable
fun LogcatScreen(navController: NavController? = null) {
    val context = LocalContext.current
    val model: LogcatViewModel = viewModel(factory = LogcatViewModel.Factory(context.applicationContext))
    val active = LocalIsCurrentScreen.current
    val saving by model.isSaving.collectAsState()
    val clearing by model.isClearing.collectAsState()
    val reading by model.isReading.collectAsState()
    val result by model.saveResult.collectAsState()
    val lines by model.preview.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var clear by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(lines, query) { lines.filter { it.contains(query.trim(), ignoreCase = true) } }
    val chunks = remember(filtered) { filtered.flatMap { toolboxOutputChunks(it) } }
    LaunchedEffect(active) { if (active) model.refreshPreview() }
    CustomScaffold(snackbarHost = {
        if (active && !clear) result?.let { message -> Snackbar(action = {
            TextButton(onClick = model::dismissResult) { Text(stringResource(R.string.close)) }
        }) { Text(message) } }
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).imePadding().padding(16.dp)) {
        val headerMaxHeight = maxHeight * .65f
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.heightIn(max = headerMaxHeight).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ToolboxSection(stringResource(R.string.tool_log_viewer), Icons.Outlined.Description) {
                Text("预览最近 500 行 / 128 KiB，导出保留完整应用日志。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = model::saveLogsToFile, enabled = !saving && !clearing, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.logcat_save_to_file)) }
                    OutlinedButton(onClick = model::refreshPreview, enabled = !reading && !clearing, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.refresh)) }
                    TextButton(onClick = { model.dismissResult(); clear = true }, enabled = !saving && !clearing) { Text(stringResource(R.string.logcat_clear_current), color = MaterialTheme.colorScheme.error) }
                }
                if (saving || clearing || reading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            KiyoriSearchField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("筛选预览日志") }, singleLine = true,
                trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }, contentPadding = PaddingValues(0.dp)) { Text("清空", style = MaterialTheme.typography.labelSmall) } })
            Text("显示 ${filtered.size} / ${lines.size} 行", style = MaterialTheme.typography.labelSmall)
            }
            Surface(Modifier.weight(1f).fillMaxWidth(), shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                SelectionContainer {
                    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (filtered.isEmpty()) item { Text(if (query.isBlank()) "暂无应用日志" else "没有匹配的日志", style = MaterialTheme.typography.bodySmall) }
                        // 单条日志也可能包含巨量正文，分段测量但保留完整预览内容。
                        items(chunks) { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
                    }
                }
            }
        }
        }
    }
    if (active && clear) AlertDialog(onDismissRequest = { if (!clearing) clear = false },
        title = { Text(stringResource(R.string.logcat_clear_current)) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.logcat_clear_current_confirm))
                if (clearing) LinearProgressIndicator(Modifier.fillMaxWidth())
                result?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { model.clearLogs { clear = false } }, enabled = !clearing && !saving) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { clear = false }, enabled = !clearing) { Text(stringResource(R.string.cancel)) } })
}
