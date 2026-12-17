package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONObject

internal object DeepSeekWebSearchRequestCompiler {
    fun compile(
        binding: DeepSeekWebSearchBinding,
        request: DeepSeekWebSearchEffectiveRequest,
    ): JSONObject {
        DeepSeekWebSearchPolicy.validateBinding(binding)
        DeepSeekWebSearchPolicy.validateEffectiveRequest(request)
        return JSONObject()
            .put("query", request.query)
            .put("count", request.count)
            .put("need_content", request.needContent)
            .apply {
                request.oriQuestion?.let { question -> put("ori_question", question) }
                request.localization?.let { loc -> put("localization", loc) }
            }
    }
}
