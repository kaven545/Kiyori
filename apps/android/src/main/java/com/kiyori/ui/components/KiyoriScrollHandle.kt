package com.kiyori.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
        val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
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
            shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
            color = mistColors.chromeFill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.chromeHairline),
            shadowElevation = KiyoriSurfaceTokens.flatElevation) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Rounded.KeyboardArrowUp, null, Modifier.size(20.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp))
            }
        }
    }
}

/**
 * 文件管理器同款右侧快速滚动拉链（适用于任意 LazyColumn）：
 * 滑动或拖动时显现，停止 700ms 后平滑淡出并移除触摸拦截；拖动合并为 CONFLATED 通道，零积压。
 */
@Composable
internal fun KiyoriLazyListScrollHandle(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    description: String = "拖动以快速滚动列表",
    thumbHeight: Dp = 48.dp,
) {
    KiyoriScrollableListHandle(
        scrollableState = listState,
        scrollToEdge = { atEnd ->
            val target = if (atEnd) (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0) else 0
            listState.scrollToItem(target)
        },
        modifier = modifier,
        description = description,
        thumbHeight = thumbHeight,
    )
}

/** 文件管理器同款右侧快速滚动拉链（适用于普通 verticalScroll 容器）。 */
@Composable
internal fun KiyoriScrollStateHandle(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    description: String = "拖动以快速滚动内容",
    thumbHeight: Dp = 48.dp,
) {
    var dragging by remember(scrollState) { mutableStateOf(false) }
    var visible by remember(scrollState) { mutableStateOf(false) }
    LaunchedEffect(scrollState.isScrollInProgress, dragging) {
        if (scrollState.isScrollInProgress || dragging) {
            visible = true
        } else {
            delay(700)
            visible = false
        }
    }
    val reducedMotion = rememberKiyoriReducedMotion()
    val thumbAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "kiyoriScrollStateThumb",
    )
    val requests = remember(scrollState) { Channel<Float>(Channel.CONFLATED) }
    DisposableEffect(requests) { onDispose { requests.close() } }
    LaunchedEffect(scrollState, requests) {
        for (fraction in requests) {
            val max = scrollState.maxValue
            if (max > 0) {
                scrollState.scrollTo((fraction.coerceIn(0f, 1f) * max).roundToInt())
            }
        }
    }
    Box(modifier) {
        if (!visible && thumbAlpha == 0f) return@Box
        val max = scrollState.maxValue
        if (max <= 0) return@Box
        KiyoriScrollHandle(
            fraction = { (scrollState.value.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f) },
            onSeek = { requests.trySend(it) },
            description = description,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = thumbAlpha },
            thumbHeight = thumbHeight,
            onDragging = { dragging = it },
        )
    }
}

@Composable
private fun KiyoriScrollableListHandle(
    scrollableState: ScrollableState,
    scrollToEdge: suspend (atEnd: Boolean) -> Unit,
    modifier: Modifier,
    description: String,
    thumbHeight: Dp,
) {
    var dragging by remember(scrollableState) { mutableStateOf(false) }
    var visible by remember(scrollableState) { mutableStateOf(false) }
    LaunchedEffect(scrollableState.isScrollInProgress, dragging) {
        if (scrollableState.isScrollInProgress || dragging) {
            visible = true
        } else {
            delay(700)
            visible = false
        }
    }
    val reducedMotion = rememberKiyoriReducedMotion()
    val thumbAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "kiyoriLazyListScrollThumb",
    )
    val requests = remember(scrollableState) { Channel<Float>(Channel.CONFLATED) }
    DisposableEffect(requests) { onDispose { requests.close() } }
    LaunchedEffect(scrollableState, requests) {
        for (fraction in requests) {
            val indicator = scrollableState.scrollIndicatorState ?: continue
            when {
                fraction <= 0f -> scrollToEdge(false)
                fraction >= 1f -> scrollToEdge(true)
                else -> {
                    val scrollableRange = (indicator.contentSize.toFloat() - indicator.viewportSize).coerceAtLeast(0f)
                    scrollableState.scrollBy(fraction * scrollableRange - indicator.scrollOffset)
                }
            }
        }
    }
    Box(modifier) {
        if (!visible && thumbAlpha == 0f) return@Box
        val canBackward = scrollableState.canScrollBackward
        val canForward = scrollableState.canScrollForward
        if (!canBackward && !canForward) return@Box
        val indicator = scrollableState.scrollIndicatorState ?: return@Box
        if (indicator.contentSize <= 0 || indicator.viewportSize <= 0 || indicator.scrollOffset < 0) {
            return@Box
        }
        val fraction = when {
            !canBackward -> 0f
            !canForward -> 1f
            else -> (indicator.scrollOffset / (indicator.contentSize.toFloat() - indicator.viewportSize).coerceAtLeast(1f))
                .coerceIn(0f, 1f)
        }
        KiyoriScrollHandle(
            fraction = { fraction },
            onSeek = { requests.trySend(it) },
            description = description,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = thumbAlpha },
            thumbHeight = thumbHeight,
            onDragging = { dragging = it },
        )
    }
}
