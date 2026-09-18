package com.ai.assistance.operit.ui.features.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.data.preferences.ToolboxDisplayPreferences
import com.ai.assistance.operit.data.preferences.ToolboxPreferences
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.main.navigation.LocalAppNavigationModel
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Stable
internal class ToolboxPreferenceState(val store: ToolboxPreferences) {
    var value by mutableStateOf<ToolboxDisplayPreferences?>(null)
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    suspend fun save(block: suspend ToolboxPreferences.() -> Unit) {
        if (saving || value == null) return
        saving = true
        try { store.block(); error = null }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            KiyoriLogger.e("ToolboxPreferences", "Unable to save display preferences", error)
            this.error = "保存工具箱设置失败，请重试。"
        }
        finally { saving = false }
    }
}

@Composable
internal fun rememberToolboxPreferences(): ToolboxPreferenceState {
    val context = LocalContext.current
    val state = remember { ToolboxPreferenceState(ToolboxPreferences(context)) }
    LaunchedEffect(state.reload) {
        try { state.store.data.collect { state.value = it; state.error = null } }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            KiyoriLogger.e("ToolboxPreferences", "Unable to read display preferences", error)
            state.value = null; state.error = "无法读取工具箱设置。"
        }
    }
    return state
}

@Composable
internal fun rememberToolboxCatalog(): List<ToolboxItem> {
    val model = LocalAppNavigationModel.current
    return remember(model) { buildToolboxCatalog(model?.navigationEntries.orEmpty()) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxPage(
    onOpenDocument: () -> Unit,
    onOpenTool: (NavigationEntrySpec) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: (() -> Unit)?,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val tools = rememberToolboxCatalog()
    val preferences = rememberToolboxPreferences()
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<ToolboxItem?>(null) }
    val listState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    fun closeSearch() { searching = false; query = ""; focus.clearFocus() }
    BackHandler(active && searching) { closeSearch() }
    LaunchedEffect(searching, active) {
        if (active) { if (searching) requester.requestFocus() else focus.clearFocus() }
    }
    val open: (ToolboxItem) -> Unit = { tool ->
        focus.clearFocus()
        if (tool.id == DOCUMENT_TOOL_ID) onOpenDocument() else tool.entry?.let(onOpenTool)
    }

    KiyoriBrowserTheme {
        Surface(modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(bottom = 72.dp)) {
                TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = {
                        if (searching) TextField(query, { query = it }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().focusRequester(requester),
                            placeholder = { Text("搜索工具", fontSize = 14.sp) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                            colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface))
                        else Text("工具箱", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    },
                    navigationIcon = {
                        if (searching || onBack != null) IconButton(onClick = { if (searching) closeSearch() else onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, if (searching) "退出搜索" else "返回 AI")
                        }
                    },
                    actions = {
                        if (searching) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "清空搜索") }
                        else {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "搜索工具") }
                            IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, "工具箱设置") }
                        }
                    },
                )
                ToolboxPreferenceNotice(preferences)
                val matches = remember(tools, query) { tools.filter { it.matches(query) } }
                LazyColumn(state = if (searching) searchState else listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    modifier = Modifier.weight(1f)) {
                    if (searching) {
                        item("search") {
                            Text("${matches.size} 个工具", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (matches.isEmpty()) Text("没有找到匹配的工具，试试名称或用途关键词。", Modifier.padding(vertical = 24.dp))
                            ToolboxChips(matches, open, { menuId = it.id })
                        }
                    } else {
                        item("favorites") {
                            ToolboxSectionTitle("常用工具", preferences.value?.collapsed?.contains("favorites") == true,
                                enabled = preferences.value != null && !preferences.saving,
                                onToggle = { scope.launch { preferences.save { toggleCategory("favorites") } } },
                                action = { TextButton(onClick = { editing = true }, enabled = preferences.value != null) { Text("编辑") } })
                            if (preferences.value?.collapsed?.contains("favorites") != true) {
                                val favorites = orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
                                if (preferences.value != null && favorites.isEmpty()) Text("长按工具可添加到常用。", Modifier.padding(bottom = 12.dp),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                ToolboxChips(favorites, open, { menuId = it.id })
                            }
                        }
                        ToolboxCategory.entries.forEach { category ->
                            val items = tools.filter { it.category == category }
                            if (items.isNotEmpty()) item(category.name) {
                                ToolboxSectionTitle(category.title, preferences.value?.collapsed?.contains(category.name) == true,
                                    enabled = preferences.value != null && !preferences.saving,
                                    onToggle = { scope.launch { preferences.save { toggleCategory(category.name) } } })
                                if (preferences.value?.collapsed?.contains(category.name) != true) ToolboxChips(items, open, { menuId = it.id })
                            }
                        }
                    }
                }
            }
        }
        if (editing && active) ToolboxFavoritesEditor(tools, preferences, onDismiss = { editing = false })
        tools.firstOrNull { it.id == menuId }?.takeIf { active }?.let { tool ->
            var afterDismiss by remember(tool.id) { mutableStateOf<(() -> Unit)?>(null) }
            KiyoriModalBottomDrawer(onDismissRequest = { menuId = null; afterDismiss?.invoke() }) { dismiss ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Text(tool.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 16.dp))
                    TextButton(onClick = { afterDismiss = { open(tool) }; dismiss() }, modifier = Modifier.fillMaxWidth()) { Text("打开工具") }
                    val favorite = tool.id in preferences.value?.favorites.orEmpty()
                    TextButton(onClick = { scope.launch { preferences.save { updateFavorites { if (tool.id in it) it - tool.id else it + tool.id } } }; dismiss() },
                        enabled = preferences.value != null && !preferences.saving, modifier = Modifier.fillMaxWidth()) {
                        Text(if (favorite) "移出常用" else "添加到常用")
                    }
                    TextButton(onClick = { afterDismiss = { details = tool }; dismiss() }, modifier = Modifier.fillMaxWidth()) { Text("查看说明") }
                    TextButton(onClick = dismiss, modifier = Modifier.fillMaxWidth()) { Text("取消") }
                }
            }
        }
        details?.takeIf { active }?.let { tool ->
            AlertDialog(onDismissRequest = { details = null }, title = { Text(tool.title) },
                text = { Text(tool.description.ifBlank { "此工具由已启用的扩展提供。" }, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolboxChips(tools: List<ToolboxItem>, onOpen: (ToolboxItem) -> Unit, onMenu: (ToolboxItem) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tools.forEach { tool -> key(tool.id) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.heightIn(min = 48.dp).combinedClickable(role = Role.Button, onClick = { onOpen(tool) },
                    onLongClickLabel = "工具操作", onLongClick = { onMenu(tool) }).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(tool.icon, null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(tool.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = 240.dp))
                }
            }
        } }
    }
}

