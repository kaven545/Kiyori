package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CanvasAspectRatio
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTransition
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ColorGrade
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineSelection
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.isActive

private data class CanvasGuideState(
    val snapCenterX: Boolean = false,
    val snapCenterY: Boolean = false,
    val snapSubtitleY: Boolean = false,
)

/**
 * CapCut-grade real-time WYSIWYG Preview Monitor backed by a hardware TextureView + ExoPlayer
 * and Compose live overlays. Supports true GPU RenderEffect color grading & blur (API 31+),
 * 60fps ExoPlayer-synced playback clock with zero-snapback seeking, live transitions, audio/video
 * fade envelopes, magnetic center alignment guides, direct resize/delete handles, and an
 * interactive precision scrubber.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun StudioPreviewStage(
    project: MediaProject,
    playheadMs: Long,
    seekGeneration: Long,
    isPlaying: Boolean,
    selection: TimelineSelection,
    isFullscreen: Boolean,
    showSafeGrid: Boolean,
    compareOriginal: Boolean,
    modifier: Modifier = Modifier,
    onPlayheadTick: (Long) -> Unit,
    onUserSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onStepSeconds: (Long) -> Unit,
    onPlaybackEnded: () -> Unit,
    onBeginGesture: () -> Unit,
    onCommitGesture: (String) -> Unit,
    onSelectText: (String) -> Unit,
    onDoubleTapText: (String) -> Unit,
    onMoveText: (String, Float, Float) -> Unit,
    onScaleText: (String, Float) -> Unit,
    onDeleteText: (String) -> Unit,
    onSelectOverlay: (String) -> Unit,
    onMoveOverlay: (String, Float, Float) -> Unit,
    onResizeOverlay: (String, Float) -> Unit,
    onDeleteOverlay: (String) -> Unit,
    onTapEmptyCanvas: () -> Unit,
    onImportMedia: () -> Unit,
    onCaptureCover: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleCompare: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val activeFrame = remember(project, playheadMs) { project.resolveVideoAt(playheadMs) }
    val activeClip = activeFrame?.span?.clip
    val activeTransition = remember(project, playheadMs) { project.resolveActiveTransitionAt(playheadMs) }

    val latestProject by rememberUpdatedState(project)
    val latestPlayheadMs by rememberUpdatedState(playheadMs)
    val latestSeekGen by rememberUpdatedState(seekGeneration)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestOnPlayheadTick by rememberUpdatedState(onPlayheadTick)
    val latestOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)

    var guideState by remember { mutableStateOf(CanvasGuideState()) }
    var actualVideoWidth by remember { mutableIntStateOf(0) }
    var actualVideoHeight by remember { mutableIntStateOf(0) }

    // Primary video ExoPlayer
    val videoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(
                object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            actualVideoWidth = videoSize.width
                            actualVideoHeight = videoSize.height
                        }
                    }
                },
            )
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
    var lastClipId by remember { mutableStateOf<String?>(null) }
    var lastSyncedSeekGen by remember { mutableStateOf(-1L) }

    DisposableEffect(videoPlayer, audioPlayer) {
        onDispose {
            runCatching {
                videoPlayer.clearVideoSurface()
                videoPlayer.release()
            }
            runCatching { audioPlayer.release() }
        }
    }

    // Load & seek primary ExoPlayer when clip switches or user explicitly seeks
    LaunchedEffect(activeClip?.id, activeClip?.sourcePath, activeClip?.mediaType, seekGeneration) {
        val frame = activeFrame
        val clip = frame?.span?.clip
        if (clip != null && clip.mediaType == MediaAssetType.VIDEO && File(clip.sourcePath).isFile) {
            val pathChanged = loadedVideoPath != clip.sourcePath
            val clipChanged = lastClipId != clip.id
            val userSeeked = lastSyncedSeekGen != seekGeneration
            if (pathChanged) {
                loadedVideoPath = clip.sourcePath
                actualVideoWidth = clip.width
                actualVideoHeight = clip.height
                videoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(clip.sourcePath))))
                videoPlayer.prepare()
            }
            if (pathChanged || clipChanged || userSeeked || !isPlaying) {
                val targetSrc = frame.sourcePositionMs.coerceAtLeast(0L)
                if (pathChanged || clipChanged || abs(videoPlayer.currentPosition - targetSrc) > 45L) {
                    videoPlayer.seekTo(targetSrc)
                }
            }
            lastClipId = clip.id
            lastSyncedSeekGen = seekGeneration
        } else {
            videoPlayer.playWhenReady = false
            lastClipId = clip?.id
            lastSyncedSeekGen = seekGeneration
        }
    }

    // Sync video speed, fade-modulated volume & play state
    val effectiveVideoAudioVolume = remember(activeFrame, activeClip) {
        if (activeClip == null || !activeClip.effectiveAudioActive) {
            0f
        } else {
            val offset = activeFrame.offsetInClipMs
            val dur = activeClip.timelineDurationMs.coerceAtLeast(1L)
            var gain = activeClip.volume.coerceIn(0f, 1f)
            if (activeClip.fadeInMs > 0L && offset < activeClip.fadeInMs) {
                gain *= (offset.toFloat() / activeClip.fadeInMs.toFloat()).coerceIn(0f, 1f)
            }
            val rem = (dur - offset).coerceAtLeast(0L)
            if (activeClip.fadeOutMs > 0L && rem < activeClip.fadeOutMs) {
                gain *= (rem.toFloat() / activeClip.fadeOutMs.toFloat()).coerceIn(0f, 1f)
            }
            gain.coerceIn(0f, 1f)
        }
    }

    LaunchedEffect(
        isPlaying,
        activeClip?.id,
        activeClip?.safeSpeed,
        activeClip?.reverse,
        effectiveVideoAudioVolume,
    ) {
        if (activeClip != null && activeClip.mediaType == MediaAssetType.VIDEO) {
            videoPlayer.playbackParameters = PlaybackParameters(activeClip.safeSpeed)
            videoPlayer.volume = effectiveVideoAudioVolume
            videoPlayer.playWhenReady = isPlaying && !activeClip.reverse
        } else {
            videoPlayer.playWhenReady = false
        }
    }

    // Sync BGM / audio track ExoPlayer with fade envelope
    val activeAudio = remember(project.audioClips, playheadMs) {
        project.audioClips.firstOrNull { !it.muted && it.volume > 0.001f && playheadMs in it.timelineStartMs until it.timelineEndMs }
    }
    val effectiveBgmVolume = remember(activeAudio, playheadMs) {
        if (activeAudio == null) {
            0f
        } else {
            val offset = (playheadMs - activeAudio.timelineStartMs).coerceAtLeast(0L)
            val dur = activeAudio.timelineDurationMs.coerceAtLeast(1L)
            var gain = activeAudio.volume.coerceIn(0f, 1f)
            if (activeAudio.fadeInMs > 0L && offset < activeAudio.fadeInMs) {
                gain *= (offset.toFloat() / activeAudio.fadeInMs.toFloat()).coerceIn(0f, 1f)
            }
            val rem = (dur - offset).coerceAtLeast(0L)
            if (activeAudio.fadeOutMs > 0L && rem < activeAudio.fadeOutMs) {
                gain *= (rem.toFloat() / activeAudio.fadeOutMs.toFloat()).coerceIn(0f, 1f)
            }
            gain.coerceIn(0f, 1f)
        }
    }

    LaunchedEffect(activeAudio?.id, activeAudio?.sourcePath, isPlaying, seekGeneration) {
        if (activeAudio != null && File(activeAudio.sourcePath).isFile) {
            val pathChanged = loadedAudioPath != activeAudio.sourcePath
            if (pathChanged) {
                loadedAudioPath = activeAudio.sourcePath
                audioPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(activeAudio.sourcePath))))
                audioPlayer.prepare()
            }
            val expectedSrc = activeAudio.trimStartMs + ((playheadMs - activeAudio.timelineStartMs) * activeAudio.safeSpeed).toLong()
            if (pathChanged || !isPlaying || abs(audioPlayer.currentPosition - expectedSrc) > 220L) {
                audioPlayer.seekTo(expectedSrc.coerceAtLeast(0L))
            }
            audioPlayer.playbackParameters = PlaybackParameters(activeAudio.safeSpeed)
            audioPlayer.playWhenReady = isPlaying
        } else {
            audioPlayer.playWhenReady = false
        }
    }
    LaunchedEffect(effectiveBgmVolume) {
        audioPlayer.volume = effectiveBgmVolume
    }

    // Master 60fps Choreographer-synced playback clock — zero snapback when user seeks!
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var cursorMs = latestPlayheadMs
        var observedSeekGen = latestSeekGen
        var lastFrameMs = withFrameMillis { it }

        while (isActive && latestIsPlaying) {
            val frameMs = withFrameMillis { it }
            val dt = (frameMs - lastFrameMs).coerceIn(1L, 80L)
            lastFrameMs = frameMs

            val total = latestProject.totalDurationMs
            if (total <= 0L) {
                latestOnPlaybackEnded()
                break
            }

            // If user explicitly sought while playing, immediately adopt new playhead!
            if (latestSeekGen != observedSeekGen) {
                observedSeekGen = latestSeekGen
                cursorMs = latestPlayheadMs
                continue
            }

            val frame = latestProject.resolveVideoAt(cursorMs)
            val clip = frame?.span?.clip
            val nextMs = if (
                clip != null &&
                clip.mediaType == MediaAssetType.VIDEO &&
                !clip.reverse &&
                loadedVideoPath == clip.sourcePath &&
                videoPlayer.playbackState == Player.STATE_READY &&
                videoPlayer.isPlaying
            ) {
                val playerPos = videoPlayer.currentPosition
                val mappedTimeline = frame.span.startMs +
                    ((playerPos - clip.trimStartMs).toDouble() / clip.safeSpeed.toDouble()).toLong()
                // Follow decoded video clock smoothly when in-range; advance monotonically across boundaries
                if (mappedTimeline >= cursorMs - 40L && mappedTimeline <= frame.span.endMs + 40L) {
                    maxOf(cursorMs, mappedTimeline)
                } else {
                    cursorMs + dt
                }
            } else {
                cursorMs + dt
            }

            if (nextMs >= total) {
                latestOnPlayheadTick(total)
                latestOnPlaybackEnded()
                break
            } else {
                cursorMs = nextMs
                latestOnPlayheadTick(cursorMs)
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

    // Neutral dark monitoring stage ensures accurate color perception in both Light and Dark themes
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0C0E13))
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
                    modifier = Modifier.size(38.dp),
                )
                Text(
                    text = "导入视频、照片或音频开始剪辑",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.88f),
                )
                FilledTonalButton(onClick = onImportMedia, shape = KiyoriUiShapes.control) {
                    Text("选择本地素材")
                }
            }
        } else {
            // Aspect-ratio locked preview canvas
            BoxWithConstraints(
                modifier = Modifier
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = if (isFullscreen) 76.dp else 6.dp,
                    )
                    .aspectRatio(targetRatio, matchHeightConstraintsFirst = true)
                    .clip(KiyoriUiShapes.small)
                    .background(Color(project.canvasBackgroundColor))
                    .clipToBounds(),
            ) {
                val canvasW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val canvasH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val density = LocalDensity.current

                if (activeClip != null) {
                    val colorMatrix = remember(
                        activeClip.colorGrade,
                        activeClip.filterPreset,
                        activeClip.filterIntensity,
                        compareOriginal,
                    ) {
                        if (compareOriginal) {
                            androidx.compose.ui.graphics.ColorMatrix()
                        } else {
                            MediaPreviewEngine.buildPreviewColorMatrix(
                                grade = activeClip.colorGrade,
                                preset = activeClip.filterPreset,
                                intensity = activeClip.filterIntensity,
                            )
                        }
                    }
                    val transform = activeClip.transform.normalized()

                    // Video fade-in / fade-out & live transition animation envelope
                    val clipAlpha = remember(activeFrame, activeClip, activeTransition) {
                        var alphaVal = 1f
                        val offset = activeFrame.offsetInClipMs
                        val dur = activeClip.timelineDurationMs.coerceAtLeast(1L)
                        if (activeClip.videoFadeInMs > 0L && offset < activeClip.videoFadeInMs) {
                            alphaVal *= (offset.toFloat() / activeClip.videoFadeInMs.toFloat()).coerceIn(0f, 1f)
                        }
                        val rem = (dur - offset).coerceAtLeast(0L)
                        if (activeClip.videoFadeOutMs > 0L && rem < activeClip.videoFadeOutMs) {
                            alphaVal *= (rem.toFloat() / activeClip.videoFadeOutMs.toFloat()).coerceIn(0f, 1f)
                        }
                        if (activeTransition != null && activeTransition.incomingClip.id == activeClip.id) {
                            when (activeTransition.transition) {
                                ClipTransition.FADE, ClipTransition.DISSOLVE, ClipTransition.CIRCLE_OPEN, ClipTransition.RADIAL -> {
                                    alphaVal *= activeTransition.progress.coerceIn(0.15f, 1f)
                                }
                                else -> Unit
                            }
                        }
                        alphaVal.coerceIn(0f, 1f)
                    }
                    val transScale = if (activeTransition?.transition == ClipTransition.ZOOM_IN && activeTransition.incomingClip.id == activeClip.id) {
                        0.85f + 0.15f * activeTransition.progress
                    } else 1f
                    val transOffsetX = when {
                        activeTransition?.incomingClip?.id != activeClip.id -> 0f
                        activeTransition.transition == ClipTransition.SLIDE_LEFT || activeTransition.transition == ClipTransition.WIPE_LEFT ->
                            (1f - activeTransition.progress) * canvasW * 0.35f
                        activeTransition.transition == ClipTransition.WIPE_RIGHT ->
                            -(1f - activeTransition.progress) * canvasW * 0.35f
                        else -> 0f
                    }
                    val transOffsetY = if (activeTransition?.transition == ClipTransition.SLIDE_UP && activeTransition.incomingClip.id == activeClip.id) {
                        (1f - activeTransition.progress) * canvasH * 0.35f
                    } else 0f

                    // Optional blurred backdrop fill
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

                    // Compute source aspect ratio for TextureView fitting
                    val clipRatio = remember(activeClip.width, activeClip.height, actualVideoWidth, actualVideoHeight) {
                        val w = if (activeClip.mediaType == MediaAssetType.VIDEO && actualVideoWidth > 0) actualVideoWidth else activeClip.width
                        val h = if (activeClip.mediaType == MediaAssetType.VIDEO && actualVideoHeight > 0) actualVideoHeight else activeClip.height
                        if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).coerceIn(0.3f, 3.5f) else targetRatio
                    }
                    val cropScale = remember(transform.crop) {
                        val c = transform.crop ?: return@remember 1f
                        val wf = (c.right - c.left).coerceIn(0.1f, 1f)
                        val hf = (c.bottom - c.top).coerceIn(0.1f, 1f)
                        (1f / minOf(wf, hf)).coerceIn(1f, 3.5f)
                    }

                    // Main video or image surface with live hardware transform & grading
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = clipAlpha
                                rotationZ = transform.rotationDegrees.toFloat()
                                val combinedScale = transform.scale * cropScale * transScale
                                scaleX = combinedScale * (if (transform.flipHorizontal) -1f else 1f)
                                scaleY = combinedScale * (if (transform.flipVertical) -1f else 1f)
                                translationX = transform.offsetX * canvasW + transOffsetX
                                translationY = transform.offsetY * canvasH + transOffsetY
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activeClip.mediaType == MediaAssetType.IMAGE) {
                            AsyncImage(
                                model = File(activeClip.sourcePath),
                                contentDescription = activeClip.displayName,
                                contentScale = ContentScale.Fit,
                                colorFilter = ColorFilter.colorMatrix(colorMatrix),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (!compareOriginal && activeClip.colorGrade.blur > 0.02f) {
                                            Modifier.blur((activeClip.colorGrade.blur * 14f).dp)
                                        } else Modifier,
                                    ),
                            )
                        } else {
                            // Pure TextureView: respects Compose graphicsLayer transforms, clip, and API 31+ GPU RenderEffect!
                            val hasColorGrading = !compareOriginal && (
                                activeClip.filterPreset != FilterPreset.NONE || !activeClip.colorGrade.isNeutral
                                )
                            val androidMatrix = remember(colorMatrix, hasColorGrading) {
                                if (hasColorGrading) MediaPreviewEngine.toAndroidColorMatrix(colorMatrix) else null
                            }
                            val blurStrength = if (compareOriginal) 0f else activeClip.colorGrade.blur

                            AndroidView(
                                factory = { ctx ->
                                    TextureView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                        isOpaque = false
                                        videoPlayer.setVideoTextureView(this)
                                    }
                                },
                                update = { textureView ->
                                    videoPlayer.setVideoTextureView(textureView)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        val colorEffect = androidMatrix?.let {
                                            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(it))
                                        }
                                        val blurEffect = if (blurStrength > 0.02f) {
                                            val r = (blurStrength * 18f).coerceIn(1f, 24f)
                                            RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                                        } else null
                                        val finalEffect = when {
                                            colorEffect != null && blurEffect != null ->
                                                RenderEffect.createChainEffect(blurEffect, colorEffect)
                                            colorEffect != null -> colorEffect
                                            blurEffect != null -> blurEffect
                                            else -> null
                                        }
                                        textureView.setRenderEffect(finalEffect)
                                    }
                                },
                                modifier = Modifier
                                    .aspectRatio(clipRatio, matchHeightConstraintsFirst = clipRatio < targetRatio),
                            )

                            // API < 31 graceful filter/brightness fallback overlay
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !compareOriginal) {
                                LiveVideoFilterTintOverlay(
                                    filterPreset = activeClip.filterPreset,
                                    intensity = activeClip.filterIntensity,
                                    grade = activeClip.colorGrade,
                                )
                            }
                        }
                    }

                    // Vignette radial overlay
                    val effectiveVignette = if (compareOriginal) {
                        0f
                    } else {
                        maxOf(
                            activeClip.colorGrade.vignette,
                            when (activeClip.filterPreset) {
                                FilterPreset.CINEMATIC -> 0.35f * activeClip.filterIntensity
                                FilterPreset.VINTAGE_FILM -> 0.42f * activeClip.filterIntensity
                                FilterPreset.BW_NOIR -> 0.35f * activeClip.filterIntensity
                                FilterPreset.MOODY_DARK -> 0.50f * activeClip.filterIntensity
                                FilterPreset.BLACK_GOLD -> 0.45f * activeClip.filterIntensity
                                FilterPreset.TEAL_FILM -> 0.22f * activeClip.filterIntensity
                                else -> 0f
                            },
                        )
                    }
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
                        playheadMs = playheadMs,
                        canvasW = canvasW,
                        canvasH = canvasH,
                        selected = selection.kind == SelectionKind.OVERLAY_CLIP && selection.itemId == overlay.id,
                        onSelect = { onSelectOverlay(overlay.id) },
                        onBeginGesture = onBeginGesture,
                        onCommitGesture = {
                            guideState = CanvasGuideState()
                            onCommitGesture(it)
                        },
                        onMove = { nx, ny ->
                            val (snappedX, sx) = snapAxis(nx, 0.5f)
                            val (snappedY, sy) = snapAxis(ny, 0.5f)
                            if ((sx && !guideState.snapCenterX) || (sy && !guideState.snapCenterY)) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            guideState = CanvasGuideState(snapCenterX = sx, snapCenterY = sy)
                            onMoveOverlay(overlay.id, snappedX, snappedY)
                        },
                        onResize = { newFrac -> onResizeOverlay(overlay.id, newFrac) },
                        onDelete = { onDeleteOverlay(overlay.id) },
                    )
                }

                // Active Text / Subtitle Overlays (Pixel-measured WYSIWYG draggable!)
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
                        onDoubleTap = { onDoubleTapText(item.id) },
                        onBeginGesture = onBeginGesture,
                        onCommitGesture = {
                            guideState = CanvasGuideState()
                            onCommitGesture(it)
                        },
                        onMove = { nx, ny ->
                            val (snappedX, sx) = snapAxis(nx, 0.5f)
                            val (snappedYCenter, syCenter) = snapAxis(ny, 0.5f)
                            val (snappedYSub, sySub) = if (!syCenter) snapAxis(ny, 0.85f) else (snappedYCenter to false)
                            if ((sx && !guideState.snapCenterX) || (syCenter && !guideState.snapCenterY) || (sySub && !guideState.snapSubtitleY)) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            guideState = CanvasGuideState(snapCenterX = sx, snapCenterY = syCenter, snapSubtitleY = sySub)
                            onMoveText(item.id, snappedX, if (syCenter) snappedYCenter else snappedYSub)
                        },
                        onScale = { newScale -> onScaleText(item.id, newScale) },
                        onDelete = { onDeleteText(item.id) },
                    )
                }

                // Rule-of-thirds composition grid overlay
                if (showSafeGrid) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val lineColor = Color.White.copy(alpha = 0.28f)
                        val thirdW = size.width / 3f
                        val thirdH = size.height / 3f
                        drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = 1f)
                        drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth = 1f)
                        drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = 1f)
                        drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth = 1f)
                    }
                }

                // Magnetic Center & Subtitle-Safe Alignment Guide Lines (CapCut signature!)
                if (guideState.snapCenterX || guideState.snapCenterY || guideState.snapSubtitleY) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                        val guideColor = Color(0xFF38BDF8)
                        if (guideState.snapCenterX) {
                            drawLine(
                                color = guideColor,
                                start = Offset(size.width / 2f, 0f),
                                end = Offset(size.width / 2f, size.height),
                                strokeWidth = 2f,
                                pathEffect = dash,
                            )
                        }
                        if (guideState.snapCenterY) {
                            drawLine(
                                color = guideColor,
                                start = Offset(0f, size.height / 2f),
                                end = Offset(size.width, size.height / 2f),
                                strokeWidth = 2f,
                                pathEffect = dash,
                            )
                        }
                        if (guideState.snapSubtitleY) {
                            val y = size.height * 0.85f
                            drawLine(
                                color = Color(0xFFFBBF24),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 2f,
                                pathEffect = dash,
                            )
                        }
                    }
                }

                // Compare Original indicator pill
                if (compareOriginal) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = Color.Black.copy(alpha = 0.68f),
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                    ) {
                        Text(
                            text = "原图对比中",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        // Top-right preview stage micro-controls (Fullscreen, Grid, Compare, Capture Cover)
        if (project.videoClips.isNotEmpty()) {
            val hasGrading = activeClip != null && (activeClip.filterPreset != FilterPreset.NONE || !activeClip.colorGrade.isNeutral)
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                StageMicroButton(
                    icon = if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    contentDescription = if (isFullscreen) "退出全屏预览" else "全屏预览",
                    active = isFullscreen,
                    onClick = onToggleFullscreen,
                )
                StageMicroButton(
                    icon = Icons.Outlined.GridOn,
                    contentDescription = "构图网格",
                    active = showSafeGrid,
                    onClick = onToggleGrid,
                )
                if (hasGrading || compareOriginal) {
                    StageMicroButton(
                        icon = Icons.Outlined.Compare,
                        contentDescription = "对比原图",
                        active = compareOriginal,
                        onClick = onToggleCompare,
                    )
                }
                StageMicroButton(
                    icon = Icons.Outlined.CameraAlt,
                    contentDescription = "截取当前画面为封面",
                    active = false,
                    onClick = onCaptureCover,
                )
            }
        }

        // Fullscreen bottom playback & interactive progress scrubber HUD
        if (isFullscreen && project.totalDurationMs > 0L) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = KiyoriUiShapes.card,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PreviewProgressScrubber(
                        project = project,
                        playheadMs = playheadMs,
                        darkChrome = true,
                        onSeek = onUserSeek,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${formatTimecodeMs(playheadMs)} / ${formatTimecodeMs(project.totalDurationMs)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = Color.White,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(onClick = { onStepSeconds(-1_000L) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.SkipPrevious, "后退 1 秒", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (isPlaying) "暂停" else "播放",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = { onStepSeconds(1_000L) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.SkipNext, "前进 1 秒", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                        IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.FullscreenExit, "退出全屏", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Precision interactive video progress bar with clip-seam cut ticks and beat/scene marker dots.
 * Supports immediate tap-to-seek and smooth finger scrubbing across the entire project duration.
 */
