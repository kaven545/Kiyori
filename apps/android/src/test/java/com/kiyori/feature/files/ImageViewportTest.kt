package com.kiyori.feature.files

import com.kiyori.feature.files.models.ImageViewport
import com.kiyori.feature.files.models.imageOrientationMatrix
import com.kiyori.feature.files.models.imageSampleSize
import org.junit.Assert.*
import org.junit.Test

class ImageViewportTest {
    @Test fun `fit preview covers screen pixels for large small and panoramic photos`() {
        for ((w, h) in listOf(8000 to 6000, 4000 to 3000, 3000 to 4000, 120 to 80, 500 to 30000)) {
            val state = ImageViewport().apply { resize(1260, 2800); setImage(w, h) }
            val sample = imageSampleSize(state.fit)
            assertTrue(sample == 1 || sample * state.fit <= 1f)
            assertTrue(sample * 2f * state.fit > 1f)
            if (state.fit <= 1f) {
                assertTrue(w.toFloat() / sample >= w * state.fit)
                assertTrue(h.toFloat() / sample >= h * state.fit)
            }
        }
    }
    @Test fun `small images expand to screen edge without cropping in either orientation`() {
        for ((w, h) in listOf(120 to 80, 80 to 120, 80 to 80, 1 to 1)) {
            val state = ImageViewport().apply { resize(1080, 2400); setImage(w, h) }
            val displayedWidth = w * state.scale
            val displayedHeight = h * state.scale
            assertTrue(displayedWidth <= 1080.01f && displayedHeight <= 2400.01f)
            assertTrue(kotlin.math.abs(displayedWidth - 1080) < .01f || kotlin.math.abs(displayedHeight - 2400) < .01f)
            assertEquals((1080 - displayedWidth) / 2, state.x, .01f)
            assertEquals((2400 - displayedHeight) / 2, state.y, .01f)
            state.transform(.001f, 540f, 1200f)
            assertTrue(state.fitted)
        }
    }
    @Test fun `all EXIF orientations map corners to a positive canvas with correct handedness`() {
        val expectedTopLeft = listOf(0f to 0f, 400f to 0f, 400f to 300f, 0f to 300f,
            0f to 0f, 300f to 0f, 300f to 400f, 0f to 400f)
        for (orientation in 1..8) {
            val m = imageOrientationMatrix(400, 300, orientation)
            fun map(x: Float, y: Float) = (m[0] * x + m[1] * y + m[2]) to (m[3] * x + m[4] * y + m[5])
            val corners = listOf(map(0f, 0f), map(400f, 0f), map(0f, 300f), map(400f, 300f))
            assertEquals(expectedTopLeft[orientation - 1], corners.first())
            assertEquals(0f, corners.minOf { it.first }, 0f)
            assertEquals(0f, corners.minOf { it.second }, 0f)
            assertEquals(if (orientation >= 5) 300f else 400f, corners.maxOf { it.first }, 0f)
            assertEquals(if (orientation >= 5) 400f else 300f, corners.maxOf { it.second }, 0f)
            val determinant = m[0] * m[4] - m[1] * m[3]
            assertEquals(if (orientation in listOf(2, 4, 5, 7)) -1f else 1f, determinant, 0f)
        }
    }
    @Test fun `large photo double tap reaches source pixels and preserves focus`() {
        val state = ImageViewport().apply { resize(1000, 800); setImage(4000, 3000) }
        assertEquals(.25f, state.scale, .0001f)
        val sourceX = (250 - state.x) / state.scale
        val sourceY = (200 - state.y) / state.scale
        state.doubleTap(250f, 200f)
        assertEquals(1f, state.scale, .0001f)
        assertEquals(sourceX, (250 - state.x) / state.scale, .001f)
        assertEquals(sourceY, (200 - state.y) / state.scale, .001f)
        state.doubleTap(250f, 200f)
        assertTrue(state.fitted)
    }
    @Test fun `long image pans only within real image bounds`() {
        val state = ImageViewport().apply { resize(1000, 800); setImage(500, 10000); doubleTap(500f, 400f) }
        state.transform(1f, 0f, 0f, 100000f, 100000f)
        assertEquals(250f, state.x, .001f)
        assertEquals(0f, state.y, .001f)
        state.transform(1f, 0f, 0f, -100000f, -100000f)
        assertEquals(250f, state.x, .001f)
        assertEquals(-9200f, state.y, .001f)
    }
    @Test fun `pinch clamps maximum and resize resets safely`() {
        val state = ImageViewport().apply { resize(1000, 800); setImage(4000, 3000) }
        state.transform(10000f, 0f, 0f)
        assertEquals(8f, state.scale, .001f)
        state.resize(800, 1000)
        assertTrue(state.fitted)
        state.transform(.00001f, 0f, 0f)
        assertEquals(.2f, state.scale, .001f)
    }
}
