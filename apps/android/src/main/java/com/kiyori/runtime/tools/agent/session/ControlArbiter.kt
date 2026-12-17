package com.kiyori.runtime.tools.agent.session

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * 单会话控制权仲裁器：
 * - 所有状态切换（暂停、接管、打开/提交/取消补充、交还 AI、停止）严格单调递增 controlEpoch；
 * - 任何携带旧 controlEpoch 的模型提案、动作回执或核验结论均立即作废；
 * - 从人工接管（HUMAN）打开补充输入框后，提交补充仅保存文本并保持 HUMAN，绝不自动抢回控制权。
 */
class ControlArbiter(
    initialState: ControlState = ControlState.AI,
) {
    /** 有序只追加的用户任务修订记录，确保规划被打断或最终核验时始终以最新修订版本为准。 */
    data class TaskRevision(
        val version: Long,
        val text: String,
        val timestampMs: Long = System.currentTimeMillis(),
    )

    private val lock = Any()
    private val epochCounter = AtomicLong(1L)
    private val revisionCounter = AtomicLong(0L)
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<ControlState> = _state.asStateFlow()

    private val _supplementOpen = MutableStateFlow(false)
    val supplementOpen: StateFlow<Boolean> = _supplementOpen.asStateFlow()

    private var stateBeforeSupplement: ControlState = initialState
    private val allRevisionsList = mutableListOf<TaskRevision>()
    private val pendingRevisions = ConcurrentLinkedQueue<TaskRevision>()

    val currentEpoch: Long
        get() = epochCounter.get()

    val currentRevisionVersion: Long
        get() = revisionCounter.get()

    val currentState: ControlState
        get() = _state.value

    fun isEpochCurrent(expectedEpoch: Long): Boolean =
        epochCounter.get() == expectedEpoch && _state.value == ControlState.AI

    /** 复用存活虚拟屏或收到服务端更高撤销代次时，单调同步本地控制代次，防止新任务发送过期代次。 */
    fun syncEpochAtLeast(minEpoch: Long): Long = synchronized(lock) {
        epochCounter.updateAndGet { cur -> maxOf(cur, minEpoch.coerceAtLeast(1L)) }
    }

    fun pause(): Long = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get()
        _supplementOpen.value = false
        _state.value = ControlState.PAUSED
        epochCounter.incrementAndGet()
    }

    fun beginRevoking(): Long = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get()
        _state.value = ControlState.REVOKING
        epochCounter.incrementAndGet()
    }

    fun takeOver(): Long = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get()
        _supplementOpen.value = false
        _state.value = ControlState.HUMAN
        epochCounter.incrementAndGet()
    }

    fun resumeToAi(): Long = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get()
        _supplementOpen.value = false
        _state.value = ControlState.AI
        epochCounter.incrementAndGet()
    }

    fun openSupplement(): Long = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get()
        if (!_supplementOpen.value) {
            stateBeforeSupplement = _state.value
            _supplementOpen.value = true
            if (_state.value == ControlState.AI) {
                _state.value = ControlState.PAUSED
                return epochCounter.incrementAndGet()
            }
        }
        return epochCounter.get()
    }

    /**
     * 提交用户补充指令：
     * - 写入单一有序修订账本，即使后续规划被打断也不丢失；重复文字按递增 version 区分；
     * - 若原本处于 HUMAN（人工接管），仅保存补充文本，绝不自动交还给 AI；
     * - 若原本处于 AI 或允许自动恢复，恢复为 AI 并递增 epoch（触发重新观察）。
     */
    fun submitSupplement(text: String, resumeIfPaused: Boolean = true): Pair<Long, ControlState> = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get() to ControlState.NONE
        val cleaned = text.trim()
        val wasOpen = _supplementOpen.value
        val previous = if (wasOpen) stateBeforeSupplement else _state.value
        _supplementOpen.value = false
        if (cleaned.isNotEmpty()) {
            val rev = TaskRevision(
                version = revisionCounter.incrementAndGet(),
                text = cleaned,
            )
            allRevisionsList.add(rev)
            pendingRevisions.add(rev)
        }
        val nextState = when (previous) {
            ControlState.HUMAN -> ControlState.HUMAN
            ControlState.AI -> ControlState.AI
            ControlState.PAUSED -> if (resumeIfPaused && cleaned.isNotEmpty()) ControlState.AI else ControlState.PAUSED
            ControlState.REVOKING -> ControlState.PAUSED
            ControlState.NONE -> ControlState.NONE
        }
        _state.value = nextState
        val nextEpoch = epochCounter.incrementAndGet()
        nextEpoch to nextState
    }

    fun cancelSupplement(): Pair<Long, ControlState> = synchronized(lock) {
        if (_state.value == ControlState.NONE) return epochCounter.get() to ControlState.NONE
        if (!_supplementOpen.value) return epochCounter.get() to _state.value
        _supplementOpen.value = false
        val restored = when (stateBeforeSupplement) {
            ControlState.AI -> ControlState.AI
            ControlState.HUMAN -> ControlState.HUMAN
            else -> ControlState.PAUSED
        }
        _state.value = restored
        val nextEpoch = epochCounter.incrementAndGet()
        nextEpoch to restored
    }

    fun stop(): Long = synchronized(lock) {
        _supplementOpen.value = false
        _state.value = ControlState.NONE
        epochCounter.incrementAndGet()
    }

    /** 返回截至目前的全部有序修订（只读快照，供规划、风控与最终核验共享）。 */
    fun allRevisions(): List<TaskRevision> = synchronized(lock) {
        allRevisionsList.toList()
    }

    fun drainPendingRevisions(): List<TaskRevision> {
        val out = mutableListOf<TaskRevision>()
        while (true) {
            val next = pendingRevisions.poll() ?: break
            out.add(next)
        }
        return out
    }

    fun drainSupplements(): List<String> = drainPendingRevisions().map { it.text }

    fun hasPendingSupplements(): Boolean = pendingRevisions.isNotEmpty()

    /**
     * 挂起等待直到控制权重新回到 AI（或会话终止为 NONE）。
     * 返回值表示恢复后的最新 controlEpoch；若已终止则返回 null。
     */
    suspend fun awaitAiControl(): Long? {
        val settled = _state.first { it == ControlState.AI || it == ControlState.NONE }
        return if (settled == ControlState.AI) epochCounter.get() else null
    }
}
