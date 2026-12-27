package com.kiyori.runtime.api.chat.llmprovider

import java.util.ArrayDeque
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

class SlidingWindowRateLimiter(
    val maxRequestsPerMinute: Int,
    private val windowMs: Long = 60_000L,
    // 使用单调时钟避免 NTP 校时回拨让时间戳停留到未来，导致长时间误判仍在窗口内。
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val timestamps = ArrayDeque<Long>()

    suspend fun tryAcquire(): Long = tryAcquireAt(clockMs)

    suspend fun tryAcquire(nowMs: Long): Long = tryAcquireAt { nowMs }

    private suspend fun tryAcquireAt(now: () -> Long): Long {
        if (maxRequestsPerMinute <= 0) return 0L

        val context = currentCoroutineContext()
        // 时间采样和扣额在同一短临界区内，不在放行与收集之间恢复其他等待者。
        return synchronized(timestamps) {
            val nowMs = now()
            context.ensureActive()
            while (timestamps.isNotEmpty() && nowMs - timestamps.first() >= windowMs) {
                timestamps.removeFirst()
            }

            if (timestamps.size >= maxRequestsPerMinute) {
                val oldest = timestamps.first()
                (windowMs - (nowMs - oldest)).coerceAtLeast(1L)
            } else {
                timestamps.addLast(nowMs)
                0L
            }
        }
    }

    suspend fun acquire() {
        while (true) {
            val retryAfterMs = tryAcquire()
            if (retryAfterMs <= 0L) return
            delay(retryAfterMs)
        }
    }
}
