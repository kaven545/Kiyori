package com.ai.assistance.operit.ui.features.documents

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriDrawerScaffold
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.kiyori.design.theme.KiyoriUiShapes

internal enum class DocumentLibraryPanel { SELECT, FILTER, SORT, VIEW }

/** 与文件管理相同的固定标题、滚动正文和固定操作区；退场后再应用或打开下一层。 */
@Composable
internal fun DocumentLibraryDrawer(title: String, onDismiss: () -> Unit,
    footer: @Composable (dismiss: () -> Unit) -> Unit = {},
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        KiyoriDrawerScaffold(title, dismiss, footer = { footer(dismiss) }) { content(dismiss) }
    }
}

@Composable
private fun DocumentDrawerSection(title: String, description: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentFilterDrawer(query: String, filter: DocumentListFilter, source: DocumentListSource,
    records: List<RecentDocument>, favorites: Boolean, onDismiss: () -> Unit,
    onApply: (String, DocumentListFilter, DocumentListSource) -> Unit) {
    var name by rememberSaveable { mutableStateOf(query) }
    var kind by rememberSaveable { mutableStateOf(filter) }
    var location by rememberSaveable { mutableStateOf(source) }
    var apply by remember { mutableStateOf(false) }
    val count = remember(records, favorites, name, kind, location) {
        projectDocumentRecords(records, name, favorites, kind, DocumentListSort.RECENT, location).size
    }
    DocumentLibraryDrawer("筛选文档", { onDismiss(); if (apply) onApply(name.trim(), kind, location) }, footer = { dismiss ->
        Text("匹配 $count 项", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ name = ""; kind = DocumentListFilter.ALL; location = DocumentListSource.ALL }, Modifier.weight(1f), enabled = !apply) { Text("重置条件") }
            Button({ apply = true; dismiss() }, Modifier.weight(1f), enabled = !apply) { Text("应用筛选") }
        }
    }) {
        Text("在${if (favorites) "收藏" else "最近打开"}记录中筛选，多个条件同时生效。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("名称包含") }, singleLine = true,
            trailingIcon = { if (name.isNotEmpty()) IconButton({ name = "" }) { Icon(Icons.Outlined.Close, "清除名称") } })
        DocumentDrawerSection("文件格式")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentListFilter.entries.forEach { value -> FilterChip(kind == value, { kind = value }, label = { Text(value.label) }) }
        }
        DocumentDrawerSection("文件来源")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentListSource.entries.forEach { value -> FilterChip(location == value, { location = value }, label = { Text(value.label) }) }
        }
        Text("返回或关闭不应用修改。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentSortDrawer(sort: DocumentListSort, reverse: Boolean, onDismiss: () -> Unit,
    onApply: (DocumentListSort, Boolean) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(sort) }
    var descending by rememberSaveable { mutableStateOf(reverse) }
    var apply by remember { mutableStateOf(false) }
    DocumentLibraryDrawer("排序文档", { onDismiss(); if (apply) onApply(mode, descending) }, footer = { dismiss ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(dismiss, Modifier.weight(1f)) { Text("取消") }
            Button({ apply = true; dismiss() }, Modifier.weight(1f), enabled = !apply) { Text("应用排序") }
        }
    }) {
        DocumentDrawerSection("排序依据")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentListSort.entries.forEach { value -> FilterChip(mode == value, { mode = value }, label = { Text(value.label) }) }
        }
        DocumentDrawerSection("排列方向")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false, true).forEach { value -> FilterChip(descending == value, { descending = value }, label = { Text(mode.directionLabel(value)) }) }
        }
        Text(if (mode == DocumentListSort.RECENT) "按实际打开记录排列，收藏不会改变打开顺序。" else
            "名称与扩展名不区分大小写；同一格式按名称排列。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun DocumentViewDrawer(grid: Boolean, onDismiss: () -> Unit, onApply: (Boolean) -> Unit) {
    var preview by rememberSaveable { mutableStateOf(grid) }
    var apply by remember { mutableStateOf(false) }
    DocumentLibraryDrawer("文档视图", { onDismiss(); if (apply) onApply(preview) }, footer = { dismiss ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(dismiss, Modifier.weight(1f)) { Text("取消") }
            Button({ apply = true; dismiss() }, Modifier.weight(1f), enabled = !apply) { Text("应用视图") }
        }
    }) {
        DocumentDrawerSection("显示方式", "应用后记住此偏好，下次进入继续使用。")
        listOf(false, true).forEach { value ->
            Surface(shape = KiyoriUiShapes.card, border = BorderStroke(if (preview == value) 2.dp else 1.dp,
                if (preview == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                color = if (preview == value) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().selectable(preview == value, role = Role.RadioButton, onClick = { preview = value }).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (value) Icons.Outlined.GridView else Icons.AutoMirrored.Outlined.ViewList, null)
                        Text(if (value) "双列预览" else "列表", Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleSmall)
                        RadioButton(preview == value, null)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(if (value) 2 else 1) {
                            Surface(Modifier.weight(1f), shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (value) Icon(Icons.Outlined.Description, null, Modifier.align(Alignment.CenterHorizontally).size(36.dp))
                                    Text("文档名称", style = MaterialTheme.typography.labelMedium)
                                    Text(if (value) "首页预览" else "格式 · 来源 · 所在位置", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DocumentSelectionDrawer(count: Int, selectedCount: Int, selecting: Boolean, onDismiss: () -> Unit,
    onStart: () -> Unit, onAll: () -> Unit, onInvert: () -> Unit, onClear: () -> Unit, onFinish: () -> Unit) {
    var action by remember { mutableStateOf<(() -> Unit)?>(null) }
    DocumentLibraryDrawer("选择记录", { onDismiss(); action?.invoke() }, footer = { dismiss ->
        OutlinedButton(dismiss, Modifier.fillMaxWidth()) { Text("取消") }
    }) { dismiss ->
        DocumentDrawerSection("当前显示 $count 项 · 已选 $selectedCount 项", "只选择当前显示的记录。切换范围会清空选择。")
        DocumentDrawerAction("手动选择", "点选文档；也可在列表中长按进入", Icons.Outlined.Checklist, enabled = count > 0) { action = onStart; dismiss() }
        DocumentDrawerAction("全选", "选中当前显示的全部记录", Icons.Outlined.SelectAll, enabled = count > 0) { action = onAll; dismiss() }
        DocumentDrawerAction("反选", "切换当前显示记录的选中状态", Icons.Outlined.FlipToBack, enabled = count > 0) { action = onInvert; dismiss() }
        DocumentDrawerAction("清空选择", null, Icons.Outlined.Deselect, enabled = selectedCount > 0) { action = onClear; dismiss() }
        if (selecting) DocumentDrawerAction("退出选择", null, Icons.Outlined.Close) { action = onFinish; dismiss() }
    }
}

@Composable
internal fun DocumentRecordMenu(row: RecentDocument, canOpen: Boolean, canLocate: Boolean, onDismiss: () -> Unit,
    onOpen: () -> Unit, onFavorite: () -> Unit, onDetails: () -> Unit, onSelect: () -> Unit,
    onLocate: () -> Unit, onCopy: () -> Unit, onRemove: () -> Unit) {
    var action by remember { mutableStateOf<(() -> Unit)?>(null) }
    DocumentLibraryDrawer("文档操作", { onDismiss(); action?.invoke() }, footer = { dismiss ->
        OutlinedButton(dismiss, Modifier.fillMaxWidth()) { Text("取消") }
    }) { dismiss ->
        DocumentRecordIdentity(row)
        DocumentDrawerAction("打开文档", "继续阅读或编辑", Icons.AutoMirrored.Outlined.OpenInNew, canOpen) { action = onOpen; dismiss() }
        DocumentDrawerAction(if (row.favorite) "取消收藏" else "添加收藏", null, if (row.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline) { action = onFavorite; dismiss() }
        HorizontalDivider()
        DocumentDrawerAction("打开所在位置", if (row.parentLocation() == null) "此来源未提供可浏览的文件夹路径" else row.parentLocation(),
            Icons.Outlined.FolderOpen, canLocate && row.parentLocation() != null) { action = onLocate; dismiss() }
        DocumentDrawerAction("复制来源", null, Icons.Outlined.ContentCopy) { action = onCopy; dismiss() }
        DocumentDrawerAction("文档信息", "查看格式、来源和阅读位置", Icons.Outlined.Info) { action = onDetails; dismiss() }
        DocumentDrawerAction("选择记录", null, Icons.Outlined.Checklist) { action = onSelect; dismiss() }
        HorizontalDivider()
        DocumentDrawerAction("移除记录", "仅移除工作台记录，原文件保持不变", Icons.Outlined.DeleteOutline, destructive = true) { action = onRemove; dismiss() }
    }
}

@Composable
internal fun DocumentRecordDetails(row: RecentDocument, onDismiss: () -> Unit, onCopy: () -> Unit) {
    DocumentLibraryDrawer("文档信息", onDismiss, footer = { dismiss ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onCopy, Modifier.weight(1f)) { Text("复制来源") }
            Button(dismiss, Modifier.weight(1f)) { Text("完成") }
        }
    }) {
        DocumentRecordIdentity(row)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DocumentDrawerSection("文件名称", row.name)
                DocumentDrawerSection("格式", DocumentKind.detect(row.name)?.label ?: row.name.substringAfterLast('.', "未知格式"))
                DocumentDrawerSection("来源", row.sourceLabel())
                DocumentDrawerSection("路径或文件标识", row.source)
                DocumentDrawerSection("收藏状态", if (row.favorite) "已收藏" else "未收藏")
                DocumentDrawerSection("阅读位置", "第 ${row.section + 1} 页 / 节")
            }
        }
        Text("信息来自打开记录；文件移动或授权失效后，请重新选择文件。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun DocumentRecordIdentity(row: RecentDocument) {
    Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DocumentFormatIcon(DocumentKind.detect(row.name))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.name, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(row.sourceLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun DocumentDrawerAction(title: String, description: String?, icon: ImageVector, enabled: Boolean = true,
    destructive: Boolean = false, onClick: () -> Unit) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(onClick = onClick, enabled = enabled, shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surface,
        contentColor = tint.copy(alpha = if (enabled) 1f else .38f)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                description?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else .38f)) }
            }
        }
    }
}
