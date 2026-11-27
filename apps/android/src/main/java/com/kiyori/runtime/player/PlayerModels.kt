package com.kiyori.runtime.player

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.ai.assistance.operit.core.player.PlayerAudioOptions
import com.ai.assistance.operit.core.player.PlayerControlSettings
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import com.ai.assistance.operit.core.player.PlayerSubtitleStyle
import com.ai.assistance.operit.core.player.PlayerVideoColorSettings
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class PlayerPresentation {
    BROWSER_ONLY,
    FLOATING_PLAYER,
    FULLSCREEN_PLAYER,
    AUDIO_ONLY,
}

internal enum class PlayerDefaultVideoPlayer(
    val persistedId: String,
    val displayName: String,
    val description: String,
) {
    KIYORI(
        persistedId = "kiyori",
        displayName = "Kiyori 内置播放器",
        description = "使用 Kiyori 的 MPV 播放器，支持网页候选、队列和完整播放器控制",
    ),
    SYSTEM(
        persistedId = "system",
        displayName = "系统默认播放器",
        description = "将外部视频交给 Android 上的其他视频播放器处理",
    ),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerDefaultVideoPlayer =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported default video player: $value"
            }
    }
}

internal enum class PlayerRuntimeState {
    STOPPED,
    BINDING,
    READY,
    ACTIVE,
    DEAD,
    CLOSING,
}

internal enum class PlayerMediaSource {
    EXTERNAL_INTENT,
    BROWSER_CANDIDATE,
    HISTORY_REPLAY,
    MUSIC,
    BILIBILI,
    ANIME,
}

internal enum class PlayerDecoderBackend(
    val persistedId: String,
    val displayName: String,
    val description: String,
    val mpvValue: String,
) {
    SOFTWARE(
        "software",
        "软件解码",
        "由 FFmpeg 在 CPU 上解码；兼容性最稳，适合异常片源，4K 高码率功耗较高",
        "no",
    ),
    MEDIACODEC(
        "mediacodec",
        "MediaCodec 直通",
        "Android 零拷贝硬件解码，功耗最低、4K 流畅；搭配 Vulkan 或部分片源可能不兼容",
        "mediacodec",
    ),
    MEDIACODEC_COPY(
        "mediacodec-copy",
        "MediaCodec Copy",
        "硬件解码后复制为标准帧，兼顾低功耗与旗舰超分、GPU 光流插帧兼容性（推荐硬解）",
        "mediacodec-copy",
    ),
    ;

    val hardwareAccelerated: Boolean
        get() = this != SOFTWARE

    companion object {
        fun fromPersistedId(value: String): PlayerDecoderBackend =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player decoder backend: $value"
            }
    }
}

internal enum class PlayerRenderingProfile(
    val persistedId: String,
    val displayName: String,
    val description: String,
) {
    FAST(
        "fast",
        "快速流畅 (Fast)",
        "低开销双线性缩放，优先缩短首帧时间并降低发热（推荐）",
    ),
    DEFAULT(
        "default",
        "均衡默认 (Default)",
        "MPV 标准缩放与色彩管线，平衡清晰度与性能",
    ),
    HIGH_QUALITY(
        "high-quality",
        "高画质缩放 (High Quality)",
        "启用 ewa_lanczossharp 高精度缩放与去色带，画面更锐利但 GPU 负载更高",
    ),
    LOW_LATENCY(
        "low-latency",
        "低延迟流媒体 (Low Latency)",
        "降低探测、缓冲与音画同步延迟，适合直播或实时流",
    ),
    SW_FAST(
        "sw-fast",
        "兼容轻量 (SW Fast)",
        "极简软件缩放参数（旧配置兼容）；解码方式仍由“解码方式”独立控制",
    ),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerRenderingProfile =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player rendering profile: $value"
            }
    }
}

/**
 * 安全的渲染引擎组合投影，复用既有的 gpuNextEnabled / vulkanEnabled 持久化键，
 * 同时杜绝无效的“旧版 vo=gpu + Vulkan”组合。
 */
