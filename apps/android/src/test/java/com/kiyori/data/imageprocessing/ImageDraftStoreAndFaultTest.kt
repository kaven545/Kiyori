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
            assertTrue(store.saveDraft(docV2))
            // 迟到的旧修订保存必须被拒绝，不能覆盖新修订
            assertFalse(store.saveDraft(docV1))
            val loaded = store.loadDraft("doc-alpha") as DraftLoadResult.Success
            assertEquals("第二版", loaded.document.name)
            assertEquals(2L, loaded.document.revision)

            // 损坏主文件后应能从 .json.bak 恢复
            File(store.draftsDir, "doc-alpha.json").writeText("{corrupted-json", Charsets.UTF_8)
            val recovered = store.loadDraft("doc-alpha") as DraftLoadResult.Success
            assertTrue(recovered.recoveredFromBackup)
            assertEquals("第一版", recovered.document.name)

            // 删除后墓碑阻断迟到保存复活草稿
            assertTrue(store.deleteDraft("doc-alpha"))
            assertFalse(store.saveDraft(docV2.copy(revision = 3)))
            assertTrue(store.loadDraft("doc-alpha") is DraftLoadResult.NotFound)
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
