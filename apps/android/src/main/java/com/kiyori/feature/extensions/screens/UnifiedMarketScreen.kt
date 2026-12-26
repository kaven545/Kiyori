package com.kiyori.feature.extensions.screens

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2ManifestCategory
import com.ai.assistance.operit.data.api.MarketV2Notification
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.ai.assistance.operit.ui.features.packages.market.PublishArtifactType
import com.kiyori.data.preferences.MarketAgreementPreferences
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.extensions.market.BindMarketSearchToTopBar
import com.kiyori.feature.extensions.market.MarketBrowseSection
import com.kiyori.feature.extensions.market.MarketStatsType
import com.kiyori.feature.extensions.market.UnifiedMarketBrowseConfig
import com.kiyori.feature.extensions.market.UnifiedMarketCategoryConfig
import com.kiyori.feature.extensions.market.formatMarketDetailDate
import com.kiyori.feature.extensions.market.toUnifiedMarketBrowseEntry
import com.kiyori.feature.extensions.screens.market.viewmodel.UnifiedMarketBrowseScope
import com.kiyori.feature.extensions.screens.market.viewmodel.UnifiedMarketBrowseViewModel
import com.kiyori.feature.github.GitHubLoginWebViewDialog
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.rememberKiyoriFloatingBottomBarClearance
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

enum class MarketHomeTab(@StringRes val labelRes: Int) {
    ALL(R.string.market_tab_all),
    CATEGORIES(R.string.market_tab_categories),
    MINE(R.string.market_tab_mine)
}

private enum class MarketCategoryTypeFilter(
    @StringRes val labelRes: Int,
    val wireType: String
) {
    ALL(R.string.market_category_type_all, ""),
    SCRIPT(R.string.market_category_type_script, "script"),
    PACKAGE(R.string.market_category_type_package, "package"),
    SKILL(R.string.market_category_type_skill, "skill"),
    MCP(R.string.market_category_type_mcp, "mcp")
}

private val MarketCategoryNameResById =
    mapOf(
        "search_research" to R.string.market_category_search_research,
        "dev_code" to R.string.market_category_dev_code,
        "automation_workflow" to R.string.market_category_automation_workflow,
        "docs_knowledge" to R.string.market_category_docs_knowledge,
        "media_content" to R.string.market_category_media_content,
        "chat_communication" to R.string.market_category_chat_communication,
        "integration_api" to R.string.market_category_integration_api,
        "system_data" to R.string.market_category_system_data,
        "business_productivity" to R.string.market_category_business_productivity,
        "life_entertainment" to R.string.market_category_life_entertainment,
        "other" to R.string.market_category_other
    )

private val MarketCategoryIconById =
    mapOf(
        "search_research" to Icons.Outlined.Search,
        "dev_code" to Icons.Default.Code,
        "automation_workflow" to Icons.Default.AutoAwesome,
        "docs_knowledge" to Icons.Default.Description,
        "media_content" to Icons.Default.Image,
        "chat_communication" to Icons.AutoMirrored.Filled.Chat,
        "integration_api" to Icons.Default.Api,
        "system_data" to Icons.Default.Storage,
        "business_productivity" to Icons.Default.Dashboard,
        "life_entertainment" to Icons.Default.Apps,
        "other" to Icons.Default.Folder
    )

@StringRes
private fun marketCategoryNameResOrNull(categoryId: String): Int? {
    return MarketCategoryNameResById[categoryId]
}

@Composable
fun marketCategoryLabel(categoryId: String): String {
    return marketCategoryNameResOrNull(categoryId)?.let { stringResource(it) } ?: categoryId
}

fun marketCategoryLabel(context: Context, categoryId: String): String {
    return marketCategoryNameResOrNull(categoryId)?.let { context.getString(it) } ?: categoryId
}

private data class MarketMineAuthState(
    val isLoading: Boolean = true,
    val isLoggedIn: Boolean = false,
    val currentUser: GitHubUser? = null
)

