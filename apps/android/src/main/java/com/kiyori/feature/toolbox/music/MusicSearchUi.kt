package com.kiyori.feature.toolbox.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.SearchHistoryClearConfirmationDialog
import com.kiyori.ui.components.SearchHistoryTag

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicBrowseTopBar(workspace: MusicWorkspace, onMenu: () -> Unit) {
    TopAppBar(
        // 父容器已消费状态栏，只留一个与 AI 对话相同的标准工具栏。
        windowInsets = WindowInsets(0),
        title = {
            Column {
                Text(
                    if (workspace.tab == "搜索") "在线音乐" else workspace.tab,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.Menu, "打开音乐导航", Modifier.size(KiyoriSearchGeometry.icon.dp))
            }
        },
        actions = {
            if (workspace.tab == "搜索") Row(Modifier.widthIn(max = 208.dp).horizontalScroll(rememberScrollState())) {
                MusicSearchType.entries.forEach { type ->
                    val selected = workspace.searchType == type
                    Column(
                        Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                            .semantics { this.selected = selected }
                            .clickable(role = Role.Tab) { workspace.selectSearchType(type) }
                            .padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            type.label,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        HorizontalDivider(
                            Modifier.width(18.dp),
                            thickness = 2.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        )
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
    val defaultPlatform = workspace.defaultSearchPlatform()
    Box {
        Row(
            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button) { expanded = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                MUSIC_SEARCH_SOURCES[workspace.platform].orEmpty(),
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, "选择搜索平台", Modifier.size(18.dp))
        }
        DropdownMenu(expanded, { expanded = false }) {
            MUSIC_SEARCH_SOURCES.forEach { (id, name) ->
                val enabled = id == "all" || id in workspace.searchType.sources()
                val isDefault = id == defaultPlatform
                DropdownMenuItem(
                    text = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(name)
                                if (isDefault) {
                                    Text(
                                        "默认",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (!enabled) Text("暂不支持${workspace.searchType.label}搜索", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    enabled = enabled,
                    trailingIcon = { if (workspace.platform == id) Icon(Icons.Filled.Check, "已选择", tint = MaterialTheme.colorScheme.primary) },
                    onClick = { expanded = false; workspace.selectPlatform(id) },
                )
            }
            if (workspace.canEdit && workspace.platform != defaultPlatform) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        Text(
                            "将「${MUSIC_SEARCH_SOURCES[workspace.platform]}」设为默认搜索源",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.StarOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
                    onClick = {
                        expanded = false
                        workspace.setDefaultSearchPlatform(workspace.platform)
                    },
                )
            }
        }
    }
}

/** 搜索框下方的快捷平台切换胶囊栏，一键切换聚合或各独立音乐平台。 */
@Composable
internal fun MusicSearchPlatformBar(workspace: MusicWorkspace) {
    val available = workspace.searchType.sources()
    val items = listOf("all" to "聚合") + listOf("wy" to "网易云", "tx" to "QQ", "kg" to "酷狗", "kw" to "酷我", "mg" to "咪咕")
        .filter { it.first in available }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (id, label) ->
            val active = workspace.platform == id
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    if (active) 1.dp else 0.5.dp,
                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { workspace.selectPlatform(id) },
            ) {
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 输入防抖联想词卡片，点击即刻搜索。 */
@Composable
internal fun MusicSearchSuggestions(suggestions: List<String>, onPick: (String) -> Unit) {
    if (suggestions.isEmpty()) return
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column {
            suggestions.forEachIndexed { index, term ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onPick(term) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Search, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(term, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.NorthWest, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (index < suggestions.lastIndex) {
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

/** 沿用浏览器的标签与清空弹窗；删除在“完成”时提交，Back 撤销编辑；下方展示实时热搜榜。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusicSearchHistory(workspace: MusicWorkspace, active: Boolean, onSearch: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val incognito = !workspace.flag("search.history")
    LaunchedEffect(workspace.platform, active) {
        if (active) workspace.loadHotSearches()
    }
    LaunchedEffect(incognito, workspace.searches.isEmpty()) {
        if (incognito || workspace.searches.isEmpty()) { editing = false; deleted = emptySet(); confirm = false }
    }
    BackHandler(editing && active) { editing = false; deleted = emptySet(); confirm = false }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 普通态与编辑态使用同一固定槽位，避免 TextButton 的最小高度使整组向下移动。
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索历史", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            IconToggleButton(
                checked = incognito,
                onCheckedChange = { workspace.setting("search.history", !it) },
                enabled = workspace.canEdit,
                modifier = Modifier.size(48.dp).semantics {
                    stateDescription = if (incognito) "无痕模式已开启，不记录搜索历史" else "无痕模式已关闭"
                },
            ) {
                Icon(
                    if (incognito) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    "无痕模式",
                    Modifier.size(22.dp),
                    tint = if (incognito) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            if (!incognito && workspace.searches.isNotEmpty()) {
                if (editing) {
                    TextButton(onClick = { confirm = true }, enabled = workspace.canEdit, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) { Text("清空", style = MaterialTheme.typography.bodyMedium) }
                    VerticalDivider(Modifier.height(12.dp))
                    TextButton(
                        onClick = { workspace.removeSearches(deleted); deleted = emptySet(); editing = false },
                        enabled = workspace.canEdit,
                        modifier = Modifier.width(48.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) { Text("完成", style = MaterialTheme.typography.bodyMedium) }
                } else IconButton(onClick = { deleted = emptySet(); editing = true }, enabled = workspace.canEdit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.DeleteOutline, "编辑搜索历史", Modifier.size(24.dp))
                }
            }
        }
        if (incognito) Text("无痕模式已开启，不记录搜索历史", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (workspace.searches.isEmpty()) Text("暂无搜索历史", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        // 实时热搜区
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Whatshot, null, Modifier.size(18.dp), tint = KiyoriSemanticTone.RED.resolveColors().icon)
            Spacer(Modifier.width(6.dp))
            Text("热门搜索", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(
                onClick = { workspace.loadHotSearches(force = true) },
                enabled = !workspace.hotSearchesLoading,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Outlined.Refresh, "刷新热搜", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (workspace.hotSearchesLoading && workspace.hotSearches.isEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (workspace.hotSearches.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                workspace.hotSearches.forEachIndexed { idx, term ->
                    val hotColor = if (idx < 3) KiyoriSemanticTone.RED.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onSearch(term) },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text("${idx + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = hotColor)
                            Text(term, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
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
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MusicCover(entry.cover, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    MusicCatalogApi.clean(entry.title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MusicSourceBadge(entry.source)
                    val sub = MusicCatalogApi.clean(entry.subtitle)
                    if (sub.isNotBlank()) {
                        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Icon(Icons.Filled.ChevronRight, "打开${entry.type.label}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
