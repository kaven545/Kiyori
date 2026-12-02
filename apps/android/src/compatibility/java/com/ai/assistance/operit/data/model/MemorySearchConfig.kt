package com.ai.assistance.operit.data.model



enum class MemoryScoreMode {
    BALANCED,
    KEYWORD_FIRST,
    SEMANTIC_FIRST
}

enum class MemorySearchSort {
    RELEVANCE,
    RECENT,
    IMPORTANCE,
    ACTIVATION,
    TITLE
}

data class MemorySearchConfig(
    val scoreMode: MemoryScoreMode = MemoryScoreMode.BALANCED,
    val keywordWeight: Float = 10.0f,
    val tagWeight: Float = 0.0f,
    val vectorWeight: Float = 0.0f,
    val edgeWeight: Float = 0.4f,
    val cognitiveWeight: Float = 0.25f,
    val decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
    val prioritizePinned: Boolean = true
) {
    fun normalized(): MemorySearchConfig {
        return copy(
            keywordWeight = keywordWeight.coerceAtLeast(0.0f),
            tagWeight = tagWeight.coerceAtLeast(0.0f),
            vectorWeight = vectorWeight.coerceAtLeast(0.0f),
            edgeWeight = edgeWeight.coerceAtLeast(0.0f),
            cognitiveWeight = cognitiveWeight.coerceIn(0.0f, 2.0f),
            decayHalfLifeDays = decayHalfLifeDays.coerceIn(
                MemoryCognitivePolicy.MIN_DECAY_HALF_LIFE_DAYS,
                MemoryCognitivePolicy.MAX_DECAY_HALF_LIFE_DAYS
            )
        )
    }
}
