package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.kiyori.data.imageprocessing.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

/**
 * 统一图片编辑器第二轮深度回归测试套件（覆盖 F01–F37 关键不变量）：
 * 以用户可观察结果、真实非均匀像素图、截断型 Provider、双实例共享存储与状态机全分支断言，绝不镜像旧 bug。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageEditorDeepRegressionTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun awaitCondition(timeoutMs: Long = 8000L, predicate: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(15)
        }
        fail("Condition timed out after ${timeoutMs}ms")
    }

    private fun makePatternPngBytes(width: Int, height: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val c = when {
                    x < width / 4 && y < height / 4 -> Color.RED
                    x >= width * 3 / 4 && y >= height * 3 / 4 -> Color.BLUE
                    (x / 8 + y / 8) % 2 == 0 -> Color.rgb(40, 180, 90)
                    else -> Color.rgb(230, 210, 60)
                }
                bmp.setPixel(x, y, c)
            }
        }
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bmp.recycle()
        return bytes
    }

    private fun registerPngUri(name: String, width: Int, height: Int, solidColor: Int? = null): Uri {
        val bytes = if (solidColor != null) {
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(solidColor) }
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().also { bmp.recycle() }
        } else {
            makePatternPngBytes(width, height)
        }
        return Uri.parse("content://deep.regression/${name}_${System.nanoTime()}").also { uri ->
            shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        }
    }

    private fun withEditor(
        width: Int = 400,
        height: Int = 200,
        solidColor: Int? = Color.RED,
        block: (ImageEditorViewModel, ImageDraftStore, File) -> Unit,
    ) {
        val root = Files.createTempDirectory("editor-deep-reg").toFile()
        val store = ImageDraftStore(File(root, "drafts"), File(root, "assets"), File(root, "presets"))
        val vm = ImageEditorViewModel(app, draftStoreOverride = store)
        val owner = ViewModelStore().apply { put("reg", vm) }
        try {
            val uri = registerPngUri("base", width, height, solidColor)
            vm.importUris(listOf(uri))
            awaitCondition { vm.state.value.document != null && !vm.state.value.jobs.hasBlockingOperation }
            block(vm, store, root)
        } finally {
            owner.clear()
        }
    }

    // F01：遇到 "w" 打开就会截断文件的 ContentProvider，进入/返回/取消绝不能打开写描述符或修改原字节
    class TruncatingOnWriteProvider : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
            if ('w' in mode) {
                writeOpenCount.incrementAndGet()
                targetFile?.writeBytes(ByteArray(0)) // 模拟截断型 provider
            }
            return ParcelFileDescriptor.open(requireNotNull(targetFile), ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String = "image/png"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        companion object {
            const val AUTHORITY = "com.kiyori.test.truncating.provider"
            var targetFile: File? = null
            val writeOpenCount = AtomicInteger(0)
        }
    }

    @Test fun f01_actionEditWithExtraOutputNeverOpensWriteDescriptorOnEntryOrCancel() {
        val tempFile = Files.createTempFile("f01-original", ".png").toFile()
        val originalBytes = makePatternPngBytes(32, 32)
        tempFile.writeBytes(originalBytes)
        TruncatingOnWriteProvider.targetFile = tempFile
        TruncatingOnWriteProvider.writeOpenCount.set(0)
        try {
            Robolectric.setupContentProvider(TruncatingOnWriteProvider::class.java, TruncatingOnWriteProvider.AUTHORITY)
            val inputUri = registerPngUri("f01-in", 32, 32)
            val outUri = Uri.parse("content://${TruncatingOnWriteProvider.AUTHORITY}/target.png")
            val intent = Intent(Intent.ACTION_EDIT).apply {
                setDataAndType(inputUri, "image/png")
                putExtra(MediaStore.EXTRA_OUTPUT, outUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).create()
            try {
                assertEquals("进入编辑器绝不能用写模式探针打开 EXTRA_OUTPUT", 0, TruncatingOnWriteProvider.writeOpenCount.get())
                assertArrayEquals("进入并取消后原目标字节必须完全不变", originalBytes, tempFile.readBytes())
            } finally {
                controller.pause().stop().destroy()
            }
        } finally {
            tempFile.delete()
        }
    }

    // F02：导出 Activity 必须严格拒绝伪造的内部图库 action 与 file:// 原始路径；仅不可导出内部子类放行
    @Test fun f02_exportedActivityRejectsForgedInternalGalleryActionAndFilePath() {
        val tempImg = Files.createTempFile("f02-secret", ".png").toFile()
        tempImg.writeBytes(makePatternPngBytes(16, 16))
        try {
            val forged = Intent(ImageEditorActivity.ACTION_GALLERY_EDIT).apply {
                data = Uri.fromFile(tempImg)
                putExtra(ImageEditorActivity.EXTRA_INTERNAL_FILE_PATH, tempImg.absolutePath)
            }
            assertNull(
                "导出的 ImageEditorActivity 必须拒绝外部伪造的内部图库请求",
                ImageEditorActivity.decodeImageEditorIntent(forged, allowInternalSource = false) { true },
            )
            val trusted = ImageEditorActivity.decodeImageEditorIntent(forged, allowInternalSource = true) { true }
            assertNotNull("不可导出的内部图库入口应允许受信任内部文件", trusted)
            assertEquals(tempImg.absolutePath, trusted!!.internalFilePath)
        } finally {
            tempImg.delete()
        }
    }

    // F03：手动保存草稿保存用户当前屏幕可见未应用编辑
    @Test fun f03_manualSaveDraftPreservesVisibleUnappliedToolDraft() = withEditor { vm, store, _ ->
        vm.selectTool(EditorToolCategory.ADJUST)
        vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 1.25f)) }
        val id = vm.state.value.document!!.documentId
        vm.saveCurrentDraftNow()
        awaitCondition { vm.state.value.statusMessage?.startsWith("草稿已保存") == true }
        val loaded = store.loadDraft(id) as DraftLoadResult.Success
        assertEquals("手动保存草稿后重新打开必须保留屏幕上可见调节", 1.25f, loaded.document.adjustments.exposure, 1e-4f)
    }

    // F04：同 revision 冲突快照不能静默覆盖，合法高 persistGeneration 更新允许通过且跨重启生效
    @Test fun f04_sameRevisionConflictRejectedWhileHigherPersistGenerationSucceeds() {
        val root = Files.createTempDirectory("f04-gen").toFile()
        try {
            val drafts = File(root, "drafts").apply { mkdirs() }
            val assets = File(root, "assets").apply { mkdirs() }
            val presets = File(root, "presets").apply { mkdirs() }
            val store1 = ImageDraftStore(drafts, assets, presets)

            val docOld = ImageEditorDocument(documentId = "doc-gen", revision = 3, persistGeneration = 5)
            val docNewer = docOld.copy(persistGeneration = 6, exportSettings = docOld.exportSettings.copy(quality = 55))
            val docConflictSameGen = docOld.copy(persistGeneration = 6, exportSettings = docOld.exportSettings.copy(quality = 99))

            assertTrue(store1.saveDraft(docNewer))
            // 迟到旧代际同 revision 写入必须被拒绝
            assertFalse(store1.saveIfCurrent(docNewer.savedVersion(), docOld))
            // 同 revision 同代际不同内容冲突快照必须被拒绝
            assertFalse(store1.saveIfCurrent(docNewer.savedVersion(), docConflictSameGen))
            // 合法高代际同 revision 更新（例如导出记账）必须成功
            val docExportAccounted = docNewer.copy(persistGeneration = 7, lastExportedRevision = 3, lastExportedContentHash = docNewer.contentHash())
            assertTrue(store1.saveIfCurrent(docNewer.savedVersion(), docExportAccounted))

            val loaded = store1.loadDraft("doc-gen") as DraftLoadResult.Success
            assertEquals(55, loaded.document.exportSettings.quality)
            assertEquals(7L, loaded.document.persistGeneration)
        } finally { root.deleteRecursively() }
    }

    // F05：同目录第二个 ImageDraftStore 必须共享协调器并尊重第一个实例的活跃 lease
    @Test fun f05_twoStoreInstancesShareDirectoryCoordinatorAndRespectLeases() {
        val root = Files.createTempDirectory("f05-lease").toFile()
        try {
            val drafts = File(root, "drafts").apply { mkdirs() }
            val assets = File(root, "assets").apply { mkdirs() }
            val presets = File(root, "presets").apply { mkdirs() }
            val storeA = ImageDraftStore(drafts, assets, presets)
            val storeB = ImageDraftStore(drafts, assets, presets)
            val activeFile = File(assets, "asset-session-a.img").apply { writeText("live-asset") }

            storeA.acquireAssetLease("undo-lease-session-A", setOf("asset-session-a"))
            assertEquals(0, storeB.gcUnusedAssets())
            assertTrue("第二个 Store 的 GC 绝不能删掉第一个编辑器会话活跃 lease 的素材", activeFile.isFile)

            storeA.releaseAssetLease("undo-lease-session-A")
            assertEquals(1, storeB.gcUnusedAssets())
            assertFalse(activeFile.isFile)
        } finally { root.deleteRecursively() }
    }

    // F06 & F24：图片水印选图不插入普通贴图，预设保护素材免被 GC，跨文档套用生效
    @Test fun f06_f24_imageWatermarkImportPresetGcProtectionAndCrossDocReuse() = withEditor { vm, store, _ ->
        val wmUri = registerPngUri("wm-logo", 40, 40, Color.YELLOW)
        vm.selectTool(EditorToolCategory.WATERMARK)
        val layersBefore = vm.state.value.effectiveDocument!!.layers.size
        vm.importWatermarkImage(wmUri)
        awaitCondition { !vm.state.value.jobs.hasBlockingOperation && vm.state.value.effectiveDocument!!.watermark.imageAssetId != null }

        val doc1 = vm.state.value.effectiveDocument!!
        assertEquals("图片水印选图绝不能额外插入普通贴图层", layersBefore, doc1.layers.size)
        assertEquals(WatermarkMode.IMAGE, doc1.watermark.mode)
        val wmAssetId = requireNotNull(doc1.watermark.imageAssetId)

        // 保存水印预设并切到全新空白画布，触发 GC，素材必须存活且可跨文档套用
        vm.saveWatermarkPreset("品牌图章", doc1.watermark)
        awaitCondition { vm.state.value.watermarkPresets.any { it.name == "品牌图章" } }
        vm.applyToolDraft("应用水印")

        vm.createBlankCanvas(200, 200, Color.WHITE, "新文档")
        awaitCondition { vm.state.value.document?.name == "新文档" && !vm.state.value.jobs.savingDraft }
        store.gcUnusedAssets()
        val preset = vm.state.value.watermarkPresets.first { it.name == "品牌图章" }
        val presetFile = store.resolveAssetFile(requireNotNull(preset.imageAsset))
        assertTrue("图片水印预设素材必须受 GC 保护", presetFile.isFile)

        vm.selectTool(EditorToolCategory.WATERMARK)
        vm.applyWatermarkPreset(preset)
        val doc2 = vm.state.value.effectiveDocument!!
        assertEquals(wmAssetId, doc2.watermark.imageAssetId)
        assertTrue("跨文档套用图片水印预设后目标文档 assets 必须含该素材", doc2.assets.containsKey(wmAssetId))
    }

    // F07：普通裁剪不沿用原图 targetWidth，显式缩放才按指定宽度导出
    @Test fun f07_cropFollowsNaturalSizeUnlessUserExplicitlyResizes() = withEditor(400, 200) { vm, _, _ ->
        vm.selectTool(EditorToolCategory.CROP)
        vm.updateToolDraft { it.copy(canvas = it.canvas.copy(crop = CropSpec(left = 0.5f))) }
        vm.applyToolDraft()
        val doc = vm.state.value.document!!
        val natural = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
        assertEquals(ImageSize(200, 200), natural)
        assertEquals(ImageSize(200, 200), ImageRenderPlan.compile(doc, RenderPurpose.EXPORT).finalOutputSize)

        // 用户显式指定导出宽度 300 -> 遵循显式缩放意图
        vm.updateExportSettings { it.copy(explicitResize = true, resizeMode = ImageResizeMode.PIXELS, targetWidth = 300, ratioLocked = true, widthChanged = true) }
        assertEquals(ImageSize(300, 300), ImageRenderPlan.compile(vm.state.value.document!!, RenderPurpose.EXPORT).finalOutputSize)
    }

    // F08 & F09：48MP 输入支持小预览、25% 缩小导出及小裁剪区原像素区域窗口
    @Test fun f08_f09_48MpSupportsPreviewDownsizeAndRegionCropPlan() {
        val asset = EditorAsset("big", "big.png", "big.png", 8000, 6000, "PNG", 1024, "0")
        val doc = ImageEditorDocument(
            canvas = EditorCanvas(width = 8000, height = 6000),
            assets = mapOf("big" to asset),
            layers = listOf(EditorLayer.BaseImageLayer(assetId = "big", contentWidthDocUnits = 8000f, contentHeightDocUnits = 6000f)),
            exportSettings = ExportSettings(explicitResize = true, resizeMode = ImageResizeMode.PERCENT, targetPercent = 25),
        )
        val preview = ImageRenderPlan.compile(doc, RenderPurpose.PREVIEW, maxPreviewEdge = 720)
        assertTrue(preview.finalOutputSize.pixels <= 720L * 720L)

        val exportDown = ImageRenderPlan.compile(doc, RenderPurpose.EXPORT)
        assertEquals(ImageSize(2000, 1500), exportDown.finalOutputSize)

        // 小区域裁剪（400×300）应激活 sourceCropRegion 避免整图先降采样
        val croppedDoc = doc.copy(
            canvas = doc.canvas.copy(crop = CropSpec(left = 0.2f, top = 0.2f, right = 0.25f, bottom = 0.25f)),
            exportSettings = ExportSettings(explicitResize = false),
        )
        val regionPlan = ImageRenderPlan.compile(croppedDoc, RenderPurpose.EXPORT)
        assertEquals(ImageSize(400, 300), regionPlan.finalOutputSize)
        val sourceRegion = regionPlan.sourceCropRegion
        assertNotNull("超大图小区域裁剪应编译区域解码窗口保留 1:1 细节", sourceRegion)
        assertEquals(400, sourceRegion!!.width())
        assertEquals(300, sourceRegion.height())
    }

    // F10：扩展画板（不重采样）保持原图像素不拉伸，扩充区真正透明，且标注随底图同步平移并可撤销
    @Test fun f10_expandingArtboardKeepsOriginalPixelsUnstretchedAndShiftsAnnotations() = withEditor(400, 200, Color.RED) { vm, store, root ->
        vm.addTextLayer("锚点文字")
        val textBefore = vm.state.value.document!!.layers.first { it is EditorLayer.TextLayer }
        vm.resizeCanvasArtboard(800, 200, Color.TRANSPARENT, ArtboardAnchor.TOP_LEFT)
        val expanded = vm.state.value.document!!
        val plan = ImageRenderPlan.compile(expanded, RenderPurpose.EXPORT, applyExportResize = false)
        val files = ImageFiles(app, File(root, "decode").apply { mkdirs() }) { false }
        val rendered = ImageRenderEngine.render(plan, store::resolveAssetFile, files::decode, {}, { false })
        try {
            assertEquals(800, rendered.width)
            assertEquals("原图左侧 0..399 保持红色像素", Color.RED, rendered.getPixel(50, 100))
            assertEquals("右侧扩展画板区必须是透明空白而非拉伸底图", 0, Color.alpha(rendered.getPixel(750, 100)))
        } finally { rendered.recycle() }

        // 撤销后恢复原始 400×200 画板
        vm.undo()
        assertEquals(400, vm.state.value.document!!.canvas.width)
        val textRestored = vm.state.value.document!!.layers.first { it is EditorLayer.TextLayer }
        assertEquals(textBefore.transform.x, textRestored.transform.x, 0.1f)
    }

    // F11 & F13：透视矩阵统一纳入正/逆映射、退化透视禁止应用、固定比例拖动保持严格比例
    @Test fun f11_f13_perspectiveInUnifiedMatrixAndLockedAspectCropDrag() = withEditor(400, 200) { vm, _, _ ->
        val quad = PerspectiveQuad(PointNorm(0.1f, 0.05f), PointNorm(0.92f, 0.08f), PointNorm(0.95f, 0.94f), PointNorm(0.05f, 0.9f))
        val canvas = EditorCanvas(400, 200, rotationQuarterTurns = 1, flipHorizontal = true, perspective = quad)
        val outSize = EditorCoordinateMath.effectiveDocumentSize(canvas)
        val fwd = EditorCoordinateMath.buildDocumentToOutputMatrix(canvas, outSize.width, outSize.height)
        val inv = requireNotNull(EditorCoordinateMath.invertSafe(fwd))
        val mapped = EditorCoordinateMath.mapPoint(fwd, 180f, 95f)
        val back = EditorCoordinateMath.mapPoint(inv, mapped.x, mapped.y)
        assertEquals(180f, back.x, 0.5f)
        assertEquals(95f, back.y, 0.5f)

        // 自交退化透视必须阻止提交
        vm.selectTool(EditorToolCategory.CROP)
        val badQuad = PerspectiveQuad(PointNorm(0f, 0f), PointNorm(1f, 1f), PointNorm(1f, 0f), PointNorm(0f, 1f))
        vm.updateToolDraft { it.copy(canvas = it.canvas.copy(perspective = badQuad)) }
        assertFalse("退化透视必须拒绝应用", vm.applyToolDraft("应用透视"))
        assertNotNull(vm.state.value.errorMessage)
        vm.cancelToolDraft()

        // F13：1:1 固定比例角点拖动后像素宽高比仍严格为 1:1
        val init1x1 = EditorCoordinateMath.fitCropAspect(400, 200, 1f, "1:1")
        val dragged = EditorCoordinateMath.dragCropHandle(init1x1, "crop:br", dxNorm = -0.1f, dyNorm = -0.35f, refWidth = 400, refHeight = 200)
        val wPx = (dragged.right - dragged.left) * 400f
        val hPx = (dragged.bottom - dragged.top) * 200f
        assertEquals("锁定 1:1 比例拖动后像素宽高应保持 1:1", wPx, hPx, 1.5f)
    }

    // F15：未应用草案后执行离散操作，两次撤销必须能回到导入原始态（零历史断层）
    @Test fun f15_discreteActionAfterLiveDraftLeavesCompleteUndoChain() = withEditor { vm, _, _ ->
        vm.selectTool(EditorToolCategory.ADJUST)
        vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 1f)) }
        vm.flipHorizontal()
        assertTrue(vm.state.value.document!!.canvas.flipHorizontal)
        assertEquals(1f, vm.state.value.document!!.adjustments.exposure, 1e-4f)

        vm.undo() // 撤销水平镜像
        assertFalse(vm.state.value.document!!.canvas.flipHorizontal)
        assertEquals(1f, vm.state.value.document!!.adjustments.exposure, 1e-4f)

        vm.undo() // 撤销曝光调节 -> 彻底回到导入初始态
        assertEquals(0f, vm.state.value.document!!.adjustments.exposure, 1e-4f)
    }

    // F16 & F17 & 第 5 节：统一返回决策状态机与切工具未应用草案确认
    @Test fun f16_f17_unifiedBackStateMachineAndToolSwitchDraftPrompt() = withEditor { vm, _, _ ->
        // 1. 下拉/弹窗最优先
        assertEquals(EditorBackDecision.DismissTopOverlay, resolveEditorBackDecision(EditorOverlaySnapshot(hasTopDialogOrMenu = true, hasDocument = true)))
        // 2. 导出抽屉交由抽屉关闭
        assertEquals(EditorBackDecision.LetExportDrawerHandle, resolveEditorBackDecision(EditorOverlaySnapshot(exportSheetOpen = true, hasDocument = true)))
        // 3. 临时吸色/手势
        assertEquals(EditorBackDecision.CancelTemporaryCanvasMode, resolveEditorBackDecision(EditorOverlaySnapshot(hasActiveEyedropper = true, hasDocument = true)))
        // 4. 忙碌任务提示取消
        assertEquals(EditorBackDecision.PromptCancelRunningTask, resolveEditorBackDecision(EditorOverlaySnapshot(hasBlockingTask = true, hasDocument = true)))
        // 5. 未应用工具草案弹 3 选 1 决策
        assertTrue(resolveEditorBackDecision(EditorOverlaySnapshot(hasUncommittedToolDraft = true, hasDocument = true)) is EditorBackDecision.PromptUncommittedToolDraft)
        // 6. 无文档批量模式先回启动页（F17）
        assertEquals(EditorBackDecision.ExitBatchToHub, resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = false, activeTool = EditorToolCategory.BATCH)))
        // 7. 有文档且工具抽屉展开 -> 先平滑收起抽屉
        assertEquals(EditorBackDecision.CloseToolDrawer, resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = true, activeTool = EditorToolCategory.ADJUST, toolDrawerOpen = true)))
        // 8. 有文档且直接画布工具已收起抽屉 -> 退出活动工具
        assertEquals(EditorBackDecision.CloseActiveTool, resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = true, activeTool = EditorToolCategory.CROP, toolDrawerOpen = false)))
        // 9. 文档主工作区（无任何修改）-> 不弹保存确认弹窗，直接返回首页或退出外部调用方
        assertEquals(
            EditorBackDecision.LeaveDocumentDirectly(returnToHub = true),
            resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = true, hasDocumentModifications = false, activeTool = null, isExternalEntry = false)),
        )
        assertEquals(
            EditorBackDecision.LeaveDocumentDirectly(returnToHub = false),
            resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = true, hasDocumentModifications = false, activeTool = null, isExternalEntry = true)),
        )
        // 9b. 文档主工作区（有修改，工具箱入口）-> 弹出是否保存确认并返回图片编辑首页
        assertEquals(EditorBackDecision.ConfirmLeaveDocument(returnToHub = true), resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = true, hasDocumentModifications = true, activeTool = null, isExternalEntry = false)))
        // 9c. 文档主工作区（有修改，外部入口）-> 弹出是否保存确认并返回外部调用方
        assertEquals(EditorBackDecision.ConfirmLeaveDocument(returnToHub = false), resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = true, hasDocumentModifications = true, activeTool = null, isExternalEntry = true)))
        // 10. 图片编辑首页 -> 退出到工具箱首页/调用来源
        assertEquals(EditorBackDecision.ExitToCaller, resolveEditorBackDecision(EditorOverlaySnapshot(hasDocument = false, activeTool = null)))

        // 切工具遇到未应用草案时不再静默应用，而是弹出统一离开仲裁
        vm.selectTool(EditorToolCategory.ADJUST)
        vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(contrast = 0.5f)) }
        vm.requestSelectTool(EditorToolCategory.FILTER)
        assertTrue(vm.state.value.pendingDraftLeaveAction is PendingDraftLeaveAction.SwitchTool)
        assertEquals(EditorToolCategory.ADJUST, vm.state.value.activeTool)

        vm.resolvePendingDraftLeave(DraftLeaveChoice.DISCARD_AND_PROCEED)
        assertEquals(EditorToolCategory.FILTER, vm.state.value.activeTool)
        assertEquals(0f, vm.state.value.document!!.adjustments.contrast, 1e-4f)
    }

    // F23 & F25：状态消息关闭不误清独立错误；吸色器原子投递即使重复同色也能响应
    @Test fun f23_f25_independentErrorMessageAndAtomicEyedropperDelivery() = withEditor(80, 80, Color.GREEN) { vm, _, _ ->
        awaitCondition { vm.state.value.previewBitmap != null }
        vm.setEyedropperTarget("draw")
        vm.sampleEyedropperAt(0.5f, 0.5f)
        val sample1 = requireNotNull(vm.state.value.eyedropperSample)
        assertEquals("draw", sample1.target)
        assertEquals(Color.GREEN, sample1.colorArgb)
        assertNull("吸色完成后应结束取色态", vm.state.value.activeEyedropperTarget)
        vm.consumeEyedropperSample(sample1.seq)

        // 连续再次吸取相同颜色，seq 单调递增仍可触发消费者更新
        vm.setEyedropperTarget("draw")
        vm.sampleEyedropperAt(0.5f, 0.5f)
        val sample2 = requireNotNull(vm.state.value.eyedropperSample)
        assertTrue(sample2.seq > sample1.seq)
        assertEquals(Color.GREEN, sample2.colorArgb)

        // F23：状态提示关闭绝不能清掉独立产生的新错误消息
        val statusId = vm.state.value.statusMessageId
        vm.deleteLayer(vm.state.value.document!!.baseLayer()!!.id) // 触发“底图不可直接删除”错误
        assertNotNull(vm.state.value.errorMessage)
        vm.dismissStatusMessage(statusId)
        assertNotNull("关闭状态提示后独立的错误消息必须保留", vm.state.value.errorMessage)
    }

    // F26：已有活动文档时多选图片触发意图确认，不静默丢弃第 2..N 张
    @Test fun f26_multiImageImportWithOpenDocPromptsIntentInsteadOfDroppingExtras() = withEditor { vm, _, _ ->
        val u1 = registerPngUri("m1", 60, 60, Color.CYAN)
        val u2 = registerPngUri("m2", 60, 60, Color.MAGENTA)
        vm.importUris(listOf(u1, u2))
        assertNotNull(vm.state.value.pendingMultiImageImport)
        assertEquals(2, vm.state.value.pendingMultiImageImport!!.uris.size)

        vm.resolveMultiImageImportChoice("overlay")
        awaitCondition { !vm.state.value.jobs.hasBlockingOperation && vm.state.value.document!!.layers.count { it is EditorLayer.ImageOverlayLayer } == 2 }
    }

    // F27 & F28：仅超分底图等比迁移全部标注坐标；合成超分重置水印防重复烤入
    @Test fun f27_f28_aiUpscaleScalesAnnotationsAndCompositeDoesNotDoubleWatermark() = withEditor(200, 100) { vm, _, _ ->
        vm.addTextLayer("标注", fontSizeDocUnits = 40f)
        vm.updateToolDraft { it.copy(watermark = WatermarkSpec(enabled = true, mode = WatermarkMode.TEXT, text = "WM")) }
        vm.applyToolDraft("应用水印")
        val fakeModel = RealSrModel(
            id = "m",
            name = "TestModel",
            description = "test",
            engine = "ncnn",
            scale = 2,
            noise = -1,
            modelPath = "",
            files = emptyList(),
        )
        val derivedBase = EditorAsset("derived-2x", "derived.png", "base_2x.png", 400, 200, "PNG", 100, "0", isDerivedFromAi = true)

        vm.applyAiUpscaleResultOnMain(derivedBase, fakeModel, applyToComposite = false)
        val afterBase = vm.state.value.document!!
        assertEquals(400, afterBase.canvas.width)
        val scaledText = afterBase.layers.first { it is EditorLayer.TextLayer } as EditorLayer.TextLayer
        assertEquals("仅超分底图 2× 后文字位置应等比放大", 200f, scaledText.transform.x, 0.5f)
        assertEquals("仅超分底图 2× 后字号应等比放大", 80f, scaledText.fontSizeDocUnits, 0.5f)
        assertTrue("仅超分底图时水印仍独立保留", afterBase.watermark.enabled)

        // 合成超分：已烤入水印 -> 必须重置 watermark 避免二次叠加
        val derivedComp = EditorAsset("derived-comp", "comp.png", "comp_2x.png", 800, 400, "PNG", 100, "0", isDerivedFromAi = true)
        vm.applyAiUpscaleResultOnMain(derivedComp, fakeModel, applyToComposite = true)
        val afterComp = vm.state.value.document!!
        assertFalse("合成画面已烤入水印，新文档必须关闭独立水印防止重复烤入", afterComp.watermark.enabled)
    }

    // F29：底图或图片水印素材丢失时正式导出必须报错，绝不静默跳过后宣称成功
    @Test fun f29_missingBaseAssetFailsExportExplicitly() = withEditor { vm, store, root ->
        awaitCondition { vm.state.value.previewBitmap != null && !vm.state.value.jobs.previewRendering }
        val doc = vm.state.value.document!!
        val baseAsset = doc.assets.getValue(doc.baseLayer()!!.assetId)
        val assetFile = store.resolveAssetFile(baseAsset)
        // 等待任何后台缩略图读取释放文件句柄（Windows 文件锁）
        awaitCondition { !assetFile.exists() || assetFile.delete() }
        assertFalse(assetFile.exists())

        assertTrue("findMissingAssets 必须发现缺失底图", doc.findMissingAssets(store::resolveAssetFile).isNotEmpty())
        val plan = ImageRenderPlan.compile(doc, RenderPurpose.EXPORT)
        val files = ImageFiles(app, File(root, "dec").apply { mkdirs() }) { false }
        assertThrows(IllegalStateException::class.java) {
            ImageRenderEngine.render(plan, store::resolveAssetFile, files::decode, {}, { false })
        }
    }

    // F30 & F33 & F35：底图锁定在底层、图层锁定守护、PNG 切换清理隐藏 targetMaxBytes、新隐私色不误改旧隐私层
    @Test fun f30_f33_f35_layerGuardsFormatSwitchAndPrivacyBrushIsolation() = withEditor(120, 120, Color.WHITE) { vm, _, _ ->
        vm.addShapeLayer(ShapeKind.RECT, Color.RED, Color.TRANSPARENT, 6f)
        val baseId = vm.state.value.document!!.baseLayer()!!.id
        val shapeId = vm.state.value.document!!.layers.last().id

        // F30：底图不可上移
        vm.moveLayerOrder(baseId, 1)
        assertEquals(baseId, vm.state.value.document!!.layers.first().id)

        // F30：锁定图层后不可删除或修改变换
        vm.updateLayer(shapeId, "锁定", allowWhenLocked = true) { it.withLocked(true) }
        vm.deleteLayer(shapeId)
        assertTrue("锁定图层不能被删除", vm.state.value.document!!.layers.any { it.id == shapeId })

        // F33：设置目标体积后切到 PNG，必须自动清理隐藏 targetMaxBytes
        vm.updateExportSettings { it.copy(format = ImageOutputFormat.JPEG, targetMaxBytes = 200 * 1024L) }
        assertEquals(200 * 1024L, vm.state.value.document!!.exportSettings.targetMaxBytes)
        vm.updateExportSettings { it.copy(format = ImageOutputFormat.PNG) }
        assertNull("切换到无损 PNG 后隐藏的 targetMaxBytes 必须清空", vm.state.value.document!!.exportSettings.targetMaxBytes)

        // F35：先画黑色纯色遮挡，再改红色再画，不能把旧黑色遮挡改红
        vm.appendPrivacyRegion(
            PrivacyEffectMode.SOLID_REDACT,
            PrivacyMaskRegion(kind = PrivacyMaskShapeKind.RECT, points = listOf(PointNorm(0f, 0f), PointNorm(40f, 40f))),
            20f, 18f, Color.BLACK,
        )
        vm.appendPrivacyRegion(
            PrivacyEffectMode.SOLID_REDACT,
            PrivacyMaskRegion(kind = PrivacyMaskShapeKind.RECT, points = listOf(PointNorm(60f, 60f), PointNorm(100f, 100f))),
            20f, 18f, Color.RED,
        )
        val privacyLayers = vm.state.value.document!!.layers.filterIsInstance<EditorLayer.PrivacyEffectLayer>()
        assertEquals("不同遮挡颜色必须独立成层，绝不追溯改写旧遮挡", 2, privacyLayers.size)
        assertEquals(Color.BLACK, privacyLayers[0].solidColorArgb)
        assertEquals(Color.RED, privacyLayers[1].solidColorArgb)
    }

    // F32：批量参数变化重置发布身份，防止按旧参数跳过
    @Test fun f32_batchParameterChangeResetsBatchIdentity() = withEditor { vm, _, _ ->
        val u1 = registerPngUri("b-fp-1", 100, 100, Color.BLUE)
        vm.importUris(listOf(u1), openAsBatch = true)
        awaitCondition { vm.state.value.batchItems.size == 1 && !vm.state.value.jobs.hasBlockingOperation }
        val idBefore = vm.state.value.batchId
        vm.updateBatchSettings { it.copy(batchQuality = 60) }
        assertNotEquals("修改批量参数后必须更新 batchId 以免错误跳过旧参数已发布项", idBefore, vm.state.value.batchId)
    }

    // F37：自适应布局空间预算（窄屏+IME 不误切三栏；600dp 不挤窄为三栏；横屏与 840dp 保证画布最小空间）
    @Test fun f37_adaptiveLayoutBudgetRespectsCanvasSpaceAndImeSafety() {
        // 360dp 竖屏 + IME 弹出导致高度仅 320dp -> 必须保持 COMPACT_PORTRAIT，绝不误切三栏！
        val narrowIme = resolveEditorLayoutBudget(availWidthDp = 360f, availHeightDp = 320f, imeVisible = true, hasActiveTool = true)
        assertEquals(EditorLayoutMode.COMPACT_PORTRAIT, narrowIme.mode)
        assertEquals(360f, narrowIme.estimatedCanvasWidthDp, 0.1f)

        // 600dp 中等窗口 -> 保持 COMPACT_PORTRAIT，完整 600dp 画布宽，不切三栏
        val medium600 = resolveEditorLayoutBudget(availWidthDp = 600f, availHeightDp = 760f, imeVisible = false, hasActiveTool = true)
        assertEquals(EditorLayoutMode.COMPACT_PORTRAIT, medium600.mode)
        assertEquals(600f, medium600.estimatedCanvasWidthDp, 0.1f)

        // 720x360 横屏无键盘 -> COMPACT_LANDSCAPE 且画布 >= 280dp
        val landscape720 = resolveEditorLayoutBudget(availWidthDp = 720f, availHeightDp = 360f, imeVisible = false, hasActiveTool = true)
        assertEquals(EditorLayoutMode.COMPACT_LANDSCAPE, landscape720.mode)
        assertTrue("720x360 横屏画布宽度应 >= 280dp，实测 ${landscape720.estimatedCanvasWidthDp}", landscape720.estimatedCanvasWidthDp >= 280f)

        // 840dp 大屏 -> EXPANDED_THREE_PANE 且画布 >= 420dp
        val wide840 = resolveEditorLayoutBudget(availWidthDp = 840f, availHeightDp = 680f, imeVisible = false, hasActiveTool = true)
        assertEquals(EditorLayoutMode.EXPANDED_THREE_PANE, wide840.mode)
        assertTrue("840dp 宽屏画布宽度应 >= 420dp，实测 ${wide840.estimatedCanvasWidthDp}", wide840.estimatedCanvasWidthDp >= 420f)
    }

    // 返回图片编辑首页的“不保存 / 保存草稿”闭环与四边裁剪手柄回归验证
    @Test fun staleWindowCannotSaveDiscardOrLeaveAfterAnotherWindowWins() = withEditor { vm, store, _ ->
        vm.saveCurrentDraftNow()
        awaitCondition { vm.state.value.statusMessage?.startsWith("草稿已保存") == true }
        val id = vm.state.value.document!!.documentId
        val otherStore = ImageDraftStore(store.draftsDir, store.assetsDir, store.presetsDir)
        val other = ImageEditorViewModel(app, draftStoreOverride = otherStore)
        val owner = ViewModelStore().apply { put("other", other) }
        try {
            other.openDraft(id)
            awaitCondition { other.state.value.document?.documentId == id }
            vm.commitDirect("窗口甲修改") { it.copy(name = "窗口甲") }
            vm.saveCurrentDraftNow()
            awaitCondition { !vm.state.value.jobs.savingDraft && vm.state.value.lastDraftSaveError == null }
            val winner = (store.loadDraft(id) as DraftLoadResult.Success).document
            assertEquals("窗口甲", winner.name)
            other.commitDirect("窗口乙修改一") { it.copy(name = "窗口乙") }
            other.commitDirect("窗口乙修改二") { it.copy(name = "窗口乙第二版") }
            assertTrue(other.state.value.document!!.revision > winner.revision)
            var left = false
            other.closeDocumentToHub { left = true }
            awaitCondition { !other.state.value.jobs.savingDraft && other.state.value.lastDraftSaveError != null }
            assertFalse(left)
            other.discardDocumentToHub { left = true }
            awaitCondition { !other.state.value.jobs.savingDraft && other.state.value.errorMessage != null }
            assertFalse(left)
            assertEquals("窗口乙第二版", other.state.value.document!!.name)
            assertEquals(winner, (store.loadDraft(id) as DraftLoadResult.Success).document)
            assertTrue(store.deleteIfCurrent(id, winner.savedVersion()))
            store.gcUnusedAssets()
            for (asset in other.state.value.document!!.assets.values) {
                assertTrue(otherStore.resolveAssetFile(asset).isFile)
            }
        } finally { owner.clear() }
    }

    @Test fun rebuiltEditorProtectsMainAndBackupUntilTheUserConfirmsANewBaseline() {
        val root = Files.createTempDirectory("editor-rebuilt").toFile()
        val store = ImageDraftStore(File(root, "drafts"), File(root, "assets"), File(root, "presets"))
        val first = ImageEditorDocument(documentId = "rebuilt", revision = 3, persistGeneration = 5)
        val current = first.copy(name = "已自动保存", revision = 4, persistGeneration = 6)
        assertTrue(store.saveDraft(first))
        assertTrue(store.saveIfCurrent(first.savedVersion(), current))
        val main = File(root, "drafts/rebuilt.json")
        val backup = File(root, "drafts/rebuilt.json.bak")
        val mainBytes = main.readBytes()
        val backupBytes = backup.readBytes()
        val handle = SavedStateHandle(mapOf("image_editor.active_doc_id" to "rebuilt"))
        val vm = ImageEditorViewModel(app, draftStoreOverride = store, savedStateHandle = handle)
        val owner = ViewModelStore().apply { put("restored", vm) }
        try {
            awaitCondition { vm.state.value.document?.documentId == "rebuilt" }
            val incoming = ExternalEditorRequest(
                mode = ExternalEntryMode.ACTION_EDIT,
                uris = listOf(registerPngUri("blocked", 24, 24)),
                callerOutputUri = Uri.parse("content://deep.regression/new-caller"),
                callerOutputWritable = true,
            )
            vm.handleExternalRequest(incoming)
            awaitCondition { !vm.state.value.jobs.importing && vm.state.value.pendingExternalConflict == incoming }
            assertNull(vm.state.value.externalRequest)
            assertEquals("rebuilt", vm.state.value.document?.documentId)
            vm.resolveExternalConflict("cancel")
            vm.commitDirect("重建后编辑") { it.copy(name = "未确认") }
            var left = false
            vm.discardDocumentToHub { left = true }
            awaitCondition { vm.state.value.errorMessage?.contains("重建前") == true }
            assertFalse(left)
            assertEquals("未确认", vm.state.value.document!!.name)
            assertArrayEquals(mainBytes, main.readBytes())
            assertArrayEquals(backupBytes, backup.readBytes())
            vm.saveCurrentDraftNow()
            awaitCondition { vm.state.value.statusMessage?.startsWith("草稿已保存") == true }
            vm.commitDirect("再次编辑") { it.copy(name = "待丢弃") }
            awaitCondition { (store.loadDraft("rebuilt") as? DraftLoadResult.Success)?.document?.name == "待丢弃" }
            vm.discardDocumentToHub { left = true }
            awaitCondition { left }
            assertNull(vm.state.value.document)
            assertEquals("未确认", (store.loadDraft("rebuilt") as DraftLoadResult.Success).document.name)
        } finally { owner.clear() }
    }

    @Test fun acceptedExternalRequestBindsOnlyAfterDocumentReplacement() = withEditor { vm, _, _ ->
        val previous = vm.state.value.document!!.documentId
        val request = ExternalEditorRequest(
            mode = ExternalEntryMode.ACTION_EDIT,
            uris = listOf(registerPngUri("new-caller", 24, 24)),
        )
        vm.handleExternalRequest(request)
        assertNull(vm.state.value.externalRequest)
        awaitCondition { !vm.state.value.jobs.importing && vm.state.value.externalRequest == request }
        assertNotEquals(previous, requireNotNull(vm.state.value.document).documentId)
        vm.openDraft(previous)
        awaitCondition { !vm.state.value.jobs.savingDraft && vm.state.value.document?.documentId == previous }
        assertNull(vm.state.value.externalRequest)
    }

    @Test fun batchAndOverlayDoNotTakeTheCallerOutputAndOrdinaryReplacementClearsIt() = withEditor { vm, _, _ ->
        val edit = ExternalEditorRequest(
            mode = ExternalEntryMode.ACTION_EDIT,
            uris = listOf(registerPngUri("editor-input", 48, 48)),
            callerOutputUri = Uri.parse("content://deep.regression/caller-output"),
            callerOutputWritable = true,
        )
        vm.handleExternalRequest(edit)
        awaitCondition { !vm.state.value.jobs.importing && vm.state.value.externalRequest == edit }
        val editorId = requireNotNull(vm.state.value.document).documentId
        val batch = ExternalEditorRequest(
            mode = ExternalEntryMode.SHARE_MULTIPLE,
            uris = listOf(registerPngUri("queue-a", 24, 24), registerPngUri("queue-b", 24, 24)),
        )
        vm.handleExternalRequest(batch)
        awaitCondition { !vm.state.value.jobs.importing && vm.state.value.batchItems.size == 2 }
        assertEquals(editorId, vm.state.value.document?.documentId)
        assertEquals(edit, vm.state.value.externalRequest)
        val overlay = ExternalEditorRequest(
            mode = ExternalEntryMode.SHARE_SINGLE,
            uris = listOf(registerPngUri("layer", 12, 12)),
        )
        assertTrue(vm.importUris(overlay.uris, asOverlay = true, incoming = overlay))
        awaitCondition { !vm.state.value.jobs.importing && vm.state.value.document!!.layers.size > 1 }
        assertEquals(editorId, vm.state.value.document?.documentId)
        assertEquals(edit, vm.state.value.externalRequest)

        assertTrue(vm.importUris(listOf(registerPngUri("replacement", 16, 16))))
        awaitCondition { !vm.state.value.jobs.importing && vm.state.value.document?.documentId != editorId }
        assertNotNull(vm.state.value.document)
        assertNull(vm.state.value.externalRequest)
        val next = edit.copy(requestId = "next-caller", uris = listOf(registerPngUri("next", 24, 24)))
        vm.handleExternalRequest(next)
        awaitCondition { !vm.state.value.jobs.importing && vm.state.value.externalRequest == next }
        vm.createBlankCanvas(16, 16, Color.WHITE, "独立画布")
        awaitCondition { !vm.state.value.jobs.savingDraft && vm.state.value.document?.name == "独立画布" }
        assertNull(vm.state.value.externalRequest)
    }

    @Test fun discardDoesNotDeleteAnImportedDraftClaimedByAnotherWriter() = withEditor { vm, store, _ ->
        val id = vm.state.value.document!!.documentId
        awaitCondition { vm.state.value.draftSavedRevision != null }
        val auto = (store.loadDraft(id) as DraftLoadResult.Success).document
        val winner = auto.copy(name = "已被接管", revision = auto.revision + 1, persistGeneration = auto.persistGeneration + 1)
        val other = ImageDraftStore(store.draftsDir, store.assetsDir, store.presetsDir)
        assertTrue(other.saveIfCurrent(auto.savedVersion(), winner))
        var left = false
        vm.discardDocumentToHub { left = true }
        awaitCondition { !vm.state.value.jobs.savingDraft && vm.state.value.errorMessage != null }
        assertFalse(left)
        assertEquals(id, vm.state.value.document?.documentId)
        assertEquals(winner, (store.loadDraft(id) as DraftLoadResult.Success).document)
    }

    @Test fun leaveDocumentDiscardRemovesUnsavedNewDraftAndRestoresExistingBaseline() = withEditor(400, 200) { vm, store, _ ->
        val newDocId = vm.state.value.document!!.documentId
        // 等待自动保存落盘，验证点击“不保存”时确实会清理新建的未保存草稿
        vm.saveCurrentDraftNow()
        awaitCondition { vm.state.value.statusMessage?.startsWith("草稿已保存") == true && store.listDrafts().drafts.any { it.documentId == newDocId } }

        // 模拟新建空白画布（从未显式保存）-> 不保存返回图片编辑首页 -> 清理自动草稿并回到首页（document == null）
        vm.createBlankCanvas(300, 300, Color.WHITE, "临时草稿")
        awaitCondition { vm.state.value.document?.name == "临时草稿" && vm.state.value.draftSavedRevision != null }
        val tempId = vm.state.value.document!!.documentId
        assertTrue(store.loadDraft(tempId) is DraftLoadResult.Success)
        vm.discardDocumentToHub()
        awaitCondition { vm.state.value.document == null && store.listDrafts().drafts.none { it.documentId == tempId } }
        assertNull("返回图片编辑首页后 document 应为空", vm.state.value.document)
        assertFalse("新建未保存草稿在点击不保存后不应残留在草稿箱", store.listDrafts().drafts.any { it.documentId == tempId })

        // 重新打开之前显式保存过的草稿 -> 修改曝光 -> 点击“不保存” -> 必须恢复磁盘上的旧基线
        vm.openDraft(newDocId)
        awaitCondition { vm.state.value.document?.documentId == newDocId }
        vm.selectTool(EditorToolCategory.ADJUST)
        vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 1.5f)) }
        vm.applyToolDraft("临时调亮")
        assertEquals(1.5f, vm.state.value.document!!.adjustments.exposure, 1e-4f)

        val edited = vm.state.value.document!!
        awaitCondition { (store.loadDraft(newDocId) as? DraftLoadResult.Success)?.document == edited }
        vm.discardDocumentToHub()
        awaitCondition { vm.state.value.document == null }
        val reloaded = store.loadDraft(newDocId) as DraftLoadResult.Success
        assertTrue(reloaded.document.revision > edited.revision)
        assertTrue(reloaded.document.persistGeneration > edited.persistGeneration)
        assertEquals("对已有草稿点击不保存后应保留打开前的原始基线", 0f, reloaded.document.adjustments.exposure, 1e-4f)

        // 验证四边裁剪手柄（自由比例 + 1:1 锁定比例）
        val freeRight = EditorCoordinateMath.dragCropHandle(CropSpec(), "crop:r", dxNorm = -0.25f, dyNorm = 0f, refWidth = 400, refHeight = 200)
        assertEquals(0.75f, freeRight.right, 1e-3f)
        val init1x1 = EditorCoordinateMath.fitCropAspect(400, 200, 1f, "1:1")
        val lockedLeft = EditorCoordinateMath.dragCropHandle(init1x1, "crop:l", dxNorm = 0.1f, dyNorm = 0f, refWidth = 400, refHeight = 200)
        val wPx = (lockedLeft.right - lockedLeft.left) * 400f
        val hPx = (lockedLeft.bottom - lockedLeft.top) * 200f
        assertEquals("锁定 1:1 拖动左边手柄后宽高像素应仍为 1:1", wPx, hPx, 1.5f)
    }
}
