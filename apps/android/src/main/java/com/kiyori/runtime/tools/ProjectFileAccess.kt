package com.kiyori.runtime.tools

import android.content.Context
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.data.agent.FileApproval
import com.kiyori.data.agent.SourceIssue
import com.kiyori.data.agent.sourceCheck
import kotlinx.coroutines.flow.first

/** 用户主动打开预览或保存，与模型调用工具分离。ASK 只在进入操作时询问。 */
internal fun projectFileAccess(context: Context): FileApproval = { name, path ->
    val permissions = AIToolHandler.getInstance(context.applicationContext).getToolPermissionSystem()
    val level = permissions.observeTaskPermission(name)
    val request = AITool(name, listOf(ToolParameter("path", path), ToolParameter("environment", "android")))
    sourceCheck(level.first() && permissions.checkToolPermission(request), SourceIssue.ACCESS)
    val stillAllowed: suspend () -> Boolean = { level.first() }
    stillAllowed
}
