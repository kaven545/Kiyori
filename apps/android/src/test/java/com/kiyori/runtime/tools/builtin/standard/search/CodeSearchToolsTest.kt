package com.kiyori.runtime.tools.builtin.standard.search

import android.app.Application
import android.content.ContextWrapper
import android.content.res.Resources
import com.ai.assistance.operit.core.tools.FilePartContentData
import com.ai.assistance.operit.core.tools.GrepResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class CodeSearchToolsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun androidContextSearchPropagatesCancellationWithoutReturningFailure() = runBlocking {
        val cancellation = CancellationException("stop preparing search")
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getResources(): Resources = throw cancellation
        }
        val tool = AITool("grep_context", listOf(ToolParameter("path", "/"), ToolParameter("intent", "needle")))

        val failure = runCatching { StandardFileSystemTools(context).grepContext(tool) }.exceptionOrNull()

        assertSame(cancellation, failure)
    }

    @Test
    fun androidDefaultAndUnsupportedBackendsKeepTheirResultContract() = runBlocking {
        val tools = StandardFileSystemTools(RuntimeEnvironment.getApplication())
        val code = AITool("grep_code", listOf(
            ToolParameter("path", "/"), ToolParameter("pattern", "needle"), ToolParameter("max_results", "0")
        ))
        val empty = tools.grepCode(code)
        assertTrue(empty.success)
        assertEquals("", empty.error)
        assertEquals(GrepResultData("/", "needle", emptyList(), 0, 0, "android"), empty.result)

        val unknown = tools.grepCode(code.copy(parameters = code.parameters + ToolParameter("environment", "unknown")))
        assertFalse(unknown.success)
        assertTrue(unknown.error.orEmpty().contains("Unsupported search environment"))

        val saf = tools.grepCode(code.copy(parameters = code.parameters + ToolParameter("environment", "repo:fixture")))
        assertFalse(saf.success)
        assertTrue(saf.error.orEmpty().contains("not supported for SAF/repo"))
    }

    @Test
    fun linuxContextUsesExplicitFileAndReadsWithReusableGuestPath() = runBlocking {
        val guest = "/root/项目 [1].kt"
        val file = temp.newFile("sample [1].kt")
        val scannedPatterns = mutableListOf<String>()
        val reads = mutableListOf<AITool>()
        var calls = 0
        var resolutions = 0
        val readFilePart: suspend (AITool) -> ToolResult = { request ->
            reads.add(request)
            ToolResult(request.name, true, FilePartContentData(guest, "extended", 0, 1, 1, 2, 2, "linux"))
        }
        val context = CodeContextSearch(
            context = RuntimeEnvironment.getApplication(),
            readFilePart = readFilePart,
            runModel = {
                when (++calls) {
                    1 -> """{"read":[0]}"""
                    4 -> """{"selected":[0]}"""
                    else -> "{}"
                }
            },
            scan = { target, _, filePattern ->
                assertEquals(file.absolutePath, target.searchPath)
                scannedPatterns.add(filePattern)
                listOf(CodeSearchMatch(guest, GrepResultData.LineMatch(2, "needle", "excerpt")))
            }
        )
        val tools = CodeSearchTools({ path ->
            assertEquals(guest, path)
            resolutions++
            CodeSearchTools.LinuxSearchSession(CodeSearchTarget(file.absolutePath, guest), readFilePart)
        }, context)
        val tool = AITool("grep_context", listOf(
            ToolParameter("path", guest), ToolParameter("intent", "needle"), ToolParameter("file_pattern", "*.py")
        ))

        val result = tools.grepContext(tool, "linux")

        assertTrue(result.success)
        val data = result.result as GrepResultData
        assertEquals(guest, data.searchPath)
        assertEquals("linux", data.env)
        assertEquals(guest, data.matches.single().filePath)
        assertEquals("extended", data.matches.single().lineMatches.single().matchContext)
        assertEquals(listOf("*", "*", "*"), scannedPatterns)
        assertEquals(1, resolutions)
        assertEquals("linux", reads.single().parameters.single { it.name == "environment" }.value)
        assertEquals(guest, reads.single().parameters.single { it.name == "path" }.value)
    }

    @Test
    fun androidContextSearchKeepsDefaultSnippetReaderAndTargetResolution() = runBlocking {
        val reads = mutableListOf<AITool>()
        var rounds = 0
        var modelCalls = 0
        val search = CodeSearchTools({ error("Android must not resolve a Linux provider") }, CodeContextSearch(
            context = RuntimeEnvironment.getApplication(),
            readFilePart = { request ->
                reads += request
                ToolResult(request.name, true, FilePartContentData("/sample.kt", "android snippet", 0, 1, 0, 2, 2))
            },
            runModel = { if (++modelCalls == 1) """{"read":[0]}""" else "{}" },
            scan = { target, _, _ ->
                rounds++
                assertEquals(CodeSearchTarget("/", "/"), target)
                listOf(CodeSearchMatch("/sample.kt", GrepResultData.LineMatch(2, "needle")))
            }
        ))

        val result = search.grepContext(AITool("grep_context", listOf(
            ToolParameter("path", "/"), ToolParameter("intent", "needle")
        )), "android")

        assertTrue(result.success)
        assertEquals(3, rounds)
        val data = result.result as GrepResultData
        assertEquals("android", data.env)
        assertEquals("android snippet", data.matches.single().lineMatches.single().matchContext)
        assertEquals("/sample.kt", reads.single().parameters.single { it.name == "path" }.value)
        assertFalse(reads.single().parameters.any { it.name == "environment" })
    }

    @Test
    fun contextSearchPropagatesCancellationFromModelAndPinnedSnippetReader() = runBlocking {
        for (cancelDuringRead in listOf(false, true)) {
            val cancelled = CancellationException("cancel search")
            val file = temp.newFile()
            val reader: suspend (AITool) -> ToolResult = { throw cancelled }
            val search = CodeSearchTools({
                CodeSearchTools.LinuxSearchSession(CodeSearchTarget(file.absolutePath, "/sample.kt"), reader)
            }, CodeContextSearch(
                context = RuntimeEnvironment.getApplication(),
                readFilePart = { error("The default reader must not be used for Linux") },
                runModel = { if (cancelDuringRead) """{"read":[0]}""" else throw cancelled },
                scan = { _, _, _ -> listOf(CodeSearchMatch("/sample.kt", GrepResultData.LineMatch(2, "needle"))) }
            ))

            assertSame(cancelled, runCatching {
                search.grepContext(AITool("grep_context", listOf(
                    ToolParameter("path", "/sample.kt"), ToolParameter("intent", "needle")
                )), "linux")
            }.exceptionOrNull())
        }
    }

    private fun numbered(range: IntRange, hits: Set<Int> = emptySet(), width: Int = 6): String =
        range.joinToString("\n") { number ->
            number.toString().padStart(width, ' ') + (if (number in hits) "|>" else "| ") + "row$number"
        }

    private suspend fun expandedResult(
        preview: String,
        part: FilePartContentData,
        readSucceeded: Boolean = true,
        onSelection: (String) -> Unit = {},
    ): GrepResultData {
        var calls = 0
        var reads = 0
        val search = CodeContextSearch(
            context = RuntimeEnvironment.getApplication(),
            readFilePart = { request ->
                reads++
                assertEquals("1", request.parameters.single { it.name == "start_line" }.value)
                assertEquals("28", request.parameters.single { it.name == "end_line" }.value)
                ToolResult(request.name, readSucceeded, part)
            },
            runModel = { prompt ->
                when (++calls) {
                    1 -> """{"read":[0]}"""
                    4 -> {
                        onSelection(prompt)
                        """{"selected":[0]}"""
                    }
                    else -> "{}"
                }
            },
            scan = { _, _, _ ->
                listOf(CodeSearchMatch("/sample.kt", GrepResultData.LineMatch(3, "summary", preview)))
            },
        )
        val result = search.search("grep_context", "/", "android", "row", "*", 3) {
            CodeSearchTarget("/", "/")
        }
        assertEquals(1, reads)
        assertEquals(4, calls)
        return result
    }

    @Test
    fun numberedReadKeepsEveryMarkerAndTheOmittedRangeOutsideTheWindow() = runBlocking {
        val preview = "     3|>row3\n--\n     7|>row7\n--\n    45|>row45\n..."
        val part = FilePartContentData("/sample.kt", numbered(1..28, width = 2), 0, 1, 0, 28, 45)
        val expected = numbered(1..28, setOf(3, 7)) + "\n--\n    45|>row45\n..."
        val result = expandedResult(preview, part) { prompt ->
            assertTrue(prompt.contains(expected.trim()))
        }
        val line = result.matches.single().lineMatches.single()
        assertEquals(3, line.lineNumber)
        assertEquals("summary", line.lineContent)
        assertEquals(expected, line.matchContext)
        assertTrue(result.toString().contains(expected))
        assertEquals(3, Regex("""\|>""").findAll(result.toString()).count())
        val unchanged = expandedResult(preview, part, readSucceeded = false)
        assertEquals(preview, unchanged.matches.single().lineMatches.single().matchContext)
    }

    @Test
    fun conflictingOrTruncatedReadNeverCreatesAMatchByPosition() = runBlocking {
        val preview = numbered(2..7, setOf(3, 7))
        val body = numbered(1..8, width = 1)
        val part = FilePartContentData("/sample.kt", body, 0, 1, 0, 8, 8)
        for (bad in listOf(
            part.copy(path = "/other.kt"),
            part.copy(env = "linux"),
            part.copy(startLine = 1),
            part.copy(endLine = 2, content = numbered(1..2)),
            part.copy(content = body.replace("row7", "changed")),
            part.copy(content = body.replace("row2", "changed")),
            part.copy(content = body.replace("3| ", "4| ")),
            part.copy(content = body.replace("2| ", "2|>")),
            part.copy(content = "$body\n\n... (file content truncated) ..."),
        )) {
            val failure = runCatching { expandedResult(preview, bad) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
        }
        for (invalid in listOf("     3| row3", "     3|>row3\nbroken", "     3|>row...")) {
            assertTrue(runCatching { expandedResult(invalid, part) }.exceptionOrNull() is IllegalStateException)
        }
    }

    @Test
    fun clippedPreviewUsesItsVisibleScalarPrefixInsteadOfTheSummary() = runBlocking {
        val prefix = "甲".repeat(399) + "😀"
        val preview = "     3|>$prefix..."
        val body = numbered(1..3).replace("row3", prefix + "tail")
        val part = FilePartContentData("/sample.kt", body, 0, 1, 0, 3, 3)
        val line = expandedResult(preview, part).matches.single().lineMatches.single()
        assertEquals(body.replace("3| ", "3|>"), line.matchContext)
        val changed = part.copy(content = body.replace("😀", "乙"))
        assertTrue(runCatching { expandedResult(preview, changed) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun blockClippingDoesNotTreatPartialLineEllipsesAsSourceText() = runBlocking {
        for (remaining in listOf(0, 401, 402)) {
            // 前十行前缀与换行共 90 个标量，再扣第十一行的 8 个前缀标量。
            val available = 4000 - 98 - remaining
            val previous = (1..10).joinToString("\n") { number ->
                val bodySize = available / 10 + if (number <= available % 10) 1 else 0
                val marker = if (number == 3) "|>" else "| "
                number.toString().padStart(6) + marker + "x".repeat(bodySize)
            }
            val full = "y".repeat(401)
            val clipped = ("y".repeat(400) + "...").take(remaining)
            val preview = "$previous\n    11|>$clipped..."
            assertEquals(4003, preview.length)
            val body = previous.replace("|>", "| ") + "\n    11| $full"
            val part = FilePartContentData("/sample.kt", body, 0, 1, 0, 11, 11)
            if (remaining == 0) {
                assertTrue(runCatching { expandedResult(preview, part) }.exceptionOrNull() is IllegalStateException)
            } else {
                val line = expandedResult(preview, part).matches.single().lineMatches.single()
                assertEquals("$previous\n    11|>$full\n...", line.matchContext)
            }
        }
    }

    @Test
    fun cancelledScanReadOrSelectionCannotPublishIntoTheNextCall() = runBlocking {
        for (stage in listOf("scan", "read", "select")) {
            val reached = CompletableDeferred<Unit>()
            suspend fun pauseAt(step: String) {
                if (stage == step) {
                    reached.complete(Unit)
                    awaitCancellation()
                }
            }
            var oldPrompts = 0
            val search = CodeContextSearch(
                context = RuntimeEnvironment.getApplication(),
                readFilePart = { request ->
                    pauseAt("read")
                    ToolResult(request.name, true, FilePartContentData("/old.kt", "1| old", 0, 1, 0, 1, 1))
                },
                runModel = { prompt ->
                    if (prompt.contains("/old.kt")) {
                        if (++oldPrompts == 4) pauseAt("select")
                        if (oldPrompts == 1) """{"read":[0]}""" else "{}"
                    } else "{}"
                },
                scan = { _, query, _ ->
                    if (query == "old") pauseAt("scan")
                    listOf(CodeSearchMatch("/$query.kt", GrepResultData.LineMatch(1, query, "     1|>$query")))
                },
            )
            suspend fun searchFor(query: String) = search.search("grep_context", "/", "android", query, "*", 3) {
                CodeSearchTarget("/", "/")
            }
            var published = false
            val old = async { searchFor("old").also { published = true } }
            withTimeout(5_000) { reached.await() }
            old.cancel()
            val fresh = searchFor("fresh")
            assertTrue(runCatching { old.await() }.exceptionOrNull() is CancellationException)
            assertFalse(published)
            assertEquals("/fresh.kt", fresh.matches.single().filePath)
            assertEquals("fresh", fresh.matches.single().lineMatches.single().lineContent)
            assertFalse(fresh.toString().contains("/old.kt"))
        }
    }

    @Test
    fun contextSelectionOnlyUsesShownIdsAndCountsEachIdOnce() = runBlocking {
        var calls = 0
        val search = CodeContextSearch(
            context = RuntimeEnvironment.getApplication(),
            readFilePart = { error("no candidate was selected for reading") },
            runModel = { prompt ->
                if (++calls == 4) {
                    assertTrue(prompt.contains("#59 file="))
                    assertFalse(prompt.contains("#60 file="))
                    """{"selected":[60,1,1,0,59]}"""
                } else {
                    "{}"
                }
            },
            scan = { target, _, _ ->
                List(30) { index ->
                    CodeSearchMatch("${target.displayPath}/$index.kt", GrepResultData.LineMatch(2, "needle"))
                }
            }
        )

        val result = search.search("grep_context", "/project", "android", "needle", "*.kt", 3) { round ->
            CodeSearchTarget("/$round", "/$round")
        }

        assertEquals(listOf("/1/1.kt", "/1/0.kt", "/2/29.kt"), result.matches.map { it.filePath })
        assertEquals(3, result.totalMatches)
    }

    @Test
    fun selectedOrderSurvivesGroupingAndEarliestHitKeepsItsOwnSummary() = runBlocking {
        fun match(path: String, first: Int, range: IntRange = first..first) = CodeSearchMatch(
            path, GrepResultData.LineMatch(first, "summary-$first", numbered(range, setOf(first))),
        )
        val batch = listOf(
            match("/a", 5), match("/a", 80), match("/b", 8),
            match("/d", 20, 17..23), match("/d", 8, 5..11), match("/a", 81),
        )
        var calls = 0
        val search = CodeContextSearch(
            context = RuntimeEnvironment.getApplication(),
            readFilePart = { request ->
                assertEquals("/d", request.parameters.single { it.name == "path" }.value)
                ToolResult(request.name, true, FilePartContentData("/d", numbered(1..45), 0, 1, 0, 45, 45))
            },
            runModel = {
                when (++calls) {
                    1 -> """{"read":[3]}"""
                    4 -> """{"selected":[1,2,0,3,4,5]}"""
                    else -> "{}"
                }
            },
            scan = { _, _, _ -> batch },
        )
        val result = search.search("grep_context", "/", "android", "row", "*", 6) { CodeSearchTarget("/", "/") }
        assertEquals(6, result.totalMatches)
        assertEquals(listOf("/a", "/b", "/d"), result.matches.map { it.filePath })
        val groups = result.matches.first().lineMatches
        assertEquals(listOf(80, 5), groups.map { it.lineNumber })
        assertEquals(numbered(80..81, setOf(80, 81)), groups.first().matchContext)
        val overlap = result.matches.last().lineMatches.single()
        assertEquals(8, overlap.lineNumber)
        assertEquals("summary-8", overlap.lineContent)
        assertEquals(numbered(1..45, setOf(8, 20)), overlap.matchContext)
        val formatted = result.toString()
        assertTrue(formatted.indexOf("80|>row80") in 0 until formatted.indexOf(" 5|>row5"))
        assertTrue(formatted.contains(numbered(1..45, setOf(8, 20))))
    }

    @Test
    fun contextSearchReportsFilesSearchedAndMergesOverlappingBlocks() = runBlocking {
        var calls = 0
        val block1 = GrepResultData.LineMatch(
            lineNumber = 3,
            lineContent = "line03 NEEDLE one",
            matchContext = listOf(
                "     1| line01",
                "     2| line02",
                "     3|>line03 NEEDLE one",
                "     4| line04",
                "     5| line05",
                "     6| line06",
            ).joinToString("\n")
        )
        val block2 = GrepResultData.LineMatch(
            lineNumber = 7,
            lineContent = "line07 NEEDLE two",
            matchContext = listOf(
                "     4| line04",
                "     5| line05",
                "     6| line06",
                "     7|>line07 NEEDLE two",
                "     8| line08",
                "     9| line09",
            ).joinToString("\n")
        )
        val search = CodeContextSearch(
            context = RuntimeEnvironment.getApplication(),
            readFilePart = { error("no snippet read requested") },
            runModel = {
                when (++calls) {
                    1 -> """{"queries":["NEEDLE two"]}"""
                    4 -> """{"selected":[0,1]}"""
                    else -> "{}"
                }
            },
            scanWithStats = { _, query, _ ->
                if (query.contains("two")) {
                    NativeCodeSearchResult(listOf(CodeSearchMatch("/dir/probe.txt", block2)), filesSearched = 5)
                } else {
                    NativeCodeSearchResult(listOf(CodeSearchMatch("/dir/probe.txt", block1)), filesSearched = 5)
                }
            }
        )

        val result = search.search("grep_context", "/dir", "android", "NEEDLE", "*", 10) {
            CodeSearchTarget("/dir", "/dir")
        }

        assertEquals(5, result.filesSearched)
        assertEquals(1, result.matches.size)
        val mergedLines = result.matches.single().lineMatches
        assertEquals(1, mergedLines.size)
        val rendered = mergedLines.single().matchContext.orEmpty()
        assertTrue(rendered.contains("     3|>line03 NEEDLE one"))
        assertTrue(rendered.contains("     7|>line07 NEEDLE two"))
        assertEquals(1, Regex("""\bline04\b""").findAll(rendered).count())
        assertEquals(1, Regex("""\bline06\b""").findAll(rendered).count())
        val formatted = result.toString()
        assertTrue(formatted.contains("Files Searched: 5"))
    }

    @Test
    fun grepResultFormattingKeepsPreNumberedMarkersAndNeverEmitsNonPositiveLineNumbers() {
        val preNumbered = GrepResultData(
            searchPath = "/probe.txt",
            pattern = "NEEDLE",
            matches = listOf(
                GrepResultData.FileMatch(
                    filePath = "/probe.txt",
                    lineMatches = listOf(
                        GrepResultData.LineMatch(
                            lineNumber = 3,
                            lineContent = "2 matches: line03 NEEDLE one | line07 NEEDLE two...",
                            matchContext = "     3|>line03 NEEDLE one\n--\n     7|>line07 NEEDLE two"
                        )
                    )
                )
            ),
            totalMatches = 2,
            filesSearched = 1,
            env = "android"
        ).toString()

        assertTrue(preNumbered.contains("Total Matches: 2 (in 1 files)"))
        assertTrue(preNumbered.contains("     3|>line03 NEEDLE one"))
        assertTrue(preNumbered.contains("\n--\n"))
        assertTrue(preNumbered.contains("     7|>line07 NEEDLE two"))

        val unnumberedNearStart = GrepResultData(
            searchPath = "/probe.txt",
            pattern = "NEEDLE",
            matches = listOf(
                GrepResultData.FileMatch(
                    filePath = "/probe.txt",
                    lineMatches = listOf(
                        GrepResultData.LineMatch(
                            lineNumber = 2,
                            lineContent = "line02",
                            matchContext = "line01\nline02\nline03\nline04\nline05\nline06\nline07"
                        )
                    )
                )
            ),
            totalMatches = 1,
            filesSearched = 1,
            env = "android"
        ).toString()

        assertFalse(unnumberedNearStart.contains("-1|"))
        assertFalse(unnumberedNearStart.contains(" 0|"))
        assertTrue(unnumberedNearStart.contains("     1| line01"))
        assertTrue(unnumberedNearStart.contains("     2|>line02"))
    }
}
