package com.ai.assistance.operit.core.player.runtime

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Process
import android.util.Log
import android.util.LruCache
import android.view.Surface
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import com.kiyori.runtime.player.PlayerDebugLogLevel
import com.kiyori.runtime.player.describePlayerMediaUriForDiagnostics
import com.kiyori.runtime.player.isSupportedPlayerSpeed
import com.kiyori.runtime.player.sanitizePlayerDiagnosticMessage
import com.kiyori.runtime.player.shortPlayerDiagnosticId
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

internal class PlayerRuntimeService : Service() {
    private lateinit var runtimeThread: HandlerThread
    private lateinit var runtimeHandler: Handler
    private lateinit var thumbnailExecutor: ExecutorService
    @Volatile private var destroying = false

    private var callback: IPlayerRuntimeCallback? = null
    private var callbackGeneration: Long = 0L
    private var runtimeGeneration: Long = 0L
    private var eventSequence: Long = 0L
    private var engine: MpvPlayerEngine? = null
    private var mediaResolver: PlayerMediaResolver? = null
    private val externalTrackResolvers = mutableListOf<PlayerMediaResolver>()
    private val retiredTrackResolvers = mutableListOf<PlayerMediaResolver>()
    private var networkSnapshotObserver: PlayerNetworkSnapshotObserver? = null
    private var remoteSurface: Surface? = null
    private var remoteSurfaceGeneration: Long? = null
    private var remoteSurfaceWidth: Int = 0
    private var remoteSurfaceHeight: Int = 0
    private var activeInterpolationSettings = PlayerFrameInterpolationSettings()
    private var activeSuperResActive = false
    private var interpolationPipeline: PlayerFrameInterpolationPipeline? = null
    private var interpolationFallbackReason: String? = null
    private var currentSpeed: Double = 1.0
    private var currentPaused: Boolean = false
    private var currentAudioOnly: Boolean = false
    @Volatile private var currentLoadCommandId: Long = 0L
    private var currentMediaSource: String? = null
    private var lastMediaIdentitySnapshot: PlayerRuntimeMediaIdentitySnapshot? = null
    private var progressRunning = false
    private var lastPlaybackSnapshot: PlayerRuntimePlaybackSnapshot? = null
    private var thumbnailWorkerRunning = false
    private var pendingThumbnailRequest: PendingThumbnailRequest? = null
    private var activeThumbnailRequest: PendingThumbnailRequest? = null
    private val thumbnailCache =
        object : LruCache<String, Bitmap>(THUMBNAIL_CACHE_MAX_KB) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.allocationByteCount / 1024).coerceAtLeast(1)
        }

    private val engineListener =
        object : MpvPlayerEngineListener {
            override fun onBooleanProperty(name: String, value: Boolean) {
                if (name == "eof-reached" && value) {
                    val endedLoadCommandId = currentLoadCommandId
                    runtimeHandler.post {
                        emitDiagnostic(
                            PlayerDebugLogLevel.INFO,
                            TAG,
                            "收到自然播放结束属性 eof-reached=true",
                        )
                        emit { currentCallback, generation, sequence ->
                            currentCallback.onNaturalEnd(generation, sequence, endedLoadCommandId)
                        }
                    }
                }
            }

            override fun onDoubleProperty(name: String, value: Double) = Unit

            override fun onFileLoaded() = refreshTracks(releaseRetired = true)

            fun refreshTracks(releaseRetired: Boolean) {
                val loadedCommandId = currentLoadCommandId
                runtimeHandler.post {
                    if (loadedCommandId != currentLoadCommandId) return@post
                    // 只有真实 FILE_LOADED 才能证明旧媒体已放弃描述符。
                    if (releaseRetired) {
                        retiredTrackResolvers.forEach { it.close() }
                        retiredTrackResolvers.clear()
                    }
                    val activeEngine = engine ?: return@post
                    runCatching { activeEngine.readTracks() }
                        .onSuccess { tracks ->
                            val snapshot =
                                PlayerRuntimeTrackSnapshot(
                                    audioTracks =
                                        tracks.audioTracks.map { track -> track.toRuntimeTrack() },
                                    subtitleTracks =
                                        tracks.subtitleTracks.map { track -> track.toRuntimeTrack() },
                                    chapters =
                                        tracks.chapters.map { chapter ->
                                            chapter.toRuntimeChapter()
                                        },
                                    fileFormat = tracks.fileFormat,
                                    videoCodec = tracks.videoCodec,
                                    audioCodec = tracks.audioCodec,
                                    videoTrackCount = tracks.videoTrackCount,
                                    activeHardwareDecoder = tracks.activeHardwareDecoder,
                                    videoPixelFormat = tracks.videoPixelFormat,
                                    videoCodecProfile = tracks.videoCodecProfile,
                                    videoAspectRatio = tracks.videoAspectRatio,
                                )
                            lastMediaIdentitySnapshot = snapshot.toMediaIdentitySnapshot()
                            emitDiagnostic(
                                PlayerDebugLogLevel.INFO,
                                TAG,
                                    "媒体文件加载完成 audioTracks=${snapshot.audioTracks.size} " +
                                    "subtitleTracks=${snapshot.subtitleTracks.size} " +
                                    "videoTracks=${snapshot.videoTrackCount} " +
                                    "container=${snapshot.fileFormat ?: "unknown"} " +
                                    "videoCodec=${snapshot.videoCodec ?: "none"} " +
                                    "audioCodec=${snapshot.audioCodec ?: "none"} " +
                                    "hwdec=${snapshot.activeHardwareDecoder ?: "none"} " +
                                    "pixelFormat=${snapshot.videoPixelFormat ?: "unknown"} " +
                                    "codecProfile=${snapshot.videoCodecProfile ?: "unknown"} " +
                                    "chapters=${snapshot.chapters.size}",
                            )
                            emit { currentCallback, generation, sequence ->
                                currentCallback.onFileLoaded(
                                    generation,
                                    sequence,
                                    currentLoadCommandId,
                                    snapshot,
                                )
                            }
                        }
                        .onFailure { error ->
                            emitRuntimeError(
                                "无法读取媒体轨道：${error.message ?: error.javaClass.simpleName}",
                            )
                        }
                }
            }

            override fun onVideoReconfigured() {
                runtimeHandler.post {
                    val activeEngine = engine ?: return@post
                    if (currentLoadCommandId <= 0L || lastMediaIdentitySnapshot == null) {
                        return@post
                    }
                    try {
                        val identity = activeEngine.readMediaIdentity().toRuntimeSnapshot()
                        if (identity == lastMediaIdentitySnapshot) {
                            return@post
                        }
                        lastMediaIdentitySnapshot = identity
                        emitDiagnostic(
                            PlayerDebugLogLevel.INFO,
                            TAG,
                            "媒体身份已刷新 videoTracks=${identity.videoTrackCount} " +
                                "container=${identity.fileFormat ?: "unknown"} " +
                                "videoCodec=${identity.videoCodec ?: "none"} " +
                                "audioCodec=${identity.audioCodec ?: "none"} " +
                                "hwdec=${identity.activeHardwareDecoder ?: "none"} " +
                                "pixelFormat=${identity.videoPixelFormat ?: "unknown"} " +
                                "codecProfile=${identity.videoCodecProfile ?: "unknown"}",
                        )
                        emit { currentCallback, generation, sequence ->
                            currentCallback.onMediaIdentityChanged(
                                generation,
                                sequence,
                                currentLoadCommandId,
                                identity,
                            )
                        }
                    } catch (error: Exception) {
                        emitDiagnostic(
                            PlayerDebugLogLevel.WARN,
                            TAG,
                            "媒体身份刷新失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    }
                }
            }

            override fun onSeek() {
                val seekLoadCommandId = currentLoadCommandId
                runtimeHandler.post {
                    interpolationPipeline?.resetTemporalState()
                    emit { currentCallback, generation, sequence ->
                        currentCallback.onSeek(
                            generation,
                            sequence,
                            seekLoadCommandId,
                        )
                    }
                }
            }

            override fun onPlaybackRestart() {
                val restartLoadCommandId = currentLoadCommandId
                runtimeHandler.post {
                    interpolationPipeline?.resetTemporalState()
                    emit { currentCallback, generation, sequence ->
                        currentCallback.onPlaybackRestart(
                            generation,
                            sequence,
                            restartLoadCommandId,
                        )
                    }
                }
            }

            override fun onRuntimeError(message: String) {
                runtimeHandler.post { emitRuntimeError(message) }
            }

            override fun onDiagnosticLog(
                level: PlayerDebugLogLevel,
                tag: String,
                message: String,
            ) {
                runtimeHandler.post { emitDiagnostic(level, tag, message) }
            }
        }

    private val progressEmitter =
        object : Runnable {
            override fun run() {
                if (!progressRunning) return
                val activeEngine = engine ?: return
                if (lastMediaIdentitySnapshot == null) {
                    runtimeHandler.postDelayed(this, PROGRESS_INTERVAL_MS)
                    return
                }
                runCatching { activeEngine.readProgress() }
                    .onSuccess { progress ->
                        val vfiTelemetry = readInterpolationTelemetry()
                        val snapshot =
                            PlayerRuntimePlaybackSnapshot(
                                loadCommandId = currentLoadCommandId,
                                positionSeconds = progress.positionSeconds,
                                durationSeconds = progress.durationSeconds,
                                paused = progress.paused,
                                buffering = progress.buffering,
                                speed = progress.speed,
                                networkSpeedBytesPerSecond =
                                    progress.networkSpeedBytesPerSecond,
                                fullVideoCacheActive = progress.fullVideoCacheActive,
                                fullVideoCacheComplete = progress.fullVideoCacheComplete,
                                fullVideoCacheStartSeconds = progress.fullVideoCacheStartSeconds,
                                fullVideoCacheEndSeconds = progress.fullVideoCacheEndSeconds,
                                bufferedPositionSeconds = progress.bufferedPositionSeconds,
                                subtitleText = progress.subtitleText,
                                fullVideoCachePhase = progress.fullVideoCachePhase,
                                fullVideoCacheReason = progress.fullVideoCacheReason,
                                fullVideoCacheStateEvidence =
                                    progress.fullVideoCacheStateEvidence,
                                fullVideoCacheFileBytes = progress.fullVideoCacheFileBytes,
                                fullVideoCacheExpectedBytes = progress.fullVideoCacheExpectedBytes,
                                frameInterpolationTelemetry = vfiTelemetry,
                            )
                        // 暂停/缓冲稳定时不重复跨进程传输同一快照；仍定期读取缓存和网络变化。
                        if (snapshot == lastPlaybackSnapshot) return@onSuccess
                        emit { currentCallback, generation, sequence ->
                            currentCallback.onPlaybackSnapshot(
                                generation,
                                sequence,
                                snapshot,
                            )
                            lastPlaybackSnapshot = snapshot
                        }
                    }
                    .onFailure { error ->
                        progressRunning = false
                        emitRuntimeError(
                            "无法读取播放状态：${error.message ?: error.javaClass.simpleName}",
                        )
                    }
                if (progressRunning) {
                    runtimeHandler.postDelayed(this, PROGRESS_INTERVAL_MS)
                }
            }
        }

    private val binder =
        object : IPlayerRuntime.Stub() {
            override fun registerCallback(
                runtimeGeneration: Long,
                callback: IPlayerRuntimeCallback?,
            ) {
                if (runtimeGeneration <= 0L || callback == null) return
                runtimeHandler.post {
                    if (destroying) return@post
                    this@PlayerRuntimeService.callback = callback
                    callbackGeneration = runtimeGeneration
                    lastPlaybackSnapshot = null
                }
            }

            override fun initialize(
                runtimeGeneration: Long,
                commandId: Long,
                config: PlayerRuntimeConfig?,
            ) {
                if (!isValidCommand(runtimeGeneration, commandId) || config == null) return
                runtimeHandler.post {
                    if (destroying || callbackGeneration != runtimeGeneration) return@post
                    this@PlayerRuntimeService.runtimeGeneration = runtimeGeneration
                    eventSequence = 0L
                    execute(
                        commandId = commandId,
                        operation = "初始化播放器运行时",
                        onFailure = { closeRuntimeResources() },
                        onSuccess = initializeRuntime@{
                            closeRuntimeResources()
                            emitDiagnostic(
                                PlayerDebugLogLevel.INFO,
                                TAG,
                                "创建 mpv runtime decoderBackend=${config.decoderBackendId} " +
                                    "renderingProfile=${config.renderingProfileId} " +
                                    "gpuNext=${config.gpuNextEnabled} vulkan=${config.vulkanEnabled} " +
                                    "shaderCount=${config.shaderFiles.size}",
                            )
                            val created = MpvPlayerEngine(applicationContext, engineListener)
                            engine = created
                            activeInterpolationSettings = config.frameInterpolation
                            activeSuperResActive = config.shaderFiles.isNotEmpty()
                            interpolationFallbackReason = null
                            created.initialize(config.toPlayerSettings())
                            mediaResolver = PlayerMediaResolver(applicationContext)
                            if (destroying) return@initializeRuntime
                            // 先交给当前代的资源清理入口，首次采样过程中销毁也能撤销注册。
                            PlayerNetworkSnapshotObserver(
                                context = applicationContext,
                                handler = runtimeHandler,
                            ) { reason, snapshot ->
                                if (!destroying) emitDiagnostic(
                                    PlayerDebugLogLevel.INFO,
                                    NETWORK_TAG,
                                    "播放器网络环境 reason=$reason ${snapshot.diagnosticSummary()}",
                                )
                            }.also { networkSnapshotObserver = it }
                                .also(PlayerNetworkSnapshotObserver::start)
                            if (destroying) return@initializeRuntime
                            PlayerRuntimeProcessState.update(
                                applicationContext,
                                phase = "READY",
                                runtimeGeneration = runtimeGeneration,
                            )
                            emit { currentCallback, generation, sequence ->
                                currentCallback.onRuntimeReady(
                                    generation,
                                    sequence,
                                    commandId,
                                    Process.myPid(),
                                )
                            }
                        },
                    )
                }
            }

            override fun load(
                runtimeGeneration: Long,
                commandId: Long,
                request: PlayerRuntimeLoadRequest?,
            ) {
                if (!isValidCommand(runtimeGeneration, commandId) || request == null) return
                postCommand(runtimeGeneration, commandId, "加载媒体") {
                    emitDiagnostic(
                        PlayerDebugLogLevel.INFO,
                        TAG,
                        "接收媒体加载 command=$commandId " +
                            "request=${shortPlayerDiagnosticId(request.requestId)} " +
                            "media=${describePlayerMediaUriForDiagnostics(request.uri)} " +
                            "headerCount=${request.headers.size}",
                    )
                    val activeEngine = requireNotNull(engine) { "播放器运行时尚未初始化" }
                    val transport = PlayerRuntimeMediaTransport.fromPersistedId(request.transportId)
                    validatePlayerExternalAudioTarget(request.externalAudioTarget, transport)
                    val target =
                        when (transport) {
                            PlayerRuntimeMediaTransport.LOCAL_DESCRIPTOR ->
                                requireNotNull(mediaResolver) { "本地媒体解析器尚未初始化" }
                                    .resolveLocal(request.uri)
                            PlayerRuntimeMediaTransport.DIRECT -> {
                                check(!isPlayerMediaProxyBridgeTarget(request.uri)) {
                                    "直接媒体传输不能使用主进程 bridge URL"
                                }
                                request.uri
                            }
                            PlayerRuntimeMediaTransport.MAIN_PROCESS_PROXY_BRIDGE -> {
                                check(isPlayerMediaProxyBridgeTarget(request.uri)) {
                                    "主进程媒体 bridge URL 无效"
                                }
                                request.uri
                            }
                        }
                    currentLoadCommandId = commandId
                    lastPlaybackSnapshot = null
                    currentMediaSource = target
                    lastMediaIdentitySnapshot = null
                    pendingThumbnailRequest = null
                    thumbnailCache.evictAll()
                    PlayerRuntimeProcessState.update(
                        applicationContext,
                        phase = "LOAD",
                        runtimeGeneration = runtimeGeneration,
                    )
                    retiredTrackResolvers += externalTrackResolvers
                    externalTrackResolvers.clear()
                    currentSpeed = request.initialSpeed
                    currentPaused = request.initialPaused
                    currentAudioOnly = request.audioOnly
                    syncInterpolationSettings(
                        activeEngine = activeEngine,
                        nextSettings = request.config.frameInterpolation,
                        nextSuperResActive = request.config.shaderFiles.isNotEmpty(),
                    )
                    interpolationPipeline?.setPaused(request.initialPaused)
                    interpolationPipeline?.resetTemporalState()
                    activeEngine.load(
                        requestId = request.requestId,
                        target = target,
                        headers = request.headers,
                        transport = transport,
                        settings = request.config.toPlayerSettings(),
                        shaderFiles = request.config.shaderFiles,
                        initialSpeed = request.initialSpeed,
                        audioOnly = request.audioOnly,
                        initialPaused = request.initialPaused,
                        initialPositionSeconds = request.initialPositionSeconds,
                        initialVolume = request.initialVolume,
                        externalAudioTarget = request.externalAudioTarget,
                        localHls = transport == PlayerRuntimeMediaTransport.LOCAL_DESCRIPTOR && mediaResolver?.isLocalHls == true,
                    )
                    startProgressEmitter()
                    emitCommandCompleted(commandId)
                }
            }

            override fun attachSurface(
                runtimeGeneration: Long,
                commandId: Long,
                surfaceGeneration: Long,
                surface: Surface?,
                width: Int,
                height: Int,
            ) {
                if (
                    !isValidCommand(runtimeGeneration, commandId) ||
                        surfaceGeneration <= 0L ||
                        surface == null ||
                        width < 0 ||
                        height < 0
                ) {
                    surface?.release()
                    return
                }
                runtimeHandler.post {
                    if (runtimeGeneration != this@PlayerRuntimeService.runtimeGeneration) {
                        surface.release()
                        return@post
                    }
                    execute(
                        commandId = commandId,
                        operation = "连接播放画面",
                        onFailure = { surface.release() },
                        onSuccess = {
                            emitDiagnostic(
                                PlayerDebugLogLevel.INFO,
                                TAG,
                                "接收 Surface attach command=$commandId generation=$surfaceGeneration " +
                                    "size=${width}x$height",
                            )
                            check(remoteSurface == null) { "播放器仍持有旧 Surface" }
                            val activeEngine = requireNotNull(engine) { "播放器运行时尚未初始化" }
                            remoteSurface = surface
                            remoteSurfaceGeneration = surfaceGeneration
                            remoteSurfaceWidth = width
                            remoteSurfaceHeight = height
                            attachEngineWithInterpolation(activeEngine, surface, width, height)
                            PlayerRuntimeProcessState.update(
                                applicationContext,
                                phase = "ATTACHED",
                                runtimeGeneration = runtimeGeneration,
                                surfaceGeneration = surfaceGeneration,
                            )
                            emit { currentCallback, generation, sequence ->
                                currentCallback.onSurfaceAttached(
                                    generation,
                                    sequence,
                                    commandId,
                                    surfaceGeneration,
                                )
                            }
                        },
                    )
                }
            }

            override fun updateSurface(
                runtimeGeneration: Long,
                commandId: Long,
                surfaceGeneration: Long,
                width: Int,
                height: Int,
            ) {
                if (
                    !isValidCommand(runtimeGeneration, commandId) ||
                        surfaceGeneration <= 0L ||
                        width < 0 ||
                        height < 0
                ) {
                    return
                }
                postCommand(runtimeGeneration, commandId, "更新播放画面尺寸") {
                    check(remoteSurfaceGeneration == surfaceGeneration) {
                        "Surface generation 已过期"
                    }
                    remoteSurfaceWidth = width
                    remoteSurfaceHeight = height
                    interpolationPipeline?.updateSize(width, height)
                    requireNotNull(engine) { "播放器运行时尚未初始化" }
                        .updateSurfaceSize(width, height)
                    emitCommandCompleted(commandId)
                }
            }

            override fun detachSurface(
                runtimeGeneration: Long,
                commandId: Long,
                surfaceGeneration: Long,
            ) {
                if (!isValidCommand(runtimeGeneration, commandId) || surfaceGeneration <= 0L) return
                postCommand(runtimeGeneration, commandId, "断开播放画面") {
                    emitDiagnostic(
                        PlayerDebugLogLevel.INFO,
                        TAG,
                        "接收 Surface detach command=$commandId generation=$surfaceGeneration",
                    )
                    check(remoteSurfaceGeneration == surfaceGeneration) {
                        "Surface generation 已过期"
                    }
                    detachEngineAndInterpolation(requireNotNull(engine) { "播放器运行时尚未初始化" })
                    releaseRemoteSurface()
                    PlayerRuntimeProcessState.update(
                        applicationContext,
                        phase = "DETACHED",
                        runtimeGeneration = runtimeGeneration,
                        surfaceGeneration = surfaceGeneration,
                    )
                    emit { currentCallback, generation, sequence ->
                        currentCallback.onSurfaceDetached(
                            generation,
                            sequence,
                            commandId,
                            surfaceGeneration,
                        )
                    }
                }
            }

            override fun setPaused(
                runtimeGeneration: Long,
                commandId: Long,
                paused: Boolean,
            ) {
                postSimpleCommand(runtimeGeneration, commandId, "设置暂停状态") {
                    currentPaused = paused
                    interpolationPipeline?.setPaused(paused)
                    setPaused(paused)
                }
            }

            override fun seekTo(
                runtimeGeneration: Long,
                commandId: Long,
                positionSeconds: Double,
                precise: Boolean,
            ) {
                if (!positionSeconds.isFinite() || positionSeconds < 0.0) return
                postSimpleCommand(runtimeGeneration, commandId, "跳转播放位置") {
                    interpolationPipeline?.resetTemporalState()
                    seekTo(positionSeconds, precise)
                }
            }

            override fun setVolume(runtimeGeneration: Long, commandId: Long, volume: Double) {
                if (!volume.isFinite() || volume !in 0.0..1.0) return
                postSimpleCommand(runtimeGeneration, commandId, "设置音乐音量") { setVolume(volume) }
            }

            override fun setListeningToVideo(runtimeGeneration: Long, commandId: Long, loadCommandId: Long, enabled: Boolean) {
                postCommand(runtimeGeneration, commandId, "切换听视频") {
                    check(loadCommandId == currentLoadCommandId && loadCommandId > 0) { "媒体已切换，请重新操作" }
                    requireNotNull(engine).setListeningToVideo(enabled)
                    emitCommandCompleted(commandId)
                }
            }

            override fun setSpeed(
                runtimeGeneration: Long,
                commandId: Long,
                speed: Double,
            ) {
                if (!isSupportedPlayerSpeed(speed)) return
                postSimpleCommand(runtimeGeneration, commandId, "设置播放速度") {
                    currentSpeed = speed
                    interpolationPipeline?.updateConfig(
                        activeInterpolationSettings,
                        speed,
                        activeSuperResActive,
                    )
                    setSpeed(speed)
                }
            }

            override fun setAudioTrack(
                runtimeGeneration: Long,
                commandId: Long,
                trackId: Int,
            ) {
                postSimpleCommand(runtimeGeneration, commandId, "切换音轨") {
                    setAudioTrack(trackId)
                }
            }

            override fun setSubtitleTrack(
                runtimeGeneration: Long,
                commandId: Long,
                trackId: Int,
                disabled: Boolean,
            ) {
                postSimpleCommand(runtimeGeneration, commandId, "切换字幕") {
                    setSubtitleTrack(if (disabled) null else trackId)
                }
            }

            override fun applySettings(
                runtimeGeneration: Long,
                commandId: Long,
                config: PlayerRuntimeConfig?,
            ) {
                if (config == null) return
                postCommand(runtimeGeneration, commandId, "应用播放器设置") {
                    val activeEngine = requireNotNull(engine) { "播放器运行时尚未初始化" }
                    val settings = config.toPlayerSettings()
                    activeEngine.applyRenderingProfile(settings.renderingProfile)
                    activeEngine.applyDecoderBackend(settings.decoderBackend)
                    activeEngine.applyPreciseSeeking(settings.preciseSeeking)
                    activeEngine.applySubtitleScale(settings.subtitleScale)
                    activeEngine.applyExperienceSettings(settings)
                    activeEngine.applyVolumeBoost(settings.volumeBoostEnabled)
                    activeEngine.applyShaders(config.shaderFiles)
                    syncInterpolationSettings(
                        activeEngine = activeEngine,
                        nextSettings = config.frameInterpolation,
                        nextSuperResActive = config.shaderFiles.isNotEmpty(),
                    )
                    emitCommandCompleted(commandId)
                }
            }

            override fun addExternalTrack(runtimeGeneration: Long, commandId: Long, loadCommandId: Long,
                uri: String?, title: String?, subtitle: Boolean) {
                postCommand(runtimeGeneration, commandId, "导入外部轨道") {
                    check(loadCommandId == currentLoadCommandId && loadCommandId > 0) { "视频已切换，请重新选择文件" }
                    require(uri != null && (uri.startsWith("content://") || uri.startsWith("file://"))) { "请选择本地文件" }
                    check(externalTrackResolvers.size < 32) { "每个视频最多导入 32 个外部轨道" }
                    val resolver = PlayerMediaResolver(applicationContext)
                    try {
                        requireNotNull(engine).addExternalTrack(resolver.resolveLocal(uri), title.orEmpty().take(200), subtitle)
                        externalTrackResolvers += resolver
                    } catch (error: Exception) { resolver.close(); throw error }
                    engineListener.refreshTracks(releaseRetired = false)
                    emitCommandCompleted(commandId)
                }
            }

            override fun removeExternalTrack(runtimeGeneration: Long, commandId: Long, loadCommandId: Long,
                trackId: Int, subtitle: Boolean) {
                postCommand(runtimeGeneration, commandId, "移除外部轨道") {
                    check(loadCommandId == currentLoadCommandId && loadCommandId > 0) { "视频已切换" }
                    requireNotNull(engine).removeExternalTrack(trackId, subtitle)
                    engineListener.refreshTracks(releaseRetired = false)
                    emitCommandCompleted(commandId)
                }
            }

            override fun setTrackDelays(runtimeGeneration: Long, commandId: Long, loadCommandId: Long,
                subtitleSeconds: Double, audioSeconds: Double) {
                postCommand(runtimeGeneration, commandId, "调整轨道同步") {
                    check(loadCommandId == currentLoadCommandId && loadCommandId > 0) { "视频已切换" }
                    requireNotNull(engine).setTrackDelays(subtitleSeconds, audioSeconds)
                    emitCommandCompleted(commandId)
                }
            }

            override fun applyVideoFitMode(
                runtimeGeneration: Long,
                commandId: Long,
                mode: String?,
            ) {
                if (mode == null) return
                postSimpleCommand(runtimeGeneration, commandId, "切换画面比例") {
                    applyVideoFitMode(playerVideoFitModeFromRuntimeId(mode))
                }
            }

            override fun requestThumbnail(
                runtimeGeneration: Long,
                commandId: Long,
                loadCommandId: Long,
                positionSeconds: Double,
                maxSize: Int,
            ) {
                if (
                    !isValidCommand(runtimeGeneration, commandId) ||
                        loadCommandId <= 0L ||
                        !positionSeconds.isFinite() ||
                        positionSeconds < 0.0 ||
                        maxSize !in 64..512
                ) {
                    return
                }
                runtimeHandler.post {
                    if (
                        runtimeGeneration != this@PlayerRuntimeService.runtimeGeneration ||
                            loadCommandId != currentLoadCommandId
                    ) {
                        emitCommandFailure(
                            commandId = commandId,
                            operation = "提取进度缩略图",
                            message = "缩略图请求对应的媒体已经切换",
                        )
                        return@post
                    }
                    val source =
                        currentMediaSource
                            ?: run {
                                emitCommandFailure(
                                    commandId = commandId,
                                    operation = "提取进度缩略图",
                                    message = "播放器尚未加载可预览的媒体",
                                )
                                return@post
                            }
                    val bucketPosition =
                        (positionSeconds * THUMBNAIL_BUCKETS_PER_SECOND)
                            .roundToInt()
                            .coerceAtLeast(0) / THUMBNAIL_BUCKETS_PER_SECOND
                    val cacheKey = "$loadCommandId|$source|$bucketPosition|$maxSize"
                    thumbnailCache.get(cacheKey)?.let { bitmap ->
                        emitThumbnailReady(commandId, bucketPosition, bitmap)
                        return@post
                    }
                    pendingThumbnailRequest?.let { superseded ->
                        emitThumbnailReady(
                            superseded.commandId,
                            superseded.responsePositionSeconds,
                            null,
                        )
                    }
                    pendingThumbnailRequest =
                        PendingThumbnailRequest(
                            runtimeGeneration = runtimeGeneration,
                            commandId = commandId,
                            loadCommandId = loadCommandId,
                            originalSource = source,
                            responsePositionSeconds = bucketPosition,
                            maxSize = maxSize,
                            cacheKey = cacheKey,
                        )
                    startNextThumbnailRequest()
                }
            }

            override fun captureScreenshot(
                runtimeGeneration: Long,
                commandId: Long,
                path: String?,
            ) {
                if (path.isNullOrBlank()) return
                postCommand(runtimeGeneration, commandId, "截取视频画面") {
                    requireNotNull(engine) { "播放器运行时尚未初始化" }
                        .captureScreenshot(path)
                    emit { currentCallback, generation, sequence ->
                        currentCallback.onScreenshotCompleted(
                            generation,
                            sequence,
                            commandId,
                            path,
                        )
                    }
                }
            }

            override fun stepFrame(
                runtimeGeneration: Long,
                commandId: Long,
                forward: Boolean,
            ) {
                postSimpleCommand(runtimeGeneration, commandId, "逐帧步进") {
                    interpolationPipeline?.resetTemporalState()
                    stepFrame(forward)
                }
            }

            override fun setAbLoop(
                runtimeGeneration: Long,
                commandId: Long,
                startSeconds: Double,
                endSeconds: Double,
            ) {
                postSimpleCommand(runtimeGeneration, commandId, "设置 A-B 循环") {
                    setAbLoop(
                        startSeconds = startSeconds.takeIf { it.isFinite() && it >= 0.0 },
                        endSeconds = endSeconds.takeIf { it.isFinite() && it >= 0.0 },
                    )
                }
            }

            override fun close(runtimeGeneration: Long, commandId: Long) {
                postCommand(runtimeGeneration, commandId, "关闭播放器运行时") {
                    PlayerRuntimeProcessState.update(
                        applicationContext,
                        phase = "CLOSING",
                        runtimeGeneration = runtimeGeneration,
                    )
                    stopProgressEmitter()
                    closeRuntimeResources()
                    emitCommandCompleted(commandId)
                    this@PlayerRuntimeService.runtimeGeneration = 0L
                    eventSequence = 0L
                    stopSelf()
                }
            }
        }

    override fun onCreate() {
        super.onCreate()
        runtimeThread = HandlerThread(RUNTIME_THREAD_NAME)
        runtimeThread.start()
        runtimeHandler = Handler(runtimeThread.looper)
        thumbnailExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, THUMBNAIL_THREAD_NAME).apply { isDaemon = true }
            }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        destroying = true
        if (::runtimeHandler.isInitialized) {
            runtimeHandler.post {
                closeRuntimeResources()
                callback = null
                callbackGeneration = 0L
                thumbnailExecutor.shutdownNow()
                runtimeThread.quitSafely()
            }
        }
        super.onDestroy()
    }

    private fun postSimpleCommand(
        runtimeGeneration: Long,
        commandId: Long,
        operation: String,
        action: MpvPlayerEngine.() -> Unit,
    ) {
        postCommand(runtimeGeneration, commandId, operation) {
            requireNotNull(engine) { "播放器运行时尚未初始化" }.action()
            emitCommandCompleted(commandId)
        }
    }

    private fun postCommand(
        runtimeGeneration: Long,
        commandId: Long,
        operation: String,
        action: () -> Unit,
    ) {
        if (!isValidCommand(runtimeGeneration, commandId)) return
        runtimeHandler.post {
            if (runtimeGeneration != this@PlayerRuntimeService.runtimeGeneration) return@post
            execute(commandId, operation, onSuccess = action)
        }
    }

    private fun execute(
        commandId: Long,
        operation: String,
        onFailure: () -> Unit = {},
        onSuccess: () -> Unit,
    ) {
        emitDiagnostic(
            PlayerDebugLogLevel.DEBUG,
            TAG,
            "开始命令 command=$commandId operation=$operation",
        )
        try {
            onSuccess()
        } catch (error: Exception) {
            onFailure()
            val message = error.message ?: error.javaClass.simpleName
            Log.e(TAG, "$operation failed", error)
            emitDiagnostic(
                PlayerDebugLogLevel.ERROR,
                TAG,
                "命令失败 command=$commandId operation=$operation ${formatDiagnosticError(error)}",
            )
            emit { currentCallback, generation, sequence ->
                currentCallback.onCommandFailed(
                    generation,
                    sequence,
                    commandId,
                    operation,
                    message,
                )
            }
        }
    }

    private fun emitCommandCompleted(commandId: Long) {
        emit { currentCallback, generation, sequence ->
            currentCallback.onCommandCompleted(generation, sequence, commandId)
        }
    }

    private fun emitCommandFailure(
        commandId: Long,
        operation: String,
        message: String,
    ) {
        emitDiagnostic(
            PlayerDebugLogLevel.WARN,
            TAG,
            "命令失败 command=$commandId operation=$operation message=$message",
        )
        emit { currentCallback, generation, sequence ->
            currentCallback.onCommandFailed(
                generation,
                sequence,
                commandId,
                operation,
                message,
            )
        }
    }

    private fun emitThumbnailReady(
        commandId: Long,
        positionSeconds: Double,
        bitmap: Bitmap?,
    ) {
        emit { currentCallback, generation, sequence ->
            currentCallback.onThumbnailReady(
                generation,
                sequence,
                commandId,
                positionSeconds,
                bitmap,
            )
        }
    }

    private fun emitRuntimeError(message: String) {
        emitDiagnostic(PlayerDebugLogLevel.ERROR, TAG, message)
        emit { currentCallback, generation, sequence ->
            currentCallback.onRuntimeError(generation, sequence, message)
        }
    }

    private fun emitDiagnostic(
        level: PlayerDebugLogLevel,
        tag: String,
        message: String,
    ) {
        val sanitized = sanitizePlayerDiagnosticMessage(message)
        if (sanitized.isBlank()) return
        emit { currentCallback, generation, sequence ->
            currentCallback.onDiagnosticLog(
                generation,
                sequence,
                level.wireValue,
                tag,
                sanitized,
            )
        }
    }

    private inline fun emit(
        callbackBlock: (IPlayerRuntimeCallback, Long, Long) -> Unit,
    ) {
        if (destroying) return
        val currentCallback = callback ?: return
        val generation = runtimeGeneration
        if (generation <= 0L || callbackGeneration != generation) return
        val sequence = ++eventSequence
        runCatching { callbackBlock(currentCallback, generation, sequence) }
            .onFailure { error -> Log.e(TAG, "Unable to dispatch player runtime callback", error) }
    }

    private fun startProgressEmitter() {
        if (progressRunning) return
        progressRunning = true
        runtimeHandler.removeCallbacks(progressEmitter)
        runtimeHandler.post(progressEmitter)
    }

    private fun stopProgressEmitter() {
        progressRunning = false
        lastPlaybackSnapshot = null
        if (::runtimeHandler.isInitialized) {
            runtimeHandler.removeCallbacks(progressEmitter)
        }
    }

    private fun closeRuntimeResources() {
        stopProgressEmitter()
        pendingThumbnailRequest = null
        activeThumbnailRequest = null
        thumbnailCache.evictAll()
        networkSnapshotObserver?.stop()
        networkSnapshotObserver = null
        val activeEngine = engine
        if (activeEngine != null) {
            if (remoteSurface != null) {
                detachEngineAndInterpolation(activeEngine)
            } else {
                interpolationPipeline?.close()
                interpolationPipeline = null
            }
            releaseRemoteSurface()
            activeEngine.destroy()
        } else {
            interpolationPipeline?.close()
            interpolationPipeline = null
            releaseRemoteSurface()
        }
        engine = null
        mediaResolver?.close()
        externalTrackResolvers.forEach { it.close() }
        externalTrackResolvers.clear()
        retiredTrackResolvers.forEach { it.close() }
        retiredTrackResolvers.clear()
        mediaResolver = null
        currentLoadCommandId = 0L
        currentMediaSource = null
        lastMediaIdentitySnapshot = null
    }

    private fun startNextThumbnailRequest() {
        if (thumbnailWorkerRunning) return
        val request = pendingThumbnailRequest ?: return
        pendingThumbnailRequest = null
        val activeEngine =
            engine
                ?: run {
                    emitCommandFailure(
                        commandId = request.commandId,
                        operation = "提取进度缩略图",
                        message = "播放器运行时尚未初始化",
                    )
                    return
                }
        // 只给真正将要解码的最新请求导出片段，排队期间不得反复 dump-cache。
        val prepared = try { activeEngine.prepareThumbnailSource(request.originalSource, request.responsePositionSeconds) }
        catch (error: Exception) {
            emitCommandFailure(request.commandId, "提取进度缩略图", error.message ?: "无法准备缩略图")
            return
        }
        thumbnailWorkerRunning = true
        activeThumbnailRequest = request
        thumbnailExecutor.execute {
            val result =
                runCatching {
                    activeEngine.grabThumbnail(
                        source = prepared.source,
                        positionSeconds = prepared.positionSeconds,
                        maxSize = request.maxSize,
                    )
                }
            prepared.temporaryFile?.delete()
            runtimeHandler.post {
                val stillCurrent =
                    request.runtimeGeneration == runtimeGeneration &&
                        request.loadCommandId == currentLoadCommandId &&
                        request.originalSource == currentMediaSource
                if (stillCurrent) {
                    result
                        .onSuccess { bitmap ->
                            bitmap?.let { thumbnailCache.put(request.cacheKey, it) }
                            emitThumbnailReady(
                                request.commandId,
                                request.responsePositionSeconds,
                                bitmap,
                            )
                        }
                        .onFailure { error ->
                            val message = error.message ?: error.javaClass.simpleName
                            emitCommandFailure(
                                commandId = request.commandId,
                                operation = "提取进度缩略图",
                                message = message,
                            )
                        }
                } else {
                    emitThumbnailReady(
                        request.commandId,
                        request.responsePositionSeconds,
                        null,
                    )
                }
                if (activeThumbnailRequest === request) {
                    activeThumbnailRequest = null
                }
                thumbnailWorkerRunning = false
                startNextThumbnailRequest()
            }
        }
    }

    private fun attachEngineWithInterpolation(
        activeEngine: MpvPlayerEngine,
        outputSurface: Surface,
        width: Int,
        height: Int,
    ) {
        if (activeInterpolationSettings.enabled && !currentAudioOnly) {
            val started =
                runCatching {
                    PlayerFrameInterpolationPipeline.start(
                        outputSurface = outputSurface,
                        width = width,
                        height = height,
                        settings = activeInterpolationSettings,
                        playbackSpeed = currentSpeed,
                        superResActive = activeSuperResActive,
                    )
                }.onFailure { error ->
                    interpolationFallbackReason = "unsupported"
                    emitDiagnostic(
                        PlayerDebugLogLevel.WARN,
                        TAG,
                        "GPU 光流二倍插帧启动失败，已回退直通画面：" +
                            (error.message ?: error.javaClass.simpleName),
                    )
                }.getOrNull()
            if (started != null) {
                interpolationPipeline = started
                interpolationFallbackReason = null
                started.setPaused(currentPaused)
                emitDiagnostic(
                    PlayerDebugLogLevel.INFO,
                    TAG,
                    "GPU 光流插帧已启动 mode=${activeInterpolationSettings.mode.persistedId} " +
                        "multiplier=${activeInterpolationSettings.multiplier.persistedId} " +
                        "masking=${activeInterpolationSettings.artifactMasking.persistedId} " +
                        "scene=${activeInterpolationSettings.sceneChangeMode.persistedId} " +
                        "maxFps=${activeInterpolationSettings.maxOutputFps} " +
                        "subtitleGuard=${activeInterpolationSettings.subtitleGuard} " +
                        "srSynergy=$activeSuperResActive",
                )
                activeEngine.attachSurface(started.producerSurface, width, height)
                return
            }
        } else {
            interpolationFallbackReason = null
        }
        activeEngine.attachSurface(outputSurface, width, height)
    }

    private fun detachEngineAndInterpolation(activeEngine: MpvPlayerEngine) {
        activeEngine.detachSurface()
        interpolationPipeline?.close()
        interpolationPipeline = null
    }

    private fun syncInterpolationSettings(
        activeEngine: MpvPlayerEngine,
        nextSettings: PlayerFrameInterpolationSettings,
        nextSuperResActive: Boolean = activeSuperResActive,
    ) {
        val previousSettings = activeInterpolationSettings
        activeInterpolationSettings = nextSettings
        activeSuperResActive = nextSuperResActive
        val shouldRun = nextSettings.enabled && !currentAudioOnly
        val activeSurface = remoteSurface
        if (activeSurface == null) {
            if (!shouldRun) interpolationFallbackReason = null
            return
        }
        val running = interpolationPipeline
        if (shouldRun && running != null) {
            running.updateConfig(nextSettings, currentSpeed, nextSuperResActive)
            emitDiagnostic(
                PlayerDebugLogLevel.INFO,
                TAG,
                "GPU 光流插帧参数已热更新 mode=${nextSettings.mode.persistedId} " +
                    "multiplier=${nextSettings.multiplier.persistedId} " +
                    "masking=${nextSettings.artifactMasking.persistedId} " +
                    "maxFps=${nextSettings.maxOutputFps} srSynergy=$nextSuperResActive",
            )
            return
        }
        // 若当前 Surface 已经因硬件/环境不支持回退到直通，则修改字幕/音量等无关设置时
        // 不得反复解绑并重建 Surface（会导致画面黑闪）；仅当用户显式切换插帧模式时再重试。
        if (shouldRun && running == null && interpolationFallbackReason != null &&
            nextSettings.mode == previousSettings.mode
        ) {
            return
        }
        if (shouldRun != (running != null)) {
            detachEngineAndInterpolation(activeEngine)
            attachEngineWithInterpolation(
                activeEngine = activeEngine,
                outputSurface = activeSurface,
                width = remoteSurfaceWidth,
                height = remoteSurfaceHeight,
            )
        }
    }

    private fun readInterpolationTelemetry(): PlayerFrameInterpolationTelemetry {
        interpolationPipeline?.let { return it.readTelemetry() }
        val fallback = interpolationFallbackReason
        if (activeInterpolationSettings.enabled && fallback != null) {
            return PlayerFrameInterpolationTelemetry(bypassReasonId = fallback)
        }
        return PlayerFrameInterpolationTelemetry()
    }

    private fun releaseRemoteSurface() {
        remoteSurface?.release()
        remoteSurface = null
        remoteSurfaceGeneration = null
        remoteSurfaceWidth = 0
        remoteSurfaceHeight = 0
    }

    private fun isValidCommand(runtimeGeneration: Long, commandId: Long): Boolean =
        runtimeGeneration > 0L && commandId > 0L

    private fun formatDiagnosticError(error: Throwable): String =
        buildString {
            append(error.javaClass.simpleName)
            error.message?.takeIf(String::isNotBlank)?.let { message ->
                append(": ")
                append(message)
            }
            error.stackTrace.take(MAX_DIAGNOSTIC_STACK_FRAMES).forEach { frame ->
                append(" | at ")
                append(frame.className)
                append('.')
                append(frame.methodName)
                append(':')
                append(frame.lineNumber)
            }
        }

    private companion object {
        const val TAG = "PlayerRuntimeService"
        const val NETWORK_TAG = "PlayerNetwork"
        const val RUNTIME_THREAD_NAME = "KiyoriPlayerRuntime"
        const val PROGRESS_INTERVAL_MS = 250L
        const val MAX_DIAGNOSTIC_STACK_FRAMES = 8
        const val THUMBNAIL_THREAD_NAME = "KiyoriPlayerThumbnail"
        const val THUMBNAIL_CACHE_MAX_KB = 20 * 1024
        const val THUMBNAIL_BUCKETS_PER_SECOND = 10.0
    }
}

private fun PlayerRuntimeTrackSnapshot.toMediaIdentitySnapshot(): PlayerRuntimeMediaIdentitySnapshot =
    PlayerRuntimeMediaIdentitySnapshot(
        fileFormat = fileFormat,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        videoTrackCount = videoTrackCount,
        activeHardwareDecoder = activeHardwareDecoder,
        videoPixelFormat = videoPixelFormat,
        videoCodecProfile = videoCodecProfile,
        videoAspectRatio = videoAspectRatio,
    )

private fun MpvPlayerMediaIdentitySnapshot.toRuntimeSnapshot(): PlayerRuntimeMediaIdentitySnapshot =
    PlayerRuntimeMediaIdentitySnapshot(
        fileFormat = fileFormat,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        videoTrackCount = videoTrackCount,
        activeHardwareDecoder = activeHardwareDecoder,
        videoPixelFormat = videoPixelFormat,
        videoCodecProfile = videoCodecProfile,
        videoAspectRatio = videoAspectRatio,
    )

private data class PendingThumbnailRequest(
    val runtimeGeneration: Long,
    val commandId: Long,
    val loadCommandId: Long,
    val originalSource: String,
    val responsePositionSeconds: Double,
    val maxSize: Int,
    val cacheKey: String,
)
