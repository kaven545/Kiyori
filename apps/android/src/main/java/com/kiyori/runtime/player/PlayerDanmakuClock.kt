package com.kiyori.runtime.player

import kotlin.math.abs

/** 快照校准媒体时钟，绘制按帧推进；小幅采样误差渐进消化，seek 与停播立即同步。 */
internal class PlayerDanmakuClock {
    private var samplePosition = Double.NaN
    private var sampleAt = 0L
    private var frameAt = 0L
    private var position = 0.0
    private var wasRunning = false

    fun frame(mediaPosition: Double, nowNanos: Long, running: Boolean, speed: Double, seeking: Boolean = false): Double {
        if (!mediaPosition.isFinite()) return position
        val first = samplePosition.isNaN()
        val elapsed = ((nowNanos - frameAt) / 1e9).coerceIn(0.0, 0.1)
        val sampleChanged = mediaPosition != samplePosition
        val expectedSample = samplePosition + if (wasRunning) ((nowNanos - sampleAt) / 1e9).coerceAtLeast(0.0) * speed else 0.0
        val discontinuity = !first && sampleChanged && mediaPosition > position && abs(mediaPosition - expectedSample) > speed.coerceAtLeast(1.0)
        if (first || mediaPosition != samplePosition || running != wasRunning) {
            samplePosition = mediaPosition
            sampleAt = nowNanos
        }
        val sampleAge = ((nowNanos - sampleAt) / 1e9).coerceAtLeast(0.0)
        val target = samplePosition + if (running) sampleAge.coerceAtMost(1.0) * speed else 0.0
        if (first || seeking || discontinuity) {
            position = mediaPosition
        } else if (running != wasRunning) {
            position = maxOf(position, mediaPosition)
        } else if (running && sampleAge <= 1.0) {
            val advanced = position + if (running && wasRunning) elapsed * speed else 0.0
            // 缓冲/暂停只冻结，不能用迟到快照向后重置；正常播放校准限于 5% 速度变化。
            val correction = if (running && wasRunning) (target - advanced).coerceIn(-elapsed * speed * 0.05, elapsed * speed * 0.05) else 0.0
            position = advanced + correction
        }
        frameAt = nowNanos
        wasRunning = running
        return position.coerceAtLeast(0.0)
    }
}
