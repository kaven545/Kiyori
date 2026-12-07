package com.kiyori.feature.documents

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONObject

internal data class DocumentOfficeInteractionRectangle(val left: Int, val top: Int, val width: Int, val height: Int)
internal data class DocumentOfficeInteraction(val revision: Long = 0, val viewId: Int = 0,
    val cursor: DocumentOfficeInteractionRectangle? = null, val selection: List<DocumentOfficeInteractionRectangle> = emptyList(),
    val start: DocumentOfficeInteractionRectangle? = null, val end: DocumentOfficeInteractionRectangle? = null,
    val cursorVisible: Boolean = true)
internal enum class DocumentOfficeSelectionEdge(val nativeValue: Int) { START(0), END(1), RESET(2) }
internal data class DocumentOfficeSelectionRequest(val generation: Long, val renderRevision: Long,
    val edge: DocumentOfficeSelectionEdge, val x: Int, val y: Int)

/** C API 回调是文档 twip 坐标；零宽光标有效，负起点交给视口裁剪，不能按整页矩形规则拒绝。 */
internal fun decodeDocumentOfficeInteraction(values: Array<ByteArray>): DocumentOfficeInteraction {
    require(values.size == 7 && values.sumOf { it.size.toLong() } <= 1024 * 1024) { "办公选区快照长度无效" }
    val fields = values.mapIndexed { index, bytes ->
        require(bytes.size <= if (index in 2..3) 512 * 1024 else 4096) { "办公选区字段超过预算" }
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }
    val revision = requireNotNull(fields[0].toLongOrNull()).also { require(it >= 0) }
    val viewId = requireNotNull(fields[1].toIntOrNull()).also { require(it >= 0) }
    val cursor = if (fields[2].startsWith("{")) {
        val json = JSONObject(fields[2])
        val id = json.opt("viewId")
        // 固定上游 makeVisCursorInvalidation 将 viewId 写成十进制字符串，不能按 JSON 数字独占处理。
        val cursorView = when (id) {
            is String -> id.takeIf { it.matches(Regex("0|[1-9][0-9]*")) }?.toLongOrNull()
            is Int -> id.toLong()
            is Long -> id
            else -> null
        }
        require(cursorView == viewId.toLong()) { "办公光标属于其他 view" }
        interactionRectangle(json.getString("rectangle"))
    } else interactionRectangle(fields[2])
    val rectangles = fields[3].takeUnless { it.isBlank() || it == "EMPTY" }?.split(';').orEmpty()
    require(rectangles.size <= 8192) { "办公选区矩形超过预算" }
    val selection = rectangles.map { requireNotNull(interactionRectangle(it.trim())) { "办公选区包含空矩形" } }
    val visible = when (fields[6]) { "true" -> true; "false" -> false; else -> error("办公光标可见状态无效") }
    return DocumentOfficeInteraction(revision, viewId, cursor, selection,
        interactionRectangle(fields[4]), interactionRectangle(fields[5]), visible)
}

private fun interactionRectangle(value: String): DocumentOfficeInteractionRectangle? {
    if (value.isBlank() || value == "EMPTY") return null
    val fields = value.split(',')
    require(fields.size == 4) { "办公选区矩形格式无效" }
    val numbers = fields.map { requireNotNull(it.trim().toIntOrNull()) { "办公选区坐标无效" } }
    val (left, top, width, height) = numbers
    require(width >= 0 && height >= 0 && left.toLong() + width <= Int.MAX_VALUE && top.toLong() + height <= Int.MAX_VALUE) {
        "办公选区矩形越界"
    }
    return if (height == 0) null else DocumentOfficeInteractionRectangle(left, top, width, height)
}

/** 检测触控点是否命中起止选区手柄；两者重叠时优先选择距离更近的端点。 */
internal fun documentOfficeHitSelectionHandle(
    touchX: Float,
    touchY: Float,
    startCenter: Pair<Float, Float>?,
    endCenter: Pair<Float, Float>?,
    radiusPx: Float,
): DocumentOfficeSelectionEdge? {
    if (!touchX.isFinite() || !touchY.isFinite() || !radiusPx.isFinite() || radiusPx <= 0f) return null
    val limitSq = radiusPx * radiusPx
    fun distSq(center: Pair<Float, Float>?): Float? {
        if (center == null) return null
        val dx = touchX - center.first
        val dy = touchY - center.second
        val sq = dx * dx + dy * dy
        return sq.takeIf { it <= limitSq }
    }
    val startDist = distSq(startCenter)
    val endDist = distSq(endCenter)
    return when {
        startDist != null && endDist != null -> if (startDist <= endDist) DocumentOfficeSelectionEdge.START else DocumentOfficeSelectionEdge.END
        startDist != null -> DocumentOfficeSelectionEdge.START
        endDist != null -> DocumentOfficeSelectionEdge.END
        else -> null
    }
}

/** 计算使原生光标保持在可见安全区内的目标纵向偏移；若已在可视区则返回 null。 */
internal fun documentOfficeCursorScrollTop(
    currentTop: Double,
    cursorTop: Double,
    cursorBottom: Double,
    viewportHeightTwips: Double,
    marginTwips: Double,
    maxTop: Double,
): Double? {
    if (!currentTop.isFinite() || !cursorTop.isFinite() || !cursorBottom.isFinite() ||
        !viewportHeightTwips.isFinite() || viewportHeightTwips <= 0 || !maxTop.isFinite() || maxTop < 0) return null
    val safeMargin = marginTwips.coerceIn(0.0, viewportHeightTwips * 0.35)
    val visibleTop = currentTop + safeMargin
    val visibleBottom = currentTop + viewportHeightTwips - safeMargin
    val target = when {
        cursorTop < visibleTop -> cursorTop - safeMargin
        cursorBottom > visibleBottom -> cursorBottom + safeMargin - viewportHeightTwips
        else -> return null
    }.coerceIn(0.0, maxTop)
    return target.takeIf { kotlin.math.abs(it - currentTop) >= 1.0 }
}
