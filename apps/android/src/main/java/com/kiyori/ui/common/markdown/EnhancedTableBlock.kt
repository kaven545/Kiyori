package com.kiyori.ui.common.markdown

import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriTableTintMode
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.LocalAiMarkdownTextLayoutSettings
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.gestures.ownAiContentHorizontalGestureOnTouch
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import kotlin.math.ceil
import kotlinx.coroutines.delay

private val TABLE_MIN_COLUMN_WIDTH = 80.dp
private val TABLE_MAX_COLUMN_WIDTH = 320.dp
private val TABLE_CELL_HORIZONTAL_PADDING = 12.dp
private val TABLE_CELL_VERTICAL_PADDING = 9.dp
private val TABLE_OUTER_VERTICAL_PADDING = 8.dp
private val TABLE_CORNER_RADIUS = 10.dp
private val TABLE_BORDER_WIDTH = 0.85.dp
private val TABLE_GRID_WIDTH = 0.5.dp
private const val TABLE_MAX_MEASURE_LINE_CHARS = 512
private const val TABLE_LINE_SPACING_MULTIPLIER = 1.3f
private const val TABLE_CELL_CACHE_MAX_ENTRIES = 1024
private val TABLE_HEADER_SEPARATOR_REGEX =
    Regex("^\\s*\\|?\\s*[-:]+\\s*(\\|\\s*[-:]+\\s*)+\\|?\\s*$")
private val TABLE_HTML_BR_REGEX = Regex("(?i)<br\\s*/?>")

/** 供表格渲染和复制为纯文本共用的表格解析结果。 */
internal data class TableData(
    val rows: List<List<String>>,
    val hasHeader: Boolean
)

/** 表格表头与数据行底色解析结果，受全局 [KiyoriTableTintMode] 驱动。 */
internal data class TableTintColors(
    val headerBackground: Color,
    val evenDataRowBackground: Color,
    val oddDataRowBackground: Color,
)

internal fun resolveTableTintColors(
    mode: KiyoriTableTintMode,
    colorScheme: ColorScheme,
): TableTintColors {
    return when (mode) {
        KiyoriTableTintMode.NONE ->
            TableTintColors(
                headerBackground = Color.Transparent,
                evenDataRowBackground = Color.Transparent,
                oddDataRowBackground = Color.Transparent,
            )

        KiyoriTableTintMode.FOLLOW ->
            TableTintColors(
                headerBackground = colorScheme.primaryContainer.copy(alpha = 0.55f),
                evenDataRowBackground = Color.Transparent,
                oddDataRowBackground = Color.Transparent,
            )

        KiyoriTableTintMode.FILL ->
            TableTintColors(
                headerBackground = colorScheme.primaryContainer.copy(alpha = 0.55f),
                evenDataRowBackground = Color.Transparent,
                oddDataRowBackground = colorScheme.onSurface.copy(alpha = 0.055f),
            )
    }
}

internal fun resolveTableRowBackgroundColor(
    rowIndex: Int,
    hasHeader: Boolean,
    tintColors: TableTintColors,
): Color {
    if (hasHeader && rowIndex == 0) {
        return tintColors.headerBackground
    }
    val dataRowIndex = if (hasHeader) rowIndex - 1 else rowIndex
    return if (dataRowIndex % 2 == 1) {
        tintColors.oddDataRowBackground
    } else {
        tintColors.evenDataRowBackground
    }
}

/**
 * Append-only incremental Markdown table parser cache.
 *
 * During 200ms streaming flushes, completed newline-terminated rows are parsed once and reused
 * verbatim so only newly appended lines and the open trailing line are split and normalized.
 */
internal class TableIncrementalParseCache {
    private var lastContent: String = ""
    private var completedPrefixLength: Int = 0
    private val completedFilteredLines = ArrayList<String>()
    private val completedParsedCells = ArrayList<List<String>>()
    private var completedMaxColumns: Int = 0
    private var lastResult: TableData = TableData(emptyList(), false)

    var lastReusedCompletedLineCount: Int = 0
        private set

