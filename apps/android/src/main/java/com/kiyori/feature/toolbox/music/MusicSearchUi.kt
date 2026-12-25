package com.kiyori.feature.toolbox.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriGlassIconButton
import com.kiyori.ui.components.SearchHistoryClearConfirmationDialog
import com.kiyori.ui.components.SearchHistoryTag
import com.kiyori.ui.components.KiyoriSearchHistoryHeader

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicBrowseTopBar(workspace: MusicWorkspace, onMenu: () -> Unit) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        color = mist.chromeFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column {
            TopAppBar(
                // 顶栏材质延伸至系统状态栏区域，内容区单次消费 statusBars 安全距。
                windowInsets = WindowInsets.statusBars,
                title = {
                    Column {
                        Text(
                            if (workspace.tab == "搜索") "在线音乐" else workspace.tab,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    KiyoriGlassIconButton(
                        icon = Icons.Filled.Menu,
                        contentDescription = "打开音乐导航",
                        onClick = onMenu,
                    )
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
            HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
        }
    }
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
        Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (id, label) ->
            val active = workspace.platform == id
            Surface(
                shape = KiyoriUiShapes.control,
                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.clip(KiyoriUiShapes.control)
                    .selectable(selected = active, role = Role.RadioButton) { workspace.selectPlatform(id) }
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp).wrapContentHeight(),
            ) {
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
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
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column {
            suggestions.forEachIndexed { index, term ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(term) }.heightIn(min = 48.dp)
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
    LaunchedEffect(workspace.platform, active) {
        if (active) workspace.loadHotSearches()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MusicSearchHistoryEditor(
            searches = workspace.searches,
            incognito = !workspace.flag("search.history"),
            active = active,
            canEdit = workspace.canEdit,
            onIncognitoChange = { workspace.setting("search.history", !it) },
            onSearch = onSearch,
            onRemove = workspace::removeSearches,
            onClear = workspace::clearSearches,
        )

        // 实时热搜区
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Whatshot, null, Modifier.size(18.dp), tint = KiyoriSemanticTone.RED.resolveColors().icon)
            Spacer(Modifier.width(6.dp))
            Text("热门搜索", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(
                onClick = { workspace.loadHotSearches(force = true) },
                enabled = !workspace.hotSearchesLoading,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.Refresh, "刷新热搜", Modifier.size(20.dp))
            }
        }
        if (workspace.hotSearchesLoading && workspace.hotSearches.isEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (workspace.hotSearches.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                workspace.hotSearches.forEachIndexed { idx, term ->
                    val hotColor = if (idx < 3) KiyoriSemanticTone.RED.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.clip(KiyoriUiShapes.control)
                            .clickable(role = Role.Button) { onSearch(term) }
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp).wrapContentHeight(),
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
}

@Composable
internal fun MusicSearchHistoryEditor(
    searches: List<String>,
    incognito: Boolean,
    active: Boolean,
    canEdit: Boolean,
    onIncognitoChange: (Boolean) -> Unit,
    onSearch: (String) -> Unit,
    onRemove: (Set<String>) -> Unit,
    onClear: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleted by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    fun cancelEditing() {
        editing = false
        deleted = emptyList()
        confirm = false
    }
    LaunchedEffect(incognito, searches) {
        if (incognito || searches.isEmpty()) cancelEditing()
        else deleted = deleted.filter { it in searches }
    }
    BackHandler(editing && active) { if (confirm) confirm = false else cancelEditing() }
    KiyoriSearchHistoryHeader(
        hasHistory = !incognito && searches.isNotEmpty(),
        isEditing = editing,
        enabled = canEdit,
        pendingCount = deleted.size,
        onEdit = { deleted = emptyList(); editing = true },
        onClear = { confirm = true },
        onDone = {
            val selected = deleted.intersect(searches.toSet())
            if (selected.isNotEmpty()) onRemove(selected)
            cancelEditing()
        },
        leadingAction = {
            IconToggleButton(
                checked = incognito,
                onCheckedChange = onIncognitoChange,
                enabled = canEdit,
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
        },
    )
    when {
        incognito -> Text("无痕模式已开启，不记录搜索历史", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        searches.isEmpty() -> Text(stringResource(R.string.web_session_no_search_history),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            searches.filterNot { it in deleted }.forEach { term ->
                key(term) {
                    SearchHistoryTag(
                        text = term,
                        isEditing = editing,
                        enabled = !editing || canEdit,
                        onOpen = { onSearch(term) },
                        onDelete = { deleted = deleted + term },
                    )
                }
            }
        }
    }
    if (confirm && active && canEdit && !incognito) SearchHistoryClearConfirmationDialog(
        onDismiss = { confirm = false },
        onConfirm = { onClear(); cancelEditing() },
    )
}

@Composable
internal fun MusicCatalogRow(entry: MusicCatalogEntry, onOpen: () -> Unit) {
    Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MusicCover(entry.cover, Modifier.size(48.dp).clip(KiyoriUiShapes.control))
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