internal enum class PlayerRenderingEngine(
    val displayName: String,
    val description: String,
    val gpuNextEnabled: Boolean,
    val vulkanEnabled: Boolean,
) {
    OPENGL(
        displayName = "OpenGL 标准（推荐）",
        description = "经典 vo=gpu + OpenGL ES，稳定性最佳，完整兼容硬解、旗舰超分与 GPU 光流插帧",
        gpuNextEnabled = false,
        vulkanEnabled = false,
    ),
    GPU_NEXT_OPENGL(
        displayName = "GPU Next · OpenGL",
        description = "新版 libplacebo 渲染管线 + OpenGL ES，HDR 色调映射与着色器画质更优；下次启动内核生效",
        gpuNextEnabled = true,
        vulkanEnabled = false,
    ),
    GPU_NEXT_VULKAN(
        displayName = "GPU Next · Vulkan（实验性）",
        description = "新版 libplacebo + Android Vulkan 上下文，高端 GPU 效率更高；建议搭配 MediaCodec Copy，下次启动内核生效",
        gpuNextEnabled = true,
        vulkanEnabled = true,
    ),
    ;

    companion object {
        fun fromFlags(gpuNextEnabled: Boolean, vulkanEnabled: Boolean): PlayerRenderingEngine =
            when {
                gpuNextEnabled && vulkanEnabled -> GPU_NEXT_VULKAN
                gpuNextEnabled -> GPU_NEXT_OPENGL
                else -> OPENGL
            }
    }
}

internal enum class PlayerBackgroundBehavior(val persistedId: String) {
    PAUSE("pause"),
    CONTINUE("continue"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerBackgroundBehavior =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player background behavior: $value"
            }
    }
}

internal enum class PlayerFullscreenExitBehavior(val persistedId: String) {
    RETURN_TO_FLOATING("return_to_floating"),
    CLOSE("close"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerFullscreenExitBehavior =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player fullscreen exit behavior: $value"
            }
    }
}

internal enum class PlayerNetworkCachePolicy(
    val persistedId: String,
    val forwardBytes: Long,
    val backwardBytes: Long,
    val cacheSeconds: Int,
    val usesSessionDiskCache: Boolean,
) {
    COMPACT("compact", 64L * 1024L * 1024L, 32L * 1024L * 1024L, 60, false),
    BALANCED("balanced", 128L * 1024L * 1024L, 64L * 1024L * 1024L, 180, false),
    LARGE("large", 256L * 1024L * 1024L, 128L * 1024L * 1024L, 300, false),
    FULL_VIDEO("full_video", 256L * 1024L * 1024L, 128L * 1024L * 1024L, 300, true),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerNetworkCachePolicy =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player network cache policy: $value"
            }
    }
}

internal enum class PlayerDoubleTapAction(val persistedId: String) {
    PLAY_PAUSE("play_pause"),
    SEEK("seek"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerDoubleTapAction =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player double tap action: $value"
            }
    }
}

internal enum class PlayerQueueEndBehavior(val persistedId: String) {
    STAY("stay"),
    CLOSE("close"),
    LOOP_CURRENT("loop_current"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerQueueEndBehavior =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported player queue end behavior: $value"
            }
    }
}

internal enum class PlayerVideoFitMode {
    FIT,
    STRETCH,
    CROP,
    ;

    fun next(): PlayerVideoFitMode = entries[(ordinal + 1) % entries.size]
}

