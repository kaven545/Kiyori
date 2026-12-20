package com.kiyori.runtime.browser.browser;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

public class BookmarkFolderIndexTest {
    private BookmarkFolderIndex.Folder folder(long id, Long parent) {
        return new BookmarkFolderIndex.Folder(id, parent, "folder-" + id, false, id, id);
    }

    private BookmarkFolderIndex index(BookmarkFolderIndex.Folder... folders) {
        return new BookmarkFolderIndex(Arrays.asList(folders));
    }

    @Test
    public void traversesReverseInputInStableSiblingOrder() {
        BookmarkFolderIndex tree = index(folder(5, 3L), folder(3, 1L), folder(4, 2L), folder(2, 1L), folder(1, null));
        assertTrue(tree.isValid());
        List<Long> ids = new ArrayList<>();
        for (BookmarkFolderIndex.Entry item : tree.ordered()) ids.add(item.folder.id);
        assertEquals(Arrays.asList(1L, 2L, 4L, 3L, 5L), ids);
        assertEquals(2, tree.ordered().get(2).depth);
        assertEquals(2, tree.ordered().get(1).subtreeSize());
        assertEquals(5, tree.ordered().get(0).subtreeSize());
    }

    @Test
    public void resolvesOrderTiesByCreationThenIdWithoutOverflow() {
        BookmarkFolderIndex tree = index(
                new BookmarkFolderIndex.Folder(9, null, "late", false, 1, Long.MAX_VALUE),
                new BookmarkFolderIndex.Folder(3, null, "first", false, 1, Long.MIN_VALUE),
                new BookmarkFolderIndex.Folder(4, null, "second", false, 1, Long.MIN_VALUE));
        assertEquals(3L, tree.ordered().get(0).folder.id);
        assertEquals(4L, tree.ordered().get(1).folder.id);
        assertEquals(9L, tree.ordered().get(2).folder.id);
    }

    @Test
    public void malformedGraphsCannotBeCommitted() {
        assertFalse(index(folder(1, 2L), folder(2, 1L)).isValid());
        assertFalse(index(folder(1, null), folder(2, 2L)).isValid());
        assertFalse(index(folder(1, 9L)).isValid());
        assertFalse(index(folder(1, null), folder(1, null)).isValid());
        assertFalse(index(new BookmarkFolderIndex.Folder(1, null, "  ", false, 1, 1)).isValid());
    }

    @Test
    public void cycleNeverEntersBreadcrumbWalk() {
        BookmarkFolderIndex tree = index(folder(1, 2L), folder(2, 1L), folder(3, 2L), folder(4, null));
        assertTrue(tree.ancestorsIncludingSelf(3L).isEmpty());
        assertTrue(tree.descendants(2).isEmpty());
        assertEquals(1, tree.ordered().size());
        assertFalse(tree.canMove(4, null));
    }

    @Test
    public void forbidsSpaceCrossingAndUnknownParents() {
        BookmarkFolderIndex.Folder hidden = new BookmarkFolderIndex.Folder(4, null, "hidden", true, 0, 0);
        BookmarkFolderIndex tree = index(folder(1, null), hidden);
        assertTrue(tree.accepts(4L, true));
        assertTrue(tree.accepts(null, true));
        assertFalse(tree.accepts(4L, false));
        assertFalse(tree.accepts(5L, true));
        assertFalse(tree.canMove(1, 4L));
        assertFalse(tree.canMove(4, 1L));
        assertFalse(tree.canMove(7, null));
        assertFalse(index(hidden, folder(5, 4L)).isValid());
    }

    @Test
    public void subtreeBoundariesRejectSelfAndDescendantsOnly() {
        BookmarkFolderIndex tree = index(folder(1, null), folder(2, 1L), folder(3, 2L), folder(4, 1L));
        assertFalse(tree.canMove(2, 2L));
        assertFalse(tree.canMove(2, 3L));
        assertTrue(tree.canMove(2, 4L));
        assertTrue(tree.canMove(3, 1L));
        assertTrue(tree.canMove(1, null));
        assertEquals(Collections.singleton(3L), tree.descendants(2));
    }

    @Test
    public void countsAggregateExactlyOnceAcrossBranches() {
        BookmarkFolderIndex tree = index(folder(1, null), folder(2, 1L), folder(3, 1L), folder(4, null));
        Map<Long, Integer> counts = tree.counts(Map.of(1L, 2, 2L, 4, 3L, 1, 99L, 9));
        assertEquals(Map.of(1L, 7, 2L, 4, 3L, 1, 4L, 0), counts);
        assertEquals("根目录 › folder-1 › folder-3", tree.compactPath(3, 2));
        assertEquals("… › folder-3", tree.compactPath(3, 1));
        assertTrue(tree.ancestorsIncludingSelf(null).isEmpty());
    }

    @Test
    public void deepInputNeedsNoRecursiveCallStack() {
        List<BookmarkFolderIndex.Folder> rows = new ArrayList<>();
        for (long i = 20000; i > 0; i--) rows.add(folder(i, i == 1 ? null : i - 1));
        BookmarkFolderIndex tree = new BookmarkFolderIndex(rows);
        assertTrue(tree.isValid());
        assertEquals(19999, tree.descendants(1).size());
        assertEquals(20000, tree.ancestorsIncludingSelf(20000L).size());
        assertEquals(Integer.valueOf(1), tree.counts(Map.of(20000L, 1)).get(1L));
        assertFalse(tree.canMove(1, 20000L));
        assertEquals("… › folder-19999 › folder-20000", tree.compactPath(20000, 2));
    }

    @Test
    public void randomForestsAgreeWithParentWalkReference() {
        Random random = new Random(20261219);
        for (int round = 0; round < 100; round++) {
            List<BookmarkFolderIndex.Folder> nodes = new ArrayList<>();
            int[] parents = new int[80];
            for (int i = 1; i < parents.length; i++) {
                parents[i] = random.nextInt(i);
                nodes.add(folder(i, parents[i] == 0 ? null : (long) parents[i]));
            }
            Collections.shuffle(nodes, random);
            BookmarkFolderIndex tree = new BookmarkFolderIndex(nodes);
            assertTrue(tree.isValid());
            for (int root = 1; root < parents.length; root++) {
                int size = 0;
                for (int child = 1; child < parents.length; child++) {
                    int current = child;
                    while (current != 0 && current != root) current = parents[current];
                    if (current == root) size++;
                    assertEquals(current != root, tree.canMove(root, (long) child));
                }
                assertEquals(size - 1, tree.descendants(root).size());
            }
        }
    }
}
