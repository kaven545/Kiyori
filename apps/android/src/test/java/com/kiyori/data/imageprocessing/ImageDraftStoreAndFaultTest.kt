package com.kiyori.data.imageprocessing

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.kiyori.feature.toolbox.screens.imageprocessing.ExternalEntryMode
import com.kiyori.feature.toolbox.screens.imageprocessing.ImageEditorActivity
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class ImageDraftStoreAndFaultTest {

    private fun newStore(root: File) = ImageDraftStore(
        draftsDir = File(root, "drafts").apply { mkdirs() },
        assetsDir = File(root, "assets").apply { mkdirs() },
        presetsDir = File(root, "presets").apply { mkdirs() },
    )

    @Test fun atomicSaveBackupRecoveryRevisionGuardAndTombstonePreventResurrection() {
        val root = Files.createTempDirectory("draft-fault").toFile()
        try {
            val store = newStore(root)
            val docV1 = ImageEditorDocument(documentId = "doc-alpha", revision = 1, name = "第一版")
            val docV2 = docV1.copy(revision = 2, name = "第二版")

            assertTrue(store.saveDraft(docV1))
            assertTrue(store.saveIfCurrent(docV1.savedVersion(), docV2))
            // 迟到的旧修订保存必须被拒绝，不能覆盖新修订
            assertFalse(store.saveIfCurrent(docV2.savedVersion(), docV1))
            val loaded = store.loadDraft("doc-alpha") as DraftLoadResult.Success
            assertEquals("第二版", loaded.document.name)
            assertEquals(2L, loaded.document.revision)

            // 损坏主文件后应能从 .json.bak 恢复
            File(store.draftsDir, "doc-alpha.json").writeText("{corrupted-json", Charsets.UTF_8)
            val recovered = store.loadDraft("doc-alpha") as DraftLoadResult.Success
            assertTrue(recovered.recoveredFromBackup)
            assertEquals("第一版", recovered.document.name)
            val backup = File(store.draftsDir, "doc-alpha.json.bak")
            val bytes = backup.readBytes()
            assertFalse(store.saveIfCurrent(docV2.savedVersion(), docV2.copy(revision = 3)))
            val repaired = requireNotNull(store.restoreFromBackup("doc-alpha"))
            assertEquals(docV1.contentHash(), repaired.contentHash())
            assertTrue(repaired.revision > docV2.revision)
            assertArrayEquals(bytes, backup.readBytes())
            assertNull(store.restoreFromBackup("doc-alpha"))

            // 删除后墓碑阻断迟到保存复活草稿
            assertTrue(store.deleteIfCurrent("doc-alpha", repaired.savedVersion()))
            assertFalse(store.saveDraft(docV2.copy(revision = 3)))
            assertFalse(store.saveIfCurrent(repaired.savedVersion(), repaired.copy(revision = 10)))
            assertTrue(store.loadDraft("doc-alpha") is DraftLoadResult.NotFound)
        } finally { root.deleteRecursively() }
    }

    @Test fun largerRevisionOrGenerationCannotClaimAnotherEditorsSaveOrDeleteIt() {
        val root = Files.createTempDirectory("draft-predecessor").toFile()
        try {
            val a = newStore(root)
            val b = newStore(root)
            val first = ImageEditorDocument(documentId = "shared", revision = 3, persistGeneration = 5)
            assertTrue(a.saveDraft(first))
            val old = (b.loadDraft("shared") as DraftLoadResult.Success).document.savedVersion()
            val winner = first.copy(name = "窗口甲", revision = 4, persistGeneration = 6)
            assertTrue(a.saveIfCurrent(first.savedVersion(), winner))
            val main = File(root, "drafts/shared.json")
            val backup = File(root, "drafts/shared.json.bak")
            val mainBytes = main.readBytes()
            val backupBytes = backup.readBytes()
            val other = first.copy(name = "窗口乙", revision = 4, persistGeneration = 7)
            assertFalse(b.saveIfCurrent(old, other))
            assertFalse(b.saveIfCurrent(old, other.copy(revision = 5)))
            assertFalse(b.saveDraft(other.copy(revision = 6)))
            assertFalse(b.deleteIfCurrent("shared", old))
            assertFalse(b.deleteIfCurrent("shared", null))
            assertFalse(b.saveIfCurrent(winner.savedVersion().copy(contentHash = "other"), other))
            assertFalse(b.saveIfCurrent(winner.savedVersion().copy(documentId = "other"), other))
            assertTrue(a.saveIfCurrent(winner.savedVersion(), winner))
            val sameGeneration = winner.copy(lastExportedRevision = winner.revision)
            assertEquals(winner.contentHash(), sameGeneration.contentHash())
            assertFalse(a.saveIfCurrent(winner.savedVersion(), sameGeneration))
            assertFalse(a.saveIfCurrent(winner.savedVersion(), winner.copy(updatedAtMs = winner.updatedAtMs + 1)))
            assertArrayEquals(mainBytes, main.readBytes())
            assertArrayEquals(backupBytes, backup.readBytes())

            val accounted = winner.copy(persistGeneration = 7, lastExportedRevision = winner.revision)
            assertTrue(a.saveIfCurrent(winner.savedVersion(), accounted))
            assertEquals(accounted, (a.loadDraft("shared") as DraftLoadResult.Success).document)
            assertFalse(b.deleteIfCurrent("shared", winner.savedVersion()))
            assertTrue(a.deleteIfCurrent("shared", accounted.savedVersion()))
            assertFalse(b.saveIfCurrent(old, other.copy(revision = 20)))
            assertFalse(b.saveDraft(other.copy(revision = 20)))
            assertFalse(main.exists())
            assertFalse(backup.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun pendingDraftAndThumbnailArePreservedOnSaveDeleteAndRecovery() {
        for (suffix in listOf(".json.tmp", ".thumb.tmp")) {
            val root = Files.createTempDirectory("draft-pending").toFile()
            try {
                val store = newStore(root)
                val doc = ImageEditorDocument(documentId = "shared")
                val pending = File(store.draftsDir, "shared$suffix")
                val main = File(store.draftsDir, "shared.json")
                val backup = File(store.draftsDir, "shared.json.bak")
                pending.writeText("unknown")
                assertFalse(store.saveDraft(doc))
                assertFalse(main.exists())
                assertEquals("unknown", pending.readText())
                assertTrue(pending.delete())
                assertTrue(store.saveDraft(doc))
                val updated = doc.copy(revision = 1)
                assertTrue(store.saveIfCurrent(doc.savedVersion(), updated))
                val mainBytes = main.readBytes()
                val backupBytes = backup.readBytes()
                pending.writeText("unclaimed")
                assertFalse(store.saveIfCurrent(updated.savedVersion(), updated.copy(revision = 2)))
                assertFalse(store.deleteIfCurrent("shared", updated.savedVersion()))
                assertArrayEquals(mainBytes, main.readBytes())
                main.writeText("corrupted")
                assertNull(store.restoreFromBackup("shared"))
                assertEquals("corrupted", main.readText())
                assertEquals("unclaimed", pending.readText())
                assertArrayEquals(backupBytes, backup.readBytes())
            } finally { root.deleteRecursively() }
        }
    }

    @Test fun unclaimedLegacyAndUniqueDraftTempFilesStopAssetGc() {
        val root = Files.createTempDirectory("draft-pending-gc").toFile()
        try {
            val store = newStore(root)
            val asset = EditorAsset("pending", "pending.img", "fixture", 10, 10, "PNG", 3, "0")
            val file = store.resolveAssetFile(asset).apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val doc = ImageEditorDocument(documentId = "shared", assets = mapOf(asset.assetId to asset))
            val encoded = imageEditorJson.encodeToString(ImageEditorDocument.serializer(), doc)
            for (name in listOf("shared.json.tmp", ".shared.json.283023.tmp")) {
                val staged = File(store.draftsDir, name).apply { writeText(encoded) }
                val result = store.gcUnusedAssetsDetailed()
                assertEquals(0, result.deletedCount)
                val blocked = result.scanResult as ImageDraftStore.AssetReferenceScanResult.Incomplete
                assertTrue(name in blocked.blockingSources)
                assertEquals(encoded, staged.readText())
                assertArrayEquals(byteArrayOf(1, 2, 3), file.readBytes())
                staged.writeText("{")
                assertEquals(0, store.gcUnusedAssets())
                assertTrue(file.isFile)
                assertTrue(staged.delete())
            }
            assertEquals(1, store.gcUnusedAssets())
            assertFalse(file.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun missingPrimaryOrUnrecognizedSiblingNeverBecomesAFreshSlot() {
        val root = Files.createTempDirectory("draft-predecessor-loss").toFile()
        try {
            val store = newStore(root)
            val doc = ImageEditorDocument(documentId = "shared")
            assertTrue(store.saveDraft(doc))
            val sidecar = File(root, "drafts/shared.json.tmp")
            assertTrue(sidecar.mkdir())
            assertFalse(store.deleteIfCurrent("shared", doc.savedVersion()))
            assertTrue(File(root, "drafts/shared.json").isFile)
            assertTrue(sidecar.delete())
            assertTrue(File(root, "drafts/shared.json").delete())
            assertFalse(store.saveIfCurrent(doc.savedVersion(), doc.copy(revision = 1)))
            assertFalse(store.saveDraft(doc))
            assertFalse(store.deleteIfCurrent("shared", null))

            val backup = File(root, "drafts/shared.json.bak")
            backup.writeText(imageEditorJson.encodeToString(ImageEditorDocument.serializer(), doc))
            val recovery = store.listDrafts().corrupted.single { it.documentId == "shared" }
            assertTrue(recovery.hasBackup)
            val repaired = requireNotNull(store.restoreFromBackup("shared"))
            assertEquals(doc.contentHash(), repaired.contentHash())
            assertTrue(store.isCurrent(repaired.savedVersion()))
            assertFalse(store.isCurrent(doc.savedVersion()))
            assertTrue(backup.isFile)
        } finally { root.deleteRecursively() }
    }

    @Test fun unknownFutureSchemaIsPreservedWithoutOverwritingAndPathTraversalRejected() {
        val root = Files.createTempDirectory("draft-schema").toFile()
        try {
            val store = newStore(root)
            val futureRaw = """{"schemaVersion":99,"documentId":"future-doc","revision":5,"name":"Future"}"""
            val futureFile = File(store.draftsDir, "future-doc.json").apply { writeText(futureRaw, Charsets.UTF_8) }

            val load = store.loadDraft("future-doc")
            assertTrue(load is DraftLoadResult.UnsupportedSchema)
            assertEquals(99, (load as DraftLoadResult.UnsupportedSchema).foundVersion)
            // 拒绝静默覆盖高版本文件
            assertThrows(IllegalStateException::class.java) {
                store.saveDraft(ImageEditorDocument(documentId = "future-doc", revision = 10, name = "Overwrite"))
            }
            assertEquals(futureRaw, futureFile.readText(Charsets.UTF_8))

            // 路径越界必须拒绝
            assertThrows(IllegalArgumentException::class.java) { store.loadDraft("../escape") }
            assertThrows(IllegalArgumentException::class.java) {
                store.resolveAssetFile(EditorAsset("a", "../secret.png", "x", 10, 10, "PNG", 10, "0"))
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun assetLeaseProtectsUndoAndExportAssetsDuringGarbageCollection() {
        val root = Files.createTempDirectory("draft-lease").toFile()
        try {
            val store = newStore(root)
            val leased = File(store.assetsDir, "asset-undo.img").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val orphan = File(store.assetsDir, "asset-orphan.img").apply { writeBytes(byteArrayOf(4, 5, 6)) }

            store.acquireAssetLease("undo-stack", setOf("asset-undo"))
            val removed = store.gcUnusedAssets()
            assertEquals(1, removed)
            assertTrue("Leased asset must remain readable", leased.isFile)
            assertFalse("Orphan asset should be deleted", orphan.isFile)

            store.releaseAssetLease("undo-stack")
            assertEquals(1, store.gcUnusedAssets())
            assertFalse(leased.isFile)
        } finally { root.deleteRecursively() }
    }

    @Test fun externalIntentDecoderSeparatesActionEditExtraOutputAndRejectsExternalFileUri() {
        val inputUri = Uri.parse("content://media/external/images/media/42")
        val outputUri = Uri.parse("content://media/external/images/media/99")

        // 标准 ACTION_EDIT 无 EXTRA_OUTPUT
        val editOnly = Intent(Intent.ACTION_EDIT).setDataAndType(inputUri, "image/jpeg")
        val dec1 = requireNotNull(ImageEditorActivity.decodeImageEditorIntent(editOnly) { true })
        assertEquals(ExternalEntryMode.ACTION_EDIT, dec1.mode)
        assertEquals(listOf(inputUri), dec1.uris)
        assertNull(dec1.callerOutputUri)
        assertFalse(dec1.callerOutputWritable)

        // ACTION_EDIT 带独立可写 EXTRA_OUTPUT
        val editWithOut = Intent(Intent.ACTION_EDIT).setDataAndType(inputUri, "image/jpeg").putExtra(MediaStore.EXTRA_OUTPUT, outputUri)
        val dec2 = requireNotNull(ImageEditorActivity.decodeImageEditorIntent(editWithOut) { it == outputUri })
        assertEquals(outputUri, dec2.callerOutputUri)
        assertTrue(dec2.callerOutputWritable)

        // EXTRA_OUTPUT 与源 URI 相同：不视为可覆盖目标
        val editSameOut = Intent(Intent.ACTION_EDIT).setDataAndType(inputUri, "image/jpeg").putExtra(MediaStore.EXTRA_OUTPUT, inputUri)
        val dec3 = requireNotNull(ImageEditorActivity.decodeImageEditorIntent(editSameOut) { true })
        assertNull(dec3.callerOutputUri)

        // 外部 arbitrary file:// 必须拒绝
        val badFileIntent = Intent(Intent.ACTION_EDIT).setDataAndType(Uri.parse("file:///sdcard/secret.jpg"), "image/jpeg")
        assertNull(ImageEditorActivity.decodeImageEditorIntent(badFileIntent) { true })

        // 多图显式分享
        val multi = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(inputUri, outputUri))
        }
        val decMulti = requireNotNull(ImageEditorActivity.decodeImageEditorIntent(multi) { false })
        assertEquals(ExternalEntryMode.SHARE_MULTIPLE, decMulti.mode)
        assertEquals(2, decMulti.uris.size)
    }
}
