package com.ai.assistance.operit.ui.features.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.ToolboxDisplayPreferences
import com.ai.assistance.operit.data.preferences.ToolboxPreferences
import com.ai.assistance.operit.ui.components.KiyoriModalBottomDrawer
import com.ai.assistance.operit.ui.main.navigation.LocalAppNavigationModel
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import com.ai.assistance.operit.ui.main.shell.KiyoriCollapsingSettingsHeader
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsNavigationIcon
import com.ai.assistance.operit.ui.main.shell.KiyoriSettingsGroupCard
import com.ai.assistance.operit.ui.main.shell.calculateKiyoriSettingsHeaderFrame
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

@Stable
internal class ToolboxPreferenceState(val store: ToolboxPreferences) {
    var value by mutableStateOf<ToolboxDisplayPreferences?>(null)
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    suspend fun save(block: suspend ToolboxPreferences.() -> Unit): Boolean {
        if (saving || value == null) return false
        saving = true
        return try {
            store.block()
            // 等待持久值后再放开交互，避免拖拽草稿撤销时短暂回到旧顺序。
            value = store.data.first()
            error = null
            true
        }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            KiyoriLogger.e("ToolboxPreferences", "Unable to save display preferences", error)
            this.error = "保存工具箱设置失败，请重试。"
            false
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
    var editingGroup by rememberSaveable { mutableStateOf<String?>(null) }
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val palette = display.colors
    var movingId by rememberSaveable { mutableStateOf<String?>(null) }
    var coloringId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<ToolboxItem?>(null) }
    val listState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    fun showMenu(tool: ToolboxItem, group: String) {
        focus.clearFocus()
        menuGroup = group
        menuId = tool.id
    }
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
    LaunchedEffect(tools, menuId, coloringId, movingId, details?.id) {
        if (menuId != null && tools.none { it.id == menuId }) menuId = null
        if (coloringId != null && tools.none { it.id == coloringId }) coloringId = null
        if (movingId != null && tools.none { it.id == movingId }) movingId = null
        if (details != null && tools.none { it.id == details?.id }) details = null
    }
    val open: (ToolboxItem) -> Unit = { tool ->
        focus.clearFocus()
        if (tool.id == DOCUMENT_TOOL_ID) onOpenDocument() else tool.entry?.let(onOpenTool)
    }

