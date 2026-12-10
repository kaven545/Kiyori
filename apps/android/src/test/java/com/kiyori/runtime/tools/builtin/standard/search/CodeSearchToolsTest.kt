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
import kotlinx.coroutines.runBlocking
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