internal enum class Anime4KMode(
    val persistedId: String,
    val shaderFiles: List<String>,
) {
    OFF("OFF", emptyList()),
    ANIME_ULTRA(
        "ANIME_ULTRA",
        listOf(
            "Kiyori_Chroma_Guided_Edge.glsl",
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Restore_CNN_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Kiyori_CAS_Detail.glsl",
        ),
    ),
    ANIME_DENOISE_ULTRA(
        "ANIME_DENOISE_ULTRA",
        listOf(
            "Kiyori_Deband_Dering.glsl",
            "Kiyori_Chroma_Guided_Edge.glsl",
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Restore_CNN_Soft_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Kiyori_CAS_Detail.glsl",
        ),
    ),
    REAL_FSR(
        "REAL_FSR",
        listOf(
            "Kiyori_Chroma_Guided_Edge.glsl",
            "Kiyori_FSR_EASU.glsl",
            "Kiyori_FSR_RCAS.glsl",
        ),
    ),
    REAL_CINEMA(
        "REAL_CINEMA",
        listOf(
            "Kiyori_Deband_Dering.glsl",
            "Kiyori_SSim_Cinema.glsl",
            "Kiyori_CAS_Detail.glsl",
        ),
    ),
    SHARP_CAS(
        "SHARP_CAS",
        listOf(
            "Kiyori_CAS_Detail.glsl",
        ),
    ),
    A(
        "A",
        listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
    ),
    B(
        "B",
        listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_Soft_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
    ),
    C(
        "C",
        listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
    ),
    A_PLUS(
        "A_PLUS",
        listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Restore_CNN_S.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
    ),
    B_PLUS(
        "B_PLUS",
        listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_Soft_M.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Restore_CNN_Soft_S.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
    ),
    C_PLUS(
        "C_PLUS",
        listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Restore_CNN_S.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
    ),
    ;

    val isFlagshipPreset: Boolean
        get() =
            this == ANIME_ULTRA ||
                this == ANIME_DENOISE_ULTRA ||
                this == REAL_FSR ||
                this == REAL_CINEMA ||
                this == SHARP_CAS

    companion object {
        val flagshipPresets: List<Anime4KMode> =
            listOf(ANIME_ULTRA, ANIME_DENOISE_ULTRA, REAL_FSR, REAL_CINEMA, SHARP_CAS)

        val classicAnime4KPresets: List<Anime4KMode> =
            listOf(A, B, C, A_PLUS, B_PLUS, C_PLUS)

        fun fromPersistedId(value: String): Anime4KMode =
            requireNotNull(entries.singleOrNull { it.persistedId == value }) {
                "Unsupported Anime4K mode: $value"
            }
    }
}

internal fun migrateLegacyAnime4KPersistedId(value: String): String =
    when (value) {
        "off" -> Anime4KMode.OFF.persistedId
        "fast" -> Anime4KMode.B.persistedId
        "balanced" -> Anime4KMode.A.persistedId
        "quality" -> Anime4KMode.A_PLUS.persistedId
        else -> value
    }

private const val MIN_PLAYER_SPEED_PERCENT = 1
private const val MAX_PLAYER_SPEED_PERCENT = 300
private const val PLAYER_SPEED_PRECISION_EPSILON = 0.000_000_1

internal val PLAYER_SPEED_OPTIONS = (25..MAX_PLAYER_SPEED_PERCENT step 25).map { it / 100.0 }
internal val PLAYER_SPEED_MENU_OPTIONS = PLAYER_SPEED_OPTIONS.asReversed()
internal val PLAYER_SEEK_STEP_OPTIONS = listOf(5, 10, 15, 20, 30, 45, 60)
internal val PLAYER_DOUBLE_TAP_SEEK_OPTIONS = listOf(5, 10, 15, 20, 30)
internal val PLAYER_SUBTITLE_SCALE_OPTIONS = listOf(0.8, 1.0, 1.2, 1.5)

internal fun isSupportedPlayerSpeed(speed: Double): Boolean {
    if (!speed.isFinite()) return false
    val speedPercent = (speed * 100.0).roundToInt()
    return speedPercent in MIN_PLAYER_SPEED_PERCENT..MAX_PLAYER_SPEED_PERCENT &&
        abs(speed - speedPercent / 100.0) <= PLAYER_SPEED_PRECISION_EPSILON
}

internal fun formatPlayerSpeedLabel(speed: Double): String {
    require(isSupportedPlayerSpeed(speed)) { "Unsupported player speed label: $speed" }
    val speedPercent = (speed * 100.0).roundToInt()
    return when {
        speedPercent % 100 == 0 -> "${speedPercent / 100}.0x"
        speedPercent % 10 == 0 -> "${speedPercent / 100}.${speedPercent % 100 / 10}x"
        else -> "${speedPercent / 100}.${(speedPercent % 100).toString().padStart(2, '0')}x"
    }
}

