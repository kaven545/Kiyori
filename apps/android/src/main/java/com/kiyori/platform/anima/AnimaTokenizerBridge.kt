package com.kiyori.platform.anima

import org.json.JSONObject

internal data class AnimaTokens(
    val qwenIds: List<Int>,
    val t5Ids: List<Int>,
    val t5Weights: List<Float>,
)

/** 仅适配共享文本算法。调用方须持有模型 lease，并先核对这两份 JSON 的包摘要。 */
internal object AnimaTokenizerBridge {
    init {
        System.loadLibrary("kiyori_runtime_jni")
    }

    fun encode(qwenJson: String, t5Json: String, prompt: String): AnimaTokens {
        val value = JSONObject(nativeTokenize(qwenJson, t5Json, prompt))
        val qwen = value.getJSONArray("qwenIds")
        val t5 = value.getJSONArray("t5Ids")
        val weights = value.getJSONArray("t5Weights")
        require(qwen.length() in 1..512 && t5.length() in 1..512 && weights.length() == t5.length()) {
            "ANIMA_TOKENIZER_BOUNDARY_MISMATCH"
        }
        return AnimaTokens(
            qwenIds = List(qwen.length()) { qwen.getInt(it).also { id -> require(id in 0 until 151936 && id != 151643) } },
            t5Ids = List(t5.length()) { t5.getInt(it).also { id -> require(id in 0 until 32128) } },
            t5Weights = List(weights.length()) { weights.getDouble(it).toFloat().also { weight -> require(weight.isFinite()) } },
        )
    }

    @JvmStatic
    private external fun nativeTokenize(qwenJson: String, t5Json: String, prompt: String): String
}
