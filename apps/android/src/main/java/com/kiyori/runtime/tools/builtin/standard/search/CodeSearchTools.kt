package com.kiyori.runtime.tools.builtin.standard.search

import com.ai.assistance.operit.core.tools.GrepResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.builtin.PathValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class CodeSearchTools(
    private val resolveLinuxTarget: (String) -> CodeSearchTarget,
    private val contextSearch: CodeContextSearch
) {
    private data class PreparedTarget(val target: CodeSearchTarget, val isFile: Boolean)

    suspend fun grepCode(tool: AITool, environment: String): ToolResult {
        val path = tool.parameter("path").orEmpty()
        validateRequest(tool, path, environment)?.let { return it }
        val pattern = tool.parameter("pattern").orEmpty()
        if (pattern.isBlank()) return failure(tool.name, "Pattern parameter is required")
        val maxResults = (tool.parameter("max_results")?.toIntOrNull() ?: 100).coerceAtLeast(0)
        return execute(tool, path, environment, "Code search") {
            val target = prepareTarget(path, environment).target
            val result = if (maxResults > 0) {
                ToolProgressBus.update(tool.name, 0.1f, "Running native ripgrep...")
                NativeCodeSearch.search(
                    target = target,
                    pattern = pattern,
                    filePattern = tool.parameter("file_pattern") ?: "*",
                    caseInsensitive = tool.parameter("case_insensitive")?.toBoolean() ?: false,
                    contextLines = tool.parameter("context_lines")?.toIntOrNull() ?: 3,
                    maxResults = maxResults
                )
            } else {
                NativeCodeSearchResult(emptyList(), 0)
            }
            val matches = result.matches.take(maxResults)
            ToolProgressBus.update(tool.name, 1f, "Search completed")
            GrepResultData(path, pattern, matches.groupByFile().take(20), matches.size, result.filesSearched, environment)
        }
    }

    suspend fun grepContext(tool: AITool, environment: String): ToolResult {
        val path = tool.parameter("path").orEmpty()
        validateRequest(tool, path, environment)?.let { return it }
        val intent = tool.parameter("intent").orEmpty()
        if (intent.isBlank()) return failure(tool.name, "Intent parameter is required")
        return execute(tool, path, environment, "Context search") {
            val prepared = prepareTarget(path, environment)
            // 显式单文件已确定搜索目标，glob 只用于筛选目录下的文件。
            val filePattern = if (prepared.isFile) {
                "*"
            } else {
                tool.parameter("file_pattern") ?: "*"
            }
            contextSearch.search(
                toolName = tool.name,
                path = path,
                environment = environment,
                intent = intent,
                filePattern = filePattern,
                maxResults = tool.parameter("max_results")?.toIntOrNull() ?: 10,
                targetForRound = { round -> if (round == 1) prepared.target else prepareTarget(path, environment).target }
            )
        }
    }

    private suspend fun prepareTarget(path: String, environment: String): PreparedTarget =
        withContext(Dispatchers.IO) {
            check(environment == "android" || environment == "linux") {
                "Unsupported search environment '$environment'. Use android or linux."
            }
            require('\u0000' !in path) { "Search path must not contain NUL" }
            val target = if (environment == "linux") resolveLinuxTarget(path) else CodeSearchTarget(path, path)
            PreparedTarget(target, NativeCodeSearch.validateTarget(target, environment))
        }

    private fun validateRequest(tool: AITool, path: String, environment: String): ToolResult? =
        when {
            environment == "linux" -> PathValidator.validateLinuxPath(path, tool.name)
            environment.startsWith("repo:") -> failure(tool.name, "${tool.name} is not supported for SAF/repo environment")
            else -> PathValidator.validateAndroidPath(path, tool.name)
        }

    private suspend fun execute(
        tool: AITool,
        path: String,
        environment: String,
        operation: String,
        search: suspend () -> GrepResultData
    ): ToolResult = try {
        ToolResult(tool.name, true, search(), error = "")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        KiyoriLogger.e("FileSystemTools", "$operation failed", e)
        ToolProgressBus.update(tool.name, 1f, "Search failed")
        failure(tool.name, "$operation failed (environment=$environment, path=$path): ${e.message}")
    }

    private fun AITool.parameter(name: String): String? = parameters.firstOrNull { it.name == name }?.value

    private fun failure(toolName: String, error: String) = ToolResult(toolName, false, StringResultData(""), error)
}
