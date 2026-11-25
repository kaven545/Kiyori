package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import com.kiyori.data.imageprocessing.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageEditorStateTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun registerContentPng(name: String, width: Int, height: Int, color: Int = Color.BLUE): Uri {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bmp.recycle()
        return Uri.parse("content://test.editor.input/$name").also { uri ->
            shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        }
    }

    private fun awaitCondition(timeoutMs: Long = 8000L, predicate: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(15)
        }
        fail("Condition timed out after ${timeoutMs}ms")
    }

    private fun newVm(tempDir: File): Pair<ImageEditorViewModel, ViewModelStore> {
        val store = ImageDraftStore(File(tempDir, "drafts"), File(tempDir, "assets"), File(tempDir, "presets"))
        val vm = ImageEditorViewModel(app, draftStoreOverride = store)
        val owner = ViewModelStore().apply { put("test-editor", vm) }
        return vm to owner
    }

    @Test fun sliderDraftCoalescesToSingleUndoEntryAndCancelDropsNoHistory() {
        val root = Files.createTempDirectory("editor-state-undo").toFile()
        val (vm, owner) = newVm(root)
        try {
            vm.importUris(listOf(registerContentPng("sample", 80, 60)))
            awaitCondition { vm.state.value.document != null && !vm.state.value.jobs.hasBlockingOperation }

            // 多次滑动实时预览草案，不污染撤销栈
            vm.selectTool(EditorToolCategory.ADJUST)
            vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 0.2f)) }
            vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 0.6f)) }
            vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 1.0f)) }
            assertFalse(vm.state.value.canUndo)
            assertTrue(vm.state.value.hasUncommittedToolDraft)

            // 取消工具草案：恢复原值且不落历史
            vm.cancelToolDraft()
            assertFalse(vm.state.value.hasUncommittedToolDraft)
            assertFalse(vm.state.value.canUndo)
            assertEquals(0f, vm.state.value.document!!.adjustments.exposure, 1e-4f)

            // 再次拖动并点击应用：只落 1 条历史
            vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(contrast = 0.3f)) }
            vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(contrast = 0.7f)) }
            vm.applyToolDraft("应用调节")
            assertTrue(vm.state.value.canUndo)
            assertEquals(0.7f, vm.state.value.document!!.adjustments.contrast, 1e-4f)

            // 撤销与重做
            vm.undo()
            assertEquals(0f, vm.state.value.document!!.adjustments.contrast, 1e-4f)
            assertTrue(vm.state.value.canRedo)
            vm.redo()
            assertEquals(0.7f, vm.state.value.document!!.adjustments.contrast, 1e-4f)
        } finally {
            owner.clear()
            root.deleteRecursively()
        }
    }

    @Test fun externalRequestConflictProtectsUnsavedDraftAndConsumesRequestOnce() {
        val root = Files.createTempDirectory("editor-state-conflict").toFile()
        val (vm, owner) = newVm(root)
        try {
            vm.createBlankCanvas(200, 200, Color.WHITE, "正在编辑的草稿")
            vm.addTextLayer("未导出文字")
            assertTrue(vm.state.value.hasUnsavedExportChanges)

            val incomingUri = registerContentPng("incoming", 60, 40, Color.GREEN)
            val req = ExternalEditorRequest(requestId = "req-once-1", mode = ExternalEntryMode.ACTION_EDIT, uris = listOf(incomingUri))
            vm.handleExternalRequest(req)
            // 不静默覆盖当前未导出草稿，而是弹出冲突仲裁
            assertEquals("req-once-1", vm.state.value.pendingExternalConflict?.requestId)
            assertEquals("正在编辑的草稿", vm.state.value.document?.name)

            // 选择“作为图层添加”
            vm.resolveExternalConflict("add_overlay")
            awaitCondition { vm.state.value.document!!.layers.any { it is EditorLayer.ImageOverlayLayer } && !vm.state.value.jobs.hasBlockingOperation }
            assertEquals("正在编辑的草稿", vm.state.value.document?.name)

            // 相同 requestId 重放必须一次性去重，不重复触发
            vm.handleExternalRequest(req)
            assertNull(vm.state.value.pendingExternalConflict)
        } finally {
            owner.clear()
            root.deleteRecursively()
        }
    }

    @Test fun batchModeValidatesPerImageAspectAndExecutesWithItemAccounting() {
        val root = Files.createTempDirectory("editor-state-batch").toFile()
        val (vm, owner) = newVm(root)
        try {
            val u1 = registerContentPng("b1", 400, 200, Color.RED)
            val u2 = registerContentPng("b2", 120, 300, Color.CYAN)
            vm.importUris(listOf(u1, u2), openAsBatch = true)
            awaitCondition { vm.state.value.batchItems.size == 2 && !vm.state.value.jobs.hasBlockingOperation }

            vm.updateBatchSettings { it.copy(batchResizeMode = ImageResizeMode.PERCENT, batchPercent = "50", batchFormat = ImageOutputFormat.PNG) }
            val targets = vm.validateBatch().getOrThrow()
            assertEquals(listOf(ImageSize(200, 100), ImageSize(60, 150)), targets)

            vm.runBatchExport(saveToGallery = false)
            awaitCondition { !vm.state.value.jobs.hasBlockingOperation && vm.state.value.batchItems.all { it.status == BatchItemStatus.DONE } }
            assertEquals(listOf(ImageSize(200, 100), ImageSize(60, 150)), vm.state.value.batchItems.map { it.targetSize })
            assertTrue(vm.state.value.batchItems.all { it.outputFile?.isFile == true && (it.outputBytes ?: 0L) > 0L })
        } finally {
            owner.clear()
            root.deleteRecursively()
        }
    }
}