    fun reset() {
        lastContent = ""
        completedPrefixLength = 0
        completedFilteredLines.clear()
        completedParsedCells.clear()
        completedMaxColumns = 0
        lastResult = TableData(emptyList(), false)
        lastReusedCompletedLineCount = 0
    }

    fun parse(content: String): TableData {
        if (content == lastContent) {
            lastReusedCompletedLineCount = completedParsedCells.size
            return lastResult
        }

        val canReuseCompletedPrefix =
            completedPrefixLength > 0 &&
                content.length >= completedPrefixLength &&
                content.regionMatches(0, lastContent, 0, completedPrefixLength)

        if (!canReuseCompletedPrefix) {
            completedPrefixLength = 0
            completedFilteredLines.clear()
            completedParsedCells.clear()
            completedMaxColumns = 0
            lastReusedCompletedLineCount = 0
        } else {
            lastReusedCompletedLineCount = completedParsedCells.size
        }

        val nextCompletedEnd = content.lastIndexOf('\n')
        val nextCompletedPrefixLength = if (nextCompletedEnd >= 0) nextCompletedEnd + 1 else 0

        if (nextCompletedPrefixLength > completedPrefixLength) {
            val newlyCompletedChunk = content.substring(completedPrefixLength, nextCompletedPrefixLength)
            appendCompletedLines(newlyCompletedChunk)
            completedPrefixLength = nextCompletedPrefixLength
        }

        val openTail =
            if (nextCompletedPrefixLength < content.length) {
                content.substring(nextCompletedPrefixLength)
            } else {
                ""
            }
        val tailFilteredLines =
            if (openTail.isEmpty()) {
                emptyList()
            } else {
                openTail.lines().filter { it.trim().isNotEmpty() && it.contains('|') }
            }

        val totalFilteredCount = completedFilteredLines.size + tailFilteredLines.size
        if (totalFilteredCount == 0) {
            lastContent = content
            lastResult = TableData(emptyList(), false)
            return lastResult
        }

        val secondFilteredLine =
            when {
                completedFilteredLines.size > 1 -> completedFilteredLines[1]
                completedFilteredLines.size == 1 && tailFilteredLines.isNotEmpty() -> tailFilteredLines[0]
                tailFilteredLines.size > 1 -> tailFilteredLines[1]
                else -> null
            }
        val hasHeader = secondFilteredLine != null && isTableHeaderSeparatorLine(secondFilteredLine)

        val tailParsedCells =
            if (tailFilteredLines.isEmpty()) {
                emptyList()
            } else {
                ArrayList<List<String>>(tailFilteredLines.size).also { out ->
                    tailFilteredLines.forEachIndexed { offset, line ->
                        val globalIndex = completedFilteredLines.size + offset
                        if (globalIndex == 1 && hasHeader) {
                            out.add(emptyList())
                        } else {
                            out.add(parseTableLineCells(line))
                        }
                    }
                }
            }

        var maxColumns = completedMaxColumns
        tailParsedCells.forEach { cells ->
            if (cells.size > maxColumns) {
                maxColumns = cells.size
            }
        }
        // If line 1 is a header separator, its column count is ignored just like parseTable().
        if (hasHeader && completedFilteredLines.size > 1 && completedParsedCells[1].size == completedMaxColumns) {
            var recomputed = 0
            completedParsedCells.forEachIndexed { idx, cells ->
                if (idx != 1 && cells.size > recomputed) {
                    recomputed = cells.size
                }
            }
            tailParsedCells.forEach { cells ->
                if (cells.size > recomputed) {
                    recomputed = cells.size
                }
            }
            maxColumns = recomputed
        }

        val expectedRowCount = totalFilteredCount - if (hasHeader) 1 else 0
        val rows = ArrayList<List<String>>(expectedRowCount.coerceAtLeast(0))
        completedParsedCells.forEachIndexed { idx, cells ->
            if (idx == 1 && hasHeader) return@forEachIndexed
            rows.add(normalizeTableRowCells(cells, maxColumns))
        }
        tailParsedCells.forEachIndexed { offset, cells ->
            val globalIndex = completedFilteredLines.size + offset
            if (globalIndex == 1 && hasHeader) return@forEachIndexed
            rows.add(normalizeTableRowCells(cells, maxColumns))
        }

        lastContent = content
        lastResult = TableData(rows = rows, hasHeader = hasHeader)
        return lastResult
    }

