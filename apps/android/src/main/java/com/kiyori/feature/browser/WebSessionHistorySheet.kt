package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Web
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkDraft
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkFolder
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBookmarkMutation
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryDeleteRange
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryFilter
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryMediaOrigin
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.actionKind
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.buildWebSessionBookmarkFolderTree
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.entryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.filterWebSessionHistoryEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.validSourcePageUrl
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.ReferentialKey
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.DateFormat
import java.util.Date
import androidx.compose.runtime.rememberCoroutineScope
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.historyDeletionKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private data class HistoryDeleteRequest(
    val entryTitle: String?,
    val entryKeys: Set<WebSessionHistoryEntryKey>,
    // 保存确认时的处理器，应用壳可用它核对当时投影的文档进度和歌曲信息。
    val remove: suspend (Set<WebSessionHistoryEntryKey>) -> Unit,
    val rangeMessage: String? = null,
)

private data class HistoryPresentation(
    val entries: List<WebSessionHistoryEntry>,
    val keys: Set<WebSessionHistoryEntryKey>,
    val allKeys: Set<WebSessionHistoryEntryKey>,
    val counts: Map<WebSessionHistoryCategory, Int>,
)

@Composable
internal fun WebSessionHistorySheet(
    entries: List<WebSessionHistoryEntry>,
    bookmarkFolders: List<WebSessionBookmarkFolder>,
    systemBackEnabled: Boolean,
    onOpenEntry: (WebSessionHistoryEntry) -> Boolean,
    onOpenWebUrl: (String) -> Unit,
    onBookmarkMutation: suspend (WebSessionBookmarkMutation) -> Unit,
    onDeleteHistoryEntries: suspend (Set<WebSessionHistoryEntryKey>) -> Unit,
    historyReadFailed: Boolean = false,
    modifier: Modifier = Modifier,
    title: String? = null,
    filters: List<WebSessionHistoryFilter> = WebSessionHistoryFilter.entries,
    filterLabels: Map<WebSessionHistoryFilter, String> = emptyMap(),
    entryDescriptions: Map<String, String> = emptyMap(),
    onCustomEntryAction: ((WebSessionHistoryEntry) -> Unit)? = null,
    deleteBySelectionOnly: Boolean = false,
    removalLabel: String? = null,
    removalMessage: String? = null,
    statusContent: (@Composable () -> Unit)? = null,
    accentTone: KiyoriSemanticTone? = null,
) {
    val context = LocalContext.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }
    val linkCopiedMessage = stringResource(R.string.web_session_history_link_copied)
    val titleCopiedMessage = stringResource(R.string.web_session_history_title_copied)
    var selectedFilter by rememberSaveable { mutableStateOf(WebSessionHistoryFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var rangeSnapshot by remember { mutableStateOf<List<WebSessionHistoryEntry>?>(null) }
    var actionEntry by remember { mutableStateOf<WebSessionHistoryEntry?>(null) }
    var bookmarkDraft by remember { mutableStateOf<WebSessionBookmarkDraft?>(null) }
    var deleteRequest by remember { mutableStateOf<HistoryDeleteRequest?>(null) }
    var batchMode by rememberSaveable { mutableStateOf(false) }
    var selectedEntryKeys by remember { mutableStateOf(emptySet<WebSessionHistoryEntryKey>()) }
    // 搜索范围改变立即撤下旧结果，后台排序被取消后不能把旧条目重新变成可操作目标。
    val presentation by key(ReferentialKey(entries), selectedFilter, query, entryDescriptions) {
        produceState<HistoryPresentation?>(null) {
            value = withContext(Dispatchers.Default) {
                val filtered = filterWebSessionHistoryEntries(entries, selectedFilter,
                    if (entryDescriptions.isEmpty()) query else "") { ensureActive() }.let { rows ->
                    if (entryDescriptions.isEmpty() || query.isBlank()) rows else rows.filter { entry ->
                        ensureActive()
                        entry.title.contains(query.trim(), true) ||
                            (entryDescriptions[entry.url] ?: entry.url).contains(query.trim(), true) ||
                            entry.sourcePageUrl.contains(query.trim(), true)
                    }
                }
                val counts = mutableMapOf<WebSessionHistoryCategory, Int>()
                val allKeys = HashSet<WebSessionHistoryEntryKey>(entries.size)
                entries.forEachIndexed { index, entry ->
                    if (index % 256 == 0) ensureActive()
                    counts[entry.category] = (counts[entry.category] ?: 0) + 1
                    allKeys.add(entry.entryKey())
                }
                HistoryPresentation(filtered, filtered.mapTo(hashSetOf()) { it.entryKey() }, allKeys, counts)
            }
        }
    }
    val filteredEntries = presentation?.entries.orEmpty()
    val filteredEntryKeys = presentation?.keys.orEmpty()
    val allFilteredEntriesSelected =
        filteredEntryKeys.isNotEmpty() && filteredEntryKeys.all(selectedEntryKeys::contains)
    val bookmarkFolderOptions =
        remember(bookmarkFolders) {
            buildWebSessionBookmarkFolderTree(
                folders = bookmarkFolders,
                secret = false,
            ).map { entry ->
                WebSessionBookmarkFolderOption(
                    id = entry.id,
                    title = entry.title,
                    depth = entry.depth,
                )
            }
        }

    fun leaveBatchMode() {
        batchMode = false
        selectedEntryKeys = emptySet()
    }

    fun enterBatchMode(entry: WebSessionHistoryEntry) {
        actionEntry = null
        batchMode = true
        selectedEntryKeys = setOf(entry.entryKey())
    }

    BackHandler(enabled = systemBackEnabled && batchMode) {
        leaveBatchMode()
    }

    LaunchedEffect(presentation) {
        val availableKeys = presentation?.allKeys ?: return@LaunchedEffect
        selectedEntryKeys = selectedEntryKeys.intersect(availableKeys)
        actionEntry = actionEntry?.takeIf { entry -> entry.entryKey() in availableKeys }
    }
    LaunchedEffect(batchMode, presentation != null, filteredEntryKeys) {
        if (batchMode && presentation != null) {
            // Batch controls describe the current search/filter result. Removing hidden selections
            // keeps the visible count, select-all state, and destructive confirmation consistent.
            selectedEntryKeys = selectedEntryKeys.intersect(filteredEntryKeys)
        }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
    Column(modifier = Modifier.fillMaxSize()) {
        WebSessionDrawerHeader(
            title =
                if (batchMode) {
                    pluralStringResource(
                        R.plurals.web_session_history_selected_count,
                        selectedEntryKeys.size,
                        selectedEntryKeys.size,
                    )
                } else {
                    title ?: stringResource(R.string.web_session_history_title)
                },
            leadingIcon = if (title == "收藏") Icons.Filled.Favorite else KiyoriActionIcons.history,
            tone = WebSessionBrowserMenuTone.HISTORY,
            accentTone = accentTone,
            keepActionsWithTitle = true,
            navigationIcon =
                if (batchMode) {
                    {
                        IconButton(onClick = ::leaveBatchMode, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription =
                                    stringResource(R.string.web_session_history_batch_cancel),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                } else {
                    null
                },
            actions = {
                if (batchMode) {
                    WebSessionHeaderOutlinedActionButton(
                        title =
                            stringResource(
                                if (allFilteredEntriesSelected) {
                                    R.string.web_session_history_deselect_all
                                } else {
                                    R.string.web_session_history_select_all
                                }
                            ),
                        enabled = filteredEntryKeys.isNotEmpty(),
                        onClick = {
                            selectedEntryKeys =
                                if (allFilteredEntriesSelected) {
                                    selectedEntryKeys - filteredEntryKeys
                                } else {
                                    selectedEntryKeys + filteredEntryKeys
                                }
                        },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    WebSessionHeaderOutlinedActionButton(
                        title = removalLabel ?: stringResource(R.string.web_session_history_delete),
                        enabled = presentation != null && selectedEntryKeys.any(filteredEntryKeys::contains),
                        tone = KiyoriSemanticTone.RED,
                        onClick = {
                            deleteRequest =
                                HistoryDeleteRequest(
                                    entryTitle = null,
                                    entryKeys = selectedEntryKeys.intersect(filteredEntryKeys),
                                    remove = onDeleteHistoryEntries,
                                )
                        },
                    )
                } else {
                    if (deleteBySelectionOnly) {
                        WebSessionHeaderOutlinedActionButton(title = "选择", enabled = filteredEntryKeys.isNotEmpty(),
                            onClick = { batchMode = true; selectedEntryKeys = emptySet() })
                        Spacer(Modifier.width(6.dp))
                    }
                    WebSessionHeaderOutlinedActionButton(
                        title = removalLabel ?: stringResource(R.string.web_session_history_delete),
                        enabled = filteredEntryKeys.isNotEmpty(),
                        tone = KiyoriSemanticTone.RED,
                        onClick = {
                            if (deleteBySelectionOnly) {
                                deleteRequest = HistoryDeleteRequest(null, filteredEntryKeys, onDeleteHistoryEntries)
                            } else rangeSnapshot = filteredEntries.toList()
                        },
                    )
                }
            },
        )

        if (historyReadFailed) {
            Text("浏览历史读取失败，原记录已保留", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }
        statusContent?.invoke()
        HistorySearchField(
            value = query,
            onValueChange = { query = it },
            onClear = { query = "" },
            modifier = Modifier.padding(horizontal = 12.dp),
            hint = title?.let { "搜索$it" },
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filters.forEach { filter ->
                HistoryFilterChip(
                    label = filterLabels[filter] ?: historyFilterLabel(filter),
                    count = if (filter.category == null) entries.size else presentation?.counts?.get(filter.category) ?: 0,
                    selected = selectedFilter == filter,
                    accentTone = accentTone,
                    onClick = { selectedFilter = filter },
                )
            }
        }

        if (presentation == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator()
            }
        } else if (filteredEntries.isEmpty()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title =
                        if (entries.isEmpty()) {
                            title?.let { "暂无${it}记录" } ?: stringResource(R.string.web_session_history_empty)
                        } else {
                            stringResource(R.string.web_session_history_empty_filter)
                        },
                    icon = if (title == "收藏") Icons.Filled.Favorite else KiyoriActionIcons.history,
                )
            }
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentPadding =
                    PaddingValues(
                        start = 10.dp,
                        top = 8.dp,
                        end = 10.dp,
                        bottom = 18.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(
                    items = filteredEntries,
                    key = { entry -> "${entry.category}_${entry.url}_${entry.visitedAt}" },
                ) { entry ->
                    HistoryEntryRow(
                        entry = entry,
                        description = entryDescriptions[entry.url],
                        categoryLabel = filters.firstOrNull { it.category == entry.category }?.let(filterLabels::get),
                        batchMode = batchMode,
                        selected = entry.entryKey() in selectedEntryKeys,
                        accentTone = accentTone,
                        onClick = {
                            if (batchMode) {
                                val key = entry.entryKey()
                                selectedEntryKeys =
                                    if (key in selectedEntryKeys) {
                                        selectedEntryKeys - key
                                    } else {
                                        selectedEntryKeys + key
                                    }
                            } else {
                                onOpenEntry(entry)
                            }
                        },
                        onLongClick = {
                            if (!batchMode) {
                                if (onCustomEntryAction != null && entry.url in entryDescriptions) onCustomEntryAction(entry)
                                else if (entry.actionKind() != null) actionEntry = entry
                                else enterBatchMode(entry)
                            }
                        },
                    )
                }
            }
        }
    }
        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }

    rangeSnapshot?.let { snapshot ->
        val frozenAt = remember(snapshot) { System.currentTimeMillis() }
        val categoryName = filterLabels[selectedFilter] ?: historyFilterLabel(selectedFilter)
        val choices = remember(snapshot, selectedFilter, frozenAt) {
            WebSessionHistoryDeleteRange.entries.associateWith { range ->
                historyDeletionKeys(snapshot, selectedFilter.category, range, frozenAt)
            }
        }
        HistoryDeleteRangeSheet(
            choices = choices,
            onDismiss = { rangeSnapshot = null },
            onSelectRange = { range, label ->
                val keys = choices.getValue(range)
                val scopeLabel = if (query.isBlank()) categoryName else "$categoryName · 当前搜索结果"
                deleteRequest = HistoryDeleteRequest(
                    entryTitle = null,
                    entryKeys = keys,
                    remove = onDeleteHistoryEntries,
                    rangeMessage = "确定删除“$scopeLabel”中${label}的 ${keys.size} 条记录吗？其他记录和源文件将保留。",
                )
            },
        )
    }

    actionEntry?.let { entry ->
        val actionKind = entry.actionKind()
        if (actionKind != null) {
            val sourcePageUrl = entry.validSourcePageUrl()
            WebSessionHistoryActionDialog(
                entry = entry,
                actionKind = actionKind,
                sourcePageUrl = sourcePageUrl,
                onDismiss = { actionEntry = null },
                onOpenEntry = {
                    if (onOpenEntry(entry)) {
                        actionEntry = null
                    }
                },
                onOpenSourcePage = {
                    sourcePageUrl?.let(onOpenWebUrl)
                    actionEntry = null
                },
                onAddBookmark = {
                    bookmarkDraft =
                        WebSessionBookmarkDraft(
                            title = entry.title,
                            url = entry.url,
                            iconUrl = buildWebSessionFaviconUrl(entry.url),
                            folderId = null,
                        )
                    actionEntry = null
                },
                onCopyLink = {
                    copyHistoryText(context, entry.title, entry.url)
                    snackbarFeedback.show(linkCopiedMessage)
                    actionEntry = null
                },
                onCopyTitle = {
                    copyHistoryText(context, entry.title, entry.title)
                    snackbarFeedback.show(titleCopiedMessage)
                    actionEntry = null
                },
                onDeleteEntry = {
                    deleteRequest =
                        HistoryDeleteRequest(
                            entryTitle = entry.title,
                            entryKeys = setOf(entry.entryKey()),
                            remove = onDeleteHistoryEntries,
                        )
                    actionEntry = null
                },
                onStartBatchDelete = { enterBatchMode(entry) },
            )
        }
    }

    bookmarkDraft?.let { draft ->
        WebSessionBookmarkEditorDialog(
            title = stringResource(R.string.web_session_history_add_bookmark),
            tone = WebSessionBrowserMenuTone.ADD_BOOKMARK,
            initialDraft = draft,
            folderOptions = bookmarkFolderOptions,
            onDismiss = { bookmarkDraft = null },
            onConfirm = { confirmed ->
                onBookmarkMutation(WebSessionBookmarkMutation.SaveBookmark(confirmed, secret = false))
            },
        )
    }

    deleteRequest?.let { request ->
        WebSessionHistoryDeleteConfirmationDialog(
            titleOverride = removalLabel,
            messageOverride = request.rangeMessage ?: removalMessage,
            entryTitle = request.entryTitle,
            selectedCount = request.entryKeys.size,
            deleting = deleting,
            failed = deleteFailed,
            onDismiss = {
                deleteFailed = false
                deleteRequest = null
            },
            onConfirm = {
                if (!deleting) {
                    deleting = true
                    deleteFailed = false
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            request.remove(request.entryKeys)
                            ensureActive()
                            deleteRequest = null
                            if (batchMode) leaveBatchMode()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            deleteFailed = true
                        } finally {
                            deleting = false
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun HistorySearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    KiyoriSearchField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(),
        placeholder = hint ?: stringResource(R.string.web_session_history_search_hint),
        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
        trailingIcon = { if (value.isNotBlank()) IconButton(onClick = onClear) {
            Icon(Icons.Outlined.Close, stringResource(R.string.clear), Modifier.size(18.dp))
        } },
    )
}

@Composable
private fun HistoryFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    accentTone: KiyoriSemanticTone? = null,
) {
    if (accentTone != null) WebSessionFilterChip("$label $count", selected, accentTone, onClick)
    else WebSessionFilterChip("$label $count", selected, WebSessionBrowserMenuTone.HISTORY, onClick)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryEntryRow(
    entry: WebSessionHistoryEntry,
    batchMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    description: String? = null,
    categoryLabel: String? = null,
    accentTone: KiyoriSemanticTone? = null,
) {
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val reducedMotion = rememberKiyoriReducedMotion()
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = if (batchMode) Role.Checkbox else Role.Button,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).semantics { if (batchMode) this.selected = selected },
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = historyCategoryIcon(entry.category),
                tone = historyCategoryTone(entry.category),
                contentDescription = null,
                containerSize = 38.dp,
                iconSize = 20.dp,
                shape = KiyoriUiShapes.control,
            )
            Column(
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = entry.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = description ?: entry.url,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = categoryLabel ?: historyEntryKindLabel(entry),
                        color = historyCategoryTone(entry.category).resolveColors().icon,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    entry.sourcePageUrl.takeIf(String::isNotBlank)?.let { sourcePageUrl ->
                        Text(
                            text = sourcePageUrl,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (entry.visitedAt > 0) Text(
                        text = dateFormat.format(Date(entry.visitedAt)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            AnimatedVisibility(
                visible = batchMode,
                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            ) {
                Icon(
                    imageVector =
                        if (selected) {
                            Icons.Filled.CheckCircle
                        } else {
                            Icons.Filled.RadioButtonUnchecked
                        },
                    contentDescription =
                        stringResource(
                            if (selected) {
                                R.string.web_session_history_selected
                            } else {
                                R.string.web_session_history_not_selected
                            }
                        ),
                    tint =
                        if (selected) {
                            accentTone?.resolveColors()?.icon ?: WebSessionBrowserMenuTone.HISTORY.resolveColors().icon
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.padding(start = 8.dp).size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun HistoryDeleteRangeSheet(
    onDismiss: () -> Unit,
    choices: Map<WebSessionHistoryDeleteRange, Set<WebSessionHistoryEntryKey>>,
    onSelectRange: (WebSessionHistoryDeleteRange, String) -> Unit,
) {
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        Column(modifier = Modifier.fillMaxWidth()) {
            WebSessionBrowserDialogHeader(
                icon = Icons.Filled.History,
                tone = WebSessionBrowserMenuTone.HISTORY,
                title = stringResource(R.string.web_session_history_delete_range_title),
            )
            HorizontalDivider(
                color = WebSessionBrowserMenuTone.HISTORY.resolveColors().icon.copy(alpha = 0.16f),
            )
            WebSessionHistoryDeleteRange.entries.forEach { range ->
                val count = choices.getValue(range).size
                val label = historyDeleteRangeLabel(range)
                Text(
                    text = "$label · $count 条",
                    color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(enabled = count > 0, role = Role.Button) {
                                onSelectRange(range, label)
                                dismissDrawer()
                            }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Text(
                text = stringResource(R.string.web_session_history_delete_cancel),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClick = dismissDrawer)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun historyFilterLabel(filter: WebSessionHistoryFilter): String =
    stringResource(
        when (filter) {
            WebSessionHistoryFilter.ALL -> R.string.web_session_history_filter_all
            WebSessionHistoryFilter.WEB -> R.string.web_session_history_filter_web
            WebSessionHistoryFilter.VIDEO -> R.string.web_session_history_filter_video
            WebSessionHistoryFilter.MUSIC -> R.string.web_session_history_filter_music
            WebSessionHistoryFilter.NOVEL -> R.string.web_session_history_filter_novel
            WebSessionHistoryFilter.OTHER -> R.string.web_session_history_filter_other
        }
    )

@Composable
private fun historyEntryKindLabel(entry: WebSessionHistoryEntry): String =
    when (entry.category) {
        WebSessionHistoryCategory.WEB -> stringResource(R.string.web_session_history_kind_web)
        WebSessionHistoryCategory.VIDEO ->
            if (entry.mediaOrigin == WebSessionHistoryMediaOrigin.LOCAL) {
                stringResource(R.string.web_session_history_kind_local_video)
            } else {
                stringResource(R.string.web_session_history_kind_online_video)
            }
        WebSessionHistoryCategory.MUSIC -> stringResource(R.string.web_session_history_filter_music)
        WebSessionHistoryCategory.NOVEL -> stringResource(R.string.web_session_history_filter_novel)
        WebSessionHistoryCategory.OTHER -> stringResource(R.string.web_session_history_filter_other)
    }

@Composable
private fun historyDeleteRangeLabel(range: WebSessionHistoryDeleteRange): String =
    stringResource(
        when (range) {
            WebSessionHistoryDeleteRange.PAST_HOUR ->
                R.string.web_session_history_delete_past_hour
            WebSessionHistoryDeleteRange.PAST_DAY ->
                R.string.web_session_history_delete_past_day
            WebSessionHistoryDeleteRange.PAST_WEEK ->
                R.string.web_session_history_delete_past_week
            WebSessionHistoryDeleteRange.ALL_TIME ->
                R.string.web_session_history_delete_all_time
        }
    )

private fun historyCategoryIcon(category: WebSessionHistoryCategory): ImageVector =
    when (category) {
        WebSessionHistoryCategory.WEB -> Icons.Filled.Web
        WebSessionHistoryCategory.VIDEO -> Icons.Filled.PlayArrow
        WebSessionHistoryCategory.MUSIC -> Icons.Filled.MusicNote
        WebSessionHistoryCategory.NOVEL -> Icons.AutoMirrored.Filled.LibraryBooks
        WebSessionHistoryCategory.OTHER -> Icons.Filled.History
    }

private fun historyCategoryTone(category: WebSessionHistoryCategory): KiyoriSemanticTone =
    when (category) {
        WebSessionHistoryCategory.WEB -> KiyoriSemanticTone.BLUE
        WebSessionHistoryCategory.VIDEO -> KiyoriSemanticTone.CYAN
        WebSessionHistoryCategory.MUSIC -> KiyoriSemanticTone.PINK
        WebSessionHistoryCategory.NOVEL -> KiyoriSemanticTone.PURPLE
        WebSessionHistoryCategory.OTHER -> KiyoriSemanticTone.ORANGE
    }

private fun copyHistoryText(
    context: Context,
    label: String,
    text: String,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
