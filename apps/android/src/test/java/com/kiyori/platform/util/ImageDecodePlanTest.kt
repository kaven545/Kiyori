package com.kiyori.platform.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageDecodePlanTest {
    @Test fun sampleSizeIsPowerOfTwoAndNeverDecodesBelowTarget() {
        assertEquals(1, calculateImageSampleSize(4000, 3000, 2048))
        assertEquals(2, calculateImageSampleSize(8000, 6000, 2048))
        assertEquals(4, calculateImageSampleSize(12000, 9000, 2048))
        assertEquals(64, calculateImageSampleSize(100, 100, 1))
        assertEquals(1, calculateImageSampleSize(0, 100, 512))
        assertEquals(1, calculateImageSampleSize(100, 100, 0))
        val selected = calculateImageSampleSize(12000, 9000, 2048)
        assertEquals(0, selected and (selected - 1))
        assertTrue(12000 / selected >= 2048)
        assertTrue(12000 / (selected * 2) < 2048)
    }

    @Test
    fun finalDimensionsMatchExistingScaleThenLongEdgeFormula() {
        assertEquals(ImageDimensions(2000, 1500), computeImageRegistrationDimensions(4000, 3000, 50, 2048))
        assertEquals(ImageDimensions(300, 150), computeImageRegistrationDimensions(1000, 500, 50, 300))
        assertEquals(ImageDimensions(1000, 750), computeImageRegistrationDimensions(4000, 3000, 50, 1000))
        assertEquals(ImageDimensions(2048, 1638), computeImageRegistrationDimensions(5000, 4000, 60, 2048))
        // ORIGINAL_EXIF 下 90° 旋转后的宽高输入，缩放仍沿长边执行。
        assertEquals(ImageDimensions(1536, 2048), computeImageRegistrationDimensions(3000, 4000, 100, 2048))
        assertEquals(ImageDimensions(1, 1), computeImageRegistrationDimensions(1, 1, 100, 2048))
        assertEquals(ImageDimensions(2000, 1500), computeImageRegistrationDimensions(4000, 3000, 50, 0))
    }

    @Test
    fun decodePlanCombinesSamplingWithExactTargetDimensions() {
        assertEquals(ImageDecodePlan(1, 2048, 1536), planImageDecode(4000, 3000, 100, 2048))
        assertEquals(ImageDecodePlan(2, 2048, 1536), planImageDecode(8000, 6000, 100, 2048))
        assertEquals(ImageDecodePlan(4, 1000, 750), planImageDecode(4000, 3000, 50, 1000))
        assertEquals(ImageDecodePlan(2, 2048, 1638), planImageDecode(5000, 4000, 60, 2048))
        assertEquals(ImageDecodePlan(2, 1536, 2048), planImageDecode(6000, 8000, 100, 2048))
        assertNull(planImageDecode(0, 3000, 100, 2048))
        assertNull(planImageDecode(-1, -1, 100, 2048))
    }
}
