package com.kiyori.feature.documents

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONObject

internal const val DOCUMENT_SHEET_COLUMNS = 16384
internal const val DOCUMENT_SHEET_ROWS = 1048576
internal data class DocumentCellAddress(val column: Int, val row: Int)

internal fun documentCellAddress(value: String): DocumentCellAddress {
    val match = Regex("([A-Za-z]{1,3})([1-9][0-9]{0,6})").matchEntire(value.trim())
    requireNotNull(match) { "请输入 A1 形式的单元格地址，例如 B12" }
    val column = match.groupValues[1].uppercase(java.util.Locale.ROOT).fold(0) { result, char -> result * 26 + char.code - 'A'.code + 1 }
    val row = match.groupValues[2].toInt()
    require(column in 1..DOCUMENT_SHEET_COLUMNS && row in 1..DOCUMENT_SHEET_ROWS) { "地址超出工作表范围 A1:XFD1048576" }
    return DocumentCellAddress(column - 1, row - 1)
}

internal fun documentCellLabel(cell: DocumentCellAddress): String {
    require(cell.column in 0 until DOCUMENT_SHEET_COLUMNS && cell.row in 0 until DOCUMENT_SHEET_ROWS)
    var value = cell.column + 1
    var column = ""
    while (value > 0) { value--; column = ('A'.code + value % 26).toChar() + column; value /= 26 }
    return "$column${cell.row + 1}"
}

internal data class DocumentSheetSpan(val end: Int, val size: Int)
/** 运行时发布的紧凑行列几何，不展开百万行；隐藏和筛除维度的尺寸为零。 */
internal data class DocumentSheetAxis(val spans: List<DocumentSheetSpan>, val count: Int) {
    init {
        require(count > 0 && spans.isNotEmpty() && spans.last().end == count - 1)
        var end = -1
        spans.forEach { require(it.end > end && it.end < count && it.size in 0..65535); end = it.end }
    }
    private val ends = spans.map { it.end }.toIntArray()
    private val prefix = LongArray(spans.size + 1).also { result ->
        spans.forEachIndexed { index, span ->
            val start = if (index == 0) 0 else spans[index - 1].end + 1
            result[index + 1] = result[index] + (span.end - start + 1).toLong() * span.size
        }
    }
    private fun spanAt(index: Int): Int = ends.binarySearch(index).let { if (it >= 0) it else -it - 1 }
    fun offset(index: Int): Double {
        require(index in 0..count)
        if (index == count) return prefix.last().toDouble()
        val span = spanAt(index)
        val start = if (span == 0) 0 else ends[span - 1] + 1
        return (prefix[span] + (index - start).toLong() * spans[span].size).toDouble()
    }
    fun size(index: Int): Int {
        require(index in 0 until count)
        return spans[spanAt(index)].size
    }

    /** 二分查找给定 twips 偏移对应的首个可见列/行索引，用于 O(log N) 绘制同步行列标题。 */
    fun indexAtOffset(offsetTwips: Double): Int {
        if (offsetTwips <= 0.0) return 0
        val target = offsetTwips.toLong()
        if (target >= prefix.last()) return count - 1
        var low = 0
        var high = spans.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            if (prefix[mid + 1] <= target) low = mid + 1 else high = mid
        }
        val span = low
        val start = if (span == 0) 0 else ends[span - 1] + 1
        val spanSize = spans[span].size
        if (spanSize <= 0) return start.coerceAtMost(count - 1)
        val delta = ((target - prefix[span]) / spanSize).toInt()
        return (start + delta).coerceIn(0, count - 1)
    }
}

internal fun documentColumnLabel(columnIndex: Int): String {
    require(columnIndex in 0 until DOCUMENT_SHEET_COLUMNS)
    var value = columnIndex + 1
    var column = ""
    while (value > 0) { value--; column = ('A'.code + value % 26).toChar() + column; value /= 26 }
    return column
}

internal fun decodeDocumentSheetAxis(sizes: String, hidden: String, filtered: String, count: Int): DocumentSheetAxis {
    fun sizeSpans(text: String): List<DocumentSheetSpan> {
        val fields = text.trim().split(Regex("\\s+"))
        require(fields.size <= count && fields.isNotEmpty()) { "工作表尺寸段数量无效" }
        return fields.map {
            val pair = it.split(':')
            require(pair.size == 2) { "工作表尺寸编码无效" }
            DocumentSheetSpan(requireNotNull(pair[1].toIntOrNull()), requireNotNull(pair[0].toIntOrNull()))
        }.also { DocumentSheetAxis(it, count) }
    }
    fun booleanSpans(text: String): List<DocumentSheetSpan> {
        val head = text.trim().split(':')
        require(head.size == 2 && head[0] in listOf("0", "1")) { "工作表隐藏编码无效" }
        val ends = head[1].trim().split(Regex("\\s+"))
        require(ends.size <= count)
        val first = head[0].toInt()
        return ends.mapIndexed { index, end -> DocumentSheetSpan(requireNotNull(end.toIntOrNull()), (first + index) % 2) }
            .also { DocumentSheetAxis(it, count) }
    }
    val dimensions = sizeSpans(sizes)
    val invisible = booleanSpans(hidden)
    val excluded = booleanSpans(filtered)
    var d = 0; var h = 0; var f = 0; var start = 0
    val result = mutableListOf<DocumentSheetSpan>()
    while (start < count) {
        val end = minOf(dimensions[d].end, invisible[h].end, excluded[f].end)
        val size = if (invisible[h].size == 1 || excluded[f].size == 1) 0 else dimensions[d].size
        if (result.lastOrNull()?.size == size) result[result.lastIndex] = DocumentSheetSpan(end, size)
        else result += DocumentSheetSpan(end, size)
        start = end + 1
        if (dimensions[d].end == end) d++
        if (invisible[h].end == end) h++
        if (excluded[f].end == end) f++
    }
    return DocumentSheetAxis(result.toList(), count)
}

