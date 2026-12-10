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
    private data class Candidate(val match: CodeSearchMatch, val query: String, val round: Int) {
        val location get() = match.filePath to match.line.lineNumber
    }

    private data class NumberedLine(val matched: Boolean, val text: String)

    private data class ParsedBlock(
        val firstMatchLine: Int,
        val lineContent: String,
        val minLine: Int,
        val maxLine: Int,
        val lines: TreeMap<Int, NumberedLine>
    )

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
                    val match = candidate.match
                    val snippet = snippets[location]
                    candidates[location] = if (snippet.isNullOrBlank()) {
                        candidate
                    } else {
                        candidate.copy(match = match.copy(line = match.line.copy(matchContext = snippet)))
                    }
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

        val mergedMatches = mergeOverlappingMatches(selected.map(Candidate::match))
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
    internal fun mergeOverlappingMatches(matches: List<CodeSearchMatch>): List<GrepResultData.FileMatch> {
        if (matches.isEmpty()) return emptyList()
        return matches.groupBy(CodeSearchMatch::filePath, CodeSearchMatch::line).map { (filePath, lineMatches) ->
            val parsed = lineMatches.map { it to parseNumberedBlock(it) }
            if (parsed.size <= 1 || parsed.any { it.second == null }) {
                GrepResultData.FileMatch(filePath, lineMatches)
            } else {
                val sorted = parsed.mapNotNull { it.second }.sortedWith(compareBy<ParsedBlock> { it.minLine }.thenBy { it.maxLine })
                val merged = mutableListOf<ParsedBlock>()
                for (block in sorted) {
                    val last = merged.lastOrNull()
                    if (last != null && block.minLine <= last.maxLine + 1) {
                        for ((lineNum, lineEntry) in block.lines) {
                            val existing = last.lines[lineNum]
                            if (existing == null) {
                                last.lines[lineNum] = lineEntry
                            } else {
                                last.lines[lineNum] = NumberedLine(
                                    matched = existing.matched || lineEntry.matched,
                                    text = existing.text.ifEmpty { lineEntry.text }
                                )
                            }
                        }
                        merged[merged.lastIndex] = last.copy(
                            firstMatchLine = minOf(last.firstMatchLine, block.firstMatchLine),
                            maxLine = maxOf(last.maxLine, block.maxLine)
                        )
                    } else {
                        merged.add(block)
                    }
                }
                GrepResultData.FileMatch(filePath, merged.map(::renderMergedBlock))
            }
        }
    }

    private fun parseNumberedBlock(lineMatch: GrepResultData.LineMatch): ParsedBlock? {
        val contextText = lineMatch.matchContext ?: return null
        if (contextText.isBlank()) return null
        val lines = TreeMap<Int, NumberedLine>()
        for (rawLine in contextText.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed == "--" || trimmed == "...") continue
            val pipeIndex = rawLine.indexOf('|')
            if (pipeIndex <= 0) return null
            val lineNum = rawLine.substring(0, pipeIndex).trim().toIntOrNull() ?: return null
            val afterPipe = rawLine.substring(pipeIndex + 1)
            val isMarked = afterPipe.startsWith(">")
            val text = when {
                isMarked -> afterPipe.substring(1)
                afterPipe.startsWith(" ") -> afterPipe.substring(1)
                else -> afterPipe
            }
            val existing = lines[lineNum]
            lines[lineNum] = NumberedLine(
                matched = (existing?.matched == true) || isMarked || lineNum == lineMatch.lineNumber,
                text = text
            )
        }
        if (lines.isEmpty()) return null
        return ParsedBlock(
            firstMatchLine = lineMatch.lineNumber,
            lineContent = lineMatch.lineContent,
            minLine = lines.firstKey(),
            maxLine = lines.lastKey(),
            lines = lines
        )
    }

    private fun renderMergedBlock(block: ParsedBlock): GrepResultData.LineMatch {
        val width = maxOf(6, block.maxLine.toString().length)
        val rendered = buildString {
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
    ): Map<Pair<String, Int>, String> =
        buildMap {
            for (candidate in candidates) {
                val match = candidate.match
                val params = buildList {
                    add(ToolParameter("path", match.filePath))
                    add(ToolParameter("start_line", maxOf(1, match.line.lineNumber - 25).toString()))
                    add(ToolParameter("end_line", (match.line.lineNumber + 25).toString()))
                    if (environment == "linux") add(ToolParameter("environment", environment))
                }
                val read = readFilePart(AITool("read_file_part", params))
                val content = (read.result as? FilePartContentData)?.content
                val snippet = if (read.success && !content.isNullOrBlank()) content else match.line.matchContext
                if (snippet != null) put(candidate.location, snippet)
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
