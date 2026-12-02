package com.kiyori.runtime.tools

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.services.FloatingChatService
import com.kiyori.platform.util.LocaleUtils
import kotlinx.coroutines.delay

internal class ToolRegistrationContext(val handler: AIToolHandler, val context: Context) {
    // Helper function to wrap UI tool execution with visibility changes
    suspend fun executeUiToolWithVisibility(
        tool: AITool,
        showStatusIndicator: Boolean = true,
        delayMs: Long = 50,
        action: suspend (AITool) -> ToolResult
    ): ToolResult {
        val floatingService = FloatingChatService.getInstance()
        return try {
            floatingService?.setFloatingWindowVisible(false)
            if (showStatusIndicator) {
                floatingService?.setStatusIndicatorVisible(true)
            } else {
                floatingService?.setStatusIndicatorVisible(false)
            }
            delay(delayMs)
            action(tool)
        } finally {
            floatingService?.setFloatingWindowVisible(true)
            floatingService?.setStatusIndicatorVisible(false)
        }
    }

    fun s(resId: Int, vararg args: Any): String = context.getString(resId, *args)

    fun formatEnvInfo(environment: String?): String {
        return if (!environment.isNullOrBlank() && environment != "android") {
            s(R.string.toolreg_env_info, environment)
        } else {
            ""
        }
    }

    fun formatEnvArrowInfo(sourceEnv: String, destEnv: String): String {
        return if (sourceEnv != "android" || destEnv != "android") {
            s(R.string.toolreg_env_arrow_info, sourceEnv, destEnv)
        } else {
            ""
        }
    }

    fun isEnglishLanguage(): Boolean {
        return LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
    }

    fun buildToolErrorResult(tool: AITool, error: String): ToolResult {
        return ToolResult(
            toolName = tool.name,
            success = false,
            result = StringResultData(""),
            error = error
        )
    }

}
