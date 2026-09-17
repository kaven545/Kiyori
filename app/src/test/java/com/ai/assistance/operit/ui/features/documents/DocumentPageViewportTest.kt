package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentPageViewportTest {
    @Test fun `fit page cannot be dragged out of view`() {
        val viewport = DocumentPageViewport(400f, 600f, 800f, 1200f)
        assertEquals(DocumentPageTransform(), viewport.gesture(DocumentPageTransform(), 200f, 300f, 9999f, -9999f, 1f))
    }

    @Test fun `zoom keeps content under an off centre finger`() {
        val viewport = DocumentPageViewport(400f, 600f, 800f, 1200f)
        val result = viewport.gesture(DocumentPageTransform(), 100f, 150f, 0f, 0f, 2f)
        assertEquals(DocumentPageTransform(2f, 100f, 150f), result)
        assertEquals(100f, 200f + result.x + (100f - 200f) * result.scale, .001f)
        assertEquals(150f, 300f + result.y + (150f - 300f) * result.scale, .001f)
    }

    @Test fun `long paper uses actual fitted width when clamping pan`() {
        val viewport = DocumentPageViewport(400f, 600f, 200f, 1200f)
        val result = viewport.gesture(DocumentPageTransform(), 200f, 300f, 9999f, -9999f, 2f)
        assertEquals(DocumentPageTransform(2f, 0f, -300f), result)
    }

    @Test fun `wide paper uses actual fitted height when clamping pan`() {
        val viewport = DocumentPageViewport(400f, 600f, 1200f, 200f)
        val result = viewport.gesture(DocumentPageTransform(), 200f, 300f, -9999f, 9999f, 2f)
        assertEquals(2f, result.scale, 0f)
        assertEquals(-200f, result.x, 0f)
        assertEquals(0f, result.y, 0f)
    }

    @Test fun `pinching back to fit resets all displacement and caps zoom`() {
        val viewport = DocumentPageViewport(400f, 600f, 800f, 1200f)
        assertEquals(DocumentPageTransform(), viewport.gesture(DocumentPageTransform(4f, 500f, 600f), 50f, 50f, 90f, -60f, .01f))
        assertEquals(DocumentPageTransform(), viewport.gesture(DocumentPageTransform(2f, 50f, 50f), 50f, 50f, 0f, 0f, 0f))
        assertEquals(5f, viewport.gesture(DocumentPageTransform(), 200f, 300f, 0f, 0f, 100f).scale, 0f)
    }

    @Test fun `resizing viewport clamps old translation against new fit dimensions`() {
        val resized = DocumentPageViewport(1200f, 600f, 800f, 1200f)
        assertEquals(DocumentPageTransform(2f, 0f, 300f), resized.constrain(DocumentPageTransform(2f, 300f, 900f)))
    }

    @Test fun `invalid geometry is rejected before layout math`() {
        for (width in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { DocumentPageViewport(width, 600f, 800f, 1200f) }
        }
        val viewport = DocumentPageViewport(400f, 600f, 800f, 1200f)
        assertThrows(IllegalArgumentException::class.java) { viewport.gesture(DocumentPageTransform(), 0f, 0f, 0f, 0f, -1f) }
        assertThrows(IllegalArgumentException::class.java) { viewport.constrain(DocumentPageTransform(x = Float.NaN)) }
    }
}
