package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONObject

/** 单个 HTTP 请求的 usage 累计快照；字段是累计值，不能把流式观测相加。 */
internal class OpenAIUsageObservation {
    private var usage = JSONObject()

    fun clear() {
        usage = JSONObject()
    }

    fun observe(update: JSONObject?): OpenAIResponsesPayloadAdapter.UsageCounts? {
        update ?: return null
        for (key in COUNTS) {
            if (ProviderUsageNumbers.present(update, key)) usage.put(key, update.get(key))
        }
        for (key in DETAILS) {
            val incoming = update.optJSONObject(key) ?: continue
            val merged = usage.optJSONObject(key) ?: JSONObject()
            for (metric in listOf("cached_tokens", "cache_write_tokens", "reasoning_tokens")) {
                if (ProviderUsageNumbers.present(incoming, metric)) merged.put(metric, incoming.get(metric))
            }
            usage.put(key, merged)
        }
        // null/缺失不清空已经报告的数据；异常的非 null 值覆盖旧值并进入解析异常态，
        // 不能保留旧命中数冒充本次新快照。clear 必须发生在每次请求开始时。
        return OpenAIResponsesPayloadAdapter.parseUsageCounts(usage)
    }

    private companion object {
        val COUNTS = listOf("prompt_tokens", "input_tokens", "completion_tokens", "output_tokens",
            "prompt_cache_hit_tokens", "prompt_cache_miss_tokens", "cached_tokens")
        val DETAILS = listOf("prompt_tokens_details", "input_tokens_details",
            "completion_tokens_details", "output_tokens_details")
    }
}