internal data class DocumentSheetGeometry(val part: Int, val lastUsed: DocumentCellAddress,
    val columns: DocumentSheetAxis, val rows: DocumentSheetAxis) {
    init { require(part >= 0 && lastUsed.column in 0 until columns.count && lastUsed.row in 0 until rows.count) }
    val usedWidth: Double get() = columns.offset(lastUsed.column + 1)
    val usedHeight: Double get() = rows.offset(lastUsed.row + 1)
    fun outsideUsed(cell: DocumentCellAddress): Boolean = cell.column > lastUsed.column || cell.row > lastUsed.row
}

/** getDataArea 提供末列/行；SheetGeometryData 提供真实 twip 尺寸，二者不能用 getDocumentSize 代替。 */
internal fun decodeDocumentSheetGeometry(values: Array<ByteArray>, part: Int): DocumentSheetGeometry {
    require(values.size == 4 && values.sumOf { it.size.toLong() } <= 4 * 1024 * 1024) { "工作表几何超过预算" }
    val fields = values.map { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(it)).toString() }
    require(fields[0].toIntOrNull() == part) { "工作表几何属于其他 part" }
    val lastUsed = DocumentCellAddress(requireNotNull(fields[1].toIntOrNull()), requireNotNull(fields[2].toIntOrNull()))
    val json = JSONObject(fields[3])
    require(json.getString("commandName") == ".uno:SheetGeometryData") { "工作表几何响应类型无效" }
    fun axis(name: String, count: Int): DocumentSheetAxis {
        val data = json.getJSONObject(name)
        return decodeDocumentSheetAxis(data.getString("sizes"), data.getString("hidden"), data.getString("filtered"), count)
    }
    return DocumentSheetGeometry(part, lastUsed, axis("columns", DOCUMENT_SHEET_COLUMNS), axis("rows", DOCUMENT_SHEET_ROWS))
}

internal data class DocumentSheetBounds(val width: Int, val height: Int, val maximumLeft: Double, val maximumTop: Double)
internal fun documentSheetBounds(sheet: DocumentSheetGeometry, width: Int, height: Int, scale: Double): DocumentSheetBounds {
    require(width >= 0 && height >= 0 && scale.isFinite() && scale > 0)
    // 已用范围之后只加一个视口；整张表末尾和 Int 瓦片坐标都是硬边界。
    val right = minOf(sheet.usedWidth + width / scale, sheet.columns.offset(sheet.columns.count), Int.MAX_VALUE.toDouble())
    val bottom = minOf(sheet.usedHeight + height / scale, sheet.rows.offset(sheet.rows.count), Int.MAX_VALUE.toDouble())
    return DocumentSheetBounds(kotlin.math.ceil(right).toInt().coerceAtLeast(1), kotlin.math.ceil(bottom).toInt().coerceAtLeast(1),
        (right - width / scale).coerceAtLeast(0.0), (bottom - height / scale).coerceAtLeast(0.0))
}

internal data class DocumentCellLocation(val viewport: DocumentOfficeViewport, val note: String?)
internal fun documentSheetLocate(sheet: DocumentSheetGeometry, cell: DocumentCellAddress,
    viewport: DocumentOfficeViewport, width: Int, height: Int): DocumentCellLocation {
    require(width > 0 && height > 0) { "画布尚未完成测量" }
    require(sheet.columns.size(cell.column) > 0 && sheet.rows.size(cell.row) > 0) { "目标单元格所在行或列已隐藏或被筛除，无法定位" }
    val left = sheet.columns.offset(cell.column)
    val top = sheet.rows.offset(cell.row)
    val bounds = documentSheetBounds(sheet, width, height, viewport.scale)
    require(left < bounds.width && top < bounds.height) { "目标超出已用范围外一个视口的浏览边界；请定位到 ${documentCellLabel(sheet.lastUsed)} 附近" }
    return DocumentCellLocation(viewport.copy(left = left.coerceIn(0.0, bounds.maximumLeft), top = top.coerceIn(0.0, bounds.maximumTop)),
        "目标在已用范围外，显示的是空白单元格".takeIf { sheet.outsideUsed(cell) })
}
