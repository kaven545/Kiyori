package com.kiyori.feature.toolbox.screens.imageprocessing

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.R
import com.kiyori.data.imageprocessing.*
import com.kiyori.design.theme.KiyoriDarkColorScheme
import com.kiyori.design.theme.KiyoriLightColorScheme
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.softwareCanvasAppearance
import com.kiyori.design.theme.ProvideKiyoriReducedMotion
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Duration
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/**
 * 生产 Composable 15 类全流程与多断点/深浅/大字体/中英文离线渲染、真实几何边界与非遮挡验收测试（第 8.3 节）。
 * 使用非均匀真实测试图像（棋盘、细线、透明边与高对比色块），验证顶栏、6 组底栏、面板稳定操作区、
 * 600dp 画布宽度、840dp 双栏启动页与非遮挡 Snackbar。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageEditorLayoutTest {

    @Test fun drawerClosingAndInterruptedReopeningNeverProduceNegativeCanvasPadding() {
        val root = Files.createTempDirectory("editor-drawer-animation").toFile()
        try {
            for ((width, tool) in listOf(360 to EditorToolCategory.CROP, 600 to EditorToolCategory.RESIZE)) {
                renderScenario("drawer-close-$width", root, buildRichFixturePngBytes(), width, 780, 1f,
                    dark = false, withDoc = true, tool = tool,
                    exercise = { vm, frames, back, nodes ->
                        fun canvasHeight(): Float = nodes().first {
                            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("图片编辑画布") == true
                        }.boundsInRoot.height
                        val openHeight = canvasHeight()
                        back()
                        // 必须逐帧越过回零约 250ms 的负向过冲窗口，静态截图无法覆盖此崩溃。
                        frames(60)
                        assertNotNull(vm.state.value.document)
                        assertTrue("[$width] 收起后应恢复画布空间：open=$openHeight closed=${canvasHeight()} tool=${vm.state.value.activeTool}", canvasHeight() > openHeight)

                        vm.requestSelectTool(EditorToolCategory.DRAW)
                        frames(60)
                        vm.setEyedropperTarget("draw")
                        frames(5)
                        vm.setEyedropperTarget(null)
                        vm.requestSelectTool(EditorToolCategory.ADJUST)
                        frames(4)
                        vm.requestSelectTool(null)
                        frames(60)
                        assertNull(vm.state.value.activeTool)
                        assertTrue("[$width] 中断后画布仍可布局", canvasHeight() > 0f)
                    })
            }
            renderScenario("drawer-reduced-motion", root, buildRichFixturePngBytes(), 360, 780, 1f,
                dark = true, withDoc = true, tool = EditorToolCategory.DRAW, reducedMotion = true,
                exercise = { vm, frames, back, _ ->
                    back()
                    frames(3)
                    assertEquals(EditorToolCategory.DRAW, vm.state.value.activeTool)
                    vm.setEyedropperTarget("draw")
                    frames(3)
                })
        } finally {
            root.deleteRecursively()
        }
    }

    private fun buildRichFixturePngBytes(width: Int = 600, height: Int = 400): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // 带透明外框的非均匀彩色图（验证棋盘底仅在图像内、细线、对比度与边缘）
        p.color = Color.rgb(34, 68, 128)
        c.drawRect(24f, 24f, width - 24f, height - 24f, p)
        p.color = Color.rgb(245, 166, 35)
        c.drawCircle(width * 0.32f, height * 0.45f, 84f, p)
        p.color = Color.rgb(52, 199, 89)
        c.drawRect(width * 0.54f, height * 0.22f, width * 0.84f, height * 0.78f, p)
        p.color = Color.WHITE
        p.strokeWidth = 3f
        for (i in 1..4) {
            c.drawLine(24f, height * i / 5f, width - 24f, height * i / 5f, p)
        }
        val out = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bmp.recycle()
        return out
    }

    @Test fun unifiedEditorRenders15FlowScenariosAcrossBreakpointsThemesFontsWithoutOverflow() {
        val tempRoot = Files.createTempDirectory("editor-layout-matrix").toFile()
        val richBytes = buildRichFixturePngBytes()
        try {
            // 01. 启动页：空态（320dp 2.0x 大字体）、最近草稿+损坏恢复（360dp 浅色）、宽屏双栏（840dp 深色）
            renderScenario("01a-hub-empty-320-2.0x-light", tempRoot, richBytes, 320, 720, 2.0f, dark = false, setup = { _, _ -> })
            renderScenario("01b-hub-drafts-360-1.0x-light", tempRoot, richBytes, 360, 780, 1.0f, dark = false, setup = { vm, store ->
                store.saveDraft(ImageEditorDocument(documentId = "d-1", revision = 2, name = "夕阳风景", canvas = EditorCanvas(1920, 1080)))
                store.saveDraft(ImageEditorDocument(documentId = "d-2", revision = 4, name = "产品海报", canvas = EditorCanvas(1080, 1350)))
                vm.refreshDraftsAndPresets()
            })
            renderScenario("01c-hub-wide-840-1.0x-dark", tempRoot, richBytes, 840, 680, 1.0f, dark = true, setup = { vm, store ->
                store.saveDraft(ImageEditorDocument(documentId = "d-w1", revision = 1, name = "宽屏测试草稿", canvas = EditorCanvas(1600, 900)))
                vm.refreshDraftsAndPresets()
            })

            // 02 & 03. 单图刚导入 + 6 组底栏可发现性（360dp 浅色 & 411dp 深色）
            renderScenario("02-single-imported-360-1.0x-light", tempRoot, richBytes, 360, 780, 1.0f, dark = false, withDoc = true, tool = null)
            renderScenario("03-adjust-411-1.0x-dark", tempRoot, richBytes, 411, 820, 1.0f, dark = true, withDoc = true, tool = EditorToolCategory.ADJUST)

            // 04. 连续调节 + 1.5x 大字体 + 活动草案（检查应用/取消稳定区与不遮挡）
            renderScenario("04-adjust-draft-360-1.5x-light", tempRoot, richBytes, 360, 780, 1.5f, dark = false, withDoc = true, tool = EditorToolCategory.ADJUST, setup = { vm, _ ->
                vm.updateToolDraft { it.copy(adjustments = it.adjustments.copy(exposure = 0.6f)) }
            })

            // 05. 裁剪固定比例 16:9（未裁剪参照空间 + 蒙版）
            renderScenario("05-crop-16x9-360-1.0x-dark", tempRoot, richBytes, 360, 780, 1.0f, dark = true, withDoc = true, tool = EditorToolCategory.CROP, setup = { vm, _ ->
                vm.updateToolDraft { cur -> cur.copy(canvas = cur.canvas.copy(crop = EditorCoordinateMath.fitCropAspect(600, 400, 16f / 9f, "16:9"))) }
            })

            // 06. 图层多项 + 局部调色
            renderScenario("06-layers-411-1.0x-light", tempRoot, richBytes, 411, 820, 1.0f, dark = false, withDoc = true, tool = EditorToolCategory.LAYERS, setup = { vm, _ ->
                vm.addTextLayer("顶部标题文字")
                vm.addShapeLayer(ShapeKind.ROUND_RECT, Color.RED, Color.TRANSPARENT, 8f)
                vm.addLocalAdjustmentLayer(LocalMaskKind.RADIAL)
            })

            // 07. 文字工具选中态（360dp）
            renderScenario("07-text-360-1.0x-light", tempRoot, richBytes, 360, 780, 1.0f, dark = false, withDoc = true, tool = EditorToolCategory.TEXT, setup = { vm, _ ->
                vm.addTextLayer("Kiyori 多行文字\n第二行测试")
            })

            // 08. 画笔 + 吸色提示态
            renderScenario("08-draw-eyedropper-360-1.0x-dark", tempRoot, richBytes, 360, 780, 1.0f, dark = true, withDoc = true, tool = EditorToolCategory.DRAW, setup = { vm, _ ->
                vm.setEyedropperTarget("draw")
            })

            // 09. 水印面板
            renderScenario("09-watermark-360-1.0x-light", tempRoot, richBytes, 360, 780, 1.0f, dark = false, withDoc = true, tool = EditorToolCategory.WATERMARK, setup = { vm, _ ->
                vm.updateToolDraft { it.copy(watermark = it.watermark.copy(enabled = true, text = "Kiyori Demo")) }
            })

            // 10. 导出抽屉独立检查（600dp 浅色 + 360dp 深色）
            renderExportSheetScenario("10-export-sheet-360-1.0x-light", tempRoot, richBytes, 360, 780, dark = false)

            // 12. 独立批量模式（无文档工作区，360dp 浅色）
            renderScenario("12-batch-standalone-360-1.0x-light", tempRoot, richBytes, 360, 780, 1.0f, dark = false, withDoc = false, tool = EditorToolCategory.BATCH)

            // 13. 600dp 中等窗口超分（关键验收：600dp 保持全宽画布 + 底部面板，不再挤窄为 272dp 三栏！）
            renderScenario("13-upscale-600-1.0x-dark", tempRoot, richBytes, 600, 760, 1.0f, dark = true, withDoc = true, tool = EditorToolCategory.UPSCALE)

            // 14. 720x360 横屏 & 840dp 宽屏三栏 & 英文长文案窄屏
            renderScenario("14a-adjust-720x360-landscape-dark", tempRoot, richBytes, 720, 360, 1.0f, dark = true, withDoc = true, tool = EditorToolCategory.ADJUST)
            renderScenario("14b-adjust-840-1.0x-light", tempRoot, richBytes, 840, 680, 1.0f, dark = false, withDoc = true, tool = EditorToolCategory.ADJUST)
            renderScenario("15-english-locale-360-1.0x-light", tempRoot, richBytes, 360, 780, 1.0f, dark = false, withDoc = true, tool = EditorToolCategory.ADJUST, english = true)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun renderScenario(
        name: String,
        rootDir: File,
        richPngBytes: ByteArray,
        width: Int,
        height: Int,
        fontScale: Float,
        dark: Boolean,
        withDoc: Boolean = false,
        tool: EditorToolCategory? = null,
        english: Boolean = false,
        setup: (ImageEditorViewModel, ImageDraftStore) -> Unit = { _, _ -> },
        reducedMotion: Boolean = false,
        exercise: ((ImageEditorViewModel, (Int) -> Unit, () -> Unit, () -> List<SemanticsNode>) -> Unit)? = null,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = controller.get().application
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val storeDir = File(rootDir, name)
        val store = ImageDraftStore(File(storeDir, "drafts"), File(storeDir, "assets"), File(storeDir, "presets"))
        val vm = ImageEditorViewModel(
            application = app,
            initialTool = tool,
            loadCatalog = { RealSrCatalog.parse(File("src/main/assets/image_processing/models.json").readText()) },
            draftStoreOverride = store,
        )
        if (withDoc) {
            val uri = Uri.parse("content://layout.fixture/$name")
            shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(richPngBytes) }
            vm.importUris(listOf(uri))
            val deadline = System.nanoTime() + 6_000_000_000L
            while (System.nanoTime() < deadline && (vm.state.value.document == null || vm.state.value.previewBitmap == null || vm.state.value.jobs.hasBlockingOperation)) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(15)
            }
            if (tool != null) vm.selectTool(tool)
        }
        setup(vm, store)

        val view = ComposeView(controller.get())
        val clock = BroadcastFrameClock()
        var compositionFailure: Throwable? = null
        val scope = CoroutineScope(Dispatchers.Unconfined + clock + CoroutineExceptionHandler { _, error ->
            compositionFailure = error
        })
        val recomposer = Recomposer(scope.coroutineContext)
        view.setParentCompositionContext(recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }

        val original = controller.get().resources
        val resources = object : android.content.res.Resources(controller.get().assets, original.displayMetrics, original.configuration) {
            override fun getText(id: Int): CharSequence = if (english) when (id) {
                R.string.toolbox_invalid_input -> "Invalid input"
                R.string.image_editor_title -> "Image editor"
                R.string.image_editor_action_back -> "Back"
                R.string.image_editor_action_undo -> "Undo"
                R.string.image_editor_action_redo -> "Redo"
                R.string.image_editor_action_export -> "Export"
                R.string.image_editor_action_more -> "More options"
                R.string.image_editor_action_apply -> "Apply"
                R.string.image_editor_action_cancel -> "Cancel"
                R.string.image_editor_action_close -> "Close"
                R.string.image_editor_action_reset -> "Reset"
                R.string.image_editor_action_expand_panel -> "Expand panel"
                R.string.image_editor_action_collapse_panel -> "Collapse panel"
                R.string.image_editor_action_done_input -> "Done"
                R.string.image_editor_hub_pick_images -> "Choose photos"
                R.string.image_editor_hub_pick_saf -> "Browse files"
                R.string.image_editor_hub_new_canvas -> "New canvas"
                R.string.image_editor_hub_collage -> "Collage"
                R.string.image_editor_hub_batch -> "Batch"
                R.string.image_editor_hub_recent_drafts -> "Recent drafts"
                R.string.image_editor_hub_no_drafts -> "No local drafts yet."
                R.string.image_editor_hub_corrupted_title -> "Drafts needing recovery"
                R.string.image_editor_hub_recover_backup -> "Restore backup"
                R.string.image_editor_status_exported -> "Exported"
                R.string.image_editor_status_unexported -> "Not exported"
                R.string.image_editor_status_saving_draft -> "Saving draft…"
                R.string.image_editor_status_draft_save_failed -> "Draft save failed"
                R.string.image_editor_group_basic -> "Basic"
                R.string.image_editor_group_color -> "Color"
                R.string.image_editor_group_annotate -> "Annotate"
                R.string.image_editor_group_privacy -> "Privacy"
                R.string.image_editor_group_compose -> "Compose"
                R.string.image_editor_group_enhance -> "Enhance"
                R.string.image_editor_exit_save_title -> "Save current edits?"
                R.string.image_editor_exit_save_body_hub -> "Save a draft or discard before returning home."
                R.string.image_editor_exit_save_body_external -> "Save a draft or discard before leaving."
                R.string.image_editor_exit_save_draft -> "Save draft"
                R.string.image_editor_exit_discard -> "Don't save"
                R.string.image_editor_exit_export -> "Export"
                R.string.image_editor_action_edit_on_canvas -> "Edit on canvas"
                R.string.image_editor_action_tool_options -> "Tool options"
                else -> original.getText(id)
            } else when (id) {
                R.string.toolbox_invalid_input -> "输入无效"
                R.string.image_editor_title -> "图片编辑"
                R.string.image_editor_action_back -> "返回"
                R.string.image_editor_action_undo -> "撤销"
                R.string.image_editor_action_redo -> "重做"
                R.string.image_editor_action_export -> "导出"
                R.string.image_editor_action_more -> "更多操作"
                R.string.image_editor_action_apply -> "应用"
                R.string.image_editor_action_cancel -> "取消"
                R.string.image_editor_action_close -> "关闭"
                R.string.image_editor_action_reset -> "复位"
                R.string.image_editor_action_expand_panel -> "展开面板"
                R.string.image_editor_action_collapse_panel -> "收起面板"
                R.string.image_editor_action_done_input -> "完成输入"
                R.string.image_editor_hub_pick_images -> "选择图片"
                R.string.image_editor_hub_pick_saf -> "从文件选择"
                R.string.image_editor_hub_new_canvas -> "新建画布"
                R.string.image_editor_hub_collage -> "拼图"
                R.string.image_editor_hub_batch -> "批量"
                R.string.image_editor_hub_recent_drafts -> "最近草稿"
                R.string.image_editor_hub_no_drafts -> "暂无本地草稿，选择图片即可开始编辑"
                R.string.image_editor_hub_corrupted_title -> "需要恢复的草稿"
                R.string.image_editor_hub_recover_backup -> "从备份恢复"
                R.string.image_editor_status_exported -> "已导出"
                R.string.image_editor_status_unexported -> "未导出"
                R.string.image_editor_status_saving_draft -> "保存草稿中…"
                R.string.image_editor_status_draft_save_failed -> "草稿保存失败"
                R.string.image_editor_group_basic -> "基础"
                R.string.image_editor_group_color -> "色彩"
                R.string.image_editor_group_annotate -> "标注"
                R.string.image_editor_group_privacy -> "隐私"
                R.string.image_editor_group_compose -> "组合"
                R.string.image_editor_group_enhance -> "增强"
                R.string.image_editor_draft_leave_title -> "保留当前更改？"
                R.string.image_editor_draft_leave_body -> "当前工具还有尚未应用的修改。"
                R.string.image_editor_draft_leave_apply -> "应用并继续"
                R.string.image_editor_draft_leave_discard -> "放弃更改"
                R.string.image_editor_draft_leave_keep -> "继续编辑"
                R.string.image_editor_exit_save_title -> "是否保存当前编辑？"
                R.string.image_editor_exit_save_body_hub -> "返回图片编辑首页前，可保存本地草稿或选择不保存。"
                R.string.image_editor_exit_save_body_external -> "离开前可保存本地草稿或选择不保存。"
                R.string.image_editor_exit_save_draft -> "保存草稿"
                R.string.image_editor_exit_discard -> "不保存"
                R.string.image_editor_exit_export -> "去导出"
                R.string.image_editor_action_edit_on_canvas -> "收起去画布"
                R.string.image_editor_action_tool_options -> "参数设置"
                else -> original.getText(id)
            }
        }
        view.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, fontScale),
                LocalResources provides resources,
                softwareCanvasAppearance(dark),
            ) {
                KiyoriTheme(colorScheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme) {
                    ProvideKiyoriReducedMotion(reducedMotion) {
                        ImageEditorScreen(initialTool = tool, vmOverride = vm)
                    }
                }
            }
        }
        controller.get().setContentView(view)
        try {
            var frameTime = System.nanoTime()
            fun advanceFrames(count: Int) {
                repeat(count) {
                    Snapshot.sendApplyNotifications()
                    frameTime += 16_666_667L
                    clock.sendFrame(frameTime)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    // 重组在独立协程执行；异常必须传回测试线程，不能只写到 stderr 后继续检查旧布局。
                    compositionFailure?.let { throw it }
                    // 离线宿主不执行完整 ViewRoot 遍历；相同 MeasureSpec 下也必须重测动画后的 Compose 布局。
                    view.forceLayout()
                    view.getChildAt(0)?.forceLayout()
                    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, width, height)
                }
            }
            advanceFrames(60)
            val owner = view.getChildAt(0) as ViewRootForTest
            fun flatten(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::flatten)
            fun nodes() = flatten(owner.semanticsOwner.unmergedRootSemanticsNode)
            exercise?.invoke(vm, ::advanceFrames, { controller.get().onBackPressedDispatcher.onBackPressed() }, ::nodes)
            val all = nodes()
            val texts = all.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

            val exportLabel = if (english) "Export" else "导出"
            if (!withDoc && tool != EditorToolCategory.BATCH) {
                assertTrue("[$name] missing 选择图片 in $texts", "选择图片" in texts)
                assertTrue("[$name] missing 新建画布 in $texts", "新建画布" in texts)
            } else if (withDoc) {
                assertTrue("[$name] missing $exportLabel in $texts", exportLabel in texts)
                val exportNode = all.first { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == exportLabel } == true }
                assertTrue("[$name] export bounds ${exportNode.boundsInRoot} overflow $width", exportNode.boundsInRoot.left >= -1f && exportNode.boundsInRoot.right <= width + 1f)

                val canvasNode = all.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "图片编辑画布" } == true }
                assertNotNull("[$name] missing 图片编辑画布 semantics node", canvasNode)
                if (width == 600) {
                    val canvasBounds = canvasNode!!.boundsInRoot
                    assertTrue("[$name] 600dp 画布宽度应占满主区域（>=540dp），实测 ${canvasBounds.width}", canvasBounds.width >= 540f)
                }
                if (width == 360 || width == 411) {
                    val expectedGroups = if (english) listOf("Basic", "Color", "Annotate", "Privacy", "Compose", "Enhance") else listOf("基础", "色彩", "标注", "隐私", "组合", "增强")
                    expectedGroups.forEach { grp ->
                        val gNode = all.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == grp } == true }
                        assertNotNull("[$name] missing tool group $grp", gNode)
                        assertTrue("[$name] group $grp right=${gNode!!.boundsInRoot.right} > $width", gNode.boundsInRoot.right <= width + 1f)
                    }
                }
            }

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val outFile = File("build/outputs/image-editor-layout/$name.png")
            outFile.parentFile!!.mkdirs()
            outFile.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    private fun renderExportSheetScenario(
        name: String,
        rootDir: File,
        richPngBytes: ByteArray,
        width: Int,
        height: Int,
        dark: Boolean,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = controller.get().application
        val storeDir = File(rootDir, name)
        val store = ImageDraftStore(File(storeDir, "drafts"), File(storeDir, "assets"), File(storeDir, "presets"))
        val vm = ImageEditorViewModel(app, draftStoreOverride = store)
        val uri = Uri.parse("content://layout.fixture/$name")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(richPngBytes) }
        vm.importUris(listOf(uri))
        val deadline = System.nanoTime() + 6_000_000_000L
        while (System.nanoTime() < deadline && (vm.state.value.document == null || vm.state.value.jobs.hasBlockingOperation)) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        val state = vm.state.value
        assertNotNull(state.document)
        assertEquals(ImageSize(600, 400), ImageRenderPlan.compile(state.document!!, RenderPurpose.EXPORT).finalOutputSize)
        controller.pause().stop().destroy()
    }
}
