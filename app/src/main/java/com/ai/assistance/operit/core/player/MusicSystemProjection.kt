package com.ai.assistance.operit.core.player

internal enum class MusicSystemStatus { INACTIVE, CONNECTING, BUFFERING, PLAYING, PAUSED, ERROR }

internal data class MusicSystemControls(
    val canPlay: Boolean = false,
    val canPause: Boolean = false,
    val canSeek: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
)

internal data class MusicSystemMetadata(val title: String, val artist: String, val durationMillis: Long)

/** 不含进度，系统通知只在文字或按钮发生变化时重建。 */
internal data class MusicNotificationContent(
    val title: String, val subtitle: String, val controls: MusicSystemControls,
)

internal data class MusicSystemProjection(
    val active: Boolean,
    val ownsRuntime: Boolean,
    val status: MusicSystemStatus,
    val positionMillis: Long,
    val speed: Float,
    val error: String?,
    val metadata: MusicSystemMetadata,
    val notification: MusicNotificationContent,
    val needsWakeLock: Boolean,
) {
    val controls: MusicSystemControls get() = notification.controls
}

/** 系统媒体 UI 只消费唯一播放 owner；旧曲运行时不能覆盖新曲的解析状态和标题。 */
internal fun projectMusicSystem(state: PlayerSessionState, music: MusicPlaybackState): MusicSystemProjection {
    val current = music.queue.getOrNull(music.index)
    val request = state.request
    val active = current != null && state.presentation == PlayerPresentation.AUDIO_ONLY &&
        state.runtimeState != PlayerRuntimeState.CLOSING && state.hasMedia
    val owns = active && !music.resolving && !music.suspended && request?.originalSource == current.originalSource &&
        request.originalSourceType == current.originalSourceType
    val failure = music.error ?: state.error.takeIf { owns }
    val status = when {
        !active -> MusicSystemStatus.INACTIVE
        failure != null -> MusicSystemStatus.ERROR
        music.resolving -> MusicSystemStatus.CONNECTING
        !owns || music.suspended || music.ended || state.paused -> MusicSystemStatus.PAUSED
        state.loading || state.buffering -> MusicSystemStatus.BUFFERING
        else -> MusicSystemStatus.PLAYING
    }
    val controls = MusicSystemControls(
        canPlay = active && status in setOf(MusicSystemStatus.PAUSED, MusicSystemStatus.ERROR),
        canPause = active && status in setOf(MusicSystemStatus.CONNECTING, MusicSystemStatus.BUFFERING, MusicSystemStatus.PLAYING),
        canSeek = owns && failure == null && !music.ended && state.durationSeconds > 0 && !state.loading,
        canPrevious = active && (music.index > 0 || music.repeat != MusicRepeatMode.OFF),
        canNext = active && (music.index < music.queue.lastIndex || music.repeat != MusicRepeatMode.OFF),
    )
    val title = current?.title.orEmpty().ifBlank { "Kiyori 音乐" }
    val artist = current?.artist.orEmpty()
    val subtitle = failure ?: when (status) {
        MusicSystemStatus.CONNECTING -> "正在解析音源…"
        MusicSystemStatus.BUFFERING -> "正在缓冲…"
        else -> artist.ifBlank { "音乐播放" }
    }
    val position = (if (owns) state.positionSeconds else music.positionSeconds).coerceAtLeast(0.0)
    return MusicSystemProjection(active, owns, status, (position * 1000).toLong(),
        if (status == MusicSystemStatus.PLAYING) state.speed.toFloat() else 0f,
        failure, MusicSystemMetadata(title, artist, if (owns) (state.durationSeconds.coerceAtLeast(0.0) * 1000).toLong() else 0),
        MusicNotificationContent(title, subtitle, controls),
        needsWakeLock = status in setOf(MusicSystemStatus.CONNECTING, MusicSystemStatus.BUFFERING, MusicSystemStatus.PLAYING))
}
