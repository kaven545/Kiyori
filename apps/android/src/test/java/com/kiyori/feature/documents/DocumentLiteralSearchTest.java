package com.kiyori.feature.documents;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import org.junit.Test;

public class DocumentLiteralSearchTest {
    private static final Runnable CHECK = () -> {};

    private static DocumentLiteralSearch.Result scan(String query, boolean matchCase, boolean whole,
                                                     int limit, String... chunks) {
        DocumentLiteralSearch.Cursor cursor = new DocumentLiteralSearch(query, matchCase, whole, CHECK)
                .cursor(limit, CHECK);
        for (String chunk : chunks) if (!cursor.feed(chunk)) break;
        return cursor.finish();
    }

    private static List<String> ranges(DocumentLiteralSearch.Result result) {
        List<String> ranges = new ArrayList<>();
        for (DocumentLiteralSearch.Hit hit : result.hits) ranges.add(hit.start + "-" + hit.end);
        return ranges;
    }

    @Test
    public void metacharactersAreLiteralAndDoNotConsumeNewlines() {
        assertEquals(List.of("2-5"), ranges(scan(".*?", true, false, 3, "ab.", "*?\nx")));
    }

    @Test
    public void acceptedMatchesAreNonOverlapping() {
        assertEquals(List.of("0-2", "2-4"), ranges(scan("aa", true, false, 4, "a", "a", "aaa")));
    }

    @Test
    public void prefixFallbackFindsMatchAfterLongNearMiss() {
        String text = "a".repeat(200000) + "b";
        assertEquals(List.of("190000-200001"),
                ranges(scan("a".repeat(10000) + "b", true, false, 10, text)));
    }

    @Test
    public void caseInsensitiveMatchingRetainsSupplementaryOffsets() {
        String upper = new String(Character.toChars(0x10400));
        String lower = new String(Character.toChars(0x10428));
        assertEquals(List.of("2-4"), ranges(scan(upper, false, false, 4, "😀" + lower)));
        assertTrue(scan(upper, true, false, 4, lower).hits.isEmpty());
    }

    @Test
    public void splitsInsideEmojiAndEmptyFeedsDoNotChangeCoordinates() {
        String emoji = "😀";
        assertEquals(List.of("1-5"), ranges(scan("前😀后", false, false, 1,
                "一前", emoji.substring(0, 1), "", emoji.substring(1), "后")));
    }

    @Test
    public void wholeWordChecksPreviousAndFollowingChunks() {
        assertEquals(List.of("5-8"), ranges(scan("cat", false, true, 3, "x", "cat", " C", "AT", " ", "cat", "_")));
    }

    @Test
    public void combiningMarksAndNonBmpLettersCannotCreateWordEdges() {
        assertEquals(List.of("8-9"), ranges(scan("a", false, true, 4, "a\u0301 ", "𐐀a", "  a")));
    }

    @Test
    public void rejectedCandidateCanHaveAnOverlappingValidSuffix() {
        assertEquals(List.of("3-6"), ranges(scan("a a", true, true, 1, "xa a a ")));
    }

    @Test
    public void chapterBoundaryFlushesPendingWordAndForgetsPartialMatch() {
        DocumentLiteralSearch.Cursor cursor = new DocumentLiteralSearch("abc", true, true, CHECK).cursor(5, CHECK);
        cursor.feed("ab");
        cursor.boundary();
        cursor.feed("c abc");
        cursor.boundary();
        cursor.feed("def");
        assertEquals(List.of("4-7"), ranges(cursor.finish()));
    }

    @Test
    public void onlyAnAdditionalQualifyingWordMeansTruncation() {
        assertFalse(scan("x", true, true, 2, "x x x_", " xx").truncated);
        assertTrue(scan("x", true, true, 2, "x x x_", " x").truncated);
        assertEquals(List.of("0-1", "2-3"), ranges(scan("x", true, true, 2, "x x x")));
    }

