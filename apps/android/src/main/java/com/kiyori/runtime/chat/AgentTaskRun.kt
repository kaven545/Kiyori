package com.kiyori.runtime.chat

import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ToolPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一次明确的任务运行。只收紧当前回合的工具上限，不持有或授予任何工具权限。 */
class AgentTaskRun internal constructor(
    val id: String,
    private val limit: Int,
    private val projectSection: String = "",
    internal val bounds: Bounds? = null,
    private val bind: suspend (ChatTurnSubmissionReceipt, Long) -> Unit,
) {
    internal class Bounds(
        val expression: String?,
        val model: ModelConfigData?,
        val roleId: String?,
        val index: Int?,
        val check: suspend () -> Boolean,
        val current: () -> Boolean,
        val isolatedInput: String? = null,
        val beforePost: (suspend () -> Unit)? = null,
    )
    internal val isolatedInput get() = bounds?.isolatedInput
    @Volatile internal var wireSha: String? = null
        private set

    internal suspend fun verifyComparisonPost(body: String, hash: String, modelName: String, cacheKey: String?) {
        val expected = isolatedInput ?: return
        val policy = checkNotNull(bounds)
        check(policy.model?.modelName == modelName)
        check(com.kiyori.data.agent.sha256Of(body.toByteArray()) == hash)
        com.kiyori.data.agent.EvidenceProtocol.verifyBody(body, expected, modelName, cacheKey)
        checkNotNull(policy.beforePost).invoke()
        verifyBoundary()
        synchronized(this) {
            check(wireSha == null && executions.isEmpty())
            wireSha = hash
        }
    }

    enum class Stop { USER, PERMISSION, BUDGET, CONTEXT, TOOL_ERROR, TIMEOUT, CHANGED, SCOPE }
    internal val autonomous get() = bounds != null
    @Volatile private var calculationOffered = false

    internal fun discoverTaskTools(english: Boolean, fullExposure: Boolean, allowed: (String) -> Boolean): List<ToolPrompt> {
        if (!fullExposure || bounds?.expression == null || progress.value.calls != 0 || !allowed("calculate")) {
            return emptyList()
        }
        return listOf(com.kiyori.runtime.config.SystemToolPrompts.taskCalculator(english))
    }

    internal fun restrictTools(tools: List<ToolPrompt>?): List<ToolPrompt>? {
        if (bounds == null) return tools
        val offered = tools?.filter { it.name == "calculate" && bounds.expression != null && progress.value.calls == 0 }
        calculationOffered = !offered.isNullOrEmpty()
        return offered
    }

    @Synchronized
    internal fun ownsExecution(id: String) = bounds == null || executions.singleOrNull() == id

    internal fun permits(tool: AITool): Boolean {
        val policy = bounds ?: return true
        val parameter = tool.parameters.singleOrNull()
        return calculationOffered && policy.expression != null && tool.name == "calculate" &&
            parameter?.name == "expression" && parameter.value == policy.expression
    }

    internal suspend fun verifyBoundary(model: ModelConfigData? = null, hop: Int? = null) {
        val policy = bounds ?: return
        if (isolatedInput != null && hop != null && hop != 0) stop(Stop.SCOPE)
        if (hop != null && hop !in 0..1) stop(Stop.BUDGET)
        if (hop == 0 && policy.expression != null && !calculationOffered) stop(Stop.SCOPE)
        if (model != null && model != policy.model) stop(Stop.CHANGED)
        if (progress.value.stop == null && (!policy.check() || !policy.current())) stop(Stop.CHANGED)
        check(progress.value.stop == null)
    }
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

    init { require(limit in 1..64 || (limit == 0 && autonomous && bounds?.expression == null)) }

    internal fun projectInput(input: String): String =
        if (projectSection.isEmpty()) input else "$projectSection\n\n$input"

    suspend fun beforeProvider(receipt: ChatTurnSubmissionReceipt, timestamp: Long) {
        attach(receipt)
        verifyBoundary()
        check(progress.value.stop == null)
        // 先落盘执行身份。失败或取消时绝不能把没有检查点的请求交给供应商。
        bind(receipt, timestamp)
        verifyBoundary()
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
        if (bounds?.current?.invoke() == false) stop(Stop.CHANGED)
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
