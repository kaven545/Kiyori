package com.kiyori.data.preferences

/**
 * Visual Answers generation density preference owned by [DisplayPreferencesManager].
 */
enum class VisualAnswerDensity(val value: String) {
    COMPACT("compact"),
    AUTO("auto"),
    RICH("rich");

    companion object {
        fun fromValue(raw: String?): VisualAnswerDensity {
            return entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: AUTO
        }
    }
}
