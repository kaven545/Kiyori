package com.kiyori.runtime.api.chat.llmprovider

import java.util.ArrayDeque
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SlidingWindowRateLimiter(
    val maxRequestsPerMinute: Int,
    private val windowMs: Long = 60_000L,
    // 使用单调时钟避免 NTP 校时回拨让时间戳停留到未来，导致长时间误判仍在窗口内。
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutex = Mutex()
    private val timestamps = ArrayDeque<Long>()

    suspend fun tryAcquire(nowMs: Long = clockMs()): Long {
        if (maxRequestsPerMinute <= 0) return 0L

        return mutex.withLock {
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
            if (retryAfterMs <= 0L) {
                return
            }
            delay(retryAfterMs)
        }
    }
}
