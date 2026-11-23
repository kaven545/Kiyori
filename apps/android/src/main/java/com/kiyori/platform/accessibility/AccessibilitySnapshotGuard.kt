package com.kiyori.platform.accessibility

/** 主线程持有。引用只在同一次连接、同一页面和有界时间内有效，不跨页面猜测节点。 */
internal class AccessibilitySnapshotGuard(private val clock: () -> Long) {
    private val session = java.util.UUID.randomUUID().toString()
    private var revision = 0L
    private var sequence = 0L
    private var snapshotRevision = -1L
    private var capturedAt = 0L
    private var windowId = -1
    private var token = ""

    fun invalidate() { revision++ }

    fun capture(window: Int): String {
        snapshotRevision = revision
        capturedAt = clock()
        windowId = window
        token = "$session:$revision:${++sequence}"
        return token
    }

    fun isCurrent(candidate: String, window: Int): Boolean =
        candidate.isNotEmpty() && candidate == token && snapshotRevision == revision &&
            window == windowId && clock() - capturedAt in 0..MAX_AGE_MS

    companion object { const val MAX_AGE_MS = 60_000L }
}
