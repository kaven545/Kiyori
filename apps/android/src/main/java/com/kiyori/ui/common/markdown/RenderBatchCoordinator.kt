package com.kiyori.ui.common.markdown

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 合并流式渲染更新，同时保证刷新期间到达的最后一次结构或内容变化不会丢失。
 *
 * 线程安全：支持由后台解析协程（Dispatchers.Default）触发刷新并由协调器统一合并调度。
 */
internal class RenderBatchCoordinator(
    private val scope: CoroutineScope,
    private val intervalMs: Long,
    private val onFlush: () -> Unit,
) {
    private val lock = Any()
    private var requestedRevision = 0L
    private var appliedRevision = 0L
    private var updateJob: Job? = null

    fun requestUpdate() {
        synchronized(lock) {
            requestedRevision++
            if (updateJob?.isActive == true) {
                return
            }

            updateJob =
                scope.launch {
                    try {
                        while (true) {
                            val pending = synchronized(lock) { appliedRevision != requestedRevision }
                            if (!pending) break
                            delay(intervalMs)
                            val revisionToApply = synchronized(lock) { requestedRevision }
                            onFlush()
                            synchronized(lock) {
                                appliedRevision = revisionToApply
                            }
                        }
                    } finally {
                        synchronized(lock) {
                            updateJob = null
                        }
                    }
                }
        }
    }

    fun cancelPending() {
        val jobToCancel =
            synchronized(lock) {
                val job = updateJob
                updateJob = null
                appliedRevision = requestedRevision
                job
            }
        jobToCancel?.cancel()
    }
}