internal fun parsePlayerSpeedInput(input: String): Double? {
    val normalized = input.trim()
    if (!PLAYER_SPEED_INPUT_PATTERN.matches(normalized)) return null
    val speed = normalized.toDoubleOrNull() ?: return null
    return speed.takeIf { value -> value == 0.0 || isSupportedPlayerSpeed(value) }
}

internal fun resolveLongPressPlayerSpeed(currentSpeed: Double): Double? {
    require(isSupportedPlayerSpeed(currentSpeed)) {
        "Unsupported current player speed: $currentSpeed"
    }
    return when {
        currentSpeed < 1.0 -> 1.0
        currentSpeed < 2.0 -> 2.0
        currentSpeed < 3.0 -> 3.0
        else -> null
    }
}

private val PLAYER_SPEED_INPUT_PATTERN =
    Regex("""(?:0(?:\.\d{1,2})?|[12](?:\.\d{1,2})?|3(?:\.0{1,2})?)""")

internal data class LongPressSpeedBoostResult(
    val originalSpeed: Double,
    val boostedSpeed: Double,
)

@Immutable
internal data class PlayerSettings(
    val defaultVideoPlayer: PlayerDefaultVideoPlayer = PlayerDefaultVideoPlayer.KIYORI,
    val decoderBackend: PlayerDecoderBackend = PlayerDecoderBackend.SOFTWARE,
    val renderingProfile: PlayerRenderingProfile = PlayerRenderingProfile.FAST,
    val gpuNextEnabled: Boolean = false,
    val vulkanEnabled: Boolean = false,
    val defaultSpeed: Double = 1.0,
    val lastPlaybackSpeed: Double = 1.0,
    val rememberPlaybackSpeed: Boolean = false,
    val backgroundBehavior: PlayerBackgroundBehavior = PlayerBackgroundBehavior.PAUSE,
    val fullscreenExitBehavior: PlayerFullscreenExitBehavior =
        PlayerFullscreenExitBehavior.RETURN_TO_FLOATING,
    val followGravityRotation: Boolean = false,
    val anime4KMode: Anime4KMode = Anime4KMode.OFF,
    val rememberAnime4KMode: Boolean = false,
    val frameInterpolation: PlayerFrameInterpolationSettings = PlayerFrameInterpolationSettings(),
    val rememberFrameInterpolation: Boolean = false,
    val volumeBoostEnabled: Boolean = false,
    val preciseSeeking: Boolean = true,
    val seekStepSeconds: Int = 10,
    val doubleTapAction: PlayerDoubleTapAction = PlayerDoubleTapAction.PLAY_PAUSE,
    val doubleTapSeekSeconds: Int = 10,
    val longPressSpeedBoostEnabled: Boolean = true,
    val chapterBarEnabled: Boolean = true,
    val seekbarThumbnailEnabled: Boolean = true,
    val autoPlayNext: Boolean = true,
    val queueEndBehavior: PlayerQueueEndBehavior = PlayerQueueEndBehavior.CLOSE,
    val networkCachePolicy: PlayerNetworkCachePolicy = PlayerNetworkCachePolicy.BALANCED,
    val subtitleScale: Double = 1.0,
    val subtitleStyle: PlayerSubtitleStyle = PlayerSubtitleStyle(),
    val audioOptions: PlayerAudioOptions = PlayerAudioOptions(),
    val videoColor: PlayerVideoColorSettings = PlayerVideoColorSettings(),
    val danmaku: PlayerDanmakuSettings = PlayerDanmakuSettings(),
    val controls: PlayerControlSettings = PlayerControlSettings(),
    val screenshotDirectoryUri: String = "",
    val screenshotDirectoryName: String = "",
    val videoDownloadDirectoryUri: String = "",
    val videoDownloadDirectoryName: String = "",
)

internal val FRESH_INSTALL_PLAYER_SETTINGS = PlayerSettings()

internal data class PlayerQualityOption(val id: Int, val label: String)

