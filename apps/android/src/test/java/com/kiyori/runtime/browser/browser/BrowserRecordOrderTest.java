package com.kiyori.runtime.browser.browser;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class BrowserRecordOrderTest {
    @Test
    public void orderMapsPreciselyToTheRequestedPermutation() {
        List<Long> before = List.of(1L, 2L, 3L);
        Map<Long, Long> positions = BrowserRecordOrder.permutation(before, List.of(3L, 1L, 2L));
        assertEquals(Map.of(1L, 1L, 2L, 2L, 3L, 0L), positions);
        assertEquals(List.of(1L, 2L, 3L), before);
        assertTrue(BrowserRecordOrder.permutation(Collections.emptyList(), Collections.emptyList()).isEmpty());
    }

    @Test
    public void rejectsStalePartialAndDuplicateDragInputs() {
        List<Long> current = List.of(1L, 2L);
        for (List<Long> invalid : List.of(List.of(1L), List.of(2L, 2L), List.of(1L, 3L),
                List.of(1L, 2L, 3L), Arrays.asList(1L, null))) {
            assertThrows(IllegalStateException.class, () -> BrowserRecordOrder.permutation(current, invalid));
        }
        assertThrows(IllegalStateException.class, () -> BrowserRecordOrder.permutation(List.of(1L, 1L), current));
    }

    @Test
    public void millisecondCollisionSkipsEveryOccupiedId() {
        assertEquals(13L, BrowserRecordOrder.unusedId(10, Set.of(10L, 11L, 12L, 14L)));
        assertEquals(9L, BrowserRecordOrder.unusedId(9, Set.of(10L, 11L)));
        assertThrows(IllegalArgumentException.class,
                () -> BrowserRecordOrder.unusedId(Long.MAX_VALUE, Set.of(Long.MAX_VALUE)));
    }

    @Test
    public void sameMillisecondRevisitCannotReusePendingDeletionKey() {
        assertEquals(100L, BrowserRecordOrder.visitTime(100, null));
        assertEquals(101L, BrowserRecordOrder.visitTime(100, 100L));
        assertEquals(102L, BrowserRecordOrder.visitTime(100, 101L));
        assertEquals(110L, BrowserRecordOrder.visitTime(110, 101L));
        assertEquals(100L, BrowserRecordOrder.visitTime(100, Long.MAX_VALUE));
    }

    @Test
    public void arithmeticCannotWrapOrderOrCutoffTime() {
        assertEquals(0L, BrowserRecordOrder.appendAfter(-1));
        assertThrows(IllegalArgumentException.class, () -> BrowserRecordOrder.appendAfter(Long.MAX_VALUE));
        assertEquals(100L, BrowserRecordOrder.cutoff(120, 20));
        assertEquals(Long.MIN_VALUE, BrowserRecordOrder.cutoff(Long.MIN_VALUE + 1, 2));
        assertThrows(IllegalArgumentException.class, () -> BrowserRecordOrder.cutoff(0, -1));
    }

    @Test
    public void preservesHashRoutesOnlyForBookmarks() {
        String input = " HTTPS://EXAMPLE.COM:443/book?a=1%2B2&x=3#/chapter/4 ";
        assertEquals("https://example.com/book?a=1%2B2&x=3#/chapter/4", BookmarkAddress.normalize(input, true));
        assertEquals("https://example.com/book?a=1%2B2&x=3", BookmarkAddress.normalize(input, false));
        assertEquals("http://example.com/", BookmarkAddress.normalize("http://EXAMPLE.COM:80", true));
        assertEquals("https://example.com/?#", BookmarkAddress.normalize("https://example.com?#", true));
    }

    @Test
    public void acceptsInternationalHostsAndPreservesRawPaths() {
        String value = "https://例子.测试:8443/中文/%2F?a=%2B#章";
        String normalized = BookmarkAddress.normalize(value, true);
        assertEquals("https://xn--fsqu00a.xn--0zwm56d:8443/中文/%2F?a=%2B#章", normalized);
        assertEquals(normalized, BookmarkAddress.normalize(normalized, true));
    }

    @Test
    public void keepsIpv6BracketsAndExplicitPorts() {
        assertEquals("http://[::1]:8080/", BookmarkAddress.normalize("http://[::1]:8080", true));
        assertEquals("https://[2001:db8::1]/", BookmarkAddress.normalize("https://[2001:DB8::1]:443", true));
    }

    @Test
    public void rejectsInvalidPortsMissingHostsCredentialsAndNonWebSchemes() {
        for (String bad : Arrays.asList("", "file:///a", "data:,text", "https:///a", "https://name@host",
                "https://name:pass@host/a", "https://example.com:", "https://example.com:-1",
                "http://example.com:65536", "https://host:0", "https://bad host/", "https://a/%",
                "https://a:bad", "https://a/\nnext", "http:example.com")) {
            assertNull(BookmarkAddress.normalize(bad, true));
        }
    }
}
