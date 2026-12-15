package com.kiyori.feature.chat.components.part

import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import java.net.URI
import java.util.Locale

internal data class DeepSeekWebSearchPresentationKey(
    val renderInstanceKey: Any?,
    val requestId: String,
    val schemaRevision: Int = DeepSeekWebSearchContract.RESPONSE_SCHEMA_REVISION,
)

internal data class DeepSeekWebSearchPresentationState(
    val listExpanded: Boolean = true,
    val visibleResultCount: Int = 0,
    val expandedTextIndices: Set<Int> = emptySet(),
    val expandedContentIndices: Set<Int> = emptySet(),
)

/**
 * Pure presentation state for the DeepSeek web search result card.
 *
 * The card is embedded inside a chat column, so results are revealed in bounded batches instead
 * of using a nested lazy list. Long snippets and optional page content expand independently per
 * result so expanding one entry never resets or expands the rest of the list.
 */
internal object DeepSeekWebSearchPresentationPolicy {
    const val RESULT_BATCH_SIZE = 8
    const val COLLAPSED_TEXT_LINES = 3
    const val COLLAPSED_TEXT_MAX_UNITS = 160

    fun initial(resultCount: Int): DeepSeekWebSearchPresentationState {
        require(resultCount >= 0) { "Result count must not be negative" }
        return DeepSeekWebSearchPresentationState(
            listExpanded = true,
            visibleResultCount = minOf(resultCount, RESULT_BATCH_SIZE),
        )
    }

    fun toggleList(
        state: DeepSeekWebSearchPresentationState,
    ): DeepSeekWebSearchPresentationState =
        state.copy(listExpanded = !state.listExpanded)

    fun showMoreResults(
        state: DeepSeekWebSearchPresentationState,
        resultCount: Int,
    ): DeepSeekWebSearchPresentationState {
        require(resultCount >= 0) { "Result count must not be negative" }
        val currentVisible = state.visibleResultCount.coerceIn(0, resultCount)
        return state.copy(
            visibleResultCount = minOf(resultCount, currentVisible + RESULT_BATCH_SIZE),
        )
    }

    fun toggleText(
        state: DeepSeekWebSearchPresentationState,
        index: Int,
    ): DeepSeekWebSearchPresentationState {
        require(index >= 0) { "Result index must not be negative" }
        return state.copy(
            expandedTextIndices = state.expandedTextIndices.toggle(index),
        )
    }

    fun toggleContent(
        state: DeepSeekWebSearchPresentationState,
        index: Int,
    ): DeepSeekWebSearchPresentationState {
        require(index >= 0) { "Result index must not be negative" }
        return state.copy(
            expandedContentIndices = state.expandedContentIndices.toggle(index),
        )
    }

    fun hasCollapsibleText(vararg texts: String): Boolean =
        texts.any { text ->
            val normalized = text.trim()
            normalized.count { it == '\n' } >= COLLAPSED_TEXT_LINES ||
                estimatedDisplayUnits(normalized) > COLLAPSED_TEXT_MAX_UNITS
        }

    /**
     * Untrusted search results only become clickable when the URL is an absolute http(s) URL.
     * Unsupported schemes (javascript:, file:, data:, ...) remain inert plain text.
     */
    fun isHttpUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return try {
            val uri = URI(raw)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            (scheme == "http" || scheme == "https") && !uri.rawAuthority.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun displayHost(url: String): String {
        val raw = url.trim()
        return try {
            val uri = URI(raw)
            uri.host?.takeIf { it.isNotBlank() }
                ?: uri.rawAuthority?.substringAfterLast('@')?.takeIf { it.isNotBlank() }
                ?: raw
        } catch (_: Exception) {
            raw
        }
    }

    /**
     * CJK/fullwidth glyphs take roughly twice the horizontal space of Latin glyphs, so a plain
     * character count would miss long Chinese snippets that already overflow three lines.
     */
    private fun estimatedDisplayUnits(text: String): Int {
        var units = 0
        for (char in text) {
            units += if (char.code >= 0x2E80) 2 else 1
        }
        return units
    }

    private fun Set<Int>.toggle(index: Int): Set<Int> =
        if (index in this) this - index else this + index
}
