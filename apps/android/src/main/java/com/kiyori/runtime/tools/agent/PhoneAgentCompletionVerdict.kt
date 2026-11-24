package com.kiyori.runtime.tools.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 独立观察核验，不接受自由文本或模型自称完成代替证据。 */
internal data class PhoneAgentCompletionVerdict(val verified: Boolean, val evidence: String) {
    companion object {
        private val fencedJsonPattern = Regex("""^```(?:json|JSON)?\s*\r?\n([\s\S]*?)\r?\n```$""")

        fun parse(raw: String): PhoneAgentCompletionVerdict {
            return try {
                val trimmed = raw.trim()
                val candidate = fencedJsonPattern.matchEntire(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
                val json = Json.parseToJsonElement(candidate).jsonObject
                val evidenceValue = json["evidence"]?.jsonPrimitive
                val evidence = if (evidenceValue?.isString == true) evidenceValue.content.trim() else ""
                val verified = json["verified"]?.jsonPrimitive
                PhoneAgentCompletionVerdict(
                    verified?.isString == false && verified.booleanOrNull == true && evidence.isNotEmpty(),
                    evidence.take(1_000),
                )
            } catch (_: Exception) { PhoneAgentCompletionVerdict(false, "Invalid verification response") }
        }
    }
}
