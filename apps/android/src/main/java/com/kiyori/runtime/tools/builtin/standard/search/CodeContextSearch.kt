package com.kiyori.runtime.tools.builtin.standard.search

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.FilePartContentData
import com.ai.assistance.operit.core.tools.GrepResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.runtime.tools.ToolProgressBus
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONException
import org.json.JSONObject

internal class CodeContextSearch(
    private val context: Context,
    private val readFilePart: suspend (AITool) -> ToolResult,
    private val runModel: suspend (String) -> String = { runCodeSearchModel(context, it) },
    private val scan: (suspend (CodeSearchTarget, String, String) -> List<CodeSearchMatch>)? = null,
    private val scanWithStats: suspend (CodeSearchTarget, String, String) -> NativeCodeSearchResult = { target, query, filePattern ->
        if (scan != null) {
            val matches = scan.invoke(target, query, filePattern)
            NativeCodeSearchResult(matches, matches.map(CodeSearchMatch::filePath).distinct().size)
        } else {
            NativeCodeSearch.search(target, query, filePattern, caseInsensitive = true, contextLines = 3, maxResults = 30)
        }
    }
) {
    private data class Candidate(
        val match: CodeSearchMatch,
        val query: String,
        val round: Int,
        val expanded: ParsedBlock? = null,
    ) {
        val location get() = match.filePath to match.line.lineNumber
    }

    private data class NumberedLine(val matched: Boolean, val text: String, val clippedPrefix: String? = null) {
        fun merge(other: NumberedLine): NumberedLine {
            check(clippedPrefix != "" && other.clippedPrefix != "") { "No visible text to verify the clipped line" }
            val complete = when {
                text == other.text -> if (clippedPrefix == null) this else other
                clippedPrefix != null && other.extendsPrefix(clippedPrefix) -> other
                other.clippedPrefix != null && extendsPrefix(other.clippedPrefix) -> this
                else -> error("Search context changed while reading the selected lines")
            }
            return complete.copy(matched = matched || other.matched)
        }

        private fun extendsPrefix(prefix: String): Boolean =
            clippedPrefix?.startsWith(prefix) ?: (text.length > prefix.length && text.startsWith(prefix))
    }

    private data class ParsedBlock(
        val firstMatchLine: Int,
        val lineContent: String,
        val lines: TreeMap<Int, NumberedLine>,
        val omittedBefore: Boolean,
        val omittedAfter: Boolean,
        val selectionOrder: Int,
    ) {
        val minLine get() = lines.firstKey()
        val maxLine get() = lines.lastKey()
    }

    suspend fun search(
        toolName: String,
        path: String,
        environment: String,
        intent: String,
        filePattern: String,
        maxResults: Int,
        readFilePartForSearch: (suspend (AITool) -> ToolResult)? = null,
        targetForRound: suspend (Int) -> CodeSearchTarget
    ): GrepResultData {
        ToolProgressBus.update(toolName, 0f, "Preparing search...")
        val useEnglish = LocaleUtils.getCurrentLanguage(context).startsWith("en", ignoreCase = true)
        val initialQuery = listOf(intent.take(60)).filter { it.isNotBlank() }
        var queries = normalizeQueries(initialQuery).ifEmpty { initialQuery }
        val candidates = LinkedHashMap<Pair<String, Int>, Candidate>()
        val maxFilesSearched = AtomicInteger(0)

        for (round in 1..3) {
            val base = 0.1f + (round - 1) * 0.25f
            val runnableQueries = queries.filter { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.isSuccess }
            val batch = if (runnableQueries.isEmpty()) {
                emptyList()
            } else {
                searchRound(toolName, targetForRound(round), runnableQueries, filePattern, round, base, maxFilesSearched)
            }
            val digestCandidates = batch.take(24)
            val planPrompt = FunctionalPrompts.grepContextRefineWithReadPrompt(
                intent = intent,
                displayPath = path,
                filePattern = filePattern,
                lastRoundDigest = digest(digestCandidates, 800),
                maxRead = 8,
                useEnglish = useEnglish
            )
            ToolProgressBus.update(toolName, base + 0.2f, "Planning next steps (round $round/3)...")
            val plan = modelObject(runModel(planPrompt))
            val nextQueries = normalizeQueries(plannedQueries(plan)).take(8)
            if (nextQueries.isNotEmpty()) queries = nextQueries
            val selectedForRead = ids(plan, "read").distinct().mapNotNull(digestCandidates::getOrNull).take(8)
            val snippets = if (selectedForRead.isEmpty()) {
                emptyMap()
            } else {
                ToolProgressBus.update(toolName, base + 0.2f, "Reading selected snippets (round $round/3)...")
                readSnippets(selectedForRead, environment, readFilePartForSearch ?: readFilePart)
            }
            for (candidate in batch) {
                val location = candidate.location
                if (location !in candidates) {
                    candidates[location] = snippets[candidate] ?: candidate
                }
            }
            ToolProgressBus.update(toolName, base + 0.25f, "Prepared next steps")
        }

        val selected = if (candidates.isEmpty()) {
            emptyList()
        } else {
            val allCandidates = candidates.values.toList()
            val shown = allCandidates.take(60)
            val selectionPrompt = FunctionalPrompts.grepContextSelectPrompt(
                intent = intent,
                displayPath = path,
                candidatesDigest = digest(shown, 1000),
                maxResults = maxResults,
                useEnglish = useEnglish
            )
            ToolProgressBus.update(toolName, 0.85f, "Selecting most relevant matches...")
            val selectedIds = ids(modelObject(runModel(selectionPrompt)), "selected")
            // 模型 ID 只对应此次发出的候选摘要。去重后再应用返回上限。
            if (selectedIds.isEmpty()) {
                allCandidates.take(maxResults)
            } else {
                selectedIds.distinct().mapNotNull(shown::getOrNull).take(maxResults)
            }
        }

        val mergedMatches = mergeOverlappingMatches(selected)
        val filesSearched = maxOf(maxFilesSearched.get(), mergedMatches.size)
        ToolProgressBus.update(toolName, 1f, "Search completed, found ${selected.size}")
        return GrepResultData(path, intent, mergedMatches, selected.size, filesSearched, environment)
    }

    private suspend fun searchRound(
        toolName: String,
        target: CodeSearchTarget,
        queries: List<String>,
        filePattern: String,
        round: Int,
        progressBase: Float,
        maxFilesSearched: AtomicInteger
    ): List<Candidate> = coroutineScope {
        val completedQueries = AtomicInteger()
        val batches = queries.map { query ->
            async {
                val result = scanWithStats(target, query, filePattern)
                maxFilesSearched.accumulateAndGet(result.filesSearched, ::maxOf)
                val completed = completedQueries.incrementAndGet()
                ToolProgressBus.update(
                    toolName,
                    progressBase + 0.2f * completed / queries.size,
                    "Searching (round $round/3) (query $completed/${queries.size})"
                )
                result.matches.take(30).map { Candidate(it, query, round) }
            }
        }.awaitAll()

        val seen = HashSet<Triple<String, Int, String>>()
        batches.flatten().filter { candidate ->
            val match = candidate.match
            seen.add(Triple(match.filePath, match.line.lineNumber, match.line.matchContext.orEmpty().take(120)))
        }
    }

    /**
     * 同一文件内来自多轮查询或片段扩读的候选经常在行号区间上重叠（例如 1-6 与 4-9）。
     * 对带行号的上下文按文件合并重叠或相邻区间，消除重复块并保留所有命中行标记。
     */
    private fun mergeOverlappingMatches(matches: List<Candidate>): List<GrepResultData.FileMatch> {
        if (matches.isEmpty()) return emptyList()
        return matches.groupBy { it.match.filePath }.map { (filePath, group) ->
            // groupBy 保留首次选中文件的顺序。文件内只在求并集时按源行排序。
            val parsed = group.mapIndexedNotNull { index, candidate ->
                // 已核完整的源行也可能以三个点结尾，不能再按原生预览的裁剪规则解释。
                candidate.expanded?.copy(selectionOrder = index) ?: parseNumberedBlock(candidate.match.line, index)
            }
            if (parsed.size <= 1 || parsed.size != group.size) {
                GrepResultData.FileMatch(filePath, group.map { it.match.line })
            } else {
                val sorted = parsed.sortedWith(compareBy<ParsedBlock> { it.minLine }.thenBy { it.maxLine })
                val merged = mutableListOf<ParsedBlock>()
                for (block in sorted) {
                    val last = merged.lastOrNull()
                    if (last != null && block.minLine - 1 <= last.maxLine) {
                        for ((lineNum, lineEntry) in block.lines) {
                            val existing = last.lines[lineNum]
                            last.lines[lineNum] = existing?.merge(lineEntry) ?: lineEntry
                        }
                        val first = if (last.firstMatchLine <= block.firstMatchLine) last else block
                        merged[merged.lastIndex] = last.copy(
                            firstMatchLine = first.firstMatchLine,
                            lineContent = first.lineContent,
                            selectionOrder = minOf(last.selectionOrder, block.selectionOrder),
                            omittedBefore = last.omittedBefore || block.omittedBefore,
                            omittedAfter = last.omittedAfter || block.omittedAfter,
                        )
                    } else {
                        merged.add(block)
                    }
                }
                GrepResultData.FileMatch(filePath, merged.sortedBy { it.selectionOrder }.map(::renderMergedBlock))
            }
        }
    }

    private fun parseLine(raw: String): Pair<Int, NumberedLine>? {
        val pipe = raw.indexOf('|')
        if (pipe <= 0) return null
        val number = raw.substring(0, pipe).trim().toIntOrNull()?.takeIf { it > 0 } ?: return null
        val marker = raw.getOrNull(pipe + 1)
        if (marker != ' ' && marker != '>') return null
        return number to NumberedLine(marker == '>', raw.substring(pipe + 2))
    }

    private fun parseNumberedBlock(lineMatch: GrepResultData.LineMatch, selectionOrder: Int = 0): ParsedBlock? {
        val contextText = lineMatch.matchContext ?: return null
        if (contextText.isBlank()) return null
        val rows = contextText.lines()
        // 原生预览按 Unicode 标量裁行和整块。普通源码中形如 "..." 的结尾仍须全文相等。
        val clippedBlock = contextText.endsWith("...") && contextText.codePointCount(0, contextText.length) == 4003
        val lines = TreeMap<Int, NumberedLine>()
        for ((index, rawLine) in rows.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed == "--" || trimmed == "...") continue
            val (number, line) = parseLine(rawLine) ?: return null
            if (lines.isNotEmpty() && number <= lines.lastKey()) return null
            val prefix = if (line.text.endsWith("...")) {
                val visible = line.text.dropLast(3)
                val count = visible.codePointCount(0, visible.length)
                when {
                    // 整块预算可能恰好截在单行省略号的第一或第二个点，最多只有 400 个原文标量。
                    clippedBlock && index == rows.lastIndex -> visible.take(visible.offsetByCodePoints(0, minOf(400, count)))
                    count == 400 -> visible
                    else -> null
                }
            } else null
            lines[number] = line.copy(clippedPrefix = prefix)
        }
        if (lines.entries.firstOrNull { it.value.matched }?.key != lineMatch.lineNumber) return null
        return ParsedBlock(
            firstMatchLine = lineMatch.lineNumber,
            lineContent = lineMatch.lineContent,
            lines = lines,
            omittedBefore = rows.first().trim() == "...",
            omittedAfter = rows.last().trim() == "..." || clippedBlock,
            selectionOrder = selectionOrder,
        )
    }

    private fun renderMergedBlock(block: ParsedBlock): GrepResultData.LineMatch {
        val width = maxOf(6, block.maxLine.toString().length)
        val rendered = buildString {
            if (block.omittedBefore) append("...\n")
            var previousLine: Int? = null
            for ((lineNum, entry) in block.lines) {
                if (previousLine != null) {
                    append('\n')
                    if (lineNum > previousLine + 1) {
                        append("--\n")
                    }
                }
                append(lineNum.toString().padStart(width, ' '))
                append(if (entry.matched) "|>" else "| ")
                append(entry.text)
                previousLine = lineNum
            }
            if (block.omittedAfter) append("\n...")
        }
        return GrepResultData.LineMatch(
            lineNumber = block.firstMatchLine,
            lineContent = block.lineContent,
            matchContext = rendered
        )
    }

    private suspend fun readSnippets(
        candidates: List<Candidate>,
        environment: String,
        readFilePart: suspend (AITool) -> ToolResult
    ): Map<Candidate, Candidate> =
        buildMap {
            for (candidate in candidates) {
                val match = candidate.match
                val start = maxOf(1, match.line.lineNumber - 25)
                val end = (match.line.lineNumber.toLong() + 25).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val params = buildList {
                    add(ToolParameter("path", match.filePath))
                    add(ToolParameter("start_line", start.toString()))
                    add(ToolParameter("end_line", end.toString()))
                    if (environment == "linux") add(ToolParameter("environment", environment))
                }
                val read = readFilePart(AITool("read_file_part", params))
                if (!read.success) continue
                val part = read.result as? FilePartContentData
                val original = parseNumberedBlock(match.line)
                if (original == null) {
                    // 无编号的历史输入沿用原路径。残缺的编号块不能按文本中心重新推算命中。
                    check(match.line.matchContext.orEmpty().lineSequence().none {
                        it.substringBefore('|', "").trim().toIntOrNull() != null
                    }) { "Search preview has no reliable first match" }
                    if (part != null && part.content.isNotBlank()) {
                        put(candidate, candidate.copy(match = match.copy(line = match.line.copy(matchContext = part.content))))
                    }
                    continue
                }
                check(part != null && part.path == match.filePath && part.env == environment) {
                    "Selected snippet belongs to a different file or environment"
                }
                expandBlock(original, part, start, end)
                put(candidate, candidate.copy(match = match.copy(line = renderMergedBlock(original)), expanded = original))
            }
        }

    private fun expandBlock(block: ParsedBlock, part: FilePartContentData, start: Int, end: Int) {
        // 两种读取器均返回零基起点、一基末行。尾注及半行不能作为正文回填。
        val rows = part.content.lines()
        check(part.startLine == start - 1 && part.endLine == minOf(end, part.totalLines) &&
            block.firstMatchLine in start..part.endLine && block.maxLine <= part.totalLines &&
            rows.size == part.endLine - part.startLine
        ) { "Selected snippet is incomplete or outside the requested range" }
        for ((index, raw) in rows.withIndex()) {
            val (number, line) = checkNotNull(parseLine(raw)) { "Incomplete numbered line in selected snippet" }
            check(number == start + index && !line.matched) { "Unexpected line or marker in selected snippet" }
            block.lines[number] = block.lines[number]?.merge(line) ?: line
        }
    }

    private fun digest(candidates: List<Candidate>, maxCharsPerItem: Int): String {
        if (candidates.isEmpty()) return "(no matches)"
        return buildString {
            candidates.forEachIndexed { index, candidate ->
                val match = candidate.match
                append("#").append(index)
                    .append(" file=").append(match.filePath)
                    .append(" line=").append(match.line.lineNumber)
                    .append(" round=").append(candidate.round)
                    .append(" query=\"").append(candidate.query.replace("\"", "'")).append("\"\n")
                append((match.line.matchContext ?: match.line.lineContent).trim().take(maxCharsPerItem))
                    .append("\n\n")
            }
        }.trim()
    }

    private fun modelObject(text: String): JSONObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            JSONObject(text.substring(start, end + 1))
        } catch (_: JSONException) {
            null
        }
    }

    private fun plannedQueries(plan: JSONObject?): List<String> {
        val values = plan?.optJSONArray("queries") ?: return emptyList()
        return List(values.length()) { values.optString(it, "") }
    }

    private fun ids(plan: JSONObject?, key: String): List<Int> {
        val values = plan?.optJSONArray(key) ?: return emptyList()
        return List(values.length()) { values.optInt(it, -1) }.filter { it >= 0 }
    }

    private fun normalizeQueries(queries: List<String>): List<String> = queries.map(String::trim).filter { query ->
        query.isNotEmpty() && !(query.length >= 3 && query.all { it == '.' }) && !query.all { it == '…' }
    }.distinct()
}

private suspend fun runCodeSearchModel(context: Context, prompt: String): String {
    val service = EnhancedAIService.getAIServiceForFunction(context, FunctionType.GREP)
    val config = FunctionalConfigManager(context)
    config.initializeIfNeeded()
    val mapping = config.getConfigMappingForFunction(FunctionType.GREP)
    val modelParameters = ModelConfigManager(context).getModelParametersForConfig(mapping.configId)
    val text = StringBuilder()
    service.sendMessage(
        context = context,
        chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
        modelParameters = modelParameters,
        enableThinking = false,
        stream = false,
        availableTools = null
    ).collect { text.append(it) }
    return text.toString().trim()
}
