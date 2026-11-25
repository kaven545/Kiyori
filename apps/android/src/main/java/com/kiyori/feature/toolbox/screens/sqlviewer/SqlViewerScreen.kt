package com.kiyori.feature.toolbox.screens.sqlviewer

import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField

import android.content.ClipData
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.OverScroller
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTextOutput
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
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

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部非重叠工具栏：避免浮空按钮遮挡结果表头或状态横幅。
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = state.result?.let {
                            stringResource(R.string.sql_viewer_row_count, it.rows.size, it.columns.size)
                        } ?: "共 ${tables.size} 张数据表",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = { showControlsSheet = true },
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.sql_viewer_controls))
                    }
                }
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
                        Modifier.padding(12.dp),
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
                    Text(error, modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (state.result == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ToolboxSection("数据库浏览", Icons.Outlined.Storage) {
                            Text(
                                "从真实数据库表开始，查看内容、表结构或编写 SQL。点击结果单元格可查看并复制完整值。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val displayTables = if (showAllTables) tables else tables.take(12)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                displayTables.forEach { table ->
                                    SuggestionChip(
                                        onClick = {
                                            sqlText = "SELECT * FROM ${quoteSqlIdentifier(table)}"
                                            viewModel.runQuery(sqlText, 50, 0, true, false)
                                        },
                                        label = { Text(table) },
                                    )
                                }
                            }
                            if (tables.size > 12) {
                                TextButton(onClick = { showAllTables = !showAllTables }) {
                                    Text(if (showAllTables) "收起表列表" else "展开全部 ${tables.size} 张表")
                                }
                            }
                            tableError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = viewModel::loadTables) { Text("重试") }
                            }
                            Text(
                                text = stringResource(R.string.sql_viewer_empty_state),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    state.result?.let { result ->
                        if (accessibleList) LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(bottom = with(density) { footerHeight.toDp() }),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(result.rows) { index, row ->
                                ToolboxSection("第 ${index + 1} 行") {
                                    result.columns.forEachIndexed { column, name ->
                                        val value = row.getOrElse(column) { "" }
                                        Column(Modifier.fillMaxWidth().clickable { selectedCell = name to value }.padding(vertical = 6.dp)) {
                                            Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                            Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextButton(onClick = { accessibleList = !accessibleList }) { Text(if (accessibleList) "切换表格" else "切换列表") }
                            TextButton(onClick = {
                                val csv = sqlResultCsv(result.columns, result.rows)
                                if (csv.toByteArray(Charsets.UTF_8).size > 900_000) {
                                    feedback.show("当前结果过大，请缩小查询后复制。")
                                } else {
                                    scope.launch {
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", csv)))
                                        feedback.show("已复制 ${result.rows.size} 行已载入数据（CSV）")
                                    }
                                }
                            }) { Text("复制 CSV") }
                            TextButton(
                                onClick = viewModel::loadNextPage,
                                enabled = canLoadMore,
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
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }

    if (isCurrentScreen && showControlsSheet) {
        KiyoriModalBottomDrawer(onDismissRequest = { showControlsSheet = false }) { dismissDrawer ->
            // 执行与清空固定在底部：表清单很长时，按钮不能被挤到滚动区外面。
            KiyoriDrawerScaffold(
                title = stringResource(R.string.sql_viewer_title),
                onClose = dismissDrawer,
                footer = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (sqlViewerRequiresConfirmation(sqlText)) confirmation = sqlText
                                else {
                                    awaitingResult = true
                                    viewModel.runQuery(sqlText, pageSize ?: state.pageSize, 0, enablePaging, append = false)
                                }
                            },
                            enabled = !state.isRunning && sqlText.isNotBlank() && (!enablePaging || pageSize != null),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.sql_viewer_run))
                        }
                        OutlinedButton(
                            onClick = { sqlText = "" },
                            enabled = !state.isRunning && sqlText.isNotEmpty(),
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(Icons.Outlined.Clear, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.sql_viewer_clear))
                        }
                    }
                },
            ) {
                KiyoriCompactTextField(tableFilter, { tableFilter = it }, singleLine = true,
                    placeholder = { Text("筛选数据库表") })
                Text("${visibleTables.size} / ${tables.size} 个表", style = MaterialTheme.typography.labelSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    visibleTables.forEach { tableName ->
                        SuggestionChip(
                            onClick = { sqlText = "SELECT * FROM ${quoteSqlIdentifier(tableName)}" },
                            label = { Text(tableName) }
                        )
                    }
                    SuggestionChip(
                        onClick = { sqlText = "SELECT name FROM sqlite_master WHERE type='table'" },
                        label = { Text(stringResource(R.string.sql_viewer_tables_chip)) }
                    )
                }
                tableError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = viewModel::loadTables) { Text(stringResource(R.string.toolbox_retry)) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    visibleTables.forEach { table -> AssistChip(onClick = { sqlText = "PRAGMA table_info(${quoteSqlIdentifier(table)})" }, label = { Text("结构 · $table") }) }
                }
                if (history.isNotEmpty()) {
                    Text("本次会话查询记录", style = MaterialTheme.typography.titleSmall)
                    history.forEach { query -> TextButton(onClick = { sqlText = query }) { Text(query, maxLines = 2, style = MaterialTheme.typography.bodySmall) } }
                }

                KiyoriCompactTextField(
                    value = sqlText,
                    onValueChange = { sqlText = it },
                    label = { Text(stringResource(R.string.sql_viewer_input_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    maxLines = 6,
                    shape = KiyoriUiShapes.field,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.sql_viewer_page_size))
                    Spacer(modifier = Modifier.weight(1f))
                    KiyoriCompactTextField(
                        value = pageSizeText,
                        onValueChange = { pageSizeText = it },
                        enabled = enablePaging,
                        isError = enablePaging && pageSize == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(80.dp),
                        singleLine = true,
                        shape = KiyoriUiShapes.field,
                    )
                }

                if (enablePaging && pageSize == null) {
                    Text(stringResource(R.string.sql_viewer_page_size_invalid), color = MaterialTheme.colorScheme.error)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Switch(
                        checked = enablePaging,
                        onCheckedChange = { enablePaging = it }
                    )
                    Text(stringResource(R.string.sql_viewer_paging), style = MaterialTheme.typography.labelSmall)
                }

                state.error?.let {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }

                state.message?.let {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }

                state.affectedRows?.let { count ->
                    Text(
                        text = stringResource(R.string.sql_viewer_affected_rows, count),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
    if (isCurrentScreen) confirmation?.let { sql -> KiyoriAlertDialog(onDismissRequest = { confirmation = null },
        title = { Text("确认执行 SQL？") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("这条语句可能修改应用数据库。执行成功后无法从此页面撤销；请确认已备份所需数据。")
            ToolboxTextOutput(sql)
        } }, confirmButton = { TextButton(onClick = {
            confirmation = null; awaitingResult = true
            viewModel.runQuery(sql, pageSize ?: state.pageSize, 0, enablePaging, append = false)
        }) { Text("确认执行") } }, dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }) }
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

private fun clampOffset(
    offset: Offset,
    viewportSize: IntSize,
    columns: Int,
    rows: Int,
    headerHeight: Float,
    cellWidth: Float,
    rowHeight: Float
): Offset {
    val maxOffset = calculateMaxOffset(
        viewportSize = viewportSize,
        columns = columns,
        rows = rows,
        headerHeight = headerHeight,
        cellWidth = cellWidth,
        rowHeight = rowHeight
    )
    return Offset(
        x = offset.x.coerceIn(0f, maxOffset.x),
        y = offset.y.coerceIn(0f, maxOffset.y)
    )
}

private fun calculateMaxOffset(
    viewportSize: IntSize,
    columns: Int,
    rows: Int,
    headerHeight: Float,
    cellWidth: Float,
    rowHeight: Float
): Offset {
    val viewportWidth = viewportSize.width.toFloat().coerceAtLeast(0f)
    val viewportHeight = viewportSize.height.toFloat().coerceAtLeast(0f)
    val contentWidth = (columns * cellWidth).coerceAtLeast(0f)
    val contentHeight = (rows * rowHeight).coerceAtLeast(0f)
    val bodyViewportHeight = (viewportHeight - headerHeight).coerceAtLeast(0f)
    return Offset(
        x = (contentWidth - viewportWidth).coerceAtLeast(0f),
        y = (contentHeight - bodyViewportHeight).coerceAtLeast(0f)
    )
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

private fun drawCellText(
    canvas: android.graphics.Canvas,
    text: String,
    paint: TextPaint,
    cellLeft: Float,
    cellTop: Float,
    cellWidth: Float,
    cellHeight: Float,
    paddingX: Float,
    paddingY: Float
) {
    if (text.isEmpty()) return
    val maxWidth = cellWidth - paddingX * 2
    if (maxWidth <= 0f) return
    val displayText = if (paint.measureText(text) <= maxWidth) {
        text
    } else {
        TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
    }
    val baseline = cellTop + paddingY - paint.fontMetrics.ascent
    canvas.save()
    canvas.clipRect(cellLeft, cellTop, cellLeft + cellWidth, cellTop + cellHeight)
    canvas.drawText(displayText, cellLeft + paddingX, baseline, paint)
    canvas.restore()
}

private class SqlTableGestureHandler(context: Context) {
    var onScale: (Float) -> Unit = {}
    var onScroll: (Float, Float) -> Unit = { _, _ -> }
    var onFling: (Float, Float) -> Unit = { _, _ -> }

    var lastFocus: Offset = Offset.Zero
        private set

    private var isScaling = false
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            lastFocus = Offset(detector.focusX, detector.focusY)
            onScale(detector.scaleFactor)
            return true
        }

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            lastFocus = Offset(detector.focusX, detector.focusY)
            isScaling = true
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            isScaling = false
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (!isScaling) {
                onScroll(distanceX, distanceY)
                return true
            }
            return false
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (!isScaling) {
                onFling(velocityX, velocityY)
                return true
            }
            return false
        }
    })

    fun onTouchEvent(event: MotionEvent): Boolean {
        val scaleHandled = scaleDetector.onTouchEvent(event)
        val gestureHandled = gestureDetector.onTouchEvent(event)
        return scaleHandled || gestureHandled
    }
}
