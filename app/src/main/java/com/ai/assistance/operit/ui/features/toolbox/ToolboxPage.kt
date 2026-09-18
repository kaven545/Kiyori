package com.ai.assistance.operit.ui.features.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.data.preferences.ToolboxDisplayPreferences
import com.ai.assistance.operit.data.preferences.ToolboxPreferences
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.main.navigation.LocalAppNavigationModel
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import com.kiyori.design.theme.KiyoriAccentTheme
import com.kiyori.design.theme.kiyoriSemanticToneForStableId
import com.kiyori.design.theme.resolveColors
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
    searching: Boolean,
    onSearchChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tools = rememberToolboxCatalog()
    val preferences = rememberToolboxPreferences()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var previousQuery by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<ToolboxItem?>(null) }
    val listState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    fun closeSearch() { onSearchChange(false); query = ""; focus.clearFocus() }
    BackHandler(active && searching) { closeSearch() }
    LaunchedEffect(searching, active) {
        if (active) { if (searching) requester.requestFocus() else focus.clearFocus() }
    }
    // 搜索条件改变回到首项；工具打开/返回不会清空条件或列表位置。
    LaunchedEffect(query) {
        // 重进组合时会再次启动 effect；仅真实改词才滚到顶部，工具返回保留原位置。
        if (previousQuery != query) { searchState.scrollToItem(0); previousQuery = query }
    }
    LaunchedEffect(tools, menuId) {
        if (menuId != null && tools.none { it.id == menuId }) menuId = null
        if (details != null && tools.none { it.id == details?.id }) details = null
    }
    val open: (ToolboxItem) -> Unit = { tool ->
        focus.clearFocus()
        if (tool.id == DOCUMENT_TOOL_ID) onOpenDocument() else tool.entry?.let(onOpenTool)
    }

    KiyoriAccentTheme {
        Surface(modifier.fillMaxSize()) {
            // Shell 决定全屏呈现；搜索与 AI 来源不占用底栏留白。
            Column(Modifier.safeDrawingPadding().imePadding().padding(bottom = if (!searching && onBack == null) 72.dp else 0.dp)) {
                TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = {
                        if (searching) TextField(query, { query = it }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().focusRequester(requester),
                            placeholder = { Text("搜索名称或用途", style = MaterialTheme.typography.bodyMedium) },
                            textStyle = MaterialTheme.typography.bodyLarge,
                            shape = MaterialTheme.shapes.large,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
                        else Text("工具箱", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    },
                    navigationIcon = {
                        if (searching || onBack != null) IconButton(onClick = { if (searching) closeSearch() else onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, if (searching) "退出搜索" else "返回 AI")
                        }
                    },
                    actions = {
                        if (searching) {
                            if (query.isNotEmpty()) IconButton(onClick = { query = ""; requester.requestFocus() }) {
                                Icon(Icons.Outlined.Close, "清空搜索", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        else {
                            IconButton(onClick = { onSearchChange(true) }) { Icon(Icons.Outlined.Search, "搜索工具", tint = MaterialTheme.colorScheme.primary) }
                            IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, "工具箱设置", tint = MaterialTheme.colorScheme.primary) }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
                ToolboxPreferenceNotice(preferences)
                val matches = remember(tools, query) { tools.filter { it.matches(query) } }
                LazyColumn(state = if (searching) searchState else listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    modifier = Modifier.weight(1f)) {
                    if (searching) {
                        item("search") {
                            Text(if (query.isBlank()) "全部工具 · ${tools.size}" else "找到 ${matches.size} 个工具", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (matches.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Outlined.SearchOff, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("未找到相关工具", style = MaterialTheme.typography.titleMedium)
                                Text("试试更短的名称，或输入 PDF、朗读等用途。", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { query = ""; requester.requestFocus() }) { Text("查看全部工具") }
                            }
                            ToolboxChips(matches, open, { menuId = it.id })
                        }
                    } else {
                        item("favorites") {
                            ToolboxSectionTitle("常用工具", preferences.value?.collapsed?.contains("favorites") == true,
                                enabled = preferences.value != null && !preferences.saving,
                                onToggle = { scope.launch { preferences.save { toggleCategory("favorites") } } },
                                action = { TextButton(onClick = { editing = true }, enabled = preferences.value != null) {
                                    Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("管理")
                                } })
                            if (preferences.value?.collapsed?.contains("favorites") != true) {
                                val favorites = orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
                                if (preferences.value != null && favorites.isEmpty()) OutlinedButton(onClick = { editing = true }) {
                                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("添加常用工具")
                                }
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
            KiyoriModalBottomDrawer(onDismissRequest = { menuId = null; afterDismiss?.invoke() },
                confirmDismiss = { !preferences.saving }) { dismiss ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToolboxToolIcon(tool)
                        Column { Text(tool.title, style = MaterialTheme.typography.titleMedium)
                            Text(tool.category.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    ToolboxMenuAction("打开工具", Icons.AutoMirrored.Outlined.OpenInNew, enabled = !preferences.saving,
                        onClick = { if (!preferences.saving) { afterDismiss = { open(tool) }; dismiss() } })
                    val favorite = tool.id in preferences.value?.favorites.orEmpty()
                    ToolboxMenuAction(if (favorite) "移出常用" else "添加到常用", if (favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { scope.launch {
                            preferences.save { updateFavorites { if (tool.id in it) it - tool.id else it + tool.id } }
                            if (preferences.error == null) dismiss()
                        } })
                    ToolboxPreferenceNotice(preferences)
                    ToolboxMenuAction("工具说明", Icons.Outlined.Info, enabled = !preferences.saving,
                        onClick = { if (!preferences.saving) { afterDismiss = { details = tool }; dismiss() } })
                    TextButton(onClick = dismiss, enabled = !preferences.saving, modifier = Modifier.fillMaxWidth()) { Text("取消") }
                }
            }
        }
        details?.takeIf { active }?.let { tool ->
            AlertDialog(onDismissRequest = { details = null }, icon = { ToolboxToolIcon(tool) }, title = { Text(tool.title) },
                text = { Text(tool.description.ifBlank { "此工具由已启用的扩展提供。" }, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolboxChips(tools: List<ToolboxItem>, onOpen: (ToolboxItem) -> Unit, onMenu: (ToolboxItem) -> Unit) {
    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tools.forEach { tool -> key(tool.id) {
            val colors = kiyoriSemanticToneForStableId(tool.id).resolveColors()
            // 胶囊视觉约 38dp，独立触控区域至少 48dp；不牺牲大字体与无障碍来提高密度。
            Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).combinedClickable(role = Role.Button, onClick = { onOpen(tool) },
                onLongClickLabel = "${tool.title}的更多操作", onLongClick = { onMenu(tool) }), contentAlignment = Alignment.Center) {
                Surface(shape = CircleShape, color = colors.container, border = BorderStroke(0.5.dp, colors.icon.copy(alpha = 0.16f))) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(tool.icon, null, Modifier.size(18.dp), tint = colors.icon)
                        Text(tool.title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(max = 224.dp),
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        } }
    }
}

@Composable
private fun ToolboxSectionTitle(title: String, collapsed: Boolean, enabled: Boolean, onToggle: () -> Unit,
    action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).semantics { stateDescription = if (collapsed) "已折叠" else "已展开" }
            .clickable(enabled = enabled, role = Role.Button, onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(19.dp).background(MaterialTheme.colorScheme.primary))
            Text(title, Modifier.padding(start = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        action()
        IconButton(onClick = onToggle, enabled = enabled) { Icon(if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
            if (collapsed) "展开$title" else "折叠$title",
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)) }
    }
}

@Composable
private fun ToolboxToolIcon(tool: ToolboxItem) {
    val colors = kiyoriSemanticToneForStableId(tool.id).resolveColors()
    Surface(shape = MaterialTheme.shapes.medium, color = colors.container) {
        Icon(tool.icon, null, Modifier.padding(10.dp).size(22.dp), tint = colors.icon)
    }
}

@Composable
private fun ToolboxMenuAction(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 12.dp)) {
        Icon(icon, null, Modifier.size(22.dp)); Spacer(Modifier.width(16.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun ToolboxPreferenceNotice(state: ToolboxPreferenceState) {
    if (state.error != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(state.error.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { state.error = null; if (state.value == null) state.reload++ }) {
            Text(if (state.value == null) "重新读取" else "关闭提示")
        }
    } else if (state.value == null) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
internal fun ToolboxFavoritesEditor(tools: List<ToolboxItem>, preferences: ToolboxPreferenceState, onDismiss: () -> Unit) = KiyoriAccentTheme {
    val scope = rememberCoroutineScope()
    val favorites = orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !preferences.saving }) { dismiss ->
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("管理常用工具", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = dismiss, enabled = !preferences.saving) { Text("完成") }
            }
            ToolboxPreferenceNotice(preferences)
            Text("使用箭头调整顺序，常用工具会同步到工具箱首页。", Modifier.padding(bottom = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (favorites.isEmpty() && preferences.value != null) item { Text("还没有常用工具，从下方添加。", Modifier.padding(16.dp)) }
                items(favorites, key = { it.id }) { tool ->
                    val index = favorites.indexOf(tool)
                    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow) {
                      Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ToolboxToolIcon(tool)
                            Text(tool.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Text("${index + 1}", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                onClick = { scope.launch { preferences.save { updateFavorites { moveToolboxFavorite(it, tool.id, favorites[index - 1].id) } } } },
                                enabled = index > 0 && !preferences.saving) { Icon(Icons.Outlined.ArrowUpward, "上移${tool.title}") }
                            IconButton(colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                onClick = { scope.launch { preferences.save { updateFavorites { moveToolboxFavorite(it, tool.id, favorites[index + 1].id) } } } },
                                enabled = index < favorites.lastIndex && !preferences.saving) { Icon(Icons.Outlined.ArrowDownward, "下移${tool.title}") }
                            IconButton(colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                onClick = { scope.launch { preferences.save { updateFavorites { it - tool.id } } } },
                                enabled = !preferences.saving) { Icon(Icons.Outlined.RemoveCircleOutline, "移出常用：${tool.title}") }
                        }
                      }
                    }
                }
                item { HorizontalDivider(); Text("添加工具", Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall) }
                items(tools.filter { it.id !in preferences.value?.favorites.orEmpty() }, key = { "add:${it.id}" }) { tool ->
                    TextButton(onClick = { scope.launch { preferences.save { updateFavorites { it + tool.id } } } },
                        enabled = preferences.value != null && !preferences.saving, modifier = Modifier.fillMaxWidth()) {
                        ToolboxToolIcon(tool); Spacer(Modifier.width(12.dp)); Text(tool.title, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                        Icon(Icons.Outlined.AddCircleOutline, "添加到常用", Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}
