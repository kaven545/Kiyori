package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.AudioClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTimelineSpan
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTransition
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineMarker
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineSelection
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.VideoClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * CapCut-grade multi-track timeline with center fixed playhead, filmstrip video thumbnails,
 * draggable trim handles, inter-clip transition diamonds, PiP/text/subtitle tracks, and live RMS
 * audio waveform visualization.
 */
@Composable
internal fun StudioTimelineView(
    project: MediaProject,
    playheadMs: Long,
    isPlaying: Boolean,
    selection: TimelineSelection,
    zoomPxPerSec: Float,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit,
    onZoomChange: (Float) -> Unit,
    onSelect: (SelectionKind, String?) -> Unit,
    onTrimClip: (clipId: String, newStartMs: Long, newEndMs: Long, recordUndo: Boolean) -> Unit,
    onTapTransition: (clipId: String) -> Unit,
    onAddMainMedia: () -> Unit,
    onAddAudio: () -> Unit,
    onAddText: () -> Unit,
) {
    val density = LocalDensity.current
    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()
    val spans = remember(project.videoClips) { project.mainTrackSpans() }
    val totalMs = maxOf(project.totalDurationMs, 5_000L)
    val pxPerMs = zoomPxPerSec / 1000f

    var syncingProgrammatically by remember { mutableStateOf(false) }

    // Scroll timeline to follow playhead during playback or external seek
    LaunchedEffect(playheadMs, pxPerMs, isPlaying) {
        val targetPx = (playheadMs * pxPerMs).roundToInt().coerceAtLeast(0)
        if (isPlaying || abs(horizontalScroll.value - targetPx) > 4) {
            if (!horizontalScroll.isScrollInProgress) {
                syncingProgrammatically = true
                horizontalScroll.scrollTo(targetPx)
                syncingProgrammatically = false
            }
        }
    }

    // Update playhead when user scrolls timeline manually
    LaunchedEffect(horizontalScroll, pxPerMs) {
        snapshotFlow { horizontalScroll.value to horizontalScroll.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (scrollPx, inProgress) ->
                if (inProgress && !syncingProgrammatically) {
                    val ms = (scrollPx / pxPerMs).toLong().coerceIn(0L, project.totalDurationMs)
                    onSeek(ms)
                }
            }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewportW = maxWidth
            val halfViewportW = viewportW / 2
            val contentWidthDp = with(density) { (totalMs * pxPerMs).toDp() }.coerceAtLeast(240.dp)

            Column(modifier = Modifier.fillMaxSize()) {
                // Top Mini Strip: Track Info + Zoom Controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "多轨时间轴 · ${project.videoClips.size} 视频 · ${project.audioClips.size} 音频 · ${project.textOverlays.size} 文本",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onZoomChange(zoomPxPerSec * 0.78f) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "缩小时间轴", modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { onZoomChange(zoomPxPerSec * 1.28f) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "放大时间轴", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Scrollable Multi-Track Canvas
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(verticalScroll)
                            .horizontalScroll(horizontalScroll)
                            .padding(start = halfViewportW, end = halfViewportW, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // 1. Time Ruler + Markers
                        TimelineRuler(
                            totalMs = totalMs,
                            pxPerSec = zoomPxPerSec,
                            contentWidthDp = contentWidthDp,
                            markers = project.markers,
                            onMarkerClick = { onSeek(it.positionMs) },
                        )

                        // 2. Main Video Track (V1)
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp + 56.dp)
                                .height(62.dp),
                        ) {
                            if (spans.isEmpty()) {
                                Surface(
                                    onClick = onAddMainMedia,
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.width(180.dp).fillMaxHeight(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                                        Text("添加视频/照片", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            } else {
                                spans.forEach { span ->
                                    val xDp = with(density) { (span.startMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (span.durationMs * pxPerMs).toDp() }.coerceAtLeast(36.dp)
                                    val isSelected = selection.kind == SelectionKind.VIDEO_CLIP && selection.itemId == span.clip.id
                                    TimelineVideoClipBlock(
                                        span = span,
                                        widthDp = wDp,
                                        pxPerMs = pxPerMs,
                                        selected = isSelected,
                                        modifier = Modifier.offset(x = xDp),
                                        onSelect = { onSelect(SelectionKind.VIDEO_CLIP, span.clip.id) },
                                        onTrim = { newStart, newEnd, recordUndo ->
                                            onTrimClip(span.clip.id, newStart, newEnd, recordUndo)
                                        },
                                    )
                                }

                                // Transition diamonds between consecutive clips
                                for (i in 0 until spans.lastIndex) {
                                    val left = spans[i]
                                    val seamX = with(density) { (left.endMs * pxPerMs).toDp() } - 12.dp
                                    val hasTransition = left.clip.transitionOut != ClipTransition.NONE
                                    Surface(
                                        onClick = {
                                            onSelect(SelectionKind.VIDEO_CLIP, left.clip.id)
                                            onTapTransition(left.clip.id)
                                        },
                                        shape = KiyoriUiShapes.extraSmall,
                                        color = if (hasTransition) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .offset(x = seamX.coerceAtLeast(0.dp), y = 19.dp)
                                            .size(24.dp)
                                            .border(
                                                1.dp,
                                                MaterialTheme.colorScheme.outlineVariant,
                                                KiyoriUiShapes.extraSmall,
                                            ),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = if (hasTransition) "✦" else "◇",
                                                fontSize = 11.sp,
                                                color = if (hasTransition) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                // Append "+" button at end of main track
                                val endX = with(density) { ((spans.lastOrNull()?.endMs ?: 0L) * pxPerMs).toDp() } + 10.dp
                                Surface(
                                    onClick = onAddMainMedia,
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier
                                        .offset(x = endX, y = 11.dp)
                                        .size(40.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = "追加素材",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Picture-in-Picture Track (V2)
                        if (project.overlayClips.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .width(contentWidthDp)
                                    .height(32.dp),
                            ) {
                                project.overlayClips.forEach { overlay ->
                                    val xDp = with(density) { (overlay.timelineStartMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (overlay.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(44.dp)
                                    val selected = selection.kind == SelectionKind.OVERLAY_CLIP && selection.itemId == overlay.id
                                    OverlayTrackChip(
                                        overlay = overlay,
                                        widthDp = wDp,
                                        selected = selected,
                                        modifier = Modifier.offset(x = xDp),
                                        onClick = { onSelect(SelectionKind.OVERLAY_CLIP, overlay.id) },
                                    )
                                }
                            }
                        }

                        // 4. Text & Subtitle Track (T1)
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(32.dp),
                        ) {
                            if (project.textOverlays.isEmpty()) {
                                Surface(
                                    onClick = onAddText,
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                    modifier = Modifier.width(150.dp).fillMaxHeight(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(Icons.Outlined.TextFields, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("+ 文字 / 字幕", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            } else {
                                project.textOverlays.forEach { textItem ->
                                    val xDp = with(density) { (textItem.timelineStartMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (textItem.durationMs * pxPerMs).toDp() }.coerceAtLeast(44.dp)
                                    val selected = selection.kind == SelectionKind.TEXT_OVERLAY && selection.itemId == textItem.id
                                    TextTrackChip(
                                        item = textItem,
                                        widthDp = wDp,
                                        selected = selected,
                                        modifier = Modifier.offset(x = xDp),
                                        onClick = { onSelect(SelectionKind.TEXT_OVERLAY, textItem.id) },
                                    )
                                }
                            }
                        }

                        // 5. Audio / BGM Waveform Track (A1)
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(40.dp),
                        ) {
                            if (project.audioClips.isEmpty()) {
                                Surface(
                                    onClick = onAddAudio,
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                    modifier = Modifier.width(150.dp).fillMaxHeight(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(Icons.Outlined.Audiotrack, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("+ 背景音乐 / 配音", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            } else {
                                project.audioClips.forEach { audio ->
                                    val xDp = with(density) { (audio.timelineStartMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (audio.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(52.dp)
                                    val selected = selection.kind == SelectionKind.AUDIO_CLIP && selection.itemId == audio.id
                                    AudioTrackWaveformBar(
                                        audio = audio,
                                        widthDp = wDp,
                                        selected = selected,
                                        modifier = Modifier.offset(x = xDp),
                                        onClick = { onSelect(SelectionKind.AUDIO_CLIP, audio.id) },
                                    )
                                }
                            }
                        }
                    }

                    // Fixed Center Playhead Needle (CapCut signature UX!)
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxHeight()
                            .width(2.dp)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 2.dp),
                    ) {
                        Text(
                            text = formatTimecodeMs(playheadMs),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                            ),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineRuler(
    totalMs: Long,
    pxPerSec: Float,
    contentWidthDp: Dp,
    markers: List<TimelineMarker>,
    onMarkerClick: (TimelineMarker) -> Unit,
) {
    val density = LocalDensity.current
    val tickColor = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val totalSeconds = ceil(totalMs / 1000.0).toInt().coerceAtLeast(5)
    val stepSec = when {
        pxPerSec < 36f -> 5
        pxPerSec < 60f -> 2
        else -> 1
    }

    Box(
        modifier = Modifier
            .width(contentWidthDp)
            .height(26.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (s in 0..totalSeconds) {
                val x = s * pxPerSec
                val major = s % stepSec == 0
                val tickH = if (major) 10.dp.toPx() else 5.dp.toPx()
                drawLine(
                    color = tickColor,
                    start = Offset(x, size.height - tickH),
                    end = Offset(x, size.height),
                    strokeWidth = if (major) 1.4f else 1f,
                )
            }
        }

        for (s in 0..totalSeconds step stepSec) {
            val xDp = with(density) { (s * pxPerSec).toDp() }
            Text(
                text = formatTimecodeMs(s * 1000L, includeTenths = false),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
                color = textColor,
                modifier = Modifier.offset(x = xDp + 2.dp, y = 2.dp),
            )
        }

        // Beat / Scene / AI Markers
        markers.forEach { marker ->
            val xDp = with(density) { ((marker.positionMs / 1000f) * pxPerSec).toDp() }
            val color = when (marker.kind) {
                "beat" -> Color(0xFFF59E0B)
                "scene" -> Color(0xFF06B6D4)
                "ai" -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.tertiary
            }
            Box(
                modifier = Modifier
                    .offset(x = (xDp - 5.dp).coerceAtLeast(0.dp), y = 13.dp)
                    .size(10.dp)
                    .clip(KiyoriUiShapes.pill)
                    .background(color)
                    .clickable { onMarkerClick(marker) },
            )
        }
    }
}

@Composable
private fun TimelineVideoClipBlock(
    span: ClipTimelineSpan,
    widthDp: Dp,
    pxPerMs: Float,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onTrim: (newStartMs: Long, newEndMs: Long, recordUndo: Boolean) -> Unit,
) {
    val clip = span.clip
    val thumbCount = (widthDp.value / 48f).roundToInt().coerceIn(1, 10)
    var thumbs by remember(clip.id, clip.sourcePath, clip.trimStartMs, clip.trimEndMs, thumbCount) {
        mutableStateOf<List<Bitmap>>(emptyList())
    }
    LaunchedEffect(clip.id, clip.sourcePath, clip.trimStartMs, clip.trimEndMs, thumbCount) {
        thumbs = MediaPreviewEngine.loadClipThumbnails(clip, frameCount = thumbCount, targetHeightPx = 88)
    }

    var dragStartAccum by remember(clip.id) { mutableFloatStateOf(0f) }
    var dragEndAccum by remember(clip.id) { mutableFloatStateOf(0f) }

    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(if (selected) 2.dp else 1.dp, borderColor, KiyoriUiShapes.small)
            .clickable { onSelect() },
    ) {
        // Filmstrip thumbnails
        if (thumbs.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxSize()) {
                thumbs.forEach { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }

        // Scrim & Clip Metadata Badges
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.22f))
                .padding(horizontal = if (selected) 16.dp else 6.dp, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier.align(Alignment.TopStart),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = clip.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }

            Row(
                modifier = Modifier.align(Alignment.BottomStart),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClipMicroBadge(formatTimecodeMs(clip.timelineDurationMs))
                if (abs(clip.safeSpeed - 1f) > 0.02f) {
                    ClipMicroBadge("${"%.1f".format(clip.safeSpeed)}x")
                }
                if (clip.filterPreset != FilterPreset.NONE) {
                    ClipMicroBadge(clip.filterPreset.badge)
                }
                if (clip.reverse) {
                    ClipMicroBadge("倒放")
                }
                if (clip.muted || clip.audioSeparated) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeOff, null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }

        // Draggable Left & Right Trim Handles when selected!
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(14.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
                    .pointerInput(clip.id, clip.trimStartMs, clip.trimEndMs, pxPerMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragStartAccum = 0f },
                            onDragEnd = {
                                val deltaMs = ((dragStartAccum / pxPerMs) * clip.safeSpeed).toLong()
                                if (abs(deltaMs) >= 40L) {
                                    onTrim(clip.trimStartMs + deltaMs, clip.trimEndMs, true)
                                }
                                dragStartAccum = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragStartAccum += dragAmount
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(2.dp).height(18.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
            }

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(14.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
                    .pointerInput(clip.id, clip.trimStartMs, clip.trimEndMs, pxPerMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragEndAccum = 0f },
                            onDragEnd = {
                                val deltaMs = ((dragEndAccum / pxPerMs) * clip.safeSpeed).toLong()
                                if (abs(deltaMs) >= 40L) {
                                    onTrim(clip.trimStartMs, clip.trimEndMs + deltaMs, true)
                                }
                                dragEndAccum = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragEndAccum += dragAmount
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(2.dp).height(18.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
            }
        }
    }
}

@Composable
private fun ClipMicroBadge(text: String) {
    Surface(
        shape = KiyoriUiShapes.extraSmall,
        color = Color.Black.copy(alpha = 0.56f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontFamily = FontFamily.Monospace),
            color = Color.White,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun OverlayTrackChip(
    overlay: OverlayClip,
    widthDp: Dp,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, KiyoriUiShapes.small) else Modifier),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Layers, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(
                text = overlay.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TextTrackChip(
    item: TextOverlayItem,
    widthDp: Dp,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = if (item.isSubtitle) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, KiyoriUiShapes.small) else Modifier),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (item.isSubtitle) Icons.Outlined.Subtitles else Icons.Outlined.TextFields,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = if (item.isSubtitle) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = item.text,
                style = MaterialTheme.typography.labelSmall,
                color = if (item.isSubtitle) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AudioTrackWaveformBar(
    audio: AudioClip,
    widthDp: Dp,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val barColor = MaterialTheme.colorScheme.primary.copy(alpha = if (audio.muted) 0.25f else 0.72f)
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = bgColor,
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = KiyoriUiShapes.small,
            ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Live RMS Waveform Canvas
            val samples = if (audio.waveform.isNotEmpty()) audio.waveform else remember {
                List(40) { i -> 0.25f + 0.55f * abs(kotlin.math.sin(i * 0.65)).toFloat() }
            }
            Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp)) {
                val count = samples.size.coerceAtLeast(1)
                val stepX = size.width / count.toFloat()
                val barW = (stepX * 0.58f).coerceIn(1.5f, 4.5f)
                val midY = size.height / 2f
                samples.forEachIndexed { idx, amp ->
                    val h = (amp.coerceIn(0.08f, 1f) * size.height * 0.85f)
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(idx * stepX, midY - h / 2f),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (audio.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.Outlined.Audiotrack,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = audio.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (audio.voiceEnhance) {
                    Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(11.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
