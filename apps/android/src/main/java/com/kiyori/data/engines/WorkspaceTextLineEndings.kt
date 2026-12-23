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
 * Policy governing whether a UTF-8 BOM (`0xEF 0xBB 0xBF` / `\uFEFF`) is written at the start of a file.
 */
enum class BomPolicy(val wireValue: String) {
    /** Write a UTF-8 BOM if and only if caller input starts with `\uFEFF`. */
    AS_INPUT("as_input"),

    /** Keep the existing file's BOM state on overwrite; on create, honor `\uFEFF` in caller input. */
    PRESERVE_EXISTING("preserve"),

    /** Always write a UTF-8 BOM prefix. */
    INCLUDE("include"),

    /** Always omit the UTF-8 BOM prefix. */
    OMIT("omit");

    companion object {
        fun fromWireOrDefault(raw: String?, default: BomPolicy): BomPolicy =
            when (raw?.trim()?.lowercase()) {
                "as_input", "raw" -> AS_INPUT
                "preserve", "preserve_existing" -> PRESERVE_EXISTING
                "include", "utf8_bom", "bom" -> INCLUDE
                "omit", "none", "no_bom" -> OMIT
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
        val matchCount: Int = 1,
        val matchLines: List<Int> = listOf(matchStartLine),
    )

    sealed interface EditOutcome {
        data class Matched(val result: EditMatchResult) : EditOutcome
        data object NotFound : EditOutcome
        data class Ambiguous(val matchCount: Int, val matchLines: List<Int>) : EditOutcome
    }

    /** Resolves whether the output file should start with a UTF-8 BOM under [policy]. */
    fun resolveUtf8Bom(
        content: String,
        policy: BomPolicy,
        isCreate: Boolean,
        existingHasBom: Boolean = false,
    ): Boolean = when (policy) {
        BomPolicy.INCLUDE -> true
        BomPolicy.OMIT -> false
        BomPolicy.PRESERVE_EXISTING -> if (isCreate) content.startsWith("\uFEFF") else existingHasBom
        BomPolicy.AS_INPUT -> content.startsWith("\uFEFF")
    }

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
        var hasEmittedLine = false

        for (idx in from until maxTo) {
            val span = spans[idx]
            val lineText = text.substring(span.start, span.contentEnd)
            val separator = if (!hasEmittedLine) {
                ""
            } else if (preserveLineEndings) {
                val prev = spans[idx - 1]
                text.substring(prev.contentEnd, prev.fullEnd)
            } else {
                "\n"
            }
            val addition = separator.length + lineText.length
            if (hasEmittedLine && sb.length + addition > maxContentChars) break
            if (separator.isNotEmpty()) sb.append(separator)
            if (lineText.length > maxContentChars) {
                var cut = maxContentChars
                if (cut in 1 until lineText.length && Character.isHighSurrogate(lineText[cut - 1])) {
                    cut--
                }
                sb.append(lineText, 0, cut)
                clippedLongLine = true
                hasEmittedLine = true
                actualTo = idx + 1
                break
            }
            sb.append(lineText)
            hasEmittedLine = true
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
     * See [replaceSnippetDetailed] for matching order and EOL handling.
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
    ): EditMatchResult? = when (
        val outcome = replaceSnippetDetailed(
            original = original,
            oldText = oldText,
            newText = newText,
            startLine = startLine,
            endLine = endLine,
            preserveSpanLineEnding = preserveSpanLineEnding,
            requireUniqueMatch = false,
        )
    ) {
        is EditOutcome.Matched -> outcome.result
        else -> null
    }

    /**
     * Replaces [oldText] with [newText] in [original], optionally constrained to 1-based inclusive
     * line range `[startLine, endLine]`, and reports ambiguity when [requireUniqueMatch] is true.
     *
     * Matching order:
     * - Unique matching counts every EOL-equivalent occurrence, including explicit CRLF input.
     * - In first-match mode only, explicit `\r` (CRLF/CR) prefers exact raw matches.
     * - If [oldText] contains `\n` without `\r` (the normalized form returned by `kiyori_fs_read`),
     *   searches in EOL-normalized space so the **earliest** match in file order always wins even
     *   on mixed-EOL files containing duplicate text with different line endings.
     * - Otherwise (single-line needle), performs exact substring search.
     */
    fun replaceSnippetDetailed(
        original: String,
        oldText: String,
        newText: String,
        startLine: Int? = null,
        endLine: Int? = null,
        preserveSpanLineEnding: Boolean = true,
        requireUniqueMatch: Boolean = true,
    ): EditOutcome {
        val spans = computeLineSpans(original)
        val totalLines = spans.size
        val firstLine = startLine ?: 1
        if (firstLine !in 1..totalLines || (endLine != null && endLine < firstLine)) return EditOutcome.NotFound
        val resolvedEnd = (endLine ?: totalLines).coerceAtMost(totalLines)
        val regionStart = spans[firstLine - 1].start
        // A search may include the last line's terminator. A direct range edit leaves it in place.
        val lastSpan = spans[resolvedEnd - 1]
        val regionEnd = if (oldText.isEmpty()) lastSpan.contentEnd else lastSpan.fullEnd

        // Direct line-range replacement when oldText is empty
        if (oldText.isEmpty()) {
            if (startLine != null || endLine != null) {
                val replacedSlice = original.substring(regionStart, regionEnd)
                val adaptedNew = adaptReplacementEol(newText, replacedSlice, original, preserveSpanLineEnding)
                val updated = original.substring(0, regionStart) + adaptedNew + original.substring(regionEnd)
                return EditOutcome.Matched(
                    EditMatchResult(
                        updatedText = updated,
                        matchedNormalizedEol = false,
                        matchStartLine = firstLine,
                        matchEndLine = resolvedEnd,
                        matchCount = 1,
                        matchLines = listOf(firstLine),
                    ),
                )
            }
            return EditOutcome.Matched(
                EditMatchResult(
                    updatedText = newText,
                    matchedNormalizedEol = false,
                    matchStartLine = 1,
                    matchEndLine = totalLines,
                    matchCount = 1,
                    matchLines = listOf(1),
                ),
            )
        }

        val regionText = original.substring(regionStart, regionEnd)
        val hasExplicitCr = oldText.contains('\r')
        val hasLf = oldText.contains('\n')

        // Keep only the first range and a bounded preview. A 1 MiB file can have a million hits.
        var rawStart = -1
        var rawEnd = -1
        var matchCount = 0
        val matchLines = mutableListOf<Int>()
        fun collectMatches(haystack: String, needle: String, offsets: NormalizedMap? = null) {
            var from = 0
            while (from <= haystack.length - needle.length) {
                val idx = haystack.indexOf(needle, from)
                if (idx < 0) break
                if (matchCount < MAX_REPORTED_MATCH_LINES) {
                    val start = offsets?.rawStarts?.get(idx) ?: (regionStart + idx)
                    val end = offsets?.rawEnds?.get(idx + needle.length - 1) ?: (start + needle.length)
                    if (matchCount == 0) {
                        rawStart = start
                        rawEnd = end
                    }
                    matchLines += lineRangeForOffsets(spans, start, end).first
                }
                matchCount++
                // Overlapping occurrences also make the requested edit ambiguous.
                from = idx + 1
            }
        }
        // Unique matching must not hide an LF duplicate behind an exact CRLF hit (or split a CRLF).
        val normalize = hasExplicitCr || (hasLf && '\r' in regionText)
        if (!normalize || (hasExplicitCr && !requireUniqueMatch)) {
            collectMatches(regionText, oldText)
        }
        if (normalize && matchCount == 0) {
            val offsets = buildNormalizedOffsetMap(regionText, regionStart)
            collectMatches(offsets.normalized, normalizeToLf(oldText), offsets)
        }
        if (matchCount == 0) return EditOutcome.NotFound
        if (requireUniqueMatch && matchCount > 1) return EditOutcome.Ambiguous(matchCount, matchLines)

        val replacedSlice = original.substring(rawStart, rawEnd)
        val matchedNormalized = replacedSlice != oldText
        val replacement = adaptReplacementEol(newText, replacedSlice, original, preserveSpanLineEnding)
        val updated = original.substring(0, rawStart) + replacement + original.substring(rawEnd)
        val (sLine, eLine) = lineRangeForOffsets(spans, rawStart, rawEnd)
        return EditOutcome.Matched(
            EditMatchResult(
                updatedText = updated,
                matchedNormalizedEol = matchedNormalized,
                matchStartLine = sLine,
                matchEndLine = eLine,
                matchCount = matchCount,
                matchLines = matchLines,
            ),
        )
    }

    private fun extractLineTerminators(text: String): List<String> {
        val terminators = ArrayList<String>()
        var i = 0
        val len = text.length
        while (i < len) {
            when (text[i]) {
                '\r' -> {
                    if (i + 1 < len && text[i + 1] == '\n') {
                        terminators += "\r\n"
                        i += 2
                    } else {
                        terminators += "\r"
                        i += 1
                    }
                }
                '\n' -> {
                    terminators += "\n"
                    i += 1
                }
                else -> i += 1
            }
        }
        return terminators
    }

    private fun adaptReplacementEol(
        newText: String,
        replacedSlice: String,
        fullOriginal: String,
        preserveSpanLineEnding: Boolean,
    ): String {
        if (!preserveSpanLineEnding) return newText
        // If caller explicitly put CRLF or CR in newText, respect it verbatim.
        if (newText.contains("\r\n") || newText.contains('\r')) return newText
        if (!newText.contains('\n')) return newText
        val spanEol = detect(replacedSlice).takeIf { it != EOL_NONE } ?: detect(fullOriginal)
        return when (spanEol) {
            EOL_CRLF -> newText.replace("\n", "\r\n")
            EOL_CR -> newText.replace("\n", "\r")
            EOL_MIXED -> {
                val originalTerminators = extractLineTerminators(replacedSlice)
                if (originalTerminators.isEmpty()) {
                    newText
                } else {
                    val sb = StringBuilder(newText.length + originalTerminators.size)
                    var breakIdx = 0
                    for (ch in newText) {
                        if (ch == '\n') {
                            val eol = if (breakIdx < originalTerminators.size) {
                                originalTerminators[breakIdx]
                            } else {
                                originalTerminators.last()
                            }
                            sb.append(eol)
                            breakIdx++
                        } else {
                            sb.append(ch)
                        }
                    }
                    sb.toString()
                }
            }
            else -> newText
        }
    }

    private const val MAX_REPORTED_MATCH_LINES = 20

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
