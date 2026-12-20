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
    /** Graph expansion and cognitive reranking cannot produce candidates on their own. */
    fun hasCandidateSource(cloudReady: Boolean): Boolean =
        keywordWeight > 0f || tagWeight > 0f || (cloudReady && vectorWeight > 0f)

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

/**
 * Presets are ordinary values. Persisting a separate preset ID would get out of sync with manual edits.
 * The semantic channel uses cosine similarity, whereas lexical scores start from reciprocal rank.
 */
enum class MemorySearchPreset(val config: MemorySearchConfig) {
    EVERYDAY(MemorySearchConfig()),
    PRECISE(
        MemorySearchConfig(
            scoreMode = MemoryScoreMode.KEYWORD_FIRST,
            keywordWeight = 14f,
            tagWeight = 7f,
            edgeWeight = 0f,
            cognitiveWeight = 0f,
            prioritizePinned = false,
        )
    ),
    CONTINUITY(
        MemorySearchConfig(
            keywordWeight = 10f,
            tagWeight = 5f,
            edgeWeight = 0.7f,
            cognitiveWeight = 0.85f,
            decayHalfLifeDays = 14,
        )
    ),
    SEMANTIC(
        MemorySearchConfig(
            scoreMode = MemoryScoreMode.SEMANTIC_FIRST,
            keywordWeight = 10f,
            tagWeight = 3f,
            vectorWeight = 0.18f,
            edgeWeight = 0.25f,
        )
    );

    companion object {
        fun matching(config: MemorySearchConfig): MemorySearchPreset? = entries.firstOrNull { it.config == config }
    }
}
