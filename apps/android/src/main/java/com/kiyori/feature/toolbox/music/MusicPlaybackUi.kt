package com.kiyori.feature.toolbox.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriSearchCapsule
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBar
import com.kiyori.ui.components.KiyoriFloatingCapsuleBottomBarItem
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.*

private fun toggleMusic(session: PlayerSession) {
    if (session.music.value.resolving || projectMusicSystem(session.state.value, session.music.value).controls.canPause) session.pauseMusic()
    else if (session.music.value.queue.isNotEmpty() && session.state.value.runtimeState != PlayerRuntimeState.CLOSING) session.resumeMusic()
}

private fun skipNextTrack(session: PlayerSession) {
    val music = session.music.value
    nextMusicIndex(
        music.index,
        music.queue.size,
        if (music.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else music.repeat,
    )?.let(session::playMusicItem)
}

private fun skipPreviousTrack(session: PlayerSession) {
    val music = session.music.value
    if (music.canPrevious()) {
        session.playMusicItem(if (music.index > 0) music.index - 1 else music.queue.lastIndex)
    }
}

/**
 * 隔离高频 `positionSeconds` 的低频播放器状态投影：
 * `MusicBottomBar` / `MusicSongPage` 仅订阅此低频快照，使每秒 4-10 次播放进度刷新
 * 仅触发独立的进度条与歌词高亮叶节点重组，封面、黑胶转盘、流光背景与操作区 0 重组。
 */
@Immutable
internal data class MusicLowFreqPlaybackState(
    val runtimeState: PlayerRuntimeState,
    val presentation: PlayerPresentation,
    val hasMedia: Boolean,
    val paused: Boolean,
    val buffering: Boolean,
    val speed: Double,
    val durationSeconds: Double,
    val requestId: String?,
    val error: String?,
    val companionError: String?,
    val listeningTransition: Boolean,
    val surfaceDetached: Boolean,
    val subtitleText: String,
    val projectionState: PlayerSessionState,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MusicLowFreqPlaybackState) return false
        return runtimeState == other.runtimeState &&
            presentation == other.presentation &&
            hasMedia == other.hasMedia &&
            paused == other.paused &&
            buffering == other.buffering &&
            speed == other.speed &&
            durationSeconds == other.durationSeconds &&
            requestId == other.requestId &&
            error == other.error &&
            companionError == other.companionError &&
            listeningTransition == other.listeningTransition &&
            surfaceDetached == other.surfaceDetached &&
            subtitleText == other.subtitleText
    }

    override fun hashCode(): Int {
        var result = runtimeState.hashCode()
        result = 31 * result + presentation.hashCode()
        result = 31 * result + hasMedia.hashCode()
        result = 31 * result + paused.hashCode()
        result = 31 * result + buffering.hashCode()
        result = 31 * result + speed.hashCode()
        result = 31 * result + durationSeconds.hashCode()
        result = 31 * result + (requestId?.hashCode() ?: 0)
        result = 31 * result + (error?.hashCode() ?: 0)
        result = 31 * result + (companionError?.hashCode() ?: 0)
        result = 31 * result + listeningTransition.hashCode()
        result = 31 * result + surfaceDetached.hashCode()
        result = 31 * result + subtitleText.hashCode()
        return result
    }
}

internal fun projectLowFreqPlaybackState(state: PlayerSessionState): MusicLowFreqPlaybackState =
    MusicLowFreqPlaybackState(
        runtimeState = state.runtimeState,
        presentation = state.presentation,
        hasMedia = state.hasMedia,
        paused = state.paused,
        buffering = state.buffering,
        speed = state.speed,
        durationSeconds = state.durationSeconds,
        requestId = state.request?.requestId,
        error = state.error,
        companionError = state.companionError,
        listeningTransition = state.listeningTransition,
        surfaceDetached = state.surfaceLease.nativeState == PlayerNativeSurfaceState.DETACHED,
        subtitleText = state.subtitleText,
        // 将 positionSeconds 归零后再供低频 projectMusicSystem 计算状态与控制权，保证 equals 严格隔离进度抖动。
        projectionState = state.copy(positionSeconds = 0.0),
    )

@Composable
private fun rememberLowFreqPlaybackState(session: PlayerSession): State<MusicLowFreqPlaybackState> {
    val flow = remember(session) {
        session.state.map(::projectLowFreqPlaybackState).distinctUntilChanged()
    }
    return flow.collectAsStateWithLifecycle(initialValue = projectLowFreqPlaybackState(session.state.value))
}

