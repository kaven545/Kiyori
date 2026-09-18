package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentPreviewPolicyTest {
    private fun view(type: DocumentOfficeType, width: Int, height: Int, part: Int = 0,
        pages: List<DocumentOfficePageRectangle> = emptyList()) = DocumentOfficeView(7, 11,
        DocumentOfficeGeometry(DocumentOfficeDescriptor(type, 3, null, emptySet()), part, width, height, pages))

    @Test fun `writer preview uses the actual first paper and keeps its portrait ratio`() {
        val request = requireNotNull(documentFirstPageTile(view(DocumentOfficeType.WRITER, 12000, 90000,
            pages = listOf(DocumentOfficePageRectangle(100, 200, 10000, 15000), DocumentOfficePageRectangle(100, 16000, 10000, 15000)))))
        assertEquals(100, request.leftTwips); assertEquals(200, request.topTwips)
        assertEquals(10000, request.widthTwips); assertEquals(15000, request.heightTwips)
        assertEquals(240, request.pixelWidth); assertEquals(360, request.pixelHeight)
        assertEquals(7L, request.generation); assertEquals(11L, request.renderRevision)
    }

    @Test fun `landscape slide is not squeezed into a portrait page`() {
        val request = requireNotNull(documentFirstPageTile(view(DocumentOfficeType.IMPRESS, 16000, 9000)))
        assertEquals(360, request.pixelWidth); assertEquals(202, request.pixelHeight)
    }

    @Test fun `giant spreadsheet uses a bounded first sheet region`() {
        val request = requireNotNull(documentFirstPageTile(view(DocumentOfficeType.CALC, Int.MAX_VALUE, Int.MAX_VALUE)))
        assertEquals(18000, request.widthTwips); assertEquals(12000, request.heightTwips)
        assertEquals(360, request.pixelWidth); assertEquals(240, request.pixelHeight)
    }

    @Test fun `later part cannot be mislabeled as the first page`() {
        assertNull(documentFirstPageTile(view(DocumentOfficeType.IMPRESS, 16000, 9000, part = 2)))
    }

    @Test fun `invalid geometry is rejected before calling native`() {
        assertThrows(IllegalArgumentException::class.java) { documentFirstPageTile(view(DocumentOfficeType.CALC, 0, 10)) }
        assertThrows(IllegalArgumentException::class.java) { documentFirstPageTile(view(DocumentOfficeType.WRITER, 100, 100,
            pages = listOf(DocumentOfficePageRectangle(-1, 0, 100, 100)))) }
    }
}
