package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.platform.ai.KiyoriResponsesCore
import org.json.JSONObject

/** 单个 HTTP 请求持有唯一 usage 快照；累计合并与计数规则均委托共享核心。 */
internal class OpenAIUsageObservation {
    private var snapshot = "{}"

    fun clear() {
        snapshot = "{}"
    }

    fun observe(update: JSONObject?): OpenAIResponsesPayloadAdapter.UsageCounts? {
        update ?: return null
        val result = JSONObject(KiyoriResponsesCore.observeUsage(snapshot, update.toString()))
        val nextSnapshot = result.getString("snapshot")
        val projection = OpenAIResponsesPayloadAdapter.decodeUsageProjection(result)
        // 只有完整 JNI 响应成功解码才替换请求快照；绝不持有备用的 Kotlin 合并规则。
        snapshot = nextSnapshot
        return projection
    }
}
