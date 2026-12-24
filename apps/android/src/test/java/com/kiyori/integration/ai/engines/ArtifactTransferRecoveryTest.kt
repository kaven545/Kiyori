package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.ArtifactExportMode
import com.kiyori.capability.engines.ArtifactExportOutcome
import com.kiyori.capability.engines.ArtifactExportRequest
import com.kiyori.capability.engines.ArtifactKind
import com.kiyori.capability.engines.WorkspaceAccessGrant
import com.kiyori.capability.engines.WorkspaceBackendKind
import com.kiyori.capability.engines.WorkspacePermissionAction
import com.kiyori.data.engines.ArtifactIndex
import com.kiyori.data.engines.WorkspaceRootRepository
import com.kiyori.platform.storage.WorkspaceAccessResolver
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * B07-01 .. B07-11:
 * - Replaying the same native item 3 times deduplicates to 1 artifact
 * - Bit-exact transparent PNG export with constant streaming buffer (zero Data URL)
 * - Existing file returns TARGET_EXISTS + suggested alternative without touching user file
 * - Same operationId with different target returns IDEMPOTENCY_CONFLICT
 * - Cross-chat guessed artifactId is denied without leaking existence
 * - Chat deletion cleans private original while preserving user-exported workspace copy
 * - Fake PNG extension / empty / corrupt header rejected cleanly
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class ArtifactTransferRecoveryTest {

    // Minimal valid PNG signature + IHDR chunk bytes (1x1 transparent PNG)
    private val minimalPngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
        0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
        0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(),
        0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
        0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
    )

    @Test
    fun `B07-01 B07-03 B07-04 B07-05 B07-09 B07-10 full artifact register, export, conflict, dedup, isolation, and chat delete`() = runBlocking {
        val tempRoot = createTempDirectory("kiyori-art-test-").toFile()
        val privateStorage = File(tempRoot, "private_artifacts")
        val workspaceDir = File(tempRoot, "workspace_demo").apply { mkdirs() }
        try {
            val index = ArtifactIndex(privateStorage)
            val rootRepo = WorkspaceRootRepository()
            val root = rootRepo.registerRoot(
                ownerScopeRef = "chat:chat_a",
                alias = "demo",
                backendKind = WorkspaceBackendKind.ANDROID_DIRECT,
                environmentKey = "android",
                verifiedDisplayPath = workspaceDir.absolutePath,
                hostPhysicalPath = workspaceDir.absolutePath,
                volumeOrHostRef = "vol_0",
            )
            val resolver = WorkspaceAccessResolver(rootRepo, clockMillis = { 1000L })
            val transfer = ArtifactTransferService(index, resolver, clockMillis = { 1000L })

            // B07-01: Registering same (turnKey, originKey) 3 times yields exact same artifactId!
            val h1 = index.registerStream("chat_a", "t1", "codex:item_1:0", ArtifactKind.GENERATED_IMAGE, "image/png", ByteArrayInputStream(minimalPngBytes), 1, 1).getOrThrow()
            val h2 = index.registerStream("chat_a", "t1", "codex:item_1:0", ArtifactKind.GENERATED_IMAGE, "image/png", ByteArrayInputStream(minimalPngBytes), 1, 1).getOrThrow()
            val h3 = index.registerStream("chat_a", "t1", "codex:item_1:0", ArtifactKind.GENERATED_IMAGE, "image/png", ByteArrayInputStream(minimalPngBytes), 1, 1).getOrThrow()
            assertEquals(h1.artifactId, h2.artifactId)
            assertEquals(h1.artifactId, h3.artifactId)

            // B07-10: Another chat guessing artifactId gets null / denied!
            assertNull(index.getForChat("chat_other", h1.artifactId))
            assertTrue(index.registerStream("chat_other", "t1", "codex:item_1:0", ArtifactKind.GENERATED_IMAGE,
                "image/png", ByteArrayInputStream(minimalPngBytes)).isFailure)

            val grant = WorkspaceAccessGrant(
                grantId = "g1",
                subjectRef = "subj_a",
                chatId = "chat_a",
                bindingId = "b1",
                runId = "r1",
                rootKey = root.rootKey,
                allowedActions = setOf(WorkspacePermissionAction.CREATE, WorkspacePermissionAction.READ),
                epoch = 1L,
                expiresAtMillis = 99_999L,
            )

            // B07-03: Bit-exact export of transparent PNG
            val req = ArtifactExportRequest(
                artifactId = h1.artifactId,
                rootId = root.rootKey,
                path = "输出/generated-test.png",
                mode = ArtifactExportMode.CREATE_ONLY,
                operationId = "op_export_1",
            )
            val out1 = transfer.exportToWorkspace("subj_a", "chat_a", "t1", "android", req, grant)
            assertTrue(out1 is ArtifactExportOutcome.Exported)
            val exported = out1 as ArtifactExportOutcome.Exported
            assertTrue(exported.verifiedReadback)
            assertEquals(h1.sha256, exported.sha256)
            assertEquals(h1.byteCount, exported.sizeBytes)

            val exportedFile = File(workspaceDir, "输出/generated-test.png")
            assertTrue(exportedFile.isFile)
            assertArrayEquals(minimalPngBytes, exportedFile.readBytes())

            // Replaying same operationId + same params is idempotent
            val outReplay = transfer.exportToWorkspace("subj_a", "chat_a", "t1", "android", req, grant)
            assertEquals(out1, outReplay)
            assertTrue(transfer.exportToWorkspace("subj_a", "chat_a", "t1", "android", req, null)
                is ArtifactExportOutcome.AccessDenied)
            val missing = req.copy(path = "missing.png", operationId = "replace", mode = ArtifactExportMode.REPLACE_IF_MATCH,
                expectedTargetDigest = h1.sha256)
            assertTrue(transfer.exportToWorkspace("subj_a", "chat_a", "t2", "android", missing,
                grant.copy(allowedActions = setOf(WorkspacePermissionAction.REPLACE))) is ArtifactExportOutcome.TargetChanged)
            assertTrue(!File(workspaceDir, "missing.png").exists())

            val copies = (1..7).map { i ->
                async(Dispatchers.IO) {
                    transfer.exportToWorkspace("subj_a", "chat_a", "t2", "android",
                        req.copy(operationId = "parallel", path = "copy_$i.png"), grant)
                }
            }.awaitAll()
            assertEquals(1, copies.filterIsInstance<ArtifactExportOutcome.Exported>().size)
            assertEquals(6, copies.filterIsInstance<ArtifactExportOutcome.IdempotencyConflict>().size)
            assertEquals(1, workspaceDir.listFiles().orEmpty().count { it.name.startsWith("copy_") })

            // B07-05: Same operationId with DIFFERENT target path returns IDEMPOTENCY_CONFLICT & creates NO file!
            val conflictRes = transfer.exportToWorkspace(
                "subj_a", "chat_a", "t1", "android",
                req.copy(path = "输出/second.png"),
                grant,
            )
            assertTrue(conflictRes is ArtifactExportOutcome.IdempotencyConflict)
            assertTrue(!File(workspaceDir, "输出/second.png").exists())

            // B07-04: New operationId targeting already-existing file returns TARGET_EXISTS + suggested name!
            val existsRes = transfer.exportToWorkspace(
                "subj_a", "chat_a", "t1", "android",
                req.copy(operationId = "op_export_2"),
                grant,
            )
            assertTrue(existsRes is ArtifactExportOutcome.TargetExists)
            assertEquals("输出/generated-test (1).png", (existsRes as ArtifactExportOutcome.TargetExists).suggestedAlternativePath)

            // B07-09: Deleting chat cleans private original, PRESERVES user-exported copy!
            index.onChatDeleted("chat_a")
            assertNull(index.getForChat("chat_a", h1.artifactId))
            assertTrue("User-exported workspace copy MUST survive chat deletion", exportedFile.isFile)
            assertArrayEquals(minimalPngBytes, exportedFile.readBytes())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun replayAfterReopeningIndexUsesVerifiedReceiptAndNeverCreatesAnotherCopy() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.ai.assistance.operit.data.db.AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val dir = createTempDirectory("kiyori-export").toFile()
        try {
            db.chatDao().insertChat(com.ai.assistance.operit.data.model.ChatEntity(id = "c", title = "Export"))
            val dao = db.runtimeSupportDao()
            val storage = File(dir, "private")
            val workspace = File(dir, "workspace").apply { mkdir() }
            val roots = WorkspaceRootRepository(dao)
            val root = roots.registerRoot("chat:c", "demo", WorkspaceBackendKind.ANDROID_DIRECT, "android",
                workspace.path, workspace.path, "local")
            val grant = WorkspaceAccessGrant("g", "engine", "c", "b", "r", root.rootKey,
                allowedActions = setOf(WorkspacePermissionAction.CREATE), epoch = 1L, expiresAtMillis = Long.MAX_VALUE)
            val handle = ArtifactIndex(storage, dao).registerStream("c", "hosted:1", "img", ArtifactKind.GENERATED_IMAGE,
                "image/png", minimalPngBytes.inputStream()).getOrThrow()
            val request = ArtifactExportRequest(handle.artifactId, root.rootKey, "image.png", ArtifactExportMode.AUTO_RENAME, "op")
            File(workspace, "image.png").writeText("keep")
            suspend fun export(): ArtifactExportOutcome {
                val index = ArtifactIndex(storage, dao)
                assertEquals(handle.artifactId, index.listForTurn("c", null).first.single().artifactId)
                return ArtifactTransferService(index, WorkspaceAccessResolver(roots), dao)
                    .exportToWorkspace("engine", "c", "hosted:2", "android", request, grant)
            }
            val first = export() as ArtifactExportOutcome.Exported
            assertEquals("image (1).png", first.relativePath)
            assertEquals(first, export())
            val copy = File(workspace, first.relativePath)
            assertArrayEquals(minimalPngBytes, copy.readBytes())
            copy.writeText("edited")
            assertEquals("EXPORT_UNVERIFIED", (export() as ArtifactExportOutcome.Failed).code)
            assertEquals("edited", copy.readText())
            assertEquals(2, workspace.listFiles()!!.size)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `B07-11 fake image bytes and empty streams are rejected cleanly`() = runBlocking {
        val tempRoot = createTempDirectory("kiyori-art-bad-").toFile()
        try {
            val index = ArtifactIndex(tempRoot)
            val fakePng = index.registerStream(
                "chat_a", "t1", "bad_magic",
                ArtifactKind.GENERATED_IMAGE, "image/png",
                ByteArrayInputStream("NOT A PNG AT ALL 1234567890".toByteArray()),
            )
            assertTrue(fakePng.isFailure)

            val emptyRes = index.registerStream(
                "chat_a", "t1", "empty_stream",
                ArtifactKind.GENERATED_IMAGE, "image/png",
                ByteArrayInputStream(ByteArray(0)),
            )
            assertTrue(emptyRes.isFailure)

            val oversizedDims = index.registerStream(
                "chat_a", "t1", "huge_dims",
                ArtifactKind.GENERATED_IMAGE, "image/png",
                ByteArrayInputStream(minimalPngBytes),
                width = 99999,
                height = 99999,
            )
            assertTrue(oversizedDims.isFailure)
            assertNotNull(oversizedDims.exceptionOrNull())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
