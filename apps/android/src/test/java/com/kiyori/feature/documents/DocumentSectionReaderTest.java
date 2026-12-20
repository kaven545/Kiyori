package com.kiyori.feature.documents;

import static org.junit.Assert.*;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.Test;

public class DocumentSectionReaderTest {
    private static final Runnable CHECK = () -> {};

    private static DocumentLiteralSearch.Cursor cursor(String word, int limit) {
        return new DocumentLiteralSearch(word, true, false, CHECK).cursor(limit, CHECK);
    }

    @Test
    public void emptyAndImageSectionsAtTheSameOffsetAreSkipped() {
        DocumentSectionMap map = new DocumentSectionMap(new int[]{0, 0, 2, 0, 3, 0});
        assertEquals(2, map.locate(0).section);
        assertEquals(4, map.locate(2).section);
        assertEquals(2, map.locate(4).offset);
        assertThrows(IllegalArgumentException.class, () -> map.locate(map.length()));
    }

    @Test
    public void longOffsetsRemainAccuratePastTwoBillionUnits() {
        DocumentSectionMap map = new DocumentSectionMap(new int[]{Integer.MAX_VALUE, 12, Integer.MAX_VALUE});
        assertEquals(4294967306L, map.length());
        assertEquals(1, map.locate(2147483658L).section);
        assertEquals(0, map.locate(2147483659L).offset);
        assertEquals(2, map.locate(map.length() - 1).section);
    }

    @Test
    public void invalidLengthsAndPositionsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new DocumentSectionMap(new int[]{3, -1}));
        assertThrows(IllegalArgumentException.class, () -> new DocumentSectionMap(new int[0]).locate(0));
        assertThrows(IllegalArgumentException.class, () -> new DocumentSectionMap(new int[]{3}).locate(-1));
    }

    @Test
    public void clipsHitsAcrossAnyNumberOfFragments() {
        DocumentSectionMap map = new DocumentSectionMap(new int[]{2, 0, 1, 3, 2});
        List<DocumentLiteralSearch.Hit> hits = List.of(
                new DocumentLiteralSearch.Hit(1, 5), new DocumentLiteralSearch.Hit(5, 6));
        assertEquals(1L, map.clip(hits, 0).get(0).start);
        assertTrue(map.clip(hits, 1).isEmpty());
        assertEquals(1L, map.clip(hits, 2).get(0).end);
        assertEquals(2, map.clip(hits, 3).size());
        assertEquals(2L, map.clip(hits, 3).get(1).start);
        assertTrue(map.clip(hits, 4).isEmpty());
    }

    @Test
    public void reusedHandleSupportsBackwardSeeksAndDifferentFiles() throws Exception {
        Path a = Files.createTempFile("workbench-a", ".reading");
        Path b = Files.createTempFile("workbench-b", ".reading");
        try (DocumentSectionReader input = new DocumentSectionReader(CHECK)) {
            Files.write(a, "甲乙丙丁".getBytes(StandardCharsets.UTF_16BE));
            Files.write(b, "abcd".getBytes(StandardCharsets.UTF_16BE));
            assertEquals("丙丁", input.read(a.toFile(), 4, 2));
            assertEquals("甲", input.read(a.toFile(), 0, 1));
            assertEquals("bc", input.read(b.toFile(), 2, 2));
            assertEquals("", input.read(b.toFile(), 8, 0));
        } finally {
            Files.deleteIfExists(a);
            Files.deleteIfExists(b);
        }
    }

    @Test
    public void matchesInsideAndAcrossStoredBlocksEvenIfEmojiIsSplit() throws Exception {
        Path path = Files.createTempFile("workbench", ".reading");
        try (DocumentSectionReader input = new DocumentSectionReader(CHECK)) {
            String text = "x".repeat(8191) + "😀目标" + "词";
            Files.write(path, text.getBytes(StandardCharsets.UTF_16BE));
            DocumentLiteralSearch.Cursor cursor = cursor("😀目标词", 10);
            assertTrue(input.search(path.toFile(), 0, text.length() - 1, cursor));
            assertTrue(input.search(path.toFile(), (text.length() - 1) * 2L, 1, cursor));
            DocumentLiteralSearch.Hit match = cursor.finish().hits.get(0);
            assertEquals(8191L, match.start);
            assertEquals((long) text.length(), match.end);
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test
    public void malformedStoreAndTruncationDoNotYieldInventedText() throws Exception {
        Path path = Files.createTempFile("workbench", ".reading");
        try (DocumentSectionReader input = new DocumentSectionReader(CHECK)) {
            Files.write(path, new byte[]{(byte) 0xd8, 0});
            assertThrows(CharacterCodingException.class, () -> input.read(path.toFile(), 0, 1));
            assertThrows(EOFException.class, () -> input.search(path.toFile(), 0, Integer.MAX_VALUE, cursor("x", 1)));
            assertThrows(IOException.class, () -> input.read(path.toFile(), 1, 1));
            assertThrows(IOException.class, () -> input.read(path.toFile(), 0, -1));
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test
    public void cancellationStopsReadingBeforeFurtherBlocks() throws Exception {
        Path path = Files.createTempFile("workbench", ".reading");
        int[] checks = {0};
        try (DocumentSectionReader input = new DocumentSectionReader(() -> {
            if (++checks[0] == 3) throw new CancellationException();
        })) {
            Files.write(path, "abc".repeat(16000).getBytes(StandardCharsets.UTF_16BE));
            assertThrows(CancellationException.class, () -> input.search(path.toFile(), 0, 48000, cursor("z", 1)));
            assertEquals(3, checks[0]);
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test
    public void truncationDoesNotReadUnneededLaterBlocks() throws Exception {
        Path path = Files.createTempFile("workbench", ".reading");
        try (DocumentSectionReader input = new DocumentSectionReader(CHECK)) {
            Files.write(path, "abc".repeat(16000).getBytes(StandardCharsets.UTF_16BE));
            DocumentLiteralSearch.Cursor cursor = cursor("a", 1);
            assertFalse(input.search(path.toFile(), 0, 48000, cursor));
            assertTrue(cursor.finish().truncated);
        } finally {
            Files.deleteIfExists(path);
        }
    }
}
