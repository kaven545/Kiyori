package com.kiyori.feature.toolbox.screens.ffmpegtoolbox

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 只持有表单与单次任务，真实执行继续委托原 AIToolHandler/FFmpeg owner。 */
internal class FFmpegWorkbenchViewModel(private val execute: suspend (AITool) -> ToolResult) : ViewModel() {
    var command by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    var result by mutableStateOf<ToolResult?>(null)
        private set

    fun runCommand() {
        if (command.isBlank()) return
        submit(AITool("ffmpeg_execute", listOf(ToolParameter("command", command.trim()))))
    }

    fun inspectRuntime() = submit(AITool("ffmpeg_info", emptyList()))

    private fun submit(tool: AITool) {
        // 调度前占位，两个入口不能并发启动或读取随后变动的草稿。
        if (busy) return
        busy = true
        result = null
        viewModelScope.launch {
            try {
                result = execute(tool)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                result = ToolResult(tool.name, false, StringResultData(""), error.message ?: error.javaClass.simpleName)
            } finally {
                busy = false
            }
        }.invokeOnCompletion { busy = false }
    }
}
