package com.kiyori.ui.speech

/** New profiles exist only in memory until save. original is the active profile at edit time. */
internal data class SpeechDraft<P : Any>(
    val original: P,
    val edited: P = original,
    val creating: Boolean = false,
) {
    val dirty get() = creating || original != edited
}

internal data class SpeechEditorState<P : Any, S : Any>(
    val snapshot: S? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val draft: SpeechDraft<P>? = null,
) {
    fun receive(latest: S, active: P) = copy(
        snapshot = latest,
        draft = draft?.takeIf { it.dirty } ?: SpeechDraft(active),
    )
}
