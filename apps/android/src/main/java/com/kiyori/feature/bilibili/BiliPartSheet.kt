package com.kiyori.feature.bilibili

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.bilibili.bangumi.BangumiChoiceChip
import com.kiyori.platform.bilibili.BiliPart
import com.kiyori.platform.bilibili.biliEpisodeRanges
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStateMessage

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
    val initialKey = remember { parts.firstOrNull { it.key in selected }?.key }
    val initialIndex = remember { parts.indexOfFirst { it.key == initialKey }.coerceAtLeast(0) }
    val ranges = remember(parts.size) { biliEpisodeRanges(parts.size) }
    var rangeStart by remember { mutableIntStateOf((initialIndex / 50) * 50) }
    val range = ranges.firstOrNull { it.start == rangeStart } ?: ranges.firstOrNull()
    val filtered = remember(parts, query, reverse, rangeStart) {
        val candidates = if (query.isNotBlank()) parts.filter { it.title.contains(query.trim(), true) || it.section.contains(query.trim(), true) }
            else if (ranges.size > 1 && range != null) parts.subList(range.start, range.endExclusive) else parts
        if (reverse) candidates.reversed() else candidates
    }
    val scroll = rememberLazyListState()
    val groupScroll = rememberLazyListState(initialFirstVisibleItemIndex = ranges.indexOf(range).coerceAtLeast(0))
    var firstPosition by remember { mutableStateOf(true) }
    LaunchedEffect(query, reverse, rangeStart) {
        scroll.scrollToItem(if (firstPosition) filtered.indexOfFirst { it.key == initialKey }.coerceAtLeast(0) else 0)
        firstPosition = false
    }
    val visibleKeys = remember(filtered) { filtered.map { it.key }.toSet() }
    val allKeys = remember(parts) { parts.map { it.key }.toSet() }
    fun toggle(part: BiliPart) {
        onSelection(if (!multiple) setOf(part.key) else if (part.key in selected) selected - part.key else selected + part.key)
    }
    KiyoriModalBottomDrawer(onDismissRequest = { if (confirmed) onConfirm() else onDismiss() }) { dismiss ->
        KiyoriDrawerScaffold(title = if (multiple) "批量选集" else "选择分集", onClose = dismiss,
            scrollableContent = false,
            footer = {
                Button(
                    onClick = { confirmed = true; dismiss() },
                    enabled = selected.isNotEmpty() && !confirmed,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(if (multiple) "加入下载（${selected.size}）" else "确认选择", style = MaterialTheme.typography.bodyMedium)
                }
            }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Text("共 ${parts.size} 集 · 已选 ${selected.size} 集", style = MaterialTheme.typography.labelSmall)
            KiyoriSearchField(query, { query = it }, placeholder = { Text("搜索全部分集或合集") },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (multiple) {
                    TextButton(onClick = { onSelection(selected + visibleKeys) }, enabled = visibleKeys.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), shape = KiyoriUiShapes.control) {
                        Text(if (query.isNotBlank()) "选中结果" else if (ranges.size > 1) "选中本组" else "全选", style = MaterialTheme.typography.bodySmall)
                    }
                    if (ranges.size > 1) TextButton(onClick = { onSelection(allKeys) }, modifier = Modifier.heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text("全选", style = MaterialTheme.typography.bodySmall) }
                    TextButton(onClick = { onSelection(selected - visibleKeys + (visibleKeys - selected)) }, enabled = visibleKeys.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text("反选", style = MaterialTheme.typography.bodySmall) }
                    TextButton(onClick = { onSelection(emptySet()) }, enabled = selected.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text("清空", style = MaterialTheme.typography.bodySmall) }
                }
                TextButton(onClick = { reverse = !reverse }, modifier = Modifier.heightIn(min = 48.dp), shape = KiyoriUiShapes.control) { Text(if (reverse) "倒序" else "正序", style = MaterialTheme.typography.bodySmall) }
            }
            if (ranges.size > 1 && query.isBlank()) LazyRow(state = groupScroll, modifier = Modifier.padding(bottom = 6.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(ranges, key = { it.start }) { group -> BangumiChoiceChip(rangeStart == group.start, group.label) { rangeStart = group.start } }
            }
            LazyColumn(state = scroll, modifier = Modifier.weight(1f).then(if (multiple) Modifier else Modifier.selectableGroup()),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (filtered.isEmpty()) item {
                    KiyoriStateMessage(
                        title = "没有匹配的分集",
                        description = if (query.isNotBlank()) "可以尝试更换搜索关键词" else "",
                        icon = Icons.Outlined.SearchOff,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                }
                items(filtered, key = { it.key }) { part ->
                    val checked = part.key in selected
                    val metadata = listOf(part.section, if (part.duration > 0) "${part.duration / 60}:${(part.duration % 60).toString().padStart(2, '0')}" else "").filter(String::isNotBlank).joinToString(" · ")
                    // 字体与间距紧凑化，整行仍保留48dp点击区；控件不建立第二点击所有者。
                    Surface(shape = KiyoriUiShapes.small, color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .then(if (multiple) Modifier.toggleable(checked, role = Role.Checkbox) { toggle(part) }
                                else Modifier.selectable(checked, role = Role.RadioButton) { toggle(part) })
                            .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (multiple) Checkbox(checked, onCheckedChange = null, modifier = Modifier.size(20.dp))
                            else RadioButton(checked, onClick = null, modifier = Modifier.size(20.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(part.title, style = MaterialTheme.typography.bodyMedium)
                                if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
