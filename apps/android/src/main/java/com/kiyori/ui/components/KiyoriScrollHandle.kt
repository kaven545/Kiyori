package com.kiyori.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 文件管理与文档共用的白色双箭头拖柄。只有拖柄命中触摸，轨道不拦截正文手势。 */
@Composable
internal fun KiyoriScrollHandle(fraction: () -> Float, onSeek: (Float) -> Unit, description: String,
    modifier: Modifier = Modifier, thumbHeight: Dp = 48.dp, onDragging: (Boolean) -> Unit = {}) {
    val seek by rememberUpdatedState(onSeek)
    val readFraction by rememberUpdatedState(fraction)
    val draggingChanged by rememberUpdatedState(onDragging)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) { onDispose { draggingChanged(false) } }
    BoxWithConstraints(modifier) {
        val height = minOf(thumbHeight, maxHeight)
        val travel = with(LocalDensity.current) { (maxHeight - height).toPx().coerceAtLeast(1f) }
        // 滚动进度在布局和语义阶段读取，避免每个像素都重组整页正文。
        fun current() = if (dragging) dragFraction else readFraction().coerceIn(0f, 1f)
        Surface(Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (current() * travel).roundToInt()) }
            .width(32.dp).height(height).semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(current(), 0f..1f)
                setProgress { if (it.isFinite()) { seek(it.coerceIn(0f, 1f)); true } else false }
            }.draggable(rememberDraggableState { delta ->
                dragFraction = (dragFraction + delta / travel).coerceIn(0f, 1f)
                seek(dragFraction)
            }, Orientation.Vertical,
                onDragStarted = { dragFraction = readFraction().coerceIn(0f, 1f); dragging = true; draggingChanged(true) },
                onDragStopped = { dragging = false; draggingChanged(false) }),
            shape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp),
            color = Color.White, contentColor = Color.Black,
            border = BorderStroke(.5.dp, Color.Black.copy(alpha = .12f)), shadowElevation = 0.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Rounded.KeyboardArrowUp, null, Modifier.size(20.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp))
            }
        }
    }
}
