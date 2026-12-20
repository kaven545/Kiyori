package com.kiyori.platform.protocol;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class HlsManifestTest {
    @Test
    public void requiresCompleteHeaderAndRecognizesBom() {
        assertTrue(HlsManifest.hasHeader("\ufeff\r\n \t#EXTM3U  \r#EXTINF:1,"));
        assertTrue(HlsManifest.hasHeader("#extm3u"));
        assertFalse(HlsManifest.hasHeader("#EXTM3U8"));
        assertFalse(HlsManifest.hasHeader("#EXTM3U hello"));
        assertFalse(HlsManifest.hasHeader("<html>\n#EXTM3U"));
    }

    @Test
    public void parsesQuotedCommasAndOnlyReplacesTheExactValue() {
        String line = "#EXT-X-MEDIA: NAME=\"A,URI=not-this\",X-URI=\"other\", uri = \"a?q=1,2==\"  ,DEFAULT=YES";
        HlsAttributes attributes = HlsAttributes.parse(line);
        assertEquals("a?q=1,2==", attributes.required("URI"));
        assertEquals("A,URI=not-this", attributes.value("name"));
        assertEquals(line.replace("a?q=1,2==", "file:///b"), attributes.replace("URI", "file:///b"));
        assertEquals("YES", attributes.value("DEFAULT"));
        assertNull(attributes.value("TYPE"));
    }

    @Test
    public void rejectsAmbiguousFieldsWithoutEchoingInput() {
        for (String bad : Arrays.asList("URI=\"secret\",uri=b", "URI=\"secret", "URI=secret,",
                "URI=\"secret\"x", "URI=secret,=a", "URI=secret,OTHER=")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> HlsAttributes.parse(bad));
            assertFalse(error.getMessage().contains("secret"));
        }
        assertThrows(IllegalArgumentException.class, () -> HlsAttributes.parse("URI=\"\"").required("URI"));
    }

    @Test
    public void rewritesOnlyProtocolReferencesAndNormalizesNewlines() {
        List<String> references = new ArrayList<>();
        String original = "\ufeff#EXTM3U\r#URI=\"comment\"\r\n#EXTINF:3,URI=\"title\"\n"
                + "#EXT-X-CONTENT-STEERING:SERVER-URI=\"steering.json\"\n"
                + "#EXT-X-KEY:METHOD=NONE\n#EXT-X-MAP:URI=init.mp4\n"
                + "#EXT-X-DATERANGE:ID=\"ad\",X-URI=\"untouched\"\ns.ts\n";
        String result = HlsManifest.rewriteReferences(original, ref -> {
            references.add(ref);
            return "relay/" + ref;
        });
        assertEquals(Arrays.asList("steering.json", "init.mp4", "s.ts"), references);
        assertTrue(result.startsWith("#EXTM3U\n#URI=\"comment\"\n#EXTINF:3,URI=\"title\""));
        assertTrue(result.contains("SERVER-URI=\"relay/steering.json\""));
        assertTrue(result.contains("#EXT-X-MAP:URI=\"relay/init.mp4\""));
        assertTrue(result.endsWith("X-URI=\"untouched\"\nrelay/s.ts\n"));
    }

    @Test
    public void rejectsInjectedOrEmptyReferences() {
        for (String bad : Arrays.asList("", " ", "\"", "a\rnew", "a\nb", "a\0b")) {
            assertThrows(IllegalArgumentException.class, () -> HlsManifest.rewriteReferences("a.ts", ref -> bad));
            assertThrows(IllegalArgumentException.class,
                    () -> HlsManifest.rewriteReferences("#EXT-X-MAP:URI=\"a\"", ref -> bad));
        }
    }

    @Test
    public void acceptsExactlyTheByteLimitAndRejectsOneMore() throws IOException {
        byte[] bytes = new byte[HlsManifest.MAX_BYTES + 1];
        Arrays.fill(bytes, (byte) 'a');
        assertEquals(HlsManifest.MAX_BYTES,
                HlsManifest.read(new ByteArrayInputStream(bytes, 0, HlsManifest.MAX_BYTES)).length());
        assertThrows(IllegalArgumentException.class, () -> HlsManifest.read(new ByteArrayInputStream(bytes)));
    }

    @Test
    public void checksExpandedUtf8BytesIncludingSeparators() {
        HlsManifest.Lines output = new HlsManifest.Lines();
        String block = "文".repeat(1024);
        int lineBytes = block.getBytes(StandardCharsets.UTF_8).length + 1;
        int count = HlsManifest.MAX_BYTES / lineBytes;
        for (int i = 0; i < count; i++) output.append(block);
        output.append("a".repeat(HlsManifest.MAX_BYTES % lineBytes));
        assertEquals(HlsManifest.MAX_BYTES, output.toString().getBytes(StandardCharsets.UTF_8).length);
        assertThrows(IllegalArgumentException.class, () -> output.append(""));
    }

    @Test
    public void invalidUtf8OrNonProgressDoesNotReturnPartialContent() {
        assertThrows(IllegalArgumentException.class, () -> HlsManifest.decode(new byte[] {'a', (byte) 0xc2}));
        InputStream stalled = new InputStream() {
            @Override public int read() { return -1; }
            @Override public int read(byte[] bytes, int start, int length) { return 0; }
        };
        assertThrows(IOException.class, () -> HlsManifest.read(stalled));
    }

    @Test
    public void implicitOffsetsRequireTheImmediatelyPrecedingRangeOnTheSameResource() {
        HlsByteRange.Cursor cursor = new HlsByteRange.Cursor();
        assertEquals(5L, cursor.accept("a", "3@2").endExclusive);
        assertEquals("4@5", cursor.accept("a", "4").explicit());
        assertThrows(IllegalArgumentException.class, () -> cursor.accept("b", "2"));
        assertNull(cursor.accept("a", null));
        assertThrows(IllegalArgumentException.class, () -> cursor.accept("a", "2"));
    }

    @Test
    public void rangesFailOnOverflowAndMalformedNumbers() {
        for (String bad : Arrays.asList("0@0", "-1@0", "1@-1", "2@3@4", "2@", "@0",
                "1@9223372036854775807", "9223372036854775808@0", "+1@0", "1@ 2")) {
            assertThrows(IllegalArgumentException.class, () -> new HlsByteRange.Cursor().accept("a", bad));
        }
        assertEquals(Long.MAX_VALUE, new HlsByteRange.Cursor().accept("a", "1@9223372036854775806").endExclusive);
    }
}
