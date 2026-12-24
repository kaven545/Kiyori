package com.kiyori.feature.toolbox

import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Shortcut
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.data.preferences.ToolboxDisplayPreferences
import com.kiyori.data.preferences.ToolboxPreferences
import com.kiyori.data.preferences.ToolboxViewMode
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSearchTopBar
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSearchCapsuleButton
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Stable
internal class ToolboxPreferenceState(val store: ToolboxPreferences) {
    var value by mutableStateOf<ToolboxDisplayPreferences?>(null)
    var error by mutableStateOf<Int?>(null)
    var saving by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    suspend fun save(block: suspend ToolboxPreferences.() -> Unit): Boolean {
        if (saving || value == null) return false
        saving = true
        return try {
            store.block()
            // 等待持久值后再放开交互，避免拖拽草稿撤销时短暂回到旧顺序。
            value = store.currentDisplay()
            error = null
            true
        }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            KiyoriLogger.e("ToolboxPreferences", "Display preference write failed: ${error.javaClass.simpleName}")
            this.error = R.string.ktm_save_error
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
            KiyoriLogger.e("ToolboxPreferences", "Display preference read failed: ${error.javaClass.simpleName}")
            state.value = null
            state.error = R.string.ktm_read_error
        }
    }
    return state
}

@Composable
internal fun rememberToolboxCatalog(): List<ToolboxItem> {
    val model = LocalAppNavigationModel.current
    val appLocale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault()
    return remember(model, appLocale) { buildToolboxCatalog(model?.navigationEntries.orEmpty(), appLocale) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ToolboxPage(
    onOpenDocument: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenTool: (NavigationEntrySpec) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: (() -> Unit)?,
    active: Boolean,
    searching: Boolean,
    onSearchChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    preferences: ToolboxPreferenceState = rememberToolboxPreferences(),
    onOpenWeather: () -> Unit = {},
) {
    val catalog = rememberToolboxCatalog()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var previousQuery by rememberSaveable { mutableStateOf("") }
    var editingGroup by rememberSaveable { mutableStateOf<String?>(null) }
    val display = preferences.value ?: ToolboxDisplayPreferences()
    val tools = remember(catalog, display.hiddenToolIds) { catalog.visibleOnWorkbench(display) }
    val palette = display.colors
    var movingId by rememberSaveable { mutableStateOf<String?>(null) }
    var coloringId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsId by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val searchLabel = stringResource(R.string.ktm_search_tools)
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val reducedMotion = rememberKiyoriReducedMotion()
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
    LaunchedEffect(tools, menuId, coloringId, movingId, detailsId) {
        if (menuId != null && tools.none { it.id == menuId }) menuId = null
        if (coloringId != null && tools.none { it.id == coloringId }) coloringId = null
        if (movingId != null && tools.none { it.id == movingId }) movingId = null
        if (detailsId != null && tools.none { it.id == detailsId }) detailsId = null
    }
    val open: (ToolboxItem) -> Unit = { tool ->
        focus.clearFocus()
        when (tool.id) {
            DOCUMENT_TOOL_ID -> onOpenDocument()
            MUSIC_TOOL_ID -> onOpenMusic()
            WEATHER_TOOL_ID -> onOpenWeather()
            READING_TOOL_ID -> com.kiyori.integration.reading.ReaderLauncher.openShelf(context)
            "toolbox.anima_local_generation" -> com.kiyori.integration.imagegeneration.NightmareLauncher.open(context)
            "toolbox.html_packager" -> com.kiyori.integration.webtoapp.WebToAppLauncher.open(context)
            "toolbox.runtime_performance" -> com.kiyori.integration.performance.PerformanceMonitorLauncher.open(context)
            else -> tool.entry?.let(onOpenTool)
        }
    }

    KiyoriSettingsTheme {
        val mistColors = kiyoriMistBackdropColors()
        val statusBarHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
            WindowInsets.statusBars.getTop(this).toDp()
        }
        Box(modifier.fillMaxSize().kiyoriMistBackdrop(mistColors)) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            // Shell 决定全屏呈现；搜索与 AI 来源不占用底栏留白。
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).imePadding()) {
                if (!searching) KiyoriCollapsingSettingsHeader(
                    title = stringResource(R.string.toolbox),
                    onBack = { onBack?.invoke() },
                    navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                    navigationIconVisible = onBack != null,
                    statusBarHeight = statusBarHeight,
                    frame = calculateKiyoriSettingsHeaderFrame(1f),
                    headerActionWidth = (KiyoriTopBarGeometry.action * 2).dp,
                    headerAction = {
                        Row {
                            val targetMode = when (display.viewMode) {
                                ToolboxViewMode.LIST -> ToolboxViewMode.CAPSULES
                                ToolboxViewMode.CAPSULES -> ToolboxViewMode.GRID
                                ToolboxViewMode.GRID -> ToolboxViewMode.LIST
                            }
                            val (labelRes, layoutIcon) = when (targetMode) {
                                ToolboxViewMode.CAPSULES -> R.string.toolbox_layout_capsules to Icons.Outlined.Apps
                                ToolboxViewMode.GRID -> R.string.ktm_grid to Icons.Outlined.GridView
                                ToolboxViewMode.LIST -> R.string.toolbox_layout_list to Icons.AutoMirrored.Outlined.ViewList
                            }
                            val targetLabel = stringResource(labelRes)
                            KiyoriTopBarIconButton(
                                enabled = preferences.value != null && !preferences.saving,
                                onClick = { scope.launch { preferences.save { setViewMode(targetMode) } } },
                            ) {
                                Icon(layoutIcon,
                                    stringResource(R.string.toolbox_switch_layout, targetLabel), tint = MaterialTheme.colorScheme.onSurface)
                            }
                            KiyoriTopBarIconButton(onClick = onOpenSettings) {
                                Icon(Icons.Outlined.Settings, stringResource(R.string.ktm_settings),
                                    tint = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    },
                ) else {
                    Spacer(Modifier.height(statusBarHeight))
                    KiyoriSearchTopBar(
                        leading = { IconButton(onClick = { closeSearch() }, modifier = Modifier.size(KiyoriSearchGeometry.leadingAction.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ktm_exit_search), Modifier.size(21.dp))
                        } },
                        trailing = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = ""; requester.requestFocus() }) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.ktm_clear), Modifier.size(21.dp))
                            }
                        },
                    ) {
                        KiyoriSearchField(query, { query = it }, Modifier.weight(1f).focusRequester(requester)
                            .semantics { contentDescription = searchLabel },
                            placeholder = stringResource(R.string.ktm_search),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
                    }
                }
                if (preferences.value != null || preferences.error == null) {
                    ToolboxPreferenceNotice(preferences)
                }
                // DataStore 的首个值到达前没有可展示的布局。不能把默认 LIST 当作
                // 已加载偏好绘制，否则胶囊用户每次重进组合都会看到一帧列表。
                if (preferences.value != null) {
                    val groups = remember(tools, display.layout, display.categoryOrders) {
                        orderedToolboxGroups(tools, display)
                    }
                    val matches = remember(tools, display.layout, display.categoryOrders, searching, query) {
                        when {
                            !searching -> emptyList()
                            query.isBlank() -> groups.values.flatten()
                            else -> groups.values.flatten().filter { it.matches(query) }
                        }
                    }
                    LazyColumn(state = if (searching) searchState else listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = if (!searching && onBack == null) 86.dp else 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.weight(1f)) {
                        if (tools.isEmpty() && catalog.isNotEmpty()) {
                            item("hiddenTools") {
                                KiyoriStateMessage(
                                    title = stringResource(R.string.ktm_all_hidden),
                                    icon = Icons.Outlined.Widgets,
                                    action = {
                                        FilledTonalButton(
                                            onClick = {
                                                if (searching) closeSearch()
                                                onOpenSettings()
                                            },
                                            shape = KiyoriUiShapes.control,
                                        ) { Text(stringResource(R.string.ktm_settings)) }
                                    },
                                )
                            }
                        } else if (searching) {
                            item("search") {
                                Text(stringResource(if (query.isBlank()) R.string.ktm_all_count else R.string.ktm_match_count, matches.size), Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (matches.isEmpty()) KiyoriStateMessage(
                                    stringResource(R.string.ktm_no_results), stringResource(R.string.ktm_retry_terms),
                                    badge = { Icon(Icons.Outlined.SearchOff, null, Modifier.size(32.dp), tint = kiyoriIconColor(Icons.Outlined.SearchOff)) },
                                    action = { TextButton(onClick = { query = ""; requester.requestFocus() }) { Text(stringResource(R.string.ktm_show_all)) } },
                                )
                                ToolboxToolCollection(matches, palette, display.viewMode, open, { showMenu(it, toolboxGroupId(it, display)) })
                            }
                        } else {
                            item("toolbox_search_capsule") {
                                KiyoriSearchCapsuleButton(
                                    placeholder = searchLabel,
                                    onClick = { onSearchChange(true) },
                                )
                            }
                            if (tools.isNotEmpty()) item("favorites") {
                                ToolboxGroupCard {
                                    val favorites = orderedToolboxFavorites(tools, preferences.value?.favorites.orEmpty())
                                    val favCollapsed = preferences.value?.collapsed?.contains(TOOLBOX_FAVORITES_GROUP) == true
                                    ToolboxSectionTitle(stringResource(R.string.ktm_favorites), favCollapsed,
                                        count = favorites.size,
                                        enabled = preferences.value != null && !preferences.saving,
                                        onToggle = { scope.launch { preferences.save { toggleCategory(TOOLBOX_FAVORITES_GROUP) } } },
                                        onManage = { editingGroup = TOOLBOX_FAVORITES_GROUP })
                                    AnimatedVisibility(
                                        visible = !favCollapsed,
                                        enter = KiyoriMotion.panelEnter(reducedMotion),
                                        exit = KiyoriMotion.panelExit(reducedMotion),
                                    ) {
                                        Column {
                                            if (preferences.value != null && favorites.isEmpty()) OutlinedButton(onClick = { editingGroup = TOOLBOX_FAVORITES_GROUP }, enabled = !preferences.saving) {
                                                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ktm_add_favorite))
                                            }
                                            ToolboxToolCollection(favorites, palette, display.viewMode, open, { showMenu(it, TOOLBOX_FAVORITES_GROUP) })
                                        }
                                    }
                                }
                            }
                            groups.forEach { (category, items) ->
                                if (items.isNotEmpty()) item(category.id) {
                                    ToolboxGroupCard {
                                        val catCollapsed = preferences.value?.collapsed?.contains(category.id) == true
                                        ToolboxSectionTitle(category.displayTitle(), catCollapsed,
                                            count = items.size,
                                            enabled = preferences.value != null && !preferences.saving,
                                            onToggle = { scope.launch { preferences.save { toggleCategory(category.id) } } },
                                            onManage = { editingGroup = category.id })
                                        AnimatedVisibility(
                                            visible = !catCollapsed,
                                            enter = KiyoriMotion.panelEnter(reducedMotion),
                                            exit = KiyoriMotion.panelExit(reducedMotion),
                                        ) {
                                            ToolboxToolCollection(items, palette, display.viewMode, open,
                                                { showMenu(it, category.id) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (preferences.error != null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        KiyoriStateMessage(
                            title = stringResource(R.string.ktm_read_error),
                            description = stringResource(R.string.ktm_unchanged),
                            icon = Icons.Outlined.ErrorOutline,
                            iconTint = MaterialTheme.colorScheme.error,
                            iconContainerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            action = {
                                Button(onClick = { preferences.error = null; preferences.reload++ }) {
                                    Text(stringResource(R.string.ktm_retry))
                                }
                            },
                        )
                    }
                } else Spacer(Modifier.weight(1f))
            }
            }
        }
        tools.firstOrNull { it.id == movingId }?.takeIf { active }?.let { tool ->
            ToolboxMoveToolsDrawer(catalog, preferences, setOf(tool.id), onDismiss = { movingId = null })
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
            val groupTitle = if (inFavorites) stringResource(R.string.ktm_favorites) else display.layout.orderedGroups().firstOrNull { it.id == actualGroup }?.displayTitle() ?: stringResource(R.string.ktm_group_extension)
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
                            Text(stringResource(R.string.ktm_scope, groupTitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (preferences.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    ToolboxMenuAction(stringResource(R.string.ktm_open), Icons.AutoMirrored.Outlined.OpenInNew, enabled = !preferences.saving,
                        onClick = { if (!preferences.saving) { afterDismiss = { open(tool) }; dismiss() } })
                    val favorite = tool.id in preferences.value?.favorites.orEmpty()
                    ToolboxMenuAction(if (favorite) stringResource(R.string.ktm_unpin) else stringResource(R.string.ktm_pin), if (favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { scope.launch {
                            if (preferences.save { updateFavorites { if (tool.id in it) it - tool.id else it + tool.id } }) dismiss()
                        } })
                    val inAiDrawer = tool.id in display.aiDrawerShortcuts
                    ToolboxMenuAction(if (inAiDrawer) stringResource(R.string.ktm_pinned_drawer) else stringResource(R.string.ktm_pin_drawer), Icons.AutoMirrored.Outlined.Shortcut,
                        enabled = preferences.value != null && !preferences.saving && !inAiDrawer,
                        onClick = { scope.launch {
                            if (preferences.save { updateAiDrawerShortcuts { it + tool.id } }) dismiss()
                        } })
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    listOf(
                        Triple(ToolboxMove.FIRST, stringResource(R.string.ktm_first), Icons.Outlined.VerticalAlignTop),
                        Triple(ToolboxMove.LAST, stringResource(R.string.ktm_last), Icons.Outlined.VerticalAlignBottom),
                        Triple(ToolboxMove.PREVIOUS, stringResource(R.string.ktm_up), Icons.Outlined.ArrowUpward),
                        Triple(ToolboxMove.NEXT, stringResource(R.string.ktm_down), Icons.Outlined.ArrowDownward),
                    ).forEach { (move, label, icon) ->
                        ToolboxMenuAction(label, icon,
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
                                    else updateCategoryOrder(actualGroup, display.layout, reorder)
                                }) dismiss()
                            } })
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    ToolboxMenuAction(stringResource(R.string.ktm_move), Icons.AutoMirrored.Outlined.DriveFileMove,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { afterDismiss = { movingId = tool.id }; dismiss() })
                    ToolboxMenuAction(stringResource(R.string.ktm_color), Icons.Outlined.Palette,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { afterDismiss = { coloringId = tool.id }; dismiss() })
                    ToolboxMenuAction(stringResource(R.string.ktm_hide), Icons.Outlined.VisibilityOff,
                        enabled = preferences.value != null && !preferences.saving,
                        onClick = { scope.launch {
                            if (preferences.save { setToolsVisible(setOf(tool.id), false) }) dismiss()
                        } })
                    ToolboxMenuAction(stringResource(R.string.ktm_info), Icons.Outlined.Info, enabled = !preferences.saving,
                        onClick = { if (!preferences.saving) { afterDismiss = { detailsId = tool.id }; dismiss() } })
                    ToolboxPreferenceNotice(preferences)
                    TextButton(onClick = dismiss, enabled = !preferences.saving, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text(stringResource(R.string.ktm_cancel)) }
                }
            }
        }
        tools.firstOrNull { it.id == detailsId }?.takeIf { active }?.let { tool ->
            KiyoriAlertDialog(onDismissRequest = { detailsId = null }, icon = { ToolboxToolIcon(tool, palette) }, title = { Text(tool.title) },
                text = { Text(if (tool.description.isBlank()) stringResource(R.string.ktm_extension) else tool.description, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = { detailsId = null }) { Text(stringResource(R.string.ktm_close)) } })
        }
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
    val reducedMotion = rememberKiyoriReducedMotion()
    val chevronRotation by animateFloatAsState(
        targetValue = if (collapsed) 0f else 180f,
        animationSpec = KiyoriMotion.collapseEffectsSpec(reducedMotion),
        label = "toolboxGroupChevron",
    )
    val state = if (collapsed) stringResource(R.string.ktm_collapsed, count)
        else stringResource(R.string.ktm_expanded)
    val interactionSource = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clip(KiyoriUiShapes.control)
        .semantics { heading(); stateDescription = state }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = androidx.compose.material3.ripple(),
            enabled = enabled,
            role = Role.Button,
            onClickLabel = stringResource(if (collapsed) R.string.ktm_expand_group else R.string.ktm_collapse_group, title),
            onClick = onToggle,
            onLongClickLabel = stringResource(R.string.ktm_choose, title),
            onLongClick = onManage,
        )
        .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
                color = LocalKiyoriSettingsColors.current.secondaryText)
            if (collapsed) Text("$count", Modifier.padding(start = 8.dp),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // 箭头只表示状态；标题、空白和箭头共用父行唯一的点击与长按语义。
        Icon(Icons.Outlined.ExpandMore, null,
            Modifier.padding(horizontal = 12.dp).size(20.dp).graphicsLayer { rotationZ = chevronRotation },
            tint = LocalKiyoriSettingsColors.current.mutedIcon)
    }
}

