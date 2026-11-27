package com.ai.assistance.operit.core.player.runtime

import android.os.Parcelable
import com.ai.assistance.operit.core.player.PlayerAudioOptions
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import com.ai.assistance.operit.core.player.PlayerSubtitleStyle
import com.ai.assistance.operit.core.player.PlayerVideoColorSettings
import com.kiyori.runtime.player.PlayerChapter
import com.kiyori.runtime.player.PlayerDecoderBackend
import com.kiyori.runtime.player.PlayerNetworkCachePolicy
import com.kiyori.runtime.player.PlayerRenderingProfile
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerTrack
import com.kiyori.runtime.player.PlayerVideoFitMode
import com.kiyori.runtime.player.isSupportedPlayerSpeed
import java.io.File
import kotlinx.parcelize.Parcelize

@Parcelize
internal data class PlayerRuntimeConfig(
    val decoderBackendId: String,
    val renderingProfileId: String,
    val gpuNextEnabled: Boolean,
    val vulkanEnabled: Boolean,
    val preciseSeeking: Boolean,
    val networkCachePolicyId: String,
    val subtitleScale: Double,
    val volumeBoostEnabled: Boolean,
    val shaderFiles: List<String>,
    val subtitleStyle: PlayerSubtitleStyle = PlayerSubtitleStyle(),
    val audioOptions: PlayerAudioOptions = PlayerAudioOptions(),
    val videoColor: PlayerVideoColorSettings = PlayerVideoColorSettings(),
    val frameInterpolation: PlayerFrameInterpolationSettings = PlayerFrameInterpolationSettings(),
) : Parcelable {
    init {
        PlayerDecoderBackend.fromPersistedId(decoderBackendId)
        PlayerRenderingProfile.fromPersistedId(renderingProfileId)
        PlayerNetworkCachePolicy.fromPersistedId(networkCachePolicyId)
        require(subtitleScale.isFinite() && subtitleScale > 0.0) {
            "Player runtime subtitle scale is invalid"
        }
        require(shaderFiles.all { path -> path.isNotBlank() && File(path).isAbsolute }) {
            "Player runtime shader path must be absolute"
        }
    }
}

internal enum class PlayerRuntimeMediaTransport(
    val persistedId: String,
) {
    DIRECT("direct"),
    MAIN_PROCESS_PROXY_BRIDGE("main_process_proxy_bridge"),
    LOCAL_DESCRIPTOR("local_descriptor"),
    ;

    companion object {
        fun fromPersistedId(value: String): PlayerRuntimeMediaTransport =
            entries.singleOrNull { it.persistedId == value }
                ?: error("Unknown player media transport: $value")
    }
}

@Parcelize
internal data class PlayerRuntimeLoadRequest(
    val requestId: String,
    val uri: String,
    val headers: Map<String, String>,
    val config: PlayerRuntimeConfig,
    val initialSpeed: Double,
    val transportId: String = PlayerRuntimeMediaTransport.DIRECT.persistedId,
    val audioOnly: Boolean = false,
    val initialPaused: Boolean = false,
    val initialPositionSeconds: Double = 0.0,
    val initialVolume: Double = 1.0,
    val externalAudioTarget: String? = null,
) : Parcelable {
    init {
        require(requestId.isNotBlank()) { "Player runtime request ID is blank" }
        require(uri.isNotBlank()) { "Player runtime URI is blank" }
        require(externalAudioTarget == null || externalAudioTarget.startsWith("https://") || externalAudioTarget.startsWith("http://"))
        require(initialPositionSeconds.isFinite() && initialPositionSeconds >= 0.0)
        require(initialVolume.isFinite() && initialVolume in 0.0..1.0)
        PlayerRuntimeMediaTransport.fromPersistedId(transportId)
        require(isSupportedPlayerSpeed(initialSpeed)) {
            "Player runtime initial speed is invalid"
        }
        require(
            headers.all { (name, value) ->
                name.isNotBlank() &&
                    ':' !in name &&
                    '\r' !in name &&
                    '\n' !in name &&
                    '\r' !in value &&
                    '\n' !in value
            },
        ) {
            "Player runtime headers are invalid"
        }
    }
}

@Parcelize
internal data class PlayerRuntimePlaybackSnapshot(
    val positionSeconds: Double?,
    val durationSeconds: Double?,
    val paused: Boolean?,
    val buffering: Boolean?,
    val speed: Double?,
    val networkSpeedBytesPerSecond: Long,
    val bufferedPositionSeconds: Double? = null,
    val fullVideoCacheActive: Boolean = false,
    val fullVideoCacheComplete: Boolean = false,
    val fullVideoCacheStartSeconds: Double? = null,
    val fullVideoCacheEndSeconds: Double? = null,
    val fullVideoCachePhase: String = PlayerFullVideoCachePhase.DISABLED.name,
    val fullVideoCacheReason: String? = null,
    val fullVideoCacheStateEvidence: String =
        PlayerFullVideoCacheStateEvidence.NOT_APPLICABLE.name,
    val fullVideoCacheFileBytes: Long = 0L,
    val fullVideoCacheExpectedBytes: Long? = null,
    val loadCommandId: Long = 0L,
    val subtitleText: String = "",
    val frameInterpolationTelemetry: PlayerFrameInterpolationTelemetry =
        PlayerFrameInterpolationTelemetry(),
) : Parcelable