@Composable
private fun ToolboxSectionTitle(title: String, collapsed: Boolean, enabled: Boolean, onToggle: () -> Unit,
    action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).semantics { stateDescription = if (collapsed) "已折叠" else "已展开" }
            .clickable(enabled = enabled, role = Role.Button, onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(19.dp).background(MaterialTheme.colorScheme.primary))
            Text(title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        action()
        IconButton(onClick = onToggle, enabled = enabled) { Icon(if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
            if (collapsed) "展开$title" else "折叠$title") }
    }
}

@Composable
internal fun ToolboxPreferenceNotice(state: ToolboxPreferenceState) {
    if (state.error != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(state.error.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { state.error = null; state.reload++ }) { Text("重新读取") }
    } else if (state.value == null) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
internal fun ToolboxFavoritesEditor(tools: List<ToolboxItem>, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val favorites = orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("管理常用工具", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = dismiss) { Text("完成") }
            }
            ToolboxPreferenceNotice(preferences)
            LazyColumn(Modifier.weight(1f)) {
                if (favorites.isEmpty()) item { Text("从下方添加常用工具。", Modifier.padding(16.dp)) }
                items(favorites, key = { it.id }) { tool ->
                    val index = favorites.indexOf(tool)
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(tool.title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = { scope.launch { preferences.save { updateFavorites { moveToolboxFavorite(it, tool.id, favorites[index - 1].id) } } } },
                                enabled = index > 0 && !preferences.saving) { Icon(Icons.Outlined.ArrowUpward, "上移${tool.title}") }
                            IconButton(onClick = { scope.launch { preferences.save { updateFavorites { moveToolboxFavorite(it, tool.id, favorites[index + 1].id) } } } },
                                enabled = index < favorites.lastIndex && !preferences.saving) { Icon(Icons.Outlined.ArrowDownward, "下移${tool.title}") }
                            IconButton(onClick = { scope.launch { preferences.save { updateFavorites { it - tool.id } } } },
                                enabled = !preferences.saving) { Icon(Icons.Outlined.RemoveCircleOutline, "移出常用：${tool.title}") }
                        }
                    }
                }
                item { HorizontalDivider(); Text("添加工具", Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall) }
                items(tools.filter { it.id !in preferences.value?.favorites.orEmpty() }, key = { "add:${it.id}" }) { tool ->
                    TextButton(onClick = { scope.launch { preferences.save { updateFavorites { it + tool.id } } } },
                        enabled = preferences.value != null && !preferences.saving, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text(tool.title, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
