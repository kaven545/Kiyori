package com.ai.assistance.operit.ui.features.documents

import com.ai.assistance.operit.ui.components.KiyoriSearchField

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.components.KiyoriDrawerScaffold
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer

internal enum class DocumentLibraryPanel { FILTER, SORT }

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
        KiyoriSearchField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("名称包含") }, singleLine = true,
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
