package com.kiyori.data.engines

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.RunId
import com.kiyori.integration.ai.engines.ConversationTools
import com.kiyori.integration.ai.engines.EngineToolCatalog
import com.kiyori.integration.ai.engines.TerminalBackendPort
import com.kiyori.integration.ai.engines.TerminalBrokerErrorCode
import com.kiyori.integration.ai.engines.TerminalSessionBroker
import com.kiyori.integration.ai.engines.TerminalSessionOutcome
import com.kiyori.integration.ai.engines.TerminalSessionPartitionKey
import com.kiyori.platform.engines.CodexImageInput
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.tools.calculationValue
import com.kiyori.runtime.tools.executeCalculation
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceTextLineEndingsAndQaFixesTest {

    @Test
    fun `C11 detects line endings, supports raw or normalized slicing, and performs EOL-aware multiline edits`() {
        assertEquals(WorkspaceTextLineEndings.EOL_NONE, WorkspaceTextLineEndings.detect("single line"))
        assertEquals(WorkspaceTextLineEndings.EOL_LF, WorkspaceTextLineEndings.detect("甲\n乙\n丙"))
        assertEquals(WorkspaceTextLineEndings.EOL_CRLF, WorkspaceTextLineEndings.detect("甲\r\n乙\r\n丙"))
        assertEquals(WorkspaceTextLineEndings.EOL_CR, WorkspaceTextLineEndings.detect("甲\r乙\r丙"))
        assertEquals(WorkspaceTextLineEndings.EOL_MIXED, WorkspaceTextLineEndings.detect("甲\r\n乙\n丙"))

        // Normalized read vs raw read on CRLF sample
        val crlfOriginal = "甲\r\n乙\r\n丙"
        val normalizedSlice = WorkspaceTextLineEndings.sliceLines(
            text = crlfOriginal,
            startLine = 1,
            lineCount = 2,
            maxContentChars = 4096,
            preserveLineEndings = false,
        )
        assertEquals("甲\n乙", normalizedSlice.content)
        assertEquals(3, normalizedSlice.totalLines)
        assertEquals(3, normalizedSlice.nextLine)

        val rawSlice = WorkspaceTextLineEndings.sliceLines(
            text = crlfOriginal,
            startLine = 1,
            lineCount = 2,
            maxContentChars = 4096,
            preserveLineEndings = true,
        )
        assertEquals("甲\r\n乙", rawSlice.content)

        // Exact C11 reproduction: feed normalized kiyori_fs_read output ("甲\n乙") directly into replaceSnippet on CRLF file
        val editWithLfReplacement = requireNotNull(
            WorkspaceTextLineEndings.replaceSnippet(
                original = crlfOriginal,
                oldText = normalizedSlice.content,
                newText = "丁\n乙",
            ),
        )
        assertTrue(editWithLfReplacement.matchedNormalizedEol)
        assertEquals("丁\r\n乙\r\n丙", editWithLfReplacement.updatedText)
        assertEquals(1, editWithLfReplacement.matchStartLine)
        assertEquals(2, editWithLfReplacement.matchEndLine)

        // Exact C11 reproduction with explicit CRLF newText
        val editWithCrlfReplacement = requireNotNull(
            WorkspaceTextLineEndings.replaceSnippet(
                original = crlfOriginal,
                oldText = normalizedSlice.content,
                newText = "丁\r\n乙",
            ),
        )
        assertTrue(editWithCrlfReplacement.matchedNormalizedEol)
        assertEquals("丁\r\n乙\r\n丙", editWithCrlfReplacement.updatedText)

        // LF control sample uses exact match directly
        val lfEdit = requireNotNull(
            WorkspaceTextLineEndings.replaceSnippet(
                original = "甲\n乙\n丙",
                oldText = "甲\n乙",
                newText = "丁\n乙",
            ),
        )
        assertFalse(lfEdit.matchedNormalizedEol)
        assertEquals("丁\n乙\n丙", lfEdit.updatedText)

        // Trailing newline in oldText must consume both \r and \n without leaving an orphan \r
        val trailingNlEdit = requireNotNull(
            WorkspaceTextLineEndings.replaceSnippet(
                original = "甲\r\n乙\r\n丙",
                oldText = "甲\n乙\n",
                newText = "丁\n戊\n",
            ),
        )
        assertEquals("丁\r\n戊\r\n丙", trailingNlEdit.updatedText)

        // Line-range anchored edit disambiguates repeated snippets
        val repeated = "foo\r\nbar\r\nfoo\r\nbar"
        val scoped = requireNotNull(
            WorkspaceTextLineEndings.replaceSnippet(
                original = repeated,
                oldText = "foo\nbar",
                newText = "baz\nqux",
                startLine = 3,
                endLine = 4,
            ),
        )
        assertEquals("foo\r\nbar\r\nbaz\r\nqux", scoped.updatedText)
        assertEquals(3, scoped.matchStartLine)
        assertEquals(4, scoped.matchEndLine)
    }

    @Test
    fun `C12 PatchProposalRepository respects LineEndingPolicy AS_INPUT, LF, CRLF, and PRESERVE_EXISTING`() = runBlocking {
        val root = createTempDirectory("kiyori_eol_write_test").toFile()
        try {
            val file = File(root, "rewrite0.txt").apply { writeBytes("a\nb\nc".toByteArray(Charsets.UTF_8)) }
            assertEquals(5L, file.length())

            val grantStore = WorkspaceGrantStore()
            val patchRepo = PatchProposalRepository(grantStore)
            val baseDigest = WorkspaceGrantStore.sha256Hex(file.readBytes())

            // Exact C12 reproduction: overwrite LF 5B file with CRLF 7B using AS_INPUT must write 7 bytes!
            val grant1 = grantStore.createWriteGrant(
                chatId = "chat_eol",
                rootDirectory = root,
                rootAlias = "ws",
                relativePath = "rewrite0.txt",
                grantEpoch = 1L,
                workspaceRevision = 1L,
                allowCreate = false,
                expectedBaseDigest = baseDigest,
            ).getOrThrow()
            val prop1 = patchRepo.createProposal(
                chatId = "chat_eol",
                runId = RunId("run_1"),
                grantId = grant1.grantId,
                fileRef = grant1.files.single().fileRef,
                expectedBaseDigest = baseDigest,
                proposedContent = "a\r\nb\r\nc",
                explanation = "Convert LF to CRLF",
                lineEndingPolicy = LineEndingPolicy.AS_INPUT,
            ).getOrThrow()
            assertEquals(7, prop1.targetBytes.size)
            assertTrue(prop1.unifiedDiff.contains("lf -> crlf"))

            val apply1 = patchRepo.approveAndApply(prop1.proposalId, prop1.baseDigest, prop1.targetDigest, prop1.grantEpoch)
            assertTrue(apply1 is WritebackResult.Applied)
            assertArrayEquals("a\r\nb\r\nc".toByteArray(Charsets.UTF_8), file.readBytes())

            // Undo restores original 5-byte LF cleanly
            val undo1 = patchRepo.undoApplied(prop1.proposalId)
            assertTrue(undo1 is WritebackResult.Applied)
            assertArrayEquals("a\nb\nc".toByteArray(Charsets.UTF_8), file.readBytes())

            // Explicit CRLF policy converts LF input to CRLF on disk
            val grant2 = grantStore.createWriteGrant(
                chatId = "chat_eol",
                rootDirectory = root,
                rootAlias = "ws",
                relativePath = "rewrite0.txt",
                grantEpoch = 1L,
                workspaceRevision = 1L,
                allowCreate = false,
                expectedBaseDigest = baseDigest,
            ).getOrThrow()
            val prop2 = patchRepo.createProposal(
                chatId = "chat_eol",
                runId = RunId("run_2"),
                grantId = grant2.grantId,
                fileRef = grant2.files.single().fileRef,
                expectedBaseDigest = baseDigest,
                proposedContent = "a\nb\nc",
                explanation = "Force CRLF",
                lineEndingPolicy = LineEndingPolicy.CRLF,
            ).getOrThrow()
            assertArrayEquals("a\r\nb\r\nc".toByteArray(Charsets.UTF_8), prop2.targetBytes)

            // PRESERVE_EXISTING keeps legacy behavior (5 bytes LF)
            val propPreserve = patchRepo.createProposal(
                chatId = "chat_eol",
                runId = RunId("run_3"),
                grantId = grant2.grantId,
                fileRef = grant2.files.single().fileRef,
                expectedBaseDigest = baseDigest,
                proposedContent = "a\r\nb\r\nc",
                explanation = "Preserve existing LF",
                lineEndingPolicy = LineEndingPolicy.PRESERVE_EXISTING,
            ).getOrThrow()
            assertEquals(5, propPreserve.targetBytes.size)
            assertEquals(propPreserve.baseDigest, propPreserve.targetDigest)

            val bomOnly = patchRepo.createProposal(
                chatId = "chat_eol",
                runId = RunId("run_bom"),
                grantId = grant2.grantId,
                fileRef = grant2.files.single().fileRef,
                expectedBaseDigest = baseDigest,
                proposedContent = "\uFEFFa\nb\nc",
                explanation = "Add BOM only",
                bomPolicy = BomPolicy.INCLUDE,
            ).getOrThrow()
            assertTrue(bomOnly.unifiedDiff.contains("UTF-8 BOM"))
            assertTrue(patchRepo.approveAndApply(
                bomOnly.proposalId, bomOnly.baseDigest, bomOnly.targetDigest, bomOnly.grantEpoch,
            ) is WritebackResult.Applied)
            assertArrayEquals("\uFEFFa\nb\nc".toByteArray(), file.readBytes())
            assertTrue(patchRepo.undoApplied(bomOnly.proposalId) is WritebackResult.Applied)
            assertArrayEquals("a\nb\nc".toByteArray(), file.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `A10 calculate rejects non-finite Infinity, NaN, and blank expressions while keeping finite results`() {
        val ok = executeCalculation(AITool("calculate", listOf(ToolParameter("expression", "(17+25)*3-8/2"))))
        assertTrue(ok.success)
        assertEquals("Calculation result: 122.0", ok.result.toString())
        assertEquals(122.0, calculationValue(ok.result.toString()))

        val inf = executeCalculation(AITool("calculate", listOf(ToolParameter("expression", "1/0"))))
        assertFalse(inf.success)
        assertTrue(inf.error.orEmpty().contains("Infinity"))
        assertNull(calculationValue(inf.result.toString()))

        val nan = executeCalculation(AITool("calculate", listOf(ToolParameter("expression", "0/0"))))
        assertFalse(nan.success)
        assertTrue(nan.error.orEmpty().contains("NaN"))
        assertNull(calculationValue(nan.result.toString()))

        val blank = executeCalculation(AITool("calculate", listOf(ToolParameter("expression", "   "))))
        assertFalse(blank.success)
        assertNotNull(blank.error)
    }

    @Test
    fun `supplemental builtin schemas cover convert_timezone and internal sandbox tool is hidden from catalog`() {
        val prompts = ConversationTools.supplementalBuiltinToolPrompts().associateBy { it.name }
        val tz = requireNotNull(prompts["convert_timezone"])
        val tzParams = tz.parametersStructured.orEmpty().associateBy { it.name }
        assertTrue(tzParams["target_timezone"]?.required == true)
        assertTrue("time" in tzParams)
        assertTrue("control_flashlight" in prompts)
        assertTrue("control_volume" in prompts)
        assertTrue("control_brightness" in prompts)
        assertTrue("sleep" in prompts)

        val visible = EngineToolCatalog.filterVisibleExtensionNames(
            allToolNames = listOf("execute_sandbox_script_direct", "convert_timezone", "calculate"),
            permissionPreset = CodexPermissionPreset.FULL_ACCESS,
            forbiddenTools = emptySet(),
            enabledGroups = setOf("extensions"),
        )
        assertFalse("execute_sandbox_script_direct" in visible)
        assertTrue("convert_timezone" in visible)
        assertTrue("calculate" in visible)
    }

    @Test
    fun `CodexDynamicTools validates new EOL, line-range, vision detail, and terminal timeout arguments`() {
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_fs_read",
                JSONObject().put("path", "a.txt").put("startLine", 1).put("lineCount", 10).put("lineEndings", "raw"),
                setOf("files"),
            ),
        )
        assertFalse(
            CodexDynamicTools.allowed(
                "kiyori_fs_read",
                JSONObject().put("path", "a.txt").put("startLine", 1).put("lineCount", 10).put("lineEndings", "weird"),
                setOf("files"),
            ),
        )
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_fs_edit",
                JSONObject()
                    .put("path", "a.txt")
                    .put("oldText", "x")
                    .put("newText", "y")
                    .put("explanation", "edit")
                    .put("expectedDigest", "abc123")
                    .put("startLine", 1)
                    .put("endLine", 5)
                    .put("lineEnding", "crlf"),
                setOf("files"),
            ),
        )
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_fs_write",
                JSONObject().put("path", "a.txt").put("content", "x").put("explanation", "w").put("lineEnding", "crlf"),
                setOf("files"),
            ),
        )
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_fs_view_image",
                JSONObject().put("path", "img.png").put("detail", "low"),
                setOf("files"),
            ),
        )
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_terminal_exec",
                JSONObject().put("command", "pwd").put("sessionName", "").put("timeoutMs", 30_000),
                setOf("terminal"),
            ),
        )
        assertFalse(
            CodexDynamicTools.allowed(
                "kiyori_terminal_exec",
                JSONObject().put("command", "pwd").put("sessionName", "").put("timeoutMs", 100),
                setOf("terminal"),
            ),
        )
        assertEquals("low" to 768, CodexImageInput.maxDimensionForDetail("low"))
        assertEquals("auto" to 1600, CodexImageInput.maxDimensionForDetail(null))
        assertEquals("high" to 2048, CodexImageInput.maxDimensionForDetail("high"))
    }

    @Test
    fun `TerminalSessionBroker closes contaminated backend session and recovers cleanly on next acquire`() = runBlocking {
        val seq = AtomicInteger(0)
        val closed = mutableListOf<String>()
        val backend = object : TerminalBackendPort {
            override suspend fun createSession(shortName: String, workingDirectory: String): Result<String> =
                Result.success("hdl_${seq.incrementAndGet()}")
            override suspend fun queryPhysicalCwd(backendHandleId: String): Result<String> =
                Result.success("/workspace")
            override suspend fun probeRipgrepVersion(environmentKey: String): String? = null
            override suspend fun closeSession(backendHandleId: String): Boolean {
                closed += backendHandleId
                return true
            }
        }
        val broker = TerminalSessionBroker(backend)
        val key = TerminalSessionPartitionKey("c1", "b1", "ubuntu", "w1", 1L, "engine:codex", 1L)

        val first = broker.acquireSession(key, "/workspace", isReadOnlyOrLowTrust = false) as TerminalSessionOutcome.Ready
        assertEquals("hdl_1", first.handle.backendHandleId)

        broker.markContaminated(key)
        assertEquals(listOf("hdl_1"), closed)

        // First acquire after contamination reports SESSION_CONTAMINATED and evicts handle
        val blocked = broker.acquireSession(key, "/workspace", isReadOnlyOrLowTrust = false)
        assertTrue(blocked is TerminalSessionOutcome.Failed)
        assertEquals(TerminalBrokerErrorCode.SESSION_CONTAMINATED, (blocked as TerminalSessionOutcome.Failed).code)

        // Subsequent explicit retry creates a fresh clean session
        val fresh = broker.acquireSession(key, "/workspace", isReadOnlyOrLowTrust = false) as TerminalSessionOutcome.Ready
        assertEquals("hdl_2", fresh.handle.backendHandleId)
        assertFalse(fresh.reused)
    }

    @Test
    fun `sliceLines preserves leading and consecutive empty lines across all ranges`() {
        val text = "\nA\n\nB\n\n"
        fun slice(start: Int, end: Int) =
            WorkspaceTextLineEndings.sliceLines(text, start, end - start + 1, maxContentChars = 64)
        val full = slice(1, 6)
        assertEquals(6, full.totalLines)
        assertEquals(1, full.startLine)
        assertEquals(6, full.endLine)
        assertEquals(text, full.content)
        assertEquals("\nA", slice(1, 2).content)
        assertEquals("A\n\nB", slice(2, 4).content)
        assertEquals("\nB", slice(3, 4).content)
        assertEquals("\n", slice(5, 6).content)
        val crlfLeading = WorkspaceTextLineEndings.sliceLines("\r\nA\r\n\r\nB\r\n", 1, 4, 64)
        assertEquals("\nA\n\nB", crlfLeading.content)
    }

    @Test
    fun `R3 ambiguous reads cannot reach writeback and both anchor forms target the second block`() = runBlocking {
        val root = createTempDirectory("kiyori_r3").toFile()
        try {
            val file = File(root, "duplicate.txt")
            val grants = WorkspaceGrantStore()
            val proposals = PatchProposalRepository(grants)
            for ((first, second) in listOf("\r\n" to "\n", "\n" to "\r\n", "\n" to "\n")) {
                val prefix = "甲${first}乙${first}中\n"
                val original = prefix + "甲${second}乙"
                val originalBytes = "\uFEFF$original".toByteArray()
                file.writeBytes(originalBytes)
                val slice = WorkspaceTextLineEndings.sliceLines(original, 4, 2, 128)
                val digest = WorkspaceGrantStore.sha256Hex(originalBytes)
                val args = JSONObject()
                    .put("path", file.name)
                    .put("newText", "丁\n乙")
                    .put("expectedDigest", digest)
                    .put("explanation", "Change the second block")
                for (needle in listOf(slice.content, "甲\r\n乙")) {
                    args.put("oldText", needle)
                    val rejected = ConversationTools.withWorkspaceEditMatch(original, args, true) {
                        error("Ambiguous edit reached writeback")
                    }
                    assertFalse(rejected.getBoolean("success"))
                    val error = JSONObject(rejected.getJSONArray("contentItems").getJSONObject(0).getString("text"))
                    assertEquals("AMBIGUOUS_MATCH", error.getString("code"))
                    assertFalse(error.getBoolean("written"))
                    assertEquals(2, error.getInt("matchCount"))
                    assertEquals("[1,4]", error.getJSONArray("matchLines").toString())
                    assertArrayEquals(originalBytes, file.readBytes())
                }
                args.put("oldText", slice.content)
                for ((start, end) in listOf("startLine" to "endLine", "expectedStartLine" to "expectedEndLine")) {
                    val scoped = JSONObject(args.toString()).put(start, slice.startLine).put(end, slice.endLine)
                    assertTrue(CodexDynamicTools.allowed("kiyori_fs_edit", scoped, setOf("files")))
                    val response = ConversationTools.withWorkspaceEditMatch(original, scoped, true) { match ->
                        assertEquals(4, match.matchStartLine)
                        assertEquals(5, match.matchEndLine)
                        assertEquals(1, match.matchCount)
                        val grant = grants.createWriteGrant(
                            "r3", root, "ws", file.name, grantEpoch = 1L, workspaceRevision = 1L,
                            allowCreate = false, expectedBaseDigest = digest,
                        ).getOrThrow()
                        val proposal = proposals.createProposal(
                            chatId = "r3", runId = RunId("r3"), grantId = grant.grantId,
                            fileRef = grant.files.single().fileRef, expectedBaseDigest = digest,
                            proposedContent = match.updatedText, explanation = "R3",
                            lineEndingPolicy = LineEndingPolicy.AS_INPUT,
                        ).getOrThrow()
                        assertTrue(proposals.approveAndApply(
                            proposal.proposalId, digest, proposal.targetDigest, proposal.grantEpoch,
                        ) is WritebackResult.Applied)
                        assertArrayEquals(("\uFEFF" + prefix + "丁${second}乙").toByteArray(), file.readBytes())
                        assertTrue(proposals.undoApplied(proposal.proposalId) is WritebackResult.Applied)
                        CodexDynamicTools.result(true, "ok")
                    }
                    assertTrue(response.getBoolean("success"))
                    assertArrayEquals(originalBytes, file.readBytes())
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `R3 explicit first match and unique surrounding context remain available`() {
        val original = "甲\r\n乙\r\n中\n甲\n乙"
        val args = JSONObject().put("oldText", "甲\n乙").put("newText", "丁\n乙").put("requireUniqueMatch", false)
        val first = ConversationTools.withWorkspaceEditMatch(original, args, true) {
            assertEquals("丁\r\n乙\r\n中\n甲\n乙", it.updatedText)
            CodexDynamicTools.result(true, "ok")
        }
        assertTrue(first.getBoolean("success"))
        args.remove("requireUniqueMatch")
        args.put("oldText", "中\n甲\n乙").put("newText", "中\n丁\n乙")
        val unique = ConversationTools.withWorkspaceEditMatch(original, args, true) {
            assertEquals("甲\r\n乙\r\n中\n丁\n乙", it.updatedText)
            CodexDynamicTools.result(true, "ok")
        }
        assertTrue(unique.getBoolean("success"))
    }

    @Test
    fun `replaceSnippetDetailed matches first occurrence in file order on mixed EOL and enforces requireUniqueMatch`() {
        val original = "top\r\ndup\r\nmid\ndup\nend\n"

        // Explicit first-match mode preserves the earliest occurrence and its CRLF.
        val firstOutcome = WorkspaceTextLineEndings.replaceSnippetDetailed(
            original = original,
            oldText = "dup\n",
            newText = "FIRST\n",
            requireUniqueMatch = false,
        )
        assertTrue(firstOutcome is WorkspaceTextLineEndings.EditOutcome.Matched)
        val firstMatch = (firstOutcome as WorkspaceTextLineEndings.EditOutcome.Matched).result
        assertEquals(2, firstMatch.matchStartLine)
        assertEquals(2, firstMatch.matchCount)
        assertEquals(listOf(2, 4), firstMatch.matchLines)
        assertEquals("top\r\nFIRST\r\nmid\ndup\nend\n", firstMatch.updatedText)

        // With requireUniqueMatch=true and no line window, returns Ambiguous with exact match lines.
        val ambiguous = WorkspaceTextLineEndings.replaceSnippetDetailed(
            original = original,
            oldText = "dup\n",
            newText = "FIRST\n",
            requireUniqueMatch = true,
        )
        assertTrue(ambiguous is WorkspaceTextLineEndings.EditOutcome.Ambiguous)
        val amb = ambiguous as WorkspaceTextLineEndings.EditOutcome.Ambiguous
        assertEquals(2, amb.matchCount)
        assertEquals(listOf(2, 4), amb.matchLines)

        // Narrowing to lines 3..5 uniquely matches line 4 and preserves LF.
        val scoped = WorkspaceTextLineEndings.replaceSnippetDetailed(
            original = original,
            oldText = "dup\n",
            newText = "SECOND\n",
            startLine = 3,
            endLine = 5,
            requireUniqueMatch = true,
        )
        assertTrue(scoped is WorkspaceTextLineEndings.EditOutcome.Matched)
        val scopedMatch = (scoped as WorkspaceTextLineEndings.EditOutcome.Matched).result
        assertEquals(4, scopedMatch.matchStartLine)
        assertEquals("top\r\ndup\r\nmid\nSECOND\nend\n", scopedMatch.updatedText)
    }

    @Test
    fun `replaceSnippetDetailed preserves per-line CRLF and LF terminators in mixed-EOL segments`() {
        val original = "a\r\nb\nc\r\nd\n"
        val outcome = WorkspaceTextLineEndings.replaceSnippetDetailed(
            original = original,
            oldText = "a\nb\nc\nd\n",
            newText = "A1\nB2\nC3\nD4\n",
        )
        assertTrue(outcome is WorkspaceTextLineEndings.EditOutcome.Matched)
        val updated = (outcome as WorkspaceTextLineEndings.EditOutcome.Matched).result.updatedText
        assertEquals("a\r\nb\nc\r\nd\n".length + 4, updated.length)
        assertEquals("A1\r\nB2\nC3\r\nD4\n", updated)
    }

    @Test
    fun `edit respects overlapping matches, end-only ranges and CRLF on exact matches`() {
        val overlap = WorkspaceTextLineEndings.replaceSnippetDetailed("aaa", "aa", "b", requireUniqueMatch = true)
        assertEquals(WorkspaceTextLineEndings.EditOutcome.Ambiguous(2, listOf(1, 1)), overlap)
        assertNull(WorkspaceTextLineEndings.replaceSnippet("a\nb", "b", "x", endLine = 1))
        assertEquals("a\r\nx\r\nb", WorkspaceTextLineEndings.replaceSnippet("a\r\nb", "a", "a\nx")?.updatedText)
        val many = WorkspaceTextLineEndings.replaceSnippetDetailed("x".repeat(100_000), "x", "y", requireUniqueMatch = true)
            as WorkspaceTextLineEndings.EditOutcome.Ambiguous
        assertEquals(100_000, many.matchCount)
        assertEquals(20, many.matchLines.size)
    }

    @Test
    fun `UTF-8 BOM policy handles creation, preservation, and explicit override`() {
        assertTrue(WorkspaceGrantStore.hasUtf8Bom(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 'a'.code.toByte())))
        assertFalse(WorkspaceGrantStore.hasUtf8Bom("hello".toByteArray(Charsets.UTF_8)))

        assertTrue(WorkspaceTextLineEndings.resolveUtf8Bom("\uFEFFtext", BomPolicy.AS_INPUT, isCreate = true))
        assertTrue(WorkspaceTextLineEndings.resolveUtf8Bom("text", BomPolicy.PRESERVE_EXISTING, false, true))
        assertFalse(WorkspaceTextLineEndings.resolveUtf8Bom("\uFEFFtext", BomPolicy.OMIT, false, true))
        assertTrue(WorkspaceTextLineEndings.resolveUtf8Bom("text", BomPolicy.INCLUDE, isCreate = true))
    }

    @Test
    fun `CodexDynamicTools validates boolean requireUniqueMatch, line aliases, and utf8Bom enum`() {
        val anchors = JSONObject()
            .put("path", "a.txt")
            .put("oldText", "x")
            .put("newText", "y")
            .put("explanation", "edit")
            .put("startLine", 1)
            .put("expectedStartLine", 2)
        assertFalse(CodexDynamicTools.allowed("kiyori_fs_edit", anchors, setOf("files")))
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_fs_edit",
                anchors.put("expectedStartLine", 1)
                    .put("expectedEndLine", 5)
                    .put("requireUniqueMatch", true)
                    .put("utf8Bom", "preserve"),
                setOf("files"),
            ),
        )
        assertFalse(
            CodexDynamicTools.allowed(
                "kiyori_fs_edit",
                JSONObject()
                    .put("path", "a.txt")
                    .put("oldText", "x")
                    .put("newText", "y")
                    .put("explanation", "edit")
                    .put("requireUniqueMatch", "yes"),
                setOf("files"),
            ),
        )
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_fs_write",
                JSONObject()
                    .put("path", "bom.txt")
                    .put("content", "hello")
                    .put("explanation", "bom write")
                    .put("utf8Bom", "include"),
                setOf("files"),
            ),
        )
        assertFalse(
            CodexDynamicTools.allowed(
                "kiyori_fs_write",
                JSONObject()
                    .put("path", "bom.txt")
                    .put("content", "hello")
                    .put("explanation", "bom write")
                    .put("utf8Bom", "bad_value"),
                setOf("files"),
            ),
        )
    }
}
