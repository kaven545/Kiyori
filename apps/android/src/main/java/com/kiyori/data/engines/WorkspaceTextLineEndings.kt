package com.kiyori.data.engines

/**
 * Policy governing how line endings are normalized when writing or overwriting a text file.
 */
enum class LineEndingPolicy(val wireValue: String) {
    /** Write caller-provided line endings and trailing newline verbatim (exact UTF-8 byte intent). */
    AS_INPUT("as_input"),

    /** Coerce caller content to match the existing file's line endings and trailing newline. */
    PRESERVE_EXISTING("preserve"),

    /** Normalize all line breaks to LF (`\n`). */
    LF("lf"),

    /** Normalize all line breaks to CRLF (`\r\n`). */
    CRLF("crlf");

    companion object {
        fun fromWireOrDefault(raw: String?, default: LineEndingPolicy): LineEndingPolicy =
            when (raw?.trim()?.lowercase()) {
                "as_input", "raw" -> AS_INPUT
                "preserve", "preserve_existing" -> PRESERVE_EXISTING
                "lf" -> LF
                "crlf" -> CRLF
                else -> default
            }
    }
}

/**
 * Single authoritative owner for detecting, slicing, normalizing, and EOL-aware editing of
 * workspace UTF-8 text files across `kiyori_fs_read`, `kiyori_fs_edit`, `kiyori_fs_write`,
 * and `PatchProposalRepository`.
 */
object WorkspaceTextLineEndings {
    const val EOL_NONE = "none"
    const val EOL_LF = "lf"
    const val EOL_CRLF = "crlf"
    const val EOL_CR = "cr"
    const val EOL_MIXED = "mixed"

    data class LineSliceResult(
        val content: String,
        val startLine: Int,
        val endLine: Int,
        val totalLines: Int,
        val hasMore: Boolean,
        val clippedLongLine: Boolean,
        val nextLine: Int?,
    )

    data class EditMatchResult(
        val updatedText: String,
        val matchedNormalizedEol: Boolean,
        val matchStartLine: Int,
        val matchEndLine: Int,
    )

    /**
     * Accurately classifies line endings present in [text]:
     * `"crlf"`, `"lf"`, `"cr"`, `"mixed"`, or `"none"`.
     */
    fun detect(text: String): String {
        var hasCrlf = false
        var hasLf = false
        var hasCr = false
        var i = 0
        val len = text.length
        while (i < len) {
            when (text[i]) {
                '\r' -> {
                    if (i + 1 < len && text[i + 1] == '\n') {
                        hasCrlf = true
                        i += 2
                        continue
                    } else {
                        hasCr = true
                    }
                }
                '\n' -> hasLf = true
            }
            i++
        }
        val kinds = (if (hasCrlf) 1 else 0) + (if (hasLf) 1 else 0) + (if (hasCr) 1 else 0)
        return when {
            kinds == 0 -> EOL_NONE
            kinds > 1 -> EOL_MIXED
            hasCrlf -> EOL_CRLF
            hasLf -> EOL_LF
            else -> EOL_CR
        }
    }

    /** Returns true if [text] ends with `\r\n`, `\n`, or `\r`. */
    fun endsWithNewline(text: String): Boolean =
        text.endsWith("\n") || text.endsWith("\r")

    /**
     * Applies [policy] to [content] (after BOM stripping).
     * When [policy] is [LineEndingPolicy.PRESERVE_EXISTING], [existingLineEnding] (`"\r\n"` or `"\n"`)
     * and [existingEndsWithNewline] are applied only for overwrites (`isCreate == false`).
     */
    fun applyPolicy(
        content: String,
        policy: LineEndingPolicy,
        isCreate: Boolean,
        existingLineEnding: String = "\n",
        existingEndsWithNewline: Boolean = false,
    ): String {
        val cleaned = content.removePrefix("\uFEFF")
        return when (policy) {
            LineEndingPolicy.AS_INPUT -> cleaned
            LineEndingPolicy.LF -> normalizeToLf(cleaned)
            LineEndingPolicy.CRLF -> normalizeToLf(cleaned).replace("\n", "\r\n")
            LineEndingPolicy.PRESERVE_EXISTING -> {
                if (isCreate) {
                    cleaned
                } else {
                    val eol = if (existingLineEnding == "\r\n") "\r\n" else "\n"
                    val converted = normalizeToLf(cleaned).let { if (eol == "\r\n") it.replace("\n", "\r\n") else it }
                    if (existingEndsWithNewline && converted.isNotEmpty() && !converted.endsWith(eol)) {
                        converted + eol
                    } else {
                        converted
                    }
                }
            }
        }
    }

    fun normalizeToLf(text: String): String =
        text.replace("\r\n", "\n").replace("\r", "\n")

