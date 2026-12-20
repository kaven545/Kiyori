package com.kiyori.feature.documents;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import org.junit.Test;

public class DocumentEditBatchTest {
    private static final Runnable CHECK = () -> {};

    private static DocumentLiteralSearch.Hit hit(long start, long end) {
        return new DocumentLiteralSearch.Hit(start, end);
    }

    private static DocumentEditBatch plan(String source, String replacement, DocumentLiteralSearch.Hit... hits) {
        return DocumentEditBatch.plan(source, List.of(hits), replacement, Long.MAX_VALUE, 4194304L, CHECK);
    }

    @Test
    public void sparseChangesAcrossFiveMillionCharactersCostOnlyTheEdits() {
        String gap = ".".repeat(5000000);
        String before = "a" + gap + "a";
        DocumentEditBatch edits = plan(before, "中国", hit(0, 1), hit(5000001, 5000002));
        assertEquals(6L, edits.weight());
        assertEquals(2, edits.count());
        String after = edits.apply(before, false, CHECK);
        assertEquals("中国" + gap + "中国", after);
        assertEquals(before, edits.apply(after, true, CHECK));
    }

    @Test
    public void adjacentDeletionIsReversibleWithIdenticalDestinationOffsets() {
        DocumentEditBatch batch = plan("甲乙丙丁", "", hit(0, 1), hit(1, 3), hit(3, 4));
        assertEquals("", batch.apply("甲乙丙丁", false, CHECK));
        assertEquals("甲乙丙丁", batch.apply("", true, CHECK));
    }

    @Test
    public void insertAtBothEndsDoesNotMoveSecondSourcePosition() {
        DocumentEditBatch batch = plan("😀", "x", hit(0, 0), hit(2, 2));
        assertEquals("x😀x", batch.apply("😀", false, CHECK));
        assertEquals("😀", batch.apply("x😀x", true, CHECK));
    }

    @Test
    public void equalSegmentsAreSkippedWhenReportingChangedCount() {
        DocumentEditBatch batch = plan("ABCabc", "abc", hit(0, 3), hit(3, 6));
        assertEquals(1, batch.count());
        assertEquals("abcabc", batch.apply("ABCabc", false, CHECK));
        assertEquals("ABCabc", batch.apply("abcabc", true, CHECK));
    }

    @Test
    public void noChangeUsesOriginalReference() {
        String text = "原文";
        assertTrue(text == plan(text, text, hit(0, 2)).apply(text, false, CHECK));
        assertEquals(0L, DocumentEditBatch.between(text, text).weight());
    }

