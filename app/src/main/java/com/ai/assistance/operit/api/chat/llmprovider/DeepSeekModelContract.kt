package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType

/** 模型 wire 合同与供应商身份分开；匹配别名不授予官方端点的恢复或缓存权限。 */
internal object DeepSeekModelContract {
    fun applies(provider: ApiProviderType, model: String): Boolean {
        if (provider == ApiProviderType.DEEPSEEK) return true
        val name = model.trim().lowercase().substringAfterLast('/')
        return name == "deepseek-chat" || name == "deepseek-reasoner" ||
            Regex("deepseek-(?:v4(?:\\.1)?-)?(?:flash|pro)(?:-\\d{4}(?:-\\d{2}-\\d{2})?)?")
                .matches(name)
    }
}