    private fun appendCompletedLines(chunk: String) {
        var lineStart = 0
        val length = chunk.length
        while (lineStart < length) {
            val newlineIdx = chunk.indexOf('\n', lineStart)
            val lineEndExclusive = if (newlineIdx >= 0) newlineIdx else length
            val trimmedEnd =
                if (lineEndExclusive > lineStart && chunk[lineEndExclusive - 1] == '\r') {
                    lineEndExclusive - 1
                } else {
                    lineEndExclusive
                }
            val rawLine = chunk.substring(lineStart, trimmedEnd)
            if (rawLine.trim().isNotEmpty() && rawLine.contains('|')) {
                val parsed = parseTableLineCells(rawLine)
                val nextIndex = completedFilteredLines.size
                completedFilteredLines.add(rawLine)
                completedParsedCells.add(parsed)
                if (!(nextIndex == 1 && isTableHeaderSeparatorLine(rawLine))) {
                    if (parsed.size > completedMaxColumns) {
                        completedMaxColumns = parsed.size
                    }
                }
            }
            lineStart = if (newlineIdx >= 0) newlineIdx + 1 else length
        }
    }
}

private data class TableStyleSignature(
    val textColorArgb: Int,
    val primaryColorArgb: Int,
    val fontSizePx: Float,
    val lineSpacingMultiplier: Float,
    val letterSpacingEm: Float,
    val normalTypeface: Typeface,
    val boldTypeface: Typeface,
)

private data class TableCellSpannableKey(
    val text: String,
    val isHeader: Boolean,
)

private data class TableCellWidthKey(
    val text: String,
    val isHeader: Boolean,
    val maxWidthPx: Int,
)

private data class TableCellLayoutKey(
    val text: String,
    val isHeader: Boolean,
    val widthPx: Int,
)

/**
 * Per-table incremental cache combining [TableIncrementalParseCache] with bounded LRU caches for
 * inline Spannables, desired widths, and [StaticLayout] instances across streaming flushes.
 */
private class TableIncrementalCache {
    val parseCache = TableIncrementalParseCache()
    private var styleSignature: TableStyleSignature? = null
    private val spannableCache = createBoundedLruMap<TableCellSpannableKey, CharSequence>()
    private val desiredWidthCache = createBoundedLruMap<TableCellWidthKey, Float>()
    private val layoutCache = createBoundedLruMap<TableCellLayoutKey, StaticLayout>()

    fun ensureStyle(signature: TableStyleSignature) {
        if (styleSignature != signature) {
            styleSignature = signature
            spannableCache.clear()
            desiredWidthCache.clear()
            layoutCache.clear()
        }
    }

    fun getOrPrepareCell(
        text: String,
        isHeader: Boolean,
        build: () -> CharSequence,
    ): CharSequence {
        val key = TableCellSpannableKey(text, isHeader)
        return spannableCache[key] ?: build().also { spannableCache[key] = it }
    }

    fun getOrMeasureDesiredWidth(
        text: String,
        isHeader: Boolean,
        maxWidthPx: Int,
        measure: () -> Float,
    ): Float {
        val key = TableCellWidthKey(text, isHeader, maxWidthPx)
        return desiredWidthCache[key] ?: measure().also { desiredWidthCache[key] = it }
    }

    fun getOrCreateLayout(
        text: String,
        isHeader: Boolean,
        widthPx: Int,
        create: () -> StaticLayout,
    ): StaticLayout {
        val key = TableCellLayoutKey(text, isHeader, widthPx)
        return layoutCache[key] ?: create().also { layoutCache[key] = it }
    }

    private fun <K, V> createBoundedLruMap(): LinkedHashMap<K, V> {
        return object : LinkedHashMap<K, V>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
                return size > TABLE_CELL_CACHE_MAX_ENTRIES
            }
        }
    }
}

private data class TableCellRenderData(
    val layout: StaticLayout,
    val isHeader: Boolean
)

