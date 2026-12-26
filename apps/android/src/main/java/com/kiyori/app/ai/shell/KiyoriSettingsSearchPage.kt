package com.kiyori.app.ai.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.SettingsSearchHistoryStore
import com.kiyori.design.theme.KiyoriPressableMotion
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriTactileClickable
import com.kiyori.design.theme.resolveKiyoriGroupedRowContour
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSearchHistoryHeader
import com.kiyori.ui.components.KiyoriSearchTopBar
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.SearchHistoryClearConfirmationDialog
import com.kiyori.ui.components.SearchHistoryTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriSettingsSearchPage(
    onBack: () -> Unit,
    onOpen: (KiyoriSettingsSearchTarget) -> Unit,
    initialQuery: String? = null,
    onInitialQueryConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val entries = remember(context, configuration) { buildKiyoriSettingsSearchCatalog(context::getString) }
    val store = remember(context) { SettingsSearchHistoryStore(context) }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    var historyReady by remember { mutableStateOf(false) }
    var historyError by remember { mutableStateOf<String?>(null) }
    var historyReload by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var entered by rememberSaveable { mutableStateOf(false) }
    val results = remember(entries, query) { searchKiyoriSettings(entries, query) }
    val listState = rememberLazyListState()
    val requester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    fun hideKeyboard() { focus.clearFocus(); keyboard?.hide() }
    fun closeSearch() {
        if (saving) return
        when {
            confirmClear -> confirmClear = false
            editing -> { editing = false; pendingDelete = emptyList() }
            else -> { hideKeyboard(); onBack() }
        }
    }
    fun updateHistory(action: suspend () -> Unit, onSuccess: () -> Unit = {}) {
        if (saving || !historyReady) return
        saving = true
        scope.launch {
            try { action(); historyError = null; onSuccess() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                KiyoriLogger.e("SettingsSearch", "历史保存失败：${failure.javaClass.simpleName}")
                historyError = "搜索历史保存失败，请重试"
            } finally { saving = false }
        }
    }
    fun submit(value: String = query) {
        if (value.isBlank() || saving) return
        query = value
        editing = false
        pendingDelete = emptyList()
        hideKeyboard()
        updateHistory({ store.record(value) })
    }

    // 详情返回保留查询和列表位置，不再自动弹出键盘；新会话才自动聚焦。
    LaunchedEffect(initialQuery) {
        if (!initialQuery.isNullOrBlank()) {
            query = initialQuery
            entered = true
            onInitialQueryConsumed()
        }
    }
    LaunchedEffect(Unit) {
        if (!entered) { entered = true; requester.requestFocus(); keyboard?.show() }
    }
    LaunchedEffect(store, historyReload) {
        historyReady = false
        try {
            store.history.collect { latest ->
                history = latest
                pendingDelete = pendingDelete.filter { it in latest }
                if (latest.isEmpty()) {
                    editing = false
                    confirmClear = false
                }
                historyReady = true
                historyError = null
            }
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            KiyoriLogger.e("SettingsSearch", "历史读取失败：${failure.javaClass.simpleName}")
            historyError = "搜索历史读取失败，请重试"
        }
    }
    BackHandler(onBack = ::closeSearch)
    KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        // Shell overlay 从物理顶边开始；铺设晨雾玻璃背景并通过兄弟层供给顶栏圆钮实时液态玻璃采样。
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        com.kiyori.design.theme.KiyoriLiquidGlassBackdropBox(
            modifier = Modifier.fillMaxSize(),
            content = {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).kiyoriMistBackdrop(mist))
            },
            overlay = {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
                .widthIn(max = 920.dp).fillMaxSize().align(Alignment.TopCenter)) {
                KiyoriSearchTopBar(
                    leading = {
                        com.kiyori.ui.components.KiyoriGlassIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回设置",
                            onClick = ::closeSearch,
                            enabled = !saving,
                        )
                    },
                    trailing = {
                        com.kiyori.ui.components.KiyoriGlassIconButton(
                            icon = Icons.Outlined.Search,
                            contentDescription = "搜索设置",
                            onClick = { submit() },
                            enabled = query.isNotBlank() && !saving,
                            tint = if (query.isNotBlank() && !saving) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                ) {
                    KiyoriSearchField(query, {
                        query = it
                        editing = false
                        pendingDelete = emptyList()
                        scope.launch { listState.scrollToItem(0) }
                    }, Modifier.weight(1f).focusRequester(requester)
                        .semantics { contentDescription = "搜索设置" },
                        enabled = !saving,
                        // 不显示预设搜索词，也不把示例或推荐词当成用户历史。
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = ""; requester.requestFocus(); keyboard?.show() }, Modifier.size(48.dp), enabled = !saving) {
                                Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(18.dp))
                            }
                        })
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item("history") {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            KiyoriSearchHistoryHeader(
                                hasHistory = history.isNotEmpty() && historyReady,
                                isEditing = editing,
                                pendingCount = pendingDelete.size,
                                saving = saving,
                                onEdit = { hideKeyboard(); pendingDelete = emptyList(); editing = true },
                                onClear = { confirmClear = true },
                                onDone = {
                                    val deleted = pendingDelete.toSet()
                                    updateHistory({ store.delete(deleted) }) { pendingDelete = emptyList(); editing = false }
                                },
                            )
                            historyError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                if (!historyReady) TextButton(onClick = { historyReload++ }) { Text("重试") }
                            }
                            if (historyReady && history.isEmpty()) Text(stringResource(R.string.web_session_no_search_history), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 2.dp))
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                history.filterNot(pendingDelete::contains).forEach { term ->
                                    key(term) { SearchHistoryTag(term, editing, enabled = !saving, onOpen = { submit(term) },
                                        onDelete = { pendingDelete = pendingDelete + term }) }
                                }
                            }
                        }
                    }
                    if (query.isNotBlank()) {
                        if (results.isEmpty()) {
                            item("result_empty") {
                                KiyoriStateMessage(
                                    title = "未找到相关设置",
                                    description = "试试其他名称或关键词",
                                    icon = Icons.Outlined.Search,
                                    action = {
                                        TextButton(
                                            onClick = {
                                                query = ""
                                                requester.requestFocus()
                                                keyboard?.show()
                                            },
                                            enabled = !saving,
                                        ) {
                                            Text("清空搜索")
                                        }
                                    },
                                )
                            }
                        } else {
                            item("result_count") {
                                Text(
                                    "${results.size} 项相关设置",
                                    Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp),
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            item("results_group") {
                                KiyoriGlassCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    tier = KiyoriSurfaceTier.CARD,
                                    cornerRadius = 20.dp,
                                ) {
                                    val compactDensity = LocalKiyoriResolvedAppearance.current?.config?.compactDensity == true
                                    results.forEachIndexed { index, entry ->
                                        if (index > 0) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                thickness = KiyoriSurfaceTokens.outlineWidth,
                                                color = mist.rowDivider,
                                            )
                                        }
                                        val rowContour = resolveKiyoriGroupedRowContour(index, results.size)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = if (compactDensity) 56.dp else 66.dp)
                                                .kiyoriTactileClickable(
                                                    shape = rowContour.toShape(),
                                                    enabled = !saving,
                                                    role = Role.Button,
                                                    inScrollable = true,
                                                    pressedScale = KiyoriPressableMotion.CARD_PRESS_SCALE,
                                                    onClick = {
                                                        hideKeyboard()
                                                        if (historyReady) {
                                                            updateHistory({ store.record(query) }) { onOpen(entry.target) }
                                                        } else {
                                                            onOpen(entry.target)
                                                        }
                                                    },
                                                )
                                                .padding(horizontal = 16.dp, vertical = if (compactDensity) 8.dp else 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text(
                                                    text = entry.title,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = entry.path,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (entry.description.isNotBlank()) {
                                                    Text(
                                                        text = entry.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            },
        )
        }
        if (confirmClear && historyReady && editing) SearchHistoryClearConfirmationDialog(onDismiss = { if (!saving) confirmClear = false }, onConfirm = {
            confirmClear = false
            updateHistory({ store.clear() }) { pendingDelete = emptyList(); editing = false }
        })
    }
}
