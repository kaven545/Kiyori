package com.ai.assistance.operit.ui.features.toolbox

import com.ai.assistance.operit.ui.components.KiyoriSearchField

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.MusicListOrder

@Composable
internal fun MusicListToolbar(
    query: String, onQuery: (String) -> Unit, order: MusicListOrder, onOrder: (MusicListOrder) -> Unit,
    selecting: Boolean, selectedCount: Int, visibleCount: Int, onSelect: () -> Unit, onCancel: () -> Unit,
    onSelectAll: () -> Unit, onAction: (String) -> Unit, editable: Boolean, canRemove: Boolean, canPosition: Boolean,
) {
    var searching by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selecting) {
            Text("已选 $selectedCount 首", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onSelectAll, enabled = visibleCount > 0) { Text(if (selectedCount == visibleCount) "取消全选" else "全选") }
            TextButton(onClick = onCancel) { Text("完成") }
        } else {
            TextButton(onClick = { searching = !searching; if (searching.not()) onQuery("") }) {
                Icon(Icons.Filled.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("列表内查找")
            }
            Spacer(Modifier.weight(1f))
            Box {
                TextButton(onClick = { sorting = true }) { Text(order.label); Icon(Icons.Filled.ArrowDropDown, null) }
                DropdownMenu(sorting, onDismissRequest = { sorting = false }) {
                    MusicListOrder.entries.forEach { value -> DropdownMenuItem(text = { Text(value.label) },
                        trailingIcon = if (order == value) { { Icon(Icons.Filled.Check, null) } } else null,
                        onClick = { sorting = false; onOrder(value) }) }
                }
            }
            TextButton(onClick = onSelect) { Text("多选") }
        }
    }
    if (searching || query.isNotEmpty()) KiyoriSearchField(query, onQuery, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        singleLine = true, placeholder = { Text("筛选当前列表的歌曲、歌手或专辑") },
        trailingIcon = { IconButton(onClick = { onQuery(""); searching = false }) { Icon(Icons.Filled.Close, "清除列表筛选") } })
    if (selecting) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        listOf("播放", "下一首播放", "加入队列", "收藏", "添加到列表").forEach { action ->
            TextButton(onClick = { onAction(action) }, enabled = selectedCount > 0 && (action !in setOf("收藏", "添加到列表") || editable)) { Text(action) }
        }
        if (canRemove) TextButton(onClick = { onAction("移除") }, enabled = selectedCount > 0 && editable) { Text("移除", color = MaterialTheme.colorScheme.error) }
        if (canPosition) listOf("移至顶部", "移至末尾").forEach { action ->
            TextButton(onClick = { onAction(action) }, enabled = selectedCount > 0 && editable) { Text(action) }
        }
    }
}