@Immutable
internal data class PlayerMediaRequest(
    val requestId: String,
    val uri: String,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
    val source: PlayerMediaSource,
    val sourceSessionId: String? = null,
    val cookieScopeUrl: String? = null,
    val sourcePageUrl: String? = null,
    val persistPlaybackHistory: Boolean = true,
    val artist: String? = null,
    val originalSource: String = uri,
    val originalSourceType: String = "uri",
    val externalAudioUri: String? = null,
    val bilibiliCid: Long? = null,
    val animeSubjectId: Long? = null,
    val animeEpisodeNumber: Int? = null,
    val onlineSubtitles: (suspend () -> List<PlayerOnlineSubtitle>)? = null,
    val downloadBlockedReason: String? = null,
    val downloadMimeType: String? = null,
    // 在线剧集仅在实际切集时解析临时地址；不预取整季，也不持久化闭包或签名 URL。
    val resolveForPlayback: (suspend () -> PlayerMediaRequest)? = null,
    val filterHlsAds: Boolean = false,
    // 听视频沿用当前加载和授权，仅当前进程有效，不进入音乐恢复文件。
    val isVideoListening: Boolean = false,
    val qualityOptions: List<PlayerQualityOption> = emptyList(),
    val selectedQuality: Int? = null,
    val resolveQuality: (suspend (Int) -> PlayerMediaRequest)? = null,
) {
    init {
        require(requestId.isNotBlank()) { "Player request ID is blank" }
        require(uri.isNotBlank()) { "Player media URI is blank" }
        require(externalAudioUri == null || (isPlayerNetworkMediaUri(uri) && isPlayerNetworkMediaUri(externalAudioUri))) {
            "Separate audio requires network video and audio URIs"
        }
        require(source != PlayerMediaSource.BROWSER_CANDIDATE || !sourceSessionId.isNullOrBlank()) {
            "Browser player request requires a source WebSession ID"
        }
    }
}

@Immutable
internal data class PlayerTrack(
    val id: Int,
    val title: String,
    val language: String?,
    val selected: Boolean,
    val external: Boolean = false,
    val codec: String? = null,
)

@Immutable
internal data class PlayerChapter(
    val title: String,
    val startSeconds: Double,
) {
    init {
        require(title.isNotBlank()) { "Player chapter title is blank" }
        require(startSeconds.isFinite() && startSeconds >= 0.0) {
            "Player chapter start time is invalid"
        }
    }
}

@Immutable
internal data class PlayerSeekPreview(
    val positionSeconds: Double,
    val bitmap: Bitmap?,
    val loading: Boolean,
    val message: String? = null,
) {
    init {
        require(positionSeconds.isFinite() && positionSeconds >= 0.0) {
            "Player seek preview position is invalid"
        }
    }
}

