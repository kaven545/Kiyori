package com.kiyori.feature.documents

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

internal const val DOCUMENT_INK_MAX_POINTS_PER_STROKE = 4096

/**
 * 进行中笔迹的可变缓冲，消除高刷手写时每帧 `points + next` 的 O(N²) 列表拷贝与 GC 抖动。
 * 仅在抬笔提交时冻结为不可变 [DocumentInkStroke]。
 */
internal class DocumentInkStrokeDraftBuffer {
    private val mutablePoints = ArrayList<DocumentInkPoint>(64)
    private var page: Int = 0
    private var color: Int = 0
    private var width: Float = 0f
    private var highlighter: Boolean = false
    private var active: Boolean = false

    val isActive: Boolean get() = active
    val pointCount: Int get() = mutablePoints.size

    fun begin(
        page: Int,
        color: Int,
        width: Float,
        highlighter: Boolean,
        firstPoint: DocumentInkPoint,
    ) {
        if (!canStoreDocumentInkPage(page)) {
            clear()
            return
        }
        this.page = page
        this.color = color
        this.width = width
        this.highlighter = highlighter
        mutablePoints.clear()
        mutablePoints.add(firstPoint)
        active = true
    }

    fun append(point: DocumentInkPoint): Boolean {
        if (!active || mutablePoints.size >= DOCUMENT_INK_MAX_POINTS_PER_STROKE) return false
        if (mutablePoints.isNotEmpty() && mutablePoints[mutablePoints.lastIndex] == point) return false
        mutablePoints.add(point)
        return true
    }

    /** 绘制期零拷贝视图，仅在单线程 Compose 绘制帧内短暂消费。 */
    fun liveStrokeForDraw(): DocumentInkStroke? {
        if (!active || mutablePoints.isEmpty()) return null
        return DocumentInkStroke(page, color, width, highlighter, mutablePoints)
    }

    /** 抬笔提交时冻结不可变点集副本。 */
    fun commitAndClear(): DocumentInkStroke? {
        if (!active || mutablePoints.isEmpty()) {
            clear()
            return null
        }
        val frozen = DocumentInkStroke(page, color, width, highlighter, mutablePoints.toList())
        clear()
        return frozen
    }

    fun clear() {
        mutablePoints.clear()
        active = false
    }
}

/** PDF 的页内层随页面一起缩放；未消费的手指事件仍交给外层滚动。 */
@Composable
internal fun DocumentInkLayer(page: Int, state: DocumentInkState, preferences: DocumentInkPreferences,
    onStroke: (DocumentInkStroke) -> Unit, onErase: (Int, List<DocumentInkPoint>) -> Unit) {
    val draftBuffer = remember(page) { DocumentInkStrokeDraftBuffer() }
    var draftRevision by remember(page) { mutableIntStateOf(0) }
    val latestStroke by rememberUpdatedState(onStroke)
    val latestErase by rememberUpdatedState(onErase)
    LaunchedEffect(preferences) {
        draftBuffer.clear()
        draftRevision++
    }
    Canvas(Modifier.fillMaxSize().pointerInput(page, preferences) {
        if (!preferences.enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!preferences.finger && down.type != PointerType.Stylus) return@awaitEachGesture
            fun point(position: Offset) = DocumentInkPoint((position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                (position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
            draftBuffer.begin(
                page = page,
                color = preferences.color,
                width = preferences.width,
                highlighter = preferences.tool == DocumentInkTool.HIGHLIGHTER,
                firstPoint = point(down.position),
            )
            if (!draftBuffer.isActive) return@awaitEachGesture
            draftRevision++
            down.consume()
            var cancelled = false
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } > 1) {
                    cancelled = true
                    draftBuffer.clear()
                    draftRevision++
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (draftBuffer.append(point(change.position))) {
                    draftRevision++
                }
                change.consume()
            }
            val committed = if (!cancelled) draftBuffer.commitAndClear() else {
                draftBuffer.clear()
                null
            }
            draftRevision++
            committed?.let {
                if (preferences.tool == DocumentInkTool.ERASER) latestErase(page, it.points)
                else latestStroke(it)
            }
        }
    }) {
        // 读取 revision 驱动高频重绘而无需重新组合父组件。
        @Suppress("UNUSED_VARIABLE")
        val rev = draftRevision
        val liveDraft = if (preferences.tool != DocumentInkTool.ERASER) draftBuffer.liveStrokeForDraw() else null
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            if (state.strokes.isNotEmpty()) {
                drawDocumentInk(canvas, state.strokes, page, 0f, 0f, size.width, size.height)
            }
            if (liveDraft != null) {
                drawDocumentInk(canvas, listOf(liveDraft), page, 0f, 0f, size.width, size.height)
            }
        }
    }
}
