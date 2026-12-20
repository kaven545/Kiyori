package com.kiyori.platform.util

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** A page check is independent of the transport result and never drives retries. */
data class SmokeAssessment(
    val outcome: Outcome,
    val framesRun: Int = 0,
    val missingCount: Int = 0,
    val framesRequested: Int? = null,
) {
    enum class Outcome {
        CHECKED, RAN_ONLY, ASSERTION_FAILED, INCOMPLETE, BUDGET_EXCEEDED, TIMEOUT,
        RUNTIME_ERROR, LEGACY, UNAVAILABLE,
    }

    val failed: Boolean
        get() = outcome == Outcome.ASSERTION_FAILED || outcome == Outcome.RUNTIME_ERROR || outcome == Outcome.TIMEOUT
    val needsReview: Boolean
        get() = outcome != Outcome.CHECKED && !failed

    companion object {
        const val TOOL = "code_runner:webapp_smoke"
        private const val TOOL_SUMMARY_SUFFIX = "：$TOOL"
        private const val TRUNCATED_OUTPUT_SUFFIX = "（输出附件未完整保留）"
        private val unavailable = SmokeAssessment(Outcome.UNAVAILABLE)

        fun matchesAuditSummary(summary: String?): Boolean {
            if (summary.isNullOrEmpty()) return false
            return summary.endsWith(TOOL_SUMMARY_SUFFIX) ||
                summary.endsWith("$TOOL_SUMMARY_SUFFIX$TRUNCATED_OUTPUT_SUFFIX")
        }

        fun fromAudit(payload: String): SmokeAssessment? {
            val outer = decode(payload) ?: return null
            if (outer.opt("success") != true || outer.opt("toolName") != TOOL) return null
            return parse(TOOL, outer.opt("result") as? String)
        }

        fun parse(tool: String, content: String?): SmokeAssessment? {
            if (tool != TOOL) return null
            val root = decode(content) ?: return unavailable
            if (root.opt("success") != true) return unavailable
            val data = root.optJSONObject("data") ?: return unavailable
            if (data.opt("mode") != "canvas-simulation") return unavailable
            val ok = data.opt("ok") as? Boolean ?: return unavailable
            val ran = data.count("framesRun", 12000) ?: return unavailable
            val crashes = data.optJSONArray("crashes") ?: return unavailable
            val missing = data.optJSONArray("missing") ?: return unavailable
            if (!data.has("assessment")) {
                val outcome = when {
                    ok && crashes.length() == 0 && missing.length() == 0 -> Outcome.LEGACY
                    ok -> return unavailable
                    crashes.optString(0).contains("Unsupported Canvas", ignoreCase = true) -> Outcome.INCOMPLETE
                    crashes.length() > 0 -> Outcome.RUNTIME_ERROR
                    missing.length() > 0 -> Outcome.ASSERTION_FAILED
                    else -> return unavailable
                }
                return SmokeAssessment(outcome, ran, missing.length())
            }
            val a = data.optJSONObject("assessment") ?: return unavailable
            if (a.opt("version") != 1) return unavailable
            val requested = a.count("framesRequested", 12000) ?: return unavailable
            if (requested == 0 || ran > requested) return unavailable
            val required = a.count("requiredCount", 72) ?: return unavailable
            val missed = a.count("missingCount", required) ?: return unavailable
            val unsupported = a.count("unsupportedCount", Int.MAX_VALUE) ?: return unavailable
            if (missing.length() > missed) return unavailable
            val outcome = when (a.opt("outcome")) {
                "checked" -> Outcome.CHECKED
                "ran_only" -> Outcome.RAN_ONLY
                "assertion_failed" -> Outcome.ASSERTION_FAILED
                "incomplete" -> Outcome.INCOMPLETE
                "budget_exceeded" -> Outcome.BUDGET_EXCEEDED
                "timeout" -> Outcome.TIMEOUT
                "runtime_error" -> Outcome.RUNTIME_ERROR
                else -> return unavailable
            }
            val clean = ran == requested && unsupported == 0 && crashes.length() == 0
            val consistent = when (outcome) {
                Outcome.CHECKED -> ok && clean && required > 0 && missed == 0
                Outcome.RAN_ONLY -> ok && clean && required == 0
                Outcome.ASSERTION_FAILED -> !ok && clean && missed > 0
                Outcome.INCOMPLETE -> !ok && unsupported > 0
                else -> !ok
            }
            return if (consistent) SmokeAssessment(outcome, ran, missed, requested) else unavailable
        }

        private fun JSONObject.count(key: String, limit: Int): Int? =
            (opt(key) as? Int)?.takeIf { it in 0..limit }

        private fun decode(text: String?): JSONObject? {
            if (text == null || text.length > 65536) return null
            // Bound recursive descent before handing the input to Android's JSONTokener.
            var depth = 0
            var quoted = false
            var escaped = false
            for (c in text) {
                when {
                    escaped -> escaped = false
                    quoted && c == '\\' -> escaped = true
                    c == '"' -> quoted = !quoted
                    quoted -> Unit
                    c == '{' || c == '[' -> if (++depth > 32) return null
                    c == '}' || c == ']' -> if (--depth < 0) return null
                    c == '\'' || c == '/' || c == '#' || c == '\u0000' -> return null
                }
            }
            if (quoted || depth != 0) return null
            return try {
                val reader = JSONTokener(text)
                (reader.nextValue() as? JSONObject)?.takeIf { reader.nextClean() == '\u0000' }
            } catch (_: JSONException) {
                null
            }
        }
    }
}
