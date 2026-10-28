package com.kiyori.data.imageprocessing

import org.junit.Assert.*
import org.junit.Test

class ImageGeometryTest {
    @Test fun percentBatchScalesEachOriginalInsteadOfUsingTheFirstImagesWidth() {
        val originals = listOf(ImageSize(400, 200), ImageSize(120, 300))
        assertEquals(listOf(ImageSize(200, 100), ImageSize(60, 150)), ImageGeometry.resizeBatch(originals, ImageResizeMode.PERCENT, "", "", "50", true, true, false))
        assertEquals(listOf(ImageSize(800, 400), ImageSize(240, 600)), ImageGeometry.resizeBatch(originals, ImageResizeMode.PERCENT, "", "", "200", true, true, true))
    }
    @Test fun lockedHeightBatchHonorsTheEditedAxisAndRejectsAnyInvalidMemberBeforeProcessing() {
        val originals = listOf(ImageSize(400, 200), ImageSize(120, 300))
        assertEquals(listOf(ImageSize(200, 100), ImageSize(40, 100)), ImageGeometry.resizeBatch(originals, ImageResizeMode.PIXELS, "200", "100", "", true, false, false))
        val failure = assertThrows(IllegalArgumentException::class.java) {
            ImageGeometry.resizeBatch(originals, ImageResizeMode.PIXELS, "200", "100", "", true, true, false)
        }
        assertTrue(failure.message.orEmpty().startsWith("第 2 张"))
    }
    @Test fun batchRejectsInvalidPercentPixelLimitsAndUnlockedOppositeDirection() {
        for (percent in listOf("", "0", "101", "-1", "1.5")) assertThrows(IllegalArgumentException::class.java) {
            ImageGeometry.resizeBatch(listOf(ImageSize(100, 100)), ImageResizeMode.PERCENT, "", "", percent, true, true, false)
        }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.resizeBatch(listOf(ImageSize(4000, 4000)), ImageResizeMode.PERCENT, "", "", "200", true, true, true) }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.resizeBatch(listOf(ImageSize(400, 200)), ImageResizeMode.PIXELS, "100", "300", "", false, true, false) }
        assertEquals(listOf(ImageSize(1, 1)), ImageGeometry.resizeBatch(listOf(ImageSize(1, 1)), ImageResizeMode.PERCENT, "", "", "1", true, true, false))
    }
    @Test fun verticalUniformNeverStretchesAndIncludesGapsAndMargins() {
        val plan = ImageGeometry.stitch(listOf(ImageSize(400, 800), ImageSize(200, 100)), StitchDirection.VERTICAL, true, 10, 20)
        assertEquals(ImageSize(240, 550), plan.size)
        assertEquals(listOf(ImagePlacement(20, 20, ImageSize(200, 400)), ImagePlacement(20, 430, ImageSize(200, 100))), plan.placements)
    }
    @Test fun horizontalOriginalDimensionsAreCentered() {
        val plan = ImageGeometry.stitch(listOf(ImageSize(100, 200), ImageSize(300, 100)), StitchDirection.HORIZONTAL, false, 5, 10)
        assertEquals(ImageSize(425, 220), plan.size)
        assertEquals(listOf(ImagePlacement(10, 10, ImageSize(100, 200)), ImagePlacement(115, 60, ImageSize(300, 100))), plan.placements)
    }
    @Test fun dimensionsAreRoundedAndSmallSideIsNeverZero() {
        assertEquals(ImageSize(100, 50), ImageGeometry.resized(ImageSize(300, 150), 100, true))
        assertEquals(ImageSize(200, 100), ImageGeometry.resized(ImageSize(300, 150), 100, false))
        assertEquals(ImageSize(1, 1), ImageGeometry.resized(ImageSize(32768, 1), 1, true))
    }
    @Test fun overflowingAndOversizedCanvasesAreRejectedBeforeAllocation() {
        assertThrows(IllegalArgumentException::class.java) { ImageSize(Int.MAX_VALUE, Int.MAX_VALUE).checked() }
        assertThrows(IllegalArgumentException::class.java) { ImageSize(6000, 6000).checked() }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.stitch(List(24) { ImageSize(100, 3000) }, StitchDirection.VERTICAL, false, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.stitch(listOf(ImageSize(1, 1)), StitchDirection.VERTICAL, false, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.stitch(List(2) { ImageSize(100, 100) }, StitchDirection.HORIZONTAL, true, -1, 0) }
    }
    @Test fun resizeToolsRejectTheOppositeDirectionAndAllowFileCompressionAtSamePixels() {
        val original = ImageSize(400, 200)
        ImageGeometry.requireResizeDirection(original, original, false)
        ImageGeometry.requireResizeDirection(original, ImageSize(200, 100), false)
        ImageGeometry.requireResizeDirection(original, ImageSize(800, 400), true)
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.requireResizeDirection(original, ImageSize(200, 300), false) }
        assertThrows(IllegalArgumentException::class.java) { ImageGeometry.requireResizeDirection(original, ImageSize(300, 400), true) }
    }
}
