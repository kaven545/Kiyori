package com.kiyori.feature.chat.details

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.data.agent.*
import com.kiyori.runtime.tools.projectFileAccess
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun Exception.sourceError() = when ((this as? SourceProblem)?.issue) {
    SourceIssue.SIZE -> R.string.agent_pair_size
    SourceIssue.FORMAT -> R.string.agent_pair_format
    SourceIssue.SENSITIVE -> R.string.agent_pair_sensitive
    SourceIssue.RANGE -> R.string.agent_pair_limit
    SourceIssue.ACCESS -> R.string.agent_pair_access
    else -> R.string.agent_pair_changed
}

@Composable
internal fun CompareSources(
    project: AgentProject, materials: List<ProjectMaterial>, chats: Map<String, ProjectChatSummary>,
    repository: AgentTaskRepository, dismiss: () -> Unit,
) {
    // 选择和正文只活在本次弹窗内。关闭或归属发生变化时取消读取，不从保存状态恢复授权。
    var selected by remember { mutableStateOf(emptyList<ProjectMaterial>()) }
    var pages by remember { mutableStateOf(emptyList<SourcePreview>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun back() {
        if (pages.isEmpty()) dismiss() else pages = emptyList()
    }
    Dialog(::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().wrapContentWidth().widthIn(max = 720.dp)
                .fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (pages.isNotEmpty()) IconButton(::back) {
                        Icon(Icons.Outlined.ArrowBack, stringResource(R.string.back))
                    }
                    Text(stringResource(R.string.agent_compare), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(dismiss) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                }
                if (pages.isEmpty()) {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
                        item { WorkspaceMeta(stringResource(R.string.agent_local_scope)) }
                        itemsIndexed(materials, key = { _, m -> m.chatId.length.toString() + ":" + m.chatId + m.relativePath }) { _, m ->
                            val index = selected.indexOf(m)
                            val enabled = !busy && (index >= 0 || selected.size < 2)
                            Row(Modifier.fillMaxWidth().toggleable(index >= 0, enabled, Role.Checkbox) {
                                selected = if (it) selected + m else selected - m
                                error = 0
                            }.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(index >= 0, null, enabled = enabled)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(m.relativePath, style = MaterialTheme.typography.titleSmall)
                                    WorkspaceMeta(chats[m.chatId]?.title.orEmpty() + " · " + workspaceTime(m.observedAt))
                                }
                                if (index >= 0) Text("AB"[index].toString(), color = MaterialTheme.colorScheme.primary)
                            }
                            HorizontalDivider()
                        }
                    }
                    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Button({
                        if (!busy) {
                            busy = true
                            error = 0
                            scope.launch {
                                try {
                                    pages = repository.readPair(project, selected, projectFileAccess(context))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.sourceError()
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }, Modifier.fillMaxWidth().padding(vertical = 8.dp), enabled = selected.size == 2 && !busy) {
                        Text(stringResource(R.string.agent_read_pair) + " · " + selected.size + "/2")
                    }
                } else {
                    var side by remember { mutableIntStateOf(0) }
                    val starts = remember { mutableStateListOf("1", "1") }
                    val ends = remember { pages.map { minOf(40, it.lines.size).toString() }.toMutableStateList() }
                    val excerpts = pages.mapIndexed { i, page ->
                        remember(starts[i], ends[i]) {
                            try {
                                page.excerpt(starts[i].toIntOrNull() ?: 0, ends[i].toIntOrNull() ?: 0)
                            } catch (_: SourceProblem) { null }
                        }
                    }
                    val count = excerpts.filterNotNull().sumOf { it.codePointCount(0, it.length) }
                    val valid = null !in excerpts && count <= EXCERPT_LIMIT
                    WorkspaceTabs(listOf(0, 1), side, { "AB"[it].toString() + " · " +
                        stringResource(R.string.agent_line_count, pages[it].lines.size) }) { side = it }
                    val page = pages[side]
                    key(side) {
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 12.dp)) {
                            item {
                                Text(selected[side].relativePath, style = MaterialTheme.typography.titleMedium)
                                WorkspaceMeta(workspaceTime(page.observedAt) + " · SHA-256 " + page.rawSha.take(16))
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    listOf(starts, ends).forEachIndexed { index, values ->
                                        KiyoriOutlinedTextField(values[side], { text ->
                                            if (text.length <= 6 && text.all { it in '0'..'9' }) values[side] = text
                                        }, Modifier.weight(1f), singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            label = { Text(stringResource(if (index == 0) R.string.agent_first_line else R.string.agent_last_line)) })
                                    }
                                }
                            }
                            if (!valid) item { Text(stringResource(R.string.agent_pair_limit), color = MaterialTheme.colorScheme.error) }
                            if (excerpts[side] != null) {
                                val first = starts[side].toInt()
                                items(ends[side].toInt() - first + 1, key = { first + it }) { offset ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text((first + offset).toString(), style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary)
                                        Text(page.lines[first + offset - 1], style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                        }
                    }
                    Text("A + B   ·   $count / $EXCERPT_LIMIT", Modifier.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