/** 迷你底栏顶部 2dp 进度条独立叶节点：全底栏仅此 2dp 轨道订阅播放进度。 */
@Composable
private fun MusicBottomBarProgress(
    session: PlayerSession,
    music: MusicPlaybackState,
    resolving: Boolean,
    buffering: Boolean,
    modifier: Modifier = Modifier,
) {
    if (resolving || buffering) {
        LinearProgressIndicator(modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary)
        return
    }
    val progressFlow = remember(session, music) {
        session.state.map { raw ->
            val proj = projectMusicSystem(raw, music)
            if (proj.metadata.durationMillis > 0L) {
                ((proj.positionMillis.toDouble() / proj.metadata.durationMillis) * 500.0).toInt().coerceIn(0, 500) / 500f
            } else 0f
        }.distinctUntilChanged()
    }
    val progress by progressFlow.collectAsStateWithLifecycle(initialValue = 0f)
    LinearProgressIndicator(
        progress = { progress },
        modifier = modifier.fillMaxWidth().height(2.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/**
 * 迷你播放底栏：支持左右滑动手势切歌、实时进度轨道、动态旋转封面与队列计数徽章。
 */
@Composable
internal fun MusicBottomBar(session: PlayerSession, onOpen: () -> Unit, onQueue: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    val lowFreq by rememberLowFreqPlaybackState(session)
    val state = lowFreq.projectionState
    val music by session.music.collectAsStateWithLifecycle()
    val current = music.queue.getOrNull(music.index)
    val track = workspace.localTrack(MusicWorkspace.track(current))
    val projection = projectMusicSystem(state, music)
    val owns = projection.ownsRuntime
    val playing = projection.status == MusicSystemStatus.PLAYING
    val reducedMotion = rememberKiyoriReducedMotion()

    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = dragOffsetX,
        animationSpec = if (reducedMotion) snap() else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "miniPlayerSwipe",
    )

    val miniRotation = remember { Animatable(0f) }
    LaunchedEffect(playing, reducedMotion, current?.requestId) {
        if (playing && !reducedMotion) {
            while (isActive) {
                miniRotation.animateTo(miniRotation.value + 360f, tween(20_000, easing = LinearEasing))
                miniRotation.snapTo(miniRotation.value % 360f)
            }
        }
    }

    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(
        color = mist.chromeFill,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(
                thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                color = mist.chromeHairline,
            )
        Box {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(music.queue.size, music.index, music.repeat) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        dragOffsetX < -72f && music.canNext() -> skipNextTrack(session)
                                        dragOffsetX > 72f && music.canPrevious() -> skipPreviousTrack(session)
                                    }
                                    dragOffsetX = 0f
                                },
                                onDragCancel = { dragOffsetX = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragOffsetX = (dragOffsetX + dragAmount * 0.45f).coerceIn(-110f, 110f)
                                },
                            )
                        }
                        .clickable(onClick = onOpen)
                        .padding(horizontal = KiyoriBottomBarGeometry.horizontalPadding.dp)
                        .heightIn(min = KiyoriBottomBarGeometry.contentHeight.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                            .size(38.dp)
                            .rotate(if (playing && !reducedMotion) miniRotation.value else 0f)
                            .clip(CircleShape),
                    ) {
                        MusicCover(track?.cover.orEmpty(), Modifier.fillMaxSize(), track?.localUri.orEmpty())
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .offset { IntOffset((animatedOffsetX * 0.65f).roundToInt(), 0) }
                            .padding(start = 10.dp, end = 4.dp),
                    ) {
                        Text(
                            track?.title ?: current?.title ?: "未在播放",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val subError = music.error ?: state.error.takeIf { owns }
                        Text(
                            subError
                                ?: if (music.resolving) "正在解析音源…"
                                else if (state.hasMedia && state.presentation != PlayerPresentation.AUDIO_ONLY && current != null) "视频播放中 · 点击播放恢复音乐"
                                else current?.artist?.takeIf { it.isNotBlank() } ?: "选择喜欢的歌曲",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (subError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val actionModifier = Modifier.size(48.dp)
                    val iconModifier = Modifier.size(KiyoriBottomBarGeometry.icon.dp)
                    val colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(
                        onClick = { toggleMusic(session) },
                        enabled = current != null && state.runtimeState != PlayerRuntimeState.CLOSING,
                        modifier = actionModifier,
                        colors = colors,
                    ) {
                        Icon(
                            if (music.resolving) Icons.Outlined.Close else if (projection.controls.canPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (music.resolving) "取消解析" else if (projection.controls.canPause) "暂停" else "播放",
                            iconModifier,
                            tint = if (projection.controls.canPause) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { skipNextTrack(session) },
                        enabled = music.canNext(),
                        modifier = actionModifier,
                        colors = colors,
                    ) {
                        Icon(Icons.Rounded.SkipNext, "下一首", iconModifier)
                    }
                    IconButton(onClick = onQueue, modifier = actionModifier, colors = colors) {
                        Icon(Icons.AutoMirrored.Outlined.QueueMusic, "播放队列", iconModifier)
                    }
                }
            }
            MusicBottomBarProgress(
                session = session,
                music = music,
                resolving = music.resolving,
                buffering = projection.status == MusicSystemStatus.BUFFERING,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        }
    }
}

/** 逼真黑胶唱片转盘组件（唱片纹路 + 封面中心标 + 播放/暂停联动金属唱臂）。 */
@Composable
private fun MusicVinylTurntable(
    coverUrl: String,
    localUri: String,
    size: Dp,
    playing: Boolean,
    rotationDegrees: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val armAngle by animateFloatAsState(
        targetValue = if (playing) 4f else -24f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "vinylToneArm",
    )
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // 黑胶外盘与纹路
        Box(
            Modifier
                .fillMaxSize(0.92f)
                .shadow(if (playing) 22.dp else 10.dp, CircleShape, ambientColor = accentColor, spotColor = accentColor)
                .rotate(rotationDegrees)
                .clip(CircleShape)
                .background(Color(0xFF141519)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val maxR = this.size.minDimension / 2f
                // 光泽反光扇面
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to Color.White.copy(alpha = 0.04f),
                        0.15f to Color.White.copy(alpha = 0.14f),
                        0.32f to Color.Transparent,
                        0.50f to Color.White.copy(alpha = 0.04f),
                        0.66f to Color.White.copy(alpha = 0.14f),
                        0.84f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = 0.04f),
                        center = center,
                    ),
                    radius = maxR * 0.98f,
                    center = center,
                )
                // 细腻唱片音轨环
                for (ring in 1..6) {
                    val r = maxR * (0.64f + ring * 0.052f)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.07f),
                        radius = r,
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
                // 外圈微光描边
                drawCircle(
                    color = accentColor.copy(alpha = 0.32f),
                    radius = maxR - 1.dp.toPx(),
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            // 中央专辑封面
            Box(
                Modifier
                    .fillMaxSize(0.62f)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                MusicCover(coverUrl, Modifier.fillMaxSize(), localUri)
                // 唱片中心轴孔
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1A1C22))
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.72f)),
                )
            }
        }

        // 右上角联动唱臂
        Canvas(
            Modifier
                .align(Alignment.TopEnd)
                .size(size * 0.42f)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.76f, 0.18f)
                    rotationZ = armAngle
                },
        ) {
            val pivot = Offset(this.size.width * 0.76f, this.size.height * 0.18f)
            val elbow = Offset(this.size.width * 0.56f, this.size.height * 0.64f)
            val stylus = Offset(this.size.width * 0.32f, this.size.height * 0.86f)
            drawLine(Color(0xFFD5D9E2), pivot, elbow, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color(0xFFB8BECB), elbow, stylus, strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color(0xFFE9ECF2), radius = 9.dp.toPx(), center = pivot)
            drawCircle(Color(0xFF3E424D), radius = 4.dp.toPx(), center = pivot)
            drawCircle(accentColor, radius = 4.5.dp.toPx(), center = stylus)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.MusicSongPage(
    session: PlayerSession,
    workspace: MusicWorkspace,
    onBack: () -> Unit,
    onVideoOpened: () -> Unit,
    onQueue: () -> Unit,
    onMenu: (MusicTrack) -> Unit,
    onDownload: (MusicTrack) -> Unit,
    onComments: (MusicTrack) -> Unit,
    visible: Boolean = true,
    onFeedback: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalKiyoriResolvedAppearance.current?.config?.hapticsEnabled != false
    val mist = kiyoriMistBackdropColors()
    val lowFreq by rememberLowFreqPlaybackState(session)
    val state = lowFreq.projectionState
    val reducedMotion = rememberKiyoriReducedMotion()
    val music by session.music.collectAsStateWithLifecycle()
    val request = music.queue.getOrNull(music.index)
    val track = workspace.localTrack(MusicWorkspace.track(request))
    val projection = projectMusicSystem(state, music)
    val owns = projection.ownsRuntime
    val playing = projection.status == MusicSystemStatus.PLAYING
    val listening = request?.isVideoListening == true
    val pager = rememberPagerState(initialPage = if (listening) 1 else 0) { 2 }
    LaunchedEffect(request?.requestId) { if (listening) pager.scrollToPage(1) }
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(view, lifecycle, pager.currentPage, workspace.flag("lyric.keepAwake"), visible) {
        if (visible && pager.currentPage == 1 && workspace.flag("lyric.keepAwake")) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                val previous = view.keepScreenOn
                view.keepScreenOn = true
                try { awaitCancellation() } finally { view.keepScreenOn = previous }
            }
        }
    }
    var sleepRemainingSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(workspace.sleepDeadline, visible) {
        if (workspace.sleepDeadline > 0 && visible) {
            while (isActive) {
                val rem = ((workspace.sleepDeadline - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                sleepRemainingSec = rem
                if (rem <= 0L) break
                delay(1000)
            }
        } else {
            sleepRemainingSec = 0L
        }
    }
    var lyric by remember(track?.key) { mutableStateOf<MusicLyrics?>(null) }
    var lyricError by remember(track?.key) { mutableStateOf<String?>(null) }
    var lyricRevision by remember { mutableIntStateOf(0) }
    var timer by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var qualityPicker by remember { mutableStateOf(false) }
    var lyricCopyOpen by remember { mutableStateOf(false) }
    var modeNotice by remember { mutableStateOf<String?>(null) }
    var modeRevision by remember { mutableIntStateOf(0) }
    var tapFeedbackIcon by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(modeRevision) { if (modeNotice != null) { delay(2_000); modeNotice = null } }
    LaunchedEffect(tapFeedbackIcon) { if (tapFeedbackIcon != null) { delay(550); tapFeedbackIcon = null } }

    val lyricAlign = when (workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")) {
        "right" -> TextAlign.End
        "center" -> TextAlign.Center
        else -> TextAlign.Start
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track?.key, workspace.localDetails[track?.localUri], lyricRevision) {
        lyricError = null
        lyric = null
        if (track != null) try { lyric = workspace.lyricsFull(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { lyricError = "歌词加载失败，点此重试" }
    }
    val showRomanized = workspace.flag("lyric.romanized", false)
    val showTranslation = workspace.flag("lyric.translation")
    val ambientEnabled = workspace.flag("detail.ambient", true)
    val spinCover = workspace.flag("detail.spin")
    val palette = rememberMusicCoverPalette(track?.cover.orEmpty(), track?.localUri.orEmpty())

    val lines = remember(lyric) { parseMusicLrc(lyric?.original.orEmpty()) }
    val translated = remember(lyric) { parseMusicLrc(lyric?.translation.orEmpty()).associateBy { it.seconds } }
    val romanized = remember(lyric) { parseMusicLrc(lyric?.romanized.orEmpty()).associateBy { it.seconds } }
    val lyricOffset = workspace.number("lyric.offset", 0.0)
    // 仅在歌词真正换行时发出新下标（每 3-5 秒一次），彻底消除每秒 4-10 次 positionSeconds 引发的全页重组。
    val activeLineFlow = remember(session, lines, owns, music.positionSeconds, lyricOffset) {
        session.state.map { raw ->
            val pos = (if (owns) raw.positionSeconds else music.positionSeconds) + lyricOffset
            lines.indexOfLast { it.seconds <= pos }
        }.distinctUntilChanged()
    }
    val activeLineIndex by activeLineFlow.collectAsStateWithLifecycle(
        initialValue = lines.indexOfLast {
            it.seconds <= ((if (owns) session.state.value.positionSeconds else music.positionSeconds) + lyricOffset)
        },
    )

    val rotation = remember { Animatable(0f) }
    LaunchedEffect(playing, spinCover, reducedMotion) {
        if (playing && spinCover && !reducedMotion) while (isActive) {
            rotation.animateTo(rotation.value + 360f, tween(24_000, easing = LinearEasing))
            rotation.snapTo(rotation.value % 360f)
        }
    }
    val coverBreathingScale by animateFloatAsState(
        targetValue = if (playing || spinCover || reducedMotion) 1f else 0.94f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "coverScale",
    )

    val lyricsStageContent: @Composable (Modifier, Boolean) -> Unit = { stageMod, stageVisible ->
        if (listening) {
            Box(stageMod) { VideoListeningLyrics(state, session, owns, workspace) }
        } else {
            Column(stageMod) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (lines.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                lyricError ?: if (lyric == null && track != null) "正在加载歌词…" else lyric?.original?.takeIf { it.isNotBlank() } ?: "暂无歌词",
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (lyricError != null) TextButton(onClick = { lyricError = null; lyricRevision++ }) { Text("重试") }
                        }
                    } else MusicLyricsView(
                        identity = track?.key,
                        lines = lines,
                        translated = translated,
                        active = activeLineIndex,
                        fontSize = workspace.number("lyric.size", 18.0).toFloat(),
                        align = lyricAlign,
                        showTranslation = showTranslation,
                        allowSeek = workspace.flag("lyric.seek"),
                        canSeek = projection.controls.canSeek,
                        playing = playing,
                        visible = visible && stageVisible && !settings && !timer && !lyricCopyOpen,
                        offset = lyricOffset,
                        seek = session::seekTo,
                        romanized = romanized,
                        showRomanized = showRomanized,
                    )
                }
                if (lines.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = mist.chromeFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (translated.isNotEmpty()) {
                                    LyricMiniChip("译", showTranslation) { workspace.setting("lyric.translation", !showTranslation) }
                                }
                                if (romanized.isNotEmpty()) {
                                    LyricMiniChip("音", showRomanized) { workspace.setting("lyric.romanized", !showRomanized) }
                                }
                                if (workspace.canEdit) {
                                    LyricMiniChip("-0.5", false) {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val next = ((lyricOffset - 0.5).coerceIn(-10.0, 10.0) * 10).roundToInt() / 10.0
                                        workspace.setting("lyric.offset", next)
                                        modeNotice = String.format(Locale.ROOT, "歌词偏移 %+.1f 秒", next); modeRevision++
                                    }
                                    LyricMiniChip("+0.5", false) {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val next = ((lyricOffset + 0.5).coerceIn(-10.0, 10.0) * 10).roundToInt() / 10.0
                                        workspace.setting("lyric.offset", next)
                                        modeNotice = String.format(Locale.ROOT, "歌词偏移 %+.1f 秒", next); modeRevision++
                                    }
                                }
                                LyricMiniIconChip(Icons.Outlined.ContentCopy, "摘录歌词") { lyricCopyOpen = true }
                            }
                        }
                    }
                }
            }
        }
    }

    val controlsBlock: @Composable (Modifier) -> Unit = { ctrlModifier ->
        Column(ctrlModifier) {
            val duration = if (owns) state.durationSeconds.coerceAtLeast(0.0) else track?.duration ?: 0.0
            val loadedRequestId = state.request?.requestId
            val canSwitchQuality = track != null && track.localUri.isBlank() && !listening && workspace.sourceEnabled && workspace.canEdit
            val qualityLabel = musicPlaybackQualityLabel(music, track?.localUri?.isNotBlank() == true)
            val speedSuffix = if (owns && !listening && abs(state.speed - 1.0) > 0.01) " · ${String.format(Locale.ROOT, "%.2gx", state.speed)}" else ""
            MusicSongSeekBarSection(
                session = session,
                owns = owns,
                fallbackPositionSeconds = music.positionSeconds,
                duration = duration,
                loadedRequestId = loadedRequestId,
                currentRequestId = request?.requestId,
                canSeek = projection.controls.canSeek,
                canSwitchQuality = canSwitchQuality,
                qualityBadgeText = qualityLabel + speedSuffix,
                onOpenQualityPicker = { qualityPicker = true },
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(enabled = !listening, onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val next = session.music.value.repeat.next()
                    session.setMusicRepeat(next); modeNotice = next.label(); modeRevision++
                }) {
                    Icon(
                        when (music.repeat) {
                            MusicRepeatMode.ONE -> Icons.Outlined.RepeatOne
                            MusicRepeatMode.SHUFFLE -> Icons.Outlined.Shuffle
                            MusicRepeatMode.SINGLE -> Icons.Outlined.LooksOne
                            MusicRepeatMode.OFF -> Icons.AutoMirrored.Outlined.PlaylistPlay
                            MusicRepeatMode.ALL -> Icons.Outlined.Repeat
                        },
                        "播放模式：${music.repeat.label()}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                    onClick = { skipPreviousTrack(session) },
                    enabled = music.canPrevious(),
                ) { Icon(Icons.Rounded.SkipPrevious, "上一首", Modifier.size(36.dp)) }
                FilledIconButton(
                    onClick = { toggleMusic(session) },
                    enabled = request != null && state.runtimeState != PlayerRuntimeState.CLOSING,
                    modifier = Modifier.size(64.dp).shadow(8.dp, CircleShape, ambientColor = palette.primary, spotColor = palette.primary),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        if (music.resolving) Icons.Outlined.Close else if (projection.controls.canPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (music.resolving) "取消解析" else if (projection.controls.canPause) "暂停" else "播放",
                        Modifier.size(34.dp),
                    )
                }
                IconButton(
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                    onClick = { skipNextTrack(session) },
                    enabled = music.canNext(),
                ) { Icon(Icons.Rounded.SkipNext, "下一首", Modifier.size(36.dp)) }
                Box(contentAlignment = Alignment.Center) {
                    IconButton(onClick = onQueue) {
                        Icon(Icons.AutoMirrored.Outlined.QueueMusic, "播放队列", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (music.queue.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 4.dp),
                        ) {
                            Text(
                                if (music.queue.size > 99) "99+" else music.queue.size.toString(),
                                Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }

    var bottomControlsHeightPx by remember { mutableIntStateOf(0) }
    val shouldCaptureAuroraGlass = com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass()
    val auroraBackdrop = if (shouldCaptureAuroraGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (auroraBackdrop != null) Modifier.layerBackdrop(auroraBackdrop) else Modifier),
        ) {
            MusicAuroraMeshBackdrop(
                palette = palette,
                seed = track?.key ?: request?.title ?: "default",
                enabled = ambientEnabled,
                playing = playing,
            )
        }
        val wideSplit = maxWidth >= 600.dp && maxWidth > maxHeight
        val compact = !wideSplit && maxHeight < 560.dp

        CompositionLocalProvider(com.kiyori.design.theme.LocalLiquidGlassBackdrop provides auroraBackdrop) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        ) {
            com.kiyori.ui.components.KiyoriCompactTopBar(
                title = track?.title ?: request?.title ?: "歌曲详情",
                onBack = onBack,
                backIcon = Icons.Filled.KeyboardArrowDown,
                backContentDescription = if (listening) "返回来源页面" else "返回音乐列表",
                windowInsets = WindowInsets(0, 0, 0, 0),
                titleContent = {
                    Column {
                        key(track?.key, request?.title) {
                            Text(
                                track?.title ?: request?.title ?: "歌曲详情",
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            track?.source?.takeIf { !listening }?.let { MusicSourceBadge(it) }
                            Text(
                                track?.artist ?: request?.artist.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (listening) {
                        KiyoriTopBarIconButton(
                            enabled = !state.listeningTransition && state.surfaceLease.nativeState == PlayerNativeSurfaceState.DETACHED,
                            onClick = { com.kiyori.feature.player.returnFromVideoListening(context, session, onVideoOpened) },
                        ) { Icon(Icons.Outlined.OndemandVideo, "返回视频") }
                    }
                    if (sleepRemainingSec > 0L) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(10.dp)).clickable { timer = true },
                        ) {
                            Text(
                                "%d:%02d".format(sleepRemainingSec / 60, sleepRemainingSec % 60),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    } else {
                        KiyoriTopBarIconButton(onClick = { timer = true }) {
                            Icon(Icons.Outlined.Timer, "定时停止")
                        }
                    }
                    KiyoriTopBarIconButton(onClick = { settings = true }) {
                        Icon(Icons.Outlined.Tune, "播放器设置")
                    }
                },
            )

            if (wideSplit) {
                // 宽屏 / 横屏分栏布局（参考 kunyin AdaptivePlayer）：左封面与控制，右全高三轨歌词
                Row(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    Column(
                        Modifier.weight(0.45f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val coverSize = minOf(maxWidth * 0.78f, maxHeight * 0.88f, 260.dp)
                            if (spinCover) {
                                MusicVinylTurntable(
                                    coverUrl = track?.cover.orEmpty(),
                                    localUri = track?.localUri.orEmpty(),
                                    size = coverSize,
                                    playing = playing,
                                    rotationDegrees = rotation.value,
                                    accentColor = palette.primary,
                                )
                            } else {
                                Box(
                                    Modifier
                                        .size(coverSize)
                                        .scale(coverBreathingScale)
                                        .shadow(if (playing) 20.dp else 10.dp, RoundedCornerShape(24.dp), ambientColor = palette.primary, spotColor = palette.primary)
                                        .clip(RoundedCornerShape(24.dp)),
                                ) {
                                    MusicCover(track?.cover.orEmpty(), Modifier.fillMaxSize(), track?.localUri.orEmpty())
                                }
                            }
                        }
                        controlsBlock(Modifier.fillMaxWidth())
                    }
                    lyricsStageContent(Modifier.weight(0.55f).fillMaxHeight(), true)
                }
            } else {
                // 竖屏分段胶囊切换（封面 / 歌词）
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                    ) {
                        Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            listOf("封面", "歌词").forEachIndexed { idx, label ->
                                val activeTab = pager.currentPage == idx
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (activeTab) MaterialTheme.colorScheme.surface else Color.Transparent,
                                    shadowElevation = if (activeTab) 1.dp else 0.dp,
                                    modifier = Modifier.clip(RoundedCornerShape(11.dp)).clickable {
                                        scope.launch { pager.animateScrollToPage(idx) }
                                    },
                                ) {
                                    Text(
                                        label,
                                        Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (activeTab) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (activeTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalPager(pager, if (compact) Modifier.height(280.dp).fillMaxWidth() else Modifier.weight(1f)) { index ->
                    if (index == 0) {
                        var pullDownDistance by remember { mutableFloatStateOf(0f) }
                        BoxWithConstraints(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (pullDownDistance > 130f) onBack()
                                            pullDownDistance = 0f
                                        },
                                        onDragCancel = { pullDownDistance = 0f },
                                        onVerticalDrag = { _, dragAmount ->
                                            if (dragAmount > 0f || pullDownDistance > 0f) {
                                                pullDownDistance = (pullDownDistance + dragAmount).coerceAtLeast(0f)
                                            }
                                        },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val coverSize = minOf(maxWidth * 0.74f, maxHeight * 0.68f, 324.dp)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.graphicsLayer {
                                    translationY = (pullDownDistance * 0.25f).coerceAtMost(48f)
                                },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.pointerInput(request?.requestId) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                val willPlay = !playing
                                                toggleMusic(session)
                                                tapFeedbackIcon = willPlay
                                            },
                                        )
                                    },
                                ) {
                                    if (spinCover) {
                                        MusicVinylTurntable(
                                            coverUrl = track?.cover.orEmpty(),
                                            localUri = track?.localUri.orEmpty(),
                                            size = coverSize,
                                            playing = playing,
                                            rotationDegrees = rotation.value,
                                            accentColor = palette.primary,
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(coverSize)
                                                .scale(coverBreathingScale)
                                                .shadow(
                                                    elevation = if (playing) 22.dp else 9.dp,
                                                    shape = RoundedCornerShape(26.dp),
                                                    ambientColor = palette.primary,
                                                    spotColor = palette.primary,
                                                    clip = false,
                                                )
                                                .clip(RoundedCornerShape(26.dp)),
                                        ) {
                                            MusicCover(track?.cover.orEmpty(), Modifier.fillMaxSize(), track?.localUri.orEmpty())
                                        }
                                    }
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = tapFeedbackIcon != null,
                                        enter = fadeIn(tween(120)) + scaleIn(tween(140), initialScale = 0.7f),
                                        exit = fadeOut(tween(240)) + scaleOut(tween(220), targetScale = 1.15f),
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.48f),
                                            modifier = Modifier.size(64.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    if (tapFeedbackIcon == true) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                                    null,
                                                    Modifier.size(34.dp),
                                                    tint = Color.White,
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
                                val previewLine = lines.getOrNull(activeLineIndex)
                                val previewText = previewLine?.text?.takeIf { it.isNotBlank() }
                                val previewTransText = if (showTranslation) previewLine?.let { findMatchedLyricLine(translated, it.seconds)?.text }?.takeIf { it.isNotBlank() } else null
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 24.dp)
                                        .heightIn(min = 50.dp)
                                        .clip(KiyoriUiShapes.small)
                                        .clickable { scope.launch { pager.animateScrollToPage(1) } }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            (if (listening) state.subtitleText.takeIf { it.isNotBlank() } else previewText) ?: "向左滑动查看歌词 · 双击封面播/停",
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (previewText != null) FontWeight.Medium else FontWeight.Normal,
                                            color = if (previewText != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (previewTransText != null && !listening) {
                                            Text(
                                                previewTransText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        lyricsStageContent(Modifier.fillMaxSize(), pager.currentPage == 1)
                    }
                }
            }

            if (track?.localUri?.isNotBlank() == true) MusicLocalMatchControl(track, workspace)
            (music.error ?: state.error.takeIf { owns } ?: state.companionError.takeIf { listening })?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                ) {
                    Text(
                        it,
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Column(Modifier.fillMaxWidth().onSizeChanged { bottomControlsHeightPx = it.height }) {
                if (!wideSplit) {
                    controlsBlock(Modifier.padding(horizontal = 24.dp))
                }
                // 音乐播放页底部五键操作条统一为悬浮圆角胶囊。
                KiyoriFloatingCapsuleBottomBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    topPadding = 4.dp,
                    bottomMargin = 8.dp,
                ) {
                    MusicDesktopLyricButton(workspace, onFeedback = onFeedback)
                    val favorite = workspace.favorites.any { it.key == track?.key }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = if (favorite) "取消收藏" else "收藏歌曲",
                        label = if (favorite) "已收藏" else "收藏",
                        selected = favorite,
                        onClick = { track?.let(workspace::toggleFavorite) },
                        enabled = track != null && workspace.canEdit,
                        contentColor = if (favorite) KiyoriSemanticTone.RED.resolveColors().icon else MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedPillColor = KiyoriSemanticTone.RED.resolveColors().container.copy(alpha = 0.65f),
                        iconSize = 20.dp,
                    ) {
                        Icon(if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, null, it)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "下载歌曲",
                        label = "下载",
                        onClick = { track?.let(onDownload) },
                        enabled = track != null && track.localUri.isBlank(),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconSize = 20.dp,
                    ) {
                        Icon(Icons.Outlined.FileDownload, null, it)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "歌曲评论",
                        label = "评论",
                        onClick = { track?.let(onComments) },
                        enabled = track != null,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconSize = 20.dp,
                    ) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, it)
                    }
                    KiyoriFloatingCapsuleBottomBarItem(
                        contentDescription = "更多歌曲操作",
                        label = "更多",
                        onClick = { track?.let(onMenu) },
                        enabled = track != null,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconSize = 20.dp,
                    ) {
                        Icon(Icons.Outlined.MoreHoriz, null, it)
                    }
                }
            }
        }
        }
        modeNotice?.let { message ->
            val noticeBottomPadding = with(density) { bottomControlsHeightPx.toDp() } + 10.dp
            Surface(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = noticeBottomPadding)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 3.dp,
            ) { Text(message, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall) }
        }
    }

    if (settings) MusicPlayerSettingsDrawer(session, workspace) { settings = false }
    if (lyricCopyOpen && lines.isNotEmpty()) {
        MusicLyricCopyDrawer(
            title = track?.title ?: request?.title.orEmpty(),
            artist = track?.artist ?: request?.artist.orEmpty(),
            lines = lines,
            translated = translated,
            showTranslation = showTranslation,
            onDismiss = { lyricCopyOpen = false },
            onCopied = { onFeedback?.invoke(it) },
        )
    }
    if (timer) {
        var customMinutes by remember { mutableStateOf("") }
        MusicDrawer(
            title = "定时停止播放",
            subtitle = if (sleepRemainingSec > 0L) "剩余 ${sleepRemainingSec / 60} 分 ${sleepRemainingSec % 60} 秒" else "到达设定时间后自动暂停播放",
            onDismiss = { timer = false },
        ) { close ->
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KiyoriCompactTextField(
                        value = customMinutes,
                        onValueChange = { raw -> customMinutes = raw.filter(Char::isDigit).take(3) },
                        label = { Text("自定义分钟 (1-300)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        enabled = customMinutes.toIntOrNull()?.let { it in 1..300 } == true,
                        onClick = {
                            val mins = customMinutes.toIntOrNull()?.coerceIn(1, 300) ?: return@FilledTonalButton
                            workspace.sleep(mins)
                            onFeedback?.invoke("已设置 $mins 分钟后暂停播放")
                            close()
                        },
                    ) { Text("确定") }
                }
                listOf(0, 10, 15, 30, 45, 60, 90, 120).forEach { minutes ->
                    MusicActionRow(
                        title = if (minutes == 0) "关闭定时" else "$minutes 分钟后暂停",
                        icon = if (minutes == 0) Icons.Outlined.TimerOff else Icons.Outlined.Timer,
                        tone = if (minutes == 0) KiyoriSemanticTone.RED else KiyoriSemanticTone.BLUE,
                    ) {
                        workspace.sleep(minutes)
                        onFeedback?.invoke(if (minutes == 0) "已关闭睡眠定时" else "已设置 $minutes 分钟后暂停播放")
                        close()
                    }
                }
            }
        }
    }
    if (qualityPicker && track != null) {
        val available = remember(track.key, workspace.activeSource) { workspace.availablePlayQualities(track) }
        val currentPreferred = workspace.text("player.quality", "320k")
        MusicDrawer(
            title = "切换播放音质",
            subtitle = "由当前音源「${workspace.sourceName}」提供，切换后按当前进度重解析",
            onDismiss = { qualityPicker = false },
        ) { close ->
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (available.isEmpty()) {
                    Text("当前音源未声明该平台的可用音质", Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error)
                } else {
                    available.forEach { q ->
                        MusicActionRow(
                            title = q.label,
                            icon = Icons.Outlined.HighQuality,
                            tone = KiyoriSemanticTone.GREEN,
                            subtitle = q.bytes?.let { android.text.format.Formatter.formatFileSize(context, it) },
                            selected = q.id == (music.requestedQuality ?: currentPreferred),
                        ) {
                            workspace.setting("player.quality", q.id)
                            val latest = session.music.value
                            if (latest.queue.isNotEmpty() && latest.index in latest.queue.indices) {
                                val pos = if (owns) session.state.value.positionSeconds else latest.positionSeconds
                                session.playMusic(latest.queue, latest.index, latest.repeat, latest.volume, pos.coerceAtLeast(0.0))
                            }
                            onFeedback?.invoke("已切换至 ${q.label}")
                            close()
                        }
                    }
                }
            }
        }
    }
}

/** 歌曲页进度条与时间显示独立叶节点：仅此处消费每秒高频 `positionSeconds`，与封面/歌词/顶栏彻底隔离。 */
@Composable
private fun MusicSongSeekBarSection(
    session: PlayerSession,
    owns: Boolean,
    fallbackPositionSeconds: Double,
    duration: Double,
    loadedRequestId: String?,
    currentRequestId: String?,
    canSeek: Boolean,
    canSwitchQuality: Boolean,
    qualityBadgeText: String,
    onOpenQualityPicker: () -> Unit,
) {
    val positionFlow = remember(session, owns, fallbackPositionSeconds) {
        session.state.map { raw -> if (owns) raw.positionSeconds else fallbackPositionSeconds }.distinctUntilChanged()
    }
    val livePosition by positionFlow.collectAsStateWithLifecycle(
        initialValue = if (owns) session.state.value.positionSeconds else fallbackPositionSeconds,
    )
    var seek by remember(loadedRequestId, currentRequestId, canSeek) { mutableStateOf<Float?>(null) }
    MusicThinSlider(
        seek ?: livePosition.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
        change = { seek = it },
        range = 0f..duration.toFloat().coerceAtLeast(1f),
        enabled = canSeek,
        modifier = Modifier.offset(y = 6.dp),
        keepThemeColor = true,
        finish = {
            if (session.state.value.request?.requestId == loadedRequestId &&
                projectMusicSystem(session.state.value, session.music.value).controls.canSeek
            ) {
                seek?.let { session.seekTo(it.toDouble()) }
            }
            seek = null
        },
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            musicTime(seek?.toDouble() ?: livePosition),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.weight(2.2f), contentAlignment = Alignment.Center) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                border = BorderStroke(0.5.dp, if (canSwitchQuality) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = canSwitchQuality) { onOpenQualityPicker() },
            ) {
                Row(
                    Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        qualityBadgeText,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (canSwitchQuality) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (canSwitchQuality) {
                        Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        Text(
            musicTime(duration),
            Modifier.weight(1f),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LyricMiniChip(label: String, active: Boolean, onClick: () -> Unit) {
    // 外层保留 48dp 独立触控热区，内层维持紧凑胶囊视觉，避免歌词区相邻按钮误触。
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .kiyoriPressScale(interactionSource)
            .clip(KiyoriUiShapes.pill)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { selected = active },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = KiyoriUiShapes.pill,
            color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            border = if (active) BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)) else null,
            modifier = Modifier.heightIn(min = 32.dp),
        ) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LyricMiniIconChip(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .kiyoriPressScale(interactionSource)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun MusicRepeatMode.label(): String = when (this) {
    MusicRepeatMode.OFF -> "顺序播放"
    MusicRepeatMode.ONE -> "单曲循环"
    MusicRepeatMode.ALL -> "列表循环"
    MusicRepeatMode.SHUFFLE -> "随机播放"
    MusicRepeatMode.SINGLE -> "单曲播放"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicQueueSheet(
    session: PlayerSession,
    onDismiss: () -> Unit,
    onFeedback: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    val music by session.music.collectAsStateWithLifecycle()
    // 仅订阅播放中布尔态，彻底避免播放进度刷新反复重组最多 2,000 首的队列抽屉。
    val playingFlow = remember(session) {
        combine(session.state, session.music) { s, m ->
            projectMusicSystem(s, m).status == MusicSystemStatus.PLAYING
        }.distinctUntilChanged()
    }
    val isPlaying by playingFlow.collectAsStateWithLifecycle(
        initialValue = projectMusicSystem(session.state.value, session.music.value).status == MusicSystemStatus.PLAYING,
    )
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var filter by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var saveListName by remember { mutableStateOf<String?>(null) }

    val queueTracks = remember(music.queue) { music.queue.mapNotNull(MusicWorkspace::track) }
    val durationSummary = remember(queueTracks) { musicTotalDurationSummary(queueTracks) }
    val indexedItems = remember(music.queue, filter) {
        val term = filter.trim()
        music.queue.mapIndexed { idx, req -> idx to req }.filter { (_, req) ->
            term.isEmpty() || req.title.contains(term, ignoreCase = true) || req.artist.orEmpty().contains(term, ignoreCase = true)
        }
    }
    val canDragReorder = filter.isBlank() && music.queue.size > 1
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        if (!canDragReorder) return@rememberReorderableLazyListState
        val fromIdx = from.index
        val toIdx = to.index
        if (fromIdx in music.queue.indices && toIdx in music.queue.indices && fromIdx != toIdx) {
            session.moveMusicItem(fromIdx, toIdx)
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        }
    }

    MusicDrawer(
        title = "播放队列 · ${music.queue.size}",
        subtitle = durationSummary.takeIf { it.isNotBlank() }?.let { "总时长约 $it" },
        onDismiss = onDismiss,
    ) { close ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TextButton(
                onClick = { session.setMusicRepeat(music.repeat.next()) },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(
                    when (music.repeat) {
                        MusicRepeatMode.ONE -> Icons.Outlined.RepeatOne
                        MusicRepeatMode.SHUFFLE -> Icons.Outlined.Shuffle
                        MusicRepeatMode.SINGLE -> Icons.Outlined.LooksOne
                        MusicRepeatMode.OFF -> Icons.AutoMirrored.Outlined.PlaylistPlay
                        MusicRepeatMode.ALL -> Icons.Outlined.Repeat
                    },
                    null,
                    Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(music.repeat.label(), style = MaterialTheme.typography.labelMedium)
            }
            if (music.index in music.queue.indices && filter.isBlank()) {
                TextButton(
                    onClick = { scope.launch { listState.animateScrollToItem(music.index.coerceAtLeast(0)) } },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("定位当前", style = MaterialTheme.typography.labelMedium) }
            }
            Spacer(Modifier.weight(1f))
            if (music.queue.isNotEmpty() && workspace.canEdit) {
                TextButton(
                    onClick = { saveListName = "播放队列" },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("存为歌单", style = MaterialTheme.typography.labelMedium) }
            }
            TextButton(
                onClick = { if (music.queue.isNotEmpty()) confirmClear = true else close() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) { Text("清空", style = MaterialTheme.typography.labelMedium) }
        }
        if (music.queue.size > 6) {
            KiyoriSearchCapsule(
                value = filter,
                onValueChange = { filter = it },
                placeholder = "在队列中筛选歌曲或歌手",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
            if (indexedItems.isEmpty()) {
                item(key = "queue_empty", contentType = "queue_empty") {
                    Text(
                        if (music.queue.isEmpty()) "队列为空，选择歌曲开始播放" else "队列中没有匹配的歌曲",
                        Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(
                indexedItems,
                key = { _, (origIdx, req) -> "$origIdx:${req.requestId}" },
                contentType = { _, _ -> "queue_row" },
            ) { _, (index, request) ->
                val isCurrent = index == music.index
                ReorderableItem(reorderState, key = "$index:${request.requestId}") { isDragging ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .background(
                                when {
                                    isDragging -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
                                    isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                                    else -> Color.Transparent
                                },
                            )
                            .clickable { session.playMusicItem(index) }
                            .padding(start = if (canDragReorder) 6.dp else 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (canDragReorder) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .longPressDraggableHandle(
                                        onDragStarted = {
                                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.DragHandle,
                                    contentDescription = "长按拖动调整${request.title}顺序",
                                    modifier = Modifier.size(18.dp),
                                    tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                            }
                        }
                        if (isCurrent) {
                            MusicPlayingWave(playing = isPlaying, modifier = Modifier.padding(end = 10.dp))
                        } else {
                            Text(
                                "${index + 1}",
                                Modifier.widthIn(min = 26.dp).padding(end = 6.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                request.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                request.artist.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        var menu by remember(request.requestId, index) { mutableStateOf(false) }
                        Row {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "调整${request.title}的队列位置") }
                                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("移至顶部") }, enabled = index > 0,
                                        onClick = { menu = false; session.moveMusicItem(index, 0) })
                                    DropdownMenuItem(text = { Text("上移") }, enabled = index > 0,
                                        onClick = { menu = false; session.moveMusicItem(index, index - 1) })
                                    DropdownMenuItem(text = { Text("下移") }, enabled = index < music.queue.lastIndex,
                                        onClick = { menu = false; session.moveMusicItem(index, index + 1) })
                                }
                            }
                            IconButton(onClick = { session.removeMusicItem(index) }) {
                                Icon(Icons.Filled.Close, "从队列移除${request.title}", Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        if (confirmClear) {
            KiyoriConfirmDialog(
                title = "清空播放队列？",
                message = "将停止当前播放并移除队列中的 ${music.queue.size} 首歌曲，不影响收藏和本地文件。",
                confirmText = "清空",
                destructive = true,
                onConfirm = { confirmClear = false; session.stopMusic(); close() },
                onDismiss = { confirmClear = false },
            )
        }
        saveListName?.let { name ->
            KiyoriAlertDialog(
                onDismissRequest = { saveListName = null },
                title = { Text("保存队列为歌单") },
                text = {
                    KiyoriCompactTextField(name, { saveListName = it.take(80) }, singleLine = true, label = { Text("歌单名称") })
                },
                confirmButton = {
                    TextButton(
                        enabled = name.isNotBlank() && workspace.canEdit,
                        onClick = {
                            val tracks = music.queue.mapNotNull(MusicWorkspace::track)
                            if (tracks.isNotEmpty()) {
                                workspace.createList(name)
                                workspace.playlists.lastOrNull()?.let { created ->
                                    workspace.addTracksToLibrary(created.id, tracks)
                                }
                                onFeedback?.invoke("已保存为歌单「${name.trim()}」")
                            }
                            saveListName = null
                        },
                    ) { Text("保存") }
                },
                dismissButton = { TextButton(onClick = { saveListName = null }) { Text("取消") } },
            )
        }
    }
}
