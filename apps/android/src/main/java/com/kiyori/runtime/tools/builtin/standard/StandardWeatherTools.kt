package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.integration.ai.weather.weatherTool

/**
 * 原生统一天气 AI 工具适配器（注册名 `weather_service`）：
 * - 通过装配层委托给唯一状态所有者，与工具箱「天气」及首页胶囊共用缓存、定位、网络代理与和风凭据；
 * - 保持构造与 `execute(AITool)` 契约不变，不让 runtime 工具层直接依赖 feature 实现。
 */
class StandardWeatherTools(context: Context) {
    private val delegate = weatherTool(context)

    suspend fun execute(tool: AITool): ToolResult {
        val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
        val outcome = delegate.execute(raw)
        return ToolResult(
            toolName = tool.name,
            success = outcome.success,
            result = StringResultData(outcome.payload),
            error = outcome.error,
        )
    }
}

/** 兼容现有单测入口，委托给能力层纯实现。 */
internal fun requireWeatherInteger(key: String, raw: Any?, range: IntRange): Int =
    com.kiyori.capability.weather.requireWeatherInteger(key, raw, range)
