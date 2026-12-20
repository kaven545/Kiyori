package com.kiyori.data.preferences

import android.content.Context
import androidx.core.content.edit
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryScoreMode
import com.ai.assistance.operit.data.model.MemorySearchConfig

class MemorySearchSettingsPreferences(context: Context, profileId: String) {
    private val profileId = profileId
    private val searchPrefs = context.applicationContext.getSharedPreferences(
        "memory_search_settings_$profileId",
        Context.MODE_PRIVATE
    )
    private val cloudPrefs = context.applicationContext.getSharedPreferences(
        "cloud_embedding_settings_$profileId",
        Context.MODE_PRIVATE
    )

    fun loadGraphVisible(): Boolean = searchPrefs.getBoolean("graph_visible", false)
    fun saveGraphVisible(visible: Boolean) { searchPrefs.edit { putBoolean("graph_visible", visible) } }

    /**
     * 后台自动提取审阅策略：
     * - `REVIEW_FIRST`（默认推荐）：所有后台自动提取的新增、更新与合并进入「待确认」列表，用户确认后生效。
     * - `DIRECT_NEW_ONLY`：无冲突的全新结论直接保存并记录可撤销回执，涉及修改、替代或合并既有记忆仍走审阅。
     */
    fun loadAutoExtractReviewMode(): String =
        searchPrefs.getString(KEY_AUTO_EXTRACT_REVIEW_MODE, REVIEW_MODE_REVIEW_FIRST)
            ?.takeIf { it == REVIEW_MODE_REVIEW_FIRST || it == REVIEW_MODE_DIRECT_NEW_ONLY }
            ?: REVIEW_MODE_REVIEW_FIRST

    fun saveAutoExtractReviewMode(mode: String) {
        val normalized = if (mode == REVIEW_MODE_DIRECT_NEW_ONLY) REVIEW_MODE_DIRECT_NEW_ONLY else REVIEW_MODE_REVIEW_FIRST
        searchPrefs.edit { putString(KEY_AUTO_EXTRACT_REVIEW_MODE, normalized) }
    }

    /** 记忆库首页默认启动视图（all / memory / diary / knowledge）。 */
    fun loadDefaultStartupKind(): String =
        searchPrefs.getString(KEY_DEFAULT_STARTUP_KIND, com.ai.assistance.operit.data.model.MemoryLibraryPolicy.ALL)
            ?.takeIf { it in com.ai.assistance.operit.data.model.MemoryLibraryPolicy.browseTabs }
            ?: com.ai.assistance.operit.data.model.MemoryLibraryPolicy.ALL

    fun saveDefaultStartupKind(kind: String) {
        val normalized = kind.takeIf { it in com.ai.assistance.operit.data.model.MemoryLibraryPolicy.browseTabs }
            ?: com.ai.assistance.operit.data.model.MemoryLibraryPolicy.ALL
        searchPrefs.edit { putString(KEY_DEFAULT_STARTUP_KIND, normalized) }
    }

    fun load(): MemorySearchConfig {
        val rawMode = searchPrefs.getInt(KEY_SCORE_MODE, MemoryScoreMode.BALANCED.ordinal)
        val scoreMode = MemoryScoreMode.entries.getOrElse(rawMode) { MemoryScoreMode.BALANCED }
        val config = MemorySearchConfig(
            scoreMode = scoreMode,
            keywordWeight = searchPrefs.getFloat(KEY_KEYWORD_WEIGHT, 10.0f),
            tagWeight = searchPrefs.getFloat(KEY_TAG_WEIGHT, 0.0f),
            vectorWeight = searchPrefs.getFloat(KEY_VECTOR_WEIGHT, 0.0f),
            edgeWeight = searchPrefs.getFloat(KEY_EDGE_WEIGHT, 0.4f),
            cognitiveWeight = searchPrefs.getFloat(KEY_COGNITIVE_WEIGHT, 0.25f),
            decayHalfLifeDays = searchPrefs.getInt(
                KEY_DECAY_HALF_LIFE_DAYS,
                MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS
            ),
            prioritizePinned = searchPrefs.getBoolean(KEY_PRIORITIZE_PINNED, true)
        )
        return config.normalized()
    }

    fun save(config: MemorySearchConfig) {
        val normalized = config.normalized()
        searchPrefs.edit()
            .putInt(KEY_SCORE_MODE, normalized.scoreMode.ordinal)
            .putFloat(KEY_KEYWORD_WEIGHT, normalized.keywordWeight)
            .putFloat(KEY_TAG_WEIGHT, normalized.tagWeight)
            .putFloat(KEY_VECTOR_WEIGHT, normalized.vectorWeight)
            .putFloat(KEY_EDGE_WEIGHT, normalized.edgeWeight)
            .putFloat(KEY_COGNITIVE_WEIGHT, normalized.cognitiveWeight)
            .putInt(KEY_DECAY_HALF_LIFE_DAYS, normalized.decayHalfLifeDays)
            .putBoolean(KEY_PRIORITIZE_PINNED, normalized.prioritizePinned)
            .apply()
    }

    fun reset() {
        save(MemorySearchConfig())
    }

