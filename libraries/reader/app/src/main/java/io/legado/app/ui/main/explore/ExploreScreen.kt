package io.legado.app.ui.main.explore

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.data.entities.BookSourcePart
import io.legado.app.domain.usecase.ExploreKindUiUseCase
import io.legado.app.help.source.getExploreInfoMap
import io.legado.app.ui.book.search.SearchScope
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalBottomOverlayPadding
import io.legado.app.ui.theme.LegadoTheme.composeEngine
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.widget.components.EmptyMessage
import io.legado.app.ui.widget.components.CompactPreferenceLayout
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.card.TextCard
import io.legado.app.ui.widget.components.divider.PillHeaderDivider
import io.legado.app.ui.widget.components.explore.ExploreKindMultiTypeItem
import io.legado.app.ui.widget.components.lazylist.FastScrollLazyColumn
import io.legado.app.ui.widget.components.list.ListScaffold
import io.legado.app.ui.widget.components.list.TopFloatingStickyItem
import io.legado.app.ui.widget.components.menuItem.MenuItemIcon
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import io.legado.app.ui.widget.components.progressIndicator.AppContainedLoadingIndicator
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
)
@Composable
fun ExploreRouteScreen(
    viewModel: ExploreViewModel = koinViewModel(),
    onOpenExploreShow: (title: String?, sourceUrl: String, exploreUrl: String?) -> Unit,
    onOpenLogin: (sourceUrl: String) -> Unit,
    onOpenEdit: (sourceUrl: String) -> Unit,
    onOpenSearch: (scopeRaw: String) -> Unit,
    embeddedPadding: PaddingValues? = null,
) {
    val context = LocalContext.current
    val activity = context as? AppCompatActivity
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val exploreKindUseCase: ExploreKindUiUseCase = koinInject()

    LaunchedEffect(viewModel, activity, exploreKindUseCase) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ExploreEffect.ExecuteKindAction -> {
                    val infoMap = getExploreInfoMap(effect.sourceUrl)
                    exploreKindUseCase.executeAction(
                        action = effect.kind.action,
                        title = effect.kind.title,
                        sourceUrl = effect.sourceUrl,
                        infoMap = infoMap,
                        activity = activity,
                        onRefreshKinds = {
                            uiState.items.firstOrNull { it.bookSourceUrl == effect.sourceUrl }
                                ?.let { viewModel.onIntent(ExploreIntent.RefreshKinds(it)) }
                        }
                    )
                }
                is ExploreEffect.OpenEdit -> {
                    onOpenEdit(effect.sourceUrl)
                }
                is ExploreEffect.OpenSearch -> {
                    onOpenSearch(SearchScope(effect.source).toString())
                }
                is ExploreEffect.OpenLogin -> {
                    onOpenLogin(effect.sourceUrl)
                }
            }
        }
    }

    ExploreScreen(
        state = uiState,
        onIntent = viewModel::onIntent,
        onOpenExploreShow = onOpenExploreShow,
        embeddedPadding = embeddedPadding,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExploreScreen(
    state: ExploreViewModel.ExploreUiState,
    onIntent: (ExploreIntent) -> Unit,
    onOpenExploreShow: (title: String?, sourceUrl: String, exploreUrl: String?) -> Unit,
    embeddedPadding: PaddingValues? = null,
) {
    val columns = io.legado.app.ui.widget.components.explore.exploreColumns(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        androidx.compose.ui.platform.LocalDensity.current.fontScale,
    )
    val listItems by remember(state.items, state.expandedId, state.exploreKinds, columns) {
        derivedStateOf { buildExploreListItems(state, columns) }
    }
    var sourceToDeleteUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val sourceToDelete = remember(sourceToDeleteUrl, state.items) {
        state.items.firstOrNull { it.bookSourceUrl == sourceToDeleteUrl }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val stickyHeaderSource by remember(listItems, state.items) {
        derivedStateOf {
            val firstIndex = listState.firstVisibleItemIndex
            val item = listItems.getOrNull(firstIndex)
            if (item is ExploreListItem.KindRow) {
                state.items.find { it.bookSourceUrl == item.sourceUrl }
            } else {
                null
            }
        }
    }

    val composeEngine = ThemeResolver.isMiuixEngine(composeEngine)
    val mistTokens = rememberReaderMistTokens()

    val sourceContent: @Composable (PaddingValues) -> Unit = { paddingValues ->
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.items.isEmpty()) {
                EmptyMessage(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = paddingValues.calculateTopPadding(),
                            bottom = paddingValues.calculateBottomPadding()
                        ),
                    messageResId = R.string.explore_empty
                )
                return@Box
            }

            FastScrollLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = adaptiveContentPadding(
                    top = paddingValues.calculateTopPadding(),
                    bottom = (if (mistTokens != null) 16.dp else 120.dp)
                        .coerceAtLeast(LocalBottomOverlayPadding.current + 16.dp)
                )
            ) {
                items(
                    items = listItems,
                    key = { it.key },
                    contentType = { listItem ->
                        when (listItem) {
                            is ExploreListItem.Header -> "explore_header"
                            is ExploreListItem.KindRow -> "explore_kind_row"
                        }
                    },
                ) { listItem ->
                    when (listItem) {
                        is ExploreListItem.Header -> {
                            val item = listItem.source
                            val isExpanded = state.expandedId == item.bookSourceUrl
                        ExploreSourceHeader(
                            modifier = Modifier.animateItem(),
                            item = item,
                            isExpanded = isExpanded,
                            loadingKinds = if (isExpanded) state.loadingKinds else false,
                            onClick = { onIntent(ExploreIntent.ToggleExpand(item)) },
                            onTop = { onIntent(ExploreIntent.TopSource(item)) },
                            onEdit = { onIntent(ExploreIntent.OpenEdit(item)) },
                            onSearch = { onIntent(ExploreIntent.OpenSearch(item)) },
                            onLogin = { onIntent(ExploreIntent.OpenLogin(item)) },
                            onRefresh = { onIntent(ExploreIntent.RefreshKinds(item)) },
                            onDelete = { sourceToDeleteUrl = item.bookSourceUrl },
                            isMiuix = composeEngine
                        )
                        }

                        is ExploreListItem.KindRow -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listItem.rowItems.forEach { (kind, span) ->
                                    ExploreKindMultiTypeItem(
                                        kind = kind,
                                        sourceUrl = listItem.sourceUrl,
                                        onOpenUrl = { url ->
                                            onOpenExploreShow(kind.title, listItem.sourceUrl, url)
                                        },
                                        modifier = Modifier.weight(span.toFloat()),
                                        compact = true,
                                        isMiuix = composeEngine,
                                        displayNameOverride = state.kindDisplayNames[kind.title],
                                        valueOverride = state.kindValues[kind.title],
                                        onValueChange = { value ->
                                            onIntent(
                                                ExploreIntent.UpdateKindValue(
                                                    listItem.sourceUrl,
                                                    kind,
                                                    value,
                                                )
                                            )
                                        },
                                        onRunAction = {
                                            onIntent(
                                                ExploreIntent.RunKindAction(listItem.sourceUrl, kind)
                                            )
                                        }
                                    )
                                }

                                val totalSpan = listItem.rowItems.sumOf { it.second }
                                if (totalSpan < 12) {
                                    Spacer(
                                        modifier = Modifier.weight((12 - totalSpan).toFloat())
                                    )
                                }
                            }
                        }
                    }
                }
            }

            TopFloatingStickyItem(
                item = stickyHeaderSource,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = paddingValues.calculateTopPadding() + 4.dp, start = 8.dp)
            ) { item ->
                TextCard(
                    text = item.bookSourceName,
                    textStyle = LegadoTheme.typography.labelMediumEmphasized,
                    backgroundColor = mistTokens?.chromeFill ?: LegadoTheme.colorScheme.surfaceContainer,
                    contentColor = LegadoTheme.colorScheme.onSurface,
                    border = mistTokens?.let {
                        BorderStroke(ReaderMistDimensions.outlineWidth, it.chromeHairline)
                    },
                    cornerRadius = 12.dp,
                    horizontalPadding = 12.dp,
                    verticalPadding = 8.dp,
                    modifier = Modifier.semantics {
                        contentDescription = item.bookSourceName
                        role = Role.Button
                    },
                    onClick = {
                        scope.launch {
                            val index = listItems.indexOfFirst {
                                it is ExploreListItem.Header && it.source.bookSourceUrl == item.bookSourceUrl
                            }
                            if (index >= 0) listState.animateScrollToItem(index)
                        }
                    }
                )
            }
        }
    }

    if (embeddedPadding != null) {
        sourceContent(embeddedPadding)
    } else {
        ListScaffold(
            title = stringResource(R.string.discovery),
            state = state,
            subtitle = state.selectedGroup.ifEmpty { stringResource(R.string.all) },
            onSearchQueryChange = { onIntent(ExploreIntent.Search(it)) },
            onSearchToggle = { onIntent(ExploreIntent.ToggleSearch(it)) },
            searchPlaceholder = stringResource(R.string.legado_md3_search),
            dropDownMenuContent = { dismiss ->
                RoundDropdownMenuItem(
                    leadingIcon = { MenuItemIcon(Icons.Default.Group) },
                    text = stringResource(R.string.all),
                    onClick = { onIntent(ExploreIntent.SetGroup("")); dismiss() }
                )
                state.groups.forEach { group ->
                    RoundDropdownMenuItem(
                        leadingIcon = { MenuItemIcon(Icons.AutoMirrored.Outlined.Label) },
                        text = group,
                        onClick = { onIntent(ExploreIntent.SetGroup(group)); dismiss() }
                    )
                }
            },
            contentWindowInsets = WindowInsets(0)
        ) { paddingValues ->
            sourceContent(paddingValues)
        }
    }


    AppAlertDialog(
        data = sourceToDelete,
        onDismissRequest = { sourceToDeleteUrl = null },
        title = stringResource(R.string.sure_del),
        confirmText = stringResource(android.R.string.ok),
        onConfirm = { source ->
            onIntent(ExploreIntent.DeleteSource(source))
            sourceToDeleteUrl = null
        },
        dismissText = stringResource(android.R.string.cancel),
        onDismiss = { sourceToDeleteUrl = null },
    )
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExploreSourceHeader(
    modifier: Modifier = Modifier,
    item: BookSourcePart,
    isExpanded: Boolean,
    loadingKinds: Boolean,
    onClick: () -> Unit,
    onTop: () -> Unit,
    onEdit: () -> Unit,
    onSearch: () -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
    isMiuix: Boolean,
) {
    var showMenu by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (isExpanded) 90f else 0f, label = "rotation")
    val expandActionLabel = stringResource(if (isExpanded) R.string.legado_md3_collapse else R.string.legado_md3_expand)
    val loadingLabel = stringResource(R.string.legado_md3_loading)
    val moreMenuLabel = stringResource(R.string.more_menu)
    val mistTokens = rememberReaderMistTokens()

    val containerColor by animateColorAsState(
        targetValue = if (isExpanded) {
            LegadoTheme.colorScheme.secondaryContainer
        } else {
            mistTokens?.cardFill ?: LegadoTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "ExploreSourceHeaderContainer"
    )

    val contentColor by animateColorAsState(
        targetValue = if (isExpanded) {
            LegadoTheme.colorScheme.primary
        } else {
            LegadoTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "ExploreSourceHeaderContent"
    )

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        cornerRadius = if (mistTokens != null) ReaderMistDimensions.controlCardRadius else 12.dp,
        containerColor = containerColor,
    ) {
        CompactPreferenceLayout(
            modifier = Modifier
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = expandActionLabel,
                    onLongClickLabel = moreMenuLabel,
                    onClick = onClick,
                    onLongClick = { showMenu = true }
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = item.bookSourceName
                    role = Role.Button
                    if (loadingKinds) {
                        stateDescription = loadingLabel
                    }
                }
                .fillMaxWidth(),
            trailingContent = {
                AnimatedContent(
                    targetState = loadingKinds,
                    label = "LoadingSwitch"
                ) { loading ->
                    if (loading) {
                        AppContainedLoadingIndicator(
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier
                                .rotate(rotation)
                                .size(20.dp),
                            tint = LegadoTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                RoundDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    PillHeaderDivider(title = item.bookSourceName)
                    RoundDropdownMenuItem(
                        leadingIcon = { MenuItemIcon(Icons.Default.VerticalAlignTop) },
                        text = stringResource(R.string.to_top),
                        onClick = { onTop(); showMenu = false }
                    )
                    RoundDropdownMenuItem(
                        leadingIcon = { MenuItemIcon(Icons.Default.Edit) },
                        text = stringResource(R.string.legado_md3_edit),
                        onClick = { onEdit(); showMenu = false }
                    )
                    RoundDropdownMenuItem(
                        leadingIcon = { MenuItemIcon(Icons.Default.Search) },
                        text = stringResource(R.string.legado_md3_search),
                        onClick = { onSearch(); showMenu = false }
                    )
                    if (item.hasLoginUrl) {
                        RoundDropdownMenuItem(
                            leadingIcon = { MenuItemIcon(Icons.AutoMirrored.Filled.Login) },
                            text = stringResource(R.string.login),
                            onClick = { onLogin(); showMenu = false }
                        )
                    }
                    RoundDropdownMenuItem(
                        leadingIcon = { MenuItemIcon(Icons.Default.Refresh) },
                        text = stringResource(R.string.legado_md3_refresh),
                        onClick = { onRefresh(); showMenu = false }
                    )
                    RoundDropdownMenuItem(
                        leadingIcon = {
                            MenuItemIcon(
                                Icons.Default.Delete,
                                tint = LegadoTheme.colorScheme.error
                            )
                        },
                        text = stringResource(R.string.legado_md3_delete),
                        color = LegadoTheme.colorScheme.error,
                        onClick = { onDelete(); showMenu = false }
                    )
                }
            },
        ) {
            AppText(
                text = item.bookSourceName,
                style = LegadoTheme.typography.titleMedium,
                color = contentColor
            )
        }
    }
}
