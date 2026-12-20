package com.kiyori.runtime.browser.browser;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class BookmarkMergePlanTest {
    private BookmarkFolderIndex.Folder folder(long id, Long parent, String title) {
        return new BookmarkFolderIndex.Folder(id, parent, title, false, id, id);
    }

    private BookmarkFolderIndex tree(BookmarkFolderIndex.Folder... rows) {
        return new BookmarkFolderIndex(Arrays.asList(rows));
    }

    @Test
    public void duplicateSiblingNamesMatchByOccurrenceAndNeverCollapse() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(folder(11, null, "Docs")), false, 100);
        plan.mapFolders(tree(folder(2, null, "DOCS"), folder(1, null, "docs"), folder(3, 2L, "Child")));
        assertEquals(Long.valueOf(11), plan.destinationOf(1L));
        assertEquals(Long.valueOf(100), plan.destinationOf(2L));
        assertEquals(2, plan.newFolders().size());
        assertEquals(Long.valueOf(100), plan.newFolders().get(1).parentId);
        assertEquals(12L, plan.newFolders().get(0).order);
    }

    @Test
    public void repeatedImportMapsBothIdenticalBranchesToTheSameDestinations() {
        BookmarkFolderIndex source = tree(folder(1, null, "A"), folder(2, null, "A"),
                folder(3, 1L, "B"), folder(4, 2L, "B"));
        BookmarkMergePlan first = new BookmarkMergePlan(tree(), false, 10);
        first.mapFolders(source);
        BookmarkMergePlan second = new BookmarkMergePlan(new BookmarkFolderIndex(first.newFolders()), false, 20);
        second.mapFolders(source);
        assertTrue(second.newFolders().isEmpty());
        for (long id = 1; id <= 4; id++) assertEquals(first.destinationOf(id), second.destinationOf(id));
    }

    @Test
    public void idAllocationSkipsAllSpacesAndBothRecordKinds() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(folder(100, null, "old")), false, 100);
        plan.includeBookmark(101, null, true, "hidden", 90);
        plan.includeBookmark(102, 100L, false, "normal", 91);
        plan.mapFolders(tree(folder(1, null, "new")));
        assertEquals(Long.valueOf(103), plan.destinationOf(1L));
        assertEquals(104L, plan.place(103L, "url").id);
        assertEquals(105L, plan.place(null, "url").id);
    }

    @Test
    public void mergeReusesSameFolderAndUrlOnly() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(folder(1, null, "dir")), false, 100);
        plan.includeBookmark(2, 1L, false, "url", 7);
        plan.includeBookmark(3, null, true, "url", 8);
        plan.mapFolders(tree());
        assertEquals(2L, plan.place(1L, "url").id);
        assertTrue(plan.place(1L, "url").existing);
        assertEquals(7L, plan.place(1L, "url").order);
        assertEquals(8L, plan.place(1L, "next").order);
        assertEquals(0L, plan.place(null, "url").order);
        assertFalse(plan.place(null, "url").existing);
        assertEquals(plan.place(null, "url").id, plan.place(null, "url").id);
    }

    @Test
    public void hiddenImportRemapsEveryLevelAndPreservesPublicSpace() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(folder(8, null, "Work")), true, 10);
        plan.mapFolders(tree(folder(1, null, "Work"), folder(2, 1L, "Child")));
        assertEquals(2, plan.newFolders().size());
        assertTrue(plan.newFolders().get(0).secret);
        assertTrue(plan.newFolders().get(1).secret);
        assertEquals(Long.valueOf(10), plan.newFolders().get(1).parentId);
        assertThrows(IllegalArgumentException.class, () -> plan.place(8L, "url"));
        assertThrows(IllegalArgumentException.class, () -> plan.destinationOf(8L));
    }

    @Test
    public void rejectsInvalidSourceOrDestinationBeforeAddingAnything() {
        BookmarkFolderIndex cycle = tree(folder(1, 2L, "A"), folder(2, 1L, "B"));
        assertThrows(IllegalArgumentException.class, () -> new BookmarkMergePlan(cycle, false, 1));
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(), false, 1);
        assertThrows(IllegalArgumentException.class, () -> plan.mapFolders(cycle));
        assertTrue(plan.newFolders().isEmpty());
    }

    @Test
    public void rejectsAmbiguousStorageIdsAndDanglingBookmarkParents() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(folder(1, null, "A")), false, 1);
        assertThrows(IllegalArgumentException.class, () -> plan.includeBookmark(1, null, false, "a", 0));
        assertThrows(IllegalArgumentException.class, () -> plan.includeBookmark(2, 99L, false, "a", 0));
    }

    @Test
    public void preventsChangingInputsDuringPlacement() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(), false, 0);
        assertThrows(IllegalStateException.class, () -> plan.place(null, "url"));
        plan.mapFolders(tree());
        assertThrows(IllegalStateException.class, () -> plan.mapFolders(tree()));
        assertThrows(IllegalStateException.class, () -> plan.includeBookmark(9, null, false, "url", 0));
        assertThrows(UnsupportedOperationException.class, () -> plan.newFolders().clear());
    }

    @Test
    public void failsInsteadOfWrappingIdsOrOrder() {
        BookmarkMergePlan full = new BookmarkMergePlan(tree(folder(Long.MAX_VALUE, null, "old")), false, 1);
        assertThrows(IllegalArgumentException.class, () -> full.mapFolders(tree(folder(2, null, "new"))));
        BookmarkMergePlan ids = new BookmarkMergePlan(tree(), false, Long.MAX_VALUE);
        ids.mapFolders(tree());
        assertEquals(Long.MAX_VALUE, ids.place(null, "a").id);
        assertThrows(IllegalArgumentException.class, () -> ids.place(null, "b"));
    }

    @Test
    public void restoresDistinctSameUrlRecordsByOccurrence() {
        BookmarkMergePlan plan = new BookmarkMergePlan(tree(), false, 10);
        plan.includeBookmark(2, null, false, "a", 1);
        plan.includeBookmark(4, null, false, "a", 3);
        plan.mapFolders(tree());
        assertEquals(2L, plan.place(null, "a", 0).id);
        assertEquals(4L, plan.place(null, "a", 1).id);
        assertEquals(10L, plan.place(null, "a", 2).id);
        assertEquals(4L, plan.place(null, "a", 2).order);
        assertEquals(2L, plan.place(null, "a").id);
        assertThrows(IllegalArgumentException.class, () -> plan.place(null, "a", 4));
    }

    @Test
    public void supportsWideImportsWithSharedTitlesAndOverlappingIds() {
        List<BookmarkFolderIndex.Folder> rows = new ArrayList<>();
        for (int i = 1; i <= 5000; i++) rows.add(folder(i, null, "same"));
        BookmarkMergePlan plan = new BookmarkMergePlan(new BookmarkFolderIndex(rows), false, 1);
        Collections.reverse(rows);
        plan.mapFolders(new BookmarkFolderIndex(rows));
        for (long i = 1; i <= 5000; i++) {
            assertEquals(Long.valueOf(i), plan.destinationOf(i));
            assertEquals(5000 + i, plan.place(i, "url").id);
        }
        assertTrue(plan.newFolders().isEmpty());
    }
}
