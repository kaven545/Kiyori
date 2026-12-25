package com.kiyori.feature.toolbox.screens.sqlviewer

import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriStateMessage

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
import androidx.compose.material.icons.outlined.SearchOff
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
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTextOutput
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.launch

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
    var showAllTables by rememberSaveable { mutableStateOf(false) }
    var accessibleList by rememberSaveable { mutableStateOf(
        (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true
    ) }
    LaunchedEffect(Unit) { viewModel.loadTables() }
    var showControlsSheet by remember { mutableStateOf(false) }
    fun consumeLocalBack(): Boolean = when {
        selectedCell != null -> { selectedCell = null; true }
        confirmation != null -> { confirmation = null; true }
        showControlsSheet -> { showControlsSheet = false; true }
        else -> false
    }
    // 顶栏/系统返回都先关闭本页最上层，不能留下抽屉却跳走整个工具。
    RegisterRouteBackGuard { !consumeLocalBack() }
    BackHandler(isCurrentScreen && (selectedCell != null || confirmation != null || showControlsSheet)) { consumeLocalBack() }

    var sqlText by rememberSaveable { mutableStateOf("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name") }
    var tableFilter by rememberSaveable { mutableStateOf("") }
    var inspectSchemaMode by rememberSaveable { mutableStateOf(false) }
    val visibleTables = remember(tables, tableFilter) { tables.filter { it.contains(tableFilter.trim(), ignoreCase = true) } }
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
    Box(modifier = Modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = mist.chromeFill,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = state.result?.let {
                            stringResource(R.string.sql_viewer_row_count, it.rows.size, it.columns.size)
                        } ?: "${tables.size} 张表",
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
                                if (sqlViewerRequiresConfirmation(sqlText)) confirmation = sqlText
                                else viewModel.runQuery(sqlText, pageSize ?: state.pageSize, 0, enablePaging, append = false)
                            },
                            enabled = sqlText.isNotBlank(),
                        ) {
                            Icon(Icons.Outlined.Refresh, "重新执行", modifier = Modifier.size(20.dp))
                        }
                    }
                    FilledTonalButton(
                        onClick = { showControlsSheet = true },
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("SQL 控制台", style = MaterialTheme.typography.labelMedium)
                    }
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.chromeHairline,
                )
                }
            }
            if (state.result != null && sqlText.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().clickable { showControlsSheet = true },
                ) {
                    Text(
                        text = sqlText.replace('\n', ' ').trim(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ToolboxSection("数据表 · ${visibleTables.size}", Icons.Outlined.Storage) {
                            KiyoriCompactTextField(
                                value = tableFilter,
                                onValueChange = { tableFilter = it },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                                trailingIcon = if (tableFilter.isNotEmpty()) { { IconButton(onClick = { tableFilter = "" }) { Icon(Icons.Outlined.Clear, "清空", Modifier.size(18.dp)) } } } else null,
                                placeholder = { Text("搜索表名") },
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                com.kiyori.ui.components.KiyoriCapsuleChip(label = "查看数据", selected = !inspectSchemaMode, onClick = { inspectSchemaMode = false }, compact = true)
                                com.kiyori.ui.components.KiyoriCapsuleChip(label = "查看表结构", selected = inspectSchemaMode, onClick = { inspectSchemaMode = true }, compact = true)
                            }
                            if (visibleTables.isEmpty()) {
                                KiyoriStateMessage(
                                    title = if (tableFilter.isNotBlank()) "未找到匹配的数据表" else "暂无数据表",
                                    description = if (tableFilter.isNotBlank()) "请调整搜索关键词，或清空筛选查看全部表。" else "当前数据库尚未加载到可用表。",
                                    icon = if (tableFilter.isNotBlank()) Icons.Outlined.SearchOff else Icons.Outlined.Storage,
                                    action = if (tableFilter.isNotBlank()) {
                                        { TextButton(onClick = { tableFilter = "" }) { Text("清空筛选") } }
                                    } else null,
                                )
                            } else {
                                val displayTables = if (showAllTables || tableFilter.isNotBlank()) visibleTables else visibleTables.take(18)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    displayTables.forEach { table ->
                                        SuggestionChip(
                                            onClick = {
                                                sqlText = if (inspectSchemaMode) "PRAGMA table_info(${quoteSqlIdentifier(table)})"
                                                    else "SELECT * FROM ${quoteSqlIdentifier(table)}"
                                                viewModel.runQuery(sqlText, pageSize ?: 50, 0, enablePaging, false)
                                            },
                                            label = { Text(table, style = MaterialTheme.typography.labelMedium) },
                                            shape = KiyoriUiShapes.control,
                                        )
                                    }
                                }
                            }
                            if (tableFilter.isBlank() && visibleTables.size > 18) {
                                TextButton(onClick = { showAllTables = !showAllTables }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Text(if (showAllTables) "收起" else "展开全部 ${visibleTables.size} 张表")
                                }
                            }
                            tableError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = viewModel::loadTables) { Text("重试") }
                            }
                        }
                        ToolboxSection("快捷查询", Icons.Outlined.Code) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    "全部表" to "SELECT name, type FROM sqlite_master WHERE type IN ('table','view') ORDER BY name",
                                    "索引列表" to "SELECT name, tbl_name FROM sqlite_master WHERE type='index' ORDER BY tbl_name",
                                    "表定义 DDL" to "SELECT name, sql FROM sqlite_master WHERE type='table' ORDER BY name",
                                ).forEach { (label, query) ->
                                    AssistChip(
                                        onClick = {
                                            sqlText = query
                                            viewModel.runQuery(query, pageSize ?: 50, 0, enablePaging, false)
                                        },
                                        label = { Text(label) },
                                        shape = KiyoriUiShapes.control,
                                    )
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
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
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
                            Spacer(Modifier.weight(1f))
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { sqlText = "" },
                            enabled = !state.isRunning && sqlText.isNotEmpty(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.sql_viewer_clear))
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

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriCompactTextField(
                        value = tableFilter,
                        onValueChange = { tableFilter = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        trailingIcon = if (tableFilter.isNotEmpty()) {
                            {
                                IconButton(onClick = { tableFilter = "" }) {
                                    Icon(Icons.Outlined.Clear, "清空筛选", Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        placeholder = { Text("筛选表 (${visibleTables.size}/${tables.size})") },
                    )
                    com.kiyori.ui.components.KiyoriCapsuleChip(label = "查结构", selected = inspectSchemaMode, onClick = { inspectSchemaMode = !inspectSchemaMode }, compact = true)
                }
                if (visibleTables.isEmpty() && tableFilter.isNotBlank()) {
                    KiyoriStateMessage(
                        title = "未找到匹配的数据表",
                        description = "换个表名关键词试试。",
                        icon = Icons.Outlined.SearchOff,
                        action = { TextButton(onClick = { tableFilter = "" }) { Text("清空筛选") } },
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        visibleTables.forEach { tableName ->
                            SuggestionChip(
                                onClick = {
                                    sqlText = if (inspectSchemaMode) "PRAGMA table_info(${quoteSqlIdentifier(tableName)})"
                                        else "SELECT * FROM ${quoteSqlIdentifier(tableName)}"
                                },
                                label = { Text(tableName) },
                                shape = KiyoriUiShapes.control,
                            )
                        }
                        SuggestionChip(
                            onClick = { sqlText = "SELECT name FROM sqlite_master WHERE type='table'" },
                            label = { Text(stringResource(R.string.sql_viewer_tables_chip)) },
                            shape = KiyoriUiShapes.control,
                        )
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
