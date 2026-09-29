package com.ai.assistance.operit.ui.features.toolbox.bilibili

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.platform.bilibili.BiliPart
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.components.KiyoriDrawerScaffold
import com.ai.assistance.operit.ui.components.KiyoriSearchField

/** 对照 BILIBILIAS ASEpisodeSelection：单选与批量共用分集身份，长列表只组合可见行。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliPartSheet(
    parts: List<BiliPart>, selected: Set<String>, multiple: Boolean,
    onSelection: (Set<String>) -> Unit, onDismiss: () -> Unit, onConfirm: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var reverse by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    val filtered = remember(parts, query, reverse) {
        parts.filter { query.isBlank() || it.title.contains(query, true) || it.section.contains(query, true) }
            .let { if (reverse) it.reversed() else it }
    }
    fun toggle(part: BiliPart) {
        onSelection(if (!multiple) setOf(part.key) else if (part.key in selected) selected - part.key else selected + part.key)
    }
    KiyoriModalBottomDrawer(onDismissRequest = { if (confirmed) onConfirm() else onDismiss() }) { dismiss ->
        KiyoriDrawerScaffold(title = if (multiple) "批量选集" else "选择分集", onClose = dismiss,
            scrollableContent = false,
            footer = {
                Button(onClick = { confirmed = true; dismiss() }, enabled = selected.isNotEmpty() && !confirmed, modifier = Modifier.fillMaxWidth()) {
                    Text(if (multiple) "加入下载（${selected.size}）" else "确认选择")
                }
            }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Text("共 ${parts.size} 集 · 已选 ${selected.size} 集", style = MaterialTheme.typography.bodySmall)
            KiyoriSearchField(query, { query = it }, placeholder = { Text("搜索分集或合集") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (multiple) {
                    TextButton(onClick = { onSelection(selected + filtered.map { it.key }) }) { Text(if (query.isBlank()) "全选" else "选中结果") }
                    TextButton(onClick = { onSelection(selected - filtered.map { it.key }.toSet() + filtered.filter { it.key !in selected }.map { it.key }) }) { Text("反选") }
                    TextButton(onClick = { onSelection(emptySet()) }) { Text("清空") }
                }
                TextButton(onClick = { reverse = !reverse }) { Text(if (reverse) "倒序" else "正序") }
            }
            LazyColumn(Modifier.weight(1f)) {
                if (filtered.isEmpty()) item { Text("没有匹配的分集", Modifier.padding(20.dp)) }
                items(filtered, key = { it.key }) { part ->
                    ListItem(
                        headlineContent = { Text(part.title) },
                        supportingContent = { Text(listOf(part.section, if (part.duration > 0) "${part.duration / 60}:${(part.duration % 60).toString().padStart(2, '0')}" else "").filter(String::isNotBlank).joinToString(" · ")) },
                        leadingContent = {
                            if (multiple) Checkbox(part.key in selected, onCheckedChange = null)
                            else RadioButton(part.key in selected, onClick = null)
                        }, modifier = Modifier.clickable { toggle(part) },
                    )
                }
            }
        }
        }
    }
}
