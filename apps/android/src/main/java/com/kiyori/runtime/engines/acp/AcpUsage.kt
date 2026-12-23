package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.EngineUsageReport
import org.json.JSONObject

/** Both snapshots describe this turn. A final response may repeat the last notification. */
internal class AcpUsage {
    private var snapshot = EngineUsageReport(isTurnUsage = true)

    private var freshInput: Long? = null
    private var rawOutput: Long? = null

    fun observe(update: JSONObject? = null, final: JSONObject? = null): EngineUsageReport? {
        val turn = final ?: update?.optJSONObject("_meta")?.optJSONObject("antigravity")?.optJSONObject("turnUsage")
        // Merge raw counters before deriving inclusive input. Sparse final snapshots
        // can omit cache fields and must not shrink the input or double-count reads.
        freshInput = turn.count("inputTokens") ?: freshInput
        rawOutput = turn.count("outputTokens") ?: rawOutput
        val read = turn.count("cachedReadTokens") ?: snapshot.lastCachedInputTokens
        val written = turn.count("cachedWriteTokens") ?: snapshot.lastCacheWriteTokens
        val thought = turn.count("thoughtTokens") ?: snapshot.lastReasoningOutputTokens
        val total = turn.count("totalTokens") ?: snapshot.lastTokens
        val inclusive = freshInput?.let { it + (read ?: 0) + (written ?: 0) }
        val out = rawOutput
        val next = snapshot.copy(
            contextUsedTokens = update.count("used") ?: snapshot.contextUsedTokens,
            modelContextWindow = update.count("size")?.takeIf { it > 0 } ?: snapshot.modelContextWindow,
            lastInputTokens = inclusive,
            lastOutputTokens = if (out != null && thought != null && inclusive != null &&
                total == inclusive + out + thought
            ) out + thought else out,
            lastCachedInputTokens = read,
            lastCacheWriteTokens = written,
            lastReasoningOutputTokens = thought,
            lastTokens = total,
        )
        if (next == snapshot) return null
        snapshot = next
        return next
    }

    private fun JSONObject?.count(key: String): Long? =
        (this?.opt(key) as? Number)?.toString()?.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 8 }
}
