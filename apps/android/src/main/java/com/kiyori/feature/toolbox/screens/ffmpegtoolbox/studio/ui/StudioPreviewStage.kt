package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.audiofx.LoudnessEnhancer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ActiveClipFrame
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ActiveTransitionState
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.AudioClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CanvasAspectRatio
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTransition
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ColorGrade
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.KeyframeEvaluator
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.KeyframeProperty
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.LayerBlendMode
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.LayerMaskShape
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaPreviewEngine
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaRenderPlan
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SpeedCurveMapper
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.StudioTextLayoutContract
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineSelection
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TrackId
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.VideoClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.formatTimecodeMs
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlinx.coroutines.isActive

private data class CanvasGuideState(
    val snapCenterX: Boolean = false,
    val snapCenterY: Boolean = false,
    val snapSubtitleY: Boolean = false,
)

/**
 * Multi-stream real-time WYSIWYG Preview Monitor (Stage B upgraded):
 * - Dual video ExoPlayer pool for TRUE simultaneous outgoing+incoming transition compositing (F08)
 * - Live reverse-playback frame stepping (F08)
 * - Dedicated real-framerate Video PiP ExoPlayer + masks + blend modes (F08, F10)
 * - Concurrent A1 + A2 + V1 + PiP multi-track audio playback with LoudnessEnhancer >100% gain (F09)
 * - Unified crop/transform/keyframe geometry (F06), canvas-pixel WYSIWYG text with real stroke (F07),
 *   and shared MediaRenderPlan color grading (F11).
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
    val resolvedTimeline = remember(project) { MediaRenderPlan.resolve(project) }
    val activeFrame = remember(project, playheadMs) { project.resolveVideoAt(playheadMs) }
    val activeClip = activeFrame?.span?.clip
    val activeTransition = remember(project, playheadMs) { project.resolveActiveTransitionAt(playheadMs) }
    val outgoingTransitionFrame = remember(project, activeTransition, playheadMs) {
        activeTransition?.outgoingSpan?.let { project.resolveFrameForSpan(it, playheadMs) }
    }

    val latestProject by rememberUpdatedState(project)
    val latestPlayheadMs by rememberUpdatedState(playheadMs)
    val latestSeekGen by rememberUpdatedState(seekGeneration)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestOnPlayheadTick by rememberUpdatedState(onPlayheadTick)
    val latestOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)

    var guideState by remember { mutableStateOf(CanvasGuideState()) }
    var primaryVideoWidth by remember { mutableIntStateOf(0) }
    var primaryVideoHeight by remember { mutableIntStateOf(0) }
    var secondaryVideoWidth by remember { mutableIntStateOf(0) }
    var secondaryVideoHeight by remember { mutableIntStateOf(0) }

    // Dual Video ExoPlayers (Primary + Outgoing Transition Stream)
    val primaryVideoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        primaryVideoWidth = videoSize.width
                        primaryVideoHeight = videoSize.height
                    }
                }
            })
        }
    }
    val secondaryVideoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        secondaryVideoWidth = videoSize.width
                        secondaryVideoHeight = videoSize.height
                    }
                }
            })
        }
    }

    // Dedicated real-framerate Video PiP ExoPlayer (F08)
    val pipVideoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }

    // Concurrent multi-track Audio ExoPlayers: A1 (BGM) + A2 (Voice/SFX) (fixes F09!)
    val audioPlayerA1 = remember(context) {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }
    val audioPlayerA2 = remember(context) {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }

    // Optional LoudnessEnhancers for preview gain > 1.0x (100%..200%, F09)
    val enhancers = remember { mutableMapOf<ExoPlayer, LoudnessEnhancer?>() }

    fun applyBoostedVolume(player: ExoPlayer, linearGain: Float) {
        val safeGain = linearGain.coerceIn(0f, 2f)
        player.volume = safeGain.coerceIn(0f, 1f)
        if (safeGain > 1.02f) {
            val sessionId = player.audioSessionId
            if (sessionId != 0) {
                val enhancer = enhancers.getOrPut(player) {
                    runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
                }
                val mb = (20.0 * log10(safeGain.toDouble()) * 100.0).roundToInt().coerceIn(0, 650)
                runCatching {
                    enhancer?.setTargetGain(mb)
                    enhancer?.enabled = true
                }
            }
        } else {
            runCatching { enhancers[player]?.enabled = false }
        }
    }

    var loadedPrimaryPath by remember { mutableStateOf<String?>(null) }
    var loadedSecondaryPath by remember { mutableStateOf<String?>(null) }
    var loadedPipPath by remember { mutableStateOf<String?>(null) }
    var loadedAudioA1Path by remember { mutableStateOf<String?>(null) }
    var loadedAudioA2Path by remember { mutableStateOf<String?>(null) }
    var lastClipId by remember { mutableStateOf<String?>(null) }
    var lastSyncedSeekGen by remember { mutableStateOf(-1L) }

    DisposableEffect(primaryVideoPlayer, secondaryVideoPlayer, pipVideoPlayer, audioPlayerA1, audioPlayerA2) {
        onDispose {
            enhancers.values.forEach { runCatching { it?.release() } }
            enhancers.clear()
            runCatching { primaryVideoPlayer.clearVideoSurface(); primaryVideoPlayer.release() }
            runCatching { secondaryVideoPlayer.clearVideoSurface(); secondaryVideoPlayer.release() }
            runCatching { pipVideoPlayer.clearVideoSurface(); pipVideoPlayer.release() }
            runCatching { audioPlayerA1.release() }
            runCatching { audioPlayerA2.release() }
        }
    }

    // Sync Primary Video ExoPlayer
    LaunchedEffect(activeClip?.id, activeClip?.sourcePath, activeClip?.mediaType, seekGeneration) {
        val frame = activeFrame
        val clip = frame?.span?.clip
        if (clip != null && clip.mediaType == MediaAssetType.VIDEO && File(clip.sourcePath).isFile) {
            val pathChanged = loadedPrimaryPath != clip.sourcePath
            val clipChanged = lastClipId != clip.id
            val userSeeked = lastSyncedSeekGen != seekGeneration
            if (pathChanged) {
                loadedPrimaryPath = clip.sourcePath
                primaryVideoWidth = clip.width
                primaryVideoHeight = clip.height
                primaryVideoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(clip.sourcePath))))
                primaryVideoPlayer.prepare()
            }
            if (pathChanged || clipChanged || userSeeked || !isPlaying) {
                val targetSrc = frame.sourcePositionMs.coerceAtLeast(0L)
                if (pathChanged || clipChanged || abs(primaryVideoPlayer.currentPosition - targetSrc) > 45L) {
                    primaryVideoPlayer.seekTo(targetSrc)
                }
            }
            lastClipId = clip.id
            lastSyncedSeekGen = seekGeneration
        } else {
            primaryVideoPlayer.playWhenReady = false
            lastClipId = clip?.id
            lastSyncedSeekGen = seekGeneration
        }
    }

    // Sync Secondary Video ExoPlayer for simultaneous outgoing transition stream (F08)
    val outgoingClip = outgoingTransitionFrame?.span?.clip
    LaunchedEffect(outgoingClip?.id, outgoingClip?.sourcePath, activeTransition != null, seekGeneration) {
        val frame = outgoingTransitionFrame
        val clip = frame?.span?.clip
        if (activeTransition != null && clip != null && clip.mediaType == MediaAssetType.VIDEO && !clip.reverse && File(clip.sourcePath).isFile) {
            val pathChanged = loadedSecondaryPath != clip.sourcePath
            if (pathChanged) {
                loadedSecondaryPath = clip.sourcePath
                secondaryVideoWidth = clip.width
                secondaryVideoHeight = clip.height
                secondaryVideoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(clip.sourcePath))))
                secondaryVideoPlayer.prepare()
            }
            val targetSrc = frame.sourcePositionMs.coerceAtLeast(0L)
            if (pathChanged || !isPlaying || abs(secondaryVideoPlayer.currentPosition - targetSrc) > 90L) {
                secondaryVideoPlayer.seekTo(targetSrc)
            }
            secondaryVideoPlayer.playbackParameters = PlaybackParameters(clip.safeSpeed)
            val outAudioGain = if (clip.effectiveAudioActive && project.isTrackAudible(TrackId.V1)) {
                (clip.volume * (1f - activeTransition.progress)).coerceIn(0f, 2f)
            } else 0f
            applyBoostedVolume(secondaryVideoPlayer, outAudioGain)
            secondaryVideoPlayer.playWhenReady = isPlaying
        } else {
            secondaryVideoPlayer.playWhenReady = false
        }
    }

    // Sync Primary Video speed (including Speed Curve instantaneous speed!), fade/keyframe volume & play state
    val v1Audible = project.isTrackAudible(TrackId.V1)
    val effectiveVideoAudioVolume = remember(activeFrame, activeClip, activeTransition, v1Audible) {
        if (activeClip == null || !activeClip.effectiveAudioActive || !v1Audible) {
            0f
        } else {
            val offset = activeFrame.offsetInClipMs
            val dur = activeClip.timelineDurationMs.coerceAtLeast(1L)
            var gain = KeyframeEvaluator.evaluate(activeClip.keyframes, KeyframeProperty.VOLUME, offset, activeClip.volume)
                .coerceIn(0f, 2f)
            if (activeClip.fadeInMs > 0L && offset < activeClip.fadeInMs) {
                gain *= (offset.toFloat() / activeClip.fadeInMs.toFloat()).coerceIn(0f, 1f)
            }
            val rem = (dur - offset).coerceAtLeast(0L)
            if (activeClip.fadeOutMs > 0L && rem < activeClip.fadeOutMs) {
                gain *= (rem.toFloat() / activeClip.fadeOutMs.toFloat()).coerceIn(0f, 1f)
            }
            if (activeTransition != null && activeTransition.incomingClip.id == activeClip.id) {
                gain *= activeTransition.progress.coerceIn(0f, 1f)
            }
            gain.coerceIn(0f, 2f)
        }
    }
    val currentPlaybackSpeed = remember(activeFrame, activeClip) {
        if (activeClip == null) 1f
        else if (activeClip.hasSpeedCurve) {
            SpeedCurveMapper.speedAtTimelineOffset(activeFrame.offsetInClipMs, activeClip.sourceSpanMs, activeClip.effectiveSpeedCurve)
        } else activeClip.safeSpeed
    }

    LaunchedEffect(isPlaying, activeClip?.id, currentPlaybackSpeed, activeClip?.reverse, effectiveVideoAudioVolume) {
        if (activeClip != null && activeClip.mediaType == MediaAssetType.VIDEO) {
            primaryVideoPlayer.playbackParameters = PlaybackParameters(currentPlaybackSpeed.coerceIn(0.25f, 4f))
            applyBoostedVolume(primaryVideoPlayer, effectiveVideoAudioVolume)
            primaryVideoPlayer.playWhenReady = isPlaying && !activeClip.reverse
        } else {
            primaryVideoPlayer.playWhenReady = false
        }
    }

    // Real-time Reverse Video Frame Decoder (when activeClip.reverse == true, fixes F08!)
    var reverseFrameBitmap by remember(activeClip?.id) { mutableStateOf<Bitmap?>(null) }
    if (activeClip != null && activeClip.mediaType == MediaAssetType.VIDEO && activeClip.reverse) {
        val samplePos = activeFrame.sourcePositionMs
        LaunchedEffect(activeClip.sourcePath, samplePos / 70L) {
            reverseFrameBitmap = MediaPreviewEngine.loadVideoFrameAt(
                path = activeClip.sourcePath,
                positionMs = samplePos,
                targetHeightPx = 420,
                exactFrame = true,
            )
        }
    }

    // Active Video PiP ExoPlayer sync (real continuous video instead of 500ms thumbnail slideshow, F08/F10!)
    val visibleOverlays = remember(resolvedTimeline.visibleOverlays, playheadMs) {
        resolvedTimeline.visibleOverlays.filter { playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs }
    }
    val activeVideoPip = remember(visibleOverlays) {
        visibleOverlays.firstOrNull { it.mediaType == MediaAssetType.VIDEO }
    }
    val v2Audible = project.isTrackAudible(TrackId.V2)
    LaunchedEffect(activeVideoPip?.id, activeVideoPip?.sourcePath, isPlaying, seekGeneration, v2Audible, activeVideoPip?.muted, activeVideoPip?.volume) {
        if (activeVideoPip != null && File(activeVideoPip.sourcePath).isFile) {
            val pathChanged = loadedPipPath != activeVideoPip.sourcePath
            if (pathChanged) {
                loadedPipPath = activeVideoPip.sourcePath
                pipVideoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(activeVideoPip.sourcePath))))
                pipVideoPlayer.prepare()
            }
            val expectedSrc = activeVideoPip.trimStartMs + (playheadMs - activeVideoPip.timelineStartMs).coerceAtLeast(0L)
            if (pathChanged || !isPlaying || abs(pipVideoPlayer.currentPosition - expectedSrc) > 160L) {
                pipVideoPlayer.seekTo(expectedSrc.coerceAtLeast(0L))
            }
            val pipGain = if (activeVideoPip.effectiveAudioActive && v2Audible) activeVideoPip.volume else 0f
            applyBoostedVolume(pipVideoPlayer, pipGain)
            pipVideoPlayer.playWhenReady = isPlaying
        } else {
            pipVideoPlayer.playWhenReady = false
        }
    }

    // Multi-Track Concurrent Audio Sync: A1 (BGM) AND A2 (Voice/SFX) simultaneously! (fixes F09!)
    val a1Audible = project.isTrackAudible(TrackId.A1)
    val a2Audible = project.isTrackAudible(TrackId.A2)
    val activeAudioA1 = remember(project.audioClips, playheadMs, a1Audible) {
        if (!a1Audible) null else project.audioClips.firstOrNull {
            it.trackIndex == 0 && it.effectiveAudioActive && playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs
        }
    }
    val activeAudioA2 = remember(project.audioClips, playheadMs, a2Audible) {
        if (!a2Audible) null else project.audioClips.firstOrNull {
            it.trackIndex != 0 && it.effectiveAudioActive && playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs
        }
    }

    fun computeAudioGain(audio: AudioClip?, duckedByVoice: Boolean): Float {
        if (audio == null) return 0f
        val offset = (playheadMs - audio.timelineStartMs).coerceAtLeast(0L)
        val dur = audio.timelineDurationMs.coerceAtLeast(1L)
        var gain = KeyframeEvaluator.evaluate(audio.keyframes, KeyframeProperty.VOLUME, offset, audio.volume)
            .coerceIn(0f, 2f)
        if (audio.fadeInMs > 0L && offset < audio.fadeInMs) {
            gain *= (offset.toFloat() / audio.fadeInMs.toFloat()).coerceIn(0f, 1f)
        }
        val rem = (dur - offset).coerceAtLeast(0L)
        if (audio.fadeOutMs > 0L && rem < audio.fadeOutMs) {
            gain *= (rem.toFloat() / audio.fadeOutMs.toFloat()).coerceIn(0f, 1f)
        }
        if (duckedByVoice && audio.duckingEnabled) {
            gain *= 0.28f
        }
        return gain.coerceIn(0f, 2f)
    }

    val effectiveGainA1 = computeAudioGain(activeAudioA1, duckedByVoice = activeAudioA2 != null)
    val effectiveGainA2 = computeAudioGain(activeAudioA2, duckedByVoice = false)

    LaunchedEffect(activeAudioA1?.id, activeAudioA1?.sourcePath, isPlaying, seekGeneration) {
        if (activeAudioA1 != null && !activeAudioA1.reverse && File(activeAudioA1.sourcePath).isFile) {
            val pathChanged = loadedAudioA1Path != activeAudioA1.sourcePath
            if (pathChanged) {
                loadedAudioA1Path = activeAudioA1.sourcePath
                audioPlayerA1.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(activeAudioA1.sourcePath))))
                audioPlayerA1.prepare()
            }
            val expectedSrc = activeAudioA1.trimStartMs + ((playheadMs - activeAudioA1.timelineStartMs) * activeAudioA1.safeSpeed).toLong()
            if (pathChanged || !isPlaying || abs(audioPlayerA1.currentPosition - expectedSrc) > 180L) {
                audioPlayerA1.seekTo(expectedSrc.coerceAtLeast(0L))
            }
            audioPlayerA1.playbackParameters = PlaybackParameters(activeAudioA1.safeSpeed)
            audioPlayerA1.playWhenReady = isPlaying
        } else {
            audioPlayerA1.playWhenReady = false
        }
    }
    LaunchedEffect(effectiveGainA1) { applyBoostedVolume(audioPlayerA1, effectiveGainA1) }

    LaunchedEffect(activeAudioA2?.id, activeAudioA2?.sourcePath, isPlaying, seekGeneration) {
        if (activeAudioA2 != null && !activeAudioA2.reverse && File(activeAudioA2.sourcePath).isFile) {
            val pathChanged = loadedAudioA2Path != activeAudioA2.sourcePath
            if (pathChanged) {
                loadedAudioA2Path = activeAudioA2.sourcePath
                audioPlayerA2.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(activeAudioA2.sourcePath))))
                audioPlayerA2.prepare()
            }
            val expectedSrc = activeAudioA2.trimStartMs + ((playheadMs - activeAudioA2.timelineStartMs) * activeAudioA2.safeSpeed).toLong()
            if (pathChanged || !isPlaying || abs(audioPlayerA2.currentPosition - expectedSrc) > 180L) {
                audioPlayerA2.seekTo(expectedSrc.coerceAtLeast(0L))
            }
            audioPlayerA2.playbackParameters = PlaybackParameters(activeAudioA2.safeSpeed)
            audioPlayerA2.playWhenReady = isPlaying
        } else {
            audioPlayerA2.playWhenReady = false
        }
    }
    LaunchedEffect(effectiveGainA2) { applyBoostedVolume(audioPlayerA2, effectiveGainA2) }

    // Master 60fps Choreographer-synced playback clock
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
                !clip.hasSpeedCurve &&
                loadedPrimaryPath == clip.sourcePath &&
                primaryVideoPlayer.playbackState == Player.STATE_READY &&
                primaryVideoPlayer.isPlaying
            ) {
                val playerPos = primaryVideoPlayer.currentPosition
                val mappedTimeline = frame.span.startMs +
                    ((playerPos - clip.trimStartMs).toDouble() / clip.safeSpeed.toDouble()).toLong()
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

    val targetRatio = remember(project.canvasAspect, project.videoClips.firstOrNull()?.width, project.videoClips.firstOrNull()?.height) {
        when (project.canvasAspect) {
            CanvasAspectRatio.ORIGINAL -> {
                val c = project.videoClips.firstOrNull()
                if (c != null && c.width > 0 && c.height > 0) {
                    (c.width.toFloat() / c.height.toFloat()).coerceIn(0.45f, 2.5f)
                } else 16f / 9f
            }
            else -> project.canvasAspect.ratioWidth.toFloat() / project.canvasAspect.ratioHeight.toFloat()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0C0E13))
            .pointerInput(Unit) { detectTapGestures { onTapEmptyCanvas() } },
        contentAlignment = Alignment.Center,
    ) {
        if (project.videoClips.isEmpty() && project.audioClips.isEmpty() && project.overlayClips.isEmpty() && project.textOverlays.isEmpty()) {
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

                // Main Track V1 (hidden if track V1 hidden; shows canvas background during tail extension!)
                if (!project.isTrackHidden(TrackId.V1) && activeClip != null && activeFrame != null) {
                    // 1. Outgoing transition layer rendered underneath during active transition (TRUE dual-stream! F08)
                    if (activeTransition != null && outgoingTransitionFrame != null) {
                        val outClip = outgoingTransitionFrame.span.clip
                        val outShiftX = when (activeTransition.transition) {
                            ClipTransition.SLIDE_LEFT -> -activeTransition.progress * canvasW
                            else -> 0f
                        }
                        val outShiftY = when (activeTransition.transition) {
                            ClipTransition.SLIDE_UP -> -activeTransition.progress * canvasH
                            else -> 0f
                        }
                        val outAlpha = when (activeTransition.transition) {
                            ClipTransition.FADE, ClipTransition.DISSOLVE -> (1f - activeTransition.progress).coerceIn(0f, 1f)
                            else -> 1f
                        }
                        MainClipLayer(
                            clip = outClip,
                            frame = outgoingTransitionFrame,
                            player = secondaryVideoPlayer,
                            reverseBitmap = null,
                            videoWidth = secondaryVideoWidth,
                            videoHeight = secondaryVideoHeight,
                            canvasW = canvasW,
                            canvasH = canvasH,
                            targetRatio = targetRatio,
                            blurBackground = project.canvasBlurBackground,
                            compareOriginal = compareOriginal,
                            extraAlpha = outAlpha,
                            extraTranslationX = outShiftX,
                            extraTranslationY = outShiftY,
                            extraScale = 1f,
                            transitionClipShape = null,
                        )
                    }

                    // 2. Incoming / Active main clip layer with real geometric transition clip & animation
                    val transMod = remember(activeTransition, activeClip.id, canvasW, canvasH) {
                        computeIncomingTransitionVisuals(activeTransition, activeClip.id, canvasW, canvasH)
                    }
                    MainClipLayer(
                        clip = activeClip,
                        frame = activeFrame,
                        player = primaryVideoPlayer,
                        reverseBitmap = if (activeClip.reverse) reverseFrameBitmap else null,
                        videoWidth = primaryVideoWidth,
                        videoHeight = primaryVideoHeight,
                        canvasW = canvasW,
                        canvasH = canvasH,
                        targetRatio = targetRatio,
                        blurBackground = project.canvasBlurBackground,
                        compareOriginal = compareOriginal,
                        extraAlpha = transMod.alpha,
                        extraTranslationX = transMod.offsetX,
                        extraTranslationY = transMod.offsetY,
                        extraScale = transMod.scale,
                        transitionClipShape = transMod.clipShape,
                    )
                }

                // Active Picture-in-Picture Overlays (with real ExoPlayer video, masks, blend modes, keyframes!)
                visibleOverlays.forEach { overlay ->
                    DraggablePipOverlay(
                        overlay = overlay,
                        playheadMs = playheadMs,
                        canvasW = canvasW,
                        canvasH = canvasH,
                        selected = selection.kind == SelectionKind.OVERLAY_CLIP && selection.itemId == overlay.id,
                        videoPlayer = if (overlay.id == activeVideoPip?.id) pipVideoPlayer else null,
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

                // Active Text / Subtitle Overlays (Half-open [start, end), canvas-pixel WYSIWYG + real stroke! F07)
                val visibleTexts = remember(resolvedTimeline.visibleTexts, playheadMs) {
                    resolvedTimeline.visibleTexts.filter { playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs }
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

                // Rule-of-thirds composition grid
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

                // Magnetic alignment guides
                if (guideState.snapCenterX || guideState.snapCenterY || guideState.snapSubtitleY) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                        val guideColor = Color(0xFF38BDF8)
                        if (guideState.snapCenterX) {
                            drawLine(guideColor, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 2f, pathEffect = dash)
                        }
                        if (guideState.snapCenterY) {
                            drawLine(guideColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 2f, pathEffect = dash)
                        }
                        if (guideState.snapSubtitleY) {
                            val y = size.height * 0.85f
                            drawLine(Color(0xFFFBBF24), Offset(0f, y), Offset(size.width, y), 2f, pathEffect = dash)
                        }
                    }
                }

                // Status badges (Compare Original / Reverse Preview / Tail Canvas)
                Row(
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (compareOriginal) {
                        StageStatusPill("原图对比中")
                    }
                    if (activeClip?.reverse == true) {
                        StageStatusPill("倒放逐帧预览")
                    }
                    if (activeClip == null && project.totalDurationMs > 0L) {
                        StageStatusPill("尾部纯画布延展")
                    }
                }
            }
        }

        // Top-right preview controls with accessible 44dp touch areas
        if (project.totalDurationMs > 0L) {
            val hasGrading = activeClip != null && (activeClip.filterPreset != FilterPreset.NONE || !activeClip.colorGrade.isNeutral)
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                    contentDescription = "截取当前合成画面为封面",
                    active = false,
                    onClick = onCaptureCover,
                )
            }
        }

        // Fullscreen bottom playback & scrubber HUD
        if (isFullscreen && project.totalDurationMs > 0L) {
            Surface(
                color = Color.Black.copy(alpha = 0.74f),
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
                            IconButton(onClick = { onStepSeconds(-1_000L) }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.Outlined.SkipPrevious, "后退 1 秒", tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                            FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(44.dp)) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (isPlaying) "暂停" else "播放",
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            IconButton(onClick = { onStepSeconds(1_000L) }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.Outlined.SkipNext, "前进 1 秒", tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                        }
                        IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.FullscreenExit, "退出全屏", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}

private data class TransitionVisualMod(
    val alpha: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val clipShape: androidx.compose.ui.graphics.Shape? = null,
)

private fun computeIncomingTransitionVisuals(
    activeTransition: ActiveTransitionState?,
    activeClipId: String,
    canvasW: Float,
    canvasH: Float,
): TransitionVisualMod {
    if (activeTransition == null || activeTransition.incomingClip.id != activeClipId) {
        return TransitionVisualMod()
    }
    val p = activeTransition.progress.coerceIn(0f, 1f)
    return when (activeTransition.transition) {
        ClipTransition.NONE -> TransitionVisualMod()
        ClipTransition.FADE, ClipTransition.DISSOLVE -> TransitionVisualMod(alpha = p)
        ClipTransition.SLIDE_LEFT -> TransitionVisualMod(offsetX = (1f - p) * canvasW)
        ClipTransition.SLIDE_UP -> TransitionVisualMod(offsetY = (1f - p) * canvasH)
        ClipTransition.ZOOM_IN -> TransitionVisualMod(alpha = p, scale = 0.72f + 0.28f * p)
        ClipTransition.WIPE_LEFT -> TransitionVisualMod(
            clipShape = GenericShape { size, _ ->
                addRect(Rect(size.width * (1f - p), 0f, size.width, size.height))
            },
        )
        ClipTransition.WIPE_RIGHT -> TransitionVisualMod(
            clipShape = GenericShape { size, _ ->
                addRect(Rect(0f, 0f, size.width * p, size.height))
            },
        )
        ClipTransition.CIRCLE_OPEN -> TransitionVisualMod(
            clipShape = GenericShape { size, _ ->
                val maxR = hypot(size.width / 2f, size.height / 2f) * 1.05f
                val r = maxR * p
                addOval(Rect(size.width / 2f - r, size.height / 2f - r, size.width / 2f + r, size.height / 2f + r))
            },
        )
        ClipTransition.RADIAL -> TransitionVisualMod(
            clipShape = GenericShape { size, _ ->
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = hypot(cx, cy) * 1.2f
                moveTo(cx, cy)
                arcTo(Rect(cx - r, cy - r, cx + r, cy + r), -90f, 360f * p, false)
                close()
            },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MainClipLayer(
    clip: VideoClip,
    frame: ActiveClipFrame,
    player: ExoPlayer,
    reverseBitmap: Bitmap?,
    videoWidth: Int,
    videoHeight: Int,
    canvasW: Float,
    canvasH: Float,
    targetRatio: Float,
    blurBackground: Boolean,
    compareOriginal: Boolean,
    extraAlpha: Float,
    extraTranslationX: Float,
    extraTranslationY: Float,
    extraScale: Float,
    transitionClipShape: androidx.compose.ui.graphics.Shape?,
) {
    val colorMatrix = remember(clip.colorGrade, clip.filterPreset, clip.filterIntensity, compareOriginal) {
        if (compareOriginal) androidx.compose.ui.graphics.ColorMatrix()
        else MediaPreviewEngine.buildPreviewColorMatrix(clip.colorGrade, clip.filterPreset, clip.filterIntensity)
    }
    val resolvedColor = remember(clip.colorGrade, clip.filterPreset, clip.filterIntensity, compareOriginal) {
        if (compareOriginal) null else MediaRenderPlan.resolveColor(clip.colorGrade, clip.filterPreset, clip.filterIntensity)
    }
    val transform = clip.transform.normalized()
    val offsetMs = frame.offsetInClipMs

    // Keyframe-interpolated transform & opacity (identical to MediaProjectCompiler!)
    val kfScale = KeyframeEvaluator.evaluate(clip.keyframes, KeyframeProperty.SCALE, offsetMs, transform.scale)
    val kfOffX = KeyframeEvaluator.evaluate(clip.keyframes, KeyframeProperty.OFFSET_X, offsetMs, transform.offsetX)
    val kfOffY = KeyframeEvaluator.evaluate(clip.keyframes, KeyframeProperty.OFFSET_Y, offsetMs, transform.offsetY)
    val kfRot = KeyframeEvaluator.evaluate(clip.keyframes, KeyframeProperty.ROTATION, offsetMs, transform.rotationDegrees.toFloat())
    val kfOpacity = KeyframeEvaluator.evaluate(clip.keyframes, KeyframeProperty.OPACITY, offsetMs, clip.opacity)

    val clipAlpha = remember(offsetMs, clip.timelineDurationMs, clip.videoFadeInMs, clip.videoFadeOutMs, kfOpacity, extraAlpha) {
        var a = kfOpacity.coerceIn(0f, 1f) * extraAlpha.coerceIn(0f, 1f)
        val dur = clip.timelineDurationMs.coerceAtLeast(1L)
        if (clip.videoFadeInMs > 0L && offsetMs < clip.videoFadeInMs) {
            a *= (offsetMs.toFloat() / clip.videoFadeInMs.toFloat()).coerceIn(0f, 1f)
        }
        val rem = (dur - offsetMs).coerceAtLeast(0L)
        if (clip.videoFadeOutMs > 0L && rem < clip.videoFadeOutMs) {
            a *= (rem.toFloat() / clip.videoFadeOutMs.toFloat()).coerceIn(0f, 1f)
        }
        a.coerceIn(0f, 1f)
    }

    val rawW = if (clip.mediaType == MediaAssetType.VIDEO && videoWidth > 0) videoWidth else clip.width
    val rawH = if (clip.mediaType == MediaAssetType.VIDEO && videoHeight > 0) videoHeight else clip.height
    val rotatedRatio = remember(rawW, rawH, transform.rotationDegrees, transform.crop) {
        val crop = transform.crop
        val cw = (rawW * ((crop?.right ?: 1f) - (crop?.left ?: 0f))).coerceAtLeast(1f)
        val ch = (rawH * ((crop?.bottom ?: 1f) - (crop?.top ?: 0f))).coerceAtLeast(1f)
        val isSwapped = transform.rotationDegrees == 90 || transform.rotationDegrees == 270
        val effectiveW = if (isSwapped) ch else cw
        val effectiveH = if (isSwapped) cw else ch
        (effectiveW / effectiveH).coerceIn(0.25f, 4.0f)
    }

    // Accurate non-center crop scale + offset compensation (fixes F06!)
    val crop = transform.crop
    val cropWFrac = ((crop?.right ?: 1f) - (crop?.left ?: 0f)).coerceIn(0.1f, 1f)
    val cropHFrac = ((crop?.bottom ?: 1f) - (crop?.top ?: 0f)).coerceIn(0.1f, 1f)
    val cropCenterX = if (crop != null) (crop.left + crop.right) / 2f else 0.5f
    val cropCenterY = if (crop != null) (crop.top + crop.bottom) / 2f else 0.5f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (transitionClipShape != null) Modifier.clip(transitionClipShape) else Modifier)
            .graphicsLayer {
                alpha = clipAlpha
                translationX = extraTranslationX
                translationY = extraTranslationY
                scaleX = extraScale
                scaleY = extraScale
            },
        contentAlignment = Alignment.Center,
    ) {
        if (blurBackground) {
            AsyncImage(
                model = File(clip.sourcePath),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(20.dp).alpha(0.72f),
            )
        }

        // Foreground transformed content matching unified canvas math (supports scale<1, =1, >1 + offsetX/Y!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = kfOffX * canvasW
                    translationY = kfOffY * canvasH
                    scaleX = kfScale * (if (transform.flipHorizontal) -1f else 1f)
                    scaleY = kfScale * (if (transform.flipVertical) -1f else 1f)
                    rotationZ = kfRot
                },
            contentAlignment = Alignment.Center,
        ) {
            // Apply accurate source crop box when cropped
            Box(
                modifier = Modifier
                    .aspectRatio(rotatedRatio, matchHeightConstraintsFirst = rotatedRatio < targetRatio)
                    .clipToBounds(),
                contentAlignment = Alignment.Center,
            ) {
                val innerCropMod = if (crop != null) {
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val sx = 1f / cropWFrac
                            val sy = 1f / cropHFrac
                            scaleX = sx
                            scaleY = sy
                            translationX = (0.5f - cropCenterX) * size.width * sx
                            translationY = (0.5f - cropCenterY) * size.height * sy
                        }
                } else {
                    Modifier.fillMaxSize()
                }

                when {
                    clip.mediaType == MediaAssetType.IMAGE -> {
                        AsyncImage(
                            model = File(clip.sourcePath),
                            contentDescription = clip.displayName,
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.colorMatrix(colorMatrix),
                            modifier = innerCropMod.then(
                                if (!compareOriginal && clip.colorGrade.blur > 0.02f) {
                                    Modifier.blur((clip.colorGrade.blur * 14f).dp)
                                } else Modifier,
                            ),
                        )
                    }
                    clip.reverse && reverseBitmap != null -> {
                        Image(
                            bitmap = reverseBitmap.asImageBitmap(),
                            contentDescription = clip.displayName,
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.colorMatrix(colorMatrix),
                            modifier = innerCropMod.then(
                                if (!compareOriginal && clip.colorGrade.blur > 0.02f) {
                                    Modifier.blur((clip.colorGrade.blur * 14f).dp)
                                } else Modifier,
                            ),
                        )
                    }
                    else -> {
                        val hasColorGrading = !compareOriginal && (clip.filterPreset != FilterPreset.NONE || !clip.colorGrade.isNeutral)
                        val androidMatrix = remember(colorMatrix, hasColorGrading) {
                            if (hasColorGrading) MediaPreviewEngine.toAndroidColorMatrix(colorMatrix) else null
                        }
                        val blurStrength = if (compareOriginal) 0f else clip.colorGrade.blur

                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    isOpaque = false
                                    player.setVideoTextureView(this)
                                }
                            },
                            update = { textureView ->
                                player.setVideoTextureView(textureView)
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
                            modifier = innerCropMod,
                        )

                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !compareOriginal) {
                            LiveVideoFilterTintOverlay(clip.filterPreset, clip.filterIntensity, clip.colorGrade)
                        }
                    }
                }
            }
        }

        // Vignette radial overlay from shared MediaRenderPlan
        val effectiveVignette = resolvedColor?.vignette ?: 0f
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
}

@Composable
private fun StageStatusPill(text: String) {
    Surface(
        shape = KiyoriUiShapes.pill,
        color = Color.Black.copy(alpha = 0.68f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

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
            .height(26.dp)
            .semantics { contentDescription = "视频总览进度条" }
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

            drawRoundRect(
                color = trackBg,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = radius,
            )

            if (totalMs > 0L) {
                val frac = (playheadMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                val fillW = size.width * frac

                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = primaryColor,
                        topLeft = Offset(0f, cy - trackH / 2f),
                        size = Size(fillW, trackH),
                        cornerRadius = radius,
                    )
                }

                for (i in 1 until spans.size) {
                    val seamX = (spans[i].startMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = cutTickColor,
                        start = Offset(seamX, cy - trackH * 1.15f),
                        end = Offset(seamX, cy + trackH * 1.15f),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }

                project.markers.forEach { marker ->
                    val mx = (marker.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) * size.width
                    val mColor = when (marker.kind) {
                        "beat" -> Color(0xFFF59E0B)
                        "scene" -> Color(0xFF06B6D4)
                        else -> Color(0xFFA855F7)
                    }
                    drawCircle(color = mColor, radius = 2.6.dp.toPx(), center = Offset(mx, cy - trackH - 3.dp.toPx()))
                }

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
    // 42dp touch container around 34dp visual pill for comfortable mobile hit target (F28)
    Box(
        modifier = Modifier.size(42.dp).clickable(onClick = onClick).semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = KiyoriUiShapes.pill,
            color = if (active) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.56f),
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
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

@OptIn(UnstableApi::class)
@Composable
private fun DraggablePipOverlay(
    overlay: OverlayClip,
    playheadMs: Long,
    canvasW: Float,
    canvasH: Float,
    selected: Boolean,
    videoPlayer: ExoPlayer?,
    onSelect: () -> Unit,
    onBeginGesture: () -> Unit,
    onCommitGesture: (String) -> Unit,
    onMove: (Float, Float) -> Unit,
    onResize: (Float) -> Unit,
    onDelete: () -> Unit,
) {
    val density = LocalDensity.current
    val localOffsetMs = (playheadMs - overlay.timelineStartMs).coerceAtLeast(0L)
    val kfX = KeyframeEvaluator.evaluate(overlay.keyframes, KeyframeProperty.OFFSET_X, localOffsetMs, overlay.normalizedX).coerceIn(0f, 1f)
    val kfY = KeyframeEvaluator.evaluate(overlay.keyframes, KeyframeProperty.OFFSET_Y, localOffsetMs, overlay.normalizedY).coerceIn(0f, 1f)
    val kfWFrac = KeyframeEvaluator.evaluate(overlay.keyframes, KeyframeProperty.WIDTH_FRACTION, localOffsetMs, overlay.widthFraction).coerceIn(0.1f, 1f)
    val kfOpacity = KeyframeEvaluator.evaluate(overlay.keyframes, KeyframeProperty.OPACITY, localOffsetMs, overlay.opacity).coerceIn(0.05f, 1f)
    val kfRot = KeyframeEvaluator.evaluate(overlay.keyframes, KeyframeProperty.ROTATION, localOffsetMs, overlay.rotationDegrees)

    val pipW = canvasW * kfWFrac
    val pipH = (pipW / overlay.aspectRatio).coerceIn(24f, canvasH)
    val xPx = (kfX * canvasW - pipW / 2f).roundToInt()
    val yPx = (kfY * canvasH - pipH / 2f).roundToInt()
    val wDp = with(density) { pipW.toDp() }
    val hDp = with(density) { pipH.toDp() }
    val cornerDp = with(density) { (minOf(pipW, pipH) * overlay.cornerRadiusFraction.coerceIn(0f, 0.5f)).toDp() }

    val maskClipShape = when (overlay.maskShape) {
        LayerMaskShape.NONE -> RectangleShape
        LayerMaskShape.ROUNDED_RECT -> RoundedCornerShape(cornerDp)
        LayerMaskShape.CIRCLE -> CircleShape
        LayerMaskShape.RECT -> GenericShape { size, _ ->
            addRect(Rect(size.width * 0.08f, size.height * 0.08f, size.width * 0.92f, size.height * 0.92f))
        }
        LayerMaskShape.LINEAR -> RectangleShape
    }
    val composeBlendMode = when (overlay.blendMode) {
        LayerBlendMode.NORMAL -> BlendMode.SrcOver
        LayerBlendMode.SCREEN -> BlendMode.Screen
        LayerBlendMode.MULTIPLY -> BlendMode.Multiply
        LayerBlendMode.OVERLAY -> BlendMode.Overlay
        LayerBlendMode.LIGHTEN -> BlendMode.Lighten
        LayerBlendMode.DARKEN -> BlendMode.Darken
        LayerBlendMode.ADD -> BlendMode.Plus
    }

    val latestX by rememberUpdatedState(overlay.normalizedX)
    val latestY by rememberUpdatedState(overlay.normalizedY)
    val latestWidthFrac by rememberUpdatedState(overlay.widthFraction)

    var fallbackVideoThumb by remember(overlay.id, overlay.sourcePath) { mutableStateOf<Bitmap?>(null) }
    if (overlay.mediaType == MediaAssetType.VIDEO && videoPlayer == null) {
        val samplePos = overlay.trimStartMs + localOffsetMs
        LaunchedEffect(overlay.sourcePath, samplePos / 200L) {
            fallbackVideoThumb = MediaPreviewEngine.loadVideoFrameAt(overlay.sourcePath, samplePos, targetHeightPx = 220)
        }
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(xPx, yPx) }
            .size(wDp, hDp)
            .graphicsLayer {
                alpha = kfOpacity
                rotationZ = kfRot
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, maskClipShape) else Modifier,
            )
            .pointerInput(overlay.id, canvasW, canvasH) { detectTapGestures { onSelect() } }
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
        val contentMod = Modifier
            .fillMaxSize()
            .clip(maskClipShape)
            .then(
                if (overlay.maskShape == LayerMaskShape.LINEAR) {
                    Modifier.drawWithContent {
                        drawContent()
                        val feather = overlay.maskFeather.coerceIn(0.08f, 0.9f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                (1f - feather) to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                } else Modifier,
            )

        when {
            overlay.mediaType == MediaAssetType.VIDEO && videoPlayer != null -> {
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
                    update = { tv -> videoPlayer.setVideoTextureView(tv) },
                    modifier = contentMod,
                )
            }
            overlay.mediaType == MediaAssetType.VIDEO && fallbackVideoThumb != null -> {
                Image(
                    bitmap = fallbackVideoThumb!!.asImageBitmap(),
                    contentDescription = overlay.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = contentMod,
                )
            }
            else -> {
                AsyncImage(
                    model = File(overlay.sourcePath),
                    contentDescription = overlay.displayName,
                    contentScale = ContentScale.Crop,
                    colorFilter = if (overlay.blendMode != LayerBlendMode.NORMAL) {
                        ColorFilter.tint(Color.White, composeBlendMode)
                    } else null,
                    modifier = contentMod,
                )
            }
        }

        if (selected) {
            Surface(
                shape = KiyoriUiShapes.pill,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(3.dp)
                    .size(22.dp)
                    .clickable { onDelete() },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, "删除画中画", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(13.dp))
                }
            }
            Surface(
                shape = KiyoriUiShapes.pill,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .size(24.dp)
                    .pointerInput(overlay.id, canvasW) {
                        detectDragGestures(
                            onDragStart = { onBeginGesture() },
                            onDragEnd = { onCommitGesture("缩放画中画大小") },
                            onDragCancel = { onCommitGesture("缩放画中画大小") },
                        ) { change, dragAmount ->
                            change.consume()
                            val nextFrac = (latestWidthFrac + dragAmount.x / canvasW).coerceIn(0.1f, 1f)
                            onResize(nextFrac)
                        }
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.OpenInFull, "缩放画中画", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(13.dp))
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
    // Shared StudioTextLayoutContract: exact canvas-pixel scale independent of device UI fontScale (fixes F07!)
    val scaleFactor = StudioTextLayoutContract.scaleFactor(canvasW, canvasH)
    val fontSizePx = StudioTextLayoutContract.fontSizePx(item, canvasW, canvasH)
    val canvasFontSp = with(density) { (fontSizePx / density.fontScale).toSp() }
    val hasBg = ((item.backgroundColorArgb ushr 24) and 0xFF) > 0
    val padHDp = with(density) { StudioTextLayoutContract.horizontalPaddingPx(hasBg, scaleFactor).toDp() }
    val padVDp = with(density) { StudioTextLayoutContract.verticalPaddingPx(hasBg, scaleFactor).toDp() }
    val cornerDp = with(density) { StudioTextLayoutContract.cornerRadiusPx(scaleFactor).toDp() }
    val strokePx = StudioTextLayoutContract.strokeWidthPx(item, scaleFactor)
    val strokeAlpha = ((item.strokeColorArgb ushr 24) and 0xFF)

    val anim = StudioTextLayoutContract.evaluateAnimation(
        animation = item.animation,
        elapsedMs = (playheadMs - item.timelineStartMs).coerceAtLeast(0L),
        durationMs = item.durationMs,
        scaleFactor = scaleFactor,
    )

    val boxMaxW = with(density) { (canvasW * StudioTextLayoutContract.MAX_WIDTH_FRACTION).toDp() }
    var measuredContentSize by remember(item.id) { mutableStateOf(IntSize.Zero) }

    val latestX by rememberUpdatedState(item.normalizedX)
    val latestY by rememberUpdatedState(item.normalizedY)
    val latestScale by rememberUpdatedState(item.scale)
    var dragScaleAccum by remember(item.id) { mutableFloatStateOf(0f) }

    val centerX = (item.normalizedX * canvasW).roundToInt()
    val centerY = (item.normalizedY * canvasH + anim.offsetYPx).roundToInt()
    val halfW = if (measuredContentSize.width > 0) measuredContentSize.width / 2 else (canvasW * 0.22f).roundToInt()
    val halfH = if (measuredContentSize.height > 0) measuredContentSize.height / 2 else (20 * scaleFactor).roundToInt()

    Box(modifier = Modifier.fillMaxSize()) {
        // Measure strictly the text content box (selection border NEVER changes padding or shifts content! F07)
        Box(
            modifier = Modifier
                .offset {
                    val x = (centerX - halfW).coerceIn(0, (canvasW - halfW * 2).roundToInt().coerceAtLeast(0))
                    val y = (centerY - halfH).coerceIn(0, (canvasH - halfH * 2).roundToInt().coerceAtLeast(0))
                    IntOffset(x, y)
                }
                .onSizeChanged { measuredContentSize = it }
                .graphicsLayer {
                    alpha = anim.alpha
                    scaleX = anim.scale
                    scaleY = anim.scale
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
                        val nextX = (latestX + dragAmount.x / canvasW).coerceIn(0.05f, 0.95f)
                        val nextY = (latestY + dragAmount.y / canvasH).coerceIn(0.06f, 0.94f)
                        onMove(nextX, nextY)
                    }
                },
        ) {
            Surface(
                shape = RoundedCornerShape(cornerDp),
                color = if (hasBg) Color(item.backgroundColorArgb) else Color.Transparent,
                modifier = Modifier
                    .widthIn(min = 32.dp, max = boxMaxW)
                    .then(
                        if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(cornerDp))
                        else Modifier,
                    ),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = padHDp, vertical = padVDp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Real Stroke pass behind Fill pass matching MediaOverlayRenderer (fixes F07!)
                    if (strokeAlpha > 0 && strokePx > 0.3f) {
                        Text(
                            text = item.text,
                            color = Color(item.strokeColorArgb),
                            fontSize = canvasFontSp,
                            fontWeight = if (item.bold) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                drawStyle = Stroke(width = strokePx, join = StrokeJoin.Round),
                            ),
                        )
                    }
                    Text(
                        text = item.text,
                        color = Color(item.textColorArgb),
                        fontSize = canvasFontSp,
                        fontWeight = if (item.bold) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            shadow = if (!hasBg) Shadow(Color(0x99000000), Offset(0f, 2f * scaleFactor), 4f * scaleFactor) else null,
                        ),
                    )
                }
            }

            if (selected) {
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = (-8).dp, y = (-8).dp)
                        .size(20.dp)
                        .clickable { onDelete() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, "删除文字", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(12.dp))
                    }
                }
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 8.dp, y = 8.dp)
                        .size(22.dp)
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
                                val nextScale = (latestScale + dragAmount.x / 180f).coerceIn(0.4f, 3.0f)
                                onScale(nextScale)
                            }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.OpenInFull, "缩放文字", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
    }
}
