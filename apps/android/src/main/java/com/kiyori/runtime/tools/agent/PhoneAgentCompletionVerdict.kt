package com.kiyori.runtime.tools.agent

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.StringReader

/** 独立观察核验，不接受自由文本或模型自称完成代替证据。 */
internal data class PhoneAgentCompletionVerdict private constructor(
    val verified: Boolean,
    val evidence: String,
    private val valid: Boolean,
) {
    enum class Decision { ACCEPT, RECHECK, STOP }

    fun decide(currentWindow: Boolean): Decision = when {
        !valid || !currentWindow -> Decision.STOP
        verified -> Decision.ACCEPT
        else -> Decision.RECHECK
    }

    companion object {
        private val fencedJsonPattern = Regex("""^```(?:json|JSON)?\s*\r?\n([\s\S]*?)\r?\n```$""")
        private val invalid = PhoneAgentCompletionVerdict(false, "Invalid verification response", false)

        fun parse(raw: String): PhoneAgentCompletionVerdict {
            if (raw.length > 16_384) return invalid
            val trimmed = raw.trim()
            val candidate = fencedJsonPattern.matchEntire(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
            // DOM 会覆盖同名字段，包括转义后同名的键。必须在构造对象前检查每个决策字段。
            return try {
                JsonReader(StringReader(candidate)).use { reader ->
                    reader.strictness = Strictness.STRICT
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) return invalid
                    reader.beginObject()
                    var verified: Boolean? = null
                    var evidence: String? = null
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "verified" -> {
                                if (verified != null || reader.peek() != JsonToken.BOOLEAN) return invalid
                                verified = reader.nextBoolean()
                            }
                            "evidence" -> {
                                if (evidence != null || reader.peek() != JsonToken.STRING) return invalid
                                evidence = reader.nextString().trim()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (reader.peek() != JsonToken.END_DOCUMENT || verified == null || evidence.isNullOrBlank()) return invalid
                    PhoneAgentCompletionVerdict(verified, evidence.take(1_000), true)
                }
            } catch (_: IOException) {
                invalid
            } catch (_: IllegalStateException) {
                invalid
            }
        }
    }
}