@Composable
internal fun ToolboxToolIcon(tool: ToolboxItem, palette: Map<String, String>, compact: Boolean = false) {
    val colors = toolboxColors(tool, palette)
    Surface(shape = CircleShape, color = colors.container) {
        Icon(tool.icon, null, Modifier.padding(if (compact) 7.dp else 10.dp).size(if (compact) 18.dp else 22.dp), tint = colors.icon)
    }
}

@Composable
internal fun toolboxColors(tool: ToolboxItem, assignments: Map<String, String>) =
    KiyoriSettingsHomeIconPalette.entries.firstOrNull { it.name == assignments[tool.id] }
        ?.resolveSettingsHomeIconColors()
        ?: com.kiyori.ui.components.kiyoriIconColors(tool.icon)

@Composable
internal fun ToolboxMenuAction(label: String, icon: ImageVector,
    enabled: Boolean = true, onClick: () -> Unit) {
    val colors = com.kiyori.ui.components.kiyoriIconColors(icon)
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = colors.container.copy(alpha = if (enabled) 1f else 0.38f)) {
            com.kiyori.ui.components.KiyoriFolderIcon(icon, null, Modifier.padding(6.dp).size(20.dp), tint = colors.icon.copy(alpha = if (enabled) 1f else 0.38f))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ToolboxPreferenceNotice(state: ToolboxPreferenceState) {
    val error = state.error
    if (error != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(error), Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { state.error = null; if (state.value == null) state.reload++ }) {
            Text(if (state.value == null) stringResource(R.string.ktm_retry) else stringResource(R.string.ktm_dismiss))
        }
    } else if (state.value == null) LinearProgressIndicator(Modifier.fillMaxWidth())
}
