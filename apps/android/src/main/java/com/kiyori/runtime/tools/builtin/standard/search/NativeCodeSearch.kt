package com.kiyori.runtime.tools.builtin.standard.search

import com.ai.assistance.operit.core.tools.GrepResultData
import com.kiyori.platform.search.KiyoriNativeSearch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class CodeSearchMatch(
    val filePath: String,
    val line: GrepResultData.LineMatch,
    val matchCount: Int = 1
)

internal data class NativeCodeSearchResult(val matches: List<CodeSearchMatch>, val filesSearched: Int)

internal object NativeCodeSearch {
    fun validateTarget(target: CodeSearchTarget, environment: String): Boolean {
        val file = File(target.searchPath)
        check(file.exists()) {
            val advice = if (environment == "android") {
                "For Ubuntu paths such as /root/... or /home/..., explicitly set environment=linux."
            } else {
                "Check the active Linux file system and file path."
            }
            "Search path does not exist or is inaccessible in $environment: ${target.displayPath}. " +
                "Confirm it with file_exists/list_files using the same environment. $advice"
        }
        val isFile = file.isFile
        check(isFile || file.isDirectory) { "Search path must be a regular file or directory: ${target.displayPath}" }
        check(file.canRead()) { "Search path is not readable in $environment: ${target.displayPath}" }
        return isFile
    }

    suspend fun search(
        target: CodeSearchTarget,
        pattern: String,
        filePattern: String,
        caseInsensitive: Boolean,
        contextLines: Int,
        maxResults: Int
    ): NativeCodeSearchResult = withContext(Dispatchers.IO) {
        val output = KiyoriNativeSearch.search(
            path = target.searchPath,
            patterns = arrayOf(pattern),
            filePattern = filePattern,
            caseInsensitive = caseInsensitive,
            literal = false,
            contextLines = contextLines.coerceAtLeast(0),
            maxResults = maxResults
        )
        val json = JSONObject(output)
        check(json.optBoolean("success", false)) {
            json.optString("error").ifBlank { "native ripgrep search failed" }
                .replace(target.searchPath, target.displayPath)
        }
        val matches = buildList {
            val blocks = json.optJSONArray("blocks") ?: return@buildList
            for (index in 0 until blocks.length()) {
                val block = blocks.optJSONObject(index) ?: continue
                add(CodeSearchMatch(
                    filePath = target.displayFilePath(block.optString("filePath")),
                    line = GrepResultData.LineMatch(
                        lineNumber = block.optInt("firstMatchLine", 0),
                        lineContent = block.optString("lineContent"),
                        matchContext = block.optString("matchContext")
                    ),
                    matchCount = block.optInt("matchCount", 1).coerceAtLeast(1)
                ))
            }
        }
        NativeCodeSearchResult(matches, json.optInt("filesSearched", 0))
    }
}

internal fun List<CodeSearchMatch>.groupByFile(): List<GrepResultData.FileMatch> =
    groupBy(CodeSearchMatch::filePath, CodeSearchMatch::line).map { (path, lines) ->
        GrepResultData.FileMatch(path, lines)
    }
