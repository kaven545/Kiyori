package com.kiyori.feature.documents

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

// 批注 schema 1 的页索引上限只约束笔迹，不限制文档可浏览的页数。
internal const val DOCUMENT_INK_PAGE_LIMIT = 8192
internal fun canStoreDocumentInkPage(page: Int): Boolean = page in 0 until DOCUMENT_INK_PAGE_LIMIT

internal data class DocumentInkPoint(val x: Float, val y: Float) {
    init { require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f) }
}
internal data class DocumentInkStroke(val page: Int, val color: Int, val width: Float,
    val highlighter: Boolean, val points: List<DocumentInkPoint>) {
    init { require(canStoreDocumentInkPage(page) && width.isFinite() && width in .0005f..0.05f && points.size in 1..4096) }
}
internal enum class DocumentInkTool { PEN, HIGHLIGHTER, ERASER }
internal data class DocumentInkState(val identity: String = "", val key: String = "", val fingerprint: String = "",
    val strokes: List<DocumentInkStroke> = emptyList(), val ready: Boolean = false)
internal data class DocumentInkPreferences(val enabled: Boolean = false, val tool: DocumentInkTool = DocumentInkTool.PEN,
    val color: Int = 0xFF2979FF.toInt(), val width: Float = .004f, val finger: Boolean = true)

/** 恢复文件绑定原始快照摘要，坐标相对于纸框，不随屏幕像素或缩放存储。 */
internal fun encodeDocumentInk(state: DocumentInkState): String {
    require(state.fingerprint.matches(Regex("[a-f0-9]{64}")))
    require(state.strokes.size <= 512 && state.strokes.sumOf { it.points.size } <= 65536)
    return JSONObject().put("schema", 1).put("fingerprint", state.fingerprint)
        .put("strokes", JSONArray().apply { state.strokes.forEach { stroke ->
            put(JSONObject().put("page", stroke.page).put("color", stroke.color).put("width", stroke.width)
                .put("highlighter", stroke.highlighter).put("points", JSONArray().apply {
                    stroke.points.forEach { put(JSONArray().put(it.x).put(it.y)) }
                }))
        } }).toString().also { require(it.toByteArray(Charsets.UTF_8).size <= 4 * 1024 * 1024) }
}

internal fun decodeDocumentInk(text: String, fingerprint: String): List<DocumentInkStroke> {
    require(text.toByteArray(Charsets.UTF_8).size <= 4 * 1024 * 1024)
    val json = JSONObject(text)
    require(json.getInt("schema") == 1 && json.getString("fingerprint") == fingerprint) { "批注与文档快照不匹配" }
    val rows = json.getJSONArray("strokes")
    require(rows.length() <= 512)
    var count = 0
    return (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        val points = row.getJSONArray("points")
        require(points.length() in 1..4096)
        count += points.length()
        require(count <= 65536)
        DocumentInkStroke(row.getInt("page"), row.getInt("color"), row.getDouble("width").toFloat(), row.getBoolean("highlighter"),
            (0 until points.length()).map { i -> points.getJSONArray(i).let { DocumentInkPoint(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) } })
    }
}

internal fun documentInkHits(stroke: DocumentInkStroke, page: Int, point: DocumentInkPoint, radius: Float = .025f): Boolean {
    if (stroke.page != page) return false
    if (stroke.points.size == 1) return hypot(stroke.points[0].x - point.x, stroke.points[0].y - point.y) <= radius
    return stroke.points.zipWithNext().any { (a, b) ->
        val dx = b.x - a.x; val dy = b.y - a.y
        val distance = dx * dx + dy * dy
        val fraction = if (distance == 0f) 0f else (((point.x - a.x) * dx + (point.y - a.y) * dy) / distance).coerceIn(0f, 1f)
        hypot(a.x + fraction * dx - point.x, a.y + fraction * dy - point.y) <= radius + stroke.width / 2
    }
}

internal fun drawDocumentInk(canvas: Canvas, strokes: List<DocumentInkStroke>, page: Int,
    left: Float, top: Float, width: Float, height: Float) {
    canvas.save()
    canvas.clipRect(left, top, left + width, top + height)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    for (stroke in strokes) {
        if (stroke.page != page) continue
        paint.color = stroke.color
        paint.alpha = if (stroke.highlighter) 78 else 255
        paint.strokeWidth = stroke.width * width
        val first = stroke.points.first()
        if (stroke.points.size == 1) canvas.drawPoint(left + first.x * width, top + first.y * height, paint)
        else {
            val path = Path().apply {
                moveTo(left + first.x * width, top + first.y * height)
                stroke.points.drop(1).forEach { lineTo(left + it.x * width, top + it.y * height) }
            }
            canvas.drawPath(path, paint)
        }
    }
    canvas.restore()
}
