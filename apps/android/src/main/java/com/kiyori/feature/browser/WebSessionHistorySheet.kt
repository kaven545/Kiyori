package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Web
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryActionKind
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
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.historyDeletionKeys
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.validSourcePageUrl
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.ReferentialKey
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriSheetBackHandler
import com.kiyori.ui.components.KiyoriSheetNavigator
import com.kiyori.ui.components.rememberKiyoriSheetBackStack
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.net.URI
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 历史/收藏抽屉显式业务模式。图标与语义只由此枚举决定，绝不从显示标题字符串推断。
 */
internal enum class HistorySheetMode {
    HISTORY,
    FAVORITES,
}

internal fun resolveHistorySheetIcon(mode: HistorySheetMode): ImageVector =
    when (mode) {
        HistorySheetMode.HISTORY -> KiyoriActionIcons.history
        HistorySheetMode.FAVORITES -> Icons.Filled.Favorite
    }

internal fun resolveHistorySheetDefaultTitle(mode: HistorySheetMode): String =
    when (mode) {
        HistorySheetMode.HISTORY -> "历史"
        HistorySheetMode.FAVORITES -> "收藏"
    }

internal enum class BrowserSecondarySection(val label: String) {
    BOOKMARKS("书签"),
    HISTORY("历史"),
    DOWNLOADS("下载"),
}

internal fun resolveHistoryDateGroupLabel(
    visitedAtMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (visitedAtMillis <= 0L) return ""
    val entryDate = Instant.ofEpochMilli(visitedAtMillis).atZone(zoneId).toLocalDate()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
    val daysDiff = ChronoUnit.DAYS.between(entryDate, today)
    return when {
        daysDiff <= 0L -> "今天"
        daysDiff == 1L -> "昨天"
        else -> "更早"
    }
}

internal fun extractHistoryHost(url: String): String =
    runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }
        .getOrNull()
        ?.takeIf(String::isNotBlank)
        ?: url

/**
 * 浏览器二级抽屉顶部统一切换条（书签 / 历史 / 下载），对标 07-Layout 04/05 胶囊分段导航。
 */