@Composable
fun UnifiedMarketScreen(
    initialTab: MarketHomeTab = MarketHomeTab.ALL,
    initialArtifactType: PublishArtifactType? = null,
    onNavigateToArtifactPublish: () -> Unit = {},
    onNavigateToRepoPublish: (MarketStatsType) -> Unit = {},
    onNavigateToMarketManage: () -> Unit = {},
    onNavigateToDetail: (MarketV2Entry) -> Unit = {},
    onNavigateToCategory: (String) -> Unit = {},
    onNavigateToNotifications: () -> Unit = {}
) {
    var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    val context = LocalContext.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val marketAgreementPreferences = remember {
        MarketAgreementPreferences(context.applicationContext)
    }
    var showMarketAgreementDialog by remember {
        mutableStateOf(!marketAgreementPreferences.isAgreementAccepted())
    }

    val openEntry: (MarketV2Entry) -> Unit = onNavigateToDetail
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = selectedTab.ordinal,
        pageCount = { MarketHomeTab.entries.size },
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { idx ->
                val settledTab = MarketHomeTab.entries.getOrNull(idx) ?: return@collect
                if (selectedTab != settledTab) selectedTab = settledTab
            }
    }
    LaunchedEffect(selectedTab) {
        if (pagerState.settledPage != selectedTab.ordinal && pagerState.targetPage != selectedTab.ordinal) {
            pagerState.animateScrollToPage(selectedTab.ordinal)
        }
    }
    val activeTab = MarketHomeTab.entries.getOrElse(pagerState.targetPage) { selectedTab }
    val floatingClearance = rememberKiyoriFloatingBottomBarClearance()

    val mist = kiyoriMistBackdropColors()
    val shouldCaptureGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
    val marketBgBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    val marketContentBackdrop = if (shouldCaptureGlass) rememberLayerBackdrop() else null
    val marketBackdrop = if (marketBgBackdrop != null && marketContentBackdrop != null) {
        rememberCombinedBackdrop(marketBgBackdrop, marketContentBackdrop)
    } else {
        marketBgBackdrop ?: marketContentBackdrop
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        LocalKiyoriFloatingBottomBarClearance provides floatingClearance,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mist)
                    .then(if (marketBgBackdrop != null) Modifier.layerBackdrop(marketBgBackdrop) else Modifier),
            )
            androidx.compose.runtime.CompositionLocalProvider(
                com.kiyori.design.theme.LocalLiquidGlassBackdrop provides marketBgBackdrop,
            ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (marketContentBackdrop != null) Modifier.layerBackdrop(marketContentBackdrop) else Modifier),
                beyondViewportPageCount = 1,
                key = { idx -> MarketHomeTab.entries[idx].name },
            ) { pageIdx ->
                when (MarketHomeTab.entries[pageIdx]) {
                    MarketHomeTab.ALL -> MarketTypedListPane(
                        stateKey = "market-all-types",
                        initialArtifactType = initialArtifactType,
                        scopeFactory = { selectedType ->
                            if (selectedType == MarketCategoryTypeFilter.ALL) {
                                UnifiedMarketBrowseScope.All
                            } else {
                                UnifiedMarketBrowseScope.type(selectedType.wireType)
                            }
                        },
                        config = UnifiedMarketBrowseConfig,
                        viewModelKeyFactory = { selectedType -> "market-all-${selectedType.name}" },
                        onOpenEntry = openEntry
                    )

                    MarketHomeTab.CATEGORIES -> MarketCategoryIndexPane(
                        onOpenCategory = onNavigateToCategory
                    )

                    MarketHomeTab.MINE -> MarketMinePane(
                        onManage = onNavigateToMarketManage,
                        onPublishArtifact = onNavigateToArtifactPublish,
                        onPublishRepo = onNavigateToRepoPublish,
                        onOpenNotifications = onNavigateToNotifications,
                        onOpenAgreement = { showMarketAgreementDialog = true }
                    )
                }
            }
            }

            androidx.compose.runtime.CompositionLocalProvider(
                com.kiyori.design.theme.LocalLiquidGlassBackdrop provides marketBackdrop,
            ) {
                KiyoriFloatingCapsuleBottomBar(
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    MarketHomeTab.entries.forEach { tab ->
                        val isSelected = activeTab == tab
                        val label = stringResource(tab.labelRes)
                        KiyoriFloatingCapsuleBottomBarItem(
                            contentDescription = label,
                            label = label,
                            selected = isSelected,
                            role = Role.Tab,
                            contentColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = {
                                selectedTab = tab
                                coroutineScope.launch { pagerState.animateScrollToPage(tab.ordinal) }
                            },
                        ) { modifier ->
                            Icon(
                                imageVector = when (tab) {
                                    MarketHomeTab.ALL -> if (isSelected) Icons.Rounded.Storefront else Icons.Outlined.Storefront
                                    MarketHomeTab.CATEGORIES -> if (isSelected) Icons.Rounded.Category else Icons.Outlined.Category
                                    MarketHomeTab.MINE -> if (isSelected) Icons.Rounded.AccountCircle else Icons.Outlined.AccountCircle
                                },
                                contentDescription = null,
                                modifier = modifier,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMarketAgreementDialog && isCurrentScreen) {
        MarketAgreementDialog(
            mandatory = !marketAgreementPreferences.isAgreementAccepted(),
            onDismissRequest = { showMarketAgreementDialog = false },
            onAccept = {
                marketAgreementPreferences.acceptCurrentAgreement()
                showMarketAgreementDialog = false
            }
        )
    }
}

@Composable
fun UnifiedMarketNotificationsScreen(onNavigateToDetail: (MarketV2Entry) -> Unit = {}) {
    MarketNotificationsPane(onNavigateToDetail)
}

@Composable
fun UnifiedMarketCategoryScreen(
    categoryId: String,
    onNavigateToArtifactDetail: (MarketV2Entry) -> Unit = {},
    onNavigateToSkillDetail: (MarketV2Entry) -> Unit = {},
    onNavigateToMcpDetail: (MarketV2Entry) -> Unit = {}
) {
    val openEntry: (MarketV2Entry) -> Unit = { entry ->
        when (entry.type.lowercase()) {
            "skill" -> onNavigateToSkillDetail(entry)
            "mcp" -> onNavigateToMcpDetail(entry)
            "script",
            "package" -> onNavigateToArtifactDetail(entry)
            else -> onNavigateToArtifactDetail(entry)
        }
    }

    MarketCategoryDetailPane(
        categoryId = categoryId,
        onOpenEntry = openEntry
    )
}

@Composable
private fun UnifiedMarketListPane(
    scope: UnifiedMarketBrowseScope,
    config: com.kiyori.feature.extensions.market.MarketBrowseSectionConfig,
    viewModelKey: String,
    onOpenEntry: (MarketV2Entry) -> Unit
) {
    val context = LocalContext.current
    val viewModel: UnifiedMarketBrowseViewModel =
        viewModel(
            key = viewModelKey,
            factory = UnifiedMarketBrowseViewModel.Factory(
                context.applicationContext,
                scope
            )
        )
    val entries by viewModel.entries.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val hasMore by viewModel.hasMore.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val sortOption by viewModel.sortOption.collectAsState()
    val featuredOnly by viewModel.featuredOnly.collectAsState()
    val compatibleOnly by viewModel.compatibleOnly.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val installStates by viewModel.installStates.collectAsState()
    val localInstallStates by viewModel.localInstallStates.collectAsState()
    val listScrollIndex by viewModel.listScrollIndex.collectAsState()
    val listScrollOffset by viewModel.listScrollOffset.collectAsState()
    BindMarketSearchToTopBar(
        enabled = true,
        searchQuery = searchQuery,
        onSearchQueryChanged = viewModel::onSearchQueryChanged,
        searchPlaceholderRes = config.searchPlaceholderRes
    )

    LaunchedEffect(viewModelKey) {
        viewModel.loadEntriesIfNeeded()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        errorMessage?.let { error ->
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = viewModel::loadEntries) { Text(stringResource(R.string.refresh)) }
            }
        }
        if (searchQuery.isNotBlank() && hasMore) {
            Text(stringResource(R.string.market_search_loaded_only),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MarketBrowseSection(
            modifier = Modifier.weight(1f),
            items = entries,
            isLoading = isLoading,
            isLoadingMore = isLoadingMore,
            hasMore = hasMore,
            searchQuery = searchQuery,
            sortOption = sortOption,
            onSearchQueryChanged = viewModel::onSearchQueryChanged,
            onSortOptionChanged = viewModel::onSortOptionChanged,
            featuredOnly = featuredOnly,
            onFeaturedOnlyChanged = viewModel::onFeaturedOnlyChanged,
            compatibleOnly = compatibleOnly,
            onCompatibleOnlyChanged = viewModel::onCompatibleOnlyChanged,
            onRefresh = viewModel::loadEntries,
            onLoadMore = viewModel::loadMoreEntries,
            config = config,
            itemKey = { it.id },
            initialFirstVisibleItemIndex = listScrollIndex,
            initialFirstVisibleItemScrollOffset = listScrollOffset,
            onScrollPositionChanged = viewModel::updateListScrollPosition,
            updatedAtSelector = { entry ->
                if (sortOption == com.kiyori.feature.extensions.market.MarketSortOption.UPDATED) {
                    entry.updatedAt ?: entry.publishedAt ?: entry.createdAt.orEmpty()
                } else {
                    entry.publishedAt ?: entry.updatedAt ?: entry.createdAt.orEmpty()
                }
            },
            entryFactory = { entry ->
                entry.toUnifiedMarketBrowseEntry(
                    installStates = installStates,
                    localInstallStates = localInstallStates,
                    onViewDetails = onOpenEntry,
                    onInstallEntry = viewModel::installEntry
                )
            }
        )
    }
}

@Composable
private fun MarketCategoryIndexPane(
    onOpenCategory: (String) -> Unit
) {
    val context = LocalContext.current
    val viewModel: UnifiedMarketBrowseViewModel =
        viewModel(
            key = "market-categories",
            factory = UnifiedMarketBrowseViewModel.Factory(
                context.applicationContext,
                UnifiedMarketBrowseScope.All
            )
        )
    val categories by viewModel.categories.collectAsState()
    val isLoading by viewModel.isLoadingManifest.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    BindMarketSearchToTopBar(
        enabled = false,
        searchQuery = "",
        onSearchQueryChanged = { _ -> },
        searchPlaceholderRes = UnifiedMarketBrowseConfig.searchPlaceholderRes
    )

    LaunchedEffect(Unit) {
        viewModel.loadManifest()
    }

    if (isLoading && categories.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else if (categories.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            KiyoriStateMessage(
                title = errorMessage ?: stringResource(R.string.market_categories_empty),
                icon = Icons.Default.Folder,
                iconTint = if (errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                action = {
                    TextButton(
                        onClick = viewModel::loadManifest,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.refresh)) }
                },
            )
        }
    } else {
        val bottomClearance = LocalKiyoriFloatingBottomBarClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + bottomClearance,
            )
        ) {
            items(categories, key = { it.id }) { category ->
                MarketCategoryCard(
                    category = category,
                    onClick = { onOpenCategory(category.id) }
                )
            }
        }
    }
}

