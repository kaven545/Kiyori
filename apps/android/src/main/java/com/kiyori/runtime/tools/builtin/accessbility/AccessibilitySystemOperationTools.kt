package com.kiyori.runtime.tools.builtin.accessbility

import android.content.Context
import com.kiyori.runtime.tools.builtin.standard.StandardSystemOperationTools
import com.kiyori.data.repository.UIHierarchyManager
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.core.tools.AppOperationData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.services.FloatingChatService
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode

/** 无障碍级别的系统操作工具，继承标准版本 */
open class AccessibilitySystemOperationTools(private val context: Context) :
        StandardSystemOperationTools(context) {
    override suspend fun startApp(tool: AITool): ToolResult {
        val target = tool.parameters.firstOrNull { it.name == "package_name" }?.value.orEmpty()
        val explicitActivity = tool.parameters.firstOrNull { it.name == "activity" }?.value.orEmpty()
        val launchMode = try {
            PhoneAgentLaunchMode.parse(tool.parameters.firstOrNull { it.name == "launch_mode" }?.value, hasTargetApp = true)
        } catch (e: IllegalArgumentException) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = e.message)
        }
        if (!UIHierarchyManager.isAccessibilityServiceEnabled(context)) return ToolResult(
            toolName = tool.name, success = false, result = StringResultData(""),
            error = "Selected ACCESSIBILITY executor is not ready; enable/reconnect the Kiyori service and disable the legacy service before launching a target for observation.",
        )
        // resume 模式且未指定具体 Activity 时，若目标应用已处于前台则保持当前页面不动，避免重复发送启动 Intent。
        if (launchMode == PhoneAgentLaunchMode.RESUME && explicitActivity.isBlank() && target.isNotBlank()) {
            val alreadyForeground = UIHierarchyManager.observe(context)?.packageName == target
            if (alreadyForeground) {
                return ToolResult(
                    toolName = tool.name,
                    success = true,
                    result = AppOperationData(
                        operationType = "resume",
                        packageName = target,
                        success = true,
                        details = "Target app is already foreground; keeping current page",
                    ),
                    error = "",
                )
            }
        }
        val floating = FloatingChatService.getInstance()
        floating?.setFloatingWindowVisible(false)
        return try {
            val launched = super.startApp(tool)
            if (!launched.success) return launched
            val observed = UIHierarchyManager.awaitPackage(context, target)
            if (observed == target) launched else ToolResult(
                toolName = tool.name, success = false, result = StringResultData(""),
                error = "Launch request accepted but target window was not observed: target=$target, observed=${observed ?: "none"}. Android may have blocked the background launch; no UI input was executed.",
            )
        } finally { floating?.setFloatingWindowVisible(true) }
    }
}
