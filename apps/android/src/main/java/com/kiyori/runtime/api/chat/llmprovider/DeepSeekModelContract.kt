package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType
import org.json.JSONObject

/** 模型 wire 合同与供应商身份分开；匹配别名不授予官方端点的恢复或缓存权限。 */
internal object DeepSeekModelContract {
    private val currentModel = Regex("deepseek-(?:v4(?:\\.1)?-)?(?:flash|pro)(?:-\\d{4}(?:-\\d{2}-\\d{2})?)?")

    fun applyChatReasoning(request: JSONObject, enabled: Boolean, quality: Int) {
        request.put("thinking", JSONObject().put("type", if (enabled) "enabled" else "disabled"))
        if (enabled) request.put("reasoning_effort", DeepSeekReasoningPolicy.effort(quality))
        // disabled 与启用思考的 effort 同时发送会形成冲突意图；五档 UI 是唯一意图来源，
        // 不能让旧自定义参数保留 medium/xhigh 或覆盖当前开关。
        else request.remove("reasoning_effort")
    }

    /** 2026-09-25 官方 Chat 合同：当前 Flash/Pro 最多输出 384 Ki tokens，包含思考。 */
    fun thinkingOutputLimit(model: String): Int? =
        if (currentModel.matches(model.trim().lowercase().substringAfterLast('/'))) 393_216 else null

    fun applyThinkingOutputLimit(request: JSONObject, model: String, enabled: Boolean, responses: Boolean) {
        if (!enabled) return
        val field = if (responses) "max_output_tokens" else "max_tokens"
        // 用户显式额度优先；未知模型不能仅凭供应商身份套用新模型额度。
        if (request.has(field) || request.has("max_completion_tokens")) return
        thinkingOutputLimit(model)?.let { request.put(field, it) }
    }

    fun applies(provider: ApiProviderType, model: String): Boolean {
        if (provider == ApiProviderType.DEEPSEEK) return true
        val name = model.trim().lowercase().substringAfterLast('/')
        return name == "deepseek-chat" || name == "deepseek-reasoner" ||
            currentModel.matches(name)
    }
}
