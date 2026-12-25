package com.kiyori.feature.extensions.market

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.common.icons.rememberRemoteLogoPainter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class MarketBrowseCardModel(
    val title: String,
    val description: String,
    val logoUrl: String? = null,
    val entryType: String = "",
    val versionLabel: String? = null,
    val toolPkgApiVersion: String? = null,
    val isFeatured: Boolean = false,
    val isIncompatible: Boolean = false,
    val ownerUsername: String = "",
    val thumbsUpCount: Int = 0,
    val heartCount: Int = 0,
    val downloads: Int = 0,
    val showAction: Boolean = true,
    val actionState: MarketBrowseActionState = MarketBrowseActionState.Available
)

sealed interface MarketBrowseActionState {
    data object Available : MarketBrowseActionState
    data object Updatable : MarketBrowseActionState
    data object Installed : MarketBrowseActionState
    data class Installing(val progress: Float? = null) : MarketBrowseActionState
    data class Unavailable(val kind: MarketUnavailableKind = MarketUnavailableKind.Info) :
        MarketBrowseActionState
}

enum class MarketUnavailableKind {
    Info,
    Warning
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> MarketBrowseList(
    items: List<T>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    searchQuery: String,
    sortOption: MarketSortOption,
    onSearchQueryChanged: (String) -> Unit,
    onSortOptionChanged: (MarketSortOption) -> Unit,
    featuredOnly: Boolean = false,
    onFeaturedOnlyChanged: (Boolean) -> Unit = {},
    compatibleOnly: Boolean = false,
    onCompatibleOnlyChanged: (Boolean) -> Unit = {},
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    @StringRes searchPlaceholderRes: Int,
    @StringRes headerTitleRes: Int,
    @StringRes emptySearchTitleRes: Int,
    @StringRes emptyDefaultTitleRes: Int,
    sortOptions: List<MarketSortOption> = MarketSortOption.entries,
    itemKey: (T) -> Any,
    updatedAtSelector: (T) -> String,
    itemContent: @Composable (T) -> Unit,
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset
    )
    val pullToRefreshState = rememberPullToRefreshState()
    val showInitialLoading = isLoading && items.isEmpty()
    val lastLoadMoreIndex = remember(sortOption, searchQuery, featuredOnly, compatibleOnly) { mutableIntStateOf(-1) }
    val previousSort = remember { mutableStateOf(sortOption) }
    val isRefreshing = isLoading && items.isNotEmpty() && searchQuery.isBlank()

    LaunchedEffect(sortOption) {
        if (previousSort.value != sortOption) listState.scrollToItem(0)
        previousSort.value = sortOption
    }

