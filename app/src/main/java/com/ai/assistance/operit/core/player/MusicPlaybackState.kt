package com.ai.assistance.operit.core.player

/** 音乐现场由 PlayerSession 唯一持有；视频只暂借运行时，不消费此队列。 */
internal data class MusicPlaybackState(
    val queue: List<PlayerMediaRequest> = emptyList(),
    val index: Int = 0,
    val positionSeconds: Double = 0.0,
    val repeat: MusicRepeatMode = MusicRepeatMode.OFF,
    val volume: Double = 1.0,
    val suspended: Boolean = false,
    val error: String? = null,
    val ended: Boolean = false,
    val resolving: Boolean = false,
    // 本次解析实际使用的请求档位，不随全局偏好变化；进程恢复后重新解析再赋值。
    val requestedQuality: String? = null,
)

internal enum class MusicRepeatMode { OFF, ONE, ALL, SHUFFLE, SINGLE }

internal fun MusicPlaybackState.canPrevious() = queue.isNotEmpty() && queue.getOrNull(index)?.isVideoListening != true && (index > 0 || repeat != MusicRepeatMode.OFF)
internal fun MusicPlaybackState.canNext() = queue.isNotEmpty() && queue.getOrNull(index)?.isVideoListening != true && (index < queue.lastIndex || repeat != MusicRepeatMode.OFF)

internal fun canListenToVideo(state: PlayerSessionState): Boolean = state.hasMedia && !state.loading &&
    state.error == null && state.audioTracks.isNotEmpty() && !state.listeningTransition &&
    state.presentation in setOf(PlayerPresentation.FULLSCREEN_PLAYER, PlayerPresentation.FLOATING_PLAYER) &&
    state.runtimeState == PlayerRuntimeState.ACTIVE

internal fun MusicRepeatMode.next(): MusicRepeatMode = when (this) {
    MusicRepeatMode.OFF -> MusicRepeatMode.ALL
    MusicRepeatMode.ALL -> MusicRepeatMode.SHUFFLE
    MusicRepeatMode.SHUFFLE -> MusicRepeatMode.ONE
    MusicRepeatMode.ONE -> MusicRepeatMode.SINGLE
    MusicRepeatMode.SINGLE -> MusicRepeatMode.OFF
}

/** 解析取消或视频占用后，即使来源字符串相同，也必须重新装载保存的音乐现场。 */
internal fun canResumeMusicRuntime(state: PlayerSessionState, music: MusicPlaybackState): Boolean {
    val current = music.queue.getOrNull(music.index) ?: return false
    return !music.suspended && !music.ended && !music.resolving && music.error == null &&
        state.presentation == PlayerPresentation.AUDIO_ONLY && state.error == null &&
        state.request?.originalSource == current.originalSource &&
        state.request.originalSourceType == current.originalSourceType
}

/** 服务启动异步返回；暂停、关闭或切视频之后，旧请求不得重新取得播放许可。 */
internal class MusicPlaybackRequestGate {
    private var revision = 0L
    var allowed: Boolean = false
        private set

    fun request(): Long = ++revision

    fun invalidate() {
        revision++
        allowed = false
    }

    fun accepts(request: Long): Boolean = request == revision

    fun grant(request: Long): Boolean {
        if (!accepts(request)) return false
        allowed = true
        return true
    }
}

internal fun nextMusicIndex(index: Int, size: Int, repeat: MusicRepeatMode): Int? =
    when {
        size == 0 -> null
        repeat == MusicRepeatMode.SINGLE -> null
        repeat == MusicRepeatMode.SHUFFLE -> if (size == 1) 0 else
            kotlin.random.Random.nextInt(size - 1).let { if (it >= index) it + 1 else it }
        repeat == MusicRepeatMode.ONE -> index
        index + 1 < size -> index + 1
        repeat == MusicRepeatMode.ALL -> 0
        else -> null
    }
