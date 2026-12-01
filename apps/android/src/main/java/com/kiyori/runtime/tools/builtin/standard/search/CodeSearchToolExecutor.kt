package com.kiyori.runtime.tools.builtin.standard.search

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.ToolExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal class CodeSearchToolExecutor(
    private val search: suspend (AITool) -> ToolResult
) : ToolExecutor {
    override fun invoke(tool: AITool): ToolResult = runBlocking(Dispatchers.IO) { search(tool) }

    // 聊天与脚本的流式调用必须让扫描成为调用 Job 的子任务，取消才能到达 JNI。
    override fun invokeAndStream(tool: AITool) = flow {
        emit(withContext(Dispatchers.IO) { search(tool) })
    }
}