@Composable
internal fun PreviewProgressScrubber(
    project: MediaProject,
    playheadMs: Long,
    modifier: Modifier = Modifier,
    darkChrome: Boolean = false,
    onSeek: (Long) -> Unit,
) {
    val totalMs = project.totalDurationMs
    val spans = remember(project.videoClips) { project.mainTrackSpans() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val trackBg = if (darkChrome) Color.White.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceContainerHighest
    val cutTickColor = if (darkChrome) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val thumbStroke = if (darkChrome) Color.Black.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface

    val latestTotal by rememberUpdatedState(totalMs)
    val latestOnSeek by rememberUpdatedState(onSeek)
    var isScrubbing by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(totalMs > 0L) {
                if (totalMs <= 0L) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    isScrubbing = true
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    fun seekAt(x: Float) {
                        val frac = (x / w).coerceIn(0f, 1f)
                        latestOnSeek((frac * latestTotal).toLong())
                    }
                    seekAt(down.position.x)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        seekAt(change.position.x)
                        change.consume()
                    }
                    isScrubbing = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            val cy = size.height / 2f
            val trackH = if (isScrubbing) 5.dp.toPx() else 3.5.dp.toPx()
            val radius = CornerRadius(trackH / 2f, trackH / 2f)

            // Base track
            drawRoundRect(
                color = trackBg,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = radius,
            )

            if (totalMs > 0L) {
                val frac = (playheadMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                val fillW = size.width * frac

                // Filled progress track
                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = primaryColor,
                        topLeft = Offset(0f, cy - trackH / 2f),
                        size = Size(fillW, trackH),
                        cornerRadius = radius,
                    )
                }

                // Clip cut boundary ticks
                for (i in 1 until spans.size) {
                    val seamX = (spans[i].startMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = cutTickColor,
                        start = Offset(seamX, cy - trackH * 1.15f),
                        end = Offset(seamX, cy + trackH * 1.15f),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }

                // Beat / scene marker dots
                project.markers.forEach { marker ->
                    val mx = (marker.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) * size.width
                    val mColor = when (marker.kind) {
                        "beat" -> Color(0xFFF59E0B)
                        "scene" -> Color(0xFF06B6D4)
                        else -> Color(0xFFA855F7)
                    }
                    drawCircle(color = mColor, radius = 2.6.dp.toPx(), center = Offset(mx, cy - trackH - 3.dp.toPx()))
                }

                // Interactive thumb knob
                val thumbR = if (isScrubbing) 7.5.dp.toPx() else 5.5.dp.toPx()
                drawCircle(color = thumbStroke, radius = thumbR + 1.5.dp.toPx(), center = Offset(fillW, cy))
                drawCircle(color = primaryColor, radius = thumbR, center = Offset(fillW, cy))
            }
        }
    }
}

