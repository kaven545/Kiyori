package com.kiyori.feature.files.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FileSearchNameMode
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerSearchForm
import com.kiyori.feature.files.models.FileSearchSizePreset
import com.kiyori.feature.files.utils.formatFileSize
import com.kiyori.feature.files.utils.getFileIcon
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField

/** 一个入口配置当前目录与递归搜索；高级条件始终经过同一状态所有者和后端校验。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchDialog(showDialog: Boolean, searchQuery: String, onQueryChange: (String) -> Unit,
    form: FileManagerSearchForm, onFormChange: (FileManagerSearchForm) -> Unit,
    location: String, onHistory: () -> Unit, paneLabel: String,
    onSearch: () -> Unit, onDismiss: () -> Unit,
) {
    if (!showDialog) return
    var draftQuery by remember { mutableStateOf(searchQuery) }
    var draftForm by remember { mutableStateOf(form) }
    fun changeQuery(value: String) { draftQuery = value }
    fun changeForm(value: FileManagerSearchForm) { draftForm = value }
    var advanced by remember { mutableStateOf(draftForm.hasAdvancedFilters) }
    var submitted by remember { mutableStateOf<Pair<String, FileManagerSearchForm>?>(null) }
    var historyAfterClose by remember { mutableStateOf(false) }
    val validation = remember(draftQuery, draftForm) { runCatching { draftForm.options(draftQuery) }.exceptionOrNull()?.message }
    FileManagerBrowseDrawer("搜索文件 · $paneLabel", location, onDismiss = {
        onDismiss()
        submitted?.let { (query, options) -> onQueryChange(query); onFormChange(options); onSearch() }
        if (historyAfterClose) onHistory()
    }, footer = { dismiss ->
            validation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { draftQuery = ""; draftForm = FileManagerSearchForm() }, modifier = Modifier.weight(1f)) { Text("重置") }
                Button(onClick = { submitted = draftQuery to draftForm; dismiss() }, enabled = validation == null && submitted == null && !historyAfterClose, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("搜索")
                }
            }
        }) { dismiss ->
            KiyoriSearchField(value = draftQuery, onValueChange = ::changeQuery,
                label = "文件名", placeholder = when (draftForm.nameMode) {
                    FileSearchNameMode.CONTAINS -> "输入关键字"
                    FileSearchNameMode.GLOB -> "例如 *.pdf、照片?.jpg"
                    FileSearchNameMode.REGEX -> "例如 (?i)report.*\\.txt$"
                }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (validation == null && submitted == null && !historyAfterClose) { submitted = draftQuery to draftForm; dismiss() } }))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.toggleable(draftForm.recursive, role = Role.Checkbox, onValueChange = { changeForm(draftForm.copy(recursive = it)) }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(draftForm.recursive, null)
                    Text("包含子目录", style = MaterialTheme.typography.bodyMedium)
                }
                TextButton({ historyAfterClose = true; dismiss() }, enabled = submitted == null && !historyAfterClose) { Text("搜索历史") }
            }
            OutlinedButton(onClick = { advanced = !advanced }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                Text("高级筛选${if (draftForm.hasAdvancedFilters) " · 已启用" else ""}", Modifier.weight(1f).padding(horizontal = 8.dp))
                Icon(if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            if (advanced) {
                FileManagerFormSection("文件大小")
                SearchChoice(draftForm.sizePreset.label, FileSearchSizePreset.entries.map { it.label }) { index ->
                    changeForm(draftForm.copy(sizePreset = FileSearchSizePreset.entries[index]))
                }
                if (draftForm.sizePreset == FileSearchSizePreset.CUSTOM) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriOutlinedTextField(draftForm.minimumMiB, { changeForm(draftForm.copy(minimumMiB = it)) }, Modifier.weight(1f),
                        label = { Text("最小 MiB") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    KiyoriOutlinedTextField(draftForm.maximumMiB, { changeForm(draftForm.copy(maximumMiB = it)) }, Modifier.weight(1f),
                        label = { Text("最大 MiB") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                FileManagerFormSection("修改时间")
                val days = listOf(0, 1, 7, 30, 365, -1)
                val timeLabels = listOf("任意时间", "最近 24 小时", "最近 7 天", "最近 30 天", "最近 365 天", "自定义日期")
                SearchChoice(timeLabels[days.indexOf(draftForm.modifiedDays).coerceAtLeast(0)], timeLabels) { changeForm(draftForm.copy(modifiedDays = days[it])) }
                if (draftForm.modifiedDays < 0) {
                    KiyoriOutlinedTextField(draftForm.modifiedFrom, { changeForm(draftForm.copy(modifiedFrom = it)) }, Modifier.fillMaxWidth(), label = { Text("起始日期（yyyy-MM-dd）") }, singleLine = true)
                    KiyoriOutlinedTextField(draftForm.modifiedTo, { changeForm(draftForm.copy(modifiedTo = it)) }, Modifier.fillMaxWidth(), label = { Text("结束日期（包含当天）") }, placeholder = { Text("yyyy-MM-dd，留空不限") }, singleLine = true)
                }
                KiyoriOutlinedTextField(draftForm.content, { changeForm(draftForm.copy(content = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("文件中包含内容") }, placeholder = { Text("留空不读取文件内容") }, maxLines = 3)
                Text("内容搜索支持 4 MiB 内的 UTF-8 文本；大小与内容条件仅匹配文件。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SearchCheckRow("区分大小写", draftForm.caseSensitive) { changeForm(draftForm.copy(caseSensitive = it)) }
                SearchCheckRow("正则表达式", draftForm.nameMode == FileSearchNameMode.REGEX) {
                    changeForm(draftForm.copy(nameMode = if (it) FileSearchNameMode.REGEX else FileSearchNameMode.CONTAINS))
                }
                if (draftForm.nameMode == FileSearchNameMode.REGEX) Text("正则同时应用于名称和内容；按匹配片段查找。", style = MaterialTheme.typography.bodySmall)
                else SearchCheckRow("名称使用通配符（*、?）", draftForm.nameMode == FileSearchNameMode.GLOB) {
                    changeForm(draftForm.copy(nameMode = if (it) FileSearchNameMode.GLOB else FileSearchNameMode.CONTAINS))
                }
                SearchCheckRow("包含隐藏文件和文件夹", draftForm.includeHidden) { changeForm(draftForm.copy(includeHidden = it)) }
                TextButton(onClick = { changeForm(FileManagerSearchForm(recursive = draftForm.recursive)) }) { Text("重置高级条件") }
            }
    }
}

@Composable
private fun SearchCheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null); Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SearchChoice(label: String, values: List<String>, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f)); Icon(Icons.Rounded.ExpandMore, null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = KiyoriUiShapes.card,
            containerColor = kiyoriSurfaceColors().popup,
        ) {
            values.forEachIndexed { index, value -> DropdownMenuItem(text = { Text(value) }, onClick = { expanded = false; onSelect(index) }) }
        }
    }
}

/**
 * 搜索结果对话框
 */
