package com.kiyori.feature.files.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.files.models.fileManagerScrollThumb
import com.kiyori.ui.components.KiyoriScrollHandle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** 拖柄只投影原列表的位置；合并快速拖动请求，避免积压协程造成松手后继续滚动。 */
@Composable
internal fun FileManagerScrollIndicator(listState: LazyListState, modifier: Modifier = Modifier) {
    FileManagerScrollIndicator(listState, { listState.scrollToItem(it) },
        { listState.layoutInfo.totalItemsCount }, modifier)
}

/** 分类和快捷访问即使显示单列也使用网格；两种状态共用同一个拉链及滚动协议。 */
@Composable
internal fun FileManagerScrollIndicator(gridState: LazyGridState, modifier: Modifier = Modifier) {
    FileManagerScrollIndicator(gridState, { gridState.scrollToItem(it) },
        { gridState.layoutInfo.totalItemsCount }, modifier)
}

@Composable
private fun FileManagerScrollIndicator(listState: ScrollableState, scrollToItem: suspend (Int) -> Unit,
    itemCount: () -> Int, modifier: Modifier,
) {
    var dragging by remember(listState) { mutableStateOf(false) }
    var visible by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) visible = true
        else {
            delay(700)
            visible = false
        }
    }
    val reducedMotion = rememberKiyoriReducedMotion()
    val thumbAlpha by animateFloatAsState(
        if (visible) 1f else 0f,
        KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "fileScrollThumb",
    )
    val requests = remember(listState) { Channel<Float>(Channel.CONFLATED) }
    DisposableEffect(requests) { onDispose { requests.close() } }
    LaunchedEffect(listState, requests) {
        for (fraction in requests) {
            val indicator = listState.scrollIndicatorState ?: continue
            when {
                fraction <= 0f -> scrollToItem(0)
                fraction >= 1f -> scrollToItem((itemCount() - 1).coerceAtLeast(0))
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
        KiyoriScrollHandle({ thumb.top / travel }, { requests.trySend(it) }, "拖动以快速滚动列表",
            Modifier.fillMaxSize().graphicsLayer { alpha = thumbAlpha },
            thumbHeight = with(LocalDensity.current) { thumb.height.toDp() }, onDragging = { dragging = it })
    }
}