private data class TableRenderLayout(
    val columnWidthsPx: List<Int>,
    val rowHeightsPx: List<Int>,
    val cells: List<List<TableCellRenderData>>,
    val totalWidthPx: Int,
    val totalHeightPx: Int,
    val rowCount: Int,
    val columnCount: Int,
    val cellCount: Int,
    val measuredLineCount: Int,
    val overlongCellCount: Int,
)

@Composable
fun EnhancedTableBlock(
    tableContent: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    EnhancedTableBlockContent(
        tableContent = tableContent,
        modifier = modifier,
        textColor = textColor,
        allowFullscreen = true,
    )
}

@Composable
private fun EnhancedTableBlockContent(
    tableContent: String,
    modifier: Modifier,
    textColor: Color,
    allowFullscreen: Boolean,
) {
    val density = LocalDensity.current
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
    val textLayoutSettings = LocalAiMarkdownTextLayoutSettings.current
    val tableTintMode =
        LocalKiyoriResolvedAppearance.current?.config?.tableTintMode ?: KiyoriTableTintMode.FOLLOW
    val tableTintColors = remember(tableTintMode, colorScheme) {
        resolveTableTintColors(tableTintMode, colorScheme)
    }
    val fontFamily = typography.bodyMedium.fontFamily
    val resolver = LocalFontFamilyResolver.current
    val normalTypeface = remember(resolver, fontFamily) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = FontWeight.Normal).value as? Typeface)
            ?: Typeface.DEFAULT
    }
    val boldTypeface = remember(resolver, fontFamily) {
        (resolver.resolve(fontFamily = fontFamily, fontWeight = FontWeight.Bold).value as? Typeface)
            ?: Typeface.DEFAULT_BOLD
    }

    val incrementalCache = remember { TableIncrementalCache() }
    val tableData = remember(incrementalCache, tableContent) {
        incrementalCache.parseCache.parse(tableContent)
    }

    if (tableData.rows.isEmpty()) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    // 流式追加会不断改变 tableContent；滚动状态必须绑定当前表格节点而不是内容快照。
    val horizontalScrollState = rememberScrollState()
    val tableBlockDesc = stringResource(R.string.table_block)
    val borderColor = colorScheme.outlineVariant.copy(alpha = 0.72f)
    val surfaceColor = colorScheme.surface
    val primaryColor = colorScheme.primary
    var copiedTable by remember { mutableStateOf(false) }
    var showFullscreenTable by remember { mutableStateOf(false) }

    LaunchedEffect(copiedTable) {
        if (copiedTable) {
            delay(1500)
            copiedTable = false
        }
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = TABLE_OUTER_VERTICAL_PADDING)
                .semantics { contentDescription = tableBlockDesc },
    ) {
        // 轻盈顶部操作条：行列计数 + 48dp 一键复制 Markdown + 48dp 全屏查看大表
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val dataRowCount = if (tableData.hasHeader) (tableData.rows.size - 1).coerceAtLeast(1) else tableData.rows.size
            val colCount = tableData.rows.maxOfOrNull { it.size } ?: 0
            Text(
                text = stringResource(R.string.table_dimensions_badge, dataRowCount, colCount),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val copyInteractionSource = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        context.copyPlainTextToClipboard("Kiyori table", tableContent.trim())
                        copiedTable = true
                    },
                    interactionSource = copyInteractionSource,
                    modifier = Modifier
                        .size(48.dp)
                        .kiyoriPressScale(copyInteractionSource)
                        .clip(CircleShape),
                ) {
                    Icon(
                        imageVector = if (copiedTable) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.copy),
                        tint = if (copiedTable) primaryColor else colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (allowFullscreen) {
                    val fullscreenInteractionSource = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = { showFullscreenTable = true },
                        interactionSource = fullscreenInteractionSource,
                        modifier = Modifier
                            .size(48.dp)
                            .kiyoriPressScale(fullscreenInteractionSource)
                            .clip(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fullscreen,
                            contentDescription = stringResource(R.string.visual_fullscreen),
                            tint = colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val availableWidthPx = with(density) { maxWidth.toPx() }.toInt()
        if (availableWidthPx <= 0) return@BoxWithConstraints

        val renderLayout = remember(
            tableContent,
            availableWidthPx,
            textColor,
            primaryColor,
            typography.bodyMedium,
            density,
            textLayoutSettings.lineHeightMultiplier,
            textLayoutSettings.letterSpacingSp,
            normalTypeface,
            boldTypeface,
            incrementalCache,
        ) {
            measureTableLayout(
                tableData = tableData,
                textColor = textColor,
                density = density,
                bodyTextStyle = typography.bodyMedium,
                normalTypeface = normalTypeface,
                boldTypeface = boldTypeface,
                primaryColor = primaryColor,
                globalLineHeightMultiplier = textLayoutSettings.lineHeightMultiplier,
                globalLetterSpacingSp = textLayoutSettings.letterSpacingSp,
                cache = incrementalCache,
            )
        }

        val totalWidthDp = with(density) { renderLayout.totalWidthPx.toDp() }
        val totalHeightDp = with(density) { renderLayout.totalHeightPx.toDp() }
        val outerBorderWidthPx = with(density) { TABLE_BORDER_WIDTH.toPx() }
        val gridLineWidthPx = with(density) { TABLE_GRID_WIDTH.toPx() }
        val cornerRadiusPx = with(density) { TABLE_CORNER_RADIUS.toPx() }
        val cellHorizontalPaddingPx = with(density) { TABLE_CELL_HORIZONTAL_PADDING.toPx() }
        val cellVerticalPaddingPx = with(density) { TABLE_CELL_VERTICAL_PADDING.toPx() }
        val maxScrollPx = (renderLayout.totalWidthPx - availableWidthPx).coerceAtLeast(0).toFloat()

        Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .ownAiContentHorizontalGestureOnTouch(
                        owner = horizontalGestureOwner,
                        enabled = maxScrollPx > 0f,
                    )
                    .horizontalScroll(horizontalScrollState),
        ) {
            Canvas(
                modifier =
                    Modifier
                        .width(totalWidthDp)
                        .height(totalHeightDp)
                        .clip(RoundedCornerShape(TABLE_CORNER_RADIUS)),
            ) {
                var currentY = 0f
                renderLayout.rowHeightsPx.forEachIndexed { rowIndex, rowHeightPx ->
                    val rowFillColor =
                        resolveTableRowBackgroundColor(
                            rowIndex = rowIndex,
                            hasHeader = tableData.hasHeader,
                            tintColors = tableTintColors,
                        )
                    if (rowFillColor.alpha > 0f) {
                        drawRect(
                            color = rowFillColor,
                            topLeft = Offset(0f, currentY),
                            size = Size(renderLayout.totalWidthPx.toFloat(), rowHeightPx.toFloat()),
                        )
                    }

                    var currentX = 0f
                    renderLayout.columnWidthsPx.forEachIndexed { colIndex, colWidthPx ->
                        val cell = renderLayout.cells[rowIndex][colIndex]

                        if (rowIndex > 0) {
                            drawLine(
                                color = borderColor,
                                start = Offset(currentX, currentY),
                                end = Offset(currentX + colWidthPx, currentY),
                                strokeWidth = gridLineWidthPx,
                                cap = StrokeCap.Square
                            )
                        }

                        if (colIndex > 0) {
                            drawLine(
                                color = borderColor,
                                start = Offset(currentX, currentY),
                                end = Offset(currentX, currentY + rowHeightPx),
                                strokeWidth = gridLineWidthPx,
                                cap = StrokeCap.Square
                            )
                        }

                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.translate(
                                currentX + cellHorizontalPaddingPx,
                                currentY + cellVerticalPaddingPx
                            )
                            drawInlineCodeBackgrounds(cell.layout, canvas.nativeCanvas)
                            cell.layout.draw(canvas.nativeCanvas)
                            canvas.nativeCanvas.restore()
                        }

                        currentX += colWidthPx
                    }
                    currentY += rowHeightPx
                }

                val halfBorder = outerBorderWidthPx / 2f
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(halfBorder, halfBorder),
                    size = Size(
                        (renderLayout.totalWidthPx.toFloat() - outerBorderWidthPx).coerceAtLeast(0f),
                        (renderLayout.totalHeightPx.toFloat() - outerBorderWidthPx).coerceAtLeast(0f),
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = outerBorderWidthPx)
                )
            }
        }
        // 右侧边缘柔和渐变提示表格可继续横向滑动；使用 derivedStateOf 避免横向滚动每像素触发整个表格重组。
        val canScrollRight by remember(horizontalScrollState, maxScrollPx) {
            derivedStateOf {
                maxScrollPx > 0f && horizontalScrollState.value < horizontalScrollState.maxValue
            }
        }
        if (canScrollRight) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(18.dp)
                    .height(totalHeightDp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, surfaceColor.copy(alpha = 0.85f)),
                        ),
                    ),
            )
        }
        }
    }
    }

    if (allowFullscreen && showFullscreenTable) {
        Dialog(
            onDismissRequest = { showFullscreenTable = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colorScheme.surface),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    color = colorScheme.surface,
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.table_block),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val closeInteractionSource = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = { showFullscreenTable = false },
                                interactionSource = closeInteractionSource,
                                modifier = Modifier
                                    .size(48.dp)
                                    .kiyoriPressScale(closeInteractionSource)
                                    .clip(CircleShape),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close))
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                        ) {
                            EnhancedTableBlockContent(
                                tableContent = tableContent,
                                textColor = textColor,
                                modifier = Modifier.fillMaxWidth(),
                                allowFullscreen = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun measureTableLayout(
    tableData: TableData,
    textColor: Color,
    density: androidx.compose.ui.unit.Density,
    bodyTextStyle: androidx.compose.ui.text.TextStyle,
    normalTypeface: Typeface,
    boldTypeface: Typeface,
    primaryColor: Color,
    globalLineHeightMultiplier: Float,
    globalLetterSpacingSp: Float,
    cache: TableIncrementalCache,
): TableRenderLayout {
    val rowCount = tableData.rows.size
    val columnCount = tableData.rows.maxOfOrNull { it.size } ?: 0
    val cellCount = tableData.rows.sumOf { it.size }
    if (rowCount == 0 || columnCount == 0) {
        return TableRenderLayout(emptyList(), emptyList(), emptyList(), 0, 0, 0, 0, 0, 0, 0)
    }

    val minColumnWidthPx = with(density) { TABLE_MIN_COLUMN_WIDTH.roundToPx() }
    val maxColumnWidthPx = with(density) { TABLE_MAX_COLUMN_WIDTH.roundToPx() }
    val cellHorizontalPaddingPx = with(density) { TABLE_CELL_HORIZONTAL_PADDING.roundToPx() }
    val cellVerticalPaddingPx = with(density) { TABLE_CELL_VERTICAL_PADDING.roundToPx() }
    val innerMinWidthPx = (minColumnWidthPx - cellHorizontalPaddingPx * 2).coerceAtLeast(1)
    val innerMaxWidthPx = (maxColumnWidthPx - cellHorizontalPaddingPx * 2).coerceAtLeast(innerMinWidthPx)
    val bodyFontSizePx = with(density) { bodyTextStyle.fontSize.toPx() }
    val headerFontSizePx = bodyFontSizePx
    val letterSpacingEm = calculateLetterSpacingEm(bodyTextStyle.fontSize.value, globalLetterSpacingSp)
    val lineSpacingMultiplier = TABLE_LINE_SPACING_MULTIPLIER * globalLineHeightMultiplier
    cache.ensureStyle(
        TableStyleSignature(
            textColorArgb = textColor.toArgb(),
            primaryColorArgb = primaryColor.toArgb(),
            fontSizePx = bodyFontSizePx,
            lineSpacingMultiplier = lineSpacingMultiplier,
            letterSpacingEm = letterSpacingEm,
            normalTypeface = normalTypeface,
            boldTypeface = boldTypeface,
        ),
    )
    val bodyPaint = TextPaint().apply {
        color = textColor.toArgb()
        textSize = bodyFontSizePx
        isAntiAlias = true
        typeface = normalTypeface
        letterSpacing = letterSpacingEm
    }
    val headerPaint = TextPaint().apply {
        color = textColor.toArgb()
        textSize = headerFontSizePx
        isAntiAlias = true
        typeface = boldTypeface
        letterSpacing = letterSpacingEm
    }

    val normalizedRows =
        tableData.rows.map { row ->
            if (row.size >= columnCount) {
                row
            } else {
                row + List(columnCount - row.size) { "" }
            }
        }

    val preparedRows =
        normalizedRows.mapIndexed { rowIndex, row ->
            val isHeaderRow = rowIndex == 0 && tableData.hasHeader
            row.map { cell ->
                cache.getOrPrepareCell(cell, isHeaderRow) {
                    buildMarkdownInlineSpannableFromText(
                        text = cell,
                        textColor = textColor,
                        primaryColor = primaryColor,
                        density = density,
                        fontSize = bodyTextStyle.fontSize
                    ) as CharSequence
                }
            }
        }

    var measuredLineCount = 0
    var overlongCellCount = 0
    val columnWidthsPx = MutableList(columnCount) { minColumnWidthPx }

    normalizedRows.forEachIndexed { rowIndex, row ->
        val isHeaderRow = rowIndex == 0 && tableData.hasHeader
        val paint = if (isHeaderRow) headerPaint else bodyPaint
        row.forEachIndexed { colIndex, cell ->
            val preparedCell = preparedRows[rowIndex][colIndex]
            val rawLineWidthPx =
                if (cell.isEmpty()) {
                    0f
                } else {
                    cell.lineSequence().forEach { line ->
                        if (line.length > TABLE_MAX_MEASURE_LINE_CHARS) {
                            overlongCellCount += 1
                        }
                    }
                    cache.getOrMeasureDesiredWidth(cell, isHeaderRow, innerMaxWidthPx) {
                        val layout =
                            cache.getOrCreateLayout(cell, isHeaderRow, innerMaxWidthPx) {
                                createCellStaticLayout(preparedCell, paint, innerMaxWidthPx, lineSpacingMultiplier)
                            }
                        measureLayoutMaxLineWidth(layout, innerMaxWidthPx)
                    }.also {
                        measuredLineCount += preparedCell.lineCountHint()
                    }
                }
            val cellWidthPx =
                ceil(rawLineWidthPx).toInt()
                    .plus(cellHorizontalPaddingPx * 2)
                    .coerceIn(minColumnWidthPx, maxColumnWidthPx)
            if (cellWidthPx > columnWidthsPx[colIndex]) {
                columnWidthsPx[colIndex] = cellWidthPx
            }
        }
    }

    val cells = mutableListOf<List<TableCellRenderData>>()
    val rowHeightsPx = MutableList(rowCount) { 0 }

    preparedRows.forEachIndexed { rowIndex, row ->
        val isHeaderRow = rowIndex == 0 && tableData.hasHeader
        val paint = if (isHeaderRow) headerPaint else bodyPaint
        val cellLayouts = mutableListOf<TableCellRenderData>()
        var maxRowHeightPx = 0

        row.forEachIndexed { colIndex, preparedCell ->
            val rawCell = normalizedRows[rowIndex][colIndex]
            val innerWidthPx =
                (columnWidthsPx[colIndex] - cellHorizontalPaddingPx * 2).coerceAtLeast(innerMinWidthPx)
            val layout =
                cache.getOrCreateLayout(rawCell, isHeaderRow, innerWidthPx) {
                    createCellStaticLayout(preparedCell, paint, innerWidthPx, lineSpacingMultiplier)
                }
            val cellHeightPx = layout.height + cellVerticalPaddingPx * 2
            if (cellHeightPx > maxRowHeightPx) {
                maxRowHeightPx = cellHeightPx
            }
            cellLayouts += TableCellRenderData(layout = layout, isHeader = isHeaderRow)
        }

        rowHeightsPx[rowIndex] = maxRowHeightPx.coerceAtLeast(cellVerticalPaddingPx * 2 + layoutLineHeightFallback(paint))
        cells += cellLayouts
    }

    val totalWidthPx = columnWidthsPx.sum().coerceAtLeast(1)
    val totalHeightPx = rowHeightsPx.sum().coerceAtLeast(1)
    return TableRenderLayout(
        columnWidthsPx = columnWidthsPx,
        rowHeightsPx = rowHeightsPx,
        cells = cells,
        totalWidthPx = totalWidthPx,
        totalHeightPx = totalHeightPx,
        rowCount = rowCount,
        columnCount = columnCount,
        cellCount = cellCount,
        measuredLineCount = measuredLineCount,
        overlongCellCount = overlongCellCount,
    )
}

private fun createCellStaticLayout(
    text: CharSequence,
    paint: TextPaint,
    widthPx: Int,
    lineSpacingMultiplier: Float,
): StaticLayout {
    val safeWidth = widthPx.coerceAtLeast(1)
    return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
        StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, lineSpacingMultiplier)
            .setIncludePad(false)
            .build()
    } else {
        @Suppress("DEPRECATION")
        StaticLayout(
            text,
            paint,
            safeWidth,
            android.text.Layout.Alignment.ALIGN_CENTER,
            lineSpacingMultiplier,
            0f,
            false
        )
    }
}

