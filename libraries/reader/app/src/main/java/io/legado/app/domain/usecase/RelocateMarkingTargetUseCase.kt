package io.legado.app.domain.usecase

import io.legado.app.domain.model.TextProcessAnchor

/** Resolves a marking against content from the currently selected source. */
class RelocateMarkingTargetUseCase {

    data class Candidate(val chapterIndex: Int, val content: String)
    data class Target(val chapterIndex: Int, val chapterPosition: Int)

    /** Returns only a unique best match, leaving ambiguous targets for user confirmation. */
    fun locate(anchor: TextProcessAnchor, candidates: List<Candidate>): Target? {
        val text = anchor.selectedText
        if (text.isBlank()) return null
        val before = anchor.contextBefore.takeUnless { it.isBlank() }
        val after = anchor.contextAfter.takeUnless { it.isBlank() }
        var best: Target? = null
        var bestScore = -1
        var tied = false
        for ((chapterIndex, content) in candidates) {
            var position = content.indexOf(text)
            while (position >= 0) {
                val end = position + text.length
                if (content.isBoundary(position) && content.isBoundary(end)) {
                    var score = 0
                    if (before != null && content.regionMatches(position - before.length, before, 0, before.length)) {
                        score += 4
                    }
                    if (after != null && content.regionMatches(end, after, 0, after.length)) {
                        score += 4
                    }
                    when {
                        score > bestScore -> {
                            best = Target(chapterIndex, position)
                            bestScore = score
                            tied = false
                        }
                        score == bestScore -> tied = true
                    }
                }
                // Overlapping hits count independently. Advance just past the first code point.
                val next = position + 1
                position = content.indexOf(text, if (content.isBoundary(next)) next else next + 1)
            }
        }
        return if (tied) null else best
    }

    private fun String.isBoundary(index: Int): Boolean =
        index == 0 || index == length || !this[index - 1].isHighSurrogate() || !this[index].isLowSurrogate()
}
