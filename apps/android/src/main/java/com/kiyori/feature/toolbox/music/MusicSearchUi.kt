package com.kiyori.feature.toolbox.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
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
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.SearchHistoryClearConfirmationDialog
import com.kiyori.ui.components.SearchHistoryTag
import com.kiyori.ui.components.KiyoriSearchHistoryHeader

@Composable
internal fun MusicBrowseTopBar(workspace: MusicWorkspace, onBack: () -> Unit, onDownload: () -> Unit,
    onSettings: () -> Unit, onClose: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    com.kiyori.ui.components.KiyoriCompactTopBar(
        title = when (workspace.tab) {
            "搜索" -> "在线音乐"
            "我的列表" -> "我的音乐"
            "歌单" -> "导入歌单"
            else -> workspace.tab
        },
        onBack = onBack,
        actions = {
            if (!musicLibraryChild(workspace.tab) && workspace.catalogEntry == null) {
                IconButton(onClick = onDownload) { Icon(Icons.Outlined.Download, "下载管理") }
            }
            IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, "更多操作") }
        },
    )
    if (more) MusicDrawerEx("音乐", onDismiss = { more = false }) { _, closeThen ->
        MusicActionRow("音乐设置", Icons.Outlined.Settings, KiyoriSemanticTone.BLUE) { closeThen(onSettings) }
        MusicActionRow("停止播放并关闭音乐播放器", Icons.Outlined.Stop, KiyoriSemanticTone.RED) { closeThen(onClose) }
    }
}

@Composable
internal fun MusicSourceSelector(workspace: MusicWorkspace) {
    var expanded by remember { mutableStateOf(false) }
    val defaultPlatform = workspace.defaultSearchPlatform()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Box {
        Row(
            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button) { focus.clearFocus(); expanded = true },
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
        if (expanded) MusicDrawerEx("搜索来源", onDismiss = { expanded = false }) { _, closeThen ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup()) {
                MUSIC_SEARCH_SOURCES.forEach { (id, name) ->
                    val enabled = id == "all" || id in workspace.searchType.sources()
                    val selected = workspace.platform == id
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected, enabled = enabled, role = Role.RadioButton,
                            onClick = { closeThen { workspace.selectPlatform(id) } })
                        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        if (!enabled) Text("不支持${workspace.searchType.label}", style = MaterialTheme.typography.labelSmall)
                        if (id == defaultPlatform) Text("默认", style = MaterialTheme.typography.labelMedium)
                        RadioButton(selected, onClick = null, enabled = enabled, modifier = Modifier.padding(12.dp))
                    }
                }
                if (workspace.canEdit && workspace.platform != defaultPlatform) {
                    TextButton(onClick = { closeThen { workspace.setDefaultSearchPlatform(workspace.platform) } },
                        modifier = Modifier.fillMaxWidth()) {
                        Text("将「${MUSIC_SEARCH_SOURCES[workspace.platform]}」设为默认搜索源")
                    }
                }
            }
        }
    }
}

internal fun rankedMusicTerms(terms: List<String>) = terms.withIndex()
    .filter { it.value.isNotBlank() }
    .distinctBy { it.value.filterNot(Char::isWhitespace) }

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
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Whatshot, null, Modifier.size(18.dp), tint = KiyoriSemanticTone.RED.resolveColors().icon)
            Spacer(Modifier.width(6.dp))
            Text(if (workspace.platform == "all") "热门搜索 · 网易云" else "热门搜索", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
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
            val ranked = remember(workspace.hotSearches) { rankedMusicTerms(workspace.hotSearches) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 300.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 1 else 2
                Column {
                    ranked.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { (index, term) ->
                                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable { onSearch(term) },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text("${index + 1}", Modifier.widthIn(min = 26.dp), style = MaterialTheme.typography.labelLarge,
                                        color = if (index < 3) KiyoriSemanticTone.RED.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(term, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (row.size < columns) Spacer(Modifier.weight(1f))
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