@Composable
fun SearchResultsDialog(
    showDialog: Boolean,
    searchResults: List<FileItem>,
    onNavigateToFileDirectory: (String) -> Unit,
    onDismiss: () -> Unit,
    isSearching: Boolean,
    error: String?,
    summary: String = "",
    limitations: List<String> = emptyList(),
    onEditSearch: () -> Unit = {},
    onRepeatSearch: () -> Unit = {},
    previewLocalFiles: Boolean = false,
) {
    if (showDialog) {
        KiyoriAlertDialog(
            onDismissRequest = onDismiss,
            title = { 
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("搜索结果 · ${searchResults.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cancel)
                        )
                    }
                }
            },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (summary.isNotEmpty()) item { Text(summary, style = MaterialTheme.typography.bodySmall) }
                items(limitations) { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (isSearching) {
                    item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("正在搜索，关闭可取消")
                    }
                    }
                } else if (error != null) {
                    item { Text(error, color = MaterialTheme.colorScheme.error) }
                } else if (searchResults.isEmpty()) {
                    item {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (limitations.isEmpty()) "未找到匹配项目，请尝试其他条件或位置" else "本次已检查范围内没有匹配项目，请查看上方限制并调整条件")
                    }
                    }
                } else {
                        items(searchResults, key = { it.fullPath ?: it.name }) { file ->
                            Surface(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable { 
                                        file.fullPath?.let { path -> onNavigateToFileDirectory(path) }
                                    },
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = KiyoriUiShapes.control
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FileManagerFileBadge(file, 36.dp, thumbnailPath = file.fullPath.takeIf { previewLocalFiles })
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = file.name,
                                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = file.fullPath ?: "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis
                                        )
                                        if (file.lastModified > 0) Text(
                                            (if (file.isDirectory) "文件夹" else formatFileSize(file.size)) + " · " +
                                                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(java.util.Date(file.lastModified)),
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                }
                }
            },
            dismissButton = { if (!isSearching) Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onEditSearch) { Text("修改条件") }
                TextButton(onClick = onRepeatSearch) { Text("重新搜索") }
            } },
            confirmButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (isSearching) "取消搜索" else "关闭")
                }
            }
        )
    }
}
