package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentViewerModeTest {
    @Test fun `preview is reachable for every format`() {
        DocumentKind.entries.forEach { kind ->
            assertNull(kind.name, documentViewerBlock(kind, DocumentViewerMode.PREVIEW, false))
            assertTrue(kind.name, DocumentViewerMode.PREVIEW in documentViewerModes(kind, false))
        }
    }

    @Test fun `reading layout covers text family and epub only`() {
        val expected = setOf(DocumentKind.TEXT, DocumentKind.CODE, DocumentKind.MARKDOWN, DocumentKind.EPUB)
        DocumentKind.entries.forEach { kind ->
            assertEquals(kind.name, kind in expected, documentViewerBlock(kind, DocumentViewerMode.READ, true) == null)
        }
    }

    @Test fun `editing is only reachable for editable text within the size limit`() {
        assertEquals(setOf(DocumentViewerMode.PREVIEW, DocumentViewerMode.READ, DocumentViewerMode.EDIT),
            documentViewerModes(DocumentKind.MARKDOWN, true))
        assertEquals(setOf(DocumentViewerMode.PREVIEW, DocumentViewerMode.READ),
            documentViewerModes(DocumentKind.MARKDOWN, false))
        assertEquals(setOf(DocumentViewerMode.PREVIEW, DocumentViewerMode.READ),
            documentViewerModes(DocumentKind.EPUB, true))
        assertEquals(setOf(DocumentViewerMode.PREVIEW), documentViewerModes(DocumentKind.PDF, true))
        assertEquals(setOf(DocumentViewerMode.PREVIEW), documentViewerModes(DocumentKind.DOCX, true))
    }

    /** 换文档或正文变大都可能让已选状态失效；停在画不出内容的状态上比回退更糟。 */
    @Test fun `unreachable requested mode resolves back to preview`() {
        assertEquals(DocumentViewerMode.EDIT, documentViewerModeFor(DocumentKind.TEXT, true, DocumentViewerMode.EDIT))
        assertEquals(DocumentViewerMode.PREVIEW, documentViewerModeFor(DocumentKind.TEXT, false, DocumentViewerMode.EDIT))
        assertEquals(DocumentViewerMode.PREVIEW, documentViewerModeFor(DocumentKind.XLSX, true, DocumentViewerMode.READ))
        assertEquals(DocumentViewerMode.READ, documentViewerModeFor(DocumentKind.EPUB, false, DocumentViewerMode.READ))
    }

    @Test fun `back from reading or editing returns to preview before leaving the document`() {
        assertEquals(DocumentViewerMode.PREVIEW, documentViewerBack(DocumentViewerMode.READ))
        assertNull(documentViewerBack(DocumentViewerMode.PREVIEW))
        assertEquals(DocumentViewerMode.PREVIEW, documentViewerBack(DocumentViewerMode.EDIT))
    }
}