    fun loadAutoSaveIntervalMinutes(): Int {
        return searchPrefs.getInt(KEY_AUTO_SAVE_INTERVAL_MINUTES, DEFAULT_AUTO_SAVE_INTERVAL_MINUTES)
            .coerceIn(MIN_AUTO_SAVE_INTERVAL_MINUTES, MAX_AUTO_SAVE_INTERVAL_MINUTES)
    }

    fun saveAutoSaveIntervalMinutes(minutes: Int) {
        val normalized =
            minutes.coerceIn(MIN_AUTO_SAVE_INTERVAL_MINUTES, MAX_AUTO_SAVE_INTERVAL_MINUTES)
        searchPrefs.edit()
            .putInt(KEY_AUTO_SAVE_INTERVAL_MINUTES, normalized)
            .putLong(
                KEY_NEXT_AUTO_SAVE_RUN_AT_MS,
                System.currentTimeMillis() + normalized * 60_000L
            )
            .apply()
    }

    fun loadMemoryExtractionCustomRules(): String {
        return requireNotNull(
            searchPrefs.getString(
                KEY_MEMORY_EXTRACTION_CUSTOM_RULES,
                DEFAULT_MEMORY_EXTRACTION_CUSTOM_RULES
            )
        ) { "Memory extraction custom rules must not be null" }
    }

    fun saveMemoryExtractionCustomRules(rules: String) {
        searchPrefs.edit()
            .putString(KEY_MEMORY_EXTRACTION_CUSTOM_RULES, rules)
            .apply()
    }

    fun loadNextAutoSaveRunAtMs(): Long {
        return searchPrefs.getLong(KEY_NEXT_AUTO_SAVE_RUN_AT_MS, 0L)
    }

    fun saveNextAutoSaveRunAtMs(timestampMs: Long) {
        searchPrefs.edit()
            .putLong(KEY_NEXT_AUTO_SAVE_RUN_AT_MS, timestampMs.coerceAtLeast(0L))
            .apply()
    }

    fun loadCloudEmbedding(): CloudEmbeddingConfig {
        return CloudEmbeddingConfig(
            enabled = cloudPrefs.getBoolean(KEY_CLOUD_ENABLED, false),
            endpoint = cloudPrefs.getString(KEY_CLOUD_ENDPOINT, "") ?: "",
            apiKey = cloudPrefs.getString(KEY_CLOUD_API_KEY, "") ?: "",
            model = cloudPrefs.getString(KEY_CLOUD_MODEL, "") ?: ""
        ).normalized()
    }

    fun saveCloudEmbedding(config: CloudEmbeddingConfig) {
        val normalized = config.normalized()
        cloudPrefs.edit {
            putBoolean(KEY_CLOUD_ENABLED, normalized.enabled)
            putString(KEY_CLOUD_ENDPOINT, normalized.endpoint)
            putString(KEY_CLOUD_API_KEY, normalized.apiKey)
            putString(KEY_CLOUD_MODEL, normalized.model)
        }
    }

    fun resetCloudEmbedding() {
        saveCloudEmbedding(CloudEmbeddingConfig())
    }

    companion object {
        private const val KEY_SCORE_MODE = "score_mode"
        private const val KEY_KEYWORD_WEIGHT = "keyword_weight"
        private const val KEY_TAG_WEIGHT = "tag_weight"
        private const val KEY_VECTOR_WEIGHT = "vector_weight"
        private const val KEY_EDGE_WEIGHT = "edge_weight"
        private const val KEY_COGNITIVE_WEIGHT = "cognitive_weight"
        private const val KEY_DECAY_HALF_LIFE_DAYS = "decay_half_life_days"
        private const val KEY_PRIORITIZE_PINNED = "prioritize_pinned"
        private const val KEY_AUTO_SAVE_INTERVAL_MINUTES = "auto_save_interval_minutes"
        private const val KEY_NEXT_AUTO_SAVE_RUN_AT_MS = "next_auto_save_run_at_ms"
        private const val KEY_MEMORY_EXTRACTION_CUSTOM_RULES = "memory_extraction_custom_rules"
        private const val KEY_AUTO_EXTRACT_REVIEW_MODE = "auto_extract_review_mode"
        private const val KEY_DEFAULT_STARTUP_KIND = "default_startup_kind"

        private const val KEY_CLOUD_ENABLED = "enabled"
        private const val KEY_CLOUD_ENDPOINT = "endpoint"
        private const val KEY_CLOUD_API_KEY = "api_key"
        private const val KEY_CLOUD_MODEL = "model"

        const val REVIEW_MODE_REVIEW_FIRST = "review_first"
        const val REVIEW_MODE_DIRECT_NEW_ONLY = "direct_new_only"

        const val DEFAULT_AUTO_SAVE_INTERVAL_MINUTES = 5
        const val MIN_AUTO_SAVE_INTERVAL_MINUTES = 1
        const val MAX_AUTO_SAVE_INTERVAL_MINUTES = 30
        const val DEFAULT_MEMORY_EXTRACTION_CUSTOM_RULES = ""
    }
}