private fun measureLayoutMaxLineWidth(
    layout: StaticLayout,
    widthPx: Int,
): Float {
    var maxWidth = 0f
    for (lineIndex in 0 until layout.lineCount) {
        maxWidth = maxOf(maxWidth, layout.getLineWidth(lineIndex))
        if (maxWidth >= widthPx) {
            return widthPx.toFloat()
        }
    }
    return maxWidth
}

private fun isTableHeaderSeparatorLine(line: String): Boolean {
    return line.trim().matches(TABLE_HEADER_SEPARATOR_REGEX)
}

private fun parseTableLineCells(line: String): List<String> {
    val trimmed = line.trim()
    var parts = trimmed.split('|')
    val startIdx = if (trimmed.startsWith("|")) 1 else 0
    val endIdx =
        if (trimmed.endsWith("|") && parts.size > startIdx) {
            parts.size - 1
        } else {
            parts.size
        }
    if (startIdx >= endIdx) return emptyList()
    val result = ArrayList<String>(endIdx - startIdx)
    for (i in startIdx until endIdx) {
        val rawCell = parts[i].trim()
        result.add(
            if (rawCell.contains('<')) {
                rawCell.replace(TABLE_HTML_BR_REGEX, "\n")
            } else {
                rawCell
            },
        )
    }
    return result
}

