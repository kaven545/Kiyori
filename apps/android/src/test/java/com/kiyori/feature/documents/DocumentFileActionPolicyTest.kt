package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentFileActionPolicyTest {
    @Test fun `source location only exposes real parent paths and has source specific admission`() {
        assertEquals("/storage", documentSourceParent("/storage/note.docx"))
        assertEquals("/", documentSourceParent("/note.docx"))
        assertEquals("/home/user", documentSourceParent("/home/user/note.docx"))
        assertNull(documentSourceParent("content://provider/document/1"))
        assertNull(documentSourceParent("draft:note"))
        assertNull(documentSourceParent("/content://provider/document/1"))
        for (source in listOf(DocumentSourceKind.LOCAL_PATH, DocumentSourceKind.LINUX_PATH)) {
            assertNull(documentFileActionBlock(DocumentFileAction.LOCATION, source, DocumentKind.DOCX, false))
            assertNotNull(documentFileActionBlock(DocumentFileAction.LOCATION, source, DocumentKind.DOCX, true))
        }
        assertTrue(documentFileActionBlock(DocumentFileAction.LOCATION, DocumentSourceKind.GRANTED_URI, DocumentKind.DOCX, false)!!.contains("外部授权"))
        assertTrue(documentFileActionBlock(DocumentFileAction.LOCATION, DocumentSourceKind.DRAFT, DocumentKind.TEXT, false)!!.contains("草稿"))
    }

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
    @Test fun `granted uri blocks share rename move copy and open with a source specific reason`() {
        listOf(DocumentFileAction.SHARE, DocumentFileAction.RENAME, DocumentFileAction.MOVE,
            DocumentFileAction.COPY, DocumentFileAction.OPEN_WITH).forEach { action ->
            val reason = documentFileActionBlock(action, DocumentSourceKind.GRANTED_URI, DocumentKind.DOCX, false)
            assertNotNull(action.name, reason)
            assertTrue(action.name, reason!!.contains("外部授权"))
        }
        assertNull(documentFileActionBlock(DocumentFileAction.SHARE, DocumentSourceKind.LOCAL_PATH, DocumentKind.TEXT, false))
        assertNull(documentFileActionBlock(DocumentFileAction.SHARE, DocumentSourceKind.LINUX_PATH, DocumentKind.TEXT, false))
        assertNull(documentFileActionBlock(DocumentFileAction.PRINT, DocumentSourceKind.GRANTED_URI, DocumentKind.DOCX, false))
    }

    @Test fun `drafts have no original file to rename move or open elsewhere`() {
        listOf(DocumentFileAction.RENAME, DocumentFileAction.MOVE, DocumentFileAction.SHARE,
            DocumentFileAction.OPEN_WITH, DocumentFileAction.COPY).forEach { action ->
            assertNotNull(action.name, documentFileActionBlock(action, DocumentSourceKind.DRAFT, DocumentKind.TEXT, false))
        }
        assertNull(documentFileActionBlock(DocumentFileAction.SAVE_COPY, DocumentSourceKind.DRAFT, DocumentKind.TEXT, false))
    }

    @Test fun `local and linux files enable open with rename move copy and print`() {
        listOf(DocumentSourceKind.LOCAL_PATH, DocumentSourceKind.LINUX_PATH).forEach { source ->
            listOf(DocumentFileAction.OPEN_WITH, DocumentFileAction.RENAME, DocumentFileAction.MOVE,
                DocumentFileAction.COPY, DocumentFileAction.PRINT).forEach { action ->
                assertNull("$source/$action", documentFileActionBlock(action, source, DocumentKind.DOCX, false))
            }
        }
        assertNotNull(documentFileActionBlock(DocumentFileAction.PRINT, DocumentSourceKind.LOCAL_PATH, DocumentKind.EPUB, false))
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