@Composable
private fun MarketCategoryCard(
    category: MarketV2ManifestCategory,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    KiyoriFolderIcon(
                        imageVector = marketCategoryIcon(category.id),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = marketCategoryLabel(category.id),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun marketCategoryIcon(categoryId: String): ImageVector {
    return MarketCategoryIconById[categoryId] ?: Icons.Default.Folder
}

@Composable
private fun MarketCategoryDetailPane(
    categoryId: String,
    onOpenEntry: (MarketV2Entry) -> Unit
) {
    MarketTypedListPane(
        stateKey = "market-category-$categoryId-types",
        scopeFactory = { selectedType ->
            if (selectedType == MarketCategoryTypeFilter.ALL) {
                UnifiedMarketBrowseScope.category(categoryId)
            } else {
                UnifiedMarketBrowseScope.typeCategory(selectedType.wireType, categoryId)
            }
        },
        config = UnifiedMarketCategoryConfig,
        viewModelKeyFactory = { selectedType -> "market-category-${categoryId}-${selectedType.name}" },
        onOpenEntry = onOpenEntry
    )
}

@Composable
private fun MarketTypedListPane(
    stateKey: String,
    initialArtifactType: PublishArtifactType? = null,
    scopeFactory: (MarketCategoryTypeFilter) -> UnifiedMarketBrowseScope,
    config: com.kiyori.feature.extensions.market.MarketBrowseSectionConfig,
    viewModelKeyFactory: (MarketCategoryTypeFilter) -> String,
    onOpenEntry: (MarketV2Entry) -> Unit
) {
    val initialTypeFilter =
        when (initialArtifactType) {
            PublishArtifactType.SCRIPT -> MarketCategoryTypeFilter.SCRIPT
            PublishArtifactType.PACKAGE -> MarketCategoryTypeFilter.PACKAGE
            null -> MarketCategoryTypeFilter.ALL
        }
    var selectedType by rememberSaveable(stateKey, initialArtifactType) {
        mutableStateOf(initialTypeFilter)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SecondaryScrollableTabRow(
            selectedTabIndex = selectedType.ordinal,
            edgePadding = 12.dp,
            modifier = Modifier.height(48.dp)
        ) {
            MarketCategoryTypeFilter.entries.forEach { filter ->
                Tab(
                    selected = selectedType == filter,
                    onClick = { selectedType = filter },
                    modifier = Modifier.height(48.dp),
                    text = {
                        Text(
                            text = stringResource(filter.labelRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        UnifiedMarketListPane(
            scope = scopeFactory(selectedType),
            config = config,
            viewModelKey = viewModelKeyFactory(selectedType),
            onOpenEntry = onOpenEntry
        )
    }
}

@Composable
private fun MarketNotificationsPane(onNavigateToDetail: (MarketV2Entry) -> Unit) {
    val context = LocalContext.current
    val githubAuth = remember { GitHubAuthPreferences.getInstance(context.applicationContext) }
    val accountId by remember(githubAuth) {
        githubAuth.isLoggedInFlow.combine(githubAuth.userInfoFlow) { loggedIn, user -> if (loggedIn) user?.id else null }
    }.collectAsState(initial = null)
    val isCurrentScreen = LocalIsCurrentScreen.current
    val currentlyVisible by rememberUpdatedState(isCurrentScreen)
    var selectedNotification by remember { mutableStateOf<MarketV2Notification?>(null) }
    val viewModel: UnifiedMarketBrowseViewModel =
        viewModel(
            key = "market-notifications",
            factory = UnifiedMarketBrowseViewModel.Factory(
                context.applicationContext,
                UnifiedMarketBrowseScope.All
            )
        )
    val notifications by viewModel.notifications.collectAsState()
    val openingEntryId by viewModel.openingEntryId.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    BindMarketSearchToTopBar(
        enabled = false,
        searchQuery = "",
        onSearchQueryChanged = { _ -> },
        searchPlaceholderRes = UnifiedMarketBrowseConfig.searchPlaceholderRes
    )

    LaunchedEffect(accountId) {
        selectedNotification = null
        viewModel.resetNotifications()
        if (accountId != null) viewModel.loadNotifications()
    }

    LaunchedEffect(isCurrentScreen) {
        if (!isCurrentScreen) viewModel.cancelOpeningNotificationEntry()
    }

    selectedNotification?.takeIf { isCurrentScreen }?.let { notification ->
        KiyoriAlertDialog(
            onDismissRequest = { viewModel.cancelOpeningNotificationEntry(); selectedNotification = null },
            title = { Text(notification.title.ifBlank { notificationKindLabel(notification.kind) }) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(formatMarketDetailDate(notification.createdAt), style = MaterialTheme.typography.labelMedium)
                    SelectionContainer { Text(notification.body) }
                    errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (openingEntryId != null) CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            },
            confirmButton = {
                if (notification.entryId.isNotBlank()) TextButton(enabled = openingEntryId == null, onClick = {
                    viewModel.openNotificationEntry(notification.entryId) { entry ->
                        selectedNotification = null
                        if (currentlyVisible) onNavigateToDetail(entry)
                    }
                }) { Text(stringResource(R.string.market_notification_view_entry)) }
            },
            dismissButton = { TextButton(onClick = { viewModel.cancelOpeningNotificationEntry(); selectedNotification = null; viewModel.clearError() }) { Text(stringResource(R.string.common_close)) } },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                enabled = !isLoading && accountId != null,
                onClick = viewModel::loadNotifications,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.refresh)) }
        }
        if (selectedNotification == null) errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (accountId == null) {
            Text(stringResource(R.string.mcp_plugin_login_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (isLoading && notifications.isEmpty()) {
            MarketAccountLoadingCard()
        } else if (notifications.isEmpty()) {
            MarketEmptyCard(
                title = stringResource(R.string.market_notifications_empty_title),
                description = stringResource(R.string.market_notifications_empty_description)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(notifications, key = { it.id }) { notification ->
                    MarketNotificationCard(notification = notification, onClick = { viewModel.clearError(); selectedNotification = notification })
                }
            }
        }
    }
}

@Composable
private fun MarketNotificationCard(notification: MarketV2Notification, onClick: () -> Unit) {
    com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = notificationKindIcon(notification.kind),
                contentDescription = null,
                tint = notificationKindColor(notification.kind),
                modifier = Modifier.size(24.dp).padding(top = 2.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = notificationKindLabel(notification.kind),
                        style = MaterialTheme.typography.labelMedium,
                        color = notificationKindColor(notification.kind)
                    )
                    Text(
                        text = relativeTime(notification.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                Text(
                    text = notification.title.ifBlank { notificationKindLabel(notification.kind) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (notification.body.isNotBlank()) {
                    Text(
                        text = notification.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun notificationKindIcon(kind: String): ImageVector {
    return when (kind) {
        "comment_new", "comment_reply" -> Icons.AutoMirrored.Filled.Comment
        "review_approved", "entry_curated" -> Icons.Default.CheckCircle
        "review_rejected" -> Icons.Default.Cancel
        "review_changes" -> Icons.Outlined.Refresh
        else -> Icons.Default.Notifications
    }
}

@Composable
private fun notificationKindLabel(kind: String): String {
    return stringResource(when (kind) {
        "comment_new" -> R.string.notification_kind_comment_new
        "comment_reply" -> R.string.notification_kind_comment_reply
        "review_approved" -> R.string.notification_kind_review_approved
        "review_rejected" -> R.string.notification_kind_review_rejected
        "review_changes" -> R.string.notification_kind_review_changes
        "entry_curated" -> R.string.notification_kind_entry_curated
        else -> R.string.market_notifications_title
    })
}

@Composable
private fun notificationKindColor(kind: String): Color {
    return when (kind) {
        "comment_new", "comment_reply" -> MaterialTheme.colorScheme.primary
        "review_approved" -> MaterialTheme.colorScheme.primary
        "entry_curated" -> MaterialTheme.colorScheme.tertiary
        "review_rejected" -> MaterialTheme.colorScheme.error
        "review_changes" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

private fun relativeTime(isoDate: String): String {
    if (isoDate.isBlank()) return ""
    return try {
        val instant = java.time.Instant.parse(isoDate)
        android.text.format.DateUtils.getRelativeTimeSpanString(
            instant.toEpochMilli(), System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    } catch (e: Exception) {
        isoDate.take(16).replace("T", " ")
    }
}


@Composable
private fun MarketMinePane(
    onManage: () -> Unit,
    onPublishArtifact: () -> Unit,
    onPublishRepo: (MarketStatsType) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenAgreement: () -> Unit
) {
    val context = LocalContext.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val coroutineScope = rememberCoroutineScope()
    val githubAuth = remember { GitHubAuthPreferences.getInstance(context) }
    val authState by produceState(initialValue = MarketMineAuthState(), githubAuth) {
        value = MarketMineAuthState(isLoading = true)

        val initialLoggedIn = githubAuth.isLoggedIn()
        val initialUser = githubAuth.getCurrentUserInfo()
        value =
            MarketMineAuthState(
                isLoading = false,
                isLoggedIn = initialLoggedIn,
                currentUser = if (initialLoggedIn) initialUser else null
            )

        githubAuth.isLoggedInFlow
            .combine(githubAuth.userInfoFlow) { isLoggedIn, currentUser ->
                MarketMineAuthState(
                    isLoading = false,
                    isLoggedIn = isLoggedIn,
                    currentUser = if (isLoggedIn) currentUser else null
                )
            }
            .collect { value = it }
    }
    var showLoginDialog by remember { mutableStateOf(false) }
    var showPublishDialog by remember { mutableStateOf(false) }

    BindMarketSearchToTopBar(
        enabled = false,
        searchQuery = "",
        onSearchQueryChanged = { _ -> },
        searchPlaceholderRes = UnifiedMarketBrowseConfig.searchPlaceholderRes
    )

    val bottomClearance = LocalKiyoriFloatingBottomBarClearance.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (authState.isLoading) {
            MarketAccountLoadingCard()
        } else {
            MarketAccountCard(
                isLoggedIn = authState.isLoggedIn,
                currentUser = authState.currentUser,
                onLogin = { showLoginDialog = true },
                onLogout = {
                    coroutineScope.launch { githubAuth.logout() }
                }
            )

            MarketMineActionCard(
                title = stringResource(R.string.market_section_manage),
                onClick = {
                    if (authState.isLoggedIn) onManage() else showLoginDialog = true
                },
                icon = Icons.Outlined.Settings
            )
            MarketMineActionCard(
                title = stringResource(R.string.market_section_publish),
                onClick = {
                    if (authState.isLoggedIn) showPublishDialog = true else showLoginDialog = true
                },
                icon = Icons.Outlined.Add
            )
            MarketMineActionCard(
                title = stringResource(R.string.market_notifications_title),
                onClick = {
                    if (authState.isLoggedIn) onOpenNotifications() else showLoginDialog = true
                },
                icon = Icons.Outlined.Notifications
            )
            MarketMineActionCard(
                title = stringResource(R.string.market_agreement_entry),
                onClick = onOpenAgreement,
                icon = Icons.Outlined.Description
            )
        }
    }

    if (showPublishDialog && isCurrentScreen) {
        MarketActionChooserDialog(
            title = stringResource(R.string.market_section_publish),
            onDismiss = { showPublishDialog = false },
            actions = listOf(
                MarketDialogAction(stringResource(R.string.market_publish_artifact), onPublishArtifact),
                MarketDialogAction(stringResource(R.string.market_publish_skill)) {
                    onPublishRepo(MarketStatsType.SKILL)
                },
                MarketDialogAction(stringResource(R.string.market_publish_mcp)) {
                    onPublishRepo(MarketStatsType.MCP)
                }
            )
        )
    }

    if (showLoginDialog && isCurrentScreen) {
        GitHubLoginWebViewDialog(
            onDismissRequest = { showLoginDialog = false },
            onLoginSuccess = { showLoginDialog = false }
        )
    }
}

private data class MarketDialogAction(
    val title: String,
    val onClick: () -> Unit
)

@Composable
private fun MarketActionChooserDialog(
    title: String,
    onDismiss: () -> Unit,
    actions: List<MarketDialogAction>
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                actions.forEach { action ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                action.onClick()
                            },
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = action.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun MarketAccountLoadingCard() {
    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp
            )
            Text(
                text = stringResource(R.string.app_content_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketAccountCard(
    isLoggedIn: Boolean,
    currentUser: GitHubUser?,
    onLogin: () -> Unit,
    onLogout: () -> Unit
) {
    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        if (isLoggedIn && currentUser != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                currentUser.avatarUrl.takeIf { it.isNotBlank() }?.let { avatarUrl ->
                    Image(
                        painter = rememberAsyncImagePainter(avatarUrl),
                        contentDescription = stringResource(R.string.user_avatar),
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } ?: Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = null,
                    modifier = Modifier.size(52.dp),
                    tint = kiyoriIconColor(Icons.Default.AccountCircle)
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentUser.name?.takeIf { it.isNotBlank() } ?: currentUser.login,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "@${currentUser.login}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedButton(
                    onClick = onLogout,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = stringResource(R.string.kiyori_account_logout),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = kiyoriIconColor(Icons.Default.AccountCircle)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.please_login_github_first),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.market_login_required_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Button(
                    onClick = onLogin,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Login,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.login_github))
                }
            }
        }
    }
}

@Composable
private fun MarketMineActionCard(
    title: String,
    onClick: () -> Unit,
    icon: ImageVector
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketEmptyCard(
    title: String,
    description: String,
    icon: ImageVector = Icons.Outlined.Notifications,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        KiyoriStateMessage(
            title = title,
            description = description,
            icon = icon,
        )
    }
}
