package com.kiyori.feature.toolbox.screens.processlimit

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class ProcessLimitViewModel(
    private val execute: suspend (String) -> AndroidShellExecutor.CommandResult = AndroidShellExecutor::executeShellCommand,
) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var history by mutableStateOf<List<ProcessLimitRecord>>(emptyList())
        private set

    init { refresh() }

    fun refresh() = submit(null)
    fun executeAction(action: ProcessLimitAction) = submit(action)
    fun clearHistory() { if (!busy) history = emptyList() }

    private fun submit(action: ProcessLimitAction?) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                if (action != null) {
                    val commands = when (action) {
                        ProcessLimitAction.REMOVE -> listOf("device_config put activity_manager max_phantom_processes 2147483647", "device_config set_sync_disabled_for_tests persistent")
                        ProcessLimitAction.RESTORE -> listOf("device_config delete activity_manager max_phantom_processes", "device_config set_sync_disabled_for_tests none")
                    }
                    val first = execute(commands[0])
                    // 第一步失败不能继续改变系统同步策略；第二步失败也不能伪装为全部成功。
                    val second = if (first.success) execute(commands[1]) else null
                    val success = first.success && second?.success == true
                    val result = AndroidShellExecutor.CommandResult(success,
                        listOfNotNull(first.stdout, second?.stdout).filter(String::isNotBlank).joinToString("\n"),
                        listOfNotNull(first.stderr, second?.stderr).filter(String::isNotBlank).joinToString("\n"),
                        if (success) 0 else if (!first.success) first.exitCode else second?.exitCode ?: 1)
                    history = (listOf(ProcessLimitRecord(action, result)) + history).take(50)
                    if (!success) error = result.stderr.ifBlank { "操作未全部成功，请检查工具权限并重新读取系统状态。" }
                }
                // 成功和部分失败都重新读取实际状态，不用按钮意图代替系统事实。
                val current = execute("device_config get activity_manager max_phantom_processes")
                status = if (current.success) current.stdout.trim().takeIf(String::isNotEmpty) else null
                if (!current.success) error = listOfNotNull(error, current.stderr.ifBlank { "无法读取系统状态。" }).joinToString("\n")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { status = null; error = failure.message ?: failure.javaClass.simpleName }
            finally { busy = false }
        }.invokeOnCompletion { busy = false }
    }
}
