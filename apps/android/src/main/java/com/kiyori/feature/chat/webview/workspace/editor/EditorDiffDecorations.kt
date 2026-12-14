package com.kiyori.feature.chat.webview.workspace.editor

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.regex.Pattern

/** 差异渲染行语义（与 CanvasCodeEditorView 共享渲染与语法高亮管线）。 */
enum class EditorDiffLineKind {
    CONTEXT,
    ADDED,
    REMOVED,
    HUNK,
}

/** 差异模式中每一逻辑行的元数据（旧/新双行号与变更类型）。 */
data class EditorDiffLineMeta(
    val kind: EditorDiffLineKind,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

/** 编辑器查找命中区间（闭开区间 [start, end)）。 */
data class EditorSearchMatch(
    val start: Int,
    val end: Int,
)

/** 纯文本编辑变换结果，便于在单测与 NativeCodeEditor 中复用。 */
data class EditorTextTransformResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
    val extractedText: String? = null,
)

/**
 * MT 管理器 + VS Code 风格的代码编辑命令与查找/括号匹配引擎（纯逻辑无 Android UI 依赖）。
 */
object EditorCodeOperations {
    private const val MAX_BRACKET_SCAN_CHARS = 20_000

    private val openingBrackets = charArrayOf('(', '{', '[', '<')
    private val closingBrackets = charArrayOf(')', '}', ']', '>')

    fun findMatchingBracket(text: CharSequence, cursorOffset: Int): Pair<Int, Int>? {
        val len = text.length
        if (len < 2) return null
        val candidates = intArrayOf(cursorOffset, cursorOffset - 1)
        for (pos in candidates) {
            if (pos !in 0 until len) continue
            val ch = text[pos]
            val openIdx = openingBrackets.indexOf(ch)
            if (openIdx >= 0) {
                val closeCh = closingBrackets[openIdx]
                var depth = 0
                val limit = (pos + MAX_BRACKET_SCAN_CHARS).coerceAtMost(len - 1)
                for (i in pos..limit) {
                    val c = text[i]
                    if (c == ch) depth++
                    else if (c == closeCh) {
                        depth--
                        if (depth == 0) return pos to i
                    }
                }
                return null
            }
            val closeIdx = closingBrackets.indexOf(ch)
            if (closeIdx >= 0) {
                val openCh = openingBrackets[closeIdx]
                var depth = 0
                val limit = (pos - MAX_BRACKET_SCAN_CHARS).coerceAtLeast(0)
                for (i in pos downTo limit) {
                    val c = text[i]
                    if (c == ch) depth++
                    else if (c == openCh) {
                        depth--
                        if (depth == 0) return i to pos
                    }
                }
                return null
            }
        }
        return null
    }

