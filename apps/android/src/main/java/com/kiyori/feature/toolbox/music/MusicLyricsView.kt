package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.kiyori.runtime.player.MusicLyricLine
import kotlinx.coroutines.delay

/** 用户浏览和播放跟随共用同一列表；定位条只叠加绘制，不参与歌词高度测量。支持原文/翻译/罗马音三轨与上下羽化渐隐。 */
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
                if (list.layoutInfo.visibleItemsInfo.none { it.index == active }) list.scrollToItem(active)
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active } ?: return@LaunchedEffect
                val center = (list.layoutInfo.viewportStartOffset + list.layoutInfo.viewportEndOffset) / 2f
                list.animateScrollBy(item.offset + item.size / 2f - center)
            }
            val previewIndex by remember {
                derivedStateOf {
                    val layout = list.layoutInfo
                    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
                    layout.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - center) }?.index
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
                                0.11f to Color.Black,
                                0.89f to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
                contentPadding = PaddingValues(vertical = viewportHeight / 2),
            ) {
                itemsIndexed(lines) { i, line ->
                    val isCurrent = i == active
                    val isPreview = !follow && i == previewIndex
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = canSeek && allowSeek) {
                                seek((line.seconds - offset).coerceAtLeast(0.0)); follow = true
                            }
                            .padding(horizontal = 42.dp, vertical = 11.dp),
                    ) {
                        val effectiveSize = if (isCurrent) (fontSize + 2f).coerceAtMost(38f) else fontSize
                        Text(
                            line.text,
                            Modifier.fillMaxWidth(),
                            fontSize = effectiveSize.sp,
                            lineHeight = (effectiveSize * 1.48f).sp,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                isCurrent -> MaterialTheme.colorScheme.primary
                                isPreview -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                            },
                            textAlign = align,
                        )
                        if (showRomanized) romanized[line.seconds]?.takeIf { it.text.isNotBlank() }?.let {
                            Text(
                                it.text,
                                Modifier.fillMaxWidth().padding(top = 3.dp),
                                fontSize = (fontSize * 0.72f).sp,
                                lineHeight = (fontSize * 1.12f).sp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.76f)
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                textAlign = align,
                            )
                        }
                        if (showTranslation) translated[line.seconds]?.takeIf { it.text.isNotBlank() }?.let {
                            Text(
                                it.text,
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                fontSize = (fontSize * 0.78f).sp,
                                lineHeight = (fontSize * 1.24f).sp,
                                color = if (isCurrent) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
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
