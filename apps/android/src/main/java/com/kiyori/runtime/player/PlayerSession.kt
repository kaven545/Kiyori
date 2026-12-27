package com.kiyori.runtime.player

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Looper
import android.view.Surface
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.ai.assistance.operit.core.player.MusicPlaybackService
import com.ai.assistance.operit.core.player.PlayerAudioOptions
import com.ai.assistance.operit.core.player.PlayerFloatingService
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeCommandType
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeConfig
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeConnection
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeConnectionListener
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeLoadRequest
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeMediaIdentitySnapshot
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeMediaTransport
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimePlaybackSnapshot
import com.ai.assistance.operit.core.player.runtime.PlayerRuntimeTrackSnapshot
import com.ai.assistance.operit.core.player.runtime.PlayerSeekLifecycleEvent
import com.ai.assistance.operit.core.player.runtime.headersForPlayerRuntimeTransport
import com.ai.assistance.operit.core.player.runtime.isPlayerUserSeekEvent
import com.ai.assistance.operit.core.player.runtime.reducePlayerSeeking
import com.ai.assistance.operit.core.player.runtime.toPlayerChapter
import com.ai.assistance.operit.core.player.runtime.toPlayerTrack
import com.ai.assistance.operit.core.player.runtime.toRuntimeConfig
import com.ai.assistance.operit.core.player.runtime.toRuntimeId
import com.ai.assistance.operit.util.crash.PlayerCrashEventType
import com.ai.assistance.operit.util.crash.PlayerCrashJournal
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.crash.PlayerCrashCoordinator
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.browser.browser.browserDownloadApplicationDirectory
import com.kiyori.runtime.browser.browser.browserDownloadPublicDirectory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 队列条目跨重排保留身份，每一次显式播放另有独立的运行时请求。两者仅在本次加载内绑定。 */
internal class MusicPositionOwner(
    private val entryId: String,
    private val playbackId: String,
    private val loadGeneration: Long,
    private val revision: Long,
) {
    fun matches(state: PlayerSessionState, music: MusicPlaybackState, currentRevision: Long): Boolean {
        val entry = music.queue.getOrNull(music.index) ?: return false
        val request = state.request ?: return false
        return revision == currentRevision && state.loadGeneration == loadGeneration &&
            entry.requestId == entryId && request.requestId == playbackId &&
            state.presentation == PlayerPresentation.AUDIO_ONLY && state.error == null &&
            !entry.isVideoListening && !request.isVideoListening && !music.resolving && !music.suspended
    }
}

internal fun canRequestMusicPlayback(
    state: PlayerSessionState,
    music: MusicPlaybackState,
    owner: MusicPositionOwner?,
    revision: Long,
): Boolean {
    if (state.runtimeState == PlayerRuntimeState.CLOSING) return false
    val request = state.request ?: return false
    if (!request.isVideoListening) return owner?.matches(state, music, revision) == true
    // 听视频直接借用同一请求，不分配音乐加载身份，也不参与音乐进度保存。
    val entry = music.queue.getOrNull(music.index) ?: return false
    return state.presentation == PlayerPresentation.AUDIO_ONLY && state.error == null &&
        !music.resolving && !music.suspended && entry.isVideoListening && entry.requestId == request.requestId
}

internal fun resolveMusicSnapshot(
    music: MusicPlaybackState,
    state: PlayerSessionState,
    owner: MusicPositionOwner?,
    revision: Long,
    loadPermitted: Boolean,
    interrupt: Boolean,
): MusicPlaybackState {
    // 先用打断前的事实判定位置。解析下一首时，运行时可能仍在上报上一首的进度。
    val useRuntime = loadPermitted && !state.loading && owner?.matches(state, music, revision) == true &&
        state.positionSeconds.isFinite() && state.positionSeconds >= 0.0
    return music.copy(
        positionSeconds = if (useRuntime) state.positionSeconds else music.positionSeconds,
        resolving = music.resolving && !interrupt,
        suspended = music.suspended || interrupt,
    )
}

