package com.kiyori.data.preferences

/** A single snapshot of the existing five layout preferences, shared by chat and preview. */
internal data class ChatLayoutProfile(
    val buttonEndPadding: Float = 2f,
    val horizontalPadding: Float = 16f,
    val lineHeight: Float = 1f,
    val letterSpacing: Float = 0f,
    val paragraphSpacing: Float = 12f,
) {
    fun normalized(): ChatLayoutProfile = ChatLayoutProfile(
        buttonEndPadding.bounded(0f, 48f, 2f),
        horizontalPadding.bounded(0f, 48f, 16f),
        lineHeight.bounded(.8f, 2f, 1f),
        letterSpacing.bounded(-1f, 8f, 0f),
        paragraphSpacing.bounded(0f, 48f, 12f),
    )

    private fun Float.bounded(min: Float, max: Float, default: Float): Float =
        if (isFinite()) coerceIn(min, max) else default

    fun values(): List<Float> =
        listOf(buttonEndPadding, horizontalPadding, lineHeight, letterSpacing, paragraphSpacing)

    companion object {
        val Compact = ChatLayoutProfile(horizontalPadding = 10f, lineHeight = .9f, paragraphSpacing = 6f)
        val Reading = ChatLayoutProfile(horizontalPadding = 22f, lineHeight = 1.15f, letterSpacing = .2f, paragraphSpacing = 16f)

        fun restore(values: List<Float>): ChatLayoutProfile? =
            if (values.size != 5) null
            else ChatLayoutProfile(values[0], values[1], values[2], values[3], values[4]).normalized()
    }
}
