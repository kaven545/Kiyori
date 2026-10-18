package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.platform.ai.KiyoriResponsesCore
import org.json.JSONArray
import org.json.JSONObject

internal data class OpenAIResponsesToolSearchCompilation(
    val tools: JSONArray,
    val deferredFunctionCount: Int,
    val toolSearchAdded: Boolean,
)

/** 能力仍来自原模型 owner；共享核心只编译工具发现 wire 字段，不批准或执行工具。 */
internal object OpenAIResponsesToolSearchCompiler {
    fun compile(sourceTools: JSONArray, enabled: Boolean): OpenAIResponsesToolSearchCompilation {
        val result = JSONObject(KiyoriResponsesCore.compileToolDiscovery(sourceTools.toString(), enabled))
        return OpenAIResponsesToolSearchCompilation(
            tools = result.getJSONArray("tools"),
            deferredFunctionCount = result.getInt("deferredFunctionCount"),
            toolSearchAdded = result.getBoolean("toolSearchAdded"),
        )
    }
}
