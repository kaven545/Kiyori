package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.EngineUsageReport
import org.json.JSONObject

/** Both snapshots describe this turn. A final response may repeat the last notification. */
internal class AcpUsage {
    private var snapshot = EngineUsageReport(isTurnUsage = true)

    fun observe(update: JSONObject? = null, final: JSONObject? = null): EngineUsageReport? {
        val turn = final ?: update?.optJSONObject("_meta")?.optJSONObject("antigravity")?.optJSONObject("turnUsage")
        // agy reports fresh input separately from cache reads and writes. The shared
        // statistics UI expects inclusive input and reasoning-inclusive output.
        val read = turn.count("cachedReadTokens")
        val written = turn.count("cachedWriteTokens")
        val input = turn.count("inputTokens")
        val out = turn.count("outputTokens")
        val thought = turn.count("thoughtTokens")
        val total = turn.count("totalTokens")
        val inclusive = input?.let { it + (read ?: 0) + (written ?: 0) }
        val next = snapshot.copy(
            contextUsedTokens = update.count("used") ?: snapshot.contextUsedTokens,
            modelContextWindow = update.count("size")?.takeIf { it > 0 } ?: snapshot.modelContextWindow,
            lastInputTokens = inclusive?.takeIf { it >= 0 } ?: snapshot.lastInputTokens,
            lastOutputTokens = if (out != null && thought != null && inclusive != null &&
                total == inclusive + out + thought
            ) out + thought else out ?: snapshot.lastOutputTokens,
            lastCachedInputTokens = read ?: snapshot.lastCachedInputTokens,
            lastCacheWriteTokens = written ?: snapshot.lastCacheWriteTokens,
            lastReasoningOutputTokens = thought ?: snapshot.lastReasoningOutputTokens,
            lastTokens = total ?: snapshot.lastTokens,
        )
        if (next == snapshot) return null
        snapshot = next
        return next
    }

    private fun JSONObject?.count(key: String): Long? =
        (this?.opt(key) as? Number)?.toString()?.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 8 }
}
