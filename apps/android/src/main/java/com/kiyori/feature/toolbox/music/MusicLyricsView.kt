package com.kiyori.feature.toolbox.music

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.player.MusicLyricLine
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * 用户浏览与播放跟随共用同一列表；定位条只叠加绘制，不参与歌词高度测量。
 * 支持原文/翻译/罗马音三轨、上下羽化渐隐、距离层次透明渐变与前奏呼吸脉冲。
 */
@Composable
internal fun MusicLyricsView(
    identity: String?,
    lines: List<MusicLyricLine>,
    translated: Map<Double, MusicLyricLine>,
    active: Int,
    fontSize: Float,
    align: TextAlign,
    showTranslation: Boolean,
    allowSeek: Boolean,
    canSeek: Boolean,
    playing: Boolean,
    visible: Boolean,
    offset: Double,
    seek: (Double) -> Unit,
    romanized: Map<Double, MusicLyricLine> = emptyMap(),
    showRomanized: Boolean = false,
) {
    key(identity) {
        val list = rememberLazyListState()
        val dragging by list.interactionSource.collectIsDraggedAsState()
        var follow by remember { mutableStateOf(true) }
        val scrolling = list.isScrollInProgress
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val reducedMotion = rememberKiyoriReducedMotion()
        val browsing = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y != 0f) follow = false
                    return Offset.Zero
                }
            }
        }
        LaunchedEffect(dragging) { if (dragging) follow = false }
        // 惯性滚动也算浏览；新手势/暂停/页面隐藏会取消计时，不能在用户操作中抢回位置。
        LaunchedEffect(follow, dragging, scrolling, playing, visible, lifecycle) {
            if (!follow && !dragging && !scrolling && playing && visible) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    delay(5_000)
                    follow = true
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val viewportHeight = maxHeight
            LaunchedEffect(active, follow, visible, viewportHeight, fontSize, showTranslation, showRomanized, align) {
                if (!follow || dragging || !visible || active !in lines.indices) return@LaunchedEffect
                // 半视口首尾留白让第一行和最后一行也能进入中心；多行歌词使用实测高度校正。
                val itemIndex = active + 1 // index 0 为可选前奏呼吸占位
                if (list.layoutInfo.visibleItemsInfo.none { it.index == itemIndex }) list.scrollToItem(itemIndex)
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex } ?: return@LaunchedEffect
                val center = (list.layoutInfo.viewportStartOffset + list.layoutInfo.viewportEndOffset) / 2f
                val delta = item.offset + item.size / 2f - center
                if (abs(delta) > 2f) {
                    if (reducedMotion) list.scrollToItem(itemIndex)
                    else list.animateScrollBy(delta, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
                }
            }
            val previewIndex by remember {
                derivedStateOf {
                    val layout = list.layoutInfo
                    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
                    val raw = layout.visibleItemsInfo
                        .filter { it.index >= 1 }
                        .minByOrNull { abs(it.offset + it.size / 2f - center) }?.index
                    raw?.minus(1)
                }
            }
            LazyColumn(
                state = list,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(browsing)
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.12f to Color.Black,
                                0.88f to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
                contentPadding = PaddingValues(vertical = viewportHeight / 2),
            ) {
                item(key = "interlude-intro") {
                    if (active < 0 && lines.firstOrNull()?.seconds?.let { it > 3.0 } == true) {
                        MusicLyricInterludeDots(
                            playing = playing,
                            align = align,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 42.dp, vertical = 14.dp),
                        )
                    } else {
                        Spacer(Modifier.height(1.dp))
                    }
                }
                itemsIndexed(lines, key = { idx, line -> "$idx:${line.seconds}" }) { i, line ->
                    val isCurrent = i == active
                    val isPreview = !follow && i == previewIndex
                    val distance = if (active >= 0) abs(i - active) else 1
                    val targetAlpha = when {
                        isCurrent -> 1f
                        isPreview -> 0.92f
                        !follow -> 0.72f
                        distance == 1 -> 0.62f
                        distance == 2 -> 0.44f
                        else -> 0.30f
                    }
                    val animatedAlpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = if (reducedMotion) snap() else tween(260, easing = FastOutSlowInEasing),
                        label = "lyricAlpha",
                    )
                    val targetScale = if (isCurrent && !reducedMotion) 1.03f else 1.0f
                    val animatedScale by animateFloatAsState(
                        targetValue = targetScale,
                        animationSpec = if (reducedMotion) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
                        label = "lyricScale",
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = animatedAlpha
                                scaleX = animatedScale
                                scaleY = animatedScale
                            }
                            .clickable(enabled = canSeek && allowSeek) {
                                seek((line.seconds - offset).coerceAtLeast(0.0)); follow = true
                            }
                            .padding(horizontal = 42.dp, vertical = 12.dp),
                    ) {
                        val effectiveSize = if (isCurrent) (fontSize + 2.5f).coerceAtMost(38f) else fontSize
                        Text(
                            line.text,
                            Modifier.fillMaxWidth(),
                            fontSize = effectiveSize.sp,
                            lineHeight = (effectiveSize * 1.46f).sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                isCurrent -> MaterialTheme.colorScheme.primary
                                isPreview -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            textAlign = align,
                        )
                        if (showRomanized) romanized[line.seconds]?.takeIf { it.text.isNotBlank() }?.let {
                            Text(
                                it.text,
                                Modifier.fillMaxWidth().padding(top = 3.dp),
                                fontSize = (fontSize * 0.72f).sp,
                                lineHeight = (fontSize * 1.14f).sp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = align,
                            )
                        }
                        if (showTranslation) translated[line.seconds]?.takeIf { it.text.isNotBlank() }?.let {
                            Text(
                                it.text,
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                fontSize = (fontSize * 0.78f).sp,
                                lineHeight = (fontSize * 1.24f).sp,
                                color = if (isCurrent) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = align,
                            )
                        }
                    }
                }
            }
            if (!follow && allowSeek) {
                val preview = previewIndex?.let(lines::getOrNull)
                // 细线透明覆盖，左右预留时间与播放按钮；行文仍可阅读、滚动及点击。
                HorizontalDivider(
                    Modifier.align(Alignment.Center).padding(start = 56.dp, end = 52.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                )
                Text(
                    musicTime(((preview?.seconds ?: 0.0) - offset).coerceAtLeast(0.0)),
                    Modifier.align(Alignment.CenterStart).padding(start = 14.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                IconButton(
                    onClick = {
                        preview?.let { seek((it.seconds - offset).coerceAtLeast(0.0)); follow = true }
                    },
                    enabled = canSeek && preview != null,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, "播放所选歌词", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** 间奏 / 前奏三点呼吸脉冲提示，播放时轻柔律动，暂停或减动效时保持静止。 */
@Composable
private fun MusicLyricInterludeDots(
    playing: Boolean,
    align: TextAlign,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val arrangement = when (align) {
        TextAlign.Center -> Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        TextAlign.End -> Arrangement.spacedBy(8.dp, Alignment.End)
        else -> Arrangement.spacedBy(8.dp, Alignment.Start)
    }
    val phase = if (playing && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "lyricInterlude")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
            label = "dotPhase",
        )
        value
    } else 0.5f

    Row(modifier = modifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { idx ->
            val distance = abs(phase - (idx + 0.5f)).coerceAtMost(1.5f)
            val alpha = (1f - distance / 1.5f * 0.65f).coerceIn(0.3f, 1f)
            val size = (7f + (1f - distance / 1.5f) * 2.5f).dp
            Box(
                Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha)),
            )
        }
    }
}
