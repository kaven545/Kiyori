package com.kiyori.runtime.engines.tools

import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.capability.engines.RunId
import com.kiyori.data.engines.PatchProposalRepository
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.data.engines.WritebackResult
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineWorkspacePatchTest {
    @Test
    fun `enforces sample B workflow - excludes secrets, stages patch, detects external conflict, applies once, and supports safe undo`() = runBlocking {
        val root = createTempDirectory("kiyori_ws_test").toFile()
        try {
            val sampleDir = File(root, "sample").apply { mkdirs() }
            val prices = File(sampleDir, "Prices.kt").apply { writeText("const val DISCOUNT = 5\n") }
            File(sampleDir, "README.md").apply { writeText("Change discount to 8\n") }
            val secretEnv = File(root, ".env").apply { writeText("SECRET=SENTINEL_DO_NOT_LEAK\n") }

            val grantStore = WorkspaceGrantStore()
            val patchRepo = PatchProposalRepository(grantStore)
            val broker = EngineToolBroker(grantStore, patchRepo, runRepository = null)

            // WS01: Selecting .env and path traversal must be excluded automatically.
            val grant = grantStore.createGrant(
                chatId = "chat_b",
                rootDirectory = root,
                rootAlias = "sample-proj",
                selectedRelativePaths = listOf("sample/Prices.kt", "sample/README.md", ".env", "../escape.txt"),
                grantEpoch = 1L,
                workspaceRevision = 1L,
            )
            assertEquals(2, grant.files.size)
            assertTrue(grant.excluded.any { it.relativePath == ".env" })
            assertTrue(grant.excluded.any { it.reasonCode == "PATH_TRAVERSAL" })

            val pricesEntry = grant.files.first { it.relativePath == "sample/Prices.kt" }
            val runId = RunId("run_b")

            // Forbidden arbitrary tool must be blocked.
            val badTool = broker.invoke("chat_b", runId, grant.grantId, "c0", "execute_any_tool", JSONObject())
            assertFalse(badTool.ok)

            // Read granted file.
            val readRes = broker.invoke(
                "chat_b",
                runId,
                grant.grantId,
                "c1",
                EngineToolBroker.TOOL_READ_SELECTION,
                JSONObject().put("fileRef", pricesEntry.fileRef),
            )
            assertTrue(readRes.ok)
            assertTrue(readRes.payload.getString("content").contains("DISCOUNT = 5"))

            // Propose patch 5 -> 8; original disk file must remain untouched until user approves!
            val proposeRes = broker.invoke(
                "chat_b",
                runId,
                grant.grantId,
                "c2",
                EngineToolBroker.TOOL_PROPOSE_PATCH,
                JSONObject()
                    .put("fileRef", pricesEntry.fileRef)
                    .put("baseDigest", pricesEntry.sha256)
                    .put("patch", "const val DISCOUNT = 8\n")
                    .put("explanation", "Update discount per README"),
            )
            assertTrue(proposeRes.ok)
            val proposalId = proposeRes.payload.getString("proposalRef")
            assertEquals("const val DISCOUNT = 5\n", prices.readText())

            // WS03: Approve & apply -> disk updates; second duplicate apply is idempotent.
            val proposal = requireNotNull(patchRepo.getProposal(proposalId))
            val unrelated = grantStore.createGrant("other", root, "other", listOf("sample/Prices.kt"), 1L, 1L)
            assertFalse(broker.invoke("other", runId, unrelated.grantId, "c_other",
                EngineToolBroker.TOOL_GET_PATCH_STATUS, JSONObject().put("proposalRef", proposalId)).ok)
            val firstApply = patchRepo.approveAndApply(
                proposalId,
                proposal.baseDigest,
                proposal.targetDigest,
                proposal.grantEpoch,
            )
            assertTrue(firstApply is WritebackResult.Applied)
            assertEquals("const val DISCOUNT = 8\n", prices.readText())

            val duplicateApply = patchRepo.approveAndApply(
                proposalId,
                proposal.baseDigest,
                proposal.targetDigest,
                proposal.grantEpoch,
            )
            assertTrue(duplicateApply is WritebackResult.AlreadyApplied)

            // The grant names an exact snapshot. Omitting a digest cannot read changed content.
            assertFalse(broker.invoke("chat_b", runId, grant.grantId, "c_changed",
                EngineToolBroker.TOOL_READ_SELECTION, JSONObject().put("fileRef", pricesEntry.fileRef)).ok)

            // Undo restores baseline 5 cleanly.
            val undo = patchRepo.undoApplied(proposalId)
            assertTrue(undo is WritebackResult.Applied)
            assertEquals("const val DISCOUNT = 5\n", prices.readText())

            // WS02: External edit to 6 before applying a new proposal triggers CONFLICT without overwriting user's edit.
            val prop2 = patchRepo.createProposal(
                "chat_b",
                runId,
                grant.grantId,
                pricesEntry.fileRef,
                pricesEntry.sha256,
                "const val DISCOUNT = 8\n",
                "Second proposal",
            ).getOrThrow()
            prices.writeText("const val DISCOUNT = 6\n")
            val conflict = patchRepo.approveAndApply(prop2.proposalId, prop2.baseDigest, prop2.targetDigest, prop2.grantEpoch)
            assertTrue(conflict is WritebackResult.Conflict)
            assertEquals("const val DISCOUNT = 6\n", prices.readText())
            assertEquals(PatchProposalState.CONFLICT, patchRepo.getProposal(prop2.proposalId)?.state)
            assertTrue(secretEnv.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `createWriteGrant avoids zero-byte placeholder, detects concurrent create conflict, and deletes created file on undo`() = runBlocking {
        val root = createTempDirectory("kiyori_ws_create_test").toFile()
        try {
            val grantStore = WorkspaceGrantStore()
            val patchRepo = PatchProposalRepository(grantStore)
            val newFile = File(root, "reports/final-report.md")
            assertFalse(newFile.exists())
            assertFalse(newFile.parentFile!!.exists())

            // Create-intent grant MUST NOT create parent directories or a zero-byte placeholder.
            val grant = grantStore.createWriteGrant(
                chatId = "chat_c",
                rootDirectory = root,
                rootAlias = "proj",
                relativePath = "reports/final-report.md",
                grantEpoch = 1L,
                workspaceRevision = 1L,
                allowCreate = true,
                expectedBaseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
            ).getOrThrow()
            assertFalse(newFile.exists())
            assertFalse(newFile.parentFile!!.exists())
            val entry = grant.files.single()
            assertFalse(entry.baseExists)

            val proposal = patchRepo.createProposal(
                chatId = "chat_c",
                runId = RunId("run_c"),
                grantId = grant.grantId,
                fileRef = entry.fileRef,
                expectedBaseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
                proposedContent = "# Final Report\nAll passed.\n",
                explanation = "Create final report",
            ).getOrThrow()
            assertTrue(proposal.isCreate)
            assertEquals(2, proposal.addedLines)
            assertEquals(0, proposal.removedLines)

            // Concurrent creation before apply must trigger Conflict and MUST NOT overwrite!
            newFile.parentFile!!.mkdirs()
            newFile.writeText("USER_CREATED_FIRST\n")
            val conflict = patchRepo.approveAndApply(
                proposal.proposalId,
                proposal.baseDigest,
                proposal.targetDigest,
                proposal.grantEpoch,
            )
            assertTrue(conflict is WritebackResult.Conflict)
            assertEquals("USER_CREATED_FIRST\n", newFile.readText())

            // Clean create succeeds and undo removes the newly created file cleanly.
            newFile.delete()
            val grant2 = grantStore.createWriteGrant(
                chatId = "chat_c",
                rootDirectory = root,
                rootAlias = "proj",
                relativePath = "reports/final-report.md",
                grantEpoch = 1L,
                workspaceRevision = 1L,
                allowCreate = true,
                expectedBaseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
            ).getOrThrow()
            val proposal2 = patchRepo.createProposal(
                chatId = "chat_c",
                runId = RunId("run_c2"),
                grantId = grant2.grantId,
                fileRef = grant2.files.single().fileRef,
                expectedBaseDigest = WorkspaceGrantStore.ABSENT_BASE_DIGEST,
                proposedContent = "# Final Report\nVerified.\n",
                explanation = "Create report cleanly",
            ).getOrThrow()
            val applied = patchRepo.approveAndApply(
                proposal2.proposalId,
                proposal2.baseDigest,
                proposal2.targetDigest,
                proposal2.grantEpoch,
            )
            assertTrue(applied is WritebackResult.Applied)
            assertEquals("# Final Report\nVerified.\n", newFile.readText())

            val undo = patchRepo.undoApplied(proposal2.proposalId)
            assertTrue(undo is WritebackResult.Applied)
            assertFalse("Undoing a newly created file must remove it instead of leaving an empty file", newFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