    @Test
    public void rejectsRangesOutsideOriginalOrOutOfOrder() {
        for (DocumentLiteralSearch.Hit invalid : List.of(hit(-1, 0), hit(2, 1), hit(0, 100), hit(1, Long.MAX_VALUE))) {
            assertThrows(IllegalArgumentException.class, () -> plan("abc", "x", invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> plan("abc", "x", hit(0, 2), hit(1, 3)));
        assertThrows(IllegalArgumentException.class, () -> plan("abc", "x", hit(1, 2), hit(0, 1)));
    }

    @Test
    public void rejectsHalfAnEmojiAndInvalidReplacement() {
        assertThrows(IllegalArgumentException.class, () -> plan("😀", "x", hit(0, 1)));
        assertThrows(IllegalArgumentException.class, () -> plan("😀", "x", hit(1, 2)));
        assertThrows(IllegalArgumentException.class, () -> plan("a", "\ud800", hit(0, 1)));
        assertThrows(IllegalArgumentException.class, () -> plan("a", "\0", hit(0, 1)));
    }

    @Test
    public void checksExactEncodedSizeBeforeAllocatingRepeatedReplacement() {
        List<DocumentLiteralSearch.Hit> hits = List.of(hit(0, 1), hit(1, 2));
        DocumentEditBatch batch = DocumentEditBatch.plan("ab", hits, "😀", 8, 6, CHECK);
        assertEquals("😀😀", batch.apply("ab", false, CHECK));
        assertThrows(IllegalArgumentException.class, () -> DocumentEditBatch.plan("ab", hits, "😀", 7, 6, CHECK));
        assertThrows(IllegalArgumentException.class, () -> DocumentEditBatch.plan("ab", hits, "😀", 8, 5, CHECK));
    }

    @Test
    public void hugeExpansionStopsBeforeConstructingOutput() {
        String source = "x".repeat(5000);
        DocumentLiteralSearch.Cursor cursor = new DocumentLiteralSearch("x", true, false, CHECK).cursor(5000, CHECK);
        cursor.feed(source);
        List<DocumentLiteralSearch.Hit> hits = cursor.finish().hits;
        String value = "z".repeat(1000000);
        assertThrows(IllegalArgumentException.class, () ->
                DocumentEditBatch.plan(source, hits, value, Long.MAX_VALUE, 4194304L, CHECK));
        assertThrows(IllegalArgumentException.class, () ->
                DocumentEditBatch.plan(source, hits, value, Long.MAX_VALUE, Long.MAX_VALUE, CHECK));
    }

    @Test
    public void rejectsStaleTextInEitherDirection() {
        DocumentEditBatch batch = plan("abc", "x", hit(1, 2));
        assertThrows(IllegalArgumentException.class, () -> batch.apply("adc", false, CHECK));
        assertThrows(IllegalArgumentException.class, () -> batch.apply("azc", true, CHECK));
        assertThrows(IllegalArgumentException.class, () -> batch.apply("abc!", false, CHECK));
    }

    @Test
    public void diffKeepsSharedHighAndSharedLowSurrogatesTogether() {
        for (String value : List.of("😃", new String(Character.toChars(0x1fa00)))) {
            DocumentEditBatch batch = DocumentEditBatch.between("a😀z", "a" + value + "z");
            assertEquals(4L, batch.weight());
            assertEquals("a😀z", batch.apply("a" + value + "z", true, CHECK));
        }
    }

    @Test
    public void cancellationCheckedDuringUnchangedSpans() {
        String text = "a".repeat(300000);
        DocumentEditBatch batch = plan(text, "z", hit(1, 2));
        int[] checks = {0};
        assertThrows(CancellationException.class, () -> batch.apply(text, false, () -> {
            if (++checks[0] == 4) throw new CancellationException();
        }));
    }

    @Test
    public void randomLiteralReplacementsRoundTripWithoutShiftingOffsets() {
        Random random = new Random(46119L);
        String[] choices = {"x", "甲", "😀", "\r\n", " ", "xx", "A"};
        for (int i = 0; i < 3000; i++) {
            StringBuilder buffer = new StringBuilder();
            for (int j = 0; j < 45; j++) buffer.append(choices[random.nextInt(choices.length)]);
            String text = buffer.toString();
            String query = choices[random.nextInt(choices.length)];
            String replacement = random.nextBoolean() ? "" : choices[random.nextInt(choices.length)];
            DocumentLiteralSearch.Cursor cursor = new DocumentLiteralSearch(query, true, false, CHECK).cursor(100, CHECK);
            cursor.feed(text);
            DocumentEditBatch batch = DocumentEditBatch.plan(text, cursor.finish().hits, replacement, 500, 500, CHECK);
            String expected = text.replace(query, replacement);
            assertEquals(expected, batch.apply(text, false, CHECK));
            assertEquals(text, batch.apply(expected, true, CHECK));
            assertEquals((long) expected.getBytes(StandardCharsets.UTF_8).length, DocumentTextRules.utf8Length(expected));
        }
    }

    @Test
    public void mixedLineEndingsAndFinalEmptyLineHavePreciseOffsets() {
        String text = "A\rB\r\n😀\n";
        assertEquals(0, DocumentTextRules.lineOffset(text, 1));
        assertEquals(2, DocumentTextRules.lineOffset(text, 2));
        assertEquals(5, DocumentTextRules.lineOffset(text, 3));
        assertEquals(8, DocumentTextRules.lineOffset(text, 4));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextRules.lineOffset(text, 5));
        assertThrows(IllegalArgumentException.class, () -> DocumentTextRules.lineOffset(text, 0));
    }

    @Test
    public void snippetNeverStartsOrEndsInsideSurrogatePair() {
        String text = "😀cat😀";
        assertEquals(0, DocumentTextRules.snippetStart(text, 2, 1));
        assertEquals(7, DocumentTextRules.snippetEnd(text, 5, 1));
        assertEquals(7, DocumentTextRules.snippetEnd(text, 5, Integer.MAX_VALUE));
    }
}
