package com.kiyori.runtime.tools

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** 挂起工具的统一入口；仅同步调用者需要阻塞桥，流式调用始终属于收集者的 Job。 */
class SuspendToolExecutor(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val validator: ((AITool) -> ToolValidationResult)? = null,
    private val action: suspend (AITool) -> ToolResult,
) : ToolExecutor {
    override fun invoke(tool: AITool): ToolResult {
        // 同步桥跨线程也必须携带原调用上下文，否则 UI Agent 的对话审计身份会丢失。
        val runtimeContext = ToolExecutionManager.currentToolRuntimeContext()
        return runBlocking(dispatcher) {
            ToolExecutionManager.withToolRuntimeContext(runtimeContext) { action(tool) }
        }
    }

    override fun invokeAndStream(tool: AITool): Flow<ToolResult> = flow {
        emit(withContext(dispatcher) { action(tool) })
    }

    override fun validateParameters(tool: AITool): ToolValidationResult =
        validator?.invoke(tool) ?: super.validateParameters(tool)
}
