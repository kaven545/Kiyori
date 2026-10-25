package com.kiyori.data.anima

import kotlin.math.PI

internal data class AnimaGenerationRequest(
    val prompt: String,
    val seed: Long,
    val steps: Int,
    val cpuThreads: Int = 4,
    val modelId: String = AnimaModelCatalog.turbo512.id,
    val cacheEnabled: Boolean = true,
) {
    fun validate() {
        require(prompt.isNotBlank() && prompt.toByteArray(Charsets.UTF_8).size <= 16 * 1024 && '\u0000' !in prompt) { "ANIMA_PROMPT_INVALID" }
        require(steps == 8 || steps == 12) { "ANIMA_STEPS_INVALID" }
        require(cpuThreads in 1..8 && AnimaModelCatalog.entries.any { it.id == modelId }) { "ANIMA_REQUEST_INVALID" }
    }

    fun validateForGeneration() {
        validate()
        // 历史作品和预设仍能读取旧身份，但已证实有输出边界问题的 r1 不再启动昂贵计算。
        require(AnimaModelCatalog.entries.single { it.id == modelId }.generationSupported) { "ANIMA_MODEL_GRAPH_REVISION_REQUIRED" }
    }
}

/** 自有 seed 合同：SplitMix64 + Box–Muller。相同 seed 可重现，不声称与 PyTorch seed 等价。 */
internal object AnimaNoise {
    fun create(seed: Long): FloatArray {
        var state = seed.toULong()
        fun uniform(): Double {
            state += 0x9e3779b97f4a7c15uL
            var value = state
            value = (value xor (value shr 30)) * 0xbf58476d1ce4e5b9uL
            value = (value xor (value shr 27)) * 0x94d049bb133111ebuL
            value = value xor (value shr 31)
            // 52 位加半格仍能被 Double 精确表示，最大值不会舍入成 1。
            return ((value shr 12).toDouble() + 0.5) / 4503599627370496.0
        }
        val noise = FloatArray(16 * 64 * 64)
        for (index in noise.indices step 2) {
            val radius = StrictMath.sqrt(-2.0 * StrictMath.log(uniform()))
            val angle = 2.0 * PI * uniform()
            noise[index] = (radius * StrictMath.cos(angle)).toFloat()
            noise[index + 1] = (radius * StrictMath.sin(angle)).toFloat()
        }
        return noise
    }
}
