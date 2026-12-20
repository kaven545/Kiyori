package com.kiyori.runtime.browser.browser;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class BrowserHlsPlanTest {
    private static final String BASE = "https://media.example/vod/index.m3u8?old=1#view";
    private static final String DIRECTORY = "file:/tmp/%E8%A7%86%20%E9%A2%91.files/";

    private BrowserHlsPlan compile(String lines) {
        return BrowserHlsPlan.compile("#EXTM3U\n" + lines, BASE, DIRECTORY, 10);
    }

    @Test
    public void queryOnlyAndEncodedSignedUrisKeepTheOriginalPath() {
        assertEquals("https://media.example/vod/index.m3u8?a=1%2B2&a=3", BrowserHlsPlan.resolve(BASE, "?a=1%2B2&a=3"));
        assertEquals("https://cdn.example/a%2Fb.ts?c=x%3D", BrowserHlsPlan.resolve(BASE, "//cdn.example/a%2Fb.ts?c=x%3D"));
        assertEquals("https://media.example/s.ts", BrowserHlsPlan.resolve(BASE, "../s.ts"));
    }

    @Test
    public void distinctSignedResourcesRemainDistinct() {
        BrowserHlsPlan plan = compile("s.ts?v=1\ns.ts?v=2\n./s.ts?v=1");
        assertEquals(2, plan.resources.size());
        assertEquals("segment_0.ts", plan.resources.get(0).name);
        assertEquals("segment_1.ts", plan.resources.get(1).name);
        assertEquals(plan.resources.get(0).localUri, plan.text.split("\n")[3]);
        assertFalse(plan.text.contains("?v="));
    }

    @Test
    public void checksMaximumEndAcrossMapPartAndMediaWithSeparateCursors() {
        BrowserHlsPlan plan = compile("#EXT-X-MAP:URI=\"a.mp4\",BYTERANGE=\"8@8\"\n"
                + "#EXT-X-PART:DURATION=1,URI=\"a.mp4\",BYTERANGE=\"2@0\"\n"
                + "#EXT-X-BYTERANGE:4@0\na.mp4\n#EXT-X-BYTERANGE:4\na.mp4\n"
                + "#EXT-X-MAP:URI=\"a.mp4\",BYTERANGE=\"3\"\n#EXT-X-PART:DURATION=1,URI=\"a.mp4\",BYTERANGE=\"1\"");
        assertEquals(1, plan.resources.size());
        assertEquals(19L, plan.resources.get(0).minimumBytes());
        assertTrue(plan.text.contains("file:///tmp/%E8%A7%86%20%E9%A2%91.files/resource_0.mp4"));
    }

    @Test
    public void noImplicitOffsetsFromAnotherResourceOrTagKind() {
        for (String bad : Arrays.asList("#EXT-X-MAP:URI=\"a\",BYTERANGE=\"4@0\"\n#EXT-X-BYTERANGE:4\na",
                "#EXT-X-BYTERANGE:4@0\na\n#EXT-X-BYTERANGE:4\nb",
                "#EXT-X-PART:DURATION=1,URI=\"a\",BYTERANGE=\"5\"",
                "#EXT-X-BYTERANGE:2@1\n#EXT-X-BYTERANGE:4@1\na")) {
            assertThrows(IllegalArgumentException.class, () -> compile(bad));
        }
    }

    @Test
    public void removesRefreshHintsWithoutSavingUndownloadedResources() {
        BrowserHlsPlan plan = compile("#EXT-X-SERVER-CONTROL:CAN-BLOCK-RELOAD=YES\n"
                + "#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"next\"\n#EXT-X-RENDITION-REPORT:URI=\"other\"\na.ts");
        assertEquals("#EXTM3U\n" + plan.resources.get(0).localUri, plan.text);
        assertEquals(1L, plan.resources.get(0).minimumBytes());
    }

    @Test
    public void rejectsIncompleteOrUnsupportedPackagesBeforeWriting() {
        for (String bad : Arrays.asList("", "#EXT-X-KEY:METHOD=AES-128,URI=\"key\"",
                "#EXT-X-MAP:URI=\"init\"", "#EXTINF:1,\n#EXTINF:2,\na", "a\n#EXTINF:1,",
                "a\n#EXT-X-BYTERANGE:2@1", "#EXT-X-SKIP:SKIPPED-SEGMENTS=2\na",
                "#EXT-X-STREAM-INF:BANDWIDTH=1\nb", "#EXT-X-KEY:METHOD=NONE,URI=\"key\"\na",
                "#EXT-X-KEY:METHOD=AES-128,X-URI=\"wrong\"\na", "file:///sdcard/a.ts", "data:,a")) {
            assertThrows(IllegalArgumentException.class, () -> compile(bad));
        }
    }

    @Test
    public void limitsCountUniqueRequestsAndRejectsRemotePackageDirectory() {
        assertEquals(1, BrowserHlsPlan.compile("#EXTM3U\na\na", BASE, DIRECTORY, 1).resources.size());
        assertThrows(IllegalArgumentException.class,
                () -> BrowserHlsPlan.compile("#EXTM3U\na\nb", BASE, DIRECTORY, 1));
        assertThrows(IllegalArgumentException.class,
                () -> BrowserHlsPlan.compile("#EXTM3U\na", BASE, "file://remote/folder/", 1));
    }

    @Test
    public void vodFilterPreservesOriginalOffsetsAcrossDiscardedGroup() {
        String raw = "#EXTM3U\n#EXT-X-BYTERANGE:2@0\n#EXTINF:41,\na\n#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:2,\n#EXT-X-BYTERANGE:5\na\n#EXT-X-DISCONTINUITY\n#EXTINF:40.1,\n"
                + "#EXT-X-BYTERANGE:3\na\n#EXT-X-ENDLIST";
        String result = BrowserHlsVod.filter(raw, 3, groups -> {
            assertEquals(Double.valueOf(2), groups.get(1));
            return Collections.singleton(1);
        });
        assertTrue(result.contains("#EXT-X-BYTERANGE:3@7"));
        assertFalse(result.contains("#EXTINF:2,"));
        assertEquals(10L, BrowserHlsPlan.compile(result, BASE, DIRECTORY, 1).resources.get(0).minimumBytes());
        assertEquals(2, result.split("#EXT-X-DISCONTINUITY").length);
    }

    @Test
    public void vodFilterRestoresInitKeyBeforeMediaKeyAndKeepsSequence() {
        String input = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:15\n#EXT-X-KEY:METHOD=AES-128,URI=\"init.key\",IV=0x01\n"
                + "#EXT-X-MAP:URI=\"init\",BYTERANGE=\"2@1\"\n#EXTINF:1,\nad\n#EXT-X-DISCONTINUITY\n"
                + "#EXT-X-MAP:URI=\"init\",BYTERANGE=\"3\"\n#EXT-X-KEY:METHOD=AES-128,URI=\"media.key\"\n"
                + "#EXTINF:30.1,\na\n#EXTINF:29,\nb\n#EXT-X-ENDLIST";
        String result = BrowserHlsVod.filter(input, 3, groups -> Collections.singleton(0));
        assertTrue(result.contains("#EXT-X-TARGETDURATION:31"));
        assertTrue(result.contains("URI=\"init.key\",IV=0x01\n#EXT-X-MAP:URI=\"init\",BYTERANGE=\"3@3\"\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"media.key\",IV=0x00000000000000000000000000000010"));
        assertTrue(result.contains("IV=0x00000000000000000000000000000011\n#EXTINF:29,"));
        assertEquals(2, result.split("#EXT-X-MAP:").length);
    }

    @Test
    public void vodRejectsLiveDeltaAndDanglingSegments() {
        for (String bad : Arrays.asList("#EXTINF:1,\na", "#EXTINF:1,\na\n#EXTINF:1,\n#EXT-X-ENDLIST",
                "#EXT-X-SKIP:SKIPPED-SEGMENTS=3\n#EXT-X-ENDLIST", "#EXTINF:NaN,\na\n#EXT-X-ENDLIST")) {
            assertThrows(IllegalArgumentException.class,
                    () -> BrowserHlsVod.filter("#EXTM3U\n" + bad, 3, groups -> Collections.emptySet()));
        }
    }

    @Test
    public void vodKeepsUnchangedManifestByteForByte() {
        String raw = "\ufeff#EXTM3U\r\n#EXTINF:20,\r\na\r\n#EXT-X-DISCONTINUITY\r\n#EXTINF:20,\r\nb\r\n#EXT-X-ENDLIST";
        assertEquals(raw, BrowserHlsVod.filter(raw, 2, groups -> Collections.emptySet()));
        assertThrows(IllegalArgumentException.class, () -> BrowserHlsVod.filter(raw, 1, groups -> Collections.emptySet()));
    }

    @Test
    public void allowsInlineValueSessionDataWhileRejectingUriSessionData() {
        String inlineOnly = "#EXTM3U\n#EXT-X-SESSION-DATA:DATA-ID=\"com.example.title\",VALUE=\"Episode 1\"\n"
                + "#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST";
        BrowserHlsPlan plan = BrowserHlsPlan.compile(inlineOnly, BASE, DIRECTORY, 1);
        assertTrue(plan.text.contains("#EXT-X-SESSION-DATA:DATA-ID=\"com.example.title\",VALUE=\"Episode 1\""));

        String externalUri = "#EXTM3U\n#EXT-X-SESSION-DATA:DATA-ID=\"com.example.meta\",URI=\"meta.json\"\n"
                + "#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST";
        assertThrows(IllegalArgumentException.class, () -> BrowserHlsPlan.compile(externalUri, BASE, DIRECTORY, 1));
    }
}
