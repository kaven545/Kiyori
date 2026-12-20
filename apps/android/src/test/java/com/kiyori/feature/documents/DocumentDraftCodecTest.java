package com.kiyori.feature.documents;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.Test;

public class DocumentDraftCodecTest {
    private static final Runnable CHECK = () -> {};
    private static final int LIMIT = 1024 * 1024;

    private static byte[] write(String text, String saved) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DocumentDraftCodec.write(out, "{}", text, saved, LIMIT, CHECK);
        return out.toByteArray();
    }

    private static DocumentDraftCodec.Record read(byte[] bytes) throws IOException {
        return DocumentDraftCodec.read(new ByteArrayInputStream(bytes), LIMIT, CHECK);
    }

    @Test
    public void encodedBytesExactlyMatchOriginalVersionTwoLayout() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeBytes("KIYORI2\n");
        data.writeInt(2);
        data.writeBytes("{}");
        for (String body : List.of("改动😀", "旧\r\n")) {
            data.writeLong(body.length());
            data.writeChars(body);
        }
        assertTrue(Arrays.equals(out.toByteArray(), write("改动😀", "旧\r\n")));
        assertEquals("旧\r\n", read(out.toByteArray()).saved);
    }

    @Test
    public void versionTwoHasNoLegacySizeCutoff() throws Exception {
        String text = "甲".repeat(8191) + "😀" + "z".repeat(7500000);
        byte[] bytes = write(text, "");
        assertTrue(bytes.length > 14 * LIMIT);
        DocumentDraftCodec.Record restored = read(bytes);
        assertEquals(text, restored.text);
        assertEquals("", restored.saved);
        assertFalse(restored.legacy());
    }

    @Test
    public void preservesControlCharactersOtherThanNul() throws Exception {
        String text = "\u0001\t\r\n\ufeff";
        assertEquals(text, read(write(text, "x")).text);
    }

    @Test
    public void everyTruncatedBinaryPrefixIsRejected() throws Exception {
        byte[] valid = write("abc", "上一版");
        for (int i = 0; i < valid.length; i++) {
            byte[] prefix = Arrays.copyOf(valid, i);
            assertThrows(IOException.class, () -> read(prefix));
        }
        assertThrows(EOFException.class, () -> read(Arrays.copyOf(valid, valid.length - 1)));
    }

    @Test
    public void rejectsTrailingDataAndUnknownVersion() throws Exception {
        byte[] valid = write("", "");
        assertThrows(IOException.class, () -> read(Arrays.copyOf(valid, valid.length + 1)));
        valid[6] = '3';
        assertThrows(IOException.class, () -> read(valid));
    }

    @Test
    public void rejectsNegativeAndUnaddressableBodyLengthsWithoutAllocatingThem() throws Exception {
        for (long invalid : new long[]{-1L, Integer.MAX_VALUE, Long.MAX_VALUE}) {
            byte[] bytes = write("", "");
            ByteBuffer.wrap(bytes).putLong(14, invalid);
            assertThrows(IOException.class, () -> read(bytes));
        }
    }

    @Test
    public void headerBudgetAppliesToEncodedBytesAndInvalidUtf8Fails() throws Exception {
        byte[] bytes = write("", "");
        bytes[12] = (byte) 0xc0;
        assertThrows(IOException.class, () -> read(bytes));
        assertThrows(IOException.class, () ->
                DocumentDraftCodec.write(new ByteArrayOutputStream(), "中文", "", "", 5, CHECK));
        ByteBuffer.wrap(bytes).putInt(8, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> read(bytes));
    }

    @Test
    public void rejectsCorruptionInEitherUtf16Field() throws Exception {
        for (String bad : List.of("\ud800", "\udc00", "\ud800x", "x\0")) {
            assertThrows(IOException.class, () -> write(bad, "saved"));
            assertThrows(IOException.class, () -> write("text", bad));
        }
        byte[] bytes = write("x", "y");
        bytes[bytes.length - 2] = (byte) 0xdc;
        assertThrows(IOException.class, () -> read(bytes));
    }

    @Test
    public void shortReadsCanSplitEveryHeaderAndCharacter() throws Exception {
        byte[] bytes = write("跨块😀", "旧值");
        InputStream input = new ByteArrayInputStream(bytes) {
            @Override public int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(1, len));
            }
        };
        DocumentDraftCodec.Record record = DocumentDraftCodec.read(input, LIMIT, CHECK);
        assertEquals("跨块😀", record.text);
        assertEquals("旧值", record.saved);
    }

    @Test
    public void stalledInputFailsInsteadOfSpinning() {
        InputStream input = new InputStream() {
            @Override public int read() { return 0; }
            @Override public int read(byte[] b, int off, int len) { return 0; }
        };
        assertThrows(IOException.class, () -> DocumentDraftCodec.read(input, LIMIT, CHECK));
    }

    @Test
    public void receiptDetectsSameLengthOldFileAfterUnconfirmedCommit() throws Exception {
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        ByteArrayOutputStream second = new ByteArrayOutputStream();
        DocumentDraftCodec.write(first, "{\"id\":1}", "甲", "乙", LIMIT, CHECK);
        DocumentDraftCodec.Receipt receipt = DocumentDraftCodec.write(second, "{\"id\":2}", "丙", "乙", LIMIT, CHECK);
        assertEquals(first.size(), second.size());
        receipt.verify(new ByteArrayInputStream(second.toByteArray()), second.size());
        assertThrows(IOException.class, () -> receipt.verify(new ByteArrayInputStream(first.toByteArray()), first.size()));
        assertThrows(IOException.class, () -> receipt.verify(new ByteArrayInputStream(second.toByteArray()), second.size() - 1));
    }

    @Test
    public void legacyBomIsAcceptedButMalformedUtf8IsNot() throws Exception {
        String json = "  {\"text\":\"旧\"}";
        DocumentDraftCodec.Record legacy = read(("\ufeff" + json).getBytes(StandardCharsets.UTF_8));
        assertTrue(legacy.legacy());
        assertEquals(json, legacy.metadata);
        assertThrows(IOException.class, () -> read(new byte[]{'{', (byte) 0xff, '}'}));
    }

    @Test
    public void oversizedLegacyJsonFailsBeforeTextConversion() {
        byte[] bytes = new byte[14 * LIMIT + 1];
        bytes[0] = '{';
        assertThrows(IOException.class, () -> read(bytes));
    }

    @Test
    public void cancellationStopsBothRecoveryAndPersistence() throws Exception {
        String text = "x".repeat(80000);
        byte[] bytes = write(text, "x");
        int[] calls = {0};
        Runnable cancel = () -> { if (++calls[0] == 4) throw new CancellationException(); };
        assertThrows(CancellationException.class, () -> DocumentDraftCodec.read(new ByteArrayInputStream(bytes), LIMIT, cancel));
        calls[0] = 0;
        assertThrows(CancellationException.class, () ->
                DocumentDraftCodec.write(new ByteArrayOutputStream(), "{}", text, "", LIMIT, cancel));
    }
}