@Parcelize
internal data class PlayerRuntimeTrack(
    val id: Int,
    val title: String,
    val language: String?,
    val selected: Boolean,
    val external: Boolean = false,
    val codec: String? = null,
) : Parcelable

@Parcelize
internal data class PlayerRuntimeTrackSnapshot(
    val audioTracks: List<PlayerRuntimeTrack>,
    val subtitleTracks: List<PlayerRuntimeTrack>,
    val chapters: List<PlayerRuntimeChapter>,
    val fileFormat: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoTrackCount: Int = 0,
    val activeHardwareDecoder: String? = null,
    val videoPixelFormat: String? = null,
    val videoCodecProfile: String? = null,
    val videoAspectRatio: Double = 0.0,
) : Parcelable

@Parcelize
internal data class PlayerRuntimeMediaIdentitySnapshot(
    val fileFormat: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoTrackCount: Int = 0,
    val activeHardwareDecoder: String? = null,
    val videoPixelFormat: String? = null,
    val videoCodecProfile: String? = null,
    val videoAspectRatio: Double = 0.0,
) : Parcelable

@Parcelize
internal data class PlayerRuntimeChapter(
    val title: String,
    val startSeconds: Double,
) : Parcelable {
    init {
        require(title.isNotBlank()) { "Player runtime chapter title is blank" }
        require(startSeconds.isFinite() && startSeconds >= 0.0) {
            "Player runtime chapter start time is invalid"
        }
    }
}

internal fun PlayerSettings.toRuntimeConfig(
    shaderFiles: List<String>,
    frameInterpolationOverride: PlayerFrameInterpolationSettings = frameInterpolation,
): PlayerRuntimeConfig =
    PlayerRuntimeConfig(
        decoderBackendId = decoderBackend.persistedId,
        renderingProfileId = renderingProfile.persistedId,
        gpuNextEnabled = gpuNextEnabled,
        vulkanEnabled = vulkanEnabled,
        preciseSeeking = preciseSeeking,
        networkCachePolicyId = networkCachePolicy.persistedId,
        subtitleScale = subtitleScale,
        volumeBoostEnabled = volumeBoostEnabled,
        shaderFiles = shaderFiles.toList(),
        subtitleStyle = subtitleStyle,
        audioOptions = audioOptions,
        videoColor = videoColor,
        frameInterpolation = frameInterpolationOverride,
    )

internal fun PlayerRuntimeConfig.toPlayerSettings(): PlayerSettings =
    PlayerSettings(
        decoderBackend = PlayerDecoderBackend.fromPersistedId(decoderBackendId),
        renderingProfile = PlayerRenderingProfile.fromPersistedId(renderingProfileId),
        gpuNextEnabled = gpuNextEnabled,
        vulkanEnabled = vulkanEnabled,
        preciseSeeking = preciseSeeking,
        networkCachePolicy = PlayerNetworkCachePolicy.fromPersistedId(networkCachePolicyId),
        subtitleScale = subtitleScale,
        volumeBoostEnabled = volumeBoostEnabled,
        subtitleStyle = subtitleStyle,
        audioOptions = audioOptions,
        videoColor = videoColor,
        frameInterpolation = frameInterpolation,
    )

internal fun PlayerTrack.toRuntimeTrack(): PlayerRuntimeTrack =
    PlayerRuntimeTrack(
        id = id,
        title = title,
        language = language,
        selected = selected,
        external = external,
        codec = codec,
    )

internal fun PlayerRuntimeTrack.toPlayerTrack(): PlayerTrack =
    PlayerTrack(
        id = id,
        title = title,
        language = language,
        selected = selected,
        external = external,
        codec = codec,
    )

internal fun PlayerChapter.toRuntimeChapter(): PlayerRuntimeChapter =
    PlayerRuntimeChapter(title = title, startSeconds = startSeconds)

internal fun PlayerRuntimeChapter.toPlayerChapter(): PlayerChapter =
    PlayerChapter(title = title, startSeconds = startSeconds)

internal fun PlayerVideoFitMode.toRuntimeId(): String = name

internal fun playerVideoFitModeFromRuntimeId(value: String): PlayerVideoFitMode =
    requireNotNull(PlayerVideoFitMode.entries.singleOrNull { mode -> mode.name == value }) {
        "Unsupported player video fit mode: $value"
    }
