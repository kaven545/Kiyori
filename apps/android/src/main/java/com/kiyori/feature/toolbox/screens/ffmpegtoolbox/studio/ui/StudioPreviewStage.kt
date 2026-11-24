package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CanvasAspectRatio
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineSelection
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Real-time WYSIWYG Preview Monitor powered by Media3 ExoPlayer + Compose live overlays.
 * Supports multi-clip playback, synced BGM audio, real-time color grading & filters,
 * aspect ratio framing, blurred backdrop fill, draggable PiP and text/subtitle overlays.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun StudioPreviewStage(
    project: MediaProject,
    playheadMs: Long,
    isPlaying: Boolean,
    selection: TimelineSelection,
    isFullscreen: Boolean,
    modifier: Modifier = Modifier,
    onPlayheadTick: (Long) -> Unit,
    onPlaybackEnded: () -> Unit,
    onSelectText: (String) -> Unit,
    onMoveText: (String, Float, Float) -> Unit,
    onSelectOverlay: (String) -> Unit,
    onMoveOverlay: (String, Float, Float) -> Unit,
    onTapEmptyCanvas: () -> Unit,
    onImportMedia: () -> Unit,
    onCaptureCover: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val context = LocalContext.current
    val activeFrame = remember(project, playheadMs) { project.resolveVideoAt(playheadMs) }
    val activeClip = activeFrame?.span?.clip

    // Primary video ExoPlayer
    val videoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    // Secondary BGM / audio track ExoPlayer
    val audioPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    var loadedVideoPath by remember { mutableStateOf<String?>(null) }
    var loadedAudioPath by remember { mutableStateOf<String?>(null) }

    DisposableEffect(videoPlayer, audioPlayer) {
        onDispose {
            runCatching { videoPlayer.release() }
            runCatching { audioPlayer.release() }
        }
    }

    // Sync video ExoPlayer to current video clip & source position
    LaunchedEffect(activeClip?.id, activeClip?.sourcePath, activeClip?.mediaType) {
        if (activeClip != null && activeClip.mediaType == MediaAssetType.VIDEO && File(activeClip.sourcePath).isFile) {
            if (loadedVideoPath != activeClip.sourcePath) {
                loadedVideoPath = activeClip.sourcePath
                videoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(activeClip.sourcePath))))
                videoPlayer.prepare()
            }
            videoPlayer.seekTo(activeFrame.sourcePositionMs.coerceAtLeast(0L))
        } else {
            videoPlayer.pause()
        }
    }

    // Sync speed, mute, volume & play state
    LaunchedEffect(
        isPlaying,
        activeClip?.id,
        activeClip?.safeSpeed,
        activeClip?.effectiveAudioActive,
        activeClip?.volume,
        activeClip?.reverse,
    ) {
        if (activeClip != null && activeClip.mediaType == MediaAssetType.VIDEO) {
            videoPlayer.playbackParameters = PlaybackParameters(activeClip.safeSpeed)
            videoPlayer.volume = if (activeClip.effectiveAudioActive) activeClip.volume.coerceIn(0f, 1f) else 0f
            videoPlayer.playWhenReady = isPlaying && !activeClip.reverse
        } else {
            videoPlayer.playWhenReady = false
        }
    }

    // Seek video when user scrubs while paused or jumps > 280ms
    LaunchedEffect(playheadMs, isPlaying) {
        val frame = activeFrame ?: return@LaunchedEffect
        if (frame.span.clip.mediaType == MediaAssetType.VIDEO) {
            val diff = abs(videoPlayer.currentPosition - frame.sourcePositionMs)
            if (!isPlaying || diff > 280L) {
                videoPlayer.seekTo(frame.sourcePositionMs.coerceAtLeast(0L))
            }
        }
    }

    // Sync BGM / audio track ExoPlayer
    val activeAudio = remember(project.audioClips, playheadMs) {
        project.audioClips.firstOrNull { !it.muted && playheadMs in it.timelineStartMs until it.timelineEndMs }
    }
    LaunchedEffect(activeAudio?.id, activeAudio?.sourcePath, isPlaying) {
        if (activeAudio != null && File(activeAudio.sourcePath).isFile) {
            if (loadedAudioPath != activeAudio.sourcePath) {
                loadedAudioPath = activeAudio.sourcePath
                audioPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(activeAudio.sourcePath))))
                audioPlayer.prepare()
            }
            val expectedSrc = activeAudio.trimStartMs + ((playheadMs - activeAudio.timelineStartMs) * activeAudio.safeSpeed).toLong()
            if (abs(audioPlayer.currentPosition - expectedSrc) > 280L || !isPlaying) {
                audioPlayer.seekTo(expectedSrc.coerceAtLeast(0L))
            }
            audioPlayer.playbackParameters = PlaybackParameters(activeAudio.safeSpeed)
            audioPlayer.volume = activeAudio.volume.coerceIn(0f, 1f)
            audioPlayer.playWhenReady = isPlaying
        } else {
            audioPlayer.playWhenReady = false
        }
    }

    // Master 30fps timeline playback clock
    LaunchedEffect(isPlaying, project.totalDurationMs) {
        if (!isPlaying) return@LaunchedEffect
        val total = project.totalDurationMs
        if (total <= 0L) {
            onPlaybackEnded()
            return@LaunchedEffect
        }
        var lastWallMs = System.currentTimeMillis()
        var currentMs = playheadMs
        while (isActive && isPlaying) {
            delay(33L)
            val now = System.currentTimeMillis()
            val delta = (now - lastWallMs).coerceIn(1L, 120L)
            lastWallMs = now
            currentMs += delta
            if (currentMs >= total) {
                onPlayheadTick(total)
                onPlaybackEnded()
                break
            } else {
                onPlayheadTick(currentMs)
            }
        }
    }

    // Compute aspect ratio for preview frame
    val targetRatio = remember(project.canvasAspect, project.videoClips.firstOrNull()?.width, project.videoClips.firstOrNull()?.height) {
        when (project.canvasAspect) {
            CanvasAspectRatio.ORIGINAL -> {
                val c = project.videoClips.firstOrNull()
                if (c != null && c.width > 0 && c.height > 0) {
                    (c.width.toFloat() / c.height.toFloat()).coerceIn(0.45f, 2.5f)
                } else {
                    16f / 9f
                }
            }
            else -> project.canvasAspect.ratioWidth.toFloat() / project.canvasAspect.ratioHeight.toFloat()
        }
    }

    // Neutral dark monitoring stage ensures accurate color perception in both Light and Dark Material themes
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0E1015))
            .pointerInput(Unit) {
                detectTapGestures { onTapEmptyCanvas() }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (project.videoClips.isEmpty() && project.audioClips.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AddPhotoAlternate,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(36.dp),
                )
                Text(
                    text = "导入视频、照片或音频开始剪辑",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
                FilledTonalButton(onClick = onImportMedia, shape = KiyoriUiShapes.control) {
                    Text("选择本地素材")
                }
            }
        } else {
            // Aspect-ratio locked preview canvas
            BoxWithConstraints(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .aspectRatio(targetRatio, matchHeightConstraintsFirst = true)
                    .clip(KiyoriUiShapes.small)
                    .background(Color(project.canvasBackgroundColor))
                    .clipToBounds(),
            ) {
                val canvasW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val canvasH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val density = LocalDensity.current

                if (activeClip != null) {
                    val colorMatrix = remember(activeClip.colorGrade, activeClip.filterPreset, activeClip.filterIntensity) {
                        MediaPreviewEngine.buildPreviewColorMatrix(
                            grade = activeClip.colorGrade,
                            preset = activeClip.filterPreset,
                            intensity = activeClip.filterIntensity,
                        )
                    }
                    val transform = activeClip.transform.normalized()

                    // Optional blurred background fill
                    if (project.canvasBlurBackground) {
                        AsyncImage(
                            model = File(activeClip.sourcePath),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .blur(20.dp)
                                .alpha(0.65f),
                        )
                    }

                    // Main video or image surface with live transform
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = transform.rotationDegrees.toFloat()
                                scaleX = transform.scale * (if (transform.flipHorizontal) -1f else 1f)
                                scaleY = transform.scale * (if (transform.flipVertical) -1f else 1f)
                                translationX = transform.offsetX * canvasW
                                translationY = transform.offsetY * canvasH
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activeClip.mediaType == MediaAssetType.IMAGE) {
                            AsyncImage(
                                model = File(activeClip.sourcePath),
                                contentDescription = activeClip.displayName,
                                contentScale = ContentScale.Fit,
                                colorFilter = ColorFilter.colorMatrix(colorMatrix),
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                        player = videoPlayer
                                    }
                                },
                                update = { view ->
                                    if (view.player !== videoPlayer) view.player = videoPlayer
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            // Subtle tint approximation overlay for live video filter/color preview
                            LiveVideoFilterTintOverlay(
                                filterPreset = activeClip.filterPreset,
                                intensity = activeClip.filterIntensity,
                                grade = activeClip.colorGrade,
                            )
                        }
                    }

                    // Vignette radial overlay
                    val effectiveVignette = maxOf(
                        activeClip.colorGrade.vignette,
                        when (activeClip.filterPreset) {
                            com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.CINEMATIC -> 0.35f * activeClip.filterIntensity
                            com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.VINTAGE_FILM -> 0.42f * activeClip.filterIntensity
                            com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.BW_NOIR -> 0.35f * activeClip.filterIntensity
                            com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.MOODY_DARK -> 0.50f * activeClip.filterIntensity
                            else -> 0f
                        },
                    )
                    if (effectiveVignette > 0.02f) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = (effectiveVignette * 0.72f).coerceIn(0f, 0.8f))),
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    radius = size.maxDimension * 0.72f,
                                ),
                            )
                        }
                    }
                }

                // Active Picture-in-Picture Overlays
                val visibleOverlays = remember(project.overlayClips, playheadMs) {
                    project.overlayClips.filter { playheadMs in it.timelineStartMs..it.timelineEndMs }
                }
                visibleOverlays.forEach { overlay ->
                    DraggablePipOverlay(
                        overlay = overlay,
                        canvasW = canvasW,
                        canvasH = canvasH,
                        selected = selection.kind == SelectionKind.OVERLAY_CLIP && selection.itemId == overlay.id,
                        onSelect = { onSelectOverlay(overlay.id) },
                        onMove = { nx, ny -> onMoveOverlay(overlay.id, nx, ny) },
                    )
                }

                // Active Text / Subtitle Overlays (WYSIWYG draggable!)
                val visibleTexts = remember(project.textOverlays, playheadMs) {
                    project.textOverlays.filter { playheadMs in it.timelineStartMs..it.timelineEndMs }
                }
                visibleTexts.forEach { item ->
                    DraggableTextOverlay(
                        item = item,
                        playheadMs = playheadMs,
                        canvasW = canvasW,
                        canvasH = canvasH,
                        density = density,
                        selected = selection.kind == SelectionKind.TEXT_OVERLAY && selection.itemId == item.id,
                        onSelect = { onSelectText(item.id) },
                        onMove = { nx, ny -> onMoveText(item.id, nx, ny) },
                    )
                }
            }
        }

        // Top-right preview stage micro-controls (Capture Cover + Fullscreen)
        if (project.videoClips.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = Color.Black.copy(alpha = 0.52f),
                ) {
                    IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            contentDescription = if (isFullscreen) "退出全屏预览" else "全屏预览",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = Color.Black.copy(alpha = 0.52f),
                ) {
                    IconButton(onClick = onCaptureCover, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.CameraAlt,
                            contentDescription = "截取当前画面为封面",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveVideoFilterTintOverlay(
    filterPreset: com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset,
    intensity: Float,
    grade: com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ColorGrade,
) {
    val t = intensity.coerceIn(0f, 1f)
    val tint = when (filterPreset) {
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.NONE -> Color.Transparent
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.CINEMATIC -> Color(0xFF1A4B5C).copy(alpha = 0.16f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.WARM_SUNSET -> Color(0xFFFF8C42).copy(alpha = 0.18f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.COOL_CYBER -> Color(0xFF1E6BFF).copy(alpha = 0.18f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.VINTAGE_FILM -> Color(0xFFA67B3D).copy(alpha = 0.22f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.BW_NOIR -> Color(0xFF222226).copy(alpha = 0.34f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.FRESH_VLOG -> Color(0xFF7CE8C8).copy(alpha = 0.11f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.VIVID_HDR -> Color(0xFFFFB703).copy(alpha = 0.09f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.JAPANESE_SOFT -> Color(0xFFEAF6FF).copy(alpha = 0.18f * t)
        com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset.MOODY_DARK -> Color(0xFF0B1320).copy(alpha = 0.30f * t)
    }
    if (tint.alpha > 0.005f) {
        Box(modifier = Modifier.fillMaxSize().background(tint))
    }
    val brightnessDelta = grade.brightness + grade.exposure * 0.6f
    if (brightnessDelta > 0.02f) {
        Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = (brightnessDelta * 0.45f).coerceIn(0f, 0.4f))))
    } else if (brightnessDelta < -0.02f) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = (-brightnessDelta * 0.65f).coerceIn(0f, 0.55f))))
    }
}

@Composable
private fun DraggablePipOverlay(
    overlay: OverlayClip,
    canvasW: Float,
    canvasH: Float,
    selected: Boolean,
    onSelect: () -> Unit,
    onMove: (Float, Float) -> Unit,
) {
    val density = LocalDensity.current
    val pipW = canvasW * overlay.widthFraction.coerceIn(0.12f, 0.95f)
    val pipH = pipW * 0.66f
    val xPx = (overlay.normalizedX * canvasW - pipW / 2f).roundToInt()
    val yPx = (overlay.normalizedY * canvasH - pipH / 2f).roundToInt()
    val wDp = with(density) { pipW.toDp() }
    val hDp = with(density) { pipH.toDp() }

    Box(
        modifier = Modifier
            .offset { IntOffset(xPx, yPx) }
            .size(wDp, hDp)
            .clip(KiyoriUiShapes.small)
            .alpha(overlay.opacity.coerceIn(0.1f, 1f))
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, KiyoriUiShapes.small) else Modifier,
            )
            .pointerInput(overlay.id, canvasW, canvasH) {
                detectTapGestures { onSelect() }
            }
            .pointerInput(overlay.id, overlay.normalizedX, overlay.normalizedY, canvasW, canvasH) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onSelect()
                    val nextX = (overlay.normalizedX + dragAmount.x / canvasW).coerceIn(0.05f, 0.95f)
                    val nextY = (overlay.normalizedY + dragAmount.y / canvasH).coerceIn(0.05f, 0.95f)
                    onMove(nextX, nextY)
                }
            },
    ) {
        AsyncImage(
            model = File(overlay.sourcePath),
            contentDescription = overlay.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun DraggableTextOverlay(
    item: TextOverlayItem,
    playheadMs: Long,
    canvasW: Float,
    canvasH: Float,
    density: androidx.compose.ui.unit.Density,
    selected: Boolean,
    onSelect: () -> Unit,
    onMove: (Float, Float) -> Unit,
) {
    val elapsed = (playheadMs - item.timelineStartMs).coerceAtLeast(0L)
    val remaining = (item.timelineEndMs - playheadMs).coerceAtLeast(0L)
    val animFadeAlpha = when (item.animation) {
        TextAnimation.FADE -> minOf(1f, elapsed / 260f, remaining / 260f).coerceIn(0f, 1f)
        else -> 1f
    }
    val animScale = when (item.animation) {
        TextAnimation.POP -> (0.72f + 0.28f * (elapsed / 220f).coerceIn(0f, 1f))
        else -> 1f
    }
    val animOffsetY = when (item.animation) {
        TextAnimation.SLIDE_UP -> (1f - (elapsed / 280f).coerceIn(0f, 1f)) * 22f
        else -> 0f
    }

    val previewScale = (minOf(canvasW, canvasH) / 520f).coerceIn(0.45f, 1.4f)
    val fontSizeSp = (item.fontSizeSp * previewScale * item.scale).coerceIn(11f, 44f).sp
    val hasBg = ((item.backgroundColorArgb ushr 24) and 0xFF) > 0
    val boxMaxW = with(density) { (canvasW * 0.88f).toDp() }
    val centerX = (item.normalizedX * canvasW).roundToInt()
    val centerY = (item.normalizedY * canvasH + animOffsetY).roundToInt()

    Box(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        Surface(
            shape = KiyoriUiShapes.small,
            color = if (hasBg) Color(item.backgroundColorArgb) else Color.Transparent,
            modifier = Modifier
                .offset {
                    // Approximate centered placement inside preview frame
                    val estW = (canvasW * 0.5f).roundToInt()
                    val estH = (44 * previewScale).roundToInt()
                    IntOffset((centerX - estW / 2).coerceIn(4, (canvasW - estW).roundToInt().coerceAtLeast(4)), (centerY - estH / 2).coerceIn(4, (canvasH - estH).roundToInt().coerceAtLeast(4)))
                }
                .width(boxMaxW.coerceAtMost(with(density) { (canvasW * 0.5f).toDp() }))
                .graphicsLayer {
                    alpha = animFadeAlpha
                    scaleX = animScale
                    scaleY = animScale
                    rotationZ = item.rotationDegrees
                }
                .then(
                    if (selected) {
                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, KiyoriUiShapes.small)
                    } else {
                        Modifier
                    },
                )
                .pointerInput(item.id) {
                    detectTapGestures { onSelect() }
                }
                .pointerInput(item.id, item.normalizedX, item.normalizedY, canvasW, canvasH) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onSelect()
                        val nextX = (item.normalizedX + dragAmount.x / canvasW).coerceIn(0.08f, 0.92f)
                        val nextY = (item.normalizedY + dragAmount.y / canvasH).coerceIn(0.08f, 0.92f)
                        onMove(nextX, nextY)
                    }
                },
        ) {
            Text(
                text = item.text,
                color = Color(item.textColorArgb),
                fontSize = fontSizeSp,
                fontWeight = if (item.bold) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium.copy(
                    shadow = if (!hasBg) Shadow(Color.Black.copy(alpha = 0.85f), Offset(1f, 2f), 4f) else null,
                ),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