    KiyoriSettingsTheme {
        Surface(modifier.fillMaxSize(), color = LocalKiyoriSettingsColors.current.pageBackground) {
            // Shell 决定全屏呈现；搜索与 AI 来源不占用底栏留白。
            Column(Modifier.safeDrawingPadding().imePadding().padding(bottom = if (!searching && onBack == null) 72.dp else 0.dp)) {
                if (!searching) KiyoriCollapsingSettingsHeader(
                    title = "工具箱",
                    onBack = { onBack?.invoke() },
                    navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                    navigationIconVisible = onBack != null,
                    // 外层已消费安全区；复用设置首页的固定标题几何，避免二次状态栏留白。
                    statusBarHeight = 0.dp,
                    frame = calculateKiyoriSettingsHeaderFrame(1f),
                    headerActionWidth = 96.dp,
                    headerAction = {
                        Row {
                            IconButton(onClick = { onSearchChange(true) }) {
                                Icon(Icons.Outlined.Search, "搜索工具", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = onOpenSettings) {
                                Icon(Icons.Outlined.Settings, "工具箱设置",
                                    tint = KiyoriSettingsHomeIconPalette.AI_ASSISTANT.resolveSettingsHomeIconColors().icon)
                            }
                        }
                    },
                ) else TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = {
                        ToolboxSearchField(query, { query = it }, requester, onSearch = { focus.clearFocus() })
                    },
                    navigationIcon = {
                        IconButton(onClick = { closeSearch() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "退出搜索")
                        }
                    },
                    actions = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = ""; requester.requestFocus() }) {
                            Icon(Icons.Outlined.Close, "清空搜索", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = LocalKiyoriSettingsColors.current.pageBackground),
                )
                ToolboxPreferenceNotice(preferences)
                val matches = remember(tools, query, display) {
                    searchToolboxItems(tools, display, query)
                }
                LazyColumn(state = if (searching) searchState else listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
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
                            ToolboxChips(matches, palette, open, { showMenu(it, toolboxGroupId(it, display)) })
                        }
                    } else {
                        item("favorites") {
                            ToolboxGroupCard {
                                val favorites = orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
                                ToolboxSectionTitle("常用工具", preferences.value?.collapsed?.contains(TOOLBOX_FAVORITES_GROUP) == true,
                                    count = favorites.size,
                                    enabled = preferences.value != null && !preferences.saving,
                                    onToggle = { scope.launch { preferences.save { toggleCategory(TOOLBOX_FAVORITES_GROUP) } } },
                                    onManage = { editingGroup = TOOLBOX_FAVORITES_GROUP })
                                if (preferences.value?.collapsed?.contains(TOOLBOX_FAVORITES_GROUP) != true) {
                                    if (preferences.value != null && favorites.isEmpty()) OutlinedButton(onClick = { editingGroup = TOOLBOX_FAVORITES_GROUP }, enabled = !preferences.saving) {
                                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("添加常用工具")
                                    }
                                    ToolboxChips(favorites, palette, open, { showMenu(it, TOOLBOX_FAVORITES_GROUP) })
                                }
                            }
                        }
                        display.layout.orderedGroups().forEach { category ->
                            val items = orderedToolboxGroup(tools, category.id, display)
                            if (items.isNotEmpty()) item(category.id) {
                                ToolboxGroupCard {
                                    ToolboxSectionTitle(category.title, preferences.value?.collapsed?.contains(category.id) == true,
                                        count = items.size,
                                        enabled = preferences.value != null && !preferences.saving,
                                        onToggle = { scope.launch { preferences.save { toggleCategory(category.id) } } },
                                        onManage = { editingGroup = category.id })
                                    if (preferences.value?.collapsed?.contains(category.id) != true) ToolboxChips(items, palette, open,
                                        { showMenu(it, category.id) })
                                }
                            }
                        }
                    }
                }
            }
        }
        tools.firstOrNull { it.id == movingId }?.takeIf { active }?.let { tool ->
            ToolboxMoveToolsDrawer(tools, preferences, setOf(tool.id), onDismiss = { movingId = null })
        }
        tools.firstOrNull { it.id == coloringId }?.takeIf { active }?.let { tool ->
            ToolboxColorPicker(tool, preferences, onDismiss = { coloringId = null })
        }
        editingGroup?.takeIf { active }?.let { group ->
            ToolboxGroupEditor(tools, preferences, group, palette, onDismiss = { editingGroup = null })
        }
        tools.firstOrNull { it.id == menuId }?.takeIf { active }?.let { tool ->
            val inFavorites = menuGroup == TOOLBOX_FAVORITES_GROUP
            val actualGroup = toolboxGroupId(tool, display)
            val groupTitle = if (inFavorites) "常用工具" else display.layout.orderedGroups().first { it.id == actualGroup }.title
            val groupItems = if (inFavorites) orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
                else orderedToolboxGroup(tools, actualGroup, display)
            val groupIds = groupItems.map { it.id }
            var afterDismiss by remember(tool.id) { mutableStateOf<(() -> Unit)?>(null) }
            KiyoriModalBottomDrawer(onDismissRequest = { menuId = null; afterDismiss?.invoke() },
                confirmDismiss = { !preferences.saving }) { dismiss ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToolboxToolIcon(tool, palette)
                        Column(Modifier.weight(1f)) { Text(tool.title, style = MaterialTheme.typography.titleMedium)
                            Text("排序范围：$groupTitle", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (preferences.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    ToolboxMenuAction("打开工具", Icons.AutoMirrored.Outlined.OpenInNew, enabled = !preferences.saving,
                        onClick = { if (!preferences.saving) { afterDismiss = { open(tool) }; dismiss() } })
                    val favorite = tool.id in preferences.value?.favorites.orEmpty()
                    ToolboxMenuAction(if (favorite) "移出常用" else "添加到常用", if (favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        tone = KiyoriSettingsHomeIconPalette.MUSIC_PLAYER,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { scope.launch {
                            if (preferences.save { updateFavorites { if (tool.id in it) it - tool.id else it + tool.id } }) dismiss()
                        } })
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    listOf(
                        Triple(ToolboxMove.FIRST, "置顶", Icons.Outlined.VerticalAlignTop),
                        Triple(ToolboxMove.LAST, "置底", Icons.Outlined.VerticalAlignBottom),
                        Triple(ToolboxMove.PREVIOUS, "前移", Icons.Outlined.ArrowUpward),
                        Triple(ToolboxMove.NEXT, "后移", Icons.Outlined.ArrowDownward),
                    ).forEach { (move, label, icon) ->
                        val tone = when (move) {
                            ToolboxMove.FIRST -> KiyoriSettingsHomeIconPalette.MINI_APP
                            ToolboxMove.LAST -> KiyoriSettingsHomeIconPalette.DATA_BACKUP
                            ToolboxMove.PREVIOUS -> KiyoriSettingsHomeIconPalette.DOWNLOADS
                            ToolboxMove.NEXT -> KiyoriSettingsHomeIconPalette.APPEARANCE
                        }
                        ToolboxMenuAction(label, icon, tone,
                            enabled = preferences.value != null && !preferences.saving && moveToolboxItem(groupIds, tool.id, move) != groupIds,
                            onClick = { scope.launch {
                                // 在 DataStore 原子事务内重新解析顺序，不使用打开菜单时的过期下标。
                                val reorder: (List<String>) -> List<String> = { stored ->
                                    val visible = if (inFavorites) orderedToolboxFavorites(tools, stored)
                                        else orderedToolboxGroup(tools, actualGroup, preferences.value ?: display, stored)
                                    mergeToolboxVisibleOrder(stored, moveToolboxItem(visible.map { it.id }, tool.id, move))
                                }
                                if (preferences.save {
                                    if (inFavorites) updateFavorites(reorder)
                                    else updateCategoryOrder(actualGroup, reorder)
                                }) dismiss()
                            } })
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    ToolboxMenuAction("移动到分组", Icons.AutoMirrored.Outlined.DriveFileMove,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { afterDismiss = { movingId = tool.id }; dismiss() })
                    ToolboxMenuAction("设置颜色", Icons.Outlined.Palette,
                        tone = KiyoriSettingsHomeIconPalette.APPEARANCE,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { afterDismiss = { coloringId = tool.id }; dismiss() })
                    ToolboxMenuAction("工具说明", Icons.Outlined.Info, tone = KiyoriSettingsHomeIconPalette.MORE_FEATURES, enabled = !preferences.saving,
                        onClick = { if (!preferences.saving) { afterDismiss = { details = tool }; dismiss() } })
                    ToolboxPreferenceNotice(preferences)
                    TextButton(onClick = dismiss, enabled = !preferences.saving, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text("取消") }
                }
            }
        }
        details?.takeIf { active && tools.any { current -> current.id == it.id } }?.let { tool ->
            AlertDialog(onDismissRequest = { details = null }, icon = { ToolboxToolIcon(tool, palette) }, title = { Text(tool.title) },
                text = { Text(tool.description.ifBlank { "此工具由已启用的扩展提供。" }, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolboxChips(tools: List<ToolboxItem>, palette: Map<String, String>, onOpen: (ToolboxItem) -> Unit, onMenu: (ToolboxItem) -> Unit) {
    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tools.forEach { tool -> key(tool.id) {
            val colors = toolboxColors(tool.id, palette)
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
private fun ToolboxGroupCard(content: @Composable ColumnScope.() -> Unit) {
    KiyoriSettingsGroupCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), content = content)
    }
}

@Composable
private fun ToolboxSectionTitle(title: String, collapsed: Boolean, count: Int, enabled: Boolean,
    onToggle: () -> Unit, onManage: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .semantics { heading(); stateDescription = if (collapsed) "已折叠，$count 个工具" else "已展开" }
        .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
            enabled = enabled, role = Role.Button,
            onClickLabel = if (collapsed) "展开$title" else "收起$title", onClick = onToggle,
            onLongClickLabel = "管理$title", onLongClick = onManage),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(18.dp).background(MaterialTheme.colorScheme.primary))
        Row(Modifier.weight(1f).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (collapsed) Text("$count", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // 箭头只表示状态；标题、空白和箭头共用父行唯一的点击与长按语义。
        Icon(if (collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, null,
            Modifier.padding(horizontal = 12.dp).size(20.dp), tint = LocalKiyoriSettingsColors.current.mutedIcon)
    }
}

@Composable
internal fun ToolboxToolIcon(tool: ToolboxItem, palette: Map<String, String>, compact: Boolean = false) {
    val colors = toolboxColors(tool.id, palette)
    Surface(shape = MaterialTheme.shapes.medium, color = colors.container) {
        Icon(tool.icon, null, Modifier.padding(if (compact) 7.dp else 10.dp).size(if (compact) 18.dp else 22.dp), tint = colors.icon)
    }
}

@Composable
internal fun toolboxColors(id: String, assignments: Map<String, String>) =
    KiyoriSettingsHomeIconPalette.entries.firstOrNull { it.name == assignments[id] }
        ?.resolveSettingsHomeIconColors()
        ?: KiyoriSettingsHomeIconPalette.BROWSER.resolveSettingsHomeIconColors().copy(
            icon = MaterialTheme.colorScheme.onSurfaceVariant,
            container = MaterialTheme.colorScheme.surfaceVariant,
        )

@Composable
private fun ToolboxMenuAction(label: String, icon: ImageVector, tone: KiyoriSettingsHomeIconPalette = KiyoriSettingsHomeIconPalette.BROWSER,
    enabled: Boolean = true, onClick: () -> Unit) {
    val colors = tone.resolveSettingsHomeIconColors()
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = colors.container.copy(alpha = if (enabled) 1f else 0.38f)) {
            com.ai.assistance.operit.ui.components.KiyoriFolderIcon(icon, null, Modifier.padding(6.dp).size(20.dp), tint = colors.icon.copy(alpha = if (enabled) 1f else 0.38f))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolboxSearchField(query: String, onQueryChange: (String) -> Unit, requester: FocusRequester, onSearch: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    // 收紧内边距而非裁切 TextField：保留文字选择、IME 和大字体自然增高。
    BasicTextField(value = query, onValueChange = onQueryChange, singleLine = true,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(requester)
            .semantics { contentDescription = "搜索工具" },
        interactionSource = interactionSource,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        decorationBox = { innerTextField ->
            TextFieldDefaults.DecorationBox(value = query, innerTextField = innerTextField, enabled = true, singleLine = true,
                visualTransformation = VisualTransformation.None, interactionSource = interactionSource,
                placeholder = { Text("搜索名称或用途", style = MaterialTheme.typography.bodyMedium) },
                shape = MaterialTheme.shapes.large,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
        })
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
