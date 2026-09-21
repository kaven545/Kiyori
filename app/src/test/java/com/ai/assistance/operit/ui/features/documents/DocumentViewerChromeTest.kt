package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentViewerChromeTest {
    @Test fun `editing has six useful actions plus back with truthful history availability`() {
        val caps = DocumentViewerCapabilities(DocumentKind.TEXT, true, canUndo = true)
        val items = documentViewerTopActions(caps, 2, DocumentViewerMode.EDIT)
        assertEquals(listOf(DocumentViewerAction.SAVE_COPY, DocumentViewerAction.UNDO, DocumentViewerAction.REDO,
            DocumentViewerAction.FIND, DocumentViewerAction.GO_TO_LINE, DocumentViewerAction.FILE_DRAWER), items.map { it.action })
        assertTrue(items.single { it.action == DocumentViewerAction.UNDO }.enabled)
        assertEquals("没有可重做的修改", items.single { it.action == DocumentViewerAction.REDO }.blockedReason)
        val busy = documentViewerTopActions(caps.copy(busy = true, canRedo = true), 2, DocumentViewerMode.EDIT)
        listOf(DocumentViewerAction.SAVE_COPY, DocumentViewerAction.UNDO, DocumentViewerAction.REDO).forEach { action ->
            assertFalse(busy.single { it.action == action }.enabled)
        }
    }
    private fun capabilities(kind: DocumentKind, editable: Boolean = kind.editable) =
        DocumentViewerCapabilities(kind, editable)

    @Test fun `every format keeps exactly five bottom cells in every reachable mode`() {
        DocumentKind.entries.forEach { kind ->
            DocumentViewerMode.entries.forEach { mode ->
                val items = documentViewerBottomItems(capabilities(kind), mode)
                assertEquals("$kind/$mode", 5, items.size)
                assertEquals("$kind/$mode", 5, items.map { it.action }.toSet().size)
                assertEquals("$kind/$mode", 4, documentViewerTopActions(capabilities(kind), 2).size)
            }
        }
    }

    @Test fun `reading mode replaces mode switches with reader controls`() {
        val items = documentViewerBottomItems(capabilities(DocumentKind.TEXT), DocumentViewerMode.READ)
        assertEquals(listOf(DocumentViewerAction.OUTLINE, DocumentViewerAction.NARRATE, DocumentViewerAction.AI,
            DocumentViewerAction.PAGE_LAYOUT, DocumentViewerAction.SETTINGS), items.map { it.action })
        assertTrue(items.all { it.enabled })
    }

    @Test fun `continuous reading keeps locator controls without replacing body scroll`() {
        assertEquals(DocumentViewerContextRow.CHAPTER,
            documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.CHAPTER,
            documentViewerContextRow(DocumentKind.EPUB, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NONE,
            documentViewerContextRow(DocumentKind.MARKDOWN, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.PDF_PAGE,
            documentViewerContextRow(DocumentKind.PDF, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.PDF_PAGE,
            documentViewerContextRow(DocumentKind.PPTX, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.OFFICE_PAGE,
            documentViewerContextRow(DocumentKind.DOCX, DocumentViewerMode.READ, false))
    }

    @Test fun `narration cell reflects running state and is the only selected reader control`() {
        val running = documentViewerBottomItems(capabilities(DocumentKind.EPUB).copy(narrating = true), DocumentViewerMode.READ)
        val cell = running.single { it.action == DocumentViewerAction.NARRATE }
        assertEquals("停止朗读", cell.label)
        assertTrue(cell.selected)
        assertEquals(listOf(DocumentViewerAction.NARRATE), running.filter { it.selected }.map { it.action })
    }

    /** 置灰必须说明原因；说不出原因的禁用会让用户以为是故障。 */
    @Test fun `disabled cells always carry a concrete reason and enabled cells never do`() {
        DocumentKind.entries.forEach { kind ->
            DocumentViewerMode.entries.forEach { mode ->
                val all = documentViewerBottomItems(capabilities(kind), mode) + documentViewerTopActions(capabilities(kind), 0)
                all.forEach {
                    assertEquals("$kind/$mode/${it.action}", it.enabled, it.blockedReason == null)
                    if (!it.enabled) assertTrue("$kind/$mode/${it.action}", it.blockedReason!!.isNotBlank())
                }
            }
        }
    }

    @Test fun `office edit is blocked with the pending reason rather than an unsupported one`() {
        listOf(DocumentKind.DOCX, DocumentKind.XLSX, DocumentKind.PPTX).forEach { kind ->
            val edit = documentViewerBottomItems(capabilities(kind), DocumentViewerMode.PREVIEW)
                .single { it.action == DocumentViewerAction.MODE_EDIT }
            assertFalse(edit.enabled)
            assertEquals(DocumentViewerBlock.OFFICE_EDIT_PENDING.reason, edit.blockedReason)
        }
    }

    /** 格式可编辑但正文过大时必须说「过大」，说「不支持」会让用户以为换文件也没用。 */
    @Test fun `oversized text reports size rather than format support`() {
        val edit = documentViewerBottomItems(capabilities(DocumentKind.TEXT, editable = false), DocumentViewerMode.PREVIEW)
            .single { it.action == DocumentViewerAction.MODE_EDIT }
        assertEquals(DocumentViewerBlock.TOO_LARGE_TO_EDIT.reason, edit.blockedReason)
        assertEquals(DocumentViewerBlock.NOT_EDITABLE_HERE.reason,
            documentViewerBlock(DocumentKind.EPUB, DocumentViewerMode.EDIT, false)?.reason)
    }

    @Test fun `busy state disables save share ai but never the drawers or mode exit`() {
        val busy = capabilities(DocumentKind.MARKDOWN).copy(busy = true)
        val top = documentViewerTopActions(busy, 1).associateBy { it.action }
        assertFalse(top.getValue(DocumentViewerAction.SAVE_COPY).enabled)
        assertFalse(top.getValue(DocumentViewerAction.SHARE).enabled)
        assertTrue(top.getValue(DocumentViewerAction.FILE_DRAWER).enabled)
        assertTrue(top.getValue(DocumentViewerAction.OPENED_DOCUMENTS).enabled)
        val bottom = documentViewerBottomItems(busy, DocumentViewerMode.PREVIEW).associateBy { it.action }
        assertFalse(bottom.getValue(DocumentViewerAction.AI).enabled)
        assertTrue(bottom.getValue(DocumentViewerAction.TOOLS).enabled)
        assertTrue(bottom.getValue(DocumentViewerAction.MODE_READ).enabled)
    }

    @Test fun `find label switches to replace only while editing and stays blocked for office and pdf`() {
        val text = capabilities(DocumentKind.CODE)
        assertEquals("查找", documentViewerBottomItems(text, DocumentViewerMode.PREVIEW).single { it.action == DocumentViewerAction.FIND }.label)
        assertEquals("查找替换", documentViewerBottomItems(text, DocumentViewerMode.EDIT).single { it.action == DocumentViewerAction.FIND }.label)
        assertNull(documentViewerFindBlock(DocumentKind.EPUB))
        assertNotNull(documentViewerFindBlock(DocumentKind.PDF))
        listOf(DocumentKind.DOCX, DocumentKind.XLSX, DocumentKind.PPTX).forEach { assertNotNull(documentViewerFindBlock(it)) }
    }

    @Test fun `context row follows format and mode and narration outranks the chapter row`() {
        assertEquals(DocumentViewerContextRow.CHAPTER, documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NARRATION, documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.READ, true))
        assertEquals(DocumentViewerContextRow.EDIT_TOOLS, documentViewerContextRow(DocumentKind.CODE, DocumentViewerMode.EDIT, false))
        assertEquals(DocumentViewerContextRow.NONE, documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.PREVIEW, false))
    }

    /** 导航统一由 Shell 情境行承载，画布不再绘制重复控件。 */
    @Test fun `paged formats route navigation into the shell context row`() {
        listOf(DocumentKind.PDF, DocumentKind.PPTX, DocumentKind.DOCX, DocumentKind.XLSX).forEach {
            assertEquals(it.name, when (it) {
                DocumentKind.PDF, DocumentKind.PPTX -> DocumentViewerContextRow.PDF_PAGE
                DocumentKind.XLSX -> DocumentViewerContextRow.SHEET
                else -> DocumentViewerContextRow.OFFICE_PAGE
            }, documentViewerContextRow(it, DocumentViewerMode.PREVIEW, false))
        }
    }

    @Test fun `only spreadsheets carry the second top row`() {
        DocumentKind.entries.forEach { assertEquals(it.name, it == DocumentKind.XLSX, documentViewerHasSheetTabs(it)) }
    }

    @Test fun `bar item rejects a disabled cell without a reason`() {
        assertThrows(IllegalArgumentException::class.java) {
            DocumentViewerBarItem(DocumentViewerAction.AI, "AI", enabled = false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DocumentViewerBarItem(DocumentViewerAction.AI, "AI", blockedReason = "x")
        }
    }

    @Test fun `navigation explains loading busy and endpoint restrictions`() {
        assertTrue(documentViewerNavigationItems(DocumentNavigationFacts()).all { !it.enabled && it.blockedReason!!.contains("加载") })
        assertTrue(documentViewerNavigationItems(DocumentNavigationFacts(ready = true, busy = true)).all { !it.enabled && it.blockedReason!!.contains("操作") })
        val items = documentViewerNavigationItems(DocumentNavigationFacts(ready = true, count = 3)).associateBy { it.action }
        assertFalse(items.getValue(DocumentNavigationAction.PREVIOUS).enabled)
        assertFalse(items.getValue(DocumentNavigationAction.ZOOM_OUT).enabled)
        assertTrue(items.getValue(DocumentNavigationAction.NEXT).enabled)
        assertTrue(items.getValue(DocumentNavigationAction.SEEK).enabled)
        val last = documentViewerNavigationItems(DocumentNavigationFacts(ready = true, count = 3, index = 2, scale = 5.0)).associateBy { it.action }
        assertFalse(last.getValue(DocumentNavigationAction.NEXT).enabled)
        assertFalse(last.getValue(DocumentNavigationAction.ZOOM_IN).enabled)
    }

    @Test fun `writer and spreadsheet zippers are excluded from reading and other formats`() {
        DocumentKind.entries.forEach { kind -> DocumentViewerMode.entries.forEach { mode ->
            assertEquals((kind == DocumentKind.DOCX || kind == DocumentKind.XLSX) && mode != DocumentViewerMode.READ, documentViewerHasZipper(kind, mode))
        } }
    }

    @Test fun `single zoomed page has zipper but fitted short document does not`() {
        val single = DocumentNavigationFacts(ready = true, count = 1)
        assertTrue(documentViewerZipperItem(single, 200.0).enabled)
        assertFalse(documentViewerZipperItem(single, 0.0).enabled)
        assertFalse(documentViewerZipperItem(single.copy(busy = true), 200.0).enabled)
        assertFalse(documentViewerZipperItem(single.copy(ready = false), 200.0).enabled)
    }

    @Test fun `sheet tabs leave context row while slides retain part navigation`() {
        assertTrue(documentViewerHasSheetTabs(DocumentKind.XLSX))
        assertFalse(documentViewerHasContextParts(DocumentKind.XLSX))
        assertTrue(documentViewerHasContextParts(DocumentKind.PPTX))
        assertFalse(documentViewerHasPageNavigation(DocumentKind.XLSX))
        assertTrue(documentViewerHasPageNavigation(DocumentKind.PDF))
        assertTrue(documentViewerHasPageNavigation(DocumentKind.PPTX))
        assertTrue(documentViewerHasCellNavigation(DocumentKind.XLSX))
        val items = documentViewerNavigationItems(DocumentNavigationFacts(ready = true, count = 1)).associateBy { it.action }
        assertTrue(items.getValue(DocumentNavigationAction.GO_TO_CELL).enabled)
        assertEquals(DOCUMENT_SHEET_HEADERS_PENDING, items.getValue(DocumentNavigationAction.HEADERS).blockedReason)
    }

    @Test fun `opened count cannot be negative`() {
        assertThrows(IllegalArgumentException::class.java) { documentViewerTopActions(capabilities(DocumentKind.TEXT), -1) }
    }
}