internal class PlayerSession private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val settingsStore = PlayerSettingsStore.getInstance(appContext)
    private val historyStore = WebSessionHistoryStore.getInstance(appContext)
    private val shaderManager = Anime4KShaderManager(appContext)
    private var mediaTransportResolver: PlayerMediaTransportResolver? = null
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerSessionState())

    val state: StateFlow<PlayerSessionState> = _state.asStateFlow()
    private val localControls = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 32)
    val controlChanges = localControls.asSharedFlow()
    private var applyingRemoteControl = false
    /** 远端同步命令仍经过原播放器入口，但不再作为本地命令回传。 */
    fun applyRemoteControl(paused: Boolean,position: Double?) {
        requireMainThread(); applyingRemoteControl = true
        try { if(paused != state.value.paused) setPaused(paused); position?.let(::seekTo) }
        finally { applyingRemoteControl = false }
    }
    val companions = PlayerCompanions(appContext, mainScope)
    private var subtitleJob: kotlinx.coroutines.Job? = null
    private var subtitleRevision = 0L
    private val pendingTrackCommands = mutableMapOf<Long, String>()
    private val importedSubtitleFiles = mutableListOf<File>()
    private var sleepJob: kotlinx.coroutines.Job? = null
    private val _sleepDeadline = MutableStateFlow<Long?>(null)
    val sleepDeadline: StateFlow<Long?> = _sleepDeadline.asStateFlow()
    private val _music = MutableStateFlow(MusicPlaybackState())
    val music: StateFlow<MusicPlaybackState> = _music.asStateFlow()
    private val musicPlaybackGate = MusicPlaybackRequestGate()
    private var musicInitialPosition = 0.0
    private val musicSnapshotStore = MusicSnapshotStore(appContext)
    private var musicRevision = 0L
    private var musicPositionOwner: MusicPositionOwner? = null
    private var musicResolveJob: kotlinx.coroutines.Job? = null
    private val musicSnapshotMutex = Mutex()

    private var pendingSurfaceLease: SurfaceParcel? = null
    private var activeSurfaceLease: SurfaceParcel? = null
    private var pendingMediaLoad: PendingMediaLoad? = null
    private var lastLoadCommandId: Long? = null
    private var pendingUserSeekCommandId: Long? = null
    private var pendingUserSeekLoadCommandId: Long? = null
    private var pendingUserSeekCommandTargetSeconds: Double? = null
    private var closeCommandId: Long? = null
    private var closeRequested = false
    private var failedSession: FailedPlayerSession? = null
    private var pendingRestartSeekSeconds: Double? = null
    private var activeQueue: List<PlayerMediaRequest> = emptyList()
    private var activeQueueIndex: Int = 0
    private var introHandledLoad: Long = -1L
    private var outroHandledLoad: Long = -1L
    private var queueResolveJob: kotlinx.coroutines.Job? = null
    private var queueResolveGeneration = 0L
    private var pendingThumbnailCommandId: Long? = null
    private var pendingThumbnailPosition: Double? = null
    private var thumbnailTimeout: kotlinx.coroutines.Job? = null
    private val seekPreviewCache = object : android.util.LruCache<String, android.graphics.Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private var activeLongPressSpeedBoost: ActiveLongPressSpeedBoost? = null
    private val pendingScreenshots = LinkedHashMap<Long, PendingScreenshot>()

    private val runtimeListener =
        object : PlayerRuntimeConnectionListener {
            override fun onRuntimeReady(runtimeGeneration: Long, processId: Int) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                if (processId <= 0) {
                    handleUnexpectedRuntimeStop("播放器运行时返回了无效进程 ID")
                    return
                }
                val snapshot = _state.value
                if (snapshot.runtimeState != PlayerRuntimeState.BINDING) return
                _state.value =
                    snapshot.copy(
                        runtimeState = PlayerRuntimeState.READY,
                        runtimeProcessId = processId,
                        error = null,
                    )
                PlayerDebugLogBuffer.append(
                    TAG,
                    "播放器运行时就绪 generation=$runtimeGeneration pid=$processId",
                )
                PlayerCrashJournal.record(
                    appContext,
                    PlayerCrashEventType.RUNTIME_READY,
                    runtimeGeneration,
                )
                requestPendingSurfaceAttach()
                startPendingMediaLoad()
            }

            override fun onCommandCompleted(
                runtimeGeneration: Long,
                commandId: Long,
                commandType: PlayerRuntimeCommandType,
            ) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                listeningCommand?.takeIf { it.id == commandId }?.let {
                    listeningCommand = null
                    finishListeningTransition(it.enabled)
                    it.onReady()
                }
                pendingTrackCommands.remove(commandId)?.let { requestId ->
                    if (_state.value.request?.requestId == requestId) {
                        _state.value = _state.value.copy(companionLoading = false, companionError = null)
                    }
                }
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.DEBUG,
                    TAG,
                    "命令完成 type=$commandType command=$commandId generation=$runtimeGeneration",
                )
                if (
                    commandType == PlayerRuntimeCommandType.CLOSE &&
                        closeCommandId == commandId
                ) {
                    runtimeConnection.disconnect()
                    finalizeClosedSession()
                }
            }

            override fun onCommandFailed(
                runtimeGeneration: Long,
                commandId: Long,
                commandType: PlayerRuntimeCommandType?,
                operation: String,
                message: String,
            ) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.ERROR,
                    TAG,
                    "命令失败 type=${commandType ?: "unknown"} command=$commandId " +
                        "operation=$operation message=$message",
                )
                when (commandType) {
                    PlayerRuntimeCommandType.SET_LISTENING_TO_VIDEO -> {
                        if (listeningCommand?.id == commandId) {
                            listeningCommand = null
                            _state.value = _state.value.copy(listeningTransition = false, companionError = "听视频切换失败，请重试")
                        }
                        return
                    }
                    PlayerRuntimeCommandType.ADD_EXTERNAL_TRACK,
                    PlayerRuntimeCommandType.REMOVE_EXTERNAL_TRACK,
                    PlayerRuntimeCommandType.SET_TRACK_DELAYS -> {
                        if (pendingTrackCommands.remove(commandId) == _state.value.request?.requestId) {
                            _state.value = _state.value.copy(companionError = "$operation：$message", companionLoading = false)
                        }
                        return
                    }
                    PlayerRuntimeCommandType.ATTACH_SURFACE ->
                        handleSurfaceAttachFailure(commandId)
                    PlayerRuntimeCommandType.DETACH_SURFACE ->
                        handleSurfaceDetachFailure(commandId)
                    PlayerRuntimeCommandType.SCREENSHOT -> {
                        failScreenshot(commandId, IllegalStateException(message))
                        return
                    }
                    PlayerRuntimeCommandType.THUMBNAIL -> {
                        if (pendingThumbnailCommandId == commandId) {
                            completeSeekPreview(null, message)
                        }
                        PlayerDebugLogBuffer.append(
                            PlayerDebugLogLevel.WARN,
                            TAG,
                            "进度缩略图提取失败：$message",
                        )
                        return
                    }
                    PlayerRuntimeCommandType.SEEK -> {
                        if (pendingUserSeekCommandId == commandId) {
                            pendingUserSeekCommandId = null
                            pendingUserSeekLoadCommandId = null
                            pendingUserSeekCommandTargetSeconds = null
                            _state.value =
                                _state.value.copy(
                                    seeking = false,
                                    pendingSeekTargetSeconds = null,
                                )
                        }
                    }
                    PlayerRuntimeCommandType.CLOSE -> {
                        runtimeConnection.disconnect()
                        finalizeClosedSession()
                        return
                    }
                    PlayerRuntimeCommandType.LOAD -> {
                        mediaTransportResolver?.close()
                        mediaTransportResolver = null
                    }
                    else -> Unit
                }
                setError("$operation：$message", IllegalStateException(message))
            }

            override fun onSurfaceAttached(
                runtimeGeneration: Long,
                commandId: Long,
                surfaceGeneration: Long,
            ) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                val pending =
                    pendingSurfaceLease?.takeIf { surface ->
                        surface.generation == surfaceGeneration &&
                            surface.attachCommandId == commandId
                    } ?: return
                val nextLease =
                    activatePendingPlayerSurface(
                        _state.value.surfaceLease,
                        pending.role,
                        pending.ownerToken,
                        pending.generation,
                    )
                activeSurfaceLease =
                    pending.copy(
                        attachCommandId = null,
                        detachCommandId = null,
                    )
                pendingSurfaceLease = null
                _state.value =
                    _state.value.copy(
                        surfaceLease = if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY)
                            beginClosingPlayerSurfaceLease(nextLease).copy(fullscreenFinishRequestId = nextLease.fullscreenFinishRequestId)
                        else nextLease,
                        runtimeState = PlayerRuntimeState.ACTIVE,
                        error = null,
                    )
                PlayerDebugLogBuffer.append(
                    TAG,
                    "远端确认 Surface attach role=${pending.role} generation=${pending.generation}",
                )
                PlayerCrashJournal.record(
                    appContext,
                    PlayerCrashEventType.ATTACH_ACK,
                    runtimeGeneration,
                    pending.generation,
                    commandId,
                )
                if (pending.detachRequested || _state.value.presentation == PlayerPresentation.AUDIO_ONLY) {
                    requestActiveSurfaceDetach()
                } else {
                    startPendingMediaLoad()
                }
            }

            override fun onSurfaceDetached(
                runtimeGeneration: Long,
                commandId: Long,
                surfaceGeneration: Long,
            ) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                val active =
                    activeSurfaceLease?.takeIf { surface ->
                        surface.generation == surfaceGeneration &&
                            surface.detachCommandId == commandId
                    } ?: return
                activeSurfaceLease = null
                val completed = completePlayerSurfaceDetach(_state.value.surfaceLease)
                val returnToFloating =
                    completed.phase == PlayerSurfaceTransferPhase.WAITING_FLOATING_SURFACE &&
                        completed.transferTarget == PlayerSurfaceRole.FLOATING
                _state.value =
                    _state.value.copy(
                        presentation =
                            if (returnToFloating) {
                                PlayerPresentation.FLOATING_PLAYER
                            } else {
                                _state.value.presentation
                            },
                        surfaceLease = completed,
                        runtimeState = PlayerRuntimeState.READY,
                    )
                PlayerDebugLogBuffer.append(
                    TAG,
                    "远端确认 Surface detach role=${active.role} generation=${active.generation}",
                )
                PlayerCrashJournal.record(
                    appContext,
                    PlayerCrashEventType.DETACH_ACK,
                    runtimeGeneration,
                    active.generation,
                    commandId,
                )
                if (closeRequested) {
                    sendRuntimeClose()
                } else {
                    requestPendingSurfaceAttach()
                    startPendingMediaLoad()
                }
            }

            override fun onPlaybackSnapshot(
                runtimeGeneration: Long,
                snapshot: PlayerRuntimePlaybackSnapshot,
            ) {
                if (!isCurrentRuntime(runtimeGeneration) || !_state.value.hasMedia ||
                    snapshot.loadCommandId != lastLoadCommandId || pendingMediaLoad != null) return
                val current = _state.value
                _state.value =
                    current.copy(
                        positionSeconds =
                            if (current.pendingSeekTargetSeconds != null) {
                                current.positionSeconds
                            } else {
                                snapshot.positionSeconds
                                    ?.takeIf(Double::isFinite)
                                    ?: current.positionSeconds
                            },
                        durationSeconds =
                            snapshot.durationSeconds
                                ?.takeIf(Double::isFinite)
                                ?: current.durationSeconds,
                        // mpv 周期快照可能早于暂停/恢复命令；音乐以已取得焦点的用户意图为准。
                        paused = if (current.presentation == PlayerPresentation.AUDIO_ONLY) !musicPlaybackGate.allowed
                            else snapshot.paused ?: current.paused,
                        buffering = snapshot.buffering ?: current.buffering,
                        speed =
                            snapshot.speed
                                ?.takeIf { speed -> speed.isFinite() && speed > 0.0 }
                                ?: current.speed,
                        networkSpeedBytesPerSecond =
                            snapshot.networkSpeedBytesPerSecond.coerceAtLeast(0L),
                        fullVideoCacheActive = snapshot.fullVideoCacheActive,
                        fullVideoCacheComplete = snapshot.fullVideoCacheComplete,
                        fullVideoCacheStartSeconds = snapshot.fullVideoCacheStartSeconds,
                        fullVideoCacheEndSeconds = snapshot.fullVideoCacheEndSeconds,
                        bufferedPositionSeconds = if (current.pendingSeekTargetSeconds != null) null
                            else snapshot.bufferedPositionSeconds?.takeIf { it.isFinite() && it >= 0.0 },
                        subtitleText = if (current.pendingSeekTargetSeconds == null) snapshot.subtitleText else "",
                        fullVideoCachePhase = snapshot.fullVideoCachePhase,
                        fullVideoCacheReason = snapshot.fullVideoCacheReason,
                        fullVideoCacheStateEvidence =
                            snapshot.fullVideoCacheStateEvidence,
                        fullVideoCacheFileBytes = snapshot.fullVideoCacheFileBytes,
                        fullVideoCacheExpectedBytes = snapshot.fullVideoCacheExpectedBytes,
                        frameInterpolationTelemetry = snapshot.frameInterpolationTelemetry,
                    )
                applyIntroOutro()
            }

            override fun onFileLoaded(
                runtimeGeneration: Long,
                loadCommandId: Long,
                tracks: PlayerRuntimeTrackSnapshot,
            ) {
                if (
                    !isCurrentRuntime(runtimeGeneration) ||
                        lastLoadCommandId != loadCommandId
                ) {
                    return
                }
                val audioTracks = tracks.audioTracks.map { track -> track.toPlayerTrack() }
                val subtitleTracks = tracks.subtitleTracks.map { track -> track.toPlayerTrack() }
                val chapters = tracks.chapters.map { chapter -> chapter.toPlayerChapter() }
                _state.value =
                    _state.value.copy(
                        error = null,
                        audioTracks = audioTracks,
                        subtitleTracks = subtitleTracks,
                        selectedAudioTrackId = audioTracks.singleOrNull { it.selected }?.id,
                        selectedSubtitleTrackId =
                            subtitleTracks.singleOrNull { it.selected }?.id,
                        chapters = chapters,
                        mediaContainer = tracks.fileFormat,
                        videoCodec = tracks.videoCodec,
                        audioCodec = tracks.audioCodec,
                        videoTrackCount = tracks.videoTrackCount,
                        videoAspectRatio = tracks.videoAspectRatio,
                        activeHardwareDecoder = tracks.activeHardwareDecoder,
                        videoPixelFormat = tracks.videoPixelFormat,
                        videoCodecProfile = tracks.videoCodecProfile,
                    )
                pendingRestartSeekSeconds?.let { position ->
                    pendingRestartSeekSeconds = null
                    if (position > 0.0) seekTo(position)
                }
                PlayerDebugLogBuffer.append(
                    TAG,
                    "媒体文件加载完成 command=$loadCommandId " +
                        "audioTracks=${audioTracks.size} subtitleTracks=${subtitleTracks.size} " +
                        "videoTracks=${tracks.videoTrackCount} " +
                        "container=${tracks.fileFormat ?: "unknown"} " +
                        "videoCodec=${tracks.videoCodec ?: "none"} " +
                        "audioCodec=${tracks.audioCodec ?: "none"} " +
                        "hwdec=${tracks.activeHardwareDecoder ?: "none"} " +
                        "pixelFormat=${tracks.videoPixelFormat ?: "unknown"} " +
                        "codecProfile=${tracks.videoCodecProfile ?: "unknown"} " +
                        "chapters=${chapters.size}",
                )
            }

            override fun onMediaIdentityChanged(
                runtimeGeneration: Long,
                loadCommandId: Long,
                identity: PlayerRuntimeMediaIdentitySnapshot,
            ) {
                if (
                    !isCurrentRuntime(runtimeGeneration) ||
                        lastLoadCommandId != loadCommandId
                ) {
                    return
                }
                _state.value =
                    _state.value.copy(
                        mediaContainer = identity.fileFormat,
                        videoCodec = identity.videoCodec,
                        audioCodec = identity.audioCodec,
                        videoTrackCount = identity.videoTrackCount,
                        videoAspectRatio = identity.videoAspectRatio,
                        activeHardwareDecoder = identity.activeHardwareDecoder,
                        videoPixelFormat = identity.videoPixelFormat,
                        videoCodecProfile = identity.videoCodecProfile,
                    )
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.DEBUG,
                    TAG,
                    "媒体身份更新 command=$loadCommandId " +
                        "container=${identity.fileFormat ?: "unknown"} " +
                        "videoCodec=${identity.videoCodec ?: "none"} " +
                        "audioCodec=${identity.audioCodec ?: "none"} " +
                        "hwdec=${identity.activeHardwareDecoder ?: "none"} " +
                        "pixelFormat=${identity.videoPixelFormat ?: "unknown"} " +
                        "codecProfile=${identity.videoCodecProfile ?: "unknown"}",
                )
            }

            override fun onSeek(
                runtimeGeneration: Long,
                loadCommandId: Long,
            ) {
                if (
                    !isCurrentRuntime(runtimeGeneration) ||
                        lastLoadCommandId != loadCommandId
                ) {
                    return
                }
                if (
                    !isPlayerUserSeekEvent(
                        pendingUserSeekLoadCommandId = pendingUserSeekLoadCommandId,
                        eventLoadCommandId = loadCommandId,
                    )
                ) {
                    PlayerDebugLogBuffer.append(
                        PlayerDebugLogLevel.DEBUG,
                        TAG,
                        "记录播放器内部 seek loadCommand=$loadCommandId " +
                            "surfacePhase=${_state.value.surfaceLease.phase}",
                    )
                    return
                }
                val current = _state.value
                _state.value =
                    current.copy(
                        seeking =
                            reducePlayerSeeking(
                                currentSeeking = current.seeking,
                                event = PlayerSeekLifecycleEvent.MPV_SEEK,
                            ),
                    )
                PlayerDebugLogBuffer.append(
                    TAG,
                    "媒体跳转开始 loadCommand=$loadCommandId",
                )
            }

            override fun onPlaybackRestart(
                runtimeGeneration: Long,
                loadCommandId: Long,
            ) {
                if (
                    !isCurrentRuntime(runtimeGeneration) ||
                        lastLoadCommandId != loadCommandId
                ) {
                    return
                }
                val current = _state.value
                val completedSeek =
                    current.seeking &&
                        isPlayerUserSeekEvent(
                            pendingUserSeekLoadCommandId = pendingUserSeekLoadCommandId,
                            eventLoadCommandId = loadCommandId,
                        )
                val completionPlan =
                    if (completedSeek) {
                        resolvePlayerSeekCompletionPlan(
                            completedCommandTargetSeconds =
                                pendingUserSeekCommandTargetSeconds,
                            latestRequestedTargetSeconds =
                                current.pendingSeekTargetSeconds,
                        )
                    } else {
                        PlayerSeekCompletionPlan(
                            pendingTargetSeconds = current.pendingSeekTargetSeconds,
                            followUpTargetSeconds = null,
                        )
                    }
                if (completedSeek) {
                    pendingUserSeekCommandId = null
                    pendingUserSeekLoadCommandId = null
                    pendingUserSeekCommandTargetSeconds = null
                }
                _state.value =
                    current.copy(
                        loading = false,
                        buffering = false,
                        seeking =
                            reducePlayerSeeking(
                                currentSeeking = current.seeking,
                                event = PlayerSeekLifecycleEvent.MPV_PLAYBACK_RESTART,
                            ),
                        pendingSeekTargetSeconds = completionPlan.pendingTargetSeconds,
                        error = null,
                    )
                completionPlan.followUpTargetSeconds?.let { target ->
                    if (!sendUserSeekCommand(target)) {
                        _state.value =
                            _state.value.copy(
                                pendingSeekTargetSeconds = null,
                            )
                    }
                }
                PlayerDebugLogBuffer.append(
                    TAG,
                    if (completedSeek) {
                        "媒体跳转完成 loadCommand=$loadCommandId"
                    } else {
                        "媒体已恢复输出 loadCommand=$loadCommandId"
                    },
                )
            }

            override fun onNaturalEnd(runtimeGeneration: Long, loadCommandId: Long) {
                if (isCurrentRuntime(runtimeGeneration) && lastLoadCommandId == loadCommandId && pendingMediaLoad == null) {
                    PlayerDebugLogBuffer.append(TAG, "媒体自然播放结束")
                    handleNaturalEndOfFile()
                }
            }

            override fun onRuntimeError(runtimeGeneration: Long, message: String) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.ERROR,
                    TAG,
                    "播放器运行时错误：$message",
                )
                setError(message, IllegalStateException(message))
            }

            override fun onDiagnosticLog(
                runtimeGeneration: Long,
                level: PlayerDebugLogLevel,
                tag: String,
                message: String,
            ) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                PlayerDebugLogBuffer.append(level, tag, message)
            }

            override fun onScreenshotCompleted(
                runtimeGeneration: Long,
                commandId: Long,
                path: String,
            ) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                val pending = pendingScreenshots.remove(commandId) ?: return
                if (pending.file.absolutePath != path) {
                    pending.file.delete()
                    pending.onResult(
                        Result.failure(
                            IllegalStateException("播放器截图结果路径不匹配"),
                        ),
                    )
                    return
                }
                completeScreenshot(pending)
            }

            override fun onThumbnailReady(
                runtimeGeneration: Long,
                commandId: Long,
                positionSeconds: Double,
                bitmap: android.graphics.Bitmap?,
            ) {
                if (
                    !isCurrentRuntime(runtimeGeneration) ||
                        pendingThumbnailCommandId != commandId
                ) {
                    return
                }
                pendingThumbnailCommandId = null
                completeSeekPreview(bitmap, if (bitmap == null) "此位置无法提取预览" else null)
            }

            override fun onRuntimeDisconnected(runtimeGeneration: Long, expected: Boolean) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                PlayerDebugLogBuffer.append(
                    if (expected) PlayerDebugLogLevel.INFO else PlayerDebugLogLevel.ERROR,
                    TAG,
                    "播放器运行时连接断开 expected=$expected generation=$runtimeGeneration",
                )
                if (expected || closeRequested || _state.value.runtimeState == PlayerRuntimeState.CLOSING) {
                    finalizeClosedSession()
                    return
                }
                handleUnexpectedRuntimeStop("播放器运行时连接已中断")
            }

            override fun onRuntimeConnectionError(runtimeGeneration: Long, message: String) {
                if (!isCurrentRuntime(runtimeGeneration)) return
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.ERROR,
                    TAG,
                    "播放器运行时连接错误：$message",
                )
                runtimeConnection.disconnect()
                handleUnexpectedRuntimeStop(message)
            }
        }

    private val runtimeConnection: PlayerRuntimeConnection by lazy(LazyThreadSafetyMode.NONE) {
        PlayerRuntimeConnection(appContext, runtimeListener)
    }

    init {
        // 展示请求由会话集中消费，不能依赖浏览器页面是否仍在组合中。
        mainScope.launch {
            // 连续打开两个小窗请求时也要投递最新身份，否则异步 Service 会丢弃旧 Intent 后没有宿主。
            state.map { Triple(it.request?.requestId, it.presentation, it.surfaceLease.fullscreenLaunchRequestId) }
                .distinctUntilChanged().collect { (requestId, presentation, launchId) ->
                    if (requestId != null && presentation == PlayerPresentation.FLOATING_PLAYER) {
                        if (!PlayerFloatingService.start(appContext)) close()
                    }
                    if (requestId != null && launchId != null && presentation == PlayerPresentation.FULLSCREEN_PLAYER) {
                        try {
                            appContext.startActivity(com.ai.assistance.operit.ui.features.player.PlayerActivity.createReuseSessionIntent(appContext).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            acknowledgeFullscreenLaunchRequest(launchId)
                        } catch (error: Exception) {
                            AppLogger.e(TAG, "Cannot restore player window: ${error.javaClass.simpleName}")
                            close()
                            android.widget.Toast.makeText(appContext, "无法恢复播放器，请重新打开视频", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
        }
        mainScope.launch {
            val revision = musicRevision
            val restored = withContext(Dispatchers.IO) { runCatching { musicSnapshotStore.read() } }
            if (revision == musicRevision) {
                restored.onSuccess { saved -> if (saved != null) _music.value = saved.copy(suspended = true) }
                    .onFailure { _music.value = _music.value.copy(error = "音乐恢复记录无法读取，请重新选择文件") }
            }
            while (true) {
                delay(10_000)
                if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) saveMusicSnapshot()
            }
        }
        mainScope.launch {
            settingsStore.state.drop(1).collect { settings ->
                val snapshot = _state.value
                if (!snapshot.hasMedia || snapshot.presentation == PlayerPresentation.AUDIO_ONLY || !snapshot.runtimeState.acceptsCommands()) {
                    return@collect
                }
                try {
                    val anime4KMode =
                        if (settings.rememberAnime4KMode) {
                            settings.anime4KMode
                        } else {
                            snapshot.anime4KMode
                        }
                    val frameInterpolation =
                        if (settings.rememberFrameInterpolation) {
                            settings.frameInterpolation
                        } else {
                            settings.frameInterpolation.copy(mode = snapshot.frameInterpolation.mode)
                        }
                    val shaderFiles = shaderManager.resolveShaderFiles(anime4KMode)
                    val config = settings.toRuntimeConfig(shaderFiles, frameInterpolation)
                    if (runtimeConnection.applySettings(config) == null) {
                        setError(
                            "播放器设置命令无法发送",
                            IllegalStateException("Player runtime is unavailable"),
                        )
                        return@collect
                    }
                    _state.value =
                        _state.value.copy(
                            decoderBackend = settings.decoderBackend,
                            renderingProfile = settings.renderingProfile,
                            anime4KMode = anime4KMode,
                            activeShaderFiles = shaderFiles,
                            frameInterpolation = frameInterpolation,
                            frameInterpolationTelemetry =
                                if (frameInterpolation.enabled) {
                                    _state.value.frameInterpolationTelemetry
                                } else {
                                    PlayerFrameInterpolationTelemetry()
                                },
                            error = null,
                        )
                } catch (error: Exception) {
                    setError(
                        "播放器设置无法应用：${error.message ?: error.javaClass.simpleName}",
                        error,
                    )
                }
            }
        }
    }

    private var musicDetailsJob: kotlinx.coroutines.Job? = null
    private data class ListeningCommand(val id: Long, val enabled: Boolean, val onReady: () -> Unit)
    private var listeningCommand: ListeningCommand? = null
    private var listeningVideoRequest: PlayerMediaRequest? = null
    private var musicBeforeListening: MusicPlaybackState? = null
    private var listeningSubtitleJob: kotlinx.coroutines.Job? = null

    fun listenToVideo(onReady: () -> Unit) {
        requireMainThread()
        val current = _state.value
        check(canListenToVideo(current)) { "视频尚未就绪或没有音轨" }
        val load = checkNotNull(lastLoadCommandId) { "视频尚未就绪" }
        val command = checkNotNull(runtimeConnection.setListeningToVideo(load, true)) { "播放器未连接" }
        listeningCommand = ListeningCommand(command, true, onReady)
        _state.value = current.copy(listeningTransition = true, companionError = null)
    }

    fun returnToListeningVideo(onReady: () -> Unit) {
        requireMainThread()
        check(_state.value.request?.isVideoListening == true && !_state.value.listeningTransition) { "没有可返回的视频" }
        check(_state.value.surfaceLease.nativeState == PlayerNativeSurfaceState.DETACHED) { "画面正在切换，请稍后重试" }
        val command = checkNotNull(runtimeConnection.setListeningToVideo(checkNotNull(lastLoadCommandId), false)) { "播放器未连接" }
        listeningCommand = ListeningCommand(command, false, onReady)
        _state.value = _state.value.copy(listeningTransition = true, companionError = null)
    }

    private fun finishListeningTransition(enabled: Boolean) {
        val current = _state.value
        if (enabled) {
            val original = current.request ?: return
            listeningVideoRequest = original
            musicBeforeListening = _music.value.copy(resolving = false, suspended = true)
            musicResolveJob?.cancel(); musicDetailsJob?.cancel(); musicRevision++
            val request = original.copy(source = PlayerMediaSource.MUSIC, isVideoListening = true, persistPlaybackHistory = false)
            _music.value = MusicPlaybackState(listOf(request), positionSeconds = current.positionSeconds, repeat = MusicRepeatMode.SINGLE)
            musicPlaybackGate.invalidate()
            _state.value = current.copy(request = request, presentation = PlayerPresentation.AUDIO_ONLY, listeningTransition = false)
            clearSeekPreview()
            prepareSurfaceLeaseForPresentation(PlayerPresentation.AUDIO_ONLY)
            if (current.presentation == PlayerPresentation.FULLSCREEN_PLAYER) {
                _state.value = _state.value.copy(surfaceLease = requestFullscreenActivityFinish(_state.value.surfaceLease))
            }
            requestMusicPlayback()
            if (current.selectedAudioTrackId == null) current.audioTracks.firstOrNull()?.let { setAudioTrack(it.id) }
            if (current.selectedSubtitleTrackId == null) {
                current.subtitleTracks.firstOrNull()?.let { setSubtitleTrack(it.id) }
            }
            if (current.subtitleTracks.isEmpty() && original.onlineSubtitles != null) {
                listeningSubtitleJob?.cancel()
                listeningSubtitleJob = mainScope.launch {
                    try {
                        val subtitles = original.onlineSubtitles.invoke()
                        if (_state.value.request?.requestId == original.requestId && _state.value.request?.isVideoListening == true) {
                            (subtitles.firstOrNull { it.language.startsWith("zh", true) } ?: subtitles.firstOrNull())?.let {
                                loadOnlineSubtitle(original.requestId, it)
                            }
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        if (_state.value.request?.requestId == original.requestId && _state.value.request?.isVideoListening == true)
                            _state.value = _state.value.copy(companionError = "视频字幕读取失败，可返回视频的字幕面板重试")
                    }
                }
            }
        } else {
            val original = listeningVideoRequest ?: return
            listeningSubtitleJob?.cancel(); listeningSubtitleJob = null
            musicPlaybackGate.invalidate()
            _music.value = musicBeforeListening ?: MusicPlaybackState()
            musicBeforeListening = null; listeningVideoRequest = null
            _state.value = current.copy(request = original, presentation = PlayerPresentation.FULLSCREEN_PLAYER, listeningTransition = false)
            prepareSurfaceLeaseForPresentation(PlayerPresentation.FULLSCREEN_PLAYER)
        }
    }

    fun playMusic(
        queue: List<PlayerMediaRequest>, index: Int = 0,
        repeat: MusicRepeatMode = MusicRepeatMode.OFF, volume: Double = 1.0,
        positionSeconds: Double = 0.0,
    ) {
        requireMainThread()
        cancelQueueResolution()
        require(queue.isNotEmpty() && queue.size <= 2000 && index in queue.indices)
        require(queue.all { it.source == PlayerMediaSource.MUSIC })
        require(queue.none { it.isVideoListening }) { "听视频只能复用当前视频现场" }
        require(volume.isFinite() && volume in 0.0..1.0)
        require(positionSeconds.isFinite() && positionSeconds >= 0.0)
        check(_state.value.runtimeState != PlayerRuntimeState.CLOSING) { "播放器正在关闭，请稍后重试" }
        musicResolveJob?.cancel()
        musicDetailsJob?.cancel()
        val track = MusicWorkspace.track(queue[index])
        if (track == null || track.localUri.isNotBlank()) {
            playResolvedMusic(queue, index, repeat, volume, positionSeconds)
            if (track != null) {
                val workspace = MusicWorkspace.getInstance(appContext)
                workspace.played(track)
                val requestId = queue[index].requestId
                musicDetailsJob = mainScope.launch {
                    val details = workspace.loadLocalDetails(track)
                    if (_music.value.queue.getOrNull(_music.value.index)?.requestId == requestId)
                        updateLocalMusicDetails(track.localUri, details.track)
                }
            }
            return
        }
        // 选曲时立即撤销旧播放许可；旧网络结果、EOF 与通知暂停不能恢复上首或迟到的新曲。
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) setPaused(true)
        val ticket = ++musicRevision
        musicPlaybackGate.invalidate()
        musicPositionOwner = null
        _music.value = MusicPlaybackState(queue.toList(), index, positionSeconds, repeat, volume, resolving = true)
        musicResolveJob = mainScope.launch {
            try {
                val workspace = MusicWorkspace.getInstance(appContext)
                val quality = workspace.text("player.quality", "320k")
                val url = workspace.resolve(track, quality)
                if (ticket != musicRevision) return@launch
                val latest = _music.value
                val resolved = latest.queue.toMutableList().apply { this[latest.index] = this[latest.index].copy(uri = url) }
                playResolvedMusic(resolved, latest.index, latest.repeat, latest.volume, positionSeconds, quality)
                workspace.played(track)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (ticket == musicRevision) _music.value = _music.value.copy(resolving = false, suspended = true,
                    error = failure.message?.takeIf { !it.contains("http") && !it.contains("CERU") }?.take(160) ?: "音源解析失败，请检查音源及所选音质")
            }
        }
    }

    internal fun updateLocalMusicDetails(uri: String, track: MusicTrack) {
        requireMainThread()
        fun enrich(request: PlayerMediaRequest): PlayerMediaRequest =
            if (MusicWorkspace.track(request)?.localUri == uri) request.copy(title = track.title, artist = track.artist,
                originalSource = track.json().toString()) else request
        _music.value = _music.value.copy(queue = _music.value.queue.map(::enrich))
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) {
            activeQueue = activeQueue.map(::enrich)
            _state.value = _state.value.copy(request = _state.value.request?.let(::enrich))
        }
        saveMusicSnapshot()
    }

    private fun playResolvedMusic(
        queue: List<PlayerMediaRequest>, index: Int = 0,
        repeat: MusicRepeatMode = MusicRepeatMode.OFF, volume: Double = 1.0,
        positionSeconds: Double = 0.0,
        requestedQuality: String? = null,
    ) {
        requireMainThread()
        require(queue.isNotEmpty() && queue.size <= 2000 && index in queue.indices)
        require(queue.all { it.source == PlayerMediaSource.MUSIC })
        require(volume.isFinite() && volume in 0.0..1.0)
        require(positionSeconds.isFinite() && positionSeconds >= 0.0)
        check(_state.value.runtimeState != PlayerRuntimeState.CLOSING) { "播放器正在关闭，请稍后重试" }
        val finishVideoActivity = _state.value.presentation == PlayerPresentation.FULLSCREEN_PLAYER
        if (_state.value.hasMedia && _state.value.runtimeState.acceptsCommands()) runtimeConnection.setPaused(true)
        musicRevision++
        _music.value = MusicPlaybackState(queue.toList(), index, positionSeconds, repeat, volume, requestedQuality = requestedQuality)
        musicPlaybackGate.invalidate()
        musicInitialPosition = positionSeconds
        activeQueue = queue.toList()
        activeQueueIndex = index
        // 每次显式播放都生成加载身份，重复同一曲目也必须从请求位置开始。
        val playback = queue[index].copy(requestId = java.util.UUID.randomUUID().toString())
        openInternal(playback, PlayerPresentation.AUDIO_ONLY, true)
        musicPositionOwner = MusicPositionOwner(
            queue[index].requestId, playback.requestId, _state.value.loadGeneration, musicRevision,
        )
        if (finishVideoActivity) {
            // AI 可在全屏视频上直接请求音乐；释放画面后关闭旧 Activity，避免遗留空白视频页。
            _state.value = _state.value.copy(surfaceLease = requestFullscreenActivityFinish(_state.value.surfaceLease))
        }
        _state.value = _state.value.copy(positionSeconds = positionSeconds)
        requestMusicPlayback()
        saveMusicSnapshot()
    }

    fun resumeMusic() {
        requireMainThread()
        val saved = _music.value
        check(saved.queue.isNotEmpty()) { "没有可恢复的音乐队列" }
        if (saved.queue.getOrNull(saved.index)?.isVideoListening == true) {
            check(_state.value.request?.isVideoListening == true && _state.value.error == null) { "听视频现场已结束，请从视频重新进入" }
            if (saved.ended) { seekTo(0.0); _music.value = saved.copy(ended = false) }
            requestMusicPlayback()
            return
        }
        if (saved.resolving) return
        if (saved.ended) playMusic(saved.queue, saved.index, saved.repeat, saved.volume)
        else if (canResumeMusicRuntime(_state.value, saved) &&
            musicPositionOwner?.matches(_state.value, saved, musicRevision) == true) requestMusicPlayback()
        else playMusic(saved.queue, saved.index, saved.repeat, saved.volume, saved.positionSeconds)
    }

    /** 音乐解析时视频可能仍持有引擎；取消解析不能顺带暂停视频。 */
    fun pauseMusic() {
        requireMainThread()
        if (_music.value.resolving && _state.value.presentation != PlayerPresentation.AUDIO_ONLY) {
            interruptMusic()
        } else if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) setPaused(true)
    }

    fun stopMusic() {
        requireMainThread()
        if (_state.value.request?.isVideoListening == true) { close(); return }
        musicResolveJob?.cancel()
        musicRevision++
        musicPlaybackGate.invalidate()
        _music.value = MusicPlaybackState()
        saveMusicSnapshot()
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) close()
    }

    fun setMusicVolume(volume: Double) {
        requireMainThread()
        require(volume.isFinite() && volume in 0.0..1.0)
        _music.value = _music.value.copy(volume = volume)
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && pendingMediaLoad == null) runtimeConnection.setVolume(volume)
        saveMusicSnapshot()
    }

    fun setMusicRepeat(repeat: MusicRepeatMode) {
        requireMainThread()
        check(_state.value.request?.isVideoListening != true) { "听视频使用当前片段单次播放" }
        _music.value = _music.value.copy(repeat = repeat)
        saveMusicSnapshot()
    }

    fun playMusicItem(index: Int) {
        val saved = _music.value
        if (saved.queue.getOrNull(index)?.isVideoListening == true) { resumeMusic(); return }
        playMusic(saved.queue, index, saved.repeat, saved.volume)
    }

    fun enqueueMusic(requests: List<PlayerMediaRequest>, next: Boolean = false) {
        requireMainThread()
        check(_state.value.request?.isVideoListening != true) { "请先返回视频或播放音乐，再编辑音乐队列" }
        require(requests.all { it.source == PlayerMediaSource.MUSIC })
        val saved = _music.value
        require(saved.queue.size + requests.size <= 2000) { "播放队列最多容纳 2000 首" }
        val queue = saved.queue.toMutableList().apply { addAll(if (next && isNotEmpty()) saved.index + 1 else size, requests) }
        _music.value = saved.copy(queue = queue)
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) { activeQueue = queue; activeQueueIndex = saved.index }
        saveMusicSnapshot()
    }

    fun removeMusicItem(index: Int) {
        requireMainThread()
        val saved = _music.value
        require(index in saved.queue.indices)
        val queue = saved.queue.toMutableList().apply { removeAt(index) }
        if (queue.isEmpty()) { stopMusic(); return }
        if (index == saved.index) { playMusic(queue, index.coerceAtMost(queue.lastIndex), saved.repeat, saved.volume); return }
        val currentIndex = if (index < saved.index) saved.index - 1 else saved.index
        // 在解析中改变队列必须重新发起，防止旧请求将删除的条目带回。
        if (saved.resolving) { playMusic(queue, currentIndex, saved.repeat, saved.volume, saved.positionSeconds); return }
        _music.value = saved.copy(queue = queue, index = currentIndex)
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) { activeQueue = queue; activeQueueIndex = currentIndex }
        saveMusicSnapshot()
    }

    fun moveMusicItem(from: Int, to: Int) {
        requireMainThread()
        check(_state.value.request?.isVideoListening != true) { "听视频期间不能重排视频队列" }
        _music.value = moveMusicQueueItem(_music.value, from, to)
        // 解析回调以最新队列及当前索引发布同一歌曲，重排不重启播放或网络解析。
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && !_music.value.resolving) {
            activeQueue = _music.value.queue
            activeQueueIndex = _music.value.index
        }
        saveMusicSnapshot()
    }

    private fun requestMusicPlayback() {
        // 同步准备失败后不能再申请播放许可，否则服务回调会清掉错误并恢复旧媒体。
        if (!canRequestMusicPlayback(_state.value, _music.value, musicPositionOwner, musicRevision)) return
        try {
            MusicPlaybackService.requestPlayback(appContext, musicPlaybackGate.request())
        } catch (error: Exception) {
            onMusicServiceFailure("系统不允许启动后台音乐，请在前台重试")
        }
    }

    internal fun acceptsMusicPlayRequest(request: Long): Boolean =
        musicPlaybackGate.accepts(request) &&
            canRequestMusicPlayback(_state.value, _music.value, musicPositionOwner, musicRevision)

    internal fun onMusicServiceReady(request: Long) {
        requireMainThread()
        if (!acceptsMusicPlayRequest(request)) return
        musicPlaybackGate.grant(request)
        _state.value = _state.value.copy(paused = false, error = null)
        if (pendingMediaLoad != null) startPendingMediaLoad() else runtimeConnection.setPaused(false)
    }

    internal fun onMusicServiceFailure(message: String) {
        if (_state.value.presentation != PlayerPresentation.AUDIO_ONLY) return
        setPaused(true)
        _state.value = _state.value.copy(error = message, loading = false)
    }

    private fun suspendMusicForVideo(presentation: PlayerPresentation) {
        interruptMusic()
        if (presentation != PlayerPresentation.AUDIO_ONLY && _state.value.presentation == PlayerPresentation.AUDIO_ONLY) {
            setPaused(true)
        }
    }

    private fun interruptMusic() {
        if (_music.value.resolving ||
            (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && _music.value.queue.isNotEmpty())) {
            saveMusicSnapshot(interrupt = true)
        }
        musicResolveJob?.cancel()
        musicRevision++
        musicPositionOwner = null
        musicPlaybackGate.invalidate()
    }

    private fun saveMusicSnapshot(interrupt: Boolean = false) {
        val saved = resolveMusicSnapshot(
            _music.value, _state.value, musicPositionOwner, musicRevision,
            loadPermitted = musicPlaybackGate.allowed && pendingMediaLoad == null && lastLoadCommandId != null,
            interrupt = interrupt,
        )
        _music.value = saved
        // 浏览器 Cookie、导入字幕和分离音轨只在原会话有效，不能写成丢失授权的普通音乐直链。
        if (saved.queue.any { it.isVideoListening }) return
        mainScope.launch {
            runCatching { musicSnapshotMutex.withLock { withContext(Dispatchers.IO) { musicSnapshotStore.write(saved) } } }
                .onFailure { _music.value = _music.value.copy(error = "音乐恢复记录保存失败") }
        }
    }

    private var qualitySwitchJob: kotlinx.coroutines.Job? = null

    fun switchQuality(quality: Int) {
        requireMainThread()
        val original = _state.value
        val request = original.request ?: return
        val resolve = request.resolveQuality ?: return
        if (quality == request.selectedQuality || original.loading || original.seeking || queueResolveJob?.isActive == true ||
            original.runtimeState != PlayerRuntimeState.ACTIVE) return
        require(request.qualityOptions.any { it.id == quality }) { "所选画质不可用" }
        qualitySwitchJob?.cancel()
        val loadGeneration = original.loadGeneration
        _state.value = original.copy(companionLoading = true, companionError = null)
        qualitySwitchJob = mainScope.launch {
            var prepared: PlayerMediaTransportResolver? = null
            try {
                val next = resolve(quality)
                val resolved = playerQualityReplacement(request, next, quality)
                val resolver = PlayerMediaTransportResolver(appContext)
                prepared = resolver
                val transport = withContext(Dispatchers.IO) {
                    resolver.resolveNetworkTransport(resolved.requestId, resolved.uri, resolved.headers, resolved.externalAudioUri, resolved.filterHlsAds)
                }
                var current = _state.value
                if (current.request?.requestId != request.requestId || current.loadGeneration != loadGeneration) return@launch
                if (current.request.source != request.source || current.request.isVideoListening) {
                    _state.value = current.copy(companionLoading = false)
                    return@launch
                }
                endLongPressSpeedBoost()
                current = _state.value
                // 解析期间旧视频继续播放；仅提交时取最新位置，保留暂停、倍速、队列、弹幕和 Surface。
                val config =
                    settingsStore.current.toRuntimeConfig(
                        shaderFiles = shaderManager.resolveShaderFiles(current.anime4KMode),
                        frameInterpolationOverride = current.frameInterpolation,
                    )
                val previous = mediaTransportResolver
                mediaTransportResolver = resolver
                prepared = null
                val position = playerQualityStartPosition(current)
                pendingUserSeekCommandId = null
                pendingUserSeekLoadCommandId = null
                pendingUserSeekCommandTargetSeconds = null
                pendingThumbnailCommandId = null
                pendingMediaLoad = PendingMediaLoad(resolved.requestId, resolved.uri, resolved.headers, config, current.speed,
                    transport.target, transport.transport.persistedId, transport.externalAudioTarget, position)
                _state.value = current.copy(request = resolved, loadGeneration = current.loadGeneration + 1,
                    mediaTransport = transport.transport.persistedId, companionLoading = false, seekPreview = null,
                    pendingSeekTargetSeconds = null, seeking = false, positionSeconds = position)
                try { startPendingMediaLoad() } finally { previous?.close() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (_state.value.request?.requestId == request.requestId &&
                    (_state.value.loadGeneration == loadGeneration ||
                        _state.value.loadGeneration == loadGeneration + 1 && _state.value.request?.selectedQuality == quality)) {
                    _state.value = _state.value.copy(companionLoading = false, companionError = "画质切换失败，请检查网络及账号权限")
                    PlayerDebugLogBuffer.append(PlayerDebugLogLevel.ERROR, TAG, "画质切换失败 type=${error.javaClass.simpleName}")
                }
            } finally {
                prepared?.close()
            }
        }
    }

    fun open(request: PlayerMediaRequest, presentation: PlayerPresentation) {
        requireMainThread()
        check(_state.value.runtimeState != PlayerRuntimeState.CLOSING) { "播放器正在关闭，请稍后重试" }
        suspendMusicForVideo(presentation)
        activeQueue = listOf(request)
        activeQueueIndex = 0
        openInternal(request, presentation, clearDiagnostics = true)
    }

    fun openQueue(
        queue: List<PlayerMediaRequest>,
        currentIndex: Int,
        presentation: PlayerPresentation,
    ) {
        requireMainThread()
        require(queue.isNotEmpty()) { "Player queue cannot be empty" }
        require(currentIndex in queue.indices) { "Player queue index is out of bounds" }
        check(_state.value.runtimeState != PlayerRuntimeState.CLOSING) { "播放器正在关闭，请稍后重试" }
        suspendMusicForVideo(presentation)
        activeQueue = queue.toList()
        activeQueueIndex = currentIndex
        openInternal(queue[currentIndex], presentation, clearDiagnostics = true)
    }

    private fun openInternal(
        request: PlayerMediaRequest,
        presentation: PlayerPresentation,
        clearDiagnostics: Boolean,
    ) {
        requireMainThread()
        clearSeekPreview()
        seekPreviewCache.evictAll()
        qualitySwitchJob?.cancel()
        qualitySwitchJob = null
        listeningCommand = null
        listeningSubtitleJob?.cancel(); listeningSubtitleJob = null
        listeningVideoRequest = null
        if (presentation != PlayerPresentation.AUDIO_ONLY) musicBeforeListening?.let { _music.value = it }
        musicBeforeListening = null
        cancelQueueResolution()
        if (_state.value.request?.requestId != request.requestId) {
            activeLongPressSpeedBoost = null
        }
        if (_state.value.runtimeState == PlayerRuntimeState.CLOSING) {
            setError(
                "播放器正在关闭，无法接收新的媒体请求",
                IllegalStateException("Player runtime is closing"),
            )
            return
        }
        val settings = if (presentation == PlayerPresentation.AUDIO_ONLY) settingsStore.current.copy(
            volumeBoostEnabled = false,
            audioOptions = PlayerAudioOptions(),
            networkCachePolicy = PlayerNetworkCachePolicy.BALANCED,
        ) else settingsStore.current
        val queueAwareState =
            _state.value.copy(
                queueIndex = activeQueueIndex,
                queueSize = activeQueue.size,
                seekPreview = null,
            )
        val transition =
            resolvePlayerOpenTransition(queueAwareState, request, presentation, settings)
        if (!transition.shouldLoad) {
            _state.value = transition.state
            // A repeated candidate click may only change presentation. It still has to pass
            // through the shared Surface lease transfer so a floating owner is detached before
            // the fullscreen Activity is requested.
            prepareSurfaceLeaseForPresentation(presentation)
            return
        }

        if (presentation == PlayerPresentation.AUDIO_ONLY) {
            // 音乐与视频共享内核，但视频附加资源和定时器不能进入音乐会话。
            companions.close()
            setSleepTimer(null)
        } else companions.open(request)
        pendingTrackCommands.clear()
        subtitleRevision++
        subtitleJob?.cancel()

        if (clearDiagnostics) {
            PlayerDebugLogBuffer.clear()
        }
        PlayerCrashJournal.clear(appContext)
        PlayerDebugLogBuffer.append(
            TAG,
            "打开媒体 request=${shortPlayerDiagnosticId(request.requestId)} source=${request.source} " +
                "decoderBackend=${settings.decoderBackend.persistedId} " +
                "renderingProfile=${settings.renderingProfile.persistedId} " +
                "media=${describePlayerMediaUriForDiagnostics(request.uri)} " +
                "headerCount=${request.headers.size}",
        )
        val initialSpeed = if (presentation == PlayerPresentation.AUDIO_ONLY)
            MusicWorkspace.getInstance(appContext).number("player.speed", 1.0).takeIf(::isSupportedPlayerSpeed) ?: 1.0
            else transition.state.speed
        _state.value = transition.state.copy(mediaTransport = "unresolved", speed = initialSpeed)
        mediaTransportResolver?.close()
        mediaTransportResolver = null
        if (request.persistPlaybackHistory) {
            mainScope.launch(Dispatchers.IO) {
                historyStore.recordMediaPlayback(
                    uri = request.uri,
                    title = request.title,
                    sourcePageUrl = request.sourcePageUrl.orEmpty(),
                )
            }
        }
        prepareSurfaceLeaseForPresentation(presentation)
        pendingMediaLoad = null
        lastLoadCommandId = null
        pendingUserSeekCommandId = null
        pendingUserSeekLoadCommandId = null
        pendingUserSeekCommandTargetSeconds = null
        pendingThumbnailCommandId = null
        try {
            val shaderFiles = shaderManager.resolveShaderFiles(transition.state.anime4KMode)
            val config = settings.toRuntimeConfig(shaderFiles, transition.state.frameInterpolation)
            _state.value = _state.value.copy(activeShaderFiles = shaderFiles)
            pendingMediaLoad =
                PendingMediaLoad(
                    requestId = request.requestId,
                    uri = request.uri,
                    headers = request.headers.toMap(),
                    config = config,
                    initialSpeed = initialSpeed,
                    target = request.uri.takeUnless(::isPlayerNetworkMediaUri),
                    transportId =
                        when {
                            isPlayerNetworkMediaUri(request.uri) -> null
                            request.uri.startsWith("content:", ignoreCase = true) ||
                            request.uri.startsWith("file:", ignoreCase = true) ||
                            request.uri.substringBefore(':', missingDelimiterValue = "").isBlank() ->
                                PlayerRuntimeMediaTransport.LOCAL_DESCRIPTOR.persistedId
                            else -> PlayerRuntimeMediaTransport.DIRECT.persistedId
                        },
                )
            preparePendingMediaTransport(request.requestId, request.uri, request.headers, request.externalAudioUri,request.filterHlsAds)
            when (_state.value.runtimeState) {
                PlayerRuntimeState.STOPPED,
                PlayerRuntimeState.DEAD,
                -> connectRuntime(config)
                PlayerRuntimeState.BINDING -> Unit
                PlayerRuntimeState.READY,
                PlayerRuntimeState.ACTIVE,
                -> startPendingMediaLoad()
                PlayerRuntimeState.CLOSING ->
                    error("Player runtime entered closing during open")
            }
        } catch (error: Exception) {
            setError("无法加载视频：${error.message ?: error.javaClass.simpleName}", error)
        }
    }

    fun requestFullscreenFromFloating() {
        requireMainThread()
        val snapshot = _state.value
        if (!snapshot.hasMedia || snapshot.presentation != PlayerPresentation.FLOATING_PLAYER) return
        if (snapshot.surfaceLease.currentOwner != null && snapshot.surfaceLease.phase != PlayerSurfaceTransferPhase.FLOATING_ACTIVE) return
        val nextLease =
            when (snapshot.surfaceLease.currentOwner?.role) {
                PlayerSurfaceRole.FLOATING ->
                    beginFloatingToFullscreenTransfer(snapshot.surfaceLease)
                null ->
                    requestFullscreenActivityLaunchIfReady(
                        preparePlayerSurfaceLease(
                            snapshot.surfaceLease,
                            PlayerSurfaceRole.FULLSCREEN,
                        ),
                    )
                PlayerSurfaceRole.FULLSCREEN ->
                    error("Fullscreen Surface already owns the player lease")
            }
        discardSupersededPendingSurface(nextLease)
        _state.value =
            snapshot.copy(
                presentation = PlayerPresentation.FULLSCREEN_PLAYER,
                surfaceLease = nextLease,
            )
        PlayerDebugLogBuffer.append(
            TAG,
            "请求悬浮转全屏 phase=${nextLease.phase}",
        )
    }

    fun requestFullscreenActivityLaunchWhenReady() {
        requireMainThread()
        val snapshot = _state.value
        if (snapshot.presentation != PlayerPresentation.FULLSCREEN_PLAYER) return
        _state.value =
            snapshot.copy(
                surfaceLease =
                    requestFullscreenActivityLaunchIfReady(snapshot.surfaceLease),
            )
    }

    fun requestExitFullscreen(): Boolean {
        requireMainThread()
        val snapshot = _state.value
        if (!snapshot.hasMedia) return false
        if (!shouldReturnFullscreenPlayerToFloating(snapshot, settingsStore.current) ||
            !android.provider.Settings.canDrawOverlays(appContext)) {
            close()
            return false
        }
        PlayerFloatingService.start(appContext, enterFromFullscreen = true)
        // 服务启动成功后由服务请求交接；这里保持 Activity 可见，避免异步启动前抢先退后台。
        return true
    }

    fun requestFloating(): Long? {
        requireMainThread()
        val snapshot = _state.value
        if (!snapshot.hasMedia || snapshot.presentation != PlayerPresentation.FULLSCREEN_PLAYER) return null
        if (!canRequestPlayerFloatingTransfer(snapshot.surfaceLease)) return null
        endLongPressSpeedBoost()
        if (snapshot.surfaceLease.transferTarget == PlayerSurfaceRole.FLOATING) return snapshot.surfaceLease.fullscreenFinishRequestId
        if (snapshot.surfaceLease.currentOwner != null && snapshot.surfaceLease.phase != PlayerSurfaceTransferPhase.FULLSCREEN_ACTIVE) return null
        snapshot.surfaceLease.fullscreenFinishRequestId?.let { return it }
        val nextLease =
            when (snapshot.surfaceLease.currentOwner?.role) {
                PlayerSurfaceRole.FULLSCREEN ->
                    beginFullscreenToFloatingTransfer(snapshot.surfaceLease)
                null ->
                    requestFullscreenActivityFinish(
                        preparePlayerSurfaceLease(
                            snapshot.surfaceLease,
                            PlayerSurfaceRole.FLOATING,
                        ),
                    )
                PlayerSurfaceRole.FLOATING ->
                    error("Floating Surface already owns the player lease")
            }
        discardSupersededPendingSurface(nextLease)
        _state.value =
            snapshot.copy(
                presentation =
                    if (nextLease.currentOwner == null) {
                        PlayerPresentation.FLOATING_PLAYER
                    } else {
                        snapshot.presentation
                    },
                surfaceLease = nextLease,
            )
        PlayerDebugLogBuffer.append(
            TAG,
            "请求退出全屏 nextPresentation=${_state.value.presentation} phase=${nextLease.phase}",
        )
        return nextLease.fullscreenFinishRequestId
    }

    fun registerSurfaceOwner(role: PlayerSurfaceRole, ownerToken: String): Long? {
        requireMainThread()
        if (!_state.value.hasMedia) return null
        val registration =
            registerPlayerSurfaceOwner(_state.value.surfaceLease, role, ownerToken)
        val generation = registration.generation
        if (generation == null) {
            PlayerDebugLogBuffer.append(
                TAG,
                "拒绝过期 Surface 登记 role=$role phase=${registration.state.phase}",
            )
            return null
        }
        discardSupersededPendingSurface(registration.state)
        _state.value = _state.value.copy(surfaceLease = registration.state)
        PlayerDebugLogBuffer.append(
            TAG,
            "登记 Surface role=$role generation=$generation phase=${registration.state.phase}",
        )
        return generation
    }

    fun attachSurface(
        role: PlayerSurfaceRole,
        ownerToken: String,
        generation: Long,
        surface: Surface,
        width: Int,
        height: Int,
    ) {
        requireMainThread()
        if (!_state.value.hasMedia || !surface.isValid) return
        val lease = _state.value.surfaceLease
        val active = activeSurfaceLease
        if (
            isCurrentPlayerSurfaceOwner(lease, role, ownerToken, generation) &&
                active?.surface === surface
        ) {
            runtimeConnection.updateSurface(generation, width, height)
            return
        }
        if (!isPendingPlayerSurfaceTarget(lease, role, ownerToken, generation)) {
            PlayerDebugLogBuffer.append(
                TAG,
                "忽略过期 Surface attach role=$role generation=$generation phase=${lease.phase}",
            )
            return
        }
        pendingSurfaceLease =
            SurfaceParcel(
                role = role,
                ownerToken = ownerToken,
                generation = generation,
                surface = surface,
                width = width,
                height = height,
            )
        if (lease.currentOwner != null || !lease.nativeDetachCompleted) {
            PlayerDebugLogBuffer.append(
                TAG,
                "Surface 等待旧租约释放 role=$role generation=$generation phase=${lease.phase}",
            )
            return
        }
        requestPendingSurfaceAttach()
    }

    fun updateSurface(
        role: PlayerSurfaceRole,
        ownerToken: String,
        generation: Long,
        surface: Surface,
        width: Int,
        height: Int,
    ) {
        requireMainThread()
        val active = activeSurfaceLease
        if (
            isCurrentPlayerSurfaceOwner(
                _state.value.surfaceLease,
                role,
                ownerToken,
                generation,
            ) &&
                active?.surface === surface
        ) {
            runtimeConnection.updateSurface(generation, width, height)
            return
        }
        pendingSurfaceLease
            ?.takeIf { pending ->
                pending.role == role &&
                    pending.ownerToken == ownerToken &&
                    pending.generation == generation &&
                    pending.surface === surface
            }
            ?.let { pending ->
                pendingSurfaceLease = pending.copy(width = width, height = height)
            }
    }

    fun detachSurface(
        role: PlayerSurfaceRole,
        ownerToken: String,
        generation: Long,
        surface: Surface?,
    ) {
        requireMainThread()
        val pending = pendingSurfaceLease
        if (
            pending != null &&
                pending.role == role &&
                pending.ownerToken == ownerToken &&
                pending.generation == generation &&
                (surface == null || pending.surface === surface)
        ) {
            if (_state.value.surfaceLease.nativeState == PlayerNativeSurfaceState.ATTACHING) {
                pendingSurfaceLease = pending.copy(detachRequested = true)
            } else {
                pendingSurfaceLease = null
                val lease = _state.value.surfaceLease
                if (isPendingPlayerSurfaceTarget(lease, role, ownerToken, generation)) {
                    _state.value =
                        _state.value.copy(
                            surfaceLease = lease.copy(pendingTarget = null),
                        )
                }
            }
            return
        }
        val active = activeSurfaceLease
        if (
            !isCurrentPlayerSurfaceOwner(
                _state.value.surfaceLease,
                role,
                ownerToken,
                generation,
            ) ||
                active == null ||
                (surface != null && active.surface !== surface)
        ) {
            PlayerDebugLogBuffer.append(
                TAG,
                "忽略过期 Surface destroy role=$role generation=$generation",
            )
            return
        }
        requestActiveSurfaceDetach()
    }

    fun togglePause() {
        requireMainThread()
        if (_state.value.hasMedia) setPaused(!_state.value.paused)
    }

    fun setPaused(paused: Boolean) {
        requireMainThread()
        if (paused && _music.value.resolving) interruptMusic()
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && !paused) {
            requestMusicPlayback()
            return
        }
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && paused) {
            if (!_music.value.suspended) saveMusicSnapshot()
            musicPlaybackGate.invalidate()
        }
        if (_state.value.hasMedia && (pendingMediaLoad != null || _state.value.runtimeState == PlayerRuntimeState.BINDING)) {
            _state.value = _state.value.copy(paused = paused)
            if(!applyingRemoteControl) localControls.tryEmit(false)
            return
        }
        if (!_state.value.hasMedia || !_state.value.runtimeState.acceptsCommands()) return
        if (runtimeConnection.setPaused(paused) != null) {
            _state.value = _state.value.copy(paused = paused)
            if(!applyingRemoteControl) localControls.tryEmit(false)
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.DEBUG,
                TAG,
                "发送暂停命令 paused=$paused",
            )
        }
    }

    private fun rememberMusicSeek(target: Double) {
        // 暂停时许可已撤销。只记录用户对本次加载明确指定的目标，拒绝其后的旧进度回报。
        if (musicPositionOwner?.matches(_state.value, _music.value, musicRevision) == true) {
            _music.value = _music.value.copy(positionSeconds = target)
        }
    }

    fun seekTo(positionSeconds: Double) {
        requireMainThread()
        require(positionSeconds.isFinite() && positionSeconds >= 0.0)
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && pendingMediaLoad != null) {
            musicInitialPosition = positionSeconds
            rememberMusicSeek(positionSeconds)
            _state.value = _state.value.copy(positionSeconds = positionSeconds)
            return
        }
        if (!_state.value.hasMedia || !_state.value.runtimeState.acceptsCommands()) return
        val duration = _state.value.durationSeconds
        val target =
            if (duration > 0.0) {
                positionSeconds.coerceIn(0.0, duration)
            } else {
                positionSeconds.coerceAtLeast(0.0)
        }
        if (
            pendingUserSeekCommandId != null &&
                pendingUserSeekLoadCommandId == lastLoadCommandId
        ) {
            // mpv 的 SEEK/PLAYBACK_RESTART 事件不携带命令 ID。同一媒体只保留一个运行时
            // seek 在途，后续交互合并为最新目标，避免旧重启事件提前确认并拉回新目标。
            rememberMusicSeek(target)
            _state.value =
                _state.value.copy(
                    positionSeconds = target,
                    pendingSeekTargetSeconds = target,
                )
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.DEBUG,
                TAG,
                "合并跳转目标 position=$target activeCommand=$pendingUserSeekCommandId",
            )
            if(!applyingRemoteControl) localControls.tryEmit(true)
            return
        }
        if(sendUserSeekCommand(target) && !applyingRemoteControl) localControls.tryEmit(true)
    }

    private fun sendUserSeekCommand(target: Double): Boolean {
        val commandId =
            runtimeConnection.seekTo(target, settingsStore.current.preciseSeeking)
            ?: return false
        pendingUserSeekCommandId = commandId
        pendingUserSeekLoadCommandId = lastLoadCommandId
        pendingUserSeekCommandTargetSeconds = target
        rememberMusicSeek(target)
        _state.value =
            _state.value.copy(
                positionSeconds = target,
                pendingSeekTargetSeconds = target,
                bufferedPositionSeconds = null,
                subtitleText = "",
            )
        PlayerDebugLogBuffer.append(
            PlayerDebugLogLevel.DEBUG,
            TAG,
            "发送跳转命令 command=$commandId position=$target " +
                "precise=${settingsStore.current.preciseSeeking}",
        )
        return true
    }

    fun seekBackward() {
        seekBy(-settingsStore.current.seekStepSeconds)
    }

    fun seekForward() {
        seekBy(settingsStore.current.seekStepSeconds)
    }

    fun seekBy(seconds: Int) {
        requireMainThread()
        // 相对快退在片头会产生负值；绝对seek入口仍拒绝非法目标，相对入口先夹紧。
        val position = _state.value.positionSeconds
        if (position.isFinite()) seekTo((position + seconds).coerceAtLeast(0.0))
    }

    fun setSpeed(speed: Double) {
        requireMainThread()
        require(isSupportedPlayerSpeed(speed)) { "Unsupported player speed: $speed" }
        if (!_state.value.hasMedia || !_state.value.runtimeState.acceptsCommands()) return
        activeLongPressSpeedBoost = null
        if (runtimeConnection.setSpeed(speed) != null) {
            _state.value = _state.value.copy(speed = speed)
            if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY && _state.value.request?.isVideoListening != true)
                MusicWorkspace.getInstance(appContext).setting("player.speed", speed)
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.DEBUG,
                TAG,
                "发送倍速命令 speed=$speed",
            )
            if (_state.value.presentation != PlayerPresentation.AUDIO_ONLY && settingsStore.current.rememberPlaybackSpeed) {
                settingsStore.setLastPlaybackSpeed(speed)
            }
        }
    }

    fun beginLongPressSpeedBoost(): LongPressSpeedBoostResult? {
        requireMainThread()
        activeLongPressSpeedBoost?.let { active ->
            return LongPressSpeedBoostResult(
                originalSpeed = active.originalSpeed,
                boostedSpeed = active.boostedSpeed,
            )
        }
        val snapshot = _state.value
        if (!snapshot.hasMedia || !snapshot.runtimeState.acceptsCommands()) return null
        val boostedSpeed = resolveLongPressPlayerSpeed(snapshot.speed) ?: return null
        if (runtimeConnection.setSpeed(boostedSpeed) == null) return null
        activeLongPressSpeedBoost =
            ActiveLongPressSpeedBoost(
                requestId = requireNotNull(snapshot.request).requestId,
                loadGeneration = snapshot.loadGeneration,
                runtimeGeneration = snapshot.runtimeGeneration,
                originalSpeed = snapshot.speed,
                boostedSpeed = boostedSpeed,
            )
        _state.value = snapshot.copy(speed = boostedSpeed)
        PlayerDebugLogBuffer.append(
            PlayerDebugLogLevel.DEBUG,
            TAG,
            "开始长按加速 original=${snapshot.speed} boosted=$boostedSpeed",
        )
        return LongPressSpeedBoostResult(
            originalSpeed = snapshot.speed,
            boostedSpeed = boostedSpeed,
        )
    }

    fun endLongPressSpeedBoost() {
        requireMainThread()
        val active = activeLongPressSpeedBoost ?: return
        activeLongPressSpeedBoost = null
        val snapshot = _state.value
        if (
            snapshot.request?.requestId != active.requestId ||
                snapshot.loadGeneration != active.loadGeneration ||
                snapshot.runtimeGeneration != active.runtimeGeneration ||
                !snapshot.runtimeState.acceptsCommands()
        ) {
            return
        }
        if (runtimeConnection.setSpeed(active.originalSpeed) == null) {
            setError(
                "无法恢复长按加速前的播放速度",
                IllegalStateException("Player runtime is unavailable"),
            )
            return
        }
        _state.value = snapshot.copy(speed = active.originalSpeed)
        PlayerDebugLogBuffer.append(
            PlayerDebugLogLevel.DEBUG,
            TAG,
            "结束长按加速 restore=${active.originalSpeed}",
        )
    }

    fun setAudioTrack(trackId: Int) {
        requireMainThread()
        val snapshot = _state.value
        if (!snapshot.hasMedia || !snapshot.runtimeState.acceptsCommands()) return
        if (runtimeConnection.setAudioTrack(trackId) != null) {
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.DEBUG,
                TAG,
                "发送音轨切换命令 track=$trackId",
            )
            _state.value =
                snapshot.copy(
                    selectedAudioTrackId = trackId.takeIf { it >= 0 },
                    audioTracks =
                        snapshot.audioTracks.map { track ->
                            track.copy(selected = track.id == trackId)
                        },
                )
        }
    }

    fun setSubtitleTrack(trackId: Int?) {
        requireMainThread()
        val snapshot = _state.value
        if (!snapshot.hasMedia || !snapshot.runtimeState.acceptsCommands()) return
        if (runtimeConnection.setSubtitleTrack(trackId) != null) {
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.DEBUG,
                TAG,
                "发送字幕切换命令 track=${trackId ?: "off"}",
            )
            _state.value =
                snapshot.copy(
                    selectedSubtitleTrackId = trackId,
                    subtitleText = "",
                    subtitleTracks =
                        snapshot.subtitleTracks.map { track ->
                            track.copy(selected = track.id == trackId)
                        },
                )
        }
    }

    fun setVideoFitMode(mode: PlayerVideoFitMode) {
        requireMainThread()
        if (!_state.value.hasMedia || !_state.value.runtimeState.acceptsCommands()) return
        if (runtimeConnection.applyVideoFitMode(mode.toRuntimeId()) != null) {
            _state.value = _state.value.copy(videoFitMode = mode)
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.DEBUG,
                TAG,
                "发送画面模式命令 mode=$mode",
            )
        }
    }

    fun addExternalTrack(requestId: String, uri: String, title: String, subtitle: Boolean) {
        requireMainThread()
        if (_state.value.request?.requestId != requestId) return
        if (_state.value.loading || !_state.value.runtimeState.acceptsCommands()) {
            _state.value = _state.value.copy(companionError = "视频尚未加载完成，请稍后重新导入", companionLoading = false)
            return
        }
        val loadId = lastLoadCommandId ?: return
        val command = runtimeConnection.addExternalTrack(loadId, uri, title, subtitle)
        if (command == null) {
            _state.value = _state.value.copy(companionError = "播放器尚未就绪，请稍后重新导入")
        } else {
            pendingTrackCommands[command] = requestId
            _state.value = _state.value.copy(companionError = null, companionLoading = true)
        }
    }

    fun loadOnlineSubtitle(requestId: String, subtitle: PlayerOnlineSubtitle) {
        requireMainThread()
        if (_state.value.request?.requestId != requestId || !_state.value.runtimeState.acceptsCommands()) return
        if (importedSubtitleFiles.size >= 32) {
            _state.value = _state.value.copy(companionError = "本次会话最多导入 32 个在线字幕，请关闭播放器后重试")
            return
        }
        subtitleJob?.cancel()
        val revision = ++subtitleRevision
        subtitleJob = mainScope.launch {
            _state.value = _state.value.copy(companionLoading = true, companionError = null)
            var file: File? = null
            try {
                withContext(Dispatchers.IO) {
                    val text = subtitle.loadSrt()
                    require(text.toByteArray(Charsets.UTF_8).size <= 8 * 1024 * 1024) { "字幕超过 8 MB 限制" }
                    val directory = File(appContext.cacheDir, "player-imported-subtitles").apply { mkdirs() }
                    file = File.createTempFile("subtitle-", ".srt", directory)
                    requireNotNull(file).writeText(text, Charsets.UTF_8)
                }
                val downloaded = requireNotNull(file)
                if (revision != subtitleRevision || _state.value.request?.requestId != requestId) {
                    downloaded.delete()
                    return@launch
                }
                importedSubtitleFiles += downloaded
                addExternalTrack(requestId, android.net.Uri.fromFile(downloaded).toString(), subtitle.title, true)
            } catch (error: kotlinx.coroutines.CancellationException) { file?.delete(); throw error }
            catch (_: Exception) {
                file?.delete()
                if (revision == subtitleRevision) _state.value = _state.value.copy(companionError = "在线字幕加载失败，请检查网络后重试", companionLoading = false)
            }
        }
    }

    fun setSleepTimer(minutes: Int?) {
        requireMainThread()
        require(minutes == null || minutes in 1..180)
        sleepJob?.cancel()
        _sleepDeadline.value = minutes?.let { android.os.SystemClock.elapsedRealtime() + it * 60_000L }
        if (minutes != null) sleepJob = mainScope.launch {
            delay(minutes * 60_000L)
            _sleepDeadline.value = null
            setPaused(true)
        }
    }

    fun removeExternalTrack(track: PlayerTrack, subtitle: Boolean) {
        requireMainThread()
        if (!track.external) return
        val loadId = lastLoadCommandId ?: return
        runtimeConnection.removeExternalTrack(loadId, track.id, subtitle)?.let { command ->
            pendingTrackCommands[command] = _state.value.request?.requestId.orEmpty()
        }
    }

    fun setTrackDelay(seconds: Double, subtitle: Boolean) {
        requireMainThread()
        val loadId = lastLoadCommandId ?: return
        val snapshot = _state.value
        val sub = if (subtitle) seconds.coerceIn(-600.0, 600.0) else snapshot.subtitleDelaySeconds
        val audio = if (!subtitle) seconds.coerceIn(-30.0, 30.0) else snapshot.audioDelaySeconds
        val command = runtimeConnection.setTrackDelays(loadId, sub, audio)
        if (command != null) {
            pendingTrackCommands[command] = snapshot.request?.requestId.orEmpty()
            _state.value = snapshot.copy(subtitleDelaySeconds = sub, audioDelaySeconds = audio)
        }
    }

    fun queueItems(): List<PlayerMediaRequest> = activeQueue.toList()

    fun playQueueItem(index: Int) {
        requireMainThread()
        if (index !in activeQueue.indices || index == activeQueueIndex) return
        openQueueItem(index)
    }

    fun cycleAudioTrack() {
        requireMainThread()
        val snapshot = _state.value
        if (snapshot.audioTracks.isEmpty()) return
        val currentIndex =
            snapshot.audioTracks.indexOfFirst { track ->
                track.id == snapshot.selectedAudioTrackId
            }
        setAudioTrack(snapshot.audioTracks[(currentIndex + 1).mod(snapshot.audioTracks.size)].id)
    }

    fun cycleSubtitleTrack() {
        requireMainThread()
        val snapshot = _state.value
        if (snapshot.subtitleTracks.isEmpty()) return
        val currentIndex =
            snapshot.subtitleTracks.indexOfFirst { track ->
                track.id == snapshot.selectedSubtitleTrackId
            }
        if (
            snapshot.selectedSubtitleTrackId != null &&
                currentIndex == snapshot.subtitleTracks.lastIndex
        ) {
            setSubtitleTrack(null)
            return
        }
        val next = snapshot.subtitleTracks[(currentIndex + 1).coerceAtLeast(0)]
        setSubtitleTrack(next.id)
    }

    fun cycleVideoFitMode() {
        requireMainThread()
        setVideoFitMode(_state.value.videoFitMode.next())
    }

    fun cycleAnime4KMode() {
        requireMainThread()
        val current = _state.value.anime4KMode
        val next = Anime4KMode.entries[(current.ordinal + 1) % Anime4KMode.entries.size]
        setAnime4KMode(next)
    }

    fun setAnime4KMode(mode: Anime4KMode) {
        requireMainThread()
        if (settingsStore.current.rememberAnime4KMode) {
            settingsStore.setAnime4KMode(mode)
            return
        }
        if (!_state.value.runtimeState.acceptsCommands()) return
        try {
            val shaderFiles = shaderManager.resolveShaderFiles(mode)
            val config =
                settingsStore.current.toRuntimeConfig(
                    shaderFiles = shaderFiles,
                    frameInterpolationOverride = _state.value.frameInterpolation,
                )
            if (runtimeConnection.applySettings(config) != null) {
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.DEBUG,
                    TAG,
                    "发送 Anime4K 设置命令 mode=$mode shaderCount=${shaderFiles.size}",
                )
                _state.value =
                    _state.value.copy(
                        anime4KMode = mode,
                        activeShaderFiles = shaderFiles,
                    )
            }
        } catch (error: Exception) {
            setError(
                "无法切换 Anime4K 模式：${error.message ?: error.javaClass.simpleName}",
                error,
            )
        }
    }

    fun setFrameInterpolation(next: PlayerFrameInterpolationSettings) {
        requireMainThread()
        val stored = settingsStore.current
        if (stored.rememberFrameInterpolation) {
            settingsStore.setFrameInterpolation(next)
            return
        }
        // 即便未开启“记忆插帧开关”，细调选项（倍率、伪影抑制、切镜、字幕保护、帧率上限、FPS浮标）也保持用户偏好。
        val storedOptionsUpdated = stored.frameInterpolation.copy(
            multiplier = next.multiplier,
            artifactMasking = next.artifactMasking,
            sceneChangeMode = next.sceneChangeMode,
            maxOutputFps = next.maxOutputFps,
            subtitleGuard = next.subtitleGuard,
            showFpsHud = next.showFpsHud,
        )
        val optionsChanged = storedOptionsUpdated != stored.frameInterpolation
        if (!_state.value.runtimeState.acceptsCommands()) {
            _state.value = _state.value.copy(frameInterpolation = next)
            if (optionsChanged) {
                settingsStore.setFrameInterpolation(storedOptionsUpdated)
            }
            return
        }
        // 当细调参数变化时，先更新本地当前模式再写入 store，由唯一 settingsStore 监听通道单次下发 IPC，避免重复发两次命令。
        if (optionsChanged) {
            _state.value =
                _state.value.copy(
                    frameInterpolation = next,
                    frameInterpolationTelemetry =
                        if (next.enabled) {
                            _state.value.frameInterpolationTelemetry
                        } else {
                            PlayerFrameInterpolationTelemetry()
                        },
                )
            settingsStore.setFrameInterpolation(storedOptionsUpdated)
            return
        }
        try {
            val shaderFiles = shaderManager.resolveShaderFiles(_state.value.anime4KMode)
            val config =
                stored.toRuntimeConfig(
                    shaderFiles = shaderFiles,
                    frameInterpolationOverride = next,
                )
            if (runtimeConnection.applySettings(config) != null) {
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.INFO,
                    TAG,
                    "发送 GPU 光流插帧设置 mode=${next.mode.persistedId} " +
                        "multiplier=${next.multiplier.persistedId} " +
                        "masking=${next.artifactMasking.persistedId} maxFps=${next.maxOutputFps} " +
                        "sr=${_state.value.anime4KMode.persistedId}",
                )
                _state.value =
                    _state.value.copy(
                        frameInterpolation = next,
                        frameInterpolationTelemetry =
                            if (next.enabled) {
                                _state.value.frameInterpolationTelemetry
                            } else {
                                PlayerFrameInterpolationTelemetry()
                            },
                    )
            }
        } catch (error: Exception) {
            setError(
                "无法切换 GPU 光流插帧：${error.message ?: error.javaClass.simpleName}",
                error,
            )
        }
    }

    fun setFrameInterpolationMode(mode: PlayerFrameInterpolationMode) {
        setFrameInterpolation(_state.value.frameInterpolation.copy(mode = mode))
    }

    /** 原子应用超分 + 插帧推荐组合，单次下发运行时配置避免重复切换与画面闪断。 */
    fun applyVisualEnhancementCombo(
        anime4KMode: Anime4KMode,
        frameInterpolation: PlayerFrameInterpolationSettings,
    ) {
        requireMainThread()
        val stored = settingsStore.current
        val storedVfiNext =
            if (stored.rememberFrameInterpolation) {
                frameInterpolation
            } else {
                stored.frameInterpolation.copy(
                    multiplier = frameInterpolation.multiplier,
                    artifactMasking = frameInterpolation.artifactMasking,
                    sceneChangeMode = frameInterpolation.sceneChangeMode,
                    maxOutputFps = frameInterpolation.maxOutputFps,
                    subtitleGuard = frameInterpolation.subtitleGuard,
                    showFpsHud = frameInterpolation.showFpsHud,
                )
            }
        val persistAnime4K = stored.rememberAnime4KMode && stored.anime4KMode != anime4KMode
        val persistVfi = storedVfiNext != stored.frameInterpolation
        if (!_state.value.runtimeState.acceptsCommands()) {
            _state.value =
                _state.value.copy(
                    anime4KMode = anime4KMode,
                    frameInterpolation = frameInterpolation,
                )
            if (persistAnime4K || persistVfi) {
                settingsStore.setVisualEnhancementCombo(
                    anime4KMode = if (persistAnime4K) anime4KMode else null,
                    frameInterpolation = if (persistVfi) storedVfiNext else null,
                )
            }
            return
        }
        if (persistAnime4K || persistVfi) {
            // 先更新本地当前超分/插帧模式，再通过唯一 settingsStore 通道单次原子发布并下发 IPC。
            _state.value =
                _state.value.copy(
                    anime4KMode = anime4KMode,
                    frameInterpolation = frameInterpolation,
                    frameInterpolationTelemetry =
                        if (frameInterpolation.enabled) {
                            _state.value.frameInterpolationTelemetry
                        } else {
                            PlayerFrameInterpolationTelemetry()
                        },
                )
            settingsStore.setVisualEnhancementCombo(
                anime4KMode = if (persistAnime4K) anime4KMode else null,
                frameInterpolation = if (persistVfi) storedVfiNext else null,
            )
            return
        }
        try {
            val shaderFiles = shaderManager.resolveShaderFiles(anime4KMode)
            val config =
                stored.toRuntimeConfig(
                    shaderFiles = shaderFiles,
                    frameInterpolationOverride = frameInterpolation,
                )
            if (runtimeConnection.applySettings(config) != null) {
                PlayerDebugLogBuffer.append(
                    PlayerDebugLogLevel.INFO,
                    TAG,
                    "应用画质增强组合 sr=${anime4KMode.persistedId} " +
                        "vfi=${frameInterpolation.mode.persistedId}/${frameInterpolation.multiplier.persistedId}",
                )
                _state.value =
                    _state.value.copy(
                        anime4KMode = anime4KMode,
                        activeShaderFiles = shaderFiles,
                        frameInterpolation = frameInterpolation,
                        frameInterpolationTelemetry =
                            if (frameInterpolation.enabled) {
                                _state.value.frameInterpolationTelemetry
                            } else {
                                PlayerFrameInterpolationTelemetry()
                            },
                    )
            }
        } catch (error: Exception) {
            setError(
                "无法应用画质增强组合：${error.message ?: error.javaClass.simpleName}",
                error,
            )
        }
    }

    fun stepFrame(forward: Boolean) {
        requireMainThread()
        val current = _state.value
        if (!current.hasMedia || !current.runtimeState.acceptsCommands() || current.loading) return
        if (runtimeConnection.stepFrame(forward) != null) {
            _state.value = current.copy(paused = true)
        }
    }

    fun setAbLoopPointA() {
        requireMainThread()
        val current = _state.value
        if (!current.hasMedia || !current.runtimeState.acceptsCommands() || current.durationSeconds <= 0.0) return
        val a = current.positionSeconds.coerceIn(0.0, current.durationSeconds)
        val b = current.abLoopB?.takeIf { it > a + 0.5 }
        if (runtimeConnection.setAbLoop(a, b) != null) {
            _state.value = current.copy(abLoopA = a, abLoopB = b)
        }
    }

    fun setAbLoopPointB() {
        requireMainThread()
        val current = _state.value
        if (!current.hasMedia || !current.runtimeState.acceptsCommands() || current.durationSeconds <= 0.0) return
        val b = current.positionSeconds.coerceIn(0.0, current.durationSeconds)
        val a = current.abLoopA?.takeIf { it < b - 0.5 } ?: 0.0
        if (b <= a + 0.5) return
        if (runtimeConnection.setAbLoop(a, b) != null) {
            _state.value = current.copy(abLoopA = a, abLoopB = b)
        }
    }

    fun clearAbLoop() {
        requireMainThread()
        val current = _state.value
        if (!current.runtimeState.acceptsCommands()) {
            _state.value = current.copy(abLoopA = null, abLoopB = null)
            return
        }
        if (runtimeConnection.setAbLoop(null, null) != null) {
            _state.value = current.copy(abLoopA = null, abLoopB = null)
        }
    }

    fun replaceQueueForCurrent(
        requestId: String,
        queue: List<PlayerMediaRequest>,
    ) {
        requireMainThread()
        val currentRequest = _state.value.request ?: return
        if (currentRequest.requestId != requestId || queue.isEmpty()) return
        val currentIndex =
            queue.indexOfFirst { candidate ->
                candidate.requestId == requestId || candidate.uri == currentRequest.uri
            }
        if (currentIndex < 0) return
        activeQueue = queue.toList()
        activeQueueIndex = currentIndex
        _state.value =
            _state.value.copy(
                queueIndex = currentIndex,
                queueSize = activeQueue.size,
            )
        PlayerDebugLogBuffer.append(
            TAG,
            "更新播放队列 index=$currentIndex size=${activeQueue.size}",
        )
    }

    fun playPrevious(): Boolean {
        requireMainThread()
        if (_state.value.request?.isVideoListening == true) return false
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY || _music.value.resolving) {
            val saved = _music.value
            if (saved.queue.isEmpty()) return false
            val index = if (saved.index > 0) saved.index - 1 else if (saved.repeat != MusicRepeatMode.OFF) saved.queue.lastIndex else return false
            playMusicItem(index)
            return true
        }
        if (activeQueue.isEmpty() || activeQueueIndex <= 0) return false
        openQueueItem(activeQueueIndex - 1)
        return true
    }

    fun playNext(): Boolean {
        requireMainThread()
        if (_state.value.request?.isVideoListening == true) return false
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY || _music.value.resolving) {
            val saved = _music.value
            val index = nextMusicIndex(saved.index, saved.queue.size, if (saved.repeat in setOf(MusicRepeatMode.ONE, MusicRepeatMode.SINGLE)) MusicRepeatMode.ALL else saved.repeat) ?: return false
            playMusicItem(index)
            return true
        }
        if (activeQueue.isEmpty() || activeQueueIndex >= activeQueue.lastIndex) return false
        openQueueItem(activeQueueIndex + 1)
        return true
    }

    fun requestSeekPreview(positionSeconds: Double) {
        requireMainThread()
        val snapshot = _state.value
        val loadCommandId = lastLoadCommandId ?: return
        if (
            !canRequestPlayerSeekPreview(
                settingsEnabled = settingsStore.current.seekbarThumbnailEnabled,
                state = snapshot,
            )
        ) {
            return
        }
        val lastBucket = ((kotlin.math.ceil(snapshot.durationSeconds * 10.0) - 1.0) / 10.0).coerceAtLeast(0.0)
        val target = playerSeekPreviewPosition(positionSeconds.coerceIn(0.0, snapshot.durationSeconds)).coerceAtMost(lastBucket)
        val previous = snapshot.seekPreview
        val cached = seekPreviewCache.get("$loadCommandId:$target")
        if (cached != null) {
            _state.value = snapshot.copy(seekPreview = PlayerSeekPreview(target, cached, false))
            return
        }
        if (previous?.positionSeconds == target && (previous.loading || previous.bitmap != null)) return
        _state.value =
            snapshot.copy(
                seekPreview =
                    PlayerSeekPreview(
                        positionSeconds = target,
                        bitmap = null,
                        loading = true,
                    ),
            )
        // 一次只发一个 IPC；其余移动仅改最新目标，避免提帧排队和迟到图片覆盖新位置。
        if (pendingThumbnailCommandId != null) return
        dispatchSeekPreview(loadCommandId, target)
    }

    private fun dispatchSeekPreview(loadCommandId: Long, target: Double) {
        pendingThumbnailPosition = target
        val commandId =
            runtimeConnection.requestThumbnail(
                loadCommandId = loadCommandId,
                positionSeconds = target,
                maxSize = SEEK_PREVIEW_MAX_SIZE,
            )
        if (commandId == null) {
            pendingThumbnailPosition = null
            _state.value =
                _state.value.copy(
                    seekPreview = _state.value.seekPreview?.copy(loading = false, message = "播放器暂时无法提取预览"),
                )
            return
        }
        pendingThumbnailCommandId = commandId
        thumbnailTimeout?.cancel()
        thumbnailTimeout = mainScope.launch {
            delay(4000)
            if (pendingThumbnailCommandId == commandId) {
                pendingThumbnailCommandId = null
                completeSeekPreview(null, "预览提取超时，请重试")
            }
        }
    }

    private fun completeSeekPreview(bitmap: android.graphics.Bitmap?, message: String?) {
        thumbnailTimeout?.cancel()
        pendingThumbnailCommandId = null
        val completedPosition = pendingThumbnailPosition ?: return
        pendingThumbnailPosition = null
        val load = lastLoadCommandId ?: return
        bitmap?.let { seekPreviewCache.put("$load:$completedPosition", it) }
        val preview = _state.value.seekPreview ?: return
        if (preview.positionSeconds == completedPosition) {
            _state.value = _state.value.copy(seekPreview = preview.copy(bitmap = bitmap, loading = false, message = message))
        } else if (preview.loading) {
            dispatchSeekPreview(load, preview.positionSeconds)
        }
    }

    fun clearSeekPreview() {
        requireMainThread()
        pendingThumbnailCommandId = null
        pendingThumbnailPosition = null
        thumbnailTimeout?.cancel()
        if (_state.value.seekPreview != null) {
            _state.value = _state.value.copy(seekPreview = null)
        }
    }

    fun captureScreenshot(onResult: (Result<String>) -> Unit) {
        requireMainThread()
        if (!_state.value.hasMedia || !_state.value.runtimeState.acceptsCommands()) {
            onResult(Result.failure(IllegalStateException("当前没有可截图的视频")))
            return
        }
        val temporary =
            File(
                appContext.cacheDir,
                "player-screenshot-${System.currentTimeMillis()}.png",
            )
        val commandId = runtimeConnection.captureScreenshot(temporary.absolutePath)
        if (commandId == null) {
            onResult(Result.failure(IllegalStateException("播放器运行时无法接收截图命令")))
            return
        }
        pendingScreenshots[commandId] = PendingScreenshot(temporary, onResult)
    }

    fun onHostBackgrounded() {
        requireMainThread()
        endLongPressSpeedBoost()
        if (shouldPausePlayerOnHostBackground(_state.value, settingsStore.current)) {
            setPaused(true)
        }
    }

    fun close() {
        requireMainThread()
        clearSeekPreview()
        seekPreviewCache.evictAll()
        qualitySwitchJob?.cancel()
        qualitySwitchJob = null
        listeningCommand = null
        listeningSubtitleJob?.cancel(); listeningSubtitleJob = null
        companions.close()
        subtitleRevision++; subtitleJob?.cancel()
        setSleepTimer(null)
        cancelQueueResolution()
        interruptMusic()
        val snapshot = _state.value
        if (
            snapshot.runtimeState == PlayerRuntimeState.STOPPED &&
                !snapshot.hasMedia
        ) {
            return
        }
        closeRequested = true
        activeLongPressSpeedBoost = null
        closeCommandId = null
        pendingMediaLoad = null
        mediaTransportResolver?.close()
        mediaTransportResolver = null
        lastLoadCommandId = null
        pendingUserSeekCommandId = null
        pendingUserSeekLoadCommandId = null
        pendingUserSeekCommandTargetSeconds = null
        pendingThumbnailCommandId = null
        failAllScreenshots(IllegalStateException("播放器已关闭"))
        val previousRuntimeState = snapshot.runtimeState
        PlayerDebugLogBuffer.append(
            TAG,
            "请求关闭播放器 runtime=$previousRuntimeState presentation=${snapshot.presentation}",
        )
        PlayerCrashJournal.record(
            appContext,
            PlayerCrashEventType.RUNTIME_CLOSE,
            snapshot.runtimeGeneration,
        )
        val closingLease = beginClosingPlayerSurfaceLease(snapshot.surfaceLease)
        _state.value =
            snapshot.copy(
                presentation = PlayerPresentation.BROWSER_ONLY,
                surfaceLease = closingLease,
                runtimeState = PlayerRuntimeState.CLOSING,
                loading = false,
                buffering = false,
                seeking = false,
                pendingSeekTargetSeconds = null,
                listeningTransition = false,
            )
        if (
            previousRuntimeState == PlayerRuntimeState.STOPPED ||
                previousRuntimeState == PlayerRuntimeState.BINDING ||
                previousRuntimeState == PlayerRuntimeState.DEAD
        ) {
            runtimeConnection.disconnect()
            finalizeClosedSession()
            return
        }
        when (_state.value.surfaceLease.nativeState) {
            PlayerNativeSurfaceState.DETACHED -> sendRuntimeClose()
            PlayerNativeSurfaceState.ATTACHING -> {
                pendingSurfaceLease =
                    pendingSurfaceLease?.copy(detachRequested = true)
            }
            PlayerNativeSurfaceState.ATTACHED -> requestActiveSurfaceDetach()
            PlayerNativeSurfaceState.DETACHING -> Unit
        }
    }

    private fun connectRuntime(config: PlayerRuntimeConfig) {
        val generation = _state.value.runtimeGeneration + 1L
        _state.value =
            _state.value.copy(
                runtimeGeneration = generation,
                runtimeState = PlayerRuntimeState.BINDING,
                error = null,
            )
        PlayerDebugLogBuffer.append(TAG, "绑定播放器运行时 generation=$generation")
        PlayerCrashJournal.record(
            appContext,
            PlayerCrashEventType.RUNTIME_BINDING,
            generation,
        )
        runtimeConnection.connect(generation, config)
    }

    private fun requestPendingSurfaceAttach() {
        val pending = pendingSurfaceLease ?: return
        val snapshot = _state.value
        if (
            !snapshot.runtimeState.acceptsCommands() ||
                pending.attachCommandId != null ||
                snapshot.surfaceLease.currentOwner != null ||
                snapshot.surfaceLease.nativeState != PlayerNativeSurfaceState.DETACHED
        ) {
            return
        }
        if (
            !isPendingPlayerSurfaceTarget(
                snapshot.surfaceLease,
                pending.role,
                pending.ownerToken,
                pending.generation,
            )
        ) {
            return
        }
        val attachingLease =
            beginPendingPlayerSurfaceAttach(
                snapshot.surfaceLease,
                pending.role,
                pending.ownerToken,
                pending.generation,
            )
        _state.value = snapshot.copy(surfaceLease = attachingLease)
        val commandId =
            runtimeConnection.attachSurface(
                surfaceGeneration = pending.generation,
                surface = pending.surface,
                width = pending.width,
                height = pending.height,
            )
        if (commandId == null) {
            _state.value =
                _state.value.copy(
                    surfaceLease =
                        rejectPendingPlayerSurfaceAttach(
                            _state.value.surfaceLease,
                            pending.role,
                            pending.ownerToken,
                            pending.generation,
                        ),
                )
            setError(
                "无法发送播放画面连接命令",
                IllegalStateException("Player runtime is unavailable"),
            )
            return
        }
        pendingSurfaceLease = pending.copy(attachCommandId = commandId)
        PlayerCrashJournal.record(
            appContext,
            PlayerCrashEventType.ATTACH_SENT,
            _state.value.runtimeGeneration,
            pending.generation,
            commandId,
        )
        PlayerDebugLogBuffer.append(
            TAG,
            "发送 Surface attach role=${pending.role} generation=${pending.generation}",
        )
    }

    private fun requestActiveSurfaceDetach() {
        val active = activeSurfaceLease ?: return
        val snapshot = _state.value
        if (snapshot.surfaceLease.nativeState != PlayerNativeSurfaceState.ATTACHED) return
        val detachingLease =
            beginPlayerSurfaceDetach(
                snapshot.surfaceLease,
                active.role,
                active.ownerToken,
                active.generation,
            )
        _state.value = snapshot.copy(surfaceLease = detachingLease)
        val commandId = runtimeConnection.detachSurface(active.generation)
        if (commandId == null) {
            _state.value =
                _state.value.copy(
                    surfaceLease = rejectPlayerSurfaceDetach(_state.value.surfaceLease),
                )
            setError(
                "无法发送播放画面断开命令",
                IllegalStateException("Player runtime is unavailable"),
            )
            return
        }
        activeSurfaceLease = active.copy(detachCommandId = commandId)
        PlayerCrashJournal.record(
            appContext,
            PlayerCrashEventType.DETACH_SENT,
            _state.value.runtimeGeneration,
            active.generation,
            commandId,
        )
        PlayerDebugLogBuffer.append(
            TAG,
            "发送 Surface detach role=${active.role} generation=${active.generation}",
        )
    }

    private fun startPendingMediaLoad() {
        val pending = pendingMediaLoad ?: return
        val target = pending.target ?: return
        val transport =
            PlayerRuntimeMediaTransport.fromPersistedId(requireNotNull(pending.transportId))
        val snapshot = _state.value
        val audioOnly = snapshot.presentation == PlayerPresentation.AUDIO_ONLY
        val ready = if (audioOnly) {
            snapshot.runtimeState.acceptsCommands() &&
                snapshot.surfaceLease.nativeState == PlayerNativeSurfaceState.DETACHED &&
                musicPlaybackGate.allowed
        } else {
            snapshot.runtimeState == PlayerRuntimeState.ACTIVE &&
                snapshot.surfaceLease.nativeState == PlayerNativeSurfaceState.ATTACHED && activeSurfaceLease != null
        }
        if (!ready) {
            return
        }
        check(snapshot.request?.requestId == pending.requestId) {
            "Pending player request does not match the active session"
        }
        val commandId =
            runtimeConnection.load(
                PlayerRuntimeLoadRequest(
                    requestId = pending.requestId,
                    uri = target,
                    headers = headersForPlayerRuntimeTransport(transport, pending.headers),
                    config = pending.config,
                    initialSpeed = pending.initialSpeed,
                    transportId = transport.persistedId,
                    audioOnly = audioOnly,
                    initialPaused = snapshot.paused,
                    initialPositionSeconds = if (audioOnly) musicInitialPosition else pending.initialPositionSeconds,
                    initialVolume = if (audioOnly) _music.value.volume else 1.0,
                    externalAudioTarget = pending.externalAudioTarget,
                ),
            )
        if (commandId == null) {
            pendingMediaLoad = null
            mediaTransportResolver?.close()
            mediaTransportResolver = null
            setError(
                "无法发送媒体加载命令",
                IllegalStateException("Player runtime is unavailable"),
            )
            return
        }
        lastLoadCommandId = commandId
        pendingMediaLoad = null
        PlayerCrashJournal.record(
            appContext,
            PlayerCrashEventType.LOAD_SENT,
            snapshot.runtimeGeneration,
            activeSurfaceLease?.generation,
            commandId,
        )
        PlayerDebugLogBuffer.append(
            TAG,
            "Surface attach 已确认，发送媒体加载 request=${pending.requestId}",
        )
    }

    private fun preparePendingMediaTransport(
        requestId: String,
        uri: String,
        headers: Map<String, String>,
        externalAudioUri: String? = null,
        filterHlsAds: Boolean = false,
    ) {
        if (!isPlayerNetworkMediaUri(uri)) {
            _state.value =
                _state.value.copy(
                    mediaTransport = requireNotNull(pendingMediaLoad?.transportId),
                )
            return
        }
        val resolver = PlayerMediaTransportResolver(appContext).also { mediaTransportResolver = it }
        mainScope.launch(Dispatchers.IO) {
            val result = runCatching { resolver.resolveNetworkTransport(requestId, uri, headers, externalAudioUri,filterHlsAds) }
            withContext(Dispatchers.Main.immediate) {
                if (_state.value.request?.requestId != requestId || mediaTransportResolver !== resolver) {
                    resolver.close()
                    return@withContext
                }
                result
                    .onSuccess { transport ->
                        pendingMediaLoad =
                            pendingMediaLoad?.takeIf { pending -> pending.requestId == requestId }
                                ?.copy(
                                    target = transport.target,
                                    transportId = transport.transport.persistedId,
                                    externalAudioTarget = transport.externalAudioTarget,
                                )
                        _state.value =
                            _state.value.copy(mediaTransport = transport.transport.persistedId)
                        PlayerDebugLogBuffer.append(
                            PlayerDebugLogLevel.INFO,
                            TAG,
                            "媒体传输已准备 request=${shortPlayerDiagnosticId(requestId)} " +
                                "transport=${transport.transport.persistedId} " +
                                "routeGeneration=${transport.runtimeGeneration ?: "none"}",
                        )
                        startPendingMediaLoad()
                    }
                    .onFailure { error ->
                        pendingMediaLoad = null
                        mediaTransportResolver?.close()
                        mediaTransportResolver = null
                        setError(
                            "无法准备媒体网络传输：${error.message ?: error.javaClass.simpleName}",
                            error,
                        )
                    }
            }
        }
    }

    private fun handleSurfaceAttachFailure(commandId: Long) {
        val pending =
            pendingSurfaceLease?.takeIf { surface -> surface.attachCommandId == commandId }
                ?: return
        if (_state.value.surfaceLease.nativeState == PlayerNativeSurfaceState.ATTACHING) {
            _state.value =
                _state.value.copy(
                    surfaceLease =
                        rejectPendingPlayerSurfaceAttach(
                            _state.value.surfaceLease,
                            pending.role,
                            pending.ownerToken,
                            pending.generation,
                        ),
                )
        }
        pendingSurfaceLease =
            if (pending.detachRequested) {
                val lease = _state.value.surfaceLease
                if (
                    isPendingPlayerSurfaceTarget(
                        lease,
                        pending.role,
                        pending.ownerToken,
                        pending.generation,
                    )
                ) {
                    _state.value =
                        _state.value.copy(surfaceLease = lease.copy(pendingTarget = null))
                }
                null
            } else {
                pending.copy(attachCommandId = null)
            }
        if (closeRequested) {
            sendRuntimeClose()
        }
    }

    private fun handleSurfaceDetachFailure(commandId: Long) {
        val active =
            activeSurfaceLease?.takeIf { surface -> surface.detachCommandId == commandId }
                ?: return
        if (_state.value.surfaceLease.nativeState == PlayerNativeSurfaceState.DETACHING) {
            _state.value =
                _state.value.copy(
                    surfaceLease = rejectPlayerSurfaceDetach(_state.value.surfaceLease),
                )
        }
        activeSurfaceLease = active.copy(detachCommandId = null)
        if (closeRequested) {
            sendRuntimeCloseCommand()
        }
    }

    private fun sendRuntimeClose() {
        if (closeCommandId != null) return
        if (_state.value.surfaceLease.nativeState != PlayerNativeSurfaceState.DETACHED) return
        sendRuntimeCloseCommand()
    }

    private fun sendRuntimeCloseCommand() {
        if (closeCommandId != null) return
        val commandId = runtimeConnection.close()
        if (commandId == null) {
            PlayerDebugLogBuffer.append(
                PlayerDebugLogLevel.ERROR,
                TAG,
                "无法发送关闭播放器运行时命令",
            )
            runtimeConnection.disconnect()
            finalizeClosedSession()
            return
        }
        closeCommandId = commandId
        PlayerDebugLogBuffer.append(
            PlayerDebugLogLevel.DEBUG,
            TAG,
            "发送关闭播放器运行时命令 command=$commandId",
        )
    }

    private fun finalizeClosedSession() {
        listeningCommand = null
        listeningVideoRequest = null
        musicBeforeListening?.let { _music.value = it }
        musicBeforeListening = null
        cancelCompanionWork()
        val obsoleteSubtitles = importedSubtitleFiles.toList()
        importedSubtitleFiles.clear()
        mainScope.launch(Dispatchers.IO) { obsoleteSubtitles.forEach { it.delete() } }
        val snapshot = _state.value
        val resetLease =
            resetPlayerSurfaceLeaseAfterRuntimeStop(
                beginClosingPlayerSurfaceLease(snapshot.surfaceLease),
            )
        val closedLease = completeClosingPlayerSurfaceLease(resetLease)
        pendingSurfaceLease = null
        activeSurfaceLease = null
        pendingMediaLoad = null
        mediaTransportResolver?.close()
        mediaTransportResolver = null
        lastLoadCommandId = null
        pendingUserSeekCommandId = null
        pendingUserSeekLoadCommandId = null
        pendingUserSeekCommandTargetSeconds = null
        pendingThumbnailCommandId = null
        activeLongPressSpeedBoost = null
        closeCommandId = null
        closeRequested = false
        activeQueue = emptyList()
        activeQueueIndex = 0
        _state.value =
            PlayerSessionState(
                loadGeneration = snapshot.loadGeneration,
                runtimeGeneration = snapshot.runtimeGeneration,
                runtimeState = PlayerRuntimeState.STOPPED,
                runtimeProcessId = null,
                surfaceLease = closedLease,
            )
    }

    private fun handleUnexpectedRuntimeStop(message: String) {
        listeningCommand = null
        cancelCompanionWork()
        cancelQueueResolution()
        val snapshot = _state.value
        if (snapshot.presentation == PlayerPresentation.AUDIO_ONLY) interruptMusic()
        else musicPlaybackGate.invalidate()
        val processId = snapshot.runtimeProcessId
        snapshot.request?.let { request ->
            failedSession =
                FailedPlayerSession(
                    request = request,
                    presentation = snapshot.presentation,
                    positionSeconds = snapshot.positionSeconds,
                    speed = snapshot.speed,
                    runtimeGeneration = snapshot.runtimeGeneration,
                )
        }
        PlayerCrashJournal.record(
            appContext,
            PlayerCrashEventType.RUNTIME_DEATH,
            snapshot.runtimeGeneration,
            snapshot.surfaceLease.currentOwner?.generation,
        )
        if (processId != null) {
            PlayerCrashCoordinator.onRuntimeDeath(
                context = appContext,
                runtimeGeneration = snapshot.runtimeGeneration,
                processId = processId,
            )
        }
        failAllScreenshots(IllegalStateException(message))
        pendingMediaLoad = null
        mediaTransportResolver?.close()
        mediaTransportResolver = null
        pendingThumbnailCommandId = null
        pendingUserSeekCommandId = null
        pendingUserSeekCommandTargetSeconds = null
        activeLongPressSpeedBoost = null
        pendingSurfaceLease = null
        activeSurfaceLease = null
        closeCommandId = null
        closeRequested = false
        var deadLease = resetPlayerSurfaceLeaseAfterRuntimeStop(snapshot.surfaceLease)
        if (snapshot.presentation == PlayerPresentation.FULLSCREEN_PLAYER) {
            deadLease = requestFullscreenActivityFinish(deadLease)
        }
        _state.value =
            snapshot.copy(
                presentation = PlayerPresentation.BROWSER_ONLY,
                surfaceLease = deadLease,
                runtimeState = PlayerRuntimeState.DEAD,
                listeningTransition = false,
                loading = false,
                buffering = false,
                seeking = false,
                pendingSeekTargetSeconds = null,
                paused = true,
                companionLoading = false,
                error = message,
            )
        pendingUserSeekLoadCommandId = null
        PlayerDebugLogBuffer.append(PlayerDebugLogLevel.ERROR, TAG, message)
    }

    private fun cancelCompanionWork() {
        listeningSubtitleJob?.cancel(); listeningSubtitleJob = null
        companions.close()
        subtitleRevision++
        subtitleJob?.cancel()
        subtitleJob = null
        pendingTrackCommands.clear()
        setSleepTimer(null)
    }

    fun restartAfterCrash(runtimeGeneration: Long): PlayerPresentation? {
        requireMainThread()
        val failed =
            failedSession?.takeIf { session ->
                session.runtimeGeneration == runtimeGeneration &&
                    _state.value.runtimeState == PlayerRuntimeState.DEAD
            } ?: return null
        failedSession = null
        val snapshot = _state.value
        if (failed.presentation == PlayerPresentation.AUDIO_ONLY && !failed.request.isVideoListening) {
            val music = _music.value
            if (music.queue.isEmpty()) return null
            playMusic(music.queue, music.index, music.repeat, music.volume, music.positionSeconds)
            return PlayerPresentation.AUDIO_ONLY
        }
        _state.value =
            PlayerSessionState(
                loadGeneration = snapshot.loadGeneration,
                runtimeGeneration = snapshot.runtimeGeneration,
                surfaceLease =
                    PlayerSurfaceLeaseState(
                        generation = snapshot.surfaceLease.generation,
                        activityRequestGeneration =
                            snapshot.surfaceLease.activityRequestGeneration,
                    ),
            )
        val presentation = if (failed.request.isVideoListening) PlayerPresentation.FULLSCREEN_PLAYER else failed.presentation
        val request = if (failed.request.isVideoListening) listeningVideoRequest ?: return null else failed.request
        open(request, presentation)
        pendingMediaLoad =
            pendingMediaLoad?.copy(initialSpeed = failed.speed)
        pendingRestartSeekSeconds = failed.positionSeconds
        _state.value = _state.value.copy(speed = failed.speed)
        return presentation
    }

    private fun completeScreenshot(pending: PendingScreenshot) {
        mainScope.launch(Dispatchers.IO) {
            val generated =
                repeatUntilNotNull(SCREENSHOT_WAIT_ATTEMPTS, SCREENSHOT_WAIT_INTERVAL_MS) {
                    pending.file.takeIf { file -> file.isFile && file.length() > 0L }
                }
            val result =
                runCatching {
                    val file = requireNotNull(generated) { "mpv did not produce a screenshot" }
                    saveScreenshot(file)
                }
            pending.file.delete()
            withContext(Dispatchers.Main.immediate) { pending.onResult(result) }
        }
    }

    private fun failScreenshot(commandId: Long, error: Throwable) {
        val pending = pendingScreenshots.remove(commandId) ?: return
        pending.file.delete()
        pending.onResult(Result.failure(error))
    }

    private fun failAllScreenshots(error: Throwable) {
        val pending = pendingScreenshots.values.toList()
        pendingScreenshots.clear()
        pending.forEach { screenshot ->
            screenshot.file.delete()
            screenshot.onResult(Result.failure(error))
        }
    }

    private suspend fun <T> repeatUntilNotNull(
        attempts: Int,
        intervalMs: Long,
        block: () -> T?,
    ): T? {
        repeat(attempts) {
            block()?.let { value -> return value }
            delay(intervalMs)
        }
        return null
    }

    private fun saveScreenshot(source: File): String {
        val displayName = "Kiyori_${System.currentTimeMillis()}.png"
        val playerSettings = settingsStore.current
        val browserSettings = BrowserDownloadSettingsStore.getInstance(appContext).current
        val destination =
            resolvePlayerScreenshotDestination(
                playerDirectoryUri = playerSettings.screenshotDirectoryUri,
                browserUsesSystemDownloader =
                    browserSettings.defaultEngine == BrowserDownloadEngine.SYSTEM,
                browserDirectoryUri = browserSettings.customDirectoryUri,
                browserAutoTransferToPublicDirectory =
                    browserSettings.autoTransferToPublicDirectory,
            )
        return when (destination.kind) {
            PlayerScreenshotDestinationKind.DOCUMENT_TREE ->
                saveScreenshotToDocumentTree(
                    source = source,
                    treeUri = destination.treeUri,
                    displayName = displayName,
                )
            PlayerScreenshotDestinationKind.PUBLIC_DOWNLOAD_DIRECTORY ->
                saveScreenshotToFileDirectory(
                    source = source,
                    directory = browserDownloadPublicDirectory(),
                    displayName = displayName,
                    scanMedia = true,
                )
            PlayerScreenshotDestinationKind.APPLICATION_DOWNLOAD_DIRECTORY ->
                saveScreenshotToFileDirectory(
                    source = source,
                    directory = browserDownloadApplicationDirectory(appContext),
                    displayName = displayName,
                    scanMedia = false,
                )
        }
    }

    private fun saveScreenshotToDocumentTree(
        source: File,
        treeUri: String,
        displayName: String,
    ): String {
        val tree =
            requireNotNull(DocumentFile.fromTreeUri(appContext, treeUri.toUri())) {
                "Unable to open screenshot document tree"
            }
        require(tree.isDirectory && tree.canWrite()) {
            "Screenshot document tree is not writable"
        }
        val uniqueName = resolveUniqueScreenshotName(displayName) { name -> tree.findFile(name) != null }
        val document =
            requireNotNull(tree.createFile("image/png", uniqueName)) {
                "Unable to create screenshot document"
            }
        try {
            appContext.contentResolver.openOutputStream(document.uri, "w").use { output ->
                requireNotNull(output) { "Unable to open screenshot document output" }
                source.inputStream().use { input -> input.copyTo(output) }
            }
        } catch (error: Throwable) {
            runCatching { document.delete() }
            throw error
        }
        return document.name ?: uniqueName
    }

    private fun saveScreenshotToFileDirectory(
        source: File,
        directory: File,
        displayName: String,
        scanMedia: Boolean,
    ): String {
        require(directory.isDirectory || directory.mkdirs()) {
            "Unable to create screenshot directory: ${directory.absolutePath}"
        }
        val uniqueName = resolveUniqueScreenshotName(displayName) { name -> File(directory, name).exists() }
        val destination = File(directory, uniqueName)
        source.copyTo(destination, overwrite = false)
        if (scanMedia) {
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(destination.absolutePath),
                arrayOf("image/png"),
                null,
            )
        }
        return destination.name
    }

    private fun resolveUniqueScreenshotName(
        requestedName: String,
        exists: (String) -> Boolean,
    ): String {
        val dotIndex = requestedName.lastIndexOf('.')
        val baseName =
            if (dotIndex > 0) {
                requestedName.substring(0, dotIndex)
            } else {
                requestedName
            }
        val extension =
            if (dotIndex > 0) {
                requestedName.substring(dotIndex)
            } else {
                ""
            }
        var candidate = requestedName
        var index = 1
        while (exists(candidate)) {
            candidate = "$baseName ($index)$extension"
            index += 1
        }
        return candidate
    }

    private fun setError(message: String, error: Throwable) {
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) setPaused(true)
        AppLogger.e(TAG, message, error)
        PlayerDebugLogBuffer.append(
            PlayerDebugLogLevel.ERROR,
            TAG,
            "$message cause=${error.javaClass.simpleName}: ${error.message.orEmpty()}",
        )
        _state.value =
            _state.value.copy(
                loading = false,
                buffering = false,
                seeking = false,
                pendingSeekTargetSeconds = null,
                error = message,
            )
        pendingUserSeekCommandId = null
        pendingUserSeekLoadCommandId = null
        pendingUserSeekCommandTargetSeconds = null
    }

    private fun handleNaturalEndOfFile() {
        val snapshot = _state.value
        if (!snapshot.hasMedia || queueResolveJob?.isActive == true) return
        if (snapshot.presentation == PlayerPresentation.AUDIO_ONLY) {
            // 用户暂停或失去焦点后到达的 EOF 不能自动启动下一首。
            if (!musicPlaybackGate.allowed) return
            val next = nextMusicIndex(activeQueueIndex, activeQueue.size, _music.value.repeat)
            if (next == null) {
                _music.value = _music.value.copy(ended = true)
                setPaused(true)
            } else playMusicItem(next)
            return
        }
        val settings = settingsStore.current
        if (settings.autoPlayNext && snapshot.hasNextQueueItem && playNext()) {
            return
        }
        when (settings.queueEndBehavior) {
            PlayerQueueEndBehavior.STAY -> setPaused(true)
            PlayerQueueEndBehavior.CLOSE -> close()
            PlayerQueueEndBehavior.LOOP_CURRENT -> {
                outroHandledLoad = -1L
                seekTo(0.0)
                setPaused(false)
            }
        }
    }

    private fun applyIntroOutro() {
        val snapshot = _state.value
        if (snapshot.presentation == PlayerPresentation.AUDIO_ONLY || snapshot.loading || snapshot.seeking ||
            snapshot.pendingSeekTargetSeconds != null || snapshot.durationSeconds <= 0 || snapshot.error != null) return
        val controls = settingsStore.current.controls
        if (introHandledLoad != snapshot.loadGeneration) {
            introHandledLoad = snapshot.loadGeneration
            if (controls.introSeconds > 0 && snapshot.positionSeconds < 2.0 && controls.introSeconds < snapshot.durationSeconds / 2) {
                seekTo(controls.introSeconds.toDouble())
                return
            }
        }
        if (!snapshot.paused && !snapshot.buffering && controls.outroSeconds > 0 &&
            controls.outroSeconds < snapshot.durationSeconds / 2 &&
            snapshot.positionSeconds >= snapshot.durationSeconds - controls.outroSeconds &&
            outroHandledLoad != snapshot.loadGeneration) {
            outroHandledLoad = snapshot.loadGeneration
            handleNaturalEndOfFile()
        }
    }

    private fun openQueueItem(index: Int) {
        check(index in activeQueue.indices) { "Player queue index is out of bounds" }
        if (_state.value.presentation == PlayerPresentation.AUDIO_ONLY) {
            playMusicItem(index)
            return
        }
        val request = activeQueue[index]
        val resolve = request.resolveForPlayback
        if (resolve != null) {
            cancelQueueResolution()
            val generation = queueResolveGeneration
            val queue = activeQueue
            _state.value = _state.value.copy(buffering = true, error = null)
            queueResolveJob = mainScope.launch {
                try {
                    val resolved = resolve()
                    if (generation != queueResolveGeneration || activeQueue !== queue) return@launch
                    queueResolveJob = null
                    activeQueueIndex = index
                    openInternal(resolved, _state.value.presentation, clearDiagnostics = false)
                } catch (error: kotlinx.coroutines.CancellationException) { throw error }
                catch (_: Exception) {
                    if (generation == queueResolveGeneration) {
                        _state.value = _state.value.copy(buffering = false, error = "剧集播放地址解析失败，请返回番剧页重试并检查账号权限")
                    }
                }
            }
            return
        }
        activeQueueIndex = index
        PlayerDebugLogBuffer.append(
            TAG,
            "切换播放队列 index=$index size=${activeQueue.size} " +
                "request=${shortPlayerDiagnosticId(request.requestId)}",
        )
        openInternal(
            request = request,
            presentation = _state.value.presentation,
            clearDiagnostics = false,
        )
    }

    private fun isCurrentRuntime(runtimeGeneration: Long): Boolean =
        runtimeGeneration == _state.value.runtimeGeneration && runtimeGeneration > 0L

    private fun cancelQueueResolution() {
        queueResolveGeneration++
        queueResolveJob?.cancel()
        queueResolveJob = null
    }

    private fun requireMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "PlayerSession must be called on the main thread"
        }
    }

    private fun prepareSurfaceLeaseForPresentation(presentation: PlayerPresentation) {
        if (presentation == PlayerPresentation.AUDIO_ONLY) {
            if (_state.value.surfaceLease.nativeState == PlayerNativeSurfaceState.ATTACHING) {
                // attach ACK 仍需要原 pendingTarget 验证身份；确认后立即 detach。
                pendingSurfaceLease = pendingSurfaceLease?.copy(detachRequested = true)
                return
            }
            pendingSurfaceLease = null
            _state.value = _state.value.copy(surfaceLease = beginClosingPlayerSurfaceLease(_state.value.surfaceLease))
            if (_state.value.surfaceLease.nativeState == PlayerNativeSurfaceState.ATTACHED) requestActiveSurfaceDetach()
            return
        }
        val role =
            when (presentation) {
                PlayerPresentation.FLOATING_PLAYER -> PlayerSurfaceRole.FLOATING
                PlayerPresentation.FULLSCREEN_PLAYER -> PlayerSurfaceRole.FULLSCREEN
                PlayerPresentation.BROWSER_ONLY -> return
                PlayerPresentation.AUDIO_ONLY -> return
            }
        val lease = _state.value.surfaceLease
        val currentRole = lease.currentOwner?.role
        val nextLease =
            when {
                currentRole == null -> preparePlayerSurfaceLease(lease, role)
                currentRole == role -> lease
                currentRole == PlayerSurfaceRole.FLOATING &&
                    role == PlayerSurfaceRole.FULLSCREEN ->
                    beginFloatingToFullscreenTransfer(lease)
                currentRole == PlayerSurfaceRole.FULLSCREEN &&
                    role == PlayerSurfaceRole.FLOATING ->
                    beginFullscreenToFloatingTransfer(lease)
                else -> error("Unsupported player Surface presentation transfer")
            }
        discardSupersededPendingSurface(nextLease)
        _state.value = _state.value.copy(surfaceLease = nextLease)
    }

    private fun discardSupersededPendingSurface(nextLease: PlayerSurfaceLeaseState) {
        val pending = pendingSurfaceLease ?: return
        if (
            !isPendingPlayerSurfaceTarget(
                nextLease,
                pending.role,
                pending.ownerToken,
                pending.generation,
            )
        ) {
            pendingSurfaceLease = null
        }
    }

    fun acknowledgeFullscreenLaunchRequest(requestId: Long) {
        requireMainThread()
        _state.value =
            _state.value.copy(
                surfaceLease =
                    acknowledgeFullscreenLaunchRequest(_state.value.surfaceLease, requestId),
            )
    }

    fun acknowledgeFullscreenFinishRequest(requestId: Long) {
        requireMainThread()
        _state.value =
            _state.value.copy(
                surfaceLease =
                    acknowledgeFullscreenFinishRequest(_state.value.surfaceLease, requestId),
            )
    }

    fun onFullscreenActivityDestroyed(
        changingConfigurations: Boolean,
        finishing: Boolean,
    ) {
        requireMainThread()
        if (changingConfigurations || !finishing) return
        val snapshot = _state.value
        val expectedTransfer =
            snapshot.surfaceLease.phase ==
                PlayerSurfaceTransferPhase.FULLSCREEN_TO_FLOATING_WAITING_FULLSCREEN_DESTROY ||
                snapshot.surfaceLease.phase ==
                    PlayerSurfaceTransferPhase.WAITING_FLOATING_SURFACE ||
                snapshot.surfaceLease.phase == PlayerSurfaceTransferPhase.CLOSING
        if (!expectedTransfer && snapshot.presentation == PlayerPresentation.FULLSCREEN_PLAYER) {
            close()
        }
    }

    private fun PlayerRuntimeState.acceptsCommands(): Boolean =
        this == PlayerRuntimeState.READY || this == PlayerRuntimeState.ACTIVE

    private data class PendingMediaLoad(
        val requestId: String,
        val uri: String,
        val headers: Map<String, String>,
        val config: PlayerRuntimeConfig,
        val initialSpeed: Double,
        val target: String?,
        val transportId: String?,
        val externalAudioTarget: String? = null,
        val initialPositionSeconds: Double = 0.0,
    )

    private data class SurfaceParcel(
        val role: PlayerSurfaceRole,
        val ownerToken: String,
        val generation: Long,
        val surface: Surface,
        val width: Int,
        val height: Int,
        val attachCommandId: Long? = null,
        val detachCommandId: Long? = null,
        val detachRequested: Boolean = false,
    )

    private data class PendingScreenshot(
        val file: File,
        val onResult: (Result<String>) -> Unit,
    )

    private data class FailedPlayerSession(
        val request: PlayerMediaRequest,
        val presentation: PlayerPresentation,
        val positionSeconds: Double,
        val speed: Double,
        val runtimeGeneration: Long,
    )

    private data class ActiveLongPressSpeedBoost(
        val requestId: String,
        val loadGeneration: Long,
        val runtimeGeneration: Long,
        val originalSpeed: Double,
        val boostedSpeed: Double,
    )

    companion object {
        private const val TAG = "PlayerSession"
        private const val SCREENSHOT_WAIT_ATTEMPTS = 20
        private const val SCREENSHOT_WAIT_INTERVAL_MS = 50L
        private const val SEEK_PREVIEW_MAX_SIZE = 320

        @Volatile private var instance: PlayerSession? = null

        /** 只读查看进程内是否已有活跃播放器实例，不触发初始化或服务绑定。 */
        fun peekInstance(): PlayerSession? = instance

        fun getInstance(context: Context): PlayerSession =
            instance ?: synchronized(this) {
                instance
                    ?: PlayerSession(context.applicationContext).also { session ->
                        instance = session
                    }
            }
    }
}
