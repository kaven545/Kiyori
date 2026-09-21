package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentSheetNavigationTest {
    private fun axis(count: Int, size: Int) = DocumentSheetAxis(listOf(DocumentSheetSpan(count - 1, size)), count)
    private fun sheet() = DocumentSheetGeometry(0, DocumentCellAddress(2, 4), axis(DOCUMENT_SHEET_COLUMNS, 100), axis(DOCUMENT_SHEET_ROWS, 20))
    private fun response(part: String = "0", column: String = "2", row: String = "4", json: String =
        """{"commandName":".uno:SheetGeometryData","columns":{"sizes":"100:16383 ","hidden":"0:16383 ","filtered":"0:16383 "},"rows":{"sizes":"20:1048575 ","hidden":"0:1048575 ","filtered":"0:1048575 "}}""") =
        arrayOf(part, column, row, json).map { it.toByteArray() }.toTypedArray()

    @Test fun `A1 parsing handles alphabet carries lowercase whitespace and maximum address`() {
        listOf("A1" to DocumentCellAddress(0, 0), " z99 " to DocumentCellAddress(25, 98),
            "AA12" to DocumentCellAddress(26, 11), "XFD1048576" to DocumentCellAddress(16383, 1048575)).forEach { (text, expected) ->
            assertEquals(expected, documentCellAddress(text))
            assertEquals(expected, documentCellAddress(documentCellLabel(expected)))
        }
    }

    @Test fun `invalid and overflowing addresses are rejected without truncation`() {
        listOf("", "A0", "A01", "1A", "A-1", "A1:B2", "Sheet1!A1", "A 1", "XFE1", "A1048577", "ZZZZ99999999999999", "Ａ1").forEach { value ->
            assertThrows(value, IllegalArgumentException::class.java) { documentCellAddress(value) }
        }
    }

    @Test fun `real dimension runs intersect hidden and filtered spans without expanding rows`() {
        val values = decodeDocumentSheetAxis("100:1 200:3 300:7 ", "0:0 1 7 ", "0:2 3 7 ", 8)
        assertEquals(100.0, values.offset(1), 0.0)
        assertEquals(100.0, values.offset(2), 0.0)
        assertEquals(300.0, values.offset(4), 0.0)
        assertEquals(1500.0, values.offset(8), 0.0)
        assertEquals(0, values.size(1)); assertEquals(0, values.size(3))
        assertEquals(300, values.size(4))
    }

    @Test fun `malformed span ordering gaps and booleans cannot turn into default dimensions`() {
        for (sizes in listOf("100:3 200:2 300:7", "100:6", "-1:7", "65536:7", "100:x", ""))
            assertThrows(IllegalArgumentException::class.java) { decodeDocumentSheetAxis(sizes, "0:7", "0:7", 8) }
        for (hidden in listOf("2:7", "0:3 2 7", "0:6", "0:7 8", ""))
            assertThrows(IllegalArgumentException::class.java) { decodeDocumentSheetAxis("100:7", hidden, "0:7", 8) }
    }

    @Test fun `million rows remain one compact span and offsets use wide arithmetic`() {
        val rows = decodeDocumentSheetAxis("65535:1048575 ", "0:1048575 ", "0:1048575 ", DOCUMENT_SHEET_ROWS)
        assertEquals(1, rows.spans.size)
        assertEquals(65535L * 1048576L.toDouble(), rows.offset(DOCUMENT_SHEET_ROWS), 0.0)
    }

    @Test fun `used extent is true row column sum with one viewport allowance at each scale`() {
        val sheet = sheet()
        assertEquals(300.0, sheet.usedWidth, 0.0); assertEquals(100.0, sheet.usedHeight, 0.0)
        val bounds = documentSheetBounds(sheet, 200, 80, .5)
        assertEquals(700, bounds.width); assertEquals(260, bounds.height)
        assertEquals(300.0, bounds.maximumLeft, 0.0); assertEquals(100.0, bounds.maximumTop, 0.0)
        val zoomed = documentSheetBounds(sheet, 200, 80, 2.0)
        assertEquals(400, zoomed.width); assertEquals(140, zoomed.height)
        assertEquals(DocumentOfficeViewport(.5, 300.0, 100.0), DocumentOfficeViewport(.5, 99999.0, 99999.0).bounded(200, 80, Int.MAX_VALUE, Int.MAX_VALUE, sheet))
    }

    @Test fun `locate uses variable dimensions and empty area reports its boundary`() {
        val sheet = sheet().copy(columns = DocumentSheetAxis(listOf(DocumentSheetSpan(0, 80), DocumentSheetSpan(16383, 120)), 16384))
        val result = documentSheetLocate(sheet, documentCellAddress("C5"), DocumentOfficeViewport(1.0), 200, 80)
        assertEquals(200.0, result.viewport.left, 0.0); assertEquals(80.0, result.viewport.top, 0.0)
        assertNull(result.note)
        val outside = documentSheetLocate(sheet, documentCellAddress("D6"), DocumentOfficeViewport(1.0), 200, 80)
        assertNotNull(outside.note); assertEquals(320.0, outside.viewport.left, 0.0)
        assertThrows(IllegalArgumentException::class.java) { documentSheetLocate(sheet, documentCellAddress("Z999"), DocumentOfficeViewport(1.0), 200, 80) }
    }

    @Test fun `hidden or filtered target rejects rather than pretending to locate another cell`() {
        val sheet = sheet().copy(rows = decodeDocumentSheetAxis("20:1048575", "0:0 1 1048575", "0:1048575", DOCUMENT_SHEET_ROWS))
        assertThrows(IllegalArgumentException::class.java) { documentSheetLocate(sheet, documentCellAddress("A2"), DocumentOfficeViewport(1.0), 200, 80) }
    }

    @Test fun `native sheet response binds part and rejects bad metadata and UTF8`() {
        val sheet = decodeDocumentSheetGeometry(response(), 0)
        assertEquals(DocumentCellAddress(2, 4), sheet.lastUsed); assertEquals(300.0, sheet.usedWidth, 0.0)
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentSheetGeometry(response(part = "1"), 0) }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentSheetGeometry(response(column = "16384"), 0) }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentSheetGeometry(response(row = "-1"), 0) }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentSheetGeometry(emptyArray(), 0) }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) { decodeDocumentSheetGeometry(response().also { it[3] = byteArrayOf(0xff.toByte()) }, 0) }
    }

    @Test fun `all hidden and last row limits stay bounded without division by zero`() {
        val hidden = sheet().copy(columns = axis(DOCUMENT_SHEET_COLUMNS, 0), rows = axis(DOCUMENT_SHEET_ROWS, 0))
        val empty = documentSheetBounds(hidden, 200, 80, 1.0)
        assertEquals(0.0, empty.maximumTop, 0.0)
        assertEquals(1, empty.height)
        val huge = sheet().copy(lastUsed = DocumentCellAddress(16383, 1048575), rows = axis(DOCUMENT_SHEET_ROWS, 65535))
        assertEquals(Int.MAX_VALUE, documentSheetBounds(huge, 200, 80, .1).height)
    }
}
