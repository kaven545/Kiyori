package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.AudioClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipKeyframe
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTimelineSpan
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTransition
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MAX_IMAGE_DURATION_MS
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.StudioTimebase
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineMarker
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineSelection
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TrackId
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Viewport-virtualized multi-track timeline (Stage C upgraded, fixes F27 & F28):
 * - Fixed viewport coordinates: NEVER builds unbounded wide Compose layouts (supports 60-min+ projects smoothly!)
 * - O(viewport) Canvas ruler drawing with TextMeasurer
 * - Fixed sticky track headers (V1/V2/T1/A1/A2) with Lock / Hide / Mute / Solo controls
 * - Raw-accumulated magnetic snap (never sticks!)
 * - True time-proportional clip geometry + real trimmed waveform slicing (no fake sine wave!)
 * - Keyframe diamond indicators + Long-press multi-select + "Jump to playhead" pill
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
    onToggleTrackState: (TrackId, locked: Boolean?, hidden: Boolean?, muted: Boolean?, solo: Boolean?) -> Unit,
    onSelect: (SelectionKind, String?) -> Unit,
    onToggleMultiSelectClip: (String) -> Unit,
    onDeleteMultiSelected: () -> Unit,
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
    val verticalScroll = rememberScrollState()

    val spans = remember(project.videoClips, project.fps) { project.mainTrackSpans() }
    val actualTotalMs = project.totalDurationMs
    val minClipDurMs = remember(project.fps) { StudioTimebase.minClipDurationMs(project.fps) }

    val pxPerSec = with(density) { zoomDpPerSec.dp.toPx() }.coerceAtLeast(12f)
    val pxPerMs = pxPerSec / 1000f

    val latestTotalMs by rememberUpdatedState(actualTotalMs)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)
    val latestZoomDp by rememberUpdatedState(zoomDpPerSec)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnZoomChange by rememberUpdatedState(onZoomChange)

    // Viewport-virtualized horizontal scroll offset in pixels (scrollOffsetPx == playheadMs * pxPerMs when synced)
    var scrollOffsetPx by remember { mutableFloatStateOf(0f) }
    var userDetachedDuringPlay by remember { mutableStateOf(false) }
    var isUserPanning by remember { mutableStateOf(false) }
    var activeTrimBadge by remember { mutableStateOf<String?>(null) }

    // Keep viewport centered on playhead unless user manually panned away during playback
    LaunchedEffect(playheadMs, pxPerMs, isPlaying, userDetachedDuringPlay) {
        if (!isUserPanning && (!isPlaying || !userDetachedDuringPlay)) {
            scrollOffsetPx = (playheadMs * pxPerMs).coerceIn(0f, maxOf(actualTotalMs * pxPerMs, 0f))
        }
    }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) userDetachedDuringPlay = false
    }

    // Magnetic snap points: 0, playhead, clip edges, audio/text/overlay edges, markers, project end
    val snapTargetsMs = remember(project.videoClips, project.overlayClips, project.audioClips, project.textOverlays, project.markers, playheadMs) {
        buildList {
            add(0L)
            add(playheadMs)
            add(actualTotalMs)
            spans.forEach { add(it.startMs); add(it.endMs) }
            project.overlayClips.forEach { add(it.timelineStartMs); add(it.timelineEndMs) }
            project.audioClips.forEach { add(it.timelineStartMs); add(it.timelineEndMs) }
            project.textOverlays.forEach { add(it.timelineStartMs); add(it.timelineEndMs) }
            project.markers.forEach { add(it.positionMs) }
        }.distinct().sorted()
    }

    fun snapTimeMs(rawCandidateMs: Long, excludeMs: Long? = null): Long {
        if (!snapEnabled) return rawCandidateMs.coerceAtLeast(0L)
        val thresholdMs = (10f / (zoomDpPerSec / 1000f)).toLong().coerceIn(55L, 220L)
        var best = rawCandidateMs
        var bestDist = thresholdMs + 1L
        for (target in snapTargetsMs) {
            if (excludeMs != null && abs(target - excludeMs) < 5L) continue
            val d = abs(rawCandidateMs - target)
            if (d <= thresholdMs && d < bestDist) {
                best = target
                bestDist = d
            }
        }
        return best.coerceAtLeast(0L)
    }

    val textLanes = remember(project.textOverlays) { packTextLanes(project.textOverlays) }
    val audioTrack0 = remember(project.audioClips) { project.audioClips.filter { it.trackIndex == 0 } }
    val audioTrack1 = remember(project.audioClips) { project.audioClips.filter { it.trackIndex != 0 } }

    val trackHeaderWidth = 56.dp
    val trackHeaderWidthPx = with(density) { trackHeaderWidth.toPx() }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val totalViewportW = maxWidth
            val trackAreaWPx = (with(density) { totalViewportW.toPx() } - trackHeaderWidthPx).coerceAtLeast(120f)
            val centerXPx = trackAreaWPx / 2f

            // Visible time window for O(viewport) virtualization (fixes F27!)
            val bufferMs = 1_500L
            val visibleStartMs = (((scrollOffsetPx - centerXPx) / pxPerMs).toLong() - bufferMs).coerceAtLeast(0L)
            val visibleEndMs = (((scrollOffsetPx + centerXPx) / pxPerMs).toLong() + bufferMs).coerceAtLeast(5_000L)

            fun timeToScreenXPx(ms: Long): Float = centerXPx + (ms * pxPerMs) - scrollOffsetPx

            Column(modifier = Modifier.fillMaxSize()) {
                // Top Mini Utility Strip: Track Summary + Multi-Select + Jump-to-Playhead + Snap + Fit + Zoom
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (selection.multiClipIds.size > 1) {
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = MaterialTheme.colorScheme.errorContainer,
                                onClick = onDeleteMultiSelected,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, "删除已选片段", modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                                    Text("删除已选 (${selection.multiClipIds.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        } else {
                            Text(
                                text = "${project.videoClips.size} 视频 · ${project.audioClips.size} 音频 · ${project.textOverlays.size} 文字",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (userDetachedDuringPlay) {
                            Surface(
                                onClick = {
                                    userDetachedDuringPlay = false
                                    scrollOffsetPx = playheadMs * pxPerMs
                                },
                                shape = KiyoriUiShapes.pill,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(Icons.Outlined.MyLocation, "回到播放头", modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text("回播放头", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSnap()
                            },
                            shape = KiyoriUiShapes.pill,
                            color = if (snapEnabled) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PushPin,
                                    contentDescription = "磁吸对齐开关",
                                    modifier = Modifier.size(13.dp),
                                    tint = if (snapEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "吸附",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (snapEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(onClick = { onFitZoom(with(density) { trackAreaWPx.toDp().value }) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.FitScreen, contentDescription = "全览适配", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onZoomChange(zoomDpPerSec * 0.76f) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "缩小时间轴", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onZoomChange(zoomDpPerSec * 1.32f) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "放大时间轴", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Main Virtualized Multi-Track Area (Sticky Left Headers + Virtualized Right Tracks)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(verticalScroll)
                            .padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // 1. Virtualized Time Ruler Row
                        Row(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(trackHeaderWidth)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("标尺", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            VirtualizedTimelineRuler(
                                scrollOffsetPx = scrollOffsetPx,
                                centerXPx = centerXPx,
                                pxPerSec = pxPerSec,
                                actualTotalMs = actualTotalMs,
                                markers = project.markers,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onTapTime = { ms -> if (actualTotalMs > 0L) onSeek(ms.coerceIn(0L, actualTotalMs)) },
                                onMarkerClick = { onSeek(it.positionMs) },
                            )
                        }

                        // Pan + Pinch-Zoom gesture wrapper for all track lanes
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        var started = false
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.count { it.pressed }
                                            if (pressed >= 2) {
                                                val zoom = event.calculateZoom()
                                                if (abs(zoom - 1f) > 0.01f) {
                                                    val currentCenterMs = (scrollOffsetPx / latestPxPerMs).coerceAtLeast(0f)
                                                    val nextZoom = (latestZoomDp * zoom).coerceIn(12f, 240f)
                                                    latestOnZoomChange(nextZoom)
                                                    val nextPxPerMs = (with(density) { nextZoom.dp.toPx() }.coerceAtLeast(12f)) / 1000f
                                                    scrollOffsetPx = (currentCenterMs * nextPxPerMs).coerceIn(0f, maxOf(latestTotalMs * nextPxPerMs, 0f))
                                                    event.changes.forEach { it.consume() }
                                                }
                                            } else if (pressed == 1) {
                                                val pan = event.calculatePan()
                                                if (abs(pan.x) > abs(pan.y) && abs(pan.x) > 1.5f) {
                                                    if (!started) {
                                                        started = true
                                                        isUserPanning = true
                                                    }
                                                    val maxPx = maxOf(latestTotalMs * latestPxPerMs, 0f)
                                                    val nextScroll = (scrollOffsetPx - pan.x).coerceIn(0f, maxPx)
                                                    scrollOffsetPx = nextScroll
                                                    if (isPlaying) {
                                                        userDetachedDuringPlay = true
                                                    } else if (latestTotalMs > 0L) {
                                                        latestOnSeek((nextScroll / latestPxPerMs).toLong().coerceIn(0L, latestTotalMs))
                                                    }
                                                    event.changes.forEach { it.consume() }
                                                }
                                            } else {
                                                if (started) isUserPanning = false
                                                break
                                            }
                                        }
                                    }
                                },
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // 2. Main Video Track (V1)
                            val v1State = project.trackState(TrackId.V1)
                            Row(modifier = Modifier.fillMaxWidth().height(64.dp)) {
                                TrackStickyHeader(
                                    label = "V1",
                                    width = trackHeaderWidth,
                                    muted = v1State.muted,
                                    locked = v1State.locked,
                                    hidden = v1State.hidden,
                                    showMute = true,
                                    showVisibility = false,
                                    onToggleMute = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        // 仅切换 V1 轨道静音态（单步撤销且不破坏单个片段的独立静音状态，避免双次切换失步）
                                        onToggleTrackState(TrackId.V1, null, null, !v1State.muted, null)
                                    },
                                    onToggleLock = { onToggleTrackState(TrackId.V1, !v1State.locked, null, null, null) },
                                    onToggleHide = { onToggleTrackState(TrackId.V1, null, !v1State.hidden, null, null) },
                                )
                                Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                    if (spans.isEmpty()) {
                                        val startX = timeToScreenXPx(0L).roundToInt()
                                        Surface(
                                            onClick = onAddMainMedia,
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier.offset { IntOffset(startX, 0) }.width(184.dp).fillMaxHeight(),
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
                                        // Only compose clips inside the visible viewport window! (F27)
                                        spans.filter { it.endMs >= visibleStartMs && it.startMs <= visibleEndMs }.forEach { span ->
                                            val xPx = timeToScreenXPx(span.startMs).roundToInt()
                                            // True time-proportional width (only hairline min 6dp so short clips stay visible without distorting layout)
                                            val wDp = with(density) { (span.durationMs * pxPerMs).toDp() }.coerceAtLeast(6.dp)
                                            val isSelected = (selection.kind == SelectionKind.VIDEO_CLIP && selection.itemId == span.clip.id) ||
                                                (span.clip.id in selection.multiClipIds)
                                            TimelineVideoClipBlock(
                                                span = span,
                                                widthDp = wDp,
                                                pxPerMs = pxPerMs,
                                                minClipDurMs = minClipDurMs,
                                                selected = isSelected,
                                                locked = v1State.locked,
                                                modifier = Modifier.offset { IntOffset(xPx, 0) },
                                                onSelect = { onSelect(SelectionKind.VIDEO_CLIP, span.clip.id) },
                                                onLongPress = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onToggleMultiSelectClip(span.clip.id)
                                                },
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

                                        // Visible transition diamonds
                                        for (i in 0 until spans.lastIndex) {
                                            val left = spans[i]
                                            val right = spans[i + 1]
                                            val seamCenterMs = (left.endMs + right.startMs) / 2L
                                            if (seamCenterMs !in visibleStartMs..visibleEndMs) continue
                                            val seamXPx = (timeToScreenXPx(seamCenterMs) - with(density) { 24.dp.toPx() }).roundToInt()
                                            val hasTransition = left.clip.transitionOut != ClipTransition.NONE
                                            Box(
                                                modifier = Modifier
                                                    .offset { IntOffset(seamXPx, with(density) { 8.dp.roundToPx() }) }
                                                    .size(48.dp)
                                                    .clickable {
                                                        onSelect(SelectionKind.VIDEO_CLIP, left.clip.id)
                                                        onTapTransition(left.clip.id)
                                                    }
                                                    .semantics { contentDescription = "切点转场" },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Surface(
                                                    shape = KiyoriUiShapes.extraSmall,
                                                    color = if (hasTransition) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    modifier = Modifier
                                                        .size(24.dp)
                                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, KiyoriUiShapes.extraSmall),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Text(
                                                            text = if (hasTransition) "✦" else "◇",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (hasTransition) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        // Trailing "+" button
                                        val lastEnd = spans.last().endMs
                                        if (lastEnd in visibleStartMs..visibleEndMs) {
                                            val endXPx = (timeToScreenXPx(lastEnd) + with(density) { 10.dp.toPx() }).roundToInt()
                                            Surface(
                                                onClick = onAddMainMedia,
                                                shape = KiyoriUiShapes.small,
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                modifier = Modifier
                                                    .offset { IntOffset(endXPx, with(density) { 8.dp.roundToPx() }) }
                                                    .size(48.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Icons.Outlined.Add, "追加主轨素材", tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Picture-in-Picture Track (V2)
                            if (project.overlayClips.isNotEmpty()) {
                                val v2State = project.trackState(TrackId.V2)
                                Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                    TrackStickyHeader(
                                        label = "V2",
                                        width = trackHeaderWidth,
                                        muted = v2State.muted,
                                        locked = v2State.locked,
                                        hidden = v2State.hidden,
                                        showMute = false,
                                        showVisibility = true,
                                        onToggleMute = {},
                                        onToggleLock = { onToggleTrackState(TrackId.V2, !v2State.locked, null, null, null) },
                                        onToggleHide = { onToggleTrackState(TrackId.V2, null, !v2State.hidden, null, null) },
                                    )
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                        project.overlayClips
                                            .filter { it.timelineEndMs >= visibleStartMs && it.timelineStartMs <= visibleEndMs }
                                            .forEach { overlay ->
                                                val xPx = timeToScreenXPx(overlay.timelineStartMs).roundToInt()
                                                val wDp = with(density) { (overlay.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(18.dp)
                                                val selected = selection.kind == SelectionKind.OVERLAY_CLIP && selection.itemId == overlay.id
                                                DraggableOverlayTrackBar(
                                                    overlay = overlay,
                                                    widthDp = wDp,
                                                    pxPerMs = pxPerMs,
                                                    selected = selected,
                                                    locked = v2State.locked,
                                                    modifier = Modifier.offset { IntOffset(xPx, 0) },
                                                    onSelect = { onSelect(SelectionKind.OVERLAY_CLIP, overlay.id) },
                                                    onBeginGesture = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onBeginGesture()
                                                    },
                                                    onLiveUpdate = { rawStartMs, durMs ->
                                                        val snappedStart = snapTimeMs(rawStartMs, excludeMs = overlay.timelineStartMs)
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
                            }

                            // 4. Multi-Lane Text & Subtitle Track (T1)
                            val t1State = project.trackState(TrackId.T1)
                            if (textLanes.isEmpty()) {
                                Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                    TrackStickyHeader(
                                        label = "T1",
                                        width = trackHeaderWidth,
                                        muted = false,
                                        locked = t1State.locked,
                                        hidden = t1State.hidden,
                                        showMute = false,
                                        showVisibility = true,
                                        onToggleMute = {},
                                        onToggleLock = { onToggleTrackState(TrackId.T1, !t1State.locked, null, null, null) },
                                        onToggleHide = { onToggleTrackState(TrackId.T1, null, !t1State.hidden, null, null) },
                                    )
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                        val xPx = timeToScreenXPx(0L).roundToInt()
                                        Surface(
                                            onClick = onAddText,
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                            modifier = Modifier.offset { IntOffset(xPx, 0) }.width(156.dp).fillMaxHeight(),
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
                                }
                            } else {
                                textLanes.forEachIndexed { laneIdx, laneItems ->
                                    Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                        TrackStickyHeader(
                                            label = if (laneIdx == 0) "T1" else "T${laneIdx + 1}",
                                            width = trackHeaderWidth,
                                            muted = false,
                                            locked = t1State.locked,
                                            hidden = t1State.hidden,
                                            showMute = false,
                                            showVisibility = laneIdx == 0,
                                            onToggleMute = {},
                                            onToggleLock = { onToggleTrackState(TrackId.T1, !t1State.locked, null, null, null) },
                                            onToggleHide = { onToggleTrackState(TrackId.T1, null, !t1State.hidden, null, null) },
                                        )
                                        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                            laneItems
                                                .filter { it.timelineEndMs >= visibleStartMs && it.timelineStartMs <= visibleEndMs }
                                                .forEach { textItem ->
                                                    val xPx = timeToScreenXPx(textItem.timelineStartMs).roundToInt()
                                                    val wDp = with(density) { (textItem.durationMs * pxPerMs).toDp() }.coerceAtLeast(18.dp)
                                                    val selected = selection.kind == SelectionKind.TEXT_OVERLAY && selection.itemId == textItem.id
                                                    DraggableTextTrackBar(
                                                        item = textItem,
                                                        widthDp = wDp,
                                                        pxPerMs = pxPerMs,
                                                        selected = selected,
                                                        locked = t1State.locked,
                                                        modifier = Modifier.offset { IntOffset(xPx, 0) },
                                                        onSelect = { onSelect(SelectionKind.TEXT_OVERLAY, textItem.id) },
                                                        onBeginGesture = {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onBeginGesture()
                                                        },
                                                        onLiveUpdate = { rawS, rawE, movedWhole ->
                                                            val dur = (rawE - rawS).coerceAtLeast(150L)
                                                            val snappedStart = if (movedWhole) snapTimeMs(rawS, excludeMs = textItem.timelineStartMs) else rawS.coerceAtLeast(0L)
                                                            val finalEnd = if (movedWhole) snappedStart + dur else rawE.coerceAtLeast(snappedStart + 150L)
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
                            }

                            // 5. Audio Track A1 (BGM)
                            val a1State = project.trackState(TrackId.A1)
                            Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                TrackStickyHeader(
                                    label = "A1",
                                    width = trackHeaderWidth,
                                    muted = a1State.muted,
                                    locked = a1State.locked,
                                    hidden = false,
                                    showMute = true,
                                    showVisibility = false,
                                    onToggleMute = { onToggleTrackState(TrackId.A1, null, null, !a1State.muted, null) },
                                    onToggleLock = { onToggleTrackState(TrackId.A1, !a1State.locked, null, null, null) },
                                    onToggleHide = {},
                                )
                                Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                    if (audioTrack0.isEmpty() && audioTrack1.isEmpty()) {
                                        val xPx = timeToScreenXPx(0L).roundToInt()
                                        Surface(
                                            onClick = onAddAudio,
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                            modifier = Modifier.offset { IntOffset(xPx, 0) }.width(156.dp).fillMaxHeight(),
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
                                        audioTrack0
                                            .filter { it.timelineEndMs >= visibleStartMs && it.timelineStartMs <= visibleEndMs }
                                            .forEach { audio ->
                                                val xPx = timeToScreenXPx(audio.timelineStartMs).roundToInt()
                                                val wDp = with(density) { (audio.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(20.dp)
                                                val selected = selection.kind == SelectionKind.AUDIO_CLIP && selection.itemId == audio.id
                                                DraggableAudioWaveformBar(
                                                    audio = audio,
                                                    widthDp = wDp,
                                                    pxPerMs = pxPerMs,
                                                    selected = selected,
                                                    locked = a1State.locked,
                                                    modifier = Modifier.offset { IntOffset(xPx, 0) },
                                                    onSelect = { onSelect(SelectionKind.AUDIO_CLIP, audio.id) },
                                                    onBeginGesture = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onBeginGesture()
                                                    },
                                                    onLiveUpdate = { rawTlStart, trimS, trimE ->
                                                        val snappedStart = snapTimeMs(rawTlStart, excludeMs = audio.timelineStartMs)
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
                            }

                            // 6. Audio Track A2 (Voice / Extracted Audio / SFX)
                            if (audioTrack1.isNotEmpty()) {
                                val a2State = project.trackState(TrackId.A2)
                                Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                    TrackStickyHeader(
                                        label = "A2",
                                        width = trackHeaderWidth,
                                        muted = a2State.muted,
                                        locked = a2State.locked,
                                        hidden = false,
                                        showMute = true,
                                        showVisibility = false,
                                        onToggleMute = { onToggleTrackState(TrackId.A2, null, null, !a2State.muted, null) },
                                        onToggleLock = { onToggleTrackState(TrackId.A2, !a2State.locked, null, null, null) },
                                        onToggleHide = {},
                                    )
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                        audioTrack1
                                            .filter { it.timelineEndMs >= visibleStartMs && it.timelineStartMs <= visibleEndMs }
                                            .forEach { audio ->
                                                val xPx = timeToScreenXPx(audio.timelineStartMs).roundToInt()
                                                val wDp = with(density) { (audio.timelineDurationMs * pxPerMs).toDp() }.coerceAtLeast(20.dp)
                                                val selected = selection.kind == SelectionKind.AUDIO_CLIP && selection.itemId == audio.id
                                                DraggableAudioWaveformBar(
                                                    audio = audio,
                                                    widthDp = wDp,
                                                    pxPerMs = pxPerMs,
                                                    selected = selected,
                                                    locked = a2State.locked,
                                                    isVoiceTrack = true,
                                                    modifier = Modifier.offset { IntOffset(xPx, 0) },
                                                    onSelect = { onSelect(SelectionKind.AUDIO_CLIP, audio.id) },
                                                    onBeginGesture = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onBeginGesture()
                                                    },
                                                    onLiveUpdate = { rawTlStart, trimS, trimE ->
                                                        val snappedStart = snapTimeMs(rawTlStart, excludeMs = audio.timelineStartMs)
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
                        }
                    }

                    // Precision Playhead Needle positioned over the track viewport center (or true playhead X if detached!)
                    val playheadScreenX = trackHeaderWidthPx + timeToScreenXPx(playheadMs)
                    if (playheadScreenX >= trackHeaderWidthPx && playheadScreenX <= trackHeaderWidthPx + trackAreaWPx) {
                        val needleColor = MaterialTheme.colorScheme.primary
                        Canvas(
                            modifier = Modifier
                                .offset { IntOffset((playheadScreenX - with(density) { 6.dp.toPx() }).roundToInt(), 0) }
                                .fillMaxHeight()
                                .width(12.dp),
                        ) {
                            val cx = size.width / 2f
                            drawLine(Color.Black.copy(alpha = 0.35f), Offset(cx + 1f, 8.dp.toPx()), Offset(cx + 1f, size.height), 2.dp.toPx())
                            drawLine(needleColor, Offset(cx, 6.dp.toPx()), Offset(cx, size.height), 2.dp.toPx())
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
                    }

                    // Dynamic Floating Timecode / Trim Duration Pill
                    val badgeText = activeTrimBadge ?: if (isUserPanning) formatTimecodeMs(playheadMs) else null
                    if (badgeText != null) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(start = trackHeaderWidth, top = 4.dp),
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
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

@Composable
private fun TrackStickyHeader(
    label: String,
    width: Dp,
    muted: Boolean,
    locked: Boolean,
    hidden: Boolean,
    showMute: Boolean,
    showVisibility: Boolean,
    onToggleMute: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleHide: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.width(width).fillMaxHeight(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showMute) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .minimumInteractiveComponentSize()
                            .clip(KiyoriUiShapes.extraSmall)
                            .clickable(onClick = onToggleMute)
                            .semantics { contentDescription = "$label ${if (muted) "取消静音" else "静音"}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = null,
                            tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                if (showVisibility) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .minimumInteractiveComponentSize()
                            .clip(KiyoriUiShapes.extraSmall)
                            .clickable(onClick = onToggleHide)
                            .semantics { contentDescription = "$label ${if (hidden) "显示轨道" else "隐藏轨道"}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = if (hidden) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .minimumInteractiveComponentSize()
                        .clip(KiyoriUiShapes.extraSmall)
                        .clickable(onClick = onToggleLock)
                        .semantics { contentDescription = "$label ${if (locked) "解锁轨道" else "锁定轨道"}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                        contentDescription = null,
                        tint = if (locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(13.dp),
                    )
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

/** O(viewport width) Canvas time ruler that scales to 60-minute+ projects with zero layout blowup (F27). */
@Composable
private fun VirtualizedTimelineRuler(
    scrollOffsetPx: Float,
    centerXPx: Float,
    pxPerSec: Float,
    actualTotalMs: Long,
    markers: List<TimelineMarker>,
    modifier: Modifier = Modifier,
    onTapTime: (Long) -> Unit,
    onMarkerClick: (TimelineMarker) -> Unit,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val tickColor = MaterialTheme.colorScheme.outlineVariant
    val majorTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary

    val dpPerSec = with(density) { pxPerSec.toDp().value }
    val stepSec = when {
        dpPerSec < 18f -> 10
        dpPerSec < 32f -> 5
        dpPerSec < 54f -> 2
        else -> 1
    }
    val showSubTicks = dpPerSec >= 75f
    val latestScroll by rememberUpdatedState(scrollOffsetPx)
    val latestCenter by rememberUpdatedState(centerXPx)
    val latestPxPerSec by rememberUpdatedState(pxPerSec)
    val latestMarkers by rememberUpdatedState(markers)

    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val labelStyle = remember(textColor, baseLabelStyle) {
        baseLabelStyle.copy(color = textColor, fontFamily = FontFamily.Monospace)
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val tappedMs = (((offset.x - latestCenter + latestScroll) / latestPxPerSec) * 1000f).toLong().coerceAtLeast(0L)
                    // Check if tap landed on a marker first
                    val hitMarker = latestMarkers.firstOrNull { m ->
                        val mx = latestCenter + (m.positionMs / 1000f) * latestPxPerSec - latestScroll
                        abs(mx - offset.x) <= 14.dp.toPx()
                    }
                    if (hitMarker != null) onMarkerClick(hitMarker) else onTapTime(tappedMs)
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minSec = floor(((scrollOffsetPx - centerXPx) / pxPerSec).toDouble()).toInt().coerceAtLeast(0)
            val maxDisplaySec = maxOf(ceil(actualTotalMs / 1000.0).toInt() + 2, 10)
            val maxSec = ceil(((scrollOffsetPx + size.width - centerXPx) / pxPerSec).toDouble()).toInt().coerceAtMost(maxDisplaySec)

            for (s in minSec..maxSec) {
                val x = centerXPx + s * pxPerSec - scrollOffsetPx
                if (x < -40f || x > size.width + 40f) continue
                val major = s % stepSec == 0
                val tickH = if (major) 9.dp.toPx() else 4.5.dp.toPx()
                drawLine(
                    color = if (major) majorTickColor else tickColor,
                    start = Offset(x, size.height - tickH),
                    end = Offset(x, size.height),
                    strokeWidth = if (major) 1.5f else 1f,
                )
                if (major) {
                    val label = formatTimecodeMs(s * 1000L, includeTenths = false)
                    drawText(
                        textMeasurer = textMeasurer,
                        text = label,
                        topLeft = Offset(x + 2.dp.toPx(), 1.dp.toPx()),
                        style = labelStyle,
                    )
                }
                if (showSubTicks && s < maxSec) {
                    val halfX = x + pxPerSec * 0.5f
                    drawLine(
                        color = tickColor.copy(alpha = 0.65f),
                        start = Offset(halfX, size.height - 3.dp.toPx()),
                        end = Offset(halfX, size.height),
                        strokeWidth = 1f,
                    )
                }
            }

            // Visible Beat / Scene / AI Markers
            markers.forEach { marker ->
                val mx = centerXPx + (marker.positionMs / 1000f) * pxPerSec - scrollOffsetPx
                if (mx in -10f..(size.width + 10f)) {
                    val color = when (marker.kind) {
                        "beat" -> Color(0xFFF59E0B)
                        "scene" -> Color(0xFF06B6D4)
                        "ai" -> primaryColor
                        else -> tertiaryColor
                    }
                    drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(mx, size.height - 8.dp.toPx()))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineVideoClipBlock(
    span: ClipTimelineSpan,
    widthDp: Dp,
    pxPerMs: Float,
    minClipDurMs: Long,
    selected: Boolean,
    locked: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onLongPress: () -> Unit,
    onBeginGesture: () -> Unit,
    onLiveTrim: (newStartMs: Long, newEndMs: Long, previewTimelineMs: Long) -> Unit,
    onEndGesture: () -> Unit,
) {
    val clip = span.clip
    val thumbCount = (widthDp.value / 48f).roundToInt().coerceIn(1, 10)
    var thumbs by remember(clip.id, clip.sourcePath, thumbCount) {
        mutableStateOf<List<Bitmap>>(emptyList())
    }
    LaunchedEffect(clip.id, clip.sourcePath, clip.trimStartMs / 400L, clip.trimEndMs / 400L, clip.reverse, thumbCount) {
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
            .combinedClickable(onClick = onSelect, onLongClick = onLongPress),
    ) {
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

        // Scrim & Badges
        if (widthDp >= 34.dp) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
                    .padding(horizontal = if (selected) 18.dp else 5.dp, vertical = 4.dp),
            ) {
                Text(
                    text = clip.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Row(
                    modifier = Modifier.align(Alignment.BottomStart),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ClipMicroBadge(formatTimecodeMs(clip.timelineDurationMs))
                    if (clip.hasSpeedCurve) {
                        ClipMicroBadge("曲线")
                    } else if (abs(clip.safeSpeed - 1f) > 0.02f) {
                        ClipMicroBadge("${"%.1f".format(clip.safeSpeed)}x")
                    }
                    if (clip.filterPreset != FilterPreset.NONE) ClipMicroBadge(clip.filterPreset.badge)
                    if (clip.reverse) ClipMicroBadge("倒放")
                    if (clip.muted || clip.audioSeparated) {
                        Icon(Icons.AutoMirrored.Outlined.VolumeOff, null, tint = Color.White, modifier = Modifier.size(11.dp))
                    }
                }
            }
        }

        // Keyframe diamonds along bottom edge
        if (clip.keyframes.isNotEmpty()) {
            KeyframeDiamondsOverlay(keyframes = clip.keyframes, totalDurationMs = clip.timelineDurationMs)
        }

        // Left & Right Interactive Trim Handles (raw accumulated delta so zero jitter!)
        if (selected && !locked && widthDp >= 28.dp) {
            var leftRawStart by remember(clip.id) { mutableLongStateOf(0L) }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(22.dp)
                    .fillMaxHeight()
                    .pointerInput(clip.id) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                leftRawStart = latestClip.trimStartMs
                                onBeginGesture()
                            },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            val c = latestClip
                            val deltaSourceMs = ((dragAmount / latestPxPerMs) * c.safeSpeed).toLong()
                            leftRawStart += deltaSourceMs
                            val nextStart = leftRawStart.coerceIn(0L, (c.trimEndMs - minClipDurMs).coerceAtLeast(0L))
                            onLiveTrim(nextStart, c.trimEndMs, latestSpan.startMs)
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.width(14.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(2.5.dp).height(20.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
                }
            }

            var rightRawEnd by remember(clip.id) { mutableLongStateOf(0L) }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(22.dp)
                    .fillMaxHeight()
                    .pointerInput(clip.id) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                rightRawEnd = latestClip.trimEndMs
                                onBeginGesture()
                            },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            val c = latestClip
                            val deltaSourceMs = ((dragAmount / latestPxPerMs) * c.safeSpeed).toLong()
                            rightRawEnd += deltaSourceMs
                            val maxDur = if (c.mediaType == MediaAssetType.IMAGE) MAX_IMAGE_DURATION_MS else c.sourceDurationMs.coerceAtLeast(minClipDurMs)
                            val nextEnd = rightRawEnd.coerceIn(c.trimStartMs + minClipDurMs, maxDur)
                            val newTimelineDur = ((nextEnd - c.trimStartMs) / c.safeSpeed).toLong()
                            onLiveTrim(c.trimStartMs, nextEnd, latestSpan.startMs + newTimelineDur)
                        }
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(Modifier.width(14.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(2.5.dp).height(20.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
                }
            }
        }
    }
}

@Composable
private fun KeyframeDiamondsOverlay(
    keyframes: List<ClipKeyframe>,
    totalDurationMs: Long,
) {
    val dur = totalDurationMs.coerceAtLeast(1L).toFloat()
    Canvas(modifier = Modifier.fillMaxSize()) {
        val y = size.height - 6.dp.toPx()
        val r = 3.5.dp.toPx()
        keyframes.map { it.timeOffsetMs }.distinct().forEach { offsetMs ->
            val x = ((offsetMs / dur).coerceIn(0f, 1f)) * size.width
            val path = Path().apply {
                moveTo(x, y - r)
                lineTo(x + r, y)
                lineTo(x, y + r)
                lineTo(x - r, y)
                close()
            }
            drawPath(path, Color(0xFFFBBF24))
        }
    }
}

@Composable
private fun ClipMicroBadge(text: String) {
    Surface(shape = KiyoriUiShapes.extraSmall, color = Color.Black.copy(alpha = 0.56f)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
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
    locked: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onBeginGesture: () -> Unit,
    onLiveUpdate: (newStartMs: Long, newDurationMs: Long) -> Unit,
    onEndGesture: () -> Unit,
) {
    val latestOverlay by rememberUpdatedState(overlay)
    val latestPxPerMs by rememberUpdatedState(pxPerMs)
    var rawAccumStartMs by remember(overlay.id) { mutableLongStateOf(overlay.timelineStartMs) }

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, KiyoriUiShapes.small)
            .clickable { onSelect() }
            .then(
                if (!locked) {
                    Modifier.pointerInput(overlay.id) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                onSelect()
                                rawAccumStartMs = latestOverlay.timelineStartMs
                                onBeginGesture()
                            },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            rawAccumStartMs += (dragAmount / latestPxPerMs).toLong()
                            onLiveUpdate(rawAccumStartMs.coerceAtLeast(0L), latestOverlay.timelineDurationMs)
                        }
                    }
                } else Modifier,
            ),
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

        if (overlay.keyframes.isNotEmpty()) {
            KeyframeDiamondsOverlay(overlay.keyframes, overlay.timelineDurationMs)
        }

        if (selected && !locked && widthDp >= 28.dp) {
            var rawDurMs by remember(overlay.id) { mutableLongStateOf(overlay.timelineDurationMs) }
            MiniTrimHandle(
                alignment = Alignment.CenterEnd,
                key = "${overlay.id}_end",
                onBegin = {
                    rawDurMs = latestOverlay.timelineDurationMs
                    onBeginGesture()
                },
                onDragPx = { dx ->
                    rawDurMs += (dx / latestPxPerMs).toLong()
                    onLiveUpdate(latestOverlay.timelineStartMs, rawDurMs.coerceAtLeast(150L))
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
    locked: Boolean,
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
    var rawAccumStartMs by remember(item.id) { mutableLongStateOf(item.timelineStartMs) }

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(bgColor)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, KiyoriUiShapes.small)
            .clickable { onSelect() }
            .then(
                if (!locked) {
                    Modifier.pointerInput(item.id) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                onSelect()
                                rawAccumStartMs = latestItem.timelineStartMs
                                onBeginGesture()
                            },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            rawAccumStartMs += (dragAmount / latestPxPerMs).toLong()
                            val nextStart = rawAccumStartMs.coerceAtLeast(0L)
                            onLiveUpdate(nextStart, nextStart + latestItem.durationMs, true)
                        }
                    }
                } else Modifier,
            ),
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

        if (selected && !locked && widthDp >= 28.dp) {
            var rawStart by remember(item.id) { mutableLongStateOf(item.timelineStartMs) }
            var rawEnd by remember(item.id) { mutableLongStateOf(item.timelineEndMs) }
            MiniTrimHandle(
                alignment = Alignment.CenterStart,
                key = "${item.id}_start",
                onBegin = { rawStart = latestItem.timelineStartMs; onBeginGesture() },
                onDragPx = { dx ->
                    rawStart += (dx / latestPxPerMs).toLong()
                    val t = latestItem
                    onLiveUpdate(rawStart.coerceIn(0L, t.timelineEndMs - 150L), t.timelineEndMs, false)
                },
                onEnd = onEndGesture,
            )
            MiniTrimHandle(
                alignment = Alignment.CenterEnd,
                key = "${item.id}_end",
                onBegin = { rawEnd = latestItem.timelineEndMs; onBeginGesture() },
                onDragPx = { dx ->
                    rawEnd += (dx / latestPxPerMs).toLong()
                    val t = latestItem
                    onLiveUpdate(t.timelineStartMs, rawEnd.coerceAtLeast(t.timelineStartMs + 150L), false)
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
    locked: Boolean,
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
    val barColor = baseAccent.copy(alpha = if (audio.muted) 0.22f else 0.78f)
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHighest
    var rawAccumStartMs by remember(audio.id) { mutableLongStateOf(audio.timelineStartMs) }

    // Slice real waveform to active trim range (fixes F23 & F27: NO fake sine wave!)
    val trimmedWaveform = remember(audio.waveform, audio.trimStartMs, audio.trimEndMs, audio.sourceDurationMs, audio.reverse) {
        if (audio.waveform.isEmpty()) emptyList()
        else {
            val total = audio.sourceDurationMs.coerceAtLeast(1L).toFloat()
            val startIdx = ((audio.trimStartMs / total) * audio.waveform.size).toInt().coerceIn(0, audio.waveform.lastIndex)
            val endIdx = ((audio.trimEndMs / total) * audio.waveform.size).toInt().coerceIn(startIdx + 1, audio.waveform.size)
            val slice = audio.waveform.subList(startIdx, endIdx)
            if (audio.reverse) slice.reversed() else slice
        }
    }

    Box(
        modifier = modifier
            .width(widthDp)
            .fillMaxHeight()
            .clip(KiyoriUiShapes.small)
            .background(bgColor)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, KiyoriUiShapes.small)
            .clickable { onSelect() }
            .then(
                if (!locked) {
                    Modifier.pointerInput(audio.id) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                onSelect()
                                rawAccumStartMs = latestAudio.timelineStartMs
                                onBeginGesture()
                            },
                            onDragEnd = { onEndGesture() },
                            onDragCancel = { onEndGesture() },
                        ) { change, dragAmount ->
                            change.consume()
                            rawAccumStartMs += (dragAmount / latestPxPerMs).toLong()
                            onLiveUpdate(rawAccumStartMs.coerceAtLeast(0L), latestAudio.trimStartMs, latestAudio.trimEndMs)
                        }
                    }
                } else Modifier,
            ),
    ) {
        if (trimmedWaveform.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = if (selected) 14.dp else 4.dp, vertical = 4.dp)) {
                val count = trimmedWaveform.size.coerceAtLeast(1)
                val stepX = size.width / count.toFloat()
                val barW = (stepX * 0.58f).coerceIn(1.2f, 4.5f)
                val midY = size.height / 2f
                trimmedWaveform.forEachIndexed { idx, amp ->
                    val h = (amp.coerceIn(0.01f, 1f) * size.height * 0.85f).coerceAtLeast(1.5f)
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(idx * stepX, midY - h / 2f),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                }
            }
        } else {
            // Honest neutral center baseline while waveform is loading/unavailable (never misleading sine wave!)
            Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                val midY = size.height / 2f
                drawLine(barColor.copy(alpha = 0.35f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.5.dp.toPx())
            }
        }

        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = if (selected) 16.dp else 6.dp, vertical = 2.dp),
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
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (audio.duckingEnabled) {
                ClipMicroBadge("闪避")
            }
            if (audio.voiceEnhance) {
                Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(11.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }

        if (audio.keyframes.isNotEmpty()) {
            KeyframeDiamondsOverlay(audio.keyframes, audio.timelineDurationMs)
        }

        if (selected && !locked && widthDp >= 28.dp) {
            var rawTrimStart by remember(audio.id) { mutableLongStateOf(audio.trimStartMs) }
            var rawTrimEnd by remember(audio.id) { mutableLongStateOf(audio.trimEndMs) }
            MiniTrimHandle(
                alignment = Alignment.CenterStart,
                key = "${audio.id}_start",
                onBegin = { rawTrimStart = latestAudio.trimStartMs; onBeginGesture() },
                onDragPx = { dx ->
                    val a = latestAudio
                    val deltaSrc = ((dx / latestPxPerMs) * a.safeSpeed).toLong()
                    rawTrimStart += deltaSrc
                    val nextTrimStart = rawTrimStart.coerceIn(0L, a.trimEndMs - 150L)
                    val actualTlDelta = ((nextTrimStart - a.trimStartMs) / a.safeSpeed).toLong()
                    onLiveUpdate((a.timelineStartMs + actualTlDelta).coerceAtLeast(0L), nextTrimStart, a.trimEndMs)
                },
                onEnd = onEndGesture,
            )
            MiniTrimHandle(
                alignment = Alignment.CenterEnd,
                key = "${audio.id}_end",
                onBegin = { rawTrimEnd = latestAudio.trimEndMs; onBeginGesture() },
                onDragPx = { dx ->
                    val a = latestAudio
                    rawTrimEnd += ((dx / latestPxPerMs) * a.safeSpeed).toLong()
                    val nextTrimEnd = rawTrimEnd.coerceIn(a.trimStartMs + 150L, a.sourceDurationMs.coerceAtLeast(200L))
                    onLiveUpdate(a.timelineStartMs, a.trimStartMs, nextTrimEnd)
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
            modifier = Modifier.width(11.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(2.dp).height(12.dp).background(MaterialTheme.colorScheme.onPrimary, KiyoriUiShapes.pill))
        }
    }
}