@Immutable
internal data class PlayerSessionState(
    val request: PlayerMediaRequest? = null,
    val presentation: PlayerPresentation = PlayerPresentation.BROWSER_ONLY,
    val surfaceLease: PlayerSurfaceLeaseState = PlayerSurfaceLeaseState(),
    val positionSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val paused: Boolean = true,
    val speed: Double = 1.0,
    val loading: Boolean = false,
    val buffering: Boolean = false,
    val bufferedPositionSeconds: Double? = null,
    val seeking: Boolean = false,
    val pendingSeekTargetSeconds: Double? = null,
    val error: String? = null,
    val audioTracks: List<PlayerTrack> = emptyList(),
    val subtitleTracks: List<PlayerTrack> = emptyList(),
    val selectedAudioTrackId: Int? = null,
    val selectedSubtitleTrackId: Int? = null,
    val subtitleText: String = "",
    val listeningTransition: Boolean = false,
    val subtitleDelaySeconds: Double = 0.0,
    val audioDelaySeconds: Double = 0.0,
    val companionError: String? = null,
    val companionLoading: Boolean = false,
    val chapters: List<PlayerChapter> = emptyList(),
    val seekPreview: PlayerSeekPreview? = null,
    val mediaContainer: String? = null,
    val mediaTransport: String = "unresolved",
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoTrackCount: Int = 0,
    val fullVideoCacheActive: Boolean = false,
    val fullVideoCacheComplete: Boolean = false,
    val fullVideoCacheStartSeconds: Double? = null,
    val fullVideoCacheEndSeconds: Double? = null,
    val fullVideoCachePhase: String = "DISABLED",
    val fullVideoCacheReason: String? = null,
    val fullVideoCacheStateEvidence: String = "NOT_APPLICABLE",
    val fullVideoCacheFileBytes: Long = 0L,
    val fullVideoCacheExpectedBytes: Long? = null,
    val queueIndex: Int = 0,
    val queueSize: Int = 0,
    val decoderBackend: PlayerDecoderBackend = PlayerDecoderBackend.SOFTWARE,
    val renderingProfile: PlayerRenderingProfile = PlayerRenderingProfile.FAST,
    val activeHardwareDecoder: String? = null,
    val videoPixelFormat: String? = null,
    val videoCodecProfile: String? = null,
    val videoAspectRatio: Double = 0.0,
    val anime4KMode: Anime4KMode = Anime4KMode.OFF,
    val activeShaderFiles: List<String> = emptyList(),
    val frameInterpolation: PlayerFrameInterpolationSettings = PlayerFrameInterpolationSettings(),
    val frameInterpolationTelemetry: PlayerFrameInterpolationTelemetry =
        PlayerFrameInterpolationTelemetry(),
    val networkSpeedBytesPerSecond: Long = 0L,
    val videoFitMode: PlayerVideoFitMode = PlayerVideoFitMode.FIT,
    val abLoopA: Double? = null,
    val abLoopB: Double? = null,
    val loadGeneration: Long = 0L,
    val runtimeGeneration: Long = 0L,
    val runtimeState: PlayerRuntimeState = PlayerRuntimeState.STOPPED,
    val runtimeProcessId: Int? = null,
) {
    init {
        require(queueSize >= 0) { "Player queue size cannot be negative" }
        require(
            (queueSize == 0 && queueIndex == 0) ||
                (queueSize > 0 && queueIndex in 0 until queueSize),
        ) {
            "Player queue index is invalid"
        }
    }

    val hasMedia: Boolean
        get() = request != null

    val hasPreviousQueueItem: Boolean
        get() = queueSize > 0 && queueIndex > 0

    val hasNextQueueItem: Boolean
        get() = queueSize > 0 && queueIndex < queueSize - 1

    val currentChapter: PlayerChapter?
        get() =
            chapters.lastOrNull { chapter ->
                chapter.startSeconds <= positionSeconds
            }
}

@Immutable
internal data class PlayerOpenTransition(
    val state: PlayerSessionState,
    val shouldLoad: Boolean,
)

internal fun isPlayerMediaLoadReady(hasPendingLoad: Boolean, hasAttachedSurface: Boolean): Boolean =
    hasPendingLoad && hasAttachedSurface

internal fun isPlayerNetworkMediaUri(uri: String): Boolean =
    uri.startsWith("http://", ignoreCase = true) ||
        uri.startsWith("https://", ignoreCase = true)

internal fun canRequestPlayerSeekPreview(
    settingsEnabled: Boolean,
    state: PlayerSessionState,
): Boolean {
    val request = state.request ?: return false
    if (
        !settingsEnabled ||
            state.runtimeState !in
                setOf(PlayerRuntimeState.READY, PlayerRuntimeState.ACTIVE) ||
            state.durationSeconds <= 0.0
    ) {
        return false
    }
    // 是否存在目标区间由唯一 demuxer 核对；部分缓存不能被整部完成标志挡住。
    return true
}

@Immutable
internal data class PlayerSeekCompletionPlan(
    val pendingTargetSeconds: Double?,
    val followUpTargetSeconds: Double?,
)

internal fun resolvePlayerSeekCompletionPlan(
    completedCommandTargetSeconds: Double?,
    latestRequestedTargetSeconds: Double?,
): PlayerSeekCompletionPlan {
    val latest = latestRequestedTargetSeconds ?: return PlayerSeekCompletionPlan(null, null)
    val completed = completedCommandTargetSeconds ?: return PlayerSeekCompletionPlan(latest, latest)
    return if (kotlin.math.abs(latest - completed) < PLAYER_SEEK_TARGET_EPSILON_SECONDS) {
        PlayerSeekCompletionPlan(null, null)
    } else {
        PlayerSeekCompletionPlan(latest, latest)
    }
}

