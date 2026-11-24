package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PushPin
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineMarker
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineSelection
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * CapCut-grade multi-track timeline with density-independent DP zoom, two-finger pinch-to-zoom,
 * magnetic snapping, sticky mute-original track rail, zero-fight 1:1 center playhead sync,
 * tap-on-ruler seek, real-time interactive V1 trim handles, and draggable/trimmable V2/T1/A1/A2 tracks.
 */
@Composable
internal fun StudioTimelineView(
    project: MediaProject,
    playheadMs: Long,
    isPlaying: Boolean,
    selection: TimelineSelection,
    zoomDpPerSec: Float,
    snapEnabled: Boolean,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit,
    onZoomChange: (Float) -> Unit,
    onFitZoom: (Float) -> Unit,
    onToggleSnap: () -> Unit,
    onToggleMuteMainTrack: () -> Unit,
    onSelect: (SelectionKind, String?) -> Unit,
    onBeginGesture: () -> Unit,
    onCommitGesture: (String) -> Unit,
    onTrimVideoClip: (clipId: String, newStartMs: Long, newEndMs: Long, recordUndo: Boolean) -> Unit,
    onTrimOverlayClip: (overlayId: String, newStartMs: Long, newDurationMs: Long, recordUndo: Boolean) -> Unit,
    onTrimTextOverlay: (textId: String, newStartMs: Long, newEndMs: Long, recordUndo: Boolean) -> Unit,
    onTrimAudioClip: (audioId: String, newTimelineStartMs: Long, newTrimStartMs: Long, newTrimEndMs: Long, recordUndo: Boolean) -> Unit,
    onTapTransition: (clipId: String) -> Unit,
    onAddMainMedia: () -> Unit,
    onAddAudio: () -> Unit,
    onAddText: () -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()

    val spans = remember(project.videoClips) { project.mainTrackSpans() }
    val actualTotalMs = project.totalDurationMs
    val rulerSpanMs = maxOf(actualTotalMs, 5_000L)

    // Density-independent scale: zoomDpPerSec dp per second!
    val pxPerSec = with(density) { zoomDpPerSec.dp.toPx() }.coerceAtLeast(16f)
    val pxPerMs = pxPerSec / 1000f

    val latestTotalMs by rememberUpdatedState(actualTotalMs)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)
    val latestZoomDp by rememberUpdatedState(zoomDpPerSec)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnZoomChange by rememberUpdatedState(onZoomChange)

    // Magnetic snap points: 0, playhead, clip boundaries, markers
    val snapTargetsMs = remember(project.videoClips, project.markers, playheadMs) {
        buildList {
            add(0L)
            add(playheadMs)
            spans.forEach {
                add(it.startMs)
                add(it.endMs)
            }
            project.markers.forEach { add(it.positionMs) }
        }.distinct().sorted()
    }
    fun snapTimeMs(candidateMs: Long, excludeMs: Long? = null): Long {
        if (!snapEnabled) return candidateMs.coerceAtLeast(0L)
        val thresholdMs = (10f / (zoomDpPerSec / 1000f)).toLong().coerceIn(70L, 260L)
        var best = candidateMs
        var bestDist = thresholdMs + 1L
        for (target in snapTargetsMs) {
            if (excludeMs != null && abs(target - excludeMs) < 5L) continue
            val d = abs(candidateMs - target)
            if (d <= thresholdMs && d < bestDist) {
                best = target
                bestDist = d
            }
        }
        return best.coerceAtLeast(0L)
    }

    var syncingProgrammatically by remember { mutableStateOf(false) }
    var activeTrimBadge by remember { mutableStateOf<String?>(null) }

    // Programmatic scroll sync: keep center needle locked to playheadMs during playback, stepping, or zoom
    LaunchedEffect(playheadMs, pxPerMs, isPlaying, actualTotalMs) {
        if (horizontalScroll.isScrollInProgress) return@LaunchedEffect
        val targetPx = (playheadMs * pxPerMs).roundToInt().coerceIn(0, horizontalScroll.maxValue.coerceAtLeast(0))
        if (abs(horizontalScroll.value - targetPx) >= 1) {
            syncingProgrammatically = true
            try {
                horizontalScroll.scrollTo(targetPx)
            } finally {
                syncingProgrammatically = false
            }
        }
    }

    // User drag scroll -> 1:1 playhead scrub (zero feedback loop!)
    LaunchedEffect(horizontalScroll) {
        snapshotFlow { horizontalScroll.value to horizontalScroll.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (scrollPx, inProgress) ->
                if (inProgress && !syncingProgrammatically && latestTotalMs > 0L) {
                    val ms = (scrollPx / latestPxPerMs).toLong().coerceIn(0L, latestTotalMs)
                    latestOnSeek(ms)
                }
            }
    }

    val mainTrackMuted = remember(project.videoClips) {
        val audioCapable = project.videoClips.filter { it.mediaType == MediaAssetType.VIDEO && it.hasAudio && !it.audioSeparated }
        audioCapable.isNotEmpty() && audioCapable.all { it.muted }
    }

    // Pack overlapping texts into clean non-overlapping lanes
    val textLanes = remember(project.textOverlays) { packTextLanes(project.textOverlays) }
    val audioTrack0 = remember(project.audioClips) { project.audioClips.filter { it.trackIndex == 0 } }
    val audioTrack1 = remember(project.audioClips) { project.audioClips.filter { it.trackIndex != 0 } }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewportW = maxWidth
            val halfViewportW = viewportW / 2
            val exactPlayableSpanDp = with(density) { (maxOf(actualTotalMs, 1_000L) * pxPerMs).toDp() }
            val rulerWidthDp = with(density) { (rulerSpanMs * pxPerMs).toDp() }.coerceAtLeast(exactPlayableSpanDp)
            // Total canvas width = halfViewportW + playableSpan + halfViewportW so maxScroll == playableSpanPx!
            val totalScrollableWidthDp = halfViewportW + exactPlayableSpanDp + halfViewportW

            Column(modifier = Modifier.fillMaxSize()) {
                // Top Mini Utility Strip: Track Summary + Snap + Fit + Zoom
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "${project.videoClips.size} 视频 · ${project.audioClips.size} 音频 · ${project.textOverlays.size} 文字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (project.markers.isNotEmpty()) {
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                            ) {
                                Text(
                                    text = "${project.markers.size} 打点",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        // Magnetic Snap Toggle
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSnap()
                            },
                            shape = KiyoriUiShapes.pill,
                            color = if (snapEnabled) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PushPin,
                                    contentDescription = "磁吸对齐",
                                    modifier = Modifier.size(13.dp),
                                    tint = if (snapEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "吸附",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (snapEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        IconButton(
                            onClick = { onFitZoom(viewportW.value) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.FitScreen, contentDescription = "缩放适配全览", modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { onZoomChange(zoomDpPerSec * 0.76f) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "缩小时间轴", modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { onZoomChange(zoomDpPerSec * 1.32f) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "放大时间轴", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Multi-Track Scrollable Workspace + Two-Finger Pinch-to-Zoom
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        val zoomDelta = event.calculateZoom()
                                        if (abs(zoomDelta - 1f) > 0.012f) {
                                            latestOnZoomChange(latestZoomDp * zoomDelta)
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                    if (pressedCount == 0) break
                                }
                            }
                        },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(verticalScroll)
                            .horizontalScroll(horizontalScroll)
                            .width(totalScrollableWidthDp)
                            .padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // 1. Interactive Time Ruler + Beat/Scene Markers
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .padding(start = halfViewportW),
                        ) {
                            TimelineRuler(
                                totalMs = rulerSpanMs,
                                pxPerSec = pxPerSec,
                                rulerWidthDp = rulerWidthDp,
                                markers = project.markers,
                                onTapTime = { ms ->
                                    if (actualTotalMs > 0L) onSeek(ms.coerceIn(0L, actualTotalMs))
                                },
                                onMarkerClick = { onSeek(it.positionMs) },
                            )
                        }

                        // 2. Main Video Track (V1)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(62.dp),
                        ) {
                            // CapCut signature "Mute Original Audio" button positioned immediately left of V1 start!
                            if (spans.isNotEmpty()) {
                                Surface(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleMuteMainTrack()
                                    },
                                    shape = KiyoriUiShapes.small,
                                    color = if (mainTrackMuted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .offset(x = (halfViewportW - 50.dp).coerceAtLeast(4.dp), y = 9.dp)
                                        .size(width = 44.dp, height = 44.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (mainTrackMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                                            contentDescription = if (mainTrackMuted) "开启原声" else "关闭原声",
                                            tint = if (mainTrackMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = if (mainTrackMuted) "已静音" else "原声",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                            color = if (mainTrackMuted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(start = halfViewportW),
                            ) {
                                if (spans.isEmpty()) {
                                    Surface(
                                        onClick = onAddMainMedia,
                                        shape = KiyoriUiShapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.width(184.dp).fillMaxHeight(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                                            Text("添加视频 / 照片", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                } else {
                                    spans.forEach { span ->
                                        val xDp = with(density) { (span.startMs * pxPerMs).toDp() }
                                        val wDp = with(density) { (span.durationMs * pxPerMs).toDp() }.coerceAtLeast(32.dp)
                                        val isSelected = selection.kind == SelectionKind.VIDEO_CLIP && selection.itemId == span.clip.id
                                        TimelineVideoClipBlock(
                                            span = span,
                                            widthDp = wDp,
                                            pxPerMs = pxPerMs,
                                            selected = isSelected,
                                            modifier = Modifier.offset(x = xDp),
                                            onSelect = { onSelect(SelectionKind.VIDEO_CLIP, span.clip.id) },
                                            onBeginGesture = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onBeginGesture()
                                            },
                                            onLiveTrim = { newStart, newEnd, previewTimelineMs ->
                                                onTrimVideoClip(span.clip.id, newStart, newEnd, false)
                                                activeTrimBadge = formatTimecodeMs(((newEnd - newStart) / span.clip.safeSpeed).toLong())
                                                onSeek(previewTimelineMs.coerceIn(0L, maxOf(actualTotalMs, 100L)))
                                            },
                                            onEndGesture = {
                                                activeTrimBadge = null
                                                onCommitGesture("裁剪片段「${span.clip.displayName}」")
                                            },
                                        )
                                    }

                                    // Transition diamonds at exact overlap midpoint between consecutive clips
                                    for (i in 0 until spans.lastIndex) {
                                        val left = spans[i]
                                        val right = spans[i + 1]
                                        val seamCenterMs = (left.endMs + right.startMs) / 2L
                                        val seamX = with(density) { (seamCenterMs * pxPerMs).toDp() } - 12.dp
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

                                    // Trailing "+" button sits inside right halfViewportW area so maxScroll == end of timeline!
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
                        }

                        // 3. Picture-in-Picture Track (V2) — Draggable & Trimmable
                        if (project.overlayClips.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .padding(start = halfViewportW),
                            ) {
                                project.overlayClips.forEach { overlay ->
                                    val xDp = with(density) { (overlay.timelineStartMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (overlay.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(44.dp)
                                    val selected = selection.kind == SelectionKind.OVERLAY_CLIP && selection.itemId == overlay.id
                                    DraggableOverlayTrackBar(
                                        overlay = overlay,
                                        widthDp = wDp,
                                        pxPerMs = pxPerMs,
                                        selected = selected,
                                        modifier = Modifier.offset(x = xDp),
                                        onSelect = { onSelect(SelectionKind.OVERLAY_CLIP, overlay.id) },
                                        onBeginGesture = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onBeginGesture()
                                        },
                                        onLiveUpdate = { startMs, durMs ->
                                            val snappedStart = snapTimeMs(startMs, excludeMs = overlay.timelineStartMs)
                                            onTrimOverlayClip(overlay.id, snappedStart, durMs, false)
                                            activeTrimBadge = "${formatTimecodeMs(snappedStart)} · ${formatTimecodeMs(durMs)}"
                                        },
                                        onEndGesture = {
                                            activeTrimBadge = null
                                            onCommitGesture("调整画中画时间位置")
                                        },
                                    )
                                }
                            }
                        }

                        // 4. Multi-Lane Text & Subtitle Track (T1) — Auto-stacked, Draggable & Trimmable!
                        if (textLanes.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(32.dp)
                                    .padding(start = halfViewportW),
                            ) {
                                Surface(
                                    onClick = onAddText,
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                    modifier = Modifier.width(156.dp).fillMaxHeight(),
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
                            }
                        } else {
                            textLanes.forEach { laneItems ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(32.dp)
                                        .padding(start = halfViewportW),
                                ) {
                                    laneItems.forEach { textItem ->
                                        val xDp = with(density) { (textItem.timelineStartMs * pxPerMs).toDp() }
                                        val wDp = with(density) { (textItem.durationMs * pxPerMs).toDp() }.coerceAtLeast(44.dp)
                                        val selected = selection.kind == SelectionKind.TEXT_OVERLAY && selection.itemId == textItem.id
                                        DraggableTextTrackBar(
                                            item = textItem,
                                            widthDp = wDp,
                                            pxPerMs = pxPerMs,
                                            selected = selected,
                                            modifier = Modifier.offset(x = xDp),
                                            onSelect = { onSelect(SelectionKind.TEXT_OVERLAY, textItem.id) },
                                            onBeginGesture = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onBeginGesture()
                                            },
                                            onLiveUpdate = { sMs, eMs, movedWhole ->
                                                val dur = (eMs - sMs).coerceAtLeast(250L)
                                                val snappedStart = if (movedWhole) snapTimeMs(sMs, excludeMs = textItem.timelineStartMs) else sMs.coerceAtLeast(0L)
                                                val finalEnd = if (movedWhole) snappedStart + dur else eMs.coerceAtLeast(snappedStart + 250L)
                                                onTrimTextOverlay(textItem.id, snappedStart, finalEnd, false)
                                                activeTrimBadge = "${formatTimecodeMs(snappedStart)} - ${formatTimecodeMs(finalEnd)}"
                                            },
                                            onEndGesture = {
                                                activeTrimBadge = null
                                                onCommitGesture("调整文字/字幕区间")
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // 5. Audio Track A1 (BGM)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .padding(start = halfViewportW),
                        ) {
                            if (audioTrack0.isEmpty() && audioTrack1.isEmpty()) {
                                Surface(
                                    onClick = onAddAudio,
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                    modifier = Modifier.width(156.dp).fillMaxHeight(),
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
                                audioTrack0.forEach { audio ->
                                    val xDp = with(density) { (audio.timelineStartMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (audio.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(52.dp)
                                    val selected = selection.kind == SelectionKind.AUDIO_CLIP && selection.itemId == audio.id
                                    DraggableAudioWaveformBar(
                                        audio = audio,
                                        widthDp = wDp,
                                        pxPerMs = pxPerMs,
                                        selected = selected,
                                        modifier = Modifier.offset(x = xDp),
                                        onSelect = { onSelect(SelectionKind.AUDIO_CLIP, audio.id) },
                                        onBeginGesture = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onBeginGesture()
                                        },
                                        onLiveUpdate = { tlStart, trimS, trimE ->
                                            val snappedStart = snapTimeMs(tlStart, excludeMs = audio.timelineStartMs)
                                            onTrimAudioClip(audio.id, snappedStart, trimS, trimE, false)
                                            activeTrimBadge = formatTimecodeMs(snappedStart)
                                        },
                                        onEndGesture = {
                                            activeTrimBadge = null
                                            onCommitGesture("调整音频「${audio.displayName}」区间")
                                        },
                                    )
                                }
                            }
                        }

                        // 6. Audio Track A2 (Voice / Extracted Audio / SFX) when present
                        if (audioTrack1.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .padding(start = halfViewportW),
                            ) {
                                audioTrack1.forEach { audio ->
                                    val xDp = with(density) { (audio.timelineStartMs * pxPerMs).toDp() }
                                    val wDp = with(density) { (audio.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(52.dp)
                                    val selected = selection.kind == SelectionKind.AUDIO_CLIP && selection.itemId == audio.id
                                    DraggableAudioWaveformBar(
                                        audio = audio,
                                        widthDp = wDp,
                                        pxPerMs = pxPerMs,
                                        selected = selected,
                                        isVoiceTrack = true,
                                        modifier = Modifier.offset(x = xDp),
                                        onSelect = { onSelect(SelectionKind.AUDIO_CLIP, audio.id) },
                                        onBeginGesture = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onBeginGesture()
                                        },
                                        onLiveUpdate = { tlStart, trimS, trimE ->
                                            val snappedStart = snapTimeMs(tlStart, excludeMs = audio.timelineStartMs)
                                            onTrimAudioClip(audio.id, snappedStart, trimS, trimE, false)
                                            activeTrimBadge = formatTimecodeMs(snappedStart)
                                        },
                                        onEndGesture = {
                                            activeTrimBadge = null
                                            onCommitGesture("调整配音「${audio.displayName}」区间")
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Fixed Center Playhead Needle with Diamond Top Cap (CapCut signature!)
                    val needleColor = MaterialTheme.colorScheme.primary
                    Canvas(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxHeight()
                            .width(12.dp),
                    ) {
                        val cx = size.width / 2f
                        // Subtle shadow line
                        drawLine(
                            color = Color.Black.copy(alpha = 0.35f),
                            start = Offset(cx + 1f, 8.dp.toPx()),
                            end = Offset(cx + 1f, size.height),
                            strokeWidth = 2.5.dp.toPx(),
                        )
                        // Main precision needle
                        drawLine(
                            color = needleColor,
                            start = Offset(cx, 6.dp.toPx()),
                            end = Offset(cx, size.height),
                            strokeWidth = 2.dp.toPx(),
                        )
                        // Top diamond handle
                        val capR = 5.dp.toPx()
                        val path = Path().apply {
                            moveTo(cx, 0f)
                            lineTo(cx + capR, capR)
                            lineTo(cx, capR * 2f)
                            lineTo(cx - capR, capR)
                            close()
                        }
                        drawPath(path = path, color = needleColor)
                    }

                    // Floating Timecode / Trim Duration Pill (shown dynamically while scrubbing or trimming so ruler stays crystal-clear!)
                    val badgeText = activeTrimBadge ?: if (horizontalScroll.isScrollInProgress) formatTimecodeMs(playheadMs) else null
                    if (badgeText != null) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 4.dp),
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Packs potentially overlapping text/subtitle items into minimal non-overlapping horizontal lanes. */
internal fun packTextLanes(items: List<TextOverlayItem>): List<List<TextOverlayItem>> {
    if (items.isEmpty()) return emptyList()
    val sorted = items.sortedBy { it.timelineStartMs }
    val lanes = mutableListOf<MutableList<TextOverlayItem>>()
    for (item in sorted) {
        val target = lanes.firstOrNull { lane -> lane.last().timelineEndMs <= item.timelineStartMs + 40L }
        if (target != null) {
            target += item
        } else {
            lanes += mutableListOf(item)
        }
    }
    return lanes
}

@Composable
private fun TimelineRuler(
    totalMs: Long,
    pxPerSec: Float,
    rulerWidthDp: Dp,
    markers: List<TimelineMarker>,
    onTapTime: (Long) -> Unit,
    onMarkerClick: (TimelineMarker) -> Unit,
) {
    val density = LocalDensity.current
    val tickColor = MaterialTheme.colorScheme.outlineVariant
    val majorTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val totalSeconds = ceil(totalMs / 1000.0).toInt().coerceAtLeast(5)
    val dpPerSec = with(density) { pxPerSec.toDp().value }
    val stepSec = when {
        dpPerSec < 24f -> 5
        dpPerSec < 48f -> 2
        else -> 1
    }
    val showSubTicks = dpPerSec >= 75f
    val latestPxPerSec by rememberUpdatedState(pxPerSec)

    Box(
        modifier = Modifier
            .width(rulerWidthDp)
            .height(26.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val ms = ((offset.x / latestPxPerSec) * 1000f).toLong().coerceAtLeast(0L)
                    onTapTime(ms)
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (s in 0..totalSeconds) {
                val x = s * pxPerSec
                val major = s % stepSec == 0
                val tickH = if (major) 9.dp.toPx() else 4.5.dp.toPx()
                drawLine(
                    color = if (major) majorTickColor else tickColor,
                    start = Offset(x, size.height - tickH),
                    end = Offset(x, size.height),
                    strokeWidth = if (major) 1.5f else 1f,
                )
                if (showSubTicks && s < totalSeconds) {
                    val halfX = x + pxPerSec * 0.5f
                    drawLine(
                        color = tickColor.copy(alpha = 0.7f),
                        start = Offset(halfX, size.height - 3.dp.toPx()),
                        end = Offset(halfX, size.height),
                        strokeWidth = 1f,
                    )
                }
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
    onBeginGesture: () -> Unit,
    onLiveTrim: (newStartMs: Long, newEndMs: Long, previewTimelineMs: Long) -> Unit,
    onEndGesture: () -> Unit,
) {
    val clip = span.clip
    val thumbCount = (widthDp.value / 46f).roundToInt().coerceIn(1, 12)
    var thumbs by remember(clip.id, clip.sourcePath, thumbCount) {
        mutableStateOf<List<Bitmap>>(emptyList())
    }
    LaunchedEffect(clip.id, clip.sourcePath, clip.trimStartMs / 400L, clip.trimEndMs / 400L, thumbCount) {
        thumbs = MediaPreviewEngine.loadClipThumbnails(clip, frameCount = thumbCount, targetHeightPx = 88)
    }

    val latestClip by rememberUpdatedState(clip)
    val latestSpan by rememberUpdatedState(span)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)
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
                .background(Color.Black.copy(alpha = 0.24f))
                .padding(horizontal = if (selected) 20.dp else 6.dp, vertical = 4.dp),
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
                if (clip.videoFadeInMs > 0L || clip.videoFadeOutMs > 0L) {
                    ClipMicroBadge("淡入出")
                }
                if (clip.muted || clip.audioSeparated) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeOff, null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }

        // CapCut-Style Live Interactive Left & Right Trim Handles (generous 22dp touch target!)
        if (selected) {
            // Left trim handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(22.dp)
                    .fillMaxHeight()
                    .pointerInput(clip.id) {
                        detectHorizontalDragGestures(
                            onDragStart = { onBeginGesture() },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            val c = latestClip
                            val deltaSourceMs = ((dragAmount / latestPxPerMs) * c.safeSpeed).toLong()
                            if (deltaSourceMs != 0L) {
                                val nextStart = (c.trimStartMs + deltaSourceMs).coerceIn(0L, c.trimEndMs - 200L)
                                onLiveTrim(nextStart, c.trimEndMs, latestSpan.startMs)
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .width(15.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(2.5.dp).height(20.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
                }
            }

            // Right trim handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(22.dp)
                    .fillMaxHeight()
                    .pointerInput(clip.id) {
                        detectHorizontalDragGestures(
                            onDragStart = { onBeginGesture() },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            val c = latestClip
                            val deltaSourceMs = ((dragAmount / latestPxPerMs) * c.safeSpeed).toLong()
                            if (deltaSourceMs != 0L) {
                                val maxDur = if (c.mediaType == MediaAssetType.IMAGE) 60_000L else c.sourceDurationMs.coerceAtLeast(300L)
                                val nextEnd = (c.trimEndMs + deltaSourceMs).coerceIn(c.trimStartMs + 200L, maxDur)
                                val newTimelineDur = ((nextEnd - c.trimStartMs) / c.safeSpeed).toLong()
                                onLiveTrim(c.trimStartMs, nextEnd, latestSpan.startMs + newTimelineDur)
                            }
                        }
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .width(15.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(2.5.dp).height(20.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
                }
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
private fun DraggableOverlayTrackBar(
    overlay: OverlayClip,
    widthDp: Dp,
    pxPerMs: Float,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onBeginGesture: () -> Unit,
    onLiveUpdate: (newStartMs: Long, newDurationMs: Long) -> Unit,
    onEndGesture: () -> Unit,
) {
    val latestOverlay by rememberUpdatedState(overlay)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = KiyoriUiShapes.small,
            )
            .clickable { onSelect() }
            .pointerInput(overlay.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        onSelect()
                        onBeginGesture()
                    },
                    onDragEnd = { onEndGesture() },
                    onDragCancel = { onEndGesture() },
                ) { change, dragAmount ->
                    change.consume()
                    val ov = latestOverlay
                    val deltaMs = (dragAmount / latestPxPerMs).toLong()
                    if (deltaMs != 0L) {
                        onLiveUpdate((ov.timelineStartMs + deltaMs).coerceAtLeast(0L), ov.timelineDurationMs)
                    }
                }
            },
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = if (selected) 16.dp else 6.dp),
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

        if (selected) {
            MiniTrimHandle(
                alignment = Alignment.CenterEnd,
                key = "${overlay.id}_end",
                onBegin = onBeginGesture,
                onDragPx = { dx ->
                    val ov = latestOverlay
                    val deltaMs = (dx / latestPxPerMs).toLong()
                    if (deltaMs != 0L) {
                        onLiveUpdate(ov.timelineStartMs, (ov.timelineDurationMs + deltaMs).coerceAtLeast(300L))
                    }
                },
                onEnd = onEndGesture,
            )
        }
    }
}

@Composable
private fun DraggableTextTrackBar(
    item: TextOverlayItem,
    widthDp: Dp,
    pxPerMs: Float,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onBeginGesture: () -> Unit,
    onLiveUpdate: (newStartMs: Long, newEndMs: Long, movedWhole: Boolean) -> Unit,
    onEndGesture: () -> Unit,
) {
    val latestItem by rememberUpdatedState(item)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)
    val bgColor = if (item.isSubtitle) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
    val fgColor = if (item.isSubtitle) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(bgColor)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = KiyoriUiShapes.small,
            )
            .clickable { onSelect() }
            .pointerInput(item.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        onSelect()
                        onBeginGesture()
                    },
                    onDragEnd = { onEndGesture() },
                    onDragCancel = { onEndGesture() },
                ) { change, dragAmount ->
                    change.consume()
                    val t = latestItem
                    val deltaMs = (dragAmount / latestPxPerMs).toLong()
                    if (deltaMs != 0L) {
                        val nextStart = (t.timelineStartMs + deltaMs).coerceAtLeast(0L)
                        onLiveUpdate(nextStart, nextStart + t.durationMs, true)
                    }
                }
            },
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = if (selected) 16.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (item.isSubtitle) Icons.Outlined.Subtitles else Icons.Outlined.TextFields,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = fgColor,
            )
            Text(
                text = item.text,
                style = MaterialTheme.typography.labelSmall,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (selected) {
            MiniTrimHandle(
                alignment = Alignment.CenterStart,
                key = "${item.id}_start",
                onBegin = onBeginGesture,
                onDragPx = { dx ->
                    val t = latestItem
                    val deltaMs = (dx / latestPxPerMs).toLong()
                    if (deltaMs != 0L) {
                        val nextStart = (t.timelineStartMs + deltaMs).coerceIn(0L, t.timelineEndMs - 250L)
                        onLiveUpdate(nextStart, t.timelineEndMs, false)
                    }
                },
                onEnd = onEndGesture,
            )
            MiniTrimHandle(
                alignment = Alignment.CenterEnd,
                key = "${item.id}_end",
                onBegin = onBeginGesture,
                onDragPx = { dx ->
                    val t = latestItem
                    val deltaMs = (dx / latestPxPerMs).toLong()
                    if (deltaMs != 0L) {
                        val nextEnd = (t.timelineEndMs + deltaMs).coerceAtLeast(t.timelineStartMs + 250L)
                        onLiveUpdate(t.timelineStartMs, nextEnd, false)
                    }
                },
                onEnd = onEndGesture,
            )
        }
    }
}

@Composable
private fun DraggableAudioWaveformBar(
    audio: AudioClip,
    widthDp: Dp,
    pxPerMs: Float,
    selected: Boolean,
    isVoiceTrack: Boolean = false,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onBeginGesture: () -> Unit,
    onLiveUpdate: (newTimelineStartMs: Long, newTrimStartMs: Long, newTrimEndMs: Long) -> Unit,
    onEndGesture: () -> Unit,
) {
    val latestAudio by rememberUpdatedState(audio)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)
    val baseAccent = if (isVoiceTrack) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val barColor = baseAccent.copy(alpha = if (audio.muted) 0.22f else 0.75f)
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(bgColor)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = KiyoriUiShapes.small,
            )
            .clickable { onSelect() }
            .pointerInput(audio.id) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        onSelect()
                        onBeginGesture()
                    },
                    onDragEnd = { onEndGesture() },
                    onDragCancel = { onEndGesture() },
                ) { change, dragAmount ->
                    change.consume()
                    val a = latestAudio
                    val deltaMs = (dragAmount / latestPxPerMs).toLong()
                    if (deltaMs != 0L) {
                        onLiveUpdate((a.timelineStartMs + deltaMs).coerceAtLeast(0L), a.trimStartMs, a.trimEndMs)
                    }
                }
            },
    ) {
        // Live RMS Waveform Canvas
        val samples = if (audio.waveform.isNotEmpty()) audio.waveform else remember(audio.id) {
            List(44) { i -> 0.22f + 0.58f * abs(kotlin.math.sin(i * 0.65)).toFloat() }
        }
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = if (selected) 14.dp else 4.dp, vertical = 4.dp)) {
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
                .padding(horizontal = if (selected) 16.dp else 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = when {
                    audio.muted -> Icons.AutoMirrored.Outlined.VolumeOff
                    isVoiceTrack -> Icons.Outlined.Mic
                    else -> Icons.Outlined.Audiotrack
                },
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

        if (selected) {
            MiniTrimHandle(
                alignment = Alignment.CenterStart,
                key = "${audio.id}_start",
                onBegin = onBeginGesture,
                onDragPx = { dx ->
                    val a = latestAudio
                    val deltaTlMs = (dx / latestPxPerMs).toLong()
                    val deltaSrcMs = (deltaTlMs * a.safeSpeed).toLong()
                    if (deltaSrcMs != 0L) {
                        val nextTrimStart = (a.trimStartMs + deltaSrcMs).coerceIn(0L, a.trimEndMs - 250L)
                        val actualTlDelta = ((nextTrimStart - a.trimStartMs) / a.safeSpeed).toLong()
                        onLiveUpdate((a.timelineStartMs + actualTlDelta).coerceAtLeast(0L), nextTrimStart, a.trimEndMs)
                    }
                },
                onEnd = onEndGesture,
            )
            MiniTrimHandle(
                alignment = Alignment.CenterEnd,
                key = "${audio.id}_end",
                onBegin = onBeginGesture,
                onDragPx = { dx ->
                    val a = latestAudio
                    val deltaSrcMs = ((dx / latestPxPerMs) * a.safeSpeed).toLong()
                    if (deltaSrcMs != 0L) {
                        val nextTrimEnd = (a.trimEndMs + deltaSrcMs).coerceIn(a.trimStartMs + 250L, a.sourceDurationMs.coerceAtLeast(300L))
                        onLiveUpdate(a.timelineStartMs, a.trimStartMs, nextTrimEnd)
                    }
                },
                onEnd = onEndGesture,
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MiniTrimHandle(
    alignment: Alignment,
    key: String,
    onBegin: () -> Unit,
    onDragPx: (Float) -> Unit,
    onEnd: () -> Unit,
) {
    val latestDrag by rememberUpdatedState(onDragPx)
    Box(
        modifier = Modifier
            .align(alignment)
            .width(18.dp)
            .fillMaxHeight()
            .pointerInput(key) {
                detectHorizontalDragGestures(
                    onDragStart = { onBegin() },
                    onDragEnd = { onEnd() },
                    onDragCancel = { onEnd() },
                ) { change, dragAmount ->
                    change.consume()
                    latestDrag(dragAmount)
                }
            },
        contentAlignment = alignment,
    ) {
        Box(
            modifier = Modifier
                .width(11.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(2.dp).height(12.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
        }
    }
}