private fun normalizeTableRowCells(cells: List<String>, maxColumns: Int): List<String> {
    if (cells.size >= maxColumns) return cells
    val padded = ArrayList<String>(maxColumns)
    padded.addAll(cells)
    while (padded.size < maxColumns) {
        padded.add("")
    }
    return padded
}

private fun CharSequence.lineCountHint(): Int {
    if (isEmpty()) return 0
    return count { it == '\n' } + 1
}

private fun layoutLineHeightFallback(paint: TextPaint): Int {
    val metrics = paint.fontMetricsInt
    return (metrics.descent - metrics.ascent).coerceAtLeast(1)
}

private fun calculateLetterSpacingEm(fontSizeSp: Float, letterSpacingSp: Float): Float {
    if (!fontSizeSp.isFinite() || fontSizeSp <= 0f) return 0f
    return letterSpacingSp / fontSizeSp
}

/** 将原始 Markdown 表格文本解析成行列结构，供渲染和复制为纯文本共用。 */
internal fun parseTable(content: String): TableData {
    val lines = content.lines().filter { it.trim().isNotEmpty() && it.contains('|') }
    if (lines.isEmpty()) {
        return TableData(emptyList(), false)
    }

    val hasHeader = lines.size > 1 && isTableHeaderSeparatorLine(lines[1])
    val rawRows = ArrayList<List<String>>(lines.size)
    var maxColumns = 0

    lines.forEachIndexed { index, line ->
        if (index == 1 && hasHeader) return@forEachIndexed
        val cells = parseTableLineCells(line)
        maxColumns = maxOf(maxColumns, cells.size)
        rawRows.add(cells)
    }

    val rows = rawRows.map { row -> normalizeTableRowCells(row, maxColumns) }
    return TableData(rows = rows, hasHeader = hasHeader)
}
