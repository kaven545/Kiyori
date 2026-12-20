package com.kiyori.runtime.browser.browser;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public class BookmarkArchiveIOTest {
    @Test
    public void skipsOnlyAnInitialUtf8Bom() throws Exception {
        String content = "{\"title\":\"书签\ufeff📖\"}";
        InputStream stream = new ByteArrayInputStream(("\ufeff" + content).getBytes(StandardCharsets.UTF_8));
        assertEquals(content, BookmarkArchiveIO.read(stream));
    }

    @Test
    public void rejectsTruncatedUtf8WithoutReplacement() {
        InputStream source = new ByteArrayInputStream(new byte[] {'a', (byte) 0xe4, (byte) 0xb8});
        assertThrows(CharacterCodingException.class, () -> BookmarkArchiveIO.read(source));
    }

    @Test
    public void handlesOneByteAtATimeIncludingMultibyteCharacters() throws Exception {
        String json = "{\"name\":\"甲乙丙🏠\"}";
        InputStream source = new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)) {
            @Override public int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(length, 1));
            }
        };
        assertEquals(json, BookmarkArchiveIO.read(source));
    }

    @Test
    public void rejectsNonProgressAndInvalidReadCounts() {
        for (int count : new int[] {0, -2, 10000}) {
            InputStream stalled = new InputStream() {
                @Override public int read() { return -1; }
                @Override public int read(byte[] bytes, int offset, int length) { return count; }
            };
            assertThrows(IOException.class, () -> BookmarkArchiveIO.read(stalled));
        }
    }

    @Test
    public void exactLimitFitsAndOnlyOneExtraByteIsInspected() throws Exception {
        byte[] bytes = new byte[BookmarkArchiveIO.MAX_BYTES + 512];
        Arrays.fill(bytes, (byte) 'a');
        InputStream exact = new ByteArrayInputStream(bytes, 0, BookmarkArchiveIO.MAX_BYTES);
        assertEquals(BookmarkArchiveIO.MAX_BYTES, BookmarkArchiveIO.read(exact).length());
        ByteArrayInputStream large = new ByteArrayInputStream(bytes);
        assertThrows(BookmarkArchiveIO.LimitExceeded.class, () -> BookmarkArchiveIO.read(large));
        assertEquals(511, large.available());
    }

    @Test
    public void byteLimitRejectsWholeOversizedWriteWithoutPartialAppend() throws Exception {
        BookmarkArchiveIO.Buffer output = new BookmarkArchiveIO.Buffer(4);
        output.write('a');
        output.write("bc".getBytes(StandardCharsets.UTF_8));
        assertThrows(BookmarkArchiveIO.LimitExceeded.class, () -> output.write(new byte[2]));
        output.write('d');
        assertThrows(BookmarkArchiveIO.LimitExceeded.class, () -> output.write('e'));
        assertEquals("abcd", output.text());
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        output.copyTo(destination);
        assertEquals("abcd", destination.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void propagatesProviderWriteFailure() throws Exception {
        BookmarkArchiveIO.Buffer output = new BookmarkArchiveIO.Buffer(32);
        output.write('a');
        OutputStream broken = new OutputStream() {
            @Override public void write(int value) throws IOException { throw new IOException("full"); }
        };
        assertThrows(IOException.class, () -> output.copyTo(broken));
    }

    @Test
    public void clipboardBudgetCountsUtf16UnitsSeparatelyFromFileBytes() throws Exception {
        int limit = BookmarkArchiveIO.CLIPBOARD_CHARS;
        BookmarkArchiveIO.Buffer output = new BookmarkArchiveIO.Buffer(limit * 3);
        String value = "📖".repeat(limit / 2);
        output.write(value.getBytes(StandardCharsets.UTF_8));
        assertEquals(value, output.clipboardText());
        output.write('a');
        assertThrows(BookmarkArchiveIO.LimitExceeded.class, output::clipboardText);
    }

    @Test
    public void textInputChecksExactEncodedBudgetAndSurrogates() {
        String exact = "书".repeat(BookmarkArchiveIO.MAX_BYTES / 3) + "a";
        BookmarkArchiveIO.checkText(exact);
        BookmarkArchiveIO.checkText("Kiyori📖");
        assertThrows(BookmarkArchiveIO.LimitExceeded.class, () -> BookmarkArchiveIO.checkText(exact + "a"));
        for (String value : Arrays.asList("\ud800", "\ud800a", "\udfff")) {
            assertThrows(IllegalArgumentException.class, () -> BookmarkArchiveIO.checkText(value));
        }
    }

    @Test
    public void invalidBufferBoundsAreNotSilentlyTruncated() {
        assertThrows(IllegalArgumentException.class, () -> new BookmarkArchiveIO.Buffer(0));
        assertThrows(IllegalArgumentException.class, () -> new BookmarkArchiveIO.Buffer(BookmarkArchiveIO.MAX_BYTES + 1));
        BookmarkArchiveIO.Buffer output = new BookmarkArchiveIO.Buffer(8);
        assertThrows(IndexOutOfBoundsException.class, () -> output.write(new byte[3], 2, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> output.write(new byte[3], 0, -1));
    }
}