@Composable
internal fun BrowserSecondarySectionTabs(
    current: BrowserSecondarySection,
    onSelect: (BrowserSecondarySection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = KiyoriUiShapes.pill,
        color = mist.sunkenFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrowserSecondarySection.entries.forEach { section ->
                val selected = section == current
                val toneColors = when (section) {
                    BrowserSecondarySection.BOOKMARKS -> WebSessionBrowserMenuTone.BOOKMARKS.resolveColors()
                    BrowserSecondarySection.HISTORY -> WebSessionBrowserMenuTone.HISTORY.resolveColors()
                    BrowserSecondarySection.DOWNLOADS -> WebSessionBrowserMenuTone.DOWNLOADS.resolveColors()
                }
                val bg by animateColorAsState(
                    targetValue = if (selected) toneColors.container else Color.Transparent,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "browserSectionTabBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) toneColors.content else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "browserSectionTabFg",
                )
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .clip(KiyoriUiShapes.pill)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            interactionSource = interaction,
                            indication = null,
                            onClick = { if (!selected) onSelect(section) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriPressScale(interaction)
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(KiyoriUiShapes.pill),
                        shape = KiyoriUiShapes.pill,
                        color = bg,
                        border = if (selected) {
                            BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                toneColors.icon.copy(alpha = 0.38f),
                            )
                        } else {
                            null
                        },
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = section.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface HistorySheetStep {
    data object List : HistorySheetStep
    data class Detail(val entry: WebSessionHistoryEntry) : HistorySheetStep
}

private data class HistoryDeleteRequest(
    val entryTitle: String?,
    val entryKeys: Set<WebSessionHistoryEntryKey>,
    // 保存确认时的处理器，应用壳可用它核对当时投影的文档进度和歌曲信息。
    val remove: suspend (Set<WebSessionHistoryEntryKey>) -> Unit,
    val rangeMessage: String? = null,
)

private data class HistoryDateGroup(
    val label: String,
    val entries: List<WebSessionHistoryEntry>,
)

private data class HistoryPresentation(
    val entries: List<WebSessionHistoryEntry>,
    val groups: List<HistoryDateGroup>,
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
    mode: HistorySheetMode = HistorySheetMode.HISTORY,
    onSwitchBrowserSection: ((BrowserSecondarySection) -> Unit)? = null,
    onOpenEntryInNewTab: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val scope = rememberCoroutineScope()
    val sheetIcon = resolveHistorySheetIcon(mode)
    val navigatorBackStack = rememberKiyoriSheetBackStack<HistorySheetStep>(HistorySheetStep.List)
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
                val filtered = filterWebSessionHistoryEntries(
                    entries,
                    selectedFilter,
                    if (entryDescriptions.isEmpty()) query else "",
                ) { ensureActive() }.let { rows ->
                    if (entryDescriptions.isEmpty() || query.isBlank()) {
                        rows
                    } else {
                        val trimmedQuery = query.trim()
                        rows.filter { entry ->
                            ensureActive()
                            entry.title.contains(trimmedQuery, true) ||
                                (entryDescriptions[entry.url] ?: entry.url).contains(trimmedQuery, true) ||
                                entry.sourcePageUrl.contains(trimmedQuery, true)
                        }
                    }
                }
                val counts = mutableMapOf<WebSessionHistoryCategory, Int>()
                val allKeys = HashSet<WebSessionHistoryEntryKey>(entries.size)
                entries.forEachIndexed { index, entry ->
                    if (index % 256 == 0) ensureActive()
                    counts[entry.category] = (counts[entry.category] ?: 0) + 1
                    allKeys.add(entry.entryKey())
                }
                val nowMillis = System.currentTimeMillis()
                val zoneId = ZoneId.systemDefault()
                val grouped = LinkedHashMap<String, MutableList<WebSessionHistoryEntry>>()
                filtered.forEachIndexed { index, entry ->
                    if (index % 256 == 0) ensureActive()
                    val label = resolveHistoryDateGroupLabel(entry.visitedAt, nowMillis, zoneId)
                    grouped.getOrPut(label) { mutableListOf() }.add(entry)
                }
                val groups = grouped.map { (label, list) -> HistoryDateGroup(label, list) }
                HistoryPresentation(
                    entries = filtered,
                    groups = groups,
                    keys = filtered.mapTo(hashSetOf()) { it.entryKey() },
                    allKeys = allKeys,
                    counts = counts,
                )
            }
        }
    }
    val filteredEntries = presentation?.entries.orEmpty()
    val filteredGroups = presentation?.groups.orEmpty()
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

    LaunchedEffect(presentation) {
        val availableKeys = presentation?.allKeys ?: return@LaunchedEffect
        selectedEntryKeys = selectedEntryKeys.intersect(availableKeys)
        actionEntry = actionEntry?.takeIf { entry -> entry.entryKey() in availableKeys }
        val activeDetail = navigatorBackStack.current as? HistorySheetStep.Detail
        if (activeDetail != null && activeDetail.entry.entryKey() !in availableKeys) {
            navigatorBackStack.pop()
        }
    }
    LaunchedEffect(batchMode, presentation != null, filteredEntryKeys) {
        if (batchMode && presentation != null) {
            // Batch controls describe the current search/filter result. Removing hidden selections
            // keeps the visible count, select-all state, and destructive confirmation consistent.
            selectedEntryKeys = selectedEntryKeys.intersect(filteredEntryKeys)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        KiyoriSheetNavigator(
            backStack = navigatorBackStack,
            modifier = Modifier.fillMaxSize(),
        ) { step ->
            when (step) {
                HistorySheetStep.List -> {
                    // 按 LIFO 注册顺序：先退出批量多选 -> 再清除搜索词 -> 最后交给外层关闭抽屉。
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && query.isNotBlank()) {
                        query = ""
                    }
                    KiyoriSheetBackHandler(enabled = systemBackEnabled && batchMode) {
                        leaveBatchMode()
                    }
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
                            leadingIcon = sheetIcon,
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
                                                },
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
                                        WebSessionHeaderOutlinedActionButton(
                                            title = "选择",
                                            enabled = filteredEntryKeys.isNotEmpty(),
                                            onClick = {
                                                batchMode = true
                                                selectedEntryKeys = emptySet()
                                            },
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    WebSessionHeaderOutlinedActionButton(
                                        title = removalLabel ?: stringResource(R.string.web_session_history_delete),
                                        enabled = filteredEntryKeys.isNotEmpty(),
                                        tone = KiyoriSemanticTone.RED,
                                        onClick = {
                                            if (deleteBySelectionOnly) {
                                                deleteRequest = HistoryDeleteRequest(null, filteredEntryKeys, onDeleteHistoryEntries)
                                            } else {
                                                rangeSnapshot = filteredEntries.toList()
                                            }
                                        },
                                    )
                                }
                            },
                        )

                        if (onSwitchBrowserSection != null && !batchMode) {
                            BrowserSecondarySectionTabs(
                                current = BrowserSecondarySection.HISTORY,
                                onSelect = onSwitchBrowserSection,
                            )
                        }

                        if (historyReadFailed) {
                            Text(
                                text = "浏览历史读取失败，原记录已保留",
                                modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.error,
                            )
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
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.CircularProgressIndicator()
                            }
                        } else if (filteredEntries.isEmpty()) {
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                WebSessionEmptyState(
                                    icon = sheetIcon,
                                    title =
                                        if (entries.isEmpty()) {
                                            title?.let { "暂无${it}记录" } ?: stringResource(R.string.web_session_history_empty)
                                        } else {
                                            stringResource(R.string.web_session_history_empty_filter)
                                        },
                                    tone = accentTone ?: WebSessionBrowserMenuTone.HISTORY.resolveSemanticTone(),
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                contentPadding =
                                    PaddingValues(
                                        start = 12.dp,
                                        top = 6.dp,
                                        end = 12.dp,
                                        bottom = 20.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                filteredGroups.forEach { group ->
                                    if (group.label.isNotBlank()) {
                                        item(key = "history_group_${group.label}") {
                                            val groupMist = kiyoriMistBackdropColors()
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                WebSessionSectionLabel(
                                                    text = group.label,
                                                    tone = accentTone ?: WebSessionBrowserMenuTone.HISTORY.resolveSemanticTone(),
                                                )
                                                Surface(
                                                    shape = KiyoriUiShapes.pill,
                                                    color = groupMist.pillFill,
                                                    border = BorderStroke(
                                                        KiyoriSurfaceTokens.outlineWidth,
                                                        groupMist.pillHairline,
                                                    ),
                                                    tonalElevation = 0.dp,
                                                    shadowElevation = 0.dp,
                                                ) {
                                                    Text(
                                                        text = "${group.entries.size}",
                                                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    items(
                                        items = group.entries,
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
                                                    if (onCustomEntryAction != null && entry.url in entryDescriptions) {
                                                        onCustomEntryAction(entry)
                                                    } else if (entry.actionKind() != null) {
                                                        navigatorBackStack.push(HistorySheetStep.Detail(entry))
                                                    } else {
                                                        enterBatchMode(entry)
                                                    }
                                                }
                                            },
                                            onOpenDetail =
                                                if (!batchMode) {
                                                    {
                                                        if (onCustomEntryAction != null && entry.url in entryDescriptions) {
                                                            onCustomEntryAction(entry)
                                                        } else {
                                                            navigatorBackStack.push(HistorySheetStep.Detail(entry))
                                                        }
                                                    }
                                                } else {
                                                    null
                                                },
                                        )
                                    }
                                }
                            }
                        }

                        if (batchMode) {
                            HistoryBatchBottomBar(
                                selectedCount = selectedEntryKeys.intersect(filteredEntryKeys).size,
                                allSelected = allFilteredEntriesSelected,
                                hasVisibleItems = filteredEntryKeys.isNotEmpty(),
                                removalLabel = removalLabel ?: stringResource(R.string.web_session_history_delete),
                                onToggleSelectAll = {
                                    selectedEntryKeys =
                                        if (allFilteredEntriesSelected) {
                                            selectedEntryKeys - filteredEntryKeys
                                        } else {
                                            selectedEntryKeys + filteredEntryKeys
                                        }
                                },
                                onDeleteSelected = {
                                    val targets = selectedEntryKeys.intersect(filteredEntryKeys)
                                    if (targets.isNotEmpty()) {
                                        deleteRequest =
                                            HistoryDeleteRequest(
                                                entryTitle = null,
                                                entryKeys = targets,
                                                remove = onDeleteHistoryEntries,
                                            )
                                    }
                                },
                                onCancel = ::leaveBatchMode,
                            )
                        }
                    }
                }

                is HistorySheetStep.Detail -> {
                    val entry = step.entry
                    HistoryEntryDetailStep(
                        entry = entry,
                        description = entryDescriptions[entry.url],
                        accentTone = accentTone,
                        removalLabel = removalLabel,
                        onBack = { navigatorBackStack.pop() },
                        onOpenEntry = {
                            if (onOpenEntry(entry)) {
                                navigatorBackStack.pop()
                            }
                        },
                        onOpenInNewTab = {
                            val targetUrl = entry.validSourcePageUrl() ?: entry.url
                            if (onOpenEntryInNewTab != null) {
                                onOpenEntryInNewTab(targetUrl)
                            } else {
                                onOpenWebUrl(targetUrl)
                            }
                        },
                        onAddBookmark =
                            if (entry.actionKind() == WebSessionHistoryActionKind.WEB_PAGE) {
                                {
                                    bookmarkDraft =
                                        WebSessionBookmarkDraft(
                                            title = entry.title,
                                            url = entry.url,
                                            iconUrl = buildWebSessionFaviconUrl(entry.url),
                                            folderId = null,
                                        )
                                }
                            } else {
                                null
                            },
                        onCopyLink = {
                            copyHistoryText(context, entry.title, entry.url)
                            snackbarFeedback.show(linkCopiedMessage)
                        },
                        onCopyTitle = {
                            copyHistoryText(context, entry.title, entry.title)
                            snackbarFeedback.show(titleCopiedMessage)
                        },
                        onShareEntry = {
                            shareHistoryEntry(context, entry)
                        },
                        onStartBatchDelete = {
                            navigatorBackStack.pop()
                            enterBatchMode(entry)
                        },
                        onDeleteEntry = {
                            deleteRequest =
                                HistoryDeleteRequest(
                                    entryTitle = entry.title,
                                    entryKeys = setOf(entry.entryKey()),
                                    remove = onDeleteHistoryEntries,
                                )
                        },
                    )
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
                            if (navigatorBackStack.canPop) navigatorBackStack.pop()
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

private fun WebSessionBrowserMenuTone.resolveSemanticTone(): KiyoriSemanticTone =
    when (this) {
        WebSessionBrowserMenuTone.BOOKMARKS -> KiyoriSemanticTone.ORANGE
        WebSessionBrowserMenuTone.HISTORY -> KiyoriSemanticTone.BLUE
        WebSessionBrowserMenuTone.DOWNLOADS -> KiyoriSemanticTone.GREEN
        else -> KiyoriSemanticTone.BLUE
    }

@Composable
private fun HistoryEntryDetailStep(
    entry: WebSessionHistoryEntry,
    description: String?,
    accentTone: KiyoriSemanticTone?,
    removalLabel: String?,
    onBack: () -> Unit,
    onOpenEntry: () -> Unit,
    onOpenInNewTab: () -> Unit,
    onAddBookmark: (() -> Unit)?,
    onCopyLink: () -> Unit,
    onCopyTitle: () -> Unit,
    onShareEntry: () -> Unit,
    onStartBatchDelete: () -> Unit,
    onDeleteEntry: () -> Unit,
) {
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val hostText = remember(entry.url) { extractHistoryHost(entry.url) }
    val sourcePageUrl = remember(entry) { entry.validSourcePageUrl() }
    val mist = kiyoriMistBackdropColors()
    val categoryTone = historyCategoryTone(entry.category)
    val destructiveColor = KiyoriSemanticTone.RED.resolveColors().content

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        WebSessionDrawerHeader(
            title = "记录详情",
            leadingIcon = historyCategoryIcon(entry.category),
            tone = WebSessionBrowserMenuTone.HISTORY,
            accentTone = accentTone ?: categoryTone,
            keepActionsWithTitle = true,
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回历史列表",
                    )
                }
            },
        )
        HorizontalDivider(
            thickness = KiyoriSurfaceTokens.outlineWidth,
            color = mist.chromeHairline,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WebSessionItemCard(highlightTone = categoryTone) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = historyCategoryIcon(entry.category),
                            tone = categoryTone,
                            contentDescription = null,
                            containerSize = 38.dp,
                            iconSize = 19.dp,
                            shape = KiyoriUiShapes.control,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${historyEntryKindLabel(entry)} · $hostText",
                                style = MaterialTheme.typography.labelSmall,
                                color = categoryTone.resolveColors().content,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(
                        thickness = KiyoriSurfaceTokens.outlineWidth,
                        color = mist.rowDivider,
                    )
                    Text(
                        text = description ?: entry.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    sourcePageUrl?.let { source ->
                        Text(
                            text = stringResource(R.string.web_session_history_source_page_value, source),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (entry.visitedAt > 0L) {
                        Text(
                            text = "访问时间：${dateFormat.format(Date(entry.visitedAt))}",
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            WebSessionSectionLabel(text = "快捷操作", tone = categoryTone)
            WebSessionItemCard(highlightTone = categoryTone) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HistoryDetailActionRow(
                        icon = if (entry.actionKind() == WebSessionHistoryActionKind.VIDEO) {
                            Icons.Filled.PlayArrow
                        } else {
                            Icons.Filled.OpenInBrowser
                        },
                        title = if (entry.actionKind() == WebSessionHistoryActionKind.VIDEO) {
                            stringResource(R.string.web_session_history_play_video)
                        } else {
                            stringResource(R.string.web_session_history_open_web)
                        },
                        tone = KiyoriSemanticTone.BLUE,
                        onClick = onOpenEntry,
                    )
                    if (entry.actionKind() != null) {
                        HistoryDetailActionRow(
                            icon = Icons.AutoMirrored.Outlined.OpenInNew,
                            title = if (sourcePageUrl != null) {
                                stringResource(R.string.web_session_history_open_source_page)
                            } else {
                                "在新标签页打开"
                            },
                            tone = KiyoriSemanticTone.GREEN,
                            onClick = onOpenInNewTab,
                        )
                    }
                    onAddBookmark?.let { addBookmark ->
                        HistoryDetailActionRow(
                            icon = Icons.Filled.Bookmark,
                            title = stringResource(R.string.web_session_history_add_bookmark),
                            tone = KiyoriSemanticTone.ORANGE,
                            onClick = addBookmark,
                        )
                    }
                    HistoryDetailActionRow(
                        icon = Icons.Outlined.ContentCopy,
                        title = stringResource(R.string.web_session_history_copy_link),
                        tone = KiyoriSemanticTone.PURPLE,
                        onClick = onCopyLink,
                    )
                    HistoryDetailActionRow(
                        icon = Icons.Filled.TextFields,
                        title = stringResource(R.string.web_session_history_copy_title),
                        tone = KiyoriSemanticTone.CYAN,
                        onClick = onCopyTitle,
                    )
                    HistoryDetailActionRow(
                        icon = Icons.Outlined.Share,
                        title = "分享记录",
                        tone = KiyoriSemanticTone.BLUE,
                        onClick = onShareEntry,
                    )
                    HistoryDetailActionRow(
                        icon = Icons.Filled.SelectAll,
                        title = stringResource(R.string.web_session_history_batch_delete),
                        tone = KiyoriSemanticTone.ORANGE,
                        onClick = onStartBatchDelete,
                        showDivider = false,
                    )
                }
            }

            WebSessionItemCard(highlightTone = KiyoriSemanticTone.RED) {
                HistoryDetailActionRow(
                    icon = Icons.Outlined.Delete,
                    title = removalLabel ?: stringResource(R.string.web_session_history_delete_entry),
                    tone = KiyoriSemanticTone.RED,
                    titleColor = destructiveColor,
                    onClick = onDeleteEntry,
                    showDivider = false,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun HistoryDetailActionRow(
    icon: ImageVector,
    title: String,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    showDivider: Boolean = true,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 17.dp,
                shape = KiyoriUiShapes.small,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = titleColor,
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 58.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.cardHairline,
            )
        }
    }
}

@Composable
private fun HistoryBatchBottomBar(
    selectedCount: Int,
    allSelected: Boolean,
    hasVisibleItems: Boolean,
    removalLabel: String,
    onToggleSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onCancel: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = mist.chromeFallbackFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.chromeHairline,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebSessionHeaderOutlinedActionButton(
                    title = if (allSelected) "取消全选" else "全选",
                    enabled = hasVisibleItems,
                    onClick = onToggleSelectAll,
                )
                WebSessionHeaderOutlinedActionButton(
                    title = "取消",
                    onClick = onCancel,
                )
                Spacer(modifier = Modifier.weight(1f))
                WebSessionHeaderOutlinedActionButton(
                    title = if (selectedCount > 0) "$removalLabel ($selectedCount)" else removalLabel,
                    enabled = selectedCount > 0,
                    tone = KiyoriSemanticTone.RED,
                    onClick = onDeleteSelected,
                )
            }
        }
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
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = hint ?: stringResource(R.string.web_session_history_search_hint),
        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
        trailingIcon = {
            if (value.isNotBlank()) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.clear), Modifier.size(18.dp))
                }
            }
        },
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
    if (accentTone != null) {
        WebSessionFilterChip("$label $count", selected, accentTone, onClick)
    } else {
        WebSessionFilterChip("$label $count", selected, WebSessionBrowserMenuTone.HISTORY, onClick)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryEntryRow(
    entry: WebSessionHistoryEntry,
    batchMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onOpenDetail: (() -> Unit)? = null,
    description: String? = null,
    categoryLabel: String? = null,
    accentTone: KiyoriSemanticTone? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val highlightColor = accentTone?.resolveColors()?.icon ?: WebSessionBrowserMenuTone.HISTORY.resolveColors().icon
    val categoryTone = historyCategoryTone(entry.category)
    val categoryColors = categoryTone.resolveColors()
    val highlighted = batchMode && selected
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .kiyoriPressScale(interaction)
                .clip(KiyoriUiShapes.card)
                .then(
                    if (highlighted) Modifier
                    else Modifier.kiyoriGlassCardEdge(cornerRadius = 14.dp, colors = mist),
                )
                .combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    role = if (batchMode) Role.Checkbox else Role.Button,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).semantics { if (batchMode) this.selected = selected },
        shape = KiyoriUiShapes.card,
        color = if (highlighted) {
            (accentTone?.resolveColors()?.container ?: WebSessionBrowserMenuTone.HISTORY.resolveColors().container)
        } else {
            mist.cardFill
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (highlighted) {
            BorderStroke(1.dp, highlightColor.copy(alpha = 0.50f))
        } else {
            null
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = historyCategoryIcon(entry.category),
                tone = categoryTone,
                contentDescription = null,
                containerSize = 38.dp,
                iconSize = 19.dp,
                shape = KiyoriUiShapes.control,
            )
            Column(
                modifier = Modifier.weight(1f).padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = entry.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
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
                    Surface(
                        shape = KiyoriUiShapes.extraSmall,
                        color = categoryColors.container,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Text(
                            text = categoryLabel ?: historyEntryKindLabel(entry),
                            color = categoryColors.content,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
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
                    if (entry.visitedAt > 0) {
                        Text(
                            text = dateFormat.format(Date(entry.visitedAt)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        )
                    }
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
                            },
                        ),
                    tint = if (selected) highlightColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp).size(22.dp),
                )
            }
            if (!batchMode && onOpenDetail != null) {
                IconButton(
                    onClick = onOpenDetail,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "查看记录详情",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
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
    val mist = kiyoriMistBackdropColors()
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        Column(modifier = Modifier.fillMaxWidth()) {
            WebSessionBrowserDialogHeader(
                icon = Icons.Filled.History,
                tone = WebSessionBrowserMenuTone.HISTORY,
                title = stringResource(R.string.web_session_history_delete_range_title),
            )
            HorizontalDivider(
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.chromeHairline,
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WebSessionHistoryDeleteRange.entries.forEach { range ->
                    val count = choices.getValue(range).size
                    val label = historyDeleteRangeLabel(range)
                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = if (count > 0) mist.cardFill else mist.sunkenFill,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriPressScale(interaction, enabled = count > 0)
                            .clip(KiyoriUiShapes.card)
                            .clickable(
                                interactionSource = interaction,
                                indication = ripple(),
                                enabled = count > 0,
                                role = Role.Button,
                            ) {
                                onSelectRange(range, label)
                                dismissDrawer()
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = label,
                                color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = mist.pillFill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                Text(
                                    text = "$count 条",
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                                    color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = mist.pillFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KiyoriUiShapes.control)
                        .clickable(role = Role.Button, onClick = dismissDrawer),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.web_session_history_delete_cancel),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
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
        },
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
        },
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

private fun shareHistoryEntry(
    context: Context,
    entry: WebSessionHistoryEntry,
) {
    val text = buildString {
        if (entry.title.isNotBlank()) {
            append(entry.title)
            append('\n')
        }
        append(entry.url)
    }
    copyHistoryText(context, entry.title, text)
    runCatching {
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, entry.title)
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                "分享记录",
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
