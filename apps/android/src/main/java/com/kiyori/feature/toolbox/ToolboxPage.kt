package com.kiyori.feature.toolbox

import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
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
import com.kiyori.design.theme.KiyoriFeatureIconStyle
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSettingsHomeIconPalette
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveSettingsHomeIconColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriActionIconStrip
import com.kiyori.ui.components.KiyoriActionStripItem
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriFilterStrip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriListDivider
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSearchTopBar
import com.kiyori.ui.components.KiyoriSheetActionRow
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsHeader
import com.kiyori.ui.components.settings.KiyoriSearchCapsuleButton
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.ui.components.settings.calculateKiyoriSettingsHeaderFrame
import androidx.compose.foundation.lazy.itemsIndexed
import com.kiyori.design.theme.KiyoriSemanticTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val TOOLBOX_CATEGORY_ALL = "__all__"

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

    /** 记录最近使用不阻塞前台保存锁，失败仅写诊断日志不影响用户打开工具。 */
    suspend fun recordRecentBestEffort(toolId: String) {
        try {
            store.recordToolUsed(toolId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            KiyoriLogger.w("ToolboxPreferences", "Record recent tool skipped: ${error.javaClass.simpleName}")
        }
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
    var managingGroups by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf(TOOLBOX_CATEGORY_ALL) }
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
    val density = androidx.compose.ui.platform.LocalDensity.current
    val headerCollapseFraction by remember(listState, density) {
        derivedStateOf {
            val collapsePx = with(density) { 56.dp.toPx() }.coerceAtLeast(1f)
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
        }
    }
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
        scope.launch { preferences.recordRecentBestEffort(tool.id) }
        openToolboxEntry(
            context = context,
            tool = tool,
            onOpenDocument = onOpenDocument,
            onOpenMusic = onOpenMusic,
            onOpenWeather = onOpenWeather,
            onOpenRegisteredTool = { item -> item.entry?.let(onOpenTool) },
        )
    }

    val headerVeilAlpha by remember(listState, density) {
        derivedStateOf {
            val veilPx = with(density) { 24.dp.toPx() }.coerceAtLeast(1f)
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / veilPx).coerceIn(0f, 1f)
        }
    }

    KiyoriSettingsTheme {
        val mistColors = kiyoriMistBackdropColors()
        val statusBarHeight = with(density) {
            WindowInsets.statusBars.getTop(this).toDp()
        }
        val shouldCaptureGlass = rememberShouldRenderRealtimeLiquidGlass()
        val headerBackdrop = if (shouldCaptureGlass) rememberKiyoriSolidLayerBackdrop() else null
        val expandedHeaderHeight = statusBarHeight + calculateKiyoriSettingsHeaderFrame(0f).contentHeightDp.dp
        val searchHeaderHeight = statusBarHeight + 64.dp
        Box(modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            // 将全屏晨雾背景与滚动列表置于同一兄弟实底采样层，使右上角 3 图标悬浮胶囊与搜索顶栏圆钮实时折射卡片与背景。
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mistColors)
                    .then(if (headerBackdrop != null) Modifier.layerBackdrop(headerBackdrop) else Modifier),
            ) {
                // Shell 决定全屏呈现；搜索与 AI 来源不占用底栏留白。
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).imePadding()) {
                    // DataStore 的首个值到达前没有可展示的布局。不能把默认 LIST 当作
                    // 已加载偏好绘制，否则胶囊用户每次重进组合都会看到一帧列表。
                    if (preferences.value != null) {
                        val groups = remember(tools, display.layout, display.categoryOrders) {
                            orderedToolboxGroups(tools, display)
                        }
                        val nonEmptyGroups = remember(groups) {
                            groups.entries.filter { it.value.isNotEmpty() }
                        }
                        val favorites = remember(tools, display.favorites) {
                            orderedToolboxFavorites(tools, display.favorites)
                        }
                        val recentTools = remember(tools, display.recentToolIds) {
                            recentToolboxItems(tools, display.recentToolIds)
                        }
                        LaunchedEffect(nonEmptyGroups, selectedCategory) {
                            if (selectedCategory != TOOLBOX_CATEGORY_ALL &&
                                nonEmptyGroups.none { it.key.id == selectedCategory }
                            ) {
                                selectedCategory = TOOLBOX_CATEGORY_ALL
                            }
                        }
                        val allCategoryLabel = stringResource(R.string.ktm_all_categories)
                        val categoryTabs = buildList {
                            add(TOOLBOX_CATEGORY_ALL to allCategoryLabel)
                            nonEmptyGroups.forEach { (group, _) ->
                                add(group.id to group.displayTitle())
                            }
                        }
                        val filteredGroups = remember(nonEmptyGroups, selectedCategory) {
                            if (selectedCategory == TOOLBOX_CATEGORY_ALL) nonEmptyGroups
                            else nonEmptyGroups.filter { it.key.id == selectedCategory }
                        }
                        val matches = remember(tools, display.layout, display.categoryOrders, searching, query) {
                            when {
                                !searching -> emptyList()
                                query.isBlank() -> groups.values.flatten()
                                else -> groups.values.flatten().filter { it.matches(query) }
                            }
                        }
                        LazyColumn(state = if (searching) searchState else listState,
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = if (searching) searchHeaderHeight + 6.dp else expandedHeaderHeight + 4.dp,
                                bottom = if (!searching && onBack == null) 86.dp else 24.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.weight(1f)) {
                        if (preferences.error != null) {
                            item("toolbox_preference_notice", contentType = "notice") {
                                ToolboxPreferenceNotice(preferences)
                            }
                        }
                        if (tools.isEmpty() && catalog.isNotEmpty()) {
                            item("hiddenTools", contentType = "state_empty") {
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
                            item("search_header", contentType = "search_header") {
                                Text(
                                    stringResource(if (query.isBlank()) R.string.ktm_all_count else R.string.ktm_match_count, matches.size),
                                    Modifier.padding(vertical = 6.dp),
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (matches.isEmpty()) {
                                item("search_empty", contentType = "state_empty") {
                                    KiyoriStateMessage(
                                        stringResource(R.string.ktm_no_results), stringResource(R.string.ktm_retry_terms),
                                        badge = { Icon(Icons.Outlined.SearchOff, null, Modifier.size(32.dp), tint = kiyoriIconColor(Icons.Outlined.SearchOff)) },
                                        action = { TextButton(onClick = { query = ""; requester.requestFocus() }) { Text(stringResource(R.string.ktm_show_all)) } },
                                    )
                                }
                            } else if (display.viewMode == ToolboxViewMode.LIST) {
                                itemsIndexed(
                                    items = matches,
                                    key = { _, tool -> "search:${tool.id}" },
                                    contentType = { _, _ -> "search_row" },
                                ) { _, tool ->
                                    KiyoriGlassCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.card,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    ) {
                                        ToolboxToolRow(
                                            tool = tool,
                                            palette = palette,
                                            onOpen = open,
                                            onMenu = { showMenu(it, toolboxGroupId(it, display)) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            } else {
                                item("search_collection", contentType = "search_collection") {
                                    ToolboxGroupCard {
                                        ToolboxToolCollection(matches, palette, display.viewMode, open, { showMenu(it, toolboxGroupId(it, display)) })
                                    }
                                }
                            }
                        } else {
                            item("toolbox_search_capsule", contentType = "search_capsule") {
                                KiyoriSearchCapsuleButton(
                                    placeholder = searchLabel,
                                    onClick = { onSearchChange(true) },
                                )
                            }
                            if (categoryTabs.size > 2) {
                                item("toolbox_category_strip", contentType = "category_strip") {
                                    KiyoriFilterStrip(
                                        items = categoryTabs,
                                        selected = selectedCategory,
                                        onSelect = { selectedCategory = it },
                                        contentPadding = PaddingValues(0.dp),
                                        compact = true,
                                    )
                                }
                            }
                            if (selectedCategory == TOOLBOX_CATEGORY_ALL && recentTools.isNotEmpty()) {
                                item("recent_tools", contentType = "recent_card") {
                                    ToolboxGroupCard {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 40.dp)
                                                .padding(horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.ktm_recent_tools),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = LocalKiyoriSettingsColors.current.secondaryText,
                                                modifier = Modifier.semantics { heading() },
                                            )
                                            TextButton(
                                                enabled = !preferences.saving,
                                                onClick = { scope.launch { preferences.save { clearRecentTools() } } },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.ktm_recent_clear),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                        val shownRecentTools = remember(recentTools, display.viewMode) {
                                            if (display.viewMode == ToolboxViewMode.LIST) {
                                                recentTools.take(4)
                                            } else {
                                                recentTools
                                            }
                                        }
                                        ToolboxToolCollection(
                                            tools = shownRecentTools,
                                            palette = palette,
                                            mode = display.viewMode,
                                            onOpen = open,
                                            onMenu = { showMenu(it, toolboxGroupId(it, display)) },
                                        )
                                    }
                                }
                            }
                            if (selectedCategory == TOOLBOX_CATEGORY_ALL && tools.isNotEmpty()) {
                                item("favorites", contentType = "group_card") {
                                    ToolboxGroupCard {
                                        val favCollapsed = display.collapsed.contains(TOOLBOX_FAVORITES_GROUP)
                                        ToolboxSectionTitle(stringResource(R.string.ktm_favorites), favCollapsed,
                                            count = favorites.size,
                                            enabled = !preferences.saving,
                                            onToggle = { scope.launch { preferences.save { toggleCategory(TOOLBOX_FAVORITES_GROUP) } } },
                                            onManage = { editingGroup = TOOLBOX_FAVORITES_GROUP })
                                        AnimatedVisibility(
                                            visible = !favCollapsed,
                                            enter = KiyoriMotion.panelEnter(reducedMotion),
                                            exit = KiyoriMotion.panelExit(reducedMotion),
                                        ) {
                                            Column {
                                                if (favorites.isEmpty()) OutlinedButton(onClick = { editingGroup = TOOLBOX_FAVORITES_GROUP }, enabled = !preferences.saving) {
                                                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.ktm_add_favorite))
                                                }
                                                ToolboxToolCollection(favorites, palette, display.viewMode, open, { showMenu(it, TOOLBOX_FAVORITES_GROUP) })
                                            }
                                        }
                                    }
                                }
                            }
                            filteredGroups.forEach { (category, items) ->
                                item(category.id, contentType = "group_card") {
                                    ToolboxGroupCard {
                                        val catCollapsed = selectedCategory == TOOLBOX_CATEGORY_ALL &&
                                            display.collapsed.contains(category.id)
                                        ToolboxSectionTitle(category.displayTitle(), catCollapsed,
                                            count = items.size,
                                            enabled = !preferences.saving,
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
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides headerBackdrop) {
                if (!searching) {
                    KiyoriCollapsingSettingsHeader(
                        title = stringResource(R.string.toolbox),
                        onBack = { onBack?.invoke() },
                        navigationIcon = KiyoriSettingsNavigationIcon.BACK,
                        navigationIconVisible = onBack != null,
                        statusBarHeight = statusBarHeight,
                        frame = calculateKiyoriSettingsHeaderFrame(headerCollapseFraction),
                        veilAlpha = headerVeilAlpha,
                        headerActionWidth = (KiyoriTopBarGeometry.action * 3).dp,
                        headerAction = {
                            Row {
                                val targetMode = when (display.viewMode) {
                                    ToolboxViewMode.LIST -> ToolboxViewMode.CAPSULES
                                    ToolboxViewMode.CAPSULES -> ToolboxViewMode.GRID
                                    ToolboxViewMode.GRID -> ToolboxViewMode.LIST
                                }
                                val (currentLabelRes, currentLayoutIcon) = when (display.viewMode) {
                                    ToolboxViewMode.LIST -> R.string.toolbox_layout_list to Icons.AutoMirrored.Outlined.ViewList
                                    ToolboxViewMode.CAPSULES -> R.string.toolbox_layout_capsules to Icons.Outlined.Apps
                                    ToolboxViewMode.GRID -> R.string.ktm_grid to Icons.Outlined.GridView
                                }
                                val targetLabelRes = when (targetMode) {
                                    ToolboxViewMode.CAPSULES -> R.string.toolbox_layout_capsules
                                    ToolboxViewMode.GRID -> R.string.ktm_grid
                                    ToolboxViewMode.LIST -> R.string.toolbox_layout_list
                                }
                                val topBarInk = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
                                val layoutDesc = stringResource(
                                    R.string.ktm_current_layout_desc,
                                    stringResource(currentLabelRes),
                                    stringResource(targetLabelRes),
                                )
                                val manageGroupsDesc = stringResource(R.string.ktm_manage_groups_action)
                                val settingsDesc = stringResource(R.string.ktm_settings)
                                KiyoriTopBarIconButton(
                                    enabled = preferences.value != null && !preferences.saving,
                                    tooltip = layoutDesc,
                                    onClick = { scope.launch { preferences.save { setViewMode(targetMode) } } },
                                ) {
                                    Icon(
                                        currentLayoutIcon,
                                        layoutDesc,
                                        tint = topBarInk,
                                    )
                                }
                                KiyoriTopBarIconButton(
                                    enabled = preferences.value != null && !preferences.saving,
                                    tooltip = manageGroupsDesc,
                                    onClick = { managingGroups = true },
                                ) {
                                    Icon(
                                        Icons.Outlined.Tune,
                                        manageGroupsDesc,
                                        tint = topBarInk,
                                    )
                                }
                                KiyoriTopBarIconButton(onClick = onOpenSettings, tooltip = settingsDesc) {
                                    Icon(Icons.Outlined.Settings, settingsDesc, tint = topBarInk)
                                }
                            }
                        },
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    ) {
                        Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
                        KiyoriSearchTopBar(
                            leading = {
                                com.kiyori.ui.components.KiyoriGlassIconButton(
                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = stringResource(R.string.ktm_exit_search),
                                    onClick = { closeSearch() },
                                )
                            },
                            trailing = {
                                if (query.isNotEmpty()) {
                                    com.kiyori.ui.components.KiyoriGlassIconButton(
                                        icon = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.ktm_clear),
                                        onClick = { query = ""; requester.requestFocus() },
                                    )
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
                }
            }
            }
        }
        if (managingGroups && active) {
            ToolboxGroupManager(catalog, preferences, onDismiss = { managingGroups = false })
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
            val groupIds = remember(tools, inFavorites, actualGroup, display) {
                val groupItems = if (inFavorites) orderedToolboxFavorites(tools, display.favorites)
                else orderedToolboxGroup(tools, actualGroup, display)
                groupItems.map { it.id }
            }
            var afterDismiss by remember(tool.id) { mutableStateOf<(() -> Unit)?>(null) }
            KiyoriModalBottomDrawer(onDismissRequest = { menuId = null; afterDismiss?.invoke() },
                confirmDismiss = { !preferences.saving }) { dismiss ->
                KiyoriDrawerScaffold(
                    title = tool.title,
                    onClose = dismiss,
                    scrollableContent = false,
                    headerAction = {
                        if (preferences.saving) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    },
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ktm_scope, groupTitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        val moveActions = listOf(
                            Triple(ToolboxMove.FIRST, stringResource(R.string.ktm_first), Icons.Outlined.VerticalAlignTop),
                            Triple(ToolboxMove.PREVIOUS, stringResource(R.string.ktm_up), Icons.Outlined.ArrowUpward),
                            Triple(ToolboxMove.NEXT, stringResource(R.string.ktm_down), Icons.Outlined.ArrowDownward),
                            Triple(ToolboxMove.LAST, stringResource(R.string.ktm_last), Icons.Outlined.VerticalAlignBottom),
                        ).map { (move, label, icon) ->
                            KiyoriActionStripItem(
                                icon = icon,
                                label = label,
                                enabled = preferences.value != null && !preferences.saving && moveToolboxItem(groupIds, tool.id, move) != groupIds,
                                tone = KiyoriSemanticTone.BLUE,
                                onClick = {
                                    scope.launch {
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
                                    }
                                },
                            )
                        }
                        KiyoriActionIconStrip(items = moveActions)

                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.groupCard,
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            KiyoriSheetActionRow(
                                title = stringResource(R.string.ktm_open),
                                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                iconTone = KiyoriSemanticTone.BLUE,
                                enabled = !preferences.saving,
                                onClick = { if (!preferences.saving) { afterDismiss = { open(tool) }; dismiss() } },
                            )
                            KiyoriListDivider(insetStart = 62.dp)
                            val favorite = tool.id in display.favorites
                            KiyoriSheetActionRow(
                                title = stringResource(if (favorite) R.string.ktm_unpin else R.string.ktm_pin),
                                icon = if (favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                iconTone = KiyoriSemanticTone.ORANGE,
                                selected = favorite,
                                enabled = preferences.value != null && !preferences.saving,
                                onClick = {
                                    scope.launch {
                                        if (preferences.save { updateFavorites { if (tool.id in it) it - tool.id else it + tool.id } }) dismiss()
                                    }
                                },
                            )
                            KiyoriListDivider(insetStart = 62.dp)
                            val inAiDrawer = tool.id in display.aiDrawerShortcuts
                            KiyoriSheetActionRow(
                                title = stringResource(if (inAiDrawer) R.string.ktm_pinned_drawer else R.string.ktm_pin_drawer),
                                icon = Icons.AutoMirrored.Outlined.Shortcut,
                                iconTone = KiyoriSemanticTone.CYAN,
                                selected = inAiDrawer,
                                enabled = preferences.value != null && !preferences.saving && !inAiDrawer,
                                onClick = {
                                    scope.launch {
                                        if (preferences.save { updateAiDrawerShortcuts { it + tool.id } }) dismiss()
                                    }
                                },
                            )
                        }

                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.groupCard,
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            KiyoriSheetActionRow(
                                title = stringResource(R.string.ktm_move),
                                icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                                iconTone = KiyoriSemanticTone.GREEN,
                                enabled = preferences.value != null && !preferences.saving,
                                showChevron = true,
                                onClick = { afterDismiss = { movingId = tool.id }; dismiss() },
                            )
                            KiyoriListDivider(insetStart = 62.dp)
                            KiyoriSheetActionRow(
                                title = stringResource(R.string.ktm_color),
                                icon = Icons.Outlined.Palette,
                                iconTone = KiyoriSemanticTone.PURPLE,
                                enabled = preferences.value != null && !preferences.saving,
                                showChevron = true,
                                onClick = { afterDismiss = { coloringId = tool.id }; dismiss() },
                            )
                            KiyoriListDivider(insetStart = 62.dp)
                            KiyoriSheetActionRow(
                                title = stringResource(R.string.ktm_info),
                                icon = Icons.Outlined.Info,
                                iconTone = KiyoriSemanticTone.BLUE,
                                enabled = !preferences.saving,
                                showChevron = true,
                                onClick = { if (!preferences.saving) { afterDismiss = { detailsId = tool.id }; dismiss() } },
                            )
                            KiyoriListDivider(insetStart = 62.dp)
                            KiyoriSheetActionRow(
                                title = stringResource(R.string.ktm_hide),
                                icon = Icons.Outlined.VisibilityOff,
                                destructive = true,
                                enabled = preferences.value != null && !preferences.saving,
                                onClick = {
                                    scope.launch {
                                        if (preferences.save { setToolsVisible(setOf(tool.id), false) }) dismiss()
                                    }
                                },
                            )
                        }
                        ToolboxPreferenceNotice(preferences)
                    }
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

@Immutable
internal data class ToolboxIconAppearance(
    val containerColor: Color,
    val iconColor: Color,
    val borderColor: Color?,
    val borderWidthDp: Float,
)

internal fun resolveToolboxIconAppearance(
    style: KiyoriFeatureIconStyle,
    semanticContainer: Color,
    semanticIcon: Color,
    monochromeContainer: Color,
    monochromeIcon: Color,
): ToolboxIconAppearance = when (style) {
    KiyoriFeatureIconStyle.SOFT_TINTED -> ToolboxIconAppearance(
        containerColor = semanticContainer,
        iconColor = semanticIcon,
        borderColor = null,
        borderWidthDp = 0f,
    )
    KiyoriFeatureIconStyle.MONOCHROME -> ToolboxIconAppearance(
        containerColor = monochromeContainer,
        iconColor = monochromeIcon,
        borderColor = monochromeIcon.copy(alpha = 0.14f),
        borderWidthDp = 0.5f,
    )
    KiyoriFeatureIconStyle.OUTLINED -> ToolboxIconAppearance(
        containerColor = Color.Transparent,
        iconColor = semanticIcon,
        borderColor = semanticIcon.copy(alpha = 0.65f),
        borderWidthDp = 1f,
    )
    KiyoriFeatureIconStyle.VIBRANT_SOLID -> ToolboxIconAppearance(
        containerColor = semanticIcon,
        iconColor = if (semanticIcon.luminance() > 0.45f) Color(0xFF14171F) else Color.White,
        borderColor = null,
        borderWidthDp = 0f,
    )
}

@Composable
internal fun ToolboxToolIcon(
    tool: ToolboxItem,
    palette: Map<String, String>,
    compact: Boolean = false,
    tile: Boolean = false,
) {
    val hasCustomColor = KiyoriSettingsHomeIconPalette.entries.any { it.name == palette[tool.id] }
    val rawColors = toolboxColors(tool, palette)
    val colors = com.kiyori.ui.components.kiyoriResolvedFeatureIconColors(
        colors = rawColors,
        preserveCustomColor = hasCustomColor,
    )
    val scheme = MaterialTheme.colorScheme
    val style = LocalKiyoriResolvedAppearance.current?.config?.featureIconStyle ?: KiyoriFeatureIconStyle.SOFT_TINTED
    val appearance = resolveToolboxIconAppearance(
        style = style,
        semanticContainer = colors.container,
        semanticIcon = colors.icon,
        monochromeContainer = scheme.surfaceContainerHighest.copy(alpha = 0.85f),
        monochromeIcon = com.kiyori.design.theme.kiyoriTopBarIconPrimary(),
    )
    val containerSize = when {
        compact -> 32.dp
        tile -> 40.dp
        else -> 42.dp
    }
    val iconSize = when {
        compact -> 18.dp
        tile -> 20.dp
        else -> 22.dp
    }
    Surface(
        modifier = Modifier.size(containerSize),
        shape = CircleShape,
        color = appearance.containerColor,
        border = appearance.borderColor?.takeIf { appearance.borderWidthDp > 0f }?.let {
            BorderStroke(appearance.borderWidthDp.dp, it)
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                tool.icon,
                null,
                Modifier.size(iconSize),
                tint = appearance.iconColor,
            )
        }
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
    val badgeStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
        colors = com.kiyori.ui.components.kiyoriIconColors(icon),
        enabled = enabled,
    )
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = badgeStyle.containerColor, border = badgeStyle.border) {
            com.kiyori.ui.components.KiyoriFolderIcon(icon, null, Modifier.padding(6.dp).size(20.dp), tint = badgeStyle.iconTint)
        }
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ToolboxPreferenceNotice(state: ToolboxPreferenceState) {
    val error = state.error
    if (error != null) {
        KiyoriInlineNotice(
            title = stringResource(error),
            tone = KiyoriSemanticTone.RED,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            actionLabel = stringResource(if (state.value == null) R.string.ktm_retry else R.string.ktm_dismiss),
            onAction = {
                state.error = null
                if (state.value == null) state.reload++
            },
        )
    } else if (state.value == null) LinearProgressIndicator(Modifier.fillMaxWidth())
}