    /**
     * Splits [text] into line spans `[startOffset, contentEndOffset, fullEndOffset]` where:
     * - `contentEndOffset` excludes the line terminator (`\r\n`, `\n`, or `\r`)
     * - `fullEndOffset` includes the line terminator
     * Mirrors Kotlin `String.lines()` count semantics (a trailing newline adds a final empty line).
     */
    internal data class LineSpan(
        val start: Int,
        val contentEnd: Int,
        val fullEnd: Int,
    )

    internal fun computeLineSpans(text: String): List<LineSpan> {
        val spans = ArrayList<LineSpan>()
        var lineStart = 0
        var i = 0
        val len = text.length
        while (i < len) {
            when (text[i]) {
                '\r' -> {
                    val next = if (i + 1 < len && text[i + 1] == '\n') i + 2 else i + 1
                    spans += LineSpan(lineStart, i, next)
                    lineStart = next
                    i = next
                }
                '\n' -> {
                    spans += LineSpan(lineStart, i, i + 1)
                    lineStart = i + 1
                    i++
                }
                else -> i++
            }
        }
        spans += LineSpan(lineStart, len, len)
        return spans
    }

    /**
     * Reads a bounded line slice `[startLine, startLine + lineCount - 1]` (1-based) from [text].
     * When [preserveLineEndings] is true, joins selected lines using the exact original raw line
     * terminators between them (so CRLF/CR/mixed files round-trip verbatim); otherwise joins with `\n`.
     */
    fun sliceLines(
        text: String,
        startLine: Int,
        lineCount: Int,
        maxContentChars: Int,
        preserveLineEndings: Boolean = false,
    ): LineSliceResult {
        val spans = computeLineSpans(text)
        val totalLines = spans.size
        val safeStart = startLine.coerceAtLeast(1)
        val from = (safeStart - 1).coerceAtMost(totalLines)
        val maxTo = (from + lineCount.coerceAtLeast(1)).coerceAtMost(totalLines)
        val sb = StringBuilder()
        var actualTo = from
        var clippedLongLine = false

        for (idx in from until maxTo) {
            val span = spans[idx]
            val lineText = text.substring(span.start, span.contentEnd)
            val separator = if (sb.isEmpty()) {
                ""
            } else if (preserveLineEndings) {
                val prev = spans[idx - 1]
                text.substring(prev.contentEnd, prev.fullEnd)
            } else {
                "\n"
            }
            val addition = separator.length + lineText.length
            if (sb.isNotEmpty() && sb.length + addition > maxContentChars) break
            if (separator.isNotEmpty()) sb.append(separator)
            if (lineText.length > maxContentChars) {
                var cut = maxContentChars
                if (cut in 1 until lineText.length && Character.isHighSurrogate(lineText[cut - 1])) {
                    cut--
                }
                sb.append(lineText, 0, cut)
                clippedLongLine = true
                actualTo = idx + 1
                break
            }
            sb.append(lineText)
            actualTo = idx + 1
        }
        val hasMore = actualTo < totalLines || clippedLongLine
        return LineSliceResult(
            content = sb.toString(),
            startLine = safeStart,
            endLine = actualTo,
            totalLines = totalLines,
            hasMore = hasMore,
            clippedLongLine = clippedLongLine,
            nextLine = if (actualTo < totalLines) actualTo + 1 else null,
        )
    }

