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
)

internal enum class MusicRepeatMode { OFF, ONE, ALL, SHUFFLE }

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
        repeat == MusicRepeatMode.SHUFFLE -> if (size == 1) 0 else
            kotlin.random.Random.nextInt(size - 1).let { if (it >= index) it + 1 else it }
        repeat == MusicRepeatMode.ONE -> index
        index + 1 < size -> index + 1
        repeat == MusicRepeatMode.ALL -> 0
        else -> null
    }
