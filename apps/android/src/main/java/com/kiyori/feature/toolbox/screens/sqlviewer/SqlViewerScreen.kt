package com.kiyori.feature.toolbox.screens.sqlviewer

import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog

import android.content.ClipData
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import androidx.compose.foundation.lazy.rememberLazyListState
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTextOutput
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.launch

internal fun sqlTableQuery(table: String, schema: Boolean): String =
    if (schema) "PRAGMA table_info(${quoteSqlIdentifier(table)})" else "SELECT * FROM ${quoteSqlIdentifier(table)}"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SqlViewerScreen(navController: NavController? = null) {
    val context = LocalContext.current
    val viewModel: SqlViewerViewModel = viewModel(factory = SqlViewerViewModel.Factory(context.applicationContext))
    val isCurrentScreen = LocalIsCurrentScreen.current
    val state by viewModel.state.collectAsState()
    val tables by viewModel.tables.collectAsState()
    val tableError by viewModel.tableError.collectAsState()
    val history by viewModel.history.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val feedback = rememberKiyoriSnackbarFeedback()
    var confirmation by remember { mutableStateOf<String?>(null) }
    var selectedCell by remember { mutableStateOf<Pair<String, String>?>(null) }
    val directoryState = rememberLazyListState()
    var descending by rememberSaveable { mutableStateOf(false) }
    var accessibleList by rememberSaveable { mutableStateOf(
        (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true
    ) }
    LaunchedEffect(Unit) { viewModel.loadTables() }
    var showControlsSheet by remember { mutableStateOf(false) }
    val setActions = LocalTopBarActions.current
    LaunchedEffect(isCurrentScreen) {
        if (isCurrentScreen) setActions {
            TextButton(onClick = { showControlsSheet = true }) {
                Icon(Icons.Outlined.Code, null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("SQL 控制台")
            }
        }
    }
    fun consumeLocalBack(): Boolean = when {
        selectedCell != null -> { selectedCell = null; true }
        confirmation != null -> { confirmation = null; true }
        showControlsSheet -> { showControlsSheet = false; true }
        state.result != null && !state.isRunning -> { viewModel.returnToDirectory(); true }
        else -> false
    }
    // 顶栏/系统返回都先关闭本页最上层，不能留下抽屉却跳走整个工具。
    RegisterRouteBackGuard { !consumeLocalBack() }
    BackHandler(isCurrentScreen && (selectedCell != null || confirmation != null || showControlsSheet || (state.result != null && !state.isRunning))) { consumeLocalBack() }

    var sqlText by rememberSaveable { mutableStateOf("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name") }
    var tableFilter by rememberSaveable { mutableStateOf("") }
    val visibleTables = remember(tables, tableFilter, descending) {
        val matches = tables.filter { it.contains(tableFilter.trim(), ignoreCase = true) }.sorted()
        if (descending) matches.asReversed() else matches
    }
    var pageSizeText by rememberSaveable { mutableStateOf(state.pageSize.toString()) }
    var enablePaging by rememberSaveable { mutableStateOf(true) }
    var footerHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    var awaitingResult by remember { mutableStateOf(false) }
    LaunchedEffect(awaitingResult, state.requestId, state.isRunning) {
        if (awaitingResult && !state.isRunning) {
            if (state.error == null) showControlsSheet = false
            awaitingResult = false
        }
    }

    val pageSize = pageSizeText.toIntOrNull()?.takeIf { it in 1..1000 }
    val canLoadMore =
        state.result != null && state.canPaginate && state.lastFetchCount >= state.pageSize && !state.isRunning

    val mist = kiyoriMistBackdropColors()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 不用未提交的编辑内容标注或刷新旧结果。
            val query = state.lastBaseQuery
            val table = remember(tables, query) {
                tables.firstOrNull { query == sqlTableQuery(it, false) || query == sqlTableQuery(it, true) }
            }
            if (state.result != null || state.isRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = state.result?.let {
                            (table?.let { name -> "$name · " } ?: "") + stringResource(R.string.sql_viewer_row_count, it.rows.size, it.columns.size)
                        } ?: "查询中",
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.isRunning) {
                        OutlinedButton(
                            onClick = viewModel::cancelQuery,
                            shape = KiyoriUiShapes.control,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("取消查询", style = MaterialTheme.typography.labelMedium)
                        }
                    } else if (state.result != null) {
                        IconButton(
                            onClick = {
                                if (sqlViewerRequiresConfirmation(query)) confirmation = query
                                else viewModel.runQuery(query, state.pageSize, 0, enablePaging, false)
                            },
                        ) {
                            Icon(Icons.Outlined.Refresh, "重新执行", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            if (state.result != null && table != null) {
                KiyoriSegmentedPill(
                    segments = listOf(false to "数据", true to "表结构"),
                    selected = query == sqlTableQuery(table, true),
                    enabled = !state.isRunning,
                    onSelect = { schema ->
                        val next = sqlTableQuery(table, schema)
                        if (next != query) viewModel.runQuery(next, state.pageSize, 0, enablePaging, false)
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
            } else if (state.result != null) {
                Text(query.replace('\n', ' '), Modifier.fillMaxWidth().clickable { showControlsSheet = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace))
            }
            if (state.isRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            state.message?.let { message ->
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        listOfNotNull(message, state.affectedRows?.let { "影响 $it 行" }).joinToString(" · "),
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            state.error?.let { error ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(error, modifier = Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState()).padding(10.dp), style = MaterialTheme.typography.bodySmall)
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (state.result == null) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        KiyoriSearchField(tableFilter, { tableFilter = it; scope.launch { directoryState.scrollToItem(0) } },
                            Modifier.fillMaxWidth(), placeholder = "搜索表名", leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (tableFilter.isEmpty()) null else {
                                { IconButton(onClick = { tableFilter = "" }) { Icon(Icons.Outlined.Clear, "清空筛选") } }
                            })
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (tableFilter.isBlank()) "共 ${tables.size} 张表" else "匹配 ${visibleTables.size} / ${tables.size} 张表",
                                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                            TextButton(onClick = { descending = !descending; scope.launch { directoryState.scrollToItem(0) } }) {
                                Text(if (descending) "表名 ↓" else "表名 ↑")
                            }
                        }
                        LazyColumn(Modifier.weight(1f), state = directoryState, contentPadding = PaddingValues(bottom = 16.dp)) {
                            tableError?.let { error ->
                                item {
                                    Text(error, color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = viewModel::loadTables) { Text("重试") }
                                }
                            }
                            if (visibleTables.isEmpty() && tableFilter.isNotBlank()) item { Text("未找到匹配的数据表") }
                            itemsIndexed(visibleTables, key = { _, name -> name }) { index, name ->
                                val square = androidx.compose.foundation.shape.CornerSize(0.dp)
                                val card = KiyoriUiShapes.groupCard
                                Surface(color = mist.cardFill, modifier = Modifier.fillMaxWidth(),
                                    shape = card.copy(
                                        topStart = if (index == 0) card.topStart else square,
                                        topEnd = if (index == 0) card.topEnd else square,
                                        bottomStart = if (index == visibleTables.lastIndex) card.bottomStart else square,
                                        bottomEnd = if (index == visibleTables.lastIndex) card.bottomEnd else square,
                                    ),
                                    onClick = { viewModel.runQuery(sqlTableQuery(name, false), pageSize ?: state.pageSize, 0, enablePaging, false) },
                                    enabled = !state.isRunning) {
                                    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(Icons.Outlined.Storage, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                if (index < visibleTables.lastIndex) HorizontalDivider(color = mist.cardHairline)
                            }
                            item {
                                ToolboxSection("快捷查询", Icons.Outlined.Code) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(
                                            "全部表" to "SELECT name, type FROM sqlite_master WHERE type IN ('table','view') ORDER BY name",
                                            "索引列表" to "SELECT name, tbl_name FROM sqlite_master WHERE type='index' ORDER BY tbl_name",
                                            "表定义 DDL" to "SELECT name, sql FROM sqlite_master WHERE type='table' ORDER BY name",
                                        ).forEach { (label, query) ->
                                            AssistChip(
                                                onClick = {
                                                    viewModel.runQuery(query, pageSize ?: state.pageSize, 0, enablePaging, false)
                                                },
                                                enabled = !state.isRunning,
                                                label = { Text(label) },
                                                shape = KiyoriUiShapes.control,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    state.result?.let { result ->
                        if (accessibleList) LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(bottom = with(density) { footerHeight.toDp() }),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(result.rows) { index, row ->
                                ToolboxSection("#${index + 1}") {
                                    result.columns.forEachIndexed { column, name ->
                                        val value = row.getOrElse(column) { "" }
                                        Row(Modifier.fillMaxWidth().clickable { selectedCell = name to value }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(min = 72.dp, max = 120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else SqlResultTable(
                            columns = result.columns,
                            rows = result.rows,
                            onCellClick = { title, value -> selectedCell = title to value },
                            modifier = Modifier.fillMaxSize().padding(bottom = with(density) { footerHeight.toDp() }),
                        )
                    }
                }

                state.result?.let { result ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { footerHeight = it.height },
                        color = mist.chromeFill,
                        border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(onClick = { accessibleList = !accessibleList }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (accessibleList) "表格" else "列表") }
                            TextButton(onClick = {
                                val csv = sqlResultCsv(result.columns, result.rows)
                                if (csv.toByteArray(Charsets.UTF_8).size > 900_000) {
                                    feedback.show("结果过大，请缩小查询后复制")
                                } else {
                                    scope.launch {
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", csv)))
                                        feedback.show("已复制 ${result.rows.size} 行（CSV）")
                                    }
                                }
                            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("复制 CSV") }
                            TextButton(
                                onClick = viewModel::loadNextPage,
                                enabled = canLoadMore,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.sql_viewer_load_more))
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (state.result != null) with(density) { footerHeight.toDp() } + 8.dp else 8.dp),
        )
    }
    }

    if (isCurrentScreen && showControlsSheet) {
        KiyoriModalBottomDrawer(onDismissRequest = { showControlsSheet = false }) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = "SQL 控制台",
                onClose = dismissDrawer,
                footer = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { if (state.isRunning) viewModel.cancelQuery() else sqlText = "" },
                            enabled = state.isRunning || sqlText.isNotEmpty(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(if (state.isRunning) Icons.Outlined.Stop else Icons.Outlined.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (state.isRunning) "取消查询" else stringResource(R.string.sql_viewer_clear))
                        }
                        Button(
                            onClick = {
                                if (sqlViewerRequiresConfirmation(sqlText)) confirmation = sqlText
                                else {
                                    awaitingResult = true
                                    viewModel.runQuery(sqlText, pageSize ?: state.pageSize, 0, enablePaging, append = false)
                                }
                            },
                            enabled = !state.isRunning && sqlText.isNotBlank() && (!enablePaging || pageSize != null),
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.sql_viewer_run))
                        }
                    }
                },
            ) {
                KiyoriCompactTextField(
                    value = sqlText,
                    onValueChange = { sqlText = it },
                    label = { Text("SQL 语句") },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    minLines = 3,
                    maxLines = 6,
                    shape = KiyoriUiShapes.field,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    com.kiyori.ui.components.KiyoriSwitch(checked = enablePaging, onCheckedChange = { enablePaging = it })
                    Text("分页", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.weight(1f))
                    Text("每页", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KiyoriCompactTextField(
                        value = pageSizeText,
                        onValueChange = { pageSizeText = it },
                        enabled = enablePaging,
                        isError = enablePaging && pageSize == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(76.dp),
                        singleLine = true,
                        shape = KiyoriUiShapes.field,
                    )
                }
                if (enablePaging && pageSize == null) {
                    Text(stringResource(R.string.sql_viewer_page_size_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 控制台的模板筛选独立于表目录，关闭抽屉后保持原列表位置。
                var templateFilter by rememberSaveable { mutableStateOf("") }
                var inspectSchemaMode by rememberSaveable { mutableStateOf(false) }
                val templates = remember(tables, templateFilter) {
                    tables.filter { it.contains(templateFilter.trim(), ignoreCase = true) }.sorted()
                }
                KiyoriSegmentedPill(
                    segments = listOf(false to "数据查询", true to "表结构查询"),
                    selected = inspectSchemaMode, enabled = !state.isRunning,
                    onSelect = { inspectSchemaMode = it }, modifier = Modifier.fillMaxWidth(),
                )
                KiyoriSearchField(templateFilter, { templateFilter = it }, Modifier.fillMaxWidth(),
                    placeholder = "筛选查询模板", leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = if (templateFilter.isEmpty()) null else {
                        { IconButton(onClick = { templateFilter = "" }) { Icon(Icons.Outlined.Clear, "清空筛选") } }
                    })
                if (templates.isEmpty() && templateFilter.isNotBlank()) Text("未找到匹配的数据表")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 192.dp)) {
                    item {
                        TextButton(onClick = { sqlText = "SELECT name FROM sqlite_master WHERE type='table'" },
                            enabled = !state.isRunning) { Text(stringResource(R.string.sql_viewer_tables_chip)) }
                    }
                    itemsIndexed(templates, key = { _, name -> name }) { _, name ->
                        Text(name, Modifier.fillMaxWidth().clickable(enabled = !state.isRunning) {
                            sqlText = sqlTableQuery(name, inspectSchemaMode)
                        }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                tableError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = viewModel::loadTables) { Text(stringResource(R.string.toolbox_retry)) }
                }
                if (history.isNotEmpty()) {
                    Text("最近查询", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    history.forEach { query ->
                        Surface(
                            onClick = { sqlText = query },
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = KiyoriUiShapes.small,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(query, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                        }
                    }
                }
                state.error?.let {
                    Surface(shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                    }
                }
            }
        }
    }
    if (isCurrentScreen) confirmation?.let { sql ->
        KiyoriConfirmDialog(
            title = "确认执行 SQL？",
            message = "这条语句可能修改应用数据库。执行成功后无法从此页面撤销；请确认已备份所需数据。",
            confirmText = "确认执行",
            destructive = true,
            extraContent = { ToolboxTextOutput(sql) },
            onConfirm = {
                confirmation = null
                awaitingResult = true
                viewModel.runQuery(sql, pageSize ?: state.pageSize, 0, enablePaging, append = false)
            },
            onDismiss = { confirmation = null },
        )
    }
    if (isCurrentScreen) selectedCell?.let { (title, value) -> KiyoriAlertDialog(onDismissRequest = { selectedCell = null },
        title = { Text(title) }, text = { ToolboxTextOutput(value) },
        confirmButton = { TextButton(onClick = {
            if (value.toByteArray(Charsets.UTF_8).size > 900_000) feedback.show("此单元格超过剪贴板限额，请缩小查询。")
            else scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", value)))
                feedback.show("已复制字段「$title」")
            }
        }) { Text("复制完整值") } }, dismissButton = { TextButton(onClick = { selectedCell = null }) { Text("关闭") } }) }
}

@Composable
private fun SqlResultTable(
    columns: List<String>,
    rows: List<List<String>>,
    onCellClick: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val defaultHeaderSize = if (typography.labelSmall.fontSize == TextUnit.Unspecified) 12.sp else typography.labelSmall.fontSize
    val defaultBodySize = if (typography.bodySmall.fontSize == TextUnit.Unspecified) 12.sp else typography.bodySmall.fontSize
    val headerTextColor = colorScheme.onSurfaceVariant
    val bodyTextColor = colorScheme.onSurface
    val headerBackground = colorScheme.surfaceVariant
    val gridLineColor = colorScheme.outlineVariant
    val headerFontSize = defaultHeaderSize.value
    val bodyFontSize = defaultBodySize.value

    AndroidView(
        modifier = modifier,
        factory = { context ->
            SqlTableView(context).apply {
                this.onCellClick = onCellClick
                updateStyle(
                    headerTextColor = headerTextColor.toArgb(),
                    bodyTextColor = bodyTextColor.toArgb(),
                    headerBackgroundColor = headerBackground.toArgb(),
                    gridLineColor = gridLineColor.toArgb(),
                    headerFontSizeSp = headerFontSize,
                    bodyFontSizeSp = bodyFontSize
                )
                setData(columns, rows)
            }
        },
        update = { view ->
            view.onCellClick = onCellClick
            view.updateStyle(
                headerTextColor = headerTextColor.toArgb(),
                bodyTextColor = bodyTextColor.toArgb(),
                headerBackgroundColor = headerBackground.toArgb(),
                gridLineColor = gridLineColor.toArgb(),
                headerFontSizeSp = headerFontSize,
                bodyFontSizeSp = bodyFontSize
            )
            view.setData(columns, rows)
        }
    )
}
