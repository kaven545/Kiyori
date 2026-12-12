package com.kiyori.runtime.chat

import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一次明确的任务运行。只收紧当前回合的工具上限，不持有或授予任何工具权限。 */
class AgentTaskRun internal constructor(
    val id: String,
    private val limit: Int,
    private val projectSection: String = "",
    private val bind: suspend (ChatTurnSubmissionReceipt, Long) -> Unit,
) {
    enum class Stop { USER, PERMISSION, BUDGET, CONTEXT, TOOL_ERROR }
    data class Progress(val calls: Int = 0, val checkingPermission: Boolean = false, val stop: Stop? = null)
    private val mutableProgress = MutableStateFlow(Progress())
    val progress = mutableProgress.asStateFlow()
    private var owner: ChatTurnSubmissionReceipt? = null
    private val executions = mutableListOf<String>()
    private val operations = mutableSetOf<String>()

    // submit 可以先返回，也可以在回合已经结束后才返回。两个入口只能认领同一个原始回执。
    @Synchronized
    internal fun attach(receipt: ChatTurnSubmissionReceipt) {
        check(owner == null || owner === receipt)
        owner = receipt
    }

    @Synchronized
    internal fun registeredExecution(id: String) {
        check(id !in executions)
        executions.add(id)
    }

    @Synchronized
    internal fun registeredOperation(id: String) {
        operations.add(id)
    }

    @Synchronized
    internal fun ledgerReferences() = executions.toList() to operations.sorted()

    init { require(limit in 1..64) }

    internal fun projectInput(input: String): String =
        if (projectSection.isEmpty()) input else "$projectSection\n\n$input"

    suspend fun beforeProvider(receipt: ChatTurnSubmissionReceipt, timestamp: Long) {
        attach(receipt)
        check(progress.value.stop == null)
        // 先落盘执行身份。失败或取消时绝不能把没有检查点的请求交给供应商。
        bind(receipt, timestamp)
        check(progress.value.stop == null)
    }

    @Synchronized
    fun stop(reason: Stop) {
        val current = progress.value
        mutableProgress.value = current.copy(checkingPermission = false, stop = current.stop ?: reason)
    }

    @Synchronized
    fun checkingPermission(checking: Boolean) {
        val current = progress.value
        if (current.stop == null) mutableProgress.value = current.copy(checkingPermission = checking)
    }

    @Synchronized
    fun admitTool(): Boolean {
        val current = progress.value
        if (current.stop != null) return false
        if (current.calls >= limit) {
            stop(Stop.BUDGET)
            return false
        }
        mutableProgress.value = current.copy(calls = current.calls + 1)
        return true
    }
}
