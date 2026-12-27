package com.kiyori.feature.documents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPdfViewportTest {
    private val point = DocumentInkPoint(.2f, .6f)

    @Test
    fun lastSupportedPageCanPreviewAndCommitWithoutRemapping() {
        val draft = DocumentInkStrokeDraftBuffer()
        assertTrue(canStoreDocumentInkPage(8191))
        draft.begin(8191, 0, .004f, false, point)
        assertEquals(8191, checkNotNull(draft.liveStrokeForDraw()).page)
        assertEquals(8191, checkNotNull(draft.commitAndClear()).page)
    }

    @Test
    fun unsupportedPageCannotPreviewCommitOrReuseTheLastDraft() {
        val draft = DocumentInkStrokeDraftBuffer()
        for (page in listOf(8192, Int.MAX_VALUE, -1)) {
            draft.begin(8191, 0, .004f, false, point)
            assertFalse(canStoreDocumentInkPage(page))
            draft.begin(page, 0, .004f, true, point)
            assertFalse(draft.isActive)
            assertFalse(draft.append(DocumentInkPoint(.7f, .3f)))
            assertNull(draft.liveStrokeForDraw())
            assertNull(draft.commitAndClear())
        }
    }
}
