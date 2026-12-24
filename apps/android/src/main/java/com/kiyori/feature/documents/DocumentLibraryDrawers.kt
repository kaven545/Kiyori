package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStatusChip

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
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        KiyoriStatusChip("匹配 $count 项", tone = KiyoriSemanticTone.BLUE, modifier = Modifier.padding(bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = { name = ""; kind = DocumentListFilter.ALL; location = DocumentListSource.ALL },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
                enabled = !apply,
            ) { Text("重置条件") }
            KiyoriPrimaryButton("应用筛选", onClick = { apply = true; dismiss() }, modifier = Modifier.weight(1f), enabled = !apply)
        }
    }) {
        Text("在${if (favorites) "收藏" else "最近打开"}记录中筛选，多个条件同时生效。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        KiyoriSearchField(name, { name = it }, Modifier.fillMaxWidth(), label = "名称包含", singleLine = true,
            trailingIcon = { if (name.isNotEmpty()) IconButton({ name = "" }) { Icon(Icons.Outlined.Close, "清除名称") } })
        DocumentDrawerSection("文件格式")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentListFilter.entries.forEach { value ->
                KiyoriCapsuleChip(value.label, selected = kind == value, onClick = { kind = value }, compact = true)
            }
        }
        DocumentDrawerSection("文件来源")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentListSource.entries.forEach { value ->
                KiyoriCapsuleChip(value.label, selected = location == value, onClick = { location = value }, compact = true)
            }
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
            OutlinedButton(dismiss, Modifier.weight(1f).heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text("取消") }
            KiyoriPrimaryButton("应用排序", onClick = { apply = true; dismiss() }, modifier = Modifier.weight(1f), enabled = !apply)
        }
    }) {
        DocumentDrawerSection("排序依据")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentListSort.entries.forEach { value ->
                KiyoriCapsuleChip(value.label, selected = mode == value, onClick = { mode = value }, compact = true)
            }
        }
        DocumentDrawerSection("排列方向")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false, true).forEach { value ->
                KiyoriCapsuleChip(mode.directionLabel(value), selected = descending == value, onClick = { descending = value }, compact = true)
            }
        }
        Text(if (mode == DocumentListSort.RECENT) "按实际打开记录排列，收藏不会改变打开顺序。" else
            "名称与扩展名不区分大小写；同一格式按名称排列。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
