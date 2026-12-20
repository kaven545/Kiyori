package com.ai.assistance.operit.data.model



data class MemorySearchDebugInfo(
    val query: String,
    val keywords: List<String>,
    val lexicalTokens: List<String>,
    val scoreMode: MemoryScoreMode,
    val relevanceThreshold: Double,
    val effectiveKeywordWeight: Double,
    val effectiveTagWeight: Double,
    val effectiveSemanticWeight: Float,
    val semanticKeywordNormFactor: Double,
    val effectiveEdgeWeight: Double,
    val memoriesInScopeCount: Int,
    val keywordMatchesCount: Int,
    val tagMatchesCount: Int,
    val reverseContainmentMatchesCount: Int,
    val semanticMatchesCount: Int,
    val graphEdgesTraversed: Int,
    val scoredCount: Int,
    val passedThresholdCount: Int,
    val candidates: List<MemorySearchDebugCandidate>,
    val finalResultIds: List<Long>,
    val effectiveCognitiveWeight: Double = 0.0,
    val visibleBeforeFilters: Int = 0,
    val emptyAtTime: Boolean = false,
    val historicalBodiesUnavailable: Int = 0,
    val decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS
)

data class MemorySearchDebugCandidate(
    val memoryId: Long,
    val title: String,
    val folderPath: String?,
    val matchedKeywordTokenCount: Int,
    val keywordScore: Double,
    val tagScore: Double,
    val reverseContainmentScore: Double,
    val semanticScore: Double,
    val edgeScore: Double,
    val totalScore: Double,
    val exactMatch: Boolean = false,
    val passedThreshold: Boolean,
    val cognitiveScore: Double = 0.0,
    val activationScore: Double = 0.0,
    val isPinned: Boolean = false,
    val temporalStatus: String = MemoryCognitivePolicy.TEMPORAL_ACTIVE
)
