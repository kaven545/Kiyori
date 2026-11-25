package com.kiyori.data.imageprocessing

import android.app.Application
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageEditorCoordinateAndModelTest {

    @Test fun viewportTransformForwardAndInverseRoundTripAcrossZoomAndPan() {
        val vt = ViewportTransform(
            viewportWidth = 1080f,
            viewportHeight = 1920f,
            contentWidth = 1600f,
            contentHeight = 900f,
            zoom = 2.75f,
            panX = 145f,
            panY = -92f,
            paddingPx = 18f,
        )
        for ((cx, cy) in listOf(0f to 0f, 800f to 450f, 1600f to 900f, 123.5f to 678.25f)) {
            val viewPt = vt.contentToViewport(cx, cy)
            val back = vt.viewportToContent(viewPt.x, viewPt.y)
            assertEquals(cx, back.x, 0.05f)
            assertEquals(cy, back.y, 0.05f)
        }
    }

    @Test fun documentMatrixRoundTripWorksUnderCombinedCropRotateMirrorAndScale() {
        val canvas = EditorCanvas(
            width = 1001,
            height = 753,
            rotationQuarterTurns = 1,
            straightenDegrees = 12.5f,
            flipHorizontal = true,
            flipVertical = false,
            expandOnRotate = true,
            crop = CropSpec(left = 0.1f, top = 0.15f, right = 0.85f, bottom = 0.9f),
        )
        val outSize = EditorCoordinateMath.effectiveDocumentSize(canvas)
        assertTrue(outSize.width > 0 && outSize.height > 0)
        val fwd = EditorCoordinateMath.buildDocumentToOutputMatrix(canvas, outSize.width, outSize.height)
        val inv = requireNotNull(EditorCoordinateMath.invertSafe(fwd))
        for ((dx, dy) in listOf(0f to 0f, 500.5f to 376.5f, 1001f to 753f, 250f to 600f)) {
            val mapped = EditorCoordinateMath.mapPoint(fwd, dx, dy)
            val restored = EditorCoordinateMath.mapPoint(inv, mapped.x, mapped.y)
            assertEquals(dx, restored.x, 0.5f)
            assertEquals(dy, restored.y, 0.5f)
        }
    }

    @Test fun rotationBoundingBoxHandlesOddSizesQuarterTurnsAnd1pxEdge() {
        assertEquals(ImageSize(101, 203), EditorCoordinateMath.rotatedBoundingSize(101, 203, 0f))
        assertEquals(ImageSize(203, 101), EditorCoordinateMath.rotatedBoundingSize(101, 203, 90f))
        assertEquals(ImageSize(101, 203), EditorCoordinateMath.rotatedBoundingSize(101, 203, 180f))
        assertEquals(ImageSize(203, 101), EditorCoordinateMath.rotatedBoundingSize(101, 203, 270f))
        assertEquals(ImageSize(1, 1), EditorCoordinateMath.rotatedBoundingSize(1, 1, 45f))
        val rot45 = EditorCoordinateMath.rotatedBoundingSize(100, 100, 45f)
        assertEquals(141, rot45.width)
        assertEquals(141, rot45.height)
    }

    @Test fun perspectiveQuadRejectsSelfIntersectingAndDegenerateQuads() {
        assertTrue(EditorCoordinateMath.isValidPerspectiveQuad(PerspectiveQuad()))
        assertTrue(
            EditorCoordinateMath.isValidPerspectiveQuad(
                PerspectiveQuad(PointNorm(0.1f, 0.05f), PointNorm(0.92f, 0.08f), PointNorm(0.95f, 0.94f), PointNorm(0.05f, 0.9f)),
            ),
        )
        // 自交蝴蝶结四边形必须被拒绝
        assertFalse(
            EditorCoordinateMath.isValidPerspectiveQuad(
                PerspectiveQuad(PointNorm(0f, 0f), PointNorm(1f, 1f), PointNorm(1f, 0f), PointNorm(0f, 1f)),
            ),
        )
        // 共线零面积退化必须被拒绝
        assertFalse(
            EditorCoordinateMath.isValidPerspectiveQuad(
                PerspectiveQuad(PointNorm(0f, 0f), PointNorm(0.5f, 0.5f), PointNorm(1f, 1f), PointNorm(0.2f, 0.2f)),
            ),
        )
    }

    @Test fun hitTestLayerRespectsTransformScaleAndRotation() {
        val transform = LayerTransform(x = 500f, y = 400f, scaleX = 2f, scaleY = 1f, rotationDegrees = 90f)
        // 旋转 90° 后，半宽 50*2=100 沿 Y 轴延伸，半高 20*1=20 沿 X 轴延伸
        assertTrue(EditorCoordinateMath.hitTestCenteredRect(500f, 480f, transform, 50f, 20f, slopDocUnits = 0f))
        assertFalse(EditorCoordinateMath.hitTestCenteredRect(580f, 400f, transform, 50f, 20f, slopDocUnits = 0f))
    }

    @Test fun unifiedBidirectionalBatchResizePreservesPerImageAspectAndRejectsInvalidIndex() {
        val originals = listOf(ImageSize(400, 200), ImageSize(120, 300))
        // 双向：既允许缩小 50%，也允许放大 200%
        assertEquals(
            listOf(ImageSize(200, 100), ImageSize(60, 150)),
            ImageGeometry.resizeBatchUnified(originals, ImageResizeMode.PERCENT, "", "", "50", true, true),
        )
        assertEquals(
            listOf(ImageSize(800, 400), ImageSize(240, 600)),
            ImageGeometry.resizeBatchUnified(originals, ImageResizeMode.PERCENT, "", "", "200", true, true),
        )
        // 按宽度锁定比例：第二张竖图放大到宽 200 时高变为 500，绝不强行套用首图 200x100
        assertEquals(
            listOf(ImageSize(200, 100), ImageSize(200, 500)),
            ImageGeometry.resizeBatchUnified(originals, ImageResizeMode.PIXELS, "200", "100", "", true, true),
        )
        // 第二张超 32MP 上限时应明确指出第 2 张
        val err = assertThrows(IllegalArgumentException::class.java) {
            ImageGeometry.resizeBatchUnified(listOf(ImageSize(1000, 1000), ImageSize(5000, 5000)), ImageResizeMode.PERCENT, "", "", "200", true, true)
        }
        assertTrue(err.message.orEmpty().startsWith("第 2 张"))
    }

    @Test fun collageGridAndLongStitchPlansComputeExactBounds() {
        val assets = mapOf(
            "a" to ImageSize(400, 800),
            "b" to ImageSize(200, 100),
            "c" to ImageSize(300, 300),
        )
        val longSpec = CollageSpec(
            mode = CollageMode.LONG_VERTICAL,
            uniformEdge = true,
            gapPx = 10,
            marginPx = 20,
            cells = listOf(CollageCell("a"), CollageCell("b")),
        )
        val longPlan = EditorCoordinateMath.computeCollagePlan(longSpec, assets)
        assertEquals(ImageSize(240, 550), longPlan.canvasSize)

        val gridSpec = CollageSpec(
            mode = CollageMode.GRID,
            template = CollageGridTemplate.GRID_1_2,
            gapPx = 10,
            marginPx = 20,
            cornerRadiusPx = 16,
            aspectWidth = 4,
            aspectHeight = 3,
            cells = listOf(CollageCell("a"), CollageCell("b"), CollageCell("c")),
        )
        val gridPlan = EditorCoordinateMath.computeCollagePlan(gridSpec, assets, gridBaseLongEdge = 1200)
        assertEquals(ImageSize(1200, 900), gridPlan.canvasSize)
        assertEquals(3, gridPlan.placements.size)
        assertTrue(gridPlan.placements.all { it.rect.width() > 0f && it.rect.height() > 0f })
    }

    @Test fun contentHashTracksExportValidityAcrossEditAndUndo() {
        val base = ImageEditorDocument(documentId = "doc-1", revision = 1, name = "A", canvas = EditorCanvas(400, 300, Color.WHITE))
        val exported = base.copy(lastExportedRevision = 1, lastExportedContentHash = base.contentHash())
        assertTrue(exported.isExportedUpToDate)

        val edited = exported.copy(revision = 2, adjustments = ImageAdjustments(exposure = 0.5f))
        assertFalse(edited.isExportedUpToDate)

        // 撤销回与已导出一致的内容（即使 revision 单调递增到 3）应正确识别已导出
        val undone = edited.copy(revision = 3, adjustments = ImageAdjustments())
        assertTrue(undone.isExportedUpToDate)
    }
}
