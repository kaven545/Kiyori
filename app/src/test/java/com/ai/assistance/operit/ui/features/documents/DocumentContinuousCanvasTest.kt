package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentContinuousCanvasTest {
    private fun view(width: Int = 16000, height: Int = 9000, count: Int = 1000) = DocumentOfficeView(3, 7,
        DocumentOfficeGeometry(DocumentOfficeDescriptor(DocumentOfficeType.IMPRESS, count, count, emptySet()),
            0, width, height, emptyList()))

    @Test fun `fitted writer paper cannot move horizontally during drag or rebound`() {
        val pages = listOf(DocumentOfficePageRectangle(284, 284, 12000, 17000))
        val scale = documentOfficeFitScale(1080, pages)
        for (pan in listOf(-100000.0, -50.0, 50.0, 100000.0)) {
            val dragged = DocumentOfficeViewport(scale, 284.0).transform(1.0, pan, 100.0, 500.0, 500.0, scale, 1.0)
            for (resist in listOf(false, true)) {
                val result = dragged.paperBounded(1080, 2000, 18000, pages, resist)
                assertEquals(284.0, result.left, 0.0)
                assertEquals(1080.0, pages.single().width * result.scale, 1e-9)
            }
        }
    }

    @Test fun `zoom out and viewport resize settle on exact paper edges`() {
        val pages = listOf(DocumentOfficePageRectangle(200, 200, 12000, 17000))
        val fitted = DocumentOfficeViewport(.01, -8000.0, 0.0).paperBounded(1200, 1800, 17400, pages)
        assertEquals(DocumentOfficeViewport(.1, 200.0, 0.0), fitted)
        val enlarged = DocumentOfficeViewport(.2, 99999.0, 100.0).paperBounded(1200, 1800, 17400, pages)
        assertEquals(6200.0, enlarged.left, 0.0)
        assertEquals(100.0, enlarged.top, 0.0)
    }

    @Test fun `one viewport paints adjacent slide parts with local tile coordinates`() {
        val layout = DocumentPresentationLayout(16000, 9000, 1000)
        val requests = layout.requests(view(), DocumentOfficeViewport(.05, 0.0, 8500.0), 800, 1000)
        assertEquals(setOf(0, 1, 2, 3), requests.map { it.part }.toSet())
        assertTrue(requests.size <= 64)
        requests.forEach {
            it.validate()
            assertEquals(3L, it.generation)
            assertEquals(7L, it.renderRevision)
            assertTrue(it.topTwips >= 0 && it.topTwips + it.heightTwips <= 9000)
        }
        assertEquals(0, view().geometry.currentPart)
    }

    @Test fun `exact slide boundary does not schedule the next invisible slide`() {
        val layout = DocumentPresentationLayout(16000, 9000, 4)
        val requests = layout.requests(view(count = 4), DocumentOfficeViewport(.05), 800, 450)
        assertEquals(setOf(0), requests.map { it.part }.toSet())
        assertEquals(1, layout.partAt(9000.0))
    }

    @Test fun `large presentation does not overflow total height or exceed scheduling budget`() {
        val layout = DocumentPresentationLayout(16000, 1000000, 10000)
        assertEquals(10000000000.0, layout.totalHeight, 0.0)
        val position = layout.bounded(DocumentOfficeViewport(.05, 400.0, Double.MAX_VALUE), 800, 1200)
        assertEquals(0.0, position.left, 0.0)
        assertEquals(9999, layout.partAt(position.top))
        val requests = layout.requests(view(height = 1000000, count = 10000), position, 800, 1200, 2)
        assertEquals(2, requests.size)
        assertTrue(requests.all { it.part == 9999 })
    }
}
