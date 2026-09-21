package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentFileActionPolicyTest {
    @Test fun `source kind is decided by environment and scheme rather than the file name`() {
        assertEquals(DocumentSourceKind.DRAFT, documentSourceKind("draft:abc", null))
        assertEquals(DocumentSourceKind.DRAFT, documentSourceKind("draft:abc", "ubuntu"))
        assertEquals(DocumentSourceKind.LINUX_PATH, documentSourceKind("/home/user/a.txt", "ubuntu"))
        assertEquals(DocumentSourceKind.LOCAL_PATH, documentSourceKind("/sdcard/a.txt", null))
        assertEquals(DocumentSourceKind.GRANTED_URI, documentSourceKind("content://provider/doc/1", null))
    }

    @Test fun `every action is decided for every source and no reason is blank`() {
        DocumentFileAction.entries.forEach { action ->
            DocumentSourceKind.entries.forEach { source ->
                DocumentKind.entries.forEach { kind ->
                    listOf(false, true).forEach { busy ->
                        documentFileActionBlock(action, source, kind, busy)?.let {
                            assertTrue("$action/$source/$kind/$busy", it.isNotBlank())
                        }
                    }
                }
            }
        }
        assertEquals(DocumentFileAction.entries.size, documentFileActionOrder.size)
        assertEquals(DocumentFileAction.entries.toSet(), documentFileActionOrder.toSet())
    }

    /** 外部授权记录没有可供系统分享或改名的本机路径；提示必须说清是来源限制而不是功能缺失。 */
    @Test fun `granted uri blocks share rename and move with a source specific reason`() {
        listOf(DocumentFileAction.SHARE, DocumentFileAction.RENAME, DocumentFileAction.MOVE).forEach { action ->
            val reason = documentFileActionBlock(action, DocumentSourceKind.GRANTED_URI, DocumentKind.DOCX, false)
            assertNotNull(action.name, reason)
            assertTrue(action.name, reason!!.contains("外部授权"))
        }
        assertNull(documentFileActionBlock(DocumentFileAction.SHARE, DocumentSourceKind.LOCAL_PATH, DocumentKind.TEXT, false))
        assertNull(documentFileActionBlock(DocumentFileAction.SHARE, DocumentSourceKind.LINUX_PATH, DocumentKind.TEXT, false))
    }

    @Test fun `drafts have no original file to rename move or open elsewhere`() {
        listOf(DocumentFileAction.RENAME, DocumentFileAction.MOVE, DocumentFileAction.SHARE,
            DocumentFileAction.OPEN_WITH, DocumentFileAction.COPY).forEach { action ->
            assertNotNull(action.name, documentFileActionBlock(action, DocumentSourceKind.DRAFT, DocumentKind.TEXT, false))
        }
        assertNull(documentFileActionBlock(DocumentFileAction.SAVE_COPY, DocumentSourceKind.DRAFT, DocumentKind.TEXT, false))
    }

    /** 「暂未实现」和「来源不支持」的后续动作完全不同，不能混成同一句话。 */
    @Test fun `staged actions say they are pending instead of claiming the source is unsupported`() {
        val pending = documentFileActionBlock(DocumentFileAction.OPEN_WITH, DocumentSourceKind.LOCAL_PATH, DocumentKind.TEXT, false)
        assertEquals("将随文件操作抽屉完整版开放", pending)
        assertEquals("打印将在导出 PDF 能力完成后开放",
            documentFileActionBlock(DocumentFileAction.PRINT, DocumentSourceKind.LOCAL_PATH, DocumentKind.DOCX, false))
    }

    @Test fun `find in the drawer follows the same block as the bottom bar`() {
        DocumentKind.entries.forEach { kind ->
            assertEquals(kind.name, documentViewerFindBlock(kind),
                documentFileActionBlock(DocumentFileAction.FIND, DocumentSourceKind.LOCAL_PATH, kind, false))
        }
    }

    @Test fun `information stays reachable while the document is being written`() {
        assertNull(documentFileActionBlock(DocumentFileAction.INFO, DocumentSourceKind.LOCAL_PATH, DocumentKind.DOCX, true))
        assertNotNull(documentFileActionBlock(DocumentFileAction.SAVE_COPY, DocumentSourceKind.LOCAL_PATH, DocumentKind.TEXT, true))
        assertNotNull(documentFileActionBlock(DocumentFileAction.CLOSE, DocumentSourceKind.LOCAL_PATH, DocumentKind.TEXT, true))
    }

    @Test fun `byte label stays readable across magnitudes`() {
        assertEquals("0 字节", documentByteLabel(0))
        assertEquals("512 字节", documentByteLabel(512))
        assertEquals("1 KiB", documentByteLabel(1024))
        assertEquals("2 MiB", documentByteLabel(2L * 1024 * 1024))
    }
}
