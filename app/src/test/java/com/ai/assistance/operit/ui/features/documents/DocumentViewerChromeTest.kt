package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentViewerChromeTest {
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

    /** PDF 与办公画布自己还画着缩放与页导航；情境行再给一排会让同样的控件出现两次。 */
    @Test fun `paged formats keep their canvas controls instead of a duplicated context row`() {
        listOf(DocumentKind.PDF, DocumentKind.DOCX, DocumentKind.XLSX, DocumentKind.PPTX).forEach {
            assertEquals(it.name, DocumentViewerContextRow.NONE, documentViewerContextRow(it, DocumentViewerMode.PREVIEW, false))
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

    @Test fun `opened count cannot be negative`() {
        assertThrows(IllegalArgumentException::class.java) { documentViewerTopActions(capabilities(DocumentKind.TEXT), -1) }
    }
}