@Composable
private fun StageMicroButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.pill,
        color = if (active) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.54f),
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else Color.White,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

private fun snapAxis(value: Float, target: Float, threshold: Float = 0.025f): Pair<Float, Boolean> =
    if (abs(value - target) <= threshold) target to true else value to false

@Composable
private fun LiveVideoFilterTintOverlay(
    filterPreset: FilterPreset,
    intensity: Float,
    grade: ColorGrade,
) {
    val t = intensity.coerceIn(0f, 1f)
    val tint = when (filterPreset) {
        FilterPreset.NONE -> Color.Transparent
        FilterPreset.CINEMATIC -> Color(0xFF1A4B5C).copy(alpha = 0.16f * t)
        FilterPreset.WARM_SUNSET -> Color(0xFFFF8C42).copy(alpha = 0.18f * t)
        FilterPreset.COOL_CYBER -> Color(0xFF1E6BFF).copy(alpha = 0.18f * t)
        FilterPreset.VINTAGE_FILM -> Color(0xFFA67B3D).copy(alpha = 0.22f * t)
        FilterPreset.BW_NOIR -> Color(0xFF222226).copy(alpha = 0.34f * t)
        FilterPreset.FRESH_VLOG -> Color(0xFF7CE8C8).copy(alpha = 0.11f * t)
        FilterPreset.VIVID_HDR -> Color(0xFFFFB703).copy(alpha = 0.09f * t)
        FilterPreset.JAPANESE_SOFT -> Color(0xFFEAF6FF).copy(alpha = 0.18f * t)
        FilterPreset.MOODY_DARK -> Color(0xFF0B1320).copy(alpha = 0.30f * t)
        FilterPreset.BLACK_GOLD -> Color(0xFF6B4F1A).copy(alpha = 0.28f * t)
        FilterPreset.TEAL_FILM -> Color(0xFF0D6E6E).copy(alpha = 0.20f * t)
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
    playheadMs: Long,
    canvasW: Float,
    canvasH: Float,
    selected: Boolean,
    onSelect: () -> Unit,
    onBeginGesture: () -> Unit,
    onCommitGesture: (String) -> Unit,
    onMove: (Float, Float) -> Unit,
    onResize: (Float) -> Unit,
    onDelete: () -> Unit,
) {
    val density = LocalDensity.current
    val pipW = canvasW * overlay.widthFraction.coerceIn(0.12f, 0.95f)
    val pipH = (pipW / overlay.aspectRatio).coerceIn(28f, canvasH * 0.92f)
    val xPx = (overlay.normalizedX * canvasW - pipW / 2f).roundToInt()
    val yPx = (overlay.normalizedY * canvasH - pipH / 2f).roundToInt()
    val wDp = with(density) { pipW.toDp() }
    val hDp = with(density) { pipH.toDp() }
    val cornerDp = with(density) { (minOf(pipW, pipH) * overlay.cornerRadiusFraction.coerceIn(0f, 0.5f)).toDp() }

    val latestX by rememberUpdatedState(overlay.normalizedX)
    val latestY by rememberUpdatedState(overlay.normalizedY)
    val latestWidthFrac by rememberUpdatedState(overlay.widthFraction)

    var videoThumb by remember(overlay.id, overlay.sourcePath) { mutableStateOf<Bitmap?>(null) }
    if (overlay.mediaType == MediaAssetType.VIDEO) {
        val samplePos = overlay.trimStartMs + (playheadMs - overlay.timelineStartMs).coerceAtLeast(0L)
        LaunchedEffect(overlay.sourcePath, samplePos / 500L) {
            videoThumb = MediaPreviewEngine.loadVideoFrameAt(overlay.sourcePath, samplePos, targetHeightPx = 220)
        }
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(xPx, yPx) }
            .size(wDp, hDp)
            .alpha(overlay.opacity.coerceIn(0.1f, 1f))
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(cornerDp)) else Modifier,
            )
            .pointerInput(overlay.id, canvasW, canvasH) {
                detectTapGestures { onSelect() }
            }
            .pointerInput(overlay.id, canvasW, canvasH) {
                detectDragGestures(
                    onDragStart = {
                        onSelect()
                        onBeginGesture()
                    },
                    onDragEnd = { onCommitGesture("移动画中画位置") },
                    onDragCancel = { onCommitGesture("移动画中画位置") },
                ) { change, dragAmount ->
                    change.consume()
                    val nextX = (latestX + dragAmount.x / canvasW).coerceIn(0.05f, 0.95f)
                    val nextY = (latestY + dragAmount.y / canvasH).coerceIn(0.05f, 0.95f)
                    onMove(nextX, nextY)
                }
            },
    ) {
        val clipShape = RoundedCornerShape(cornerDp)
        if (overlay.mediaType == MediaAssetType.VIDEO && videoThumb != null) {
            Image(
                bitmap = videoThumb!!.asImageBitmap(),
                contentDescription = overlay.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(clipShape),
            )
        } else {
            AsyncImage(
                model = File(overlay.sourcePath),
                contentDescription = overlay.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(clipShape),
            )
        }

        if (selected) {
            // Top-left delete badge
            Surface(
                shape = KiyoriUiShapes.pill,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(3.dp)
                    .size(20.dp)
                    .clickable { onDelete() },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, "删除画中画", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(12.dp))
                }
            }
            // Bottom-right resize handle
            Surface(
                shape = KiyoriUiShapes.pill,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .size(22.dp)
                    .pointerInput(overlay.id, canvasW) {
                        detectDragGestures(
                            onDragStart = { onBeginGesture() },
                            onDragEnd = { onCommitGesture("缩放画中画大小") },
                            onDragCancel = { onCommitGesture("缩放画中画大小") },
                        ) { change, dragAmount ->
                            change.consume()
                            val nextFrac = (latestWidthFrac + dragAmount.x / canvasW).coerceIn(0.12f, 0.95f)
                            onResize(nextFrac)
                        }
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.OpenInFull, "缩放画中画", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                }
            }
        }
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
    onDoubleTap: () -> Unit,
    onBeginGesture: () -> Unit,
    onCommitGesture: (String) -> Unit,
    onMove: (Float, Float) -> Unit,
    onScale: (Float) -> Unit,
    onDelete: () -> Unit,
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
    val fontSizeSp = (item.fontSizeSp * previewScale * item.scale).coerceIn(11f, 52f).sp
    val hasBg = ((item.backgroundColorArgb ushr 24) and 0xFF) > 0
    val boxMaxW = with(density) { (canvasW * 0.88f).toDp() }
    var measuredSize by remember(item.id) { mutableStateOf(IntSize.Zero) }

    val latestX by rememberUpdatedState(item.normalizedX)
    val latestY by rememberUpdatedState(item.normalizedY)
    val latestScale by rememberUpdatedState(item.scale)
    var dragScaleAccum by remember(item.id) { mutableFloatStateOf(0f) }

    val centerX = (item.normalizedX * canvasW).roundToInt()
    val centerY = (item.normalizedY * canvasH + animOffsetY).roundToInt()
    val halfW = if (measuredSize.width > 0) measuredSize.width / 2 else (canvasW * 0.22f).roundToInt()
    val halfH = if (measuredSize.height > 0) measuredSize.height / 2 else (20 * previewScale).roundToInt()

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .offset {
                    val x = (centerX - halfW).coerceIn(2, (canvasW - halfW * 2).roundToInt().coerceAtLeast(2))
                    val y = (centerY - halfH).coerceIn(2, (canvasH - halfH * 2).roundToInt().coerceAtLeast(2))
                    IntOffset(x, y)
                }
                .onSizeChanged { measuredSize = it }
                .graphicsLayer {
                    alpha = animFadeAlpha
                    scaleX = animScale
                    scaleY = animScale
                    rotationZ = item.rotationDegrees
                }
                .pointerInput(item.id) {
                    detectTapGestures(
                        onTap = { onSelect() },
                        onDoubleTap = { onDoubleTap() },
                    )
                }
                .pointerInput(item.id, canvasW, canvasH) {
                    detectDragGestures(
                        onDragStart = {
                            onSelect()
                            onBeginGesture()
                        },
                        onDragEnd = { onCommitGesture("移动文字位置") },
                        onDragCancel = { onCommitGesture("移动文字位置") },
                    ) { change, dragAmount ->
                        change.consume()
                        val nextX = (latestX + dragAmount.x / canvasW).coerceIn(0.06f, 0.94f)
                        val nextY = (latestY + dragAmount.y / canvasH).coerceIn(0.06f, 0.94f)
                        onMove(nextX, nextY)
                    }
                },
        ) {
            Surface(
                shape = KiyoriUiShapes.small,
                color = if (hasBg) Color(item.backgroundColorArgb) else Color.Transparent,
                modifier = Modifier
                    .widthIn(min = 36.dp, max = boxMaxW)
                    .padding(if (selected) 8.dp else 0.dp)
                    .then(
                        if (selected) {
                            Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, KiyoriUiShapes.small)
                        } else Modifier,
                    ),
            ) {
                Text(
                    text = item.text,
                    color = Color(item.textColorArgb),
                    fontSize = fontSizeSp,
                    fontWeight = if (item.bold) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        shadow = if (!hasBg) Shadow(Color.Black.copy(alpha = 0.88f), Offset(1f, 2f), 5f) else null,
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            if (selected) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(18.dp)
                        .clickable { onDelete() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, "删除文字", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(11.dp))
                    }
                }
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(20.dp)
                        .pointerInput(item.id) {
                            detectDragGestures(
                                onDragStart = {
                                    dragScaleAccum = 0f
                                    onBeginGesture()
                                },
                                onDragEnd = { onCommitGesture("缩放文字大小") },
                                onDragCancel = { onCommitGesture("缩放文字大小") },
                            ) { change, dragAmount ->
                                change.consume()
                                dragScaleAccum += dragAmount.x
                                val nextScale = (latestScale + dragAmount.x / 180f).coerceIn(0.5f, 2.4f)
                                onScale(nextScale)
                            }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.OpenInFull, "缩放文字", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(11.dp))
                    }
                }
            }
        }
    }
}
