package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.fileManagerScrollThumb
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import com.ai.assistance.operit.ui.components.KiyoriScrollHandle

/** 拖柄只投影原列表的位置；合并快速拖动请求，避免积压协程造成松手后继续滚动。 */
@Composable
internal fun FileManagerScrollIndicator(listState: LazyListState, modifier: Modifier = Modifier) {
    var dragging by remember(listState) { mutableStateOf(false) }
    var visible by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) visible = true
        else {
            delay(700)
            visible = false
        }
    }
    val thumbAlpha by animateFloatAsState(if (visible) 1f else 0f, tween(180), label = "fileScrollThumb")
    val requests = remember(listState) { Channel<Float>(Channel.CONFLATED) }
    DisposableEffect(requests) { onDispose { requests.close() } }
    LaunchedEffect(listState, requests) {
        for (fraction in requests) {
            val indicator = listState.scrollIndicatorState ?: continue
            when {
                fraction <= 0f -> listState.scrollToItem(0)
                fraction >= 1f -> listState.scrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                else -> listState.scrollBy(fraction * (indicator.contentSize.toFloat() - indicator.viewportSize).coerceAtLeast(0f) - indicator.scrollOffset)
            }
        }
    }
    BoxWithConstraints(modifier) {
        // 淡出完成后移除触摸与无障碍节点，透明拖柄不能继续挡住文件行。
        if (!visible && thumbAlpha == 0f) return@BoxWithConstraints
        val track = with(LocalDensity.current) { maxHeight.toPx() }
        val thumbLength = with(LocalDensity.current) { 48.dp.toPx() }
        val indicator = listState.scrollIndicatorState ?: return@BoxWithConstraints
        val thumb = fileManagerScrollThumb(indicator.contentSize, indicator.viewportSize, indicator.scrollOffset,
            track, thumbLength, listState.canScrollBackward, listState.canScrollForward) ?: return@BoxWithConstraints
        val travel = (track - thumb.height).coerceAtLeast(1f)
        KiyoriScrollHandle(thumb.top / travel, { requests.trySend(it) }, "拖动以快速滚动列表",
            Modifier.fillMaxSize().graphicsLayer { alpha = thumbAlpha },
            thumbHeight = with(LocalDensity.current) { thumb.height.toDp() }, onDragging = { dragging = it })
    }
}