    fun findAllMatches(
        text: String,
        query: String,
        ignoreCase: Boolean = true,
        useRegex: Boolean = false,
        wholeWord: Boolean = false,
    ): List<EditorSearchMatch> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()
        val patternText = when {
            useRegex && wholeWord -> "\\b(?:$query)\\b"
            useRegex -> query
            wholeWord -> "\\b${Pattern.quote(query)}\\b"
            else -> Pattern.quote(query)
        }
        val flags = if (ignoreCase) {
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.MULTILINE
        } else {
            Pattern.MULTILINE
        }
        val compiled = runCatching { Pattern.compile(patternText, flags) }.getOrNull() ?: return emptyList()
        val matcher = compiled.matcher(text)
        val results = ArrayList<EditorSearchMatch>()
        while (matcher.find()) {
            val s = matcher.start()
            val e = matcher.end()
            if (e > s) {
                results.add(EditorSearchMatch(s, e))
                if (results.size >= 10_000) break
            } else if (matcher.hitEnd()) {
                break
            }
        }
        return results
    }

    fun replaceAllMatches(
        text: String,
        query: String,
        replacement: String,
        ignoreCase: Boolean = true,
        useRegex: Boolean = false,
        wholeWord: Boolean = false,
    ): Pair<String, Int> {
        val matches = findAllMatches(text, query, ignoreCase, useRegex, wholeWord)
        if (matches.isEmpty()) return text to 0
        if (useRegex) {
            val patternText = if (wholeWord) "\\b(?:$query)\\b" else query
            val flags = if (ignoreCase) {
                Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.MULTILINE
            } else {
                Pattern.MULTILINE
            }
            val compiled = runCatching { Pattern.compile(patternText, flags) }.getOrNull() ?: return text to 0
            val replaced = runCatching { compiled.matcher(text).replaceAll(replacement) }.getOrNull() ?: return text to 0
            return replaced to matches.size
        }
        val sb = StringBuilder(text.length)
        var cursor = 0
        for (match in matches) {
            sb.append(text, cursor, match.start)
            sb.append(replacement)
            cursor = match.end
        }
        sb.append(text, cursor, text.length)
        return sb.toString() to matches.size
    }

    private fun lineBoundsForSelection(text: String, selStart: Int, selEnd: Int): Pair<Int, Int> {
        val s = minOf(selStart, selEnd).coerceIn(0, text.length)
        val e = maxOf(selStart, selEnd).coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (s - 1).coerceAtLeast(0)).let { if (s == 0 || it < 0) 0 else it + 1 }
        val effectiveEnd = if (e > s && e > 0 && text[e - 1] == '\n') e - 1 else e
        val nextNewline = text.indexOf('\n', effectiveEnd)
        val lineEnd = if (nextNewline < 0) text.length else nextNewline
        return lineStart to lineEnd
    }

    fun copyCurrentLine(text: String, selStart: Int, selEnd: Int): String {
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        return text.substring(lineStart, lineEnd)
    }

    fun cutCurrentLine(text: String, selStart: Int, selEnd: Int): EditorTextTransformResult {
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val extracted = text.substring(lineStart, lineEnd)
        val deleted = deleteCurrentLine(text, selStart, selEnd)
        return deleted.copy(extractedText = extracted)
    }

    fun deleteCurrentLine(text: String, selStart: Int, selEnd: Int): EditorTextTransformResult {
        if (text.isEmpty()) return EditorTextTransformResult("", 0, 0)
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val removeStart: Int
        val removeEnd: Int
        when {
            lineEnd < text.length -> {
                removeStart = lineStart
                removeEnd = lineEnd + 1
            }
            lineStart > 0 -> {
                removeStart = lineStart - 1
                removeEnd = lineEnd
            }
            else -> {
                removeStart = 0
                removeEnd = text.length
            }
        }
        val updated = text.removeRange(removeStart, removeEnd)
        val nextCursor = removeStart.coerceIn(0, updated.length)
        return EditorTextTransformResult(updated, nextCursor, nextCursor)
    }

    fun clearCurrentLine(text: String, selStart: Int, selEnd: Int): EditorTextTransformResult {
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val updated = text.replaceRange(lineStart, lineEnd, "")
        return EditorTextTransformResult(updated, lineStart, lineStart)
    }

    fun replaceCurrentLine(
        text: String,
        selStart: Int,
        selEnd: Int,
        replacement: String,
    ): EditorTextTransformResult {
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val normalized = replacement.replace("\r\n", "\n").replace('\r', '\n')
        val updated = text.replaceRange(lineStart, lineEnd, normalized)
        val nextCursor = lineStart + normalized.length
        return EditorTextTransformResult(updated, nextCursor, nextCursor)
    }

    fun duplicateCurrentLine(text: String, selStart: Int, selEnd: Int): EditorTextTransformResult {
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val block = text.substring(lineStart, lineEnd)
        val inserted = "\n$block"
        val updated = text.substring(0, lineEnd) + inserted + text.substring(lineEnd)
        val nextCursor = lineEnd + inserted.length
        return EditorTextTransformResult(updated, nextCursor, nextCursor)
    }

    fun moveLine(text: String, selStart: Int, selEnd: Int, up: Boolean): EditorTextTransformResult {
        val (lineStart, lineEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val block = text.substring(lineStart, lineEnd)
        if (up) {
            if (lineStart <= 0) return EditorTextTransformResult(text, selStart, selEnd)
            val prevLineEnd = lineStart - 1
            val prevLineStart = text.lastIndexOf('\n', (prevLineEnd - 1).coerceAtLeast(0))
                .let { if (prevLineEnd == 0 || it < 0) 0 else it + 1 }
            val prevLine = text.substring(prevLineStart, prevLineEnd)
            val updated = buildString(text.length) {
                append(text, 0, prevLineStart)
                append(block)
                append('\n')
                append(prevLine)
                append(text, lineEnd, text.length)
            }
            val delta = prevLineStart - lineStart
            return EditorTextTransformResult(
                text = updated,
                selectionStart = (selStart + delta).coerceIn(0, updated.length),
                selectionEnd = (selEnd + delta).coerceIn(0, updated.length),
            )
        } else {
            if (lineEnd >= text.length) return EditorTextTransformResult(text, selStart, selEnd)
            val nextLineStart = lineEnd + 1
            val nextLineEnd = text.indexOf('\n', nextLineStart).let { if (it < 0) text.length else it }
            val nextLine = text.substring(nextLineStart, nextLineEnd)
            val updated = buildString(text.length) {
                append(text, 0, lineStart)
                append(nextLine)
                append('\n')
                append(block)
                append(text, nextLineEnd, text.length)
            }
            val delta = nextLine.length + 1
            return EditorTextTransformResult(
                text = updated,
                selectionStart = (selStart + delta).coerceIn(0, updated.length),
                selectionEnd = (selEnd + delta).coerceIn(0, updated.length),
            )
        }
    }

    fun transformCase(
        text: String,
        selStart: Int,
        selEnd: Int,
        uppercase: Boolean,
    ): EditorTextTransformResult {
        val s = minOf(selStart, selEnd).coerceIn(0, text.length)
        val e = maxOf(selStart, selEnd).coerceIn(0, text.length)
        val (targetStart, targetEnd) = if (s < e) s to e else lineBoundsForSelection(text, s, e)
        val original = text.substring(targetStart, targetEnd)
        val transformed = if (uppercase) original.uppercase(Locale.ROOT) else original.lowercase(Locale.ROOT)
        val updated = text.replaceRange(targetStart, targetEnd, transformed)
        return EditorTextTransformResult(updated, targetStart, targetStart + transformed.length)
    }

    fun adjustIndent(
        text: String,
        selStart: Int,
        selEnd: Int,
        increase: Boolean,
        indentUnit: String = "    ",
    ): EditorTextTransformResult {
        val (blockStart, blockEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val block = text.substring(blockStart, blockEnd)
        val lines = block.split('\n')
        val transformedLines = lines.map { line ->
            if (increase) {
                indentUnit + line
            } else {
                when {
                    line.startsWith(indentUnit) -> line.removePrefix(indentUnit)
                    line.startsWith('\t') -> line.drop(1)
                    else -> {
                        var spaces = 0
                        while (spaces < indentUnit.length && spaces < line.length && line[spaces] == ' ') spaces++
                        line.drop(spaces)
                    }
                }
            }
        }
        val replaced = transformedLines.joinToString("\n")
        val updated = text.replaceRange(blockStart, blockEnd, replaced)
        return EditorTextTransformResult(updated, blockStart, blockStart + replaced.length)
    }

    fun toggleLineComment(
        text: String,
        selStart: Int,
        selEnd: Int,
        language: String,
    ): EditorTextTransformResult {
        val (blockStart, blockEnd) = lineBoundsForSelection(text, selStart, selEnd)
        val block = text.substring(blockStart, blockEnd)
        val lines = block.split('\n')
        val lang = language.lowercase(Locale.ROOT)
        if (lang in setOf("html", "htm", "xml", "svg")) {
            val nonBlank = lines.filter { it.isNotBlank() }
            val allCommented = nonBlank.isNotEmpty() && nonBlank.all {
                val trimmed = it.trim()
                trimmed.startsWith("<!--") && trimmed.endsWith("-->")
            }
            val replaced = lines.joinToString("\n") { line ->
                if (line.isBlank()) line
                else if (allCommented) {
                    val indent = line.takeWhile { it == ' ' || it == '\t' }
                    val inner = line.trim().removePrefix("<!--").removeSuffix("-->").trim()
                    indent + inner
                } else {
                    val indent = line.takeWhile { it == ' ' || it == '\t' }
                    "$indent<!-- ${line.trim()} -->"
                }
            }
            val updated = text.replaceRange(blockStart, blockEnd, replaced)
            return EditorTextTransformResult(updated, blockStart, blockStart + replaced.length)
        }
        val prefix = when (lang) {
            "python", "py", "sh", "bash", "shell", "yaml", "yml", "toml", "ruby", "rb", "ini", "dockerfile" -> "#"
            "sql", "lua" -> "--"
            else -> "//"
        }
        val nonBlank = lines.filter { it.isNotBlank() }
        val allCommented = nonBlank.isNotEmpty() && nonBlank.all { it.trimStart().startsWith(prefix) }
        val replaced = lines.joinToString("\n") { line ->
            if (line.isBlank()) line
            else if (allCommented) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }
                val rest = line.drop(indent.length).removePrefix(prefix)
                indent + if (rest.startsWith(" ")) rest.drop(1) else rest
            } else {
                val indent = line.takeWhile { it == ' ' || it == '\t' }
                "$indent$prefix ${line.drop(indent.length)}"
            }
        }
        val updated = text.replaceRange(blockStart, blockEnd, replaced)
        return EditorTextTransformResult(updated, blockStart, blockStart + replaced.length)
    }

    fun formatCode(code: String, language: String): String {
        val lang = language.lowercase(Locale.ROOT)
        if (lang == "json") {
            val trimmed = code.trim()
            return runCatching {
                when {
                    trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                    trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                    else -> code
                }
            }.getOrDefault(code)
        }
        return CodeFormatter.format(code, lang)
    }

    fun minifyCode(code: String, language: String): String {
        val lang = language.lowercase(Locale.ROOT)
        return when (lang) {
            "json" -> {
                val trimmed = code.trim()
                runCatching {
                    when {
                        trimmed.startsWith("{") -> JSONObject(trimmed).toString()
                        trimmed.startsWith("[") -> JSONArray(trimmed).toString()
                        else -> code
                    }
                }.getOrDefault(code)
            }
            "css" -> code
                .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
                .replace(Regex("\\s+"), " ")
                .replace(Regex("\\s*([{}:;,])\\s*"), "$1")
                .trim()
            "html", "htm", "xml", "svg" -> code
                .replace(Regex("<!--[\\s\\S]*?-->"), "")
                .replace(Regex(">\\s+<"), "><")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
            else -> code.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
        }
    }
}