    /**
     * Replaces the first matching occurrence of [oldText] with [newText] in [original],
     * optionally constrained to 1-based inclusive line range `[startLine, endLine]`.
     *
     * Matching order:
     * 1. Exact substring match within the search region.
     * 2. If exact match fails and [oldText] contains line breaks, performs an EOL-agnostic match
     *    mapping normalized offsets back to exact raw character offsets in [original]. When
     *    [preserveSpanLineEnding] is true and [newText] contains only `\n` (not `\r\n`), adapts
     *    [newText]'s line endings to match the replaced span's dominant line ending so CRLF files
     *    edited with LF snippets copied from `kiyori_fs_read` stay clean CRLF.
     *
     * If [oldText] is empty AND [startLine] is provided, replaces lines `[startLine..endLine]` directly.
     */
    fun replaceSnippet(
        original: String,
        oldText: String,
        newText: String,
        startLine: Int? = null,
        endLine: Int? = null,
        preserveSpanLineEnding: Boolean = true,
    ): EditMatchResult? {
        val spans = computeLineSpans(original)
        val totalLines = spans.size
        val regionStart: Int
        val regionEnd: Int
        if (startLine != null) {
            if (startLine !in 1..totalLines) return null
            val resolvedEnd = (endLine ?: totalLines).coerceIn(startLine, totalLines)
            regionStart = spans[startLine - 1].start
            regionEnd = spans[resolvedEnd - 1].contentEnd
        } else {
            regionStart = 0
            regionEnd = original.length
        }

        // Direct line-range replacement when oldText is empty
        if (oldText.isEmpty()) {
            if (startLine != null) {
                val replacedSlice = original.substring(regionStart, regionEnd)
                val adaptedNew = adaptReplacementEol(newText, replacedSlice, original, preserveSpanLineEnding)
                val updated = original.substring(0, regionStart) + adaptedNew + original.substring(regionEnd)
                val resolvedEnd = (endLine ?: totalLines).coerceIn(startLine, totalLines)
                return EditMatchResult(
                    updatedText = updated,
                    matchedNormalizedEol = false,
                    matchStartLine = startLine,
                    matchEndLine = resolvedEnd,
                )
            }
            return EditMatchResult(
                updatedText = newText,
                matchedNormalizedEol = false,
                matchStartLine = 1,
                matchEndLine = totalLines,
            )
        }

        // 1. Exact match inside region
        val regionText = original.substring(regionStart, regionEnd)
        val exactRel = regionText.indexOf(oldText)
        if (exactRel >= 0) {
            val rawStart = regionStart + exactRel
            val rawEnd = rawStart + oldText.length
            val updated = original.substring(0, rawStart) + newText + original.substring(rawEnd)
            val (sLine, eLine) = lineRangeForOffsets(spans, rawStart, rawEnd)
            return EditMatchResult(
                updatedText = updated,
                matchedNormalizedEol = false,
                matchStartLine = sLine,
                matchEndLine = eLine,
            )
        }

        // 2. EOL-agnostic fallback when either needle or haystack has line breaks
        val normNeedle = normalizeToLf(oldText)
        if (!normNeedle.contains('\n')) return null
        val (normRegion, normToRawStart, normToRawEnd) = buildNormalizedOffsetMap(regionText, regionStart)
        val normIdx = normRegion.indexOf(normNeedle)
        if (normIdx < 0) return null
        val rawStart = normToRawStart[normIdx]
        val rawEnd = normToRawEnd[normIdx + normNeedle.length - 1]
        val replacedSlice = original.substring(rawStart, rawEnd)
        val adaptedNew = adaptReplacementEol(newText, replacedSlice, original, preserveSpanLineEnding)
        val updated = original.substring(0, rawStart) + adaptedNew + original.substring(rawEnd)
        val (sLine, eLine) = lineRangeForOffsets(spans, rawStart, rawEnd)
        return EditMatchResult(
            updatedText = updated,
            matchedNormalizedEol = true,
            matchStartLine = sLine,
            matchEndLine = eLine,
        )
    }

    private fun adaptReplacementEol(
        newText: String,
        replacedSlice: String,
        fullOriginal: String,
        preserveSpanLineEnding: Boolean,
    ): String {
        if (!preserveSpanLineEnding) return newText
        // If caller explicitly put CRLF in newText, respect it verbatim.
        if (newText.contains("\r\n")) return newText
        if (!newText.contains('\n')) return newText
        val spanEol = detect(replacedSlice).takeIf { it != EOL_NONE } ?: detect(fullOriginal)
        return when (spanEol) {
            EOL_CRLF -> newText.replace("\n", "\r\n")
            EOL_CR -> newText.replace("\n", "\r")
            else -> newText
        }
    }

    private data class NormalizedMap(
        val normalized: String,
        val rawStarts: IntArray,
        val rawEnds: IntArray,
    )

    private fun buildNormalizedOffsetMap(slice: String, baseOffset: Int): NormalizedMap {
        val sb = StringBuilder(slice.length)
        val starts = IntArray(slice.length)
        val ends = IntArray(slice.length)
        var outIdx = 0
        var i = 0
        val len = slice.length
        while (i < len) {
            val ch = slice[i]
            if (ch == '\r') {
                val next = if (i + 1 < len && slice[i + 1] == '\n') i + 2 else i + 1
                sb.append('\n')
                starts[outIdx] = baseOffset + i
                ends[outIdx] = baseOffset + next
                outIdx++
                i = next
            } else {
                sb.append(ch)
                starts[outIdx] = baseOffset + i
                ends[outIdx] = baseOffset + i + 1
                outIdx++
                i++
            }
        }
        return NormalizedMap(
            normalized = sb.toString(),
            rawStarts = starts.copyOf(outIdx),
            rawEnds = ends.copyOf(outIdx),
        )
    }

    private fun lineRangeForOffsets(spans: List<LineSpan>, rawStart: Int, rawEnd: Int): Pair<Int, Int> {
        var startLine = 1
        var endLine = spans.size
        val lastOffset = (rawEnd - 1).coerceAtLeast(rawStart)
        for (i in spans.indices) {
            val span = spans[i]
            if (rawStart in span.start..span.fullEnd && (rawStart < span.fullEnd || i == spans.lastIndex)) {
                startLine = i + 1
                break
            }
        }
        for (i in spans.indices) {
            val span = spans[i]
            if (lastOffset in span.start..span.fullEnd && (lastOffset < span.fullEnd || i == spans.lastIndex)) {
                endLine = i + 1
                break
            }
        }
        return startLine to endLine.coerceAtLeast(startLine)
    }
}
