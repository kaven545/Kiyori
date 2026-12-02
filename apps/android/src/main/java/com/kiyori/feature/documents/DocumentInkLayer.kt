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

/** PDF 的页内层随页面一起缩放；未消费的手指事件仍交给外层滚动。 */
@Composable
internal fun DocumentInkLayer(page: Int, state: DocumentInkState, preferences: DocumentInkPreferences,
    onStroke: (DocumentInkStroke) -> Unit, onErase: (Int, List<DocumentInkPoint>) -> Unit) {
    var draft by remember(page) { mutableStateOf<DocumentInkStroke?>(null) }
    val latestStroke by rememberUpdatedState(onStroke)
    val latestErase by rememberUpdatedState(onErase)
    LaunchedEffect(preferences) { draft = null }
    Canvas(Modifier.fillMaxSize().pointerInput(page, preferences) {
        if (!preferences.enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!preferences.finger && down.type != PointerType.Stylus) return@awaitEachGesture
            fun point(position: Offset) = DocumentInkPoint((position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                (position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
            draft = DocumentInkStroke(page, preferences.color, preferences.width, preferences.tool == DocumentInkTool.HIGHLIGHTER, listOf(point(down.position)))
            down.consume()
            var cancelled = false
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } > 1) { cancelled = true; draft = null; break }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val next = point(change.position)
                draft?.let { if (it.points.size < 4096 && next != it.points.last()) draft = it.copy(points = it.points + next) }
                change.consume()
            }
            if (!cancelled) draft?.let { if (preferences.tool == DocumentInkTool.ERASER) latestErase(page, it.points) else latestStroke(it) }
            draft = null
        }
    }) {
        drawIntoCanvas { drawDocumentInk(it.nativeCanvas, state.strokes + listOfNotNull(draft.takeIf { preferences.tool != DocumentInkTool.ERASER }),
            page, 0f, 0f, size.width, size.height) }
    }
}