    @Test
    public void exhaustedCursorSkipsRemainingFiles() {
        DocumentLiteralSearch.Cursor cursor = new DocumentLiteralSearch("x", true, false, CHECK).cursor(1, CHECK);
        assertTrue(cursor.feed("x"));
        assertFalse(cursor.feed("xx"));
        assertFalse(cursor.feed("unused"));
        assertTrue(cursor.finish().truncated);
        assertThrows(IllegalStateException.class, () -> cursor.feed("late"));
    }

    @Test
    public void invalidQueryLimitAndBrokenSurrogatesFailExplicitly() {
        assertThrows(IllegalArgumentException.class, () -> scan("", true, false, 1, "abc"));
        assertThrows(IllegalArgumentException.class, () -> scan("a", true, false, 0, "a"));
        assertThrows(IllegalArgumentException.class, () -> scan("\ud800", false, false, 1, "a"));
        assertThrows(IllegalArgumentException.class, () -> scan("a", false, false, 1, "\udc00"));
        assertThrows(IllegalArgumentException.class, () -> scan("a", false, false, 1, "a\ud800"));
        assertThrows(IllegalArgumentException.class, () -> scan("a", false, false, 1, "\ud800", "x"));
    }

    @Test
    public void cancellationInterruptsLongMissWithoutPublishingResults() {
        int[] checks = {0};
        DocumentLiteralSearch pattern = new DocumentLiteralSearch("needle", false, true, CHECK);
        DocumentLiteralSearch.Cursor cursor = pattern.cursor(10, () -> {
            if (++checks[0] > 3) throw new CancellationException();
        });
        assertThrows(CancellationException.class, () -> cursor.feed("x".repeat(120000)));
        assertEquals(4, checks[0]);
    }

    @Test
    public void independentScansShareOnlyCompiledPattern() {
        DocumentLiteralSearch pattern = new DocumentLiteralSearch("甲乙", true, false, CHECK);
        DocumentLiteralSearch.Cursor first = pattern.cursor(1, CHECK);
        DocumentLiteralSearch.Cursor second = pattern.cursor(1, CHECK);
        first.feed("甲");
        second.feed("乙");
        first.feed("乙");
        assertTrue(second.finish().hits.isEmpty());
        assertEquals(List.of("0-2"), ranges(first.finish()));
    }

    @Test
    public void immutableResultCannotBeChangedByConsumers() {
        DocumentLiteralSearch.Result result = scan("a", true, false, 1, "a");
        assertThrows(UnsupportedOperationException.class, result.hits::clear);
    }

    @Test
    public void randomizedChunkingMatchesSimpleWholeBufferReference() {
        Random random = new Random(20261219L);
        String alphabet = "aAbB_ .,";
        for (int round = 0; round < 5000; round++) {
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < 100; i++) body.append(alphabet.charAt(random.nextInt(alphabet.length())));
            String text = body.toString();
            int at = random.nextInt(90);
            String query = text.substring(at, at + 1 + random.nextInt(8));
            boolean matchCase = random.nextBoolean();
            boolean whole = random.nextBoolean();
            int limit = 1 + random.nextInt(6);
            List<String> expected = new ArrayList<>();
            for (int i = 0; i + query.length() <= text.length();) {
                int end = i + query.length();
                if (text.regionMatches(!matchCase, i, query, 0, query.length()) &&
                        (!whole || (!asciiWord(text, i - 1) && !asciiWord(text, end)))) {
                    expected.add(i + "-" + end);
                    i = end;
                } else i++;
            }
            int a = random.nextInt(50);
            int b = a + random.nextInt(51);
            DocumentLiteralSearch.Result result = scan(query, matchCase, whole, limit,
                    text.substring(0, a), text.substring(a, b), text.substring(b));
            assertEquals(expected.size() > limit, result.truncated);
            assertEquals(expected.subList(0, Math.min(limit, expected.size())), ranges(result));
        }
    }

    private static boolean asciiWord(String text, int i) {
        return i >= 0 && i < text.length() && "aAbB_".indexOf(text.charAt(i)) >= 0;
    }
}
