package com.kiyori.feature.documents;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class DocumentCopyTargetTest {
    @Test
    public void suggestedCopyRetainsRealExtensionAndDotfileName() {
        assertEquals("note.edited_edited.md", DocumentCopyTarget.suggestedName("note.edited.md"));
        assertEquals(".profile_edited.txt", DocumentCopyTarget.suggestedName(".profile"));
        assertEquals("笔记_edited.txt", DocumentCopyTarget.suggestedName("笔记"));
    }

    @Test
    public void invalidNamesCannotChangeDirectoryOrInjectControlCharacters() {
        for (String name : List.of("", "  ", "\u3000", ".", "..", "../new", "a\\b", "a\0b", "a\u007f", "\ud800")) {
            assertFalse(DocumentCopyTarget.nameError(name) == null);
            assertThrows(IllegalArgumentException.class, () -> DocumentCopyTarget.sibling("/doc/file", name));
        }
    }

    @Test
    public void rootAndNestedSiblingsAreResolvedAgainstSourceOnly() {
        assertEquals("/b", DocumentCopyTarget.sibling("/a", "b"));
        assertEquals("/work/新 😀.md", DocumentCopyTarget.sibling("/work/old.md", "新 😀.md"));
        assertThrows(IllegalArgumentException.class, () -> DocumentCopyTarget.sibling("draft:123", "note.txt"));
        assertThrows(IllegalArgumentException.class, () -> DocumentCopyTarget.sibling("/tmp/original", "original"));
    }

    @Test
    public void sameProviderAndDocumentIdAcrossTreeGrantsCannotOverwriteSource() {
        String source = "content://docs/document/primary%3ADownload%2Fa%2Bb";
        assertFalse(DocumentCopyTarget.permitsExport(source, source));
        assertFalse(DocumentCopyTarget.permitsExport(source, source + "?new=1#fragment"));
        assertFalse(DocumentCopyTarget.permitsExport(source, "content://docs/tree/x/document/primary%3aDownload%2fa+b"));
        assertTrue(DocumentCopyTarget.permitsExport(source, "content://docs/document/primary%3ADownload%2Fa%20b"));
    }

    @Test
    public void differentProviderAndDifferentDocumentsRemainSelectable() {
        String source = "content://docs/document/42";
        assertTrue(DocumentCopyTarget.permitsExport(source, "content://other/document/42"));
        assertTrue(DocumentCopyTarget.permitsExport(source, "content://docs/document/43"));
        assertTrue(DocumentCopyTarget.permitsExport("draft:123", source));
    }

    @Test
    public void invalidPickerTargetsAreRejected() {
        for (String target : List.of("", "/path", "file:///private/x", "content:///x", "content://provider", "content://provider/%")) {
            assertFalse(DocumentCopyTarget.permitsExport("draft:123", target));
        }
    }
}