    LaunchedEffect(listState, items.size, searchQuery, hasMore, isLoadingMore, sortOption, featuredOnly, compatibleOnly) {
        snapshotFlow { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to listState.layoutInfo.totalItemsCount }
            .collect { (lastVisibleIndex, totalItemsCount) ->
                if (searchQuery.isNotBlank()) return@collect
                // 分组标题和底部操作也是LazyColumn条目，不能用数据数量代替布局索引。
                val lastItemIndex = totalItemsCount - 1
                if (hasMore && !isLoadingMore && items.isNotEmpty() && lastVisibleIndex >= (lastItemIndex - 2) && lastVisibleIndex != lastLoadMoreIndex.intValue) {
                    lastLoadMoreIndex.intValue = lastVisibleIndex
                    onLoadMore()
                }
            }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                onScrollPositionChanged(index, offset)
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        MarketBrowseControls(
            searchQuery = searchQuery,
            onSearchQueryChanged = onSearchQueryChanged,
            sortOption = sortOption,
            onSortOptionChanged = onSortOptionChanged,
            featuredOnly = featuredOnly,
            onFeaturedOnlyChanged = onFeaturedOnlyChanged,
            compatibleOnly = compatibleOnly,
            onCompatibleOnlyChanged = onCompatibleOnlyChanged,
            searchPlaceholderRes = searchPlaceholderRes,
            sortOptions = sortOptions
        )

        Box(modifier = Modifier.fillMaxSize()) {
            if (showInitialLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                val groupedUpdatedItems = remember(items, sortOption) {
                    if (sortOption == MarketSortOption.UPDATED) {
                        groupMarketItemsByUpdatedDate(items, updatedAtSelector)
                    } else {
                        emptyList()
                    }
                }
                val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
                val listContent: @Composable () -> Unit = {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 4.dp + bottomClearance),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (sortOption == MarketSortOption.UPDATED) {
                            groupedUpdatedItems.forEach { (dateLabel, groupItems) ->
                                item(key = "date-header-$dateLabel", contentType = "date_header") {
                                    MarketBrowseDateHeader(dateLabel = dateLabel)
                                }
                                items(
                                    items = groupItems,
                                    key = itemKey,
                                    contentType = { "market_item" },
                                ) { item ->
                                    itemContent(item)
                                }
                            }
                        } else {
                            items(
                                items = items,
                                key = itemKey,
                                contentType = { "market_item" },
                            ) { item ->
                                itemContent(item)
                            }
                        }

                        if (isLoadingMore) {
                            item(key = "loading_more", contentType = "loading_more") {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }
                        }

                        if (hasMore && !isLoadingMore && !isLoading) {
                            item(key = "load_more_btn", contentType = "load_more_btn") {
                                androidx.compose.material3.TextButton(
                                    onClick = onLoadMore,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                ) { Text(stringResource(R.string.market_load_more_entries)) }
                            }
                        }

                        if (items.isEmpty() && !isLoading) {
                            item(key = "empty_market", contentType = "empty_state") {
                                com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(top = 16.dp),
                                ) {
                                    Column(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(32.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            if (searchQuery.isNotBlank()) {
                                                Icons.Default.SearchOff
                                            } else {
                                                Icons.Default.Store
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(48.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text =
                                                stringResource(
                                                    if (searchQuery.isNotBlank()) {
                                                        emptySearchTitleRes
                                                    } else {
                                                        emptyDefaultTitleRes
                                                    }
                                                ),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text =
                                                stringResource(
                                                    if (searchQuery.isNotBlank()) {
                                                        R.string.try_changing_keywords
                                                    } else {
                                                        R.string.refresh_or_try_again_later
                                                    }
                                                ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (searchQuery.isBlank()) {
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = onRefresh,
                        modifier = Modifier.fillMaxSize(),
                        state = pullToRefreshState,
                        indicator = {
                            PullToRefreshDefaults.Indicator(
                                state = pullToRefreshState,
                                isRefreshing = isRefreshing,
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                    ) {
                        listContent()
                    }
                } else {
                    listContent()
                }
            }
        }
    }
}

internal fun <T> groupMarketItemsByUpdatedDate(
    items: List<T>,
    updatedAtSelector: (T) -> String,
): List<Pair<String, List<T>>> {
    if (items.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<T>>()
    for (item in items) {
        val label = resolveMarketUpdatedDateLabel(updatedAtSelector(item))
        grouped.getOrPut(label) { mutableListOf() }.add(item)
    }
    return grouped.entries.map { (k, v) -> k to v }
}

@Composable
private fun MarketBrowseDateHeader(dateLabel: String) {
    Text(
        text = dateLabel,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun resolveMarketUpdatedDateLabel(rawUpdatedAt: String): String {
    val trimmed = rawUpdatedAt.trim()
    if (trimmed.isBlank()) {
        return "更早"
    }

    parseMarketUpdatedDate(trimmed)?.let { date ->
        return MARKET_UPDATED_DATE_FORMATTER.format(date)
    }

    return trimmed.take(10)
}

private fun parseMarketUpdatedDate(value: String): LocalDate? {
    return runCatching {
        Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate()
    }.recoverCatching {
        LocalDate.parse(value.take(10))
    }.getOrNull()
}

private val MARKET_UPDATED_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarketBrowseCard(
    model: MarketBrowseCardModel,
    onViewDetails: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth().clickable { onViewDetails() },
        shape = KiyoriUiShapes.card,
        color = kiyoriSurfaceColors().card,
        border = BorderStroke(
            width = 1.dp,
            color = if (model.isIncompatible) {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            MarketBrowseLeadingIcon(
                title = model.title,
                logoUrl = model.logoUrl,
                entryType = model.entryType
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = model.title,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (model.isFeatured) {
                        val featuredColors = KiyoriSemanticTone.ORANGE.resolveColors()
                        MarketMetaPill(
                            text = stringResource(R.string.market_filter_featured_only),
                            containerColor = featuredColors.container,
                            contentColor = featuredColors.icon
                        )
                    }
                }

                if (model.entryType.isNotBlank() || model.versionLabel != null || model.toolPkgApiVersion != null || model.isIncompatible) {
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        marketTypeLabel(model.entryType)?.let { typeLabel ->
                            val tone = marketTypeTone(model.entryType).resolveColors()
                            MarketMetaPill(
                                text = typeLabel,
                                containerColor = tone.container,
                                contentColor = tone.icon
                            )
                        }
                        model.versionLabel?.let { ver ->
                            MarketMetaPill(
                                text = "v$ver",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        model.toolPkgApiVersion?.let { apiVersion ->
                            val isV2Api = apiVersion.trim().startsWith("2.")
                            val v2Tone = KiyoriSemanticTone.GREEN.resolveColors()
                            MarketMetaPill(
                                text = "API $apiVersion",
                                containerColor = when {
                                    model.isIncompatible -> MaterialTheme.colorScheme.errorContainer
                                    isV2Api -> v2Tone.container
                                    else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                },
                                contentColor = when {
                                    model.isIncompatible -> MaterialTheme.colorScheme.onErrorContainer
                                    isV2Api -> v2Tone.icon
                                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )
                        }
                        if (model.isIncompatible) {
                            MarketMetaPill(
                                text = stringResource(R.string.market_badge_incompatible),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                if (model.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = model.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                MarketBrowseMetaRow(
                    ownerUsername = model.ownerUsername,
                    downloads = model.downloads,
                    thumbsUpCount = model.thumbsUpCount,
                    heartCount = model.heartCount
                )
            }

            if (model.showAction) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                    MarketBrowseInstallButton(
                        state = model.actionState,
                        onClick = onInstall
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketMetaPill(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = KiyoriUiShapes.extraSmall,
        color = containerColor
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun marketTypeLabel(entryType: String): String? =
    when (entryType.lowercase()) {
        "script" -> stringResource(R.string.market_category_type_script)
        "package" -> stringResource(R.string.market_category_type_package)
        "skill" -> stringResource(R.string.market_category_type_skill)
        "mcp" -> stringResource(R.string.market_category_type_mcp)
        else -> null
    }

private fun marketTypeTone(entryType: String): KiyoriSemanticTone =
    when (entryType.lowercase()) {
        "script" -> KiyoriSemanticTone.BLUE
        "package" -> KiyoriSemanticTone.PURPLE
        "skill" -> KiyoriSemanticTone.GREEN
        "mcp" -> KiyoriSemanticTone.CYAN
        else -> KiyoriSemanticTone.BLUE
    }

@Composable
private fun MarketBrowseLeadingIcon(
    title: String,
    logoUrl: String?,
    entryType: String = ""
) {
    val logoPainter = rememberRemoteLogoPainter(logoUrl = logoUrl, size = 46.dp)
    if (logoPainter != null) {
        val toneColors = marketTypeTone(entryType).resolveColors()
        Surface(
            shape = KiyoriUiShapes.control,
            color = toneColors.container
        ) {
            Box(
                modifier = Modifier.size(46.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = logoPainter,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
    } else {
        com.kiyori.ui.components.KiyoriIdentityAvatar(
            identity = "$entryType:$title",
            title = title,
            size = 46.dp,
        )
    }
}

@Composable
private fun MarketBrowseMetaRow(
    ownerUsername: String,
    downloads: Int,
    thumbsUpCount: Int,
    heartCount: Int
) {
    val favoriteColors = KiyoriSemanticTone.PINK.resolveColors()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (ownerUsername.isNotBlank()) {
            Text(
                text = ownerUsername,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        MarketStatsSummary(
            downloads = downloads
        )

        if (thumbsUpCount > 0) {
            MarketBrowseMetaCount(
                icon = Icons.Default.ThumbUp,
                count = thumbsUpCount,
                tint = MaterialTheme.colorScheme.primary
            )
        }

        if (heartCount > 0) {
            MarketBrowseMetaCount(
                icon = Icons.Default.Favorite,
                count = heartCount,
                tint = favoriteColors.icon
            )
        }
    }
}

@Composable
private fun MarketBrowseMetaCount(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    count: Int,
    tint: Color
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = tint
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun MarketBrowseInstallButton(
    state: MarketBrowseActionState,
    onClick: () -> Unit
) {
    when (state) {
        MarketBrowseActionState.Available ->
            com.kiyori.ui.components.KiyoriInstallCapsuleButton(
                state = com.kiyori.ui.components.KiyoriInstallState.GET,
                onClick = onClick,
            )

        MarketBrowseActionState.Updatable ->
            com.kiyori.ui.components.KiyoriInstallCapsuleButton(
                state = com.kiyori.ui.components.KiyoriInstallState.UPDATE,
                onClick = onClick,
            )

        MarketBrowseActionState.Installed ->
            com.kiyori.ui.components.KiyoriInstallCapsuleButton(
                state = com.kiyori.ui.components.KiyoriInstallState.INSTALLED,
                onClick = {},
                enabled = false,
            )

        is MarketBrowseActionState.Installing ->
            com.kiyori.ui.components.KiyoriInstallCapsuleButton(
                state = com.kiyori.ui.components.KiyoriInstallState.RUNNING,
                onClick = {},
                enabled = false,
            )

        is MarketBrowseActionState.Unavailable -> {
            val ui = resolveMarketBrowseInstallButtonUi(state, MaterialTheme.colorScheme)
            val a11yLabel = when (state.kind) {
                MarketUnavailableKind.Info -> stringResource(R.string.info)
                MarketUnavailableKind.Warning -> stringResource(R.string.kiyori_dsh_install_unavailable)
            }
            Surface(shape = CircleShape, color = ui.containerColor) {
                IconButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = ui.icon,
                        contentDescription = a11yLabel,
                        tint = ui.contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private data class MarketBrowseInstallButtonUi(
    val containerColor: Color,
    val contentColor: Color,
    val enabled: Boolean,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val isLoading: Boolean = false,
    val progress: Float? = null
)

private fun resolveMarketBrowseInstallButtonUi(
    state: MarketBrowseActionState,
    colorScheme: ColorScheme
): MarketBrowseInstallButtonUi {
    return when (state) {
        MarketBrowseActionState.Available ->
            MarketBrowseInstallButtonUi(
                containerColor = colorScheme.primary,
                contentColor = colorScheme.onPrimary,
                enabled = true,
                icon = Icons.Outlined.Download
            )

        MarketBrowseActionState.Updatable ->
            MarketBrowseInstallButtonUi(
                containerColor = colorScheme.primary,
                contentColor = colorScheme.onPrimary,
                enabled = true,
                icon = Icons.Outlined.Update
            )

        MarketBrowseActionState.Installed ->
            MarketBrowseInstallButtonUi(
                containerColor = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
                enabled = false,
                icon = Icons.Default.Check
            )

        is MarketBrowseActionState.Installing ->
            MarketBrowseInstallButtonUi(
                containerColor = colorScheme.primaryContainer,
                contentColor = colorScheme.onPrimaryContainer,
                enabled = false,
                icon = Icons.Outlined.Download,
                isLoading = true,
                progress = state.progress
            )

        is MarketBrowseActionState.Unavailable ->
            MarketBrowseInstallButtonUi(
                containerColor = colorScheme.surfaceVariant,
                contentColor = colorScheme.onSurfaceVariant,
                enabled = false,
                icon =
                    when (state.kind) {
                        MarketUnavailableKind.Info -> Icons.Default.Info
                        MarketUnavailableKind.Warning -> Icons.Default.Warning
                    }
            )
    }
}
