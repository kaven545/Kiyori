package com.kiyori.feature.documents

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

    @Test fun `docx editing provides office top actions and formatting context row`() {
        val caps = DocumentViewerCapabilities(DocumentKind.DOCX, false)
        val items = documentViewerTopActions(caps, 1, DocumentViewerMode.EDIT)
        assertEquals(listOf(DocumentViewerAction.UNDO, DocumentViewerAction.REDO, DocumentViewerAction.OPENED_DOCUMENTS,
            DocumentViewerAction.SHARE, DocumentViewerAction.FILE_DRAWER, DocumentViewerAction.MODE_EDIT), items.map { it.action })
        assertTrue(items.last().selected)
        assertEquals(DocumentViewerContextRow.OFFICE_EDIT, documentViewerContextRow(DocumentKind.DOCX, DocumentViewerMode.EDIT, false))
    }

    private fun capabilities(kind: DocumentKind, editable: Boolean = kind.editable) =
        DocumentViewerCapabilities(kind, editable)

    @Test fun `every format keeps exactly five bottom cells in every reachable mode`() {
        DocumentKind.entries.forEach { kind ->
            DocumentViewerMode.entries.forEach { mode ->
                val items = documentViewerBottomItems(capabilities(kind), mode)
                assertEquals("$kind/$mode", 5, items.size)
                assertEquals("$kind/$mode", 5, items.map { it.action }.toSet().size)
                assertEquals("$kind/$mode", if (kind.office || kind == DocumentKind.PDF) 5 else 4,
                    documentViewerTopActions(capabilities(kind), 2).size)
            }
        }
    }

    /** 阅读态照抄原版的目录/朗读/界面/设置，并把已有的 AI 助手留在第三格。 */
    @Test fun `novel reading mode replaces mode switches with reader controls while keeping AI`() {
        val items = documentViewerBottomItems(capabilities(DocumentKind.TEXT), DocumentViewerMode.READ)
        assertEquals(listOf(DocumentViewerAction.OUTLINE, DocumentViewerAction.NARRATE, DocumentViewerAction.AI,
            DocumentViewerAction.PAGE_LAYOUT, DocumentViewerAction.SETTINGS), items.map { it.action })
        assertEquals(listOf("目录", "朗读", "AI 助手", "界面", "设置"), items.map { it.label })
        assertTrue(items.all { it.enabled })
    }

    @Test fun `continuous reading keeps locator controls without replacing body scroll`() {
        assertEquals(DocumentViewerContextRow.CHAPTER,
            documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.CHAPTER,
            documentViewerContextRow(DocumentKind.EPUB, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NONE,
            documentViewerContextRow(DocumentKind.MARKDOWN, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NONE,
            documentViewerContextRow(DocumentKind.PDF, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NONE,
            documentViewerContextRow(DocumentKind.PPTX, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NONE,
            documentViewerContextRow(DocumentKind.DOCX, DocumentViewerMode.READ, false))
    }

    @Test fun `narration cell reflects running state and is the only selected reader control`() {
        val running = documentViewerBottomItems(capabilities(DocumentKind.EPUB).copy(narrating = true), DocumentViewerMode.READ)
        val cell = running.single { it.action == DocumentViewerAction.NARRATE }
        assertEquals("朗读", cell.label)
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

    @Test fun `docx edit is enabled while spreadsheet and presentation edit report pending reason`() {
        val docxEdit = documentViewerBottomItems(capabilities(DocumentKind.DOCX), DocumentViewerMode.PREVIEW)
            .single { it.action == DocumentViewerAction.MODE_EDIT }
        assertTrue(docxEdit.enabled)
        listOf(DocumentKind.XLSX, DocumentKind.PPTX).forEach { kind ->
            val edit = documentViewerBottomItems(capabilities(kind), DocumentViewerMode.PREVIEW)
                .single { it.action == DocumentViewerAction.MODE_EDIT }
            assertFalse(edit.enabled)
            assertEquals(DocumentViewerBlock.OFFICE_EDIT_PENDING.reason, edit.blockedReason)
        }
    }

    @Test fun `office bottom read action adapts label per format`() {
        assertEquals("阅读模式", documentViewerBottomItems(capabilities(DocumentKind.DOCX), DocumentViewerMode.PREVIEW)
            .single { it.action == DocumentViewerAction.MODE_READ }.label)
        assertEquals("放映", documentViewerBottomItems(capabilities(DocumentKind.PPTX), DocumentViewerMode.PREVIEW)
            .single { it.action == DocumentViewerAction.MODE_READ }.label)
        assertEquals("数据视图", documentViewerBottomItems(capabilities(DocumentKind.XLSX), DocumentViewerMode.PREVIEW)
            .single { it.action == DocumentViewerAction.MODE_READ }.label)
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

    @Test fun `find is enabled for office formats and blocked only for pdf`() {
        val text = capabilities(DocumentKind.CODE)
        assertEquals("查找", documentViewerBottomItems(text, DocumentViewerMode.PREVIEW).single { it.action == DocumentViewerAction.FIND }.label)
        assertEquals("查找替换", documentViewerBottomItems(text, DocumentViewerMode.EDIT).single { it.action == DocumentViewerAction.FIND }.label)
        assertNull(documentViewerFindBlock(DocumentKind.EPUB))
        assertNotNull(documentViewerFindBlock(DocumentKind.PDF))
        listOf(DocumentKind.DOCX, DocumentKind.XLSX, DocumentKind.PPTX).forEach { assertNull(documentViewerFindBlock(it)) }
    }

    @Test fun `context row follows format and mode and narration outranks the chapter row`() {
        assertEquals(DocumentViewerContextRow.CHAPTER, documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.READ, false))
        assertEquals(DocumentViewerContextRow.NARRATION, documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.READ, true))
        assertEquals(DocumentViewerContextRow.EDIT_TOOLS, documentViewerContextRow(DocumentKind.CODE, DocumentViewerMode.EDIT, false))
        assertEquals(DocumentViewerContextRow.NONE, documentViewerContextRow(DocumentKind.TEXT, DocumentViewerMode.PREVIEW, false))
    }

    @Test fun `page formats have four capsule actions and an independent AI action`() {
        listOf(DocumentKind.PDF, DocumentKind.PPTX, DocumentKind.DOCX).forEach {
            assertEquals(DocumentViewerContextRow.NONE, documentViewerContextRow(it, DocumentViewerMode.PREVIEW, false))
            val items = documentViewerBottomItems(capabilities(it), DocumentViewerMode.PREVIEW)
            assertEquals(listOf(DocumentViewerAction.MODE_EDIT, DocumentViewerAction.MODE_READ, DocumentViewerAction.FIND, DocumentViewerAction.TOOLS),
                documentViewerFloatingCapsuleItems(items).map { item -> item.action })
            assertEquals(1, items.count { item -> item.action == DocumentViewerAction.AI })
        }
        assertEquals(DocumentViewerContextRow.SHEET, documentViewerContextRow(DocumentKind.XLSX, DocumentViewerMode.PREVIEW, false))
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

    @Test fun `office zippers are enabled outside reading mode`() {
        DocumentKind.entries.forEach { kind -> DocumentViewerMode.entries.forEach { mode ->
            assertEquals(kind.office && mode != DocumentViewerMode.READ, documentViewerHasZipper(kind, mode))
        } }
    }

    @Test fun `single zoomed page has zipper but fitted short document does not`() {
        val single = DocumentNavigationFacts(ready = true, count = 1)
        assertTrue(documentViewerZipperItem(single, 200.0).enabled)
        assertFalse(documentViewerZipperItem(single, 0.0).enabled)
        assertFalse(documentViewerZipperItem(single.copy(busy = true), 200.0).enabled)
        assertFalse(documentViewerZipperItem(single.copy(ready = false), 200.0).enabled)
    }

    @Test fun `sheet tabs retain top placement address navigation and live headers toggle`() {
        assertTrue(documentViewerHasSheetTabs(DocumentKind.XLSX))
        assertTrue(documentViewerHasCellNavigation(DocumentKind.XLSX))
        val items = documentViewerNavigationItems(DocumentNavigationFacts(ready = true, count = 1)).associateBy { it.action }
        assertTrue(items.getValue(DocumentNavigationAction.GO_TO_CELL).enabled)
        assertTrue(items.getValue(DocumentNavigationAction.HEADERS).enabled)
    }

    @Test fun `opened count cannot be negative`() {
        assertThrows(IllegalArgumentException::class.java) { documentViewerTopActions(capabilities(DocumentKind.TEXT), -1) }
    }
}
