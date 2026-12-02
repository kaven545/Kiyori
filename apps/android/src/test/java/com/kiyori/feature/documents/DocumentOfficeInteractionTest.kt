package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentOfficeInteractionTest {
    private fun snapshot(cursor: String = "", selection: String = "", visible: String = "true") =
        arrayOf("1", "7", cursor, selection, "", "", visible).map { it.toByteArray(Charsets.UTF_8) }.toTypedArray()

    @Test fun `empty selection and zero width cursor are valid while negative origin remains clipped`() {
        val value = decodeDocumentOfficeInteraction(snapshot("-10,20,0,240", "1,2,30,40; 5,6,7,8"))
        assertEquals(DocumentOfficeInteractionRectangle(-10, 20, 0, 240), value.cursor)
        assertEquals(2, value.selection.size)
        assertNull(decodeDocumentOfficeInteraction(snapshot("EMPTY")).cursor)
        assertTrue(decodeDocumentOfficeInteraction(snapshot(selection = "EMPTY")).selection.isEmpty())
    }

    @Test fun `new cursor JSON accepts only matching view and retains no hyperlink content`() {
        val value = decodeDocumentOfficeInteraction(snapshot("""{"viewId":"7","rectangle":"1,2,0,40","hyperlink":"private"}"""))
        assertEquals(DocumentOfficeInteractionRectangle(1, 2, 0, 40), value.cursor)
        assertFalse(value.toString().contains("private"))
        for (json in listOf("""{"viewId":8,"rectangle":"1,2,0,40"}""", """{"viewId":"7.0","rectangle":"1,2,0,40"}""")) {
            assertThrows(IllegalArgumentException::class.java) { decodeDocumentOfficeInteraction(snapshot(json)) }
        }
    }

    @Test fun `malformed or empty embedded rectangles are not silently omitted`() {
        for (selection in listOf("1,2,3,4;", ";1,2,3,4", "1,2,3,4;;5,6,7,8", "1,2,3,4;EMPTY", "1,2,3,0")) {
            assertThrows(IllegalArgumentException::class.java) { decodeDocumentOfficeInteraction(snapshot(selection = selection)) }
        }
        for (cursor in listOf("1,2,3", "1,2,-3,4", "2147483647,0,1,4", "0,2147483647,1,1", "bad")) {
            assertThrows(IllegalArgumentException::class.java) { decodeDocumentOfficeInteraction(snapshot(cursor)) }
        }
    }

    @Test fun `invalid identity encoding visibility and oversized callbacks are rejected`() {
        val negative = snapshot().also { it[0] = "-1".toByteArray() }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentOfficeInteraction(negative) }
        assertThrows(IllegalStateException::class.java) { decodeDocumentOfficeInteraction(snapshot(visible = "1")) }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            decodeDocumentOfficeInteraction(snapshot().also { it[2] = byteArrayOf(0xc3.toByte(), 0x28) })
        }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentOfficeInteraction(snapshot("x".repeat(524289))) }
        assertThrows(IllegalArgumentException::class.java) {
            decodeDocumentOfficeInteraction(snapshot(selection = List(8193) { "1,2,3,4" }.joinToString(";")))
        }
    }

    @Test fun `screen selection maps through current scale and scroll without clamping to another point`() {
        val geometry = DocumentOfficeGeometry(DocumentOfficeDescriptor(DocumentOfficeType.WRITER, 1, 1, emptySet()),
            0, 12000, 24000, listOf(DocumentOfficePageRectangle(284, 284, 11432, 23432)))
        val view = DocumentOfficeView(5, 9, geometry)
        val position = DocumentOfficeViewport(.5, 1000.0, 2000.0)
        assertEquals(DocumentOfficeSelectionRequest(5, 9, DocumentOfficeSelectionEdge.END, 1484, 2400),
            position.selectionRequest(view, DocumentOfficeSelectionEdge.END, 100.0, 200.0))
        assertNull(position.selectionRequest(view, DocumentOfficeSelectionEdge.END, Double.NaN, 0.0))
        assertNull(position.selectionRequest(view, DocumentOfficeSelectionEdge.END, -1.0, 0.0))
        assertNull(position.selectionRequest(view, DocumentOfficeSelectionEdge.END, 6000.0, 0.0))
    }
}