internal fun resolvePlayerOpenTransition(
    current: PlayerSessionState,
    request: PlayerMediaRequest,
    presentation: PlayerPresentation,
    settings: PlayerSettings,
): PlayerOpenTransition {
    require(presentation != PlayerPresentation.BROWSER_ONLY) {
        "A media request requires a player presentation"
    }
    if (
        current.request?.requestId == request.requestId &&
            current.request.isVideoListening == request.isVideoListening &&
            current.runtimeState != PlayerRuntimeState.DEAD &&
            current.error == null
    ) {
        return PlayerOpenTransition(
            state = current.copy(presentation = presentation),
            shouldLoad = false,
        )
    }
    return PlayerOpenTransition(
        state =
            PlayerSessionState(
                request = request,
                presentation = presentation,
                paused = presentation == PlayerPresentation.AUDIO_ONLY,
                speed = if (presentation == PlayerPresentation.AUDIO_ONLY) 1.0 else resolveInitialPlayerSpeed(settings),
                loading = true,
                decoderBackend = settings.decoderBackend,
                renderingProfile = settings.renderingProfile,
                anime4KMode = if (presentation == PlayerPresentation.AUDIO_ONLY) Anime4KMode.OFF else resolveInitialAnime4KMode(settings),
                frameInterpolation =
                    if (presentation == PlayerPresentation.AUDIO_ONLY) {
                        settings.frameInterpolation.copy(mode = PlayerFrameInterpolationMode.OFF)
                    } else {
                        resolveInitialFrameInterpolation(settings)
                    },
                videoFitMode = PlayerVideoFitMode.FIT,
                surfaceLease = current.surfaceLease,
                queueIndex = current.queueIndex,
                queueSize = current.queueSize,
                loadGeneration = current.loadGeneration + 1L,
                runtimeGeneration = current.runtimeGeneration,
                runtimeState = current.runtimeState,
                runtimeProcessId = current.runtimeProcessId,
            ),
        shouldLoad = true,
    )
}

private const val PLAYER_SEEK_TARGET_EPSILON_SECONDS = 0.001

internal fun resolveInitialPlayerSpeed(settings: PlayerSettings): Double =
    if (settings.rememberPlaybackSpeed) settings.lastPlaybackSpeed else settings.defaultSpeed

internal fun resolveInitialAnime4KMode(settings: PlayerSettings): Anime4KMode =
    if (settings.rememberAnime4KMode) settings.anime4KMode else Anime4KMode.OFF

internal fun resolveInitialFrameInterpolation(
    settings: PlayerSettings,
): PlayerFrameInterpolationSettings =
    if (settings.rememberFrameInterpolation) {
        settings.frameInterpolation
    } else {
        settings.frameInterpolation.copy(mode = PlayerFrameInterpolationMode.OFF)
    }

internal fun shouldReturnFullscreenPlayerToFloating(
    state: PlayerSessionState,
    settings: PlayerSettings,
): Boolean =
    state.request?.source == PlayerMediaSource.BROWSER_CANDIDATE &&
        settings.fullscreenExitBehavior == PlayerFullscreenExitBehavior.RETURN_TO_FLOATING

/** 主页面退后台不能暂停系统小窗，交接期间也不能被 Activity.onStop 抢先暂停。 */
internal fun shouldPausePlayerOnHostBackground(state: PlayerSessionState, settings: PlayerSettings): Boolean =
    state.hasMedia && state.presentation == PlayerPresentation.FULLSCREEN_PLAYER &&
        state.surfaceLease.transferTarget != PlayerSurfaceRole.FLOATING &&
        settings.backgroundBehavior == PlayerBackgroundBehavior.PAUSE

internal fun isPlayerAtNaturalEnd(
    positionSeconds: Double,
    durationSeconds: Double,
    toleranceSeconds: Double = 0.75,
): Boolean =
    durationSeconds.isFinite() &&
        positionSeconds.isFinite() &&
        durationSeconds > 0.0 &&
        toleranceSeconds >= 0.0 &&
        positionSeconds >= durationSeconds - toleranceSeconds
