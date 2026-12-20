package com.kiyori.runtime.player;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public class PlayerHlsResourcesTest {
    private static final String PREFIX = "local/";

    private String[] rewrite(PlayerHlsResources<String> index, String input) {
        String output = index.rewrite("#EXTM3U\n" + input, PREFIX, ref -> ref);
        return output.substring("#EXTM3U\n".length()).replace(PREFIX, "").split("\n");
    }

    @Test
    public void firstAndLastSegmentsOfLongManifestStayAvailable() {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(String::length);
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < 6000; i++) input.append(i).append(".ts\n");
        String[] ids = rewrite(index, input.toString());
        assertEquals(6000, ids.length);
        for (int i = 0; i < ids.length; i++) assertEquals(i + ".ts", index.lookup(ids[i]));
    }

    @Test
    public void overlappingRefreshPreservesIdsAndOnlyEvictsOldEntries() {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(3, 100, String::length);
        String[] before = rewrite(index, "a\nb\nc");
        assertEquals("a", index.lookup(before[0]));
        String[] after = rewrite(index, "c\nd\nc");
        assertEquals(before[2], after[0]);
        assertEquals(after[0], after[2]);
        assertEquals("d", index.lookup(after[1]));
        assertNull(index.lookup(before[1]));
        assertEquals("a", index.lookup(before[0]));
    }

    @Test
    public void failedBatchDoesNotPartiallyEvictOrTouchLiveEntries() {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(2, 10, String::length);
        String[] before = rewrite(index, "a\nb");
        assertThrows(IllegalArgumentException.class, () -> rewrite(index, "a\nc\nd"));
        assertThrows(IllegalArgumentException.class, () -> rewrite(index, "a\n0123456789"));
        assertThrows(IllegalArgumentException.class, () -> rewrite(index, "a\n#EXT-X-MAP:URI=\"x\",URI=\"y\""));
        rewrite(index, "c");
        assertNull(index.lookup(before[0]));
        assertEquals("b", index.lookup(before[1]));
    }

    @Test
    public void overlappingBatchesRespectTotalUrlBudget() {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(10, 6, String::length);
        String[] first = rewrite(index, "aaaa\nbb");
        for (int i = 0; i < 20; i++) {
            String[] next = rewrite(index, "bb\ncccc");
            assertEquals(first[1], next[0]);
            assertEquals("cccc", index.lookup(next[1]));
        }
        assertNull(index.lookup(first[0]));
    }

    @Test
    public void sameUrlWithDifferentRequestIdentityNeverReusesTheId() {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(String::length);
        String a = index.rewrite("s.ts", "", ref -> "first/" + ref);
        String b = index.rewrite("s.ts", "", ref -> "second/" + ref);
        assertFalse(a.equals(b));
        assertEquals("first/s.ts", index.lookup(a));
        assertEquals("second/s.ts", index.lookup(b));
    }

    @Test
    public void inlineDataIsNotRegisteredAndKeyUsesSameEntryAsMedia() {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(1, 8, String::length);
        String raw = "#EXTM3U\n#EXT-X-MAP:URI=\"data:text/plain,init\"\n#EXT-X-KEY:METHOD=AES-128,URI=\"same\"\nsame";
        String output = index.rewrite(raw, PREFIX, ref -> ref);
        String media = output.substring(output.lastIndexOf('\n') + 1);
        assertTrue(output.contains("URI=\"data:text/plain,init\""));
        assertTrue(output.contains("URI=\"" + media + "\""));
        assertEquals("same", index.lookup(media.substring(PREFIX.length())));
    }

    @Test
    public void lookupAndCloseCanFinishDuringRefreshAndClosePreventsCommit() throws Exception {
        PlayerHlsResources<String> index = new PlayerHlsResources<>(String::length);
        String id = rewrite(index, "old")[0];
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> writer = executor.submit(() -> index.rewrite("new", PREFIX, ref -> {
                started.countDown();
                try {
                    assertTrue(resume.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
                return ref;
            }));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            executor.submit(() -> {
                assertEquals("old", index.lookup(id));
                index.close();
                index.close();
            }).get(3, TimeUnit.SECONDS);
            resume.countDown();
            ExecutionException error = assertThrows(ExecutionException.class, () -> writer.get(3, TimeUnit.SECONDS));
            assertTrue(error.getCause() instanceof IllegalStateException);
            assertNull(index.lookup(id));
            assertThrows(IllegalStateException.class, () -> rewrite(index, "later"));
        } finally {
            resume.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void localNormalizationUsesOriginalBaseAndOnlyDecodesFilePaths() {
        String raw = "#EXTM3U\n#EXT-X-MAP:URI=\"../init%20file.mp4\"\nseg%23one.ts\n"
                + "https://cdn.example/seg%2Fone.ts?v=a%3D";
        String base = "file:/tmp/%E8%A7%86%E9%A2%91/vod/index.m3u8";
        String decoded = PlayerHlsLocalReference.normalize(raw, base, true);
        assertTrue(decoded.contains("URI=\"/tmp/视频/init file.mp4\""));
        assertTrue(decoded.contains("\n/tmp/视频/vod/seg#one.ts\n"));
        assertTrue(decoded.endsWith("https://cdn.example/seg%2Fone.ts?v=a%3D"));
        String encoded = PlayerHlsLocalReference.normalize(raw, base, false);
        assertEquals(encoded, PlayerHlsLocalReference.normalize(encoded, base, false));
    }

    @Test
    public void localReferencesCannotExpandToAdditionalLinesOrAttributes() {
        for (String bad : Arrays.asList("file:/a%0Anew", "file:/a%0Db", "file:/a%22b", "file:/a%00b",
                "file://remote/a", "file:/a?b", "file:/a#b", "file:/bad%")) {
            assertThrows(IllegalArgumentException.class, () -> PlayerHlsLocalReference.normalize(bad, null, true));
        }
    }
}
