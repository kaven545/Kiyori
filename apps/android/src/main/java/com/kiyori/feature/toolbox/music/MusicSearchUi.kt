package com.kiyori.feature.toolbox.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.ui.components.SearchHistoryClearConfirmationDialog
import com.kiyori.ui.components.SearchHistoryTag
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MUSIC_SEARCH_SOURCES
import com.kiyori.runtime.player.MusicCatalogApi
import com.kiyori.runtime.player.MusicCatalogEntry
import com.kiyori.runtime.player.MusicSearchType
import com.kiyori.runtime.player.MusicWorkspace

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicBrowseTopBar(workspace: MusicWorkspace, onMenu: () -> Unit) {
    TopAppBar(
        // 父容器已消费状态栏，只留一个与 AI 对话相同的标准工具栏。
        windowInsets = WindowInsets(0),
        title = { Text(if (workspace.tab == "搜索") "在线音乐" else workspace.tab,
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, "打开音乐导航", Modifier.size(KiyoriSearchGeometry.icon.dp)) } },
        actions = {
            if (workspace.tab == "搜索") Row(Modifier.widthIn(max = 208.dp).horizontalScroll(rememberScrollState())) {
                MusicSearchType.entries.forEach { type ->
                    val selected = workspace.searchType == type
                    Column(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                        .semantics { this.selected = selected }
                        .clickable(role = Role.Tab) { workspace.selectSearchType(type) }
                        .padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Text(type.label, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        HorizontalDivider(Modifier.width(18.dp), thickness = 2.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                    }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
internal fun MusicSourceSelector(workspace: MusicWorkspace) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.heightIn(min = 30.dp).clickable(role = Role.Button) { expanded = true }, verticalAlignment = Alignment.CenterVertically) {
            Text(MUSIC_SEARCH_SOURCES[workspace.platform].orEmpty(), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ArrowDropDown, "选择搜索平台", Modifier.size(18.dp))
        }
        DropdownMenu(expanded, { expanded = false }) {
            MUSIC_SEARCH_SOURCES.forEach { (id, name) ->
                val enabled = id == "all" || id in workspace.searchType.sources()
                DropdownMenuItem(
                    text = { Column { Text(name); if (!enabled) Text("暂不支持${workspace.searchType.label}搜索", style = MaterialTheme.typography.labelSmall) } },
                    enabled = enabled,
                    trailingIcon = { if (workspace.platform == id) Icon(Icons.Filled.Check, "已选择") },
                    onClick = { expanded = false; workspace.selectPlatform(id) },
                )
            }
        }
    }
}

/** 沿用浏览器的标签与清空弹窗；删除在“完成”时提交，Back 撤销编辑。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusicSearchHistory(workspace: MusicWorkspace, active: Boolean, onSearch: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val incognito = !workspace.flag("search.history")
    LaunchedEffect(incognito, workspace.searches.isEmpty()) {
        if (incognito || workspace.searches.isEmpty()) { editing = false; deleted = emptySet(); confirm = false }
    }
    BackHandler(editing && active) { editing = false; deleted = emptySet(); confirm = false }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        // 普通态与编辑态使用同一固定槽位，避免 TextButton 的最小高度使整组向下移动。
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索历史", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            IconToggleButton(checked = incognito, onCheckedChange = { workspace.setting("search.history", !it) },
                enabled = workspace.canEdit, modifier = Modifier.size(48.dp).semantics {
                    stateDescription = if (incognito) "无痕模式已开启，不记录搜索历史" else "无痕模式已关闭"
                }) {
                Icon(if (incognito) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "无痕模式", Modifier.size(22.dp),
                    tint = if (incognito) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            if (!incognito && workspace.searches.isNotEmpty()) {
                if (editing) {
                    TextButton(onClick = { confirm = true }, enabled = workspace.canEdit, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) { Text("清空", style = MaterialTheme.typography.bodyMedium) }
                    VerticalDivider(Modifier.height(12.dp))
                    TextButton(onClick = { workspace.removeSearches(deleted); deleted = emptySet(); editing = false }, enabled = workspace.canEdit,
                        modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) { Text("完成", style = MaterialTheme.typography.bodyMedium) }
                } else IconButton(onClick = { deleted = emptySet(); editing = true }, enabled = workspace.canEdit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.DeleteOutline, "编辑搜索历史", Modifier.size(24.dp))
                }
            }
        }
        if (incognito) Text("无痕模式已开启，不记录搜索历史", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (workspace.searches.isEmpty()) Text("暂无搜索历史", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            workspace.searches.filterNot { it in deleted }.forEach { term ->
                key(term) {
                    SearchHistoryTag(
                        text = term,
                        isEditing = editing,
                        onOpen = { onSearch(term) },
                        onDelete = { workspace.removeSearches(setOf(term)) },
                        reserveDeleteSpace = true,
                    )
                }
            }
        }
    }
    if (confirm && active) SearchHistoryClearConfirmationDialog(
        onDismiss = { confirm = false },
        onConfirm = { workspace.clearSearches(); confirm = false; editing = false; deleted = emptySet() },
    )
}

@Composable
internal fun MusicCatalogRow(entry: MusicCatalogEntry, onOpen: () -> Unit) {
    ListItem(
        headlineContent = { Text(MusicCatalogApi.clean(entry.title), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOf(MUSIC_SEARCH_SOURCES[entry.source], MusicCatalogApi.clean(entry.subtitle)).filterNot { it.isNullOrBlank() }.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = { MusicCover(entry.cover, Modifier.size(48.dp)) },
        trailingContent = { Icon(Icons.Filled.ChevronRight, "打开${entry.type.label}") },
        modifier = Modifier.clickable(onClick = onOpen),
    )
}
