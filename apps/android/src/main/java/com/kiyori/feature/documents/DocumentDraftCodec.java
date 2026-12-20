package com.kiyori.feature.documents;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 保留 KIYORI2 布局。旧 JSON 有自己的历史预算，不能把该预算施加在流式的 TXT 草稿上。
 * 不拥有底层文件，提交、回滚、关闭仍由外层 AtomicFile 执行。
 */
public final class DocumentDraftCodec {
    private static final byte[] MAGIC = {'K', 'I', 'Y', 'O', 'R', 'I', '2', '\n'};
    private static final int BLOCK = 16384;
    // 旧格式保存两份各 1 MiB 的文本，JSON 控制字符最坏扩展为六字节，再预留元数据空间。
    private static final int LEGACY_LIMIT = 14 * 1024 * 1024;

    private DocumentDraftCodec() {}

    static final class Record {
        final String metadata;
        final String text;
        final String saved;

        private Record(String metadata, String text, String saved) {
            this.metadata = metadata;
            this.text = text;
            this.saved = saved;
        }

        boolean legacy() {
            return text == null;
        }
    }

    /**
     * 写入长度与本次完整元数据共同作为回读凭据。元数据内有每次不同的提交 ID，
     * 防止 finishWrite 未发布新文件而把等长的旧草稿误报为已保存。
     */
    public static final class Receipt {
        private final byte[] metadata;
        final long length;

        private Receipt(byte[] metadata, int current, int saved) {
            this.metadata = metadata;
            length = MAGIC.length + 4L + metadata.length + 16L + 2L * ((long) current + saved);
        }

        void verify(InputStream input, long actualLength) throws IOException {
            if (actualLength != length) throw new IOException("草稿长度尚未确认");
            DataInputStream data = new DataInputStream(input);
            if (!Arrays.equals(MAGIC, exact(data, MAGIC.length)) || data.readInt() != metadata.length ||
                    !Arrays.equals(metadata, exact(data, metadata.length))) {
                throw new IOException("草稿提交标识不符");
            }
        }
    }

    static Receipt write(OutputStream output, String metadata, String text, String saved,
                         int metadataLimit, Runnable checkpoint) throws IOException {
        checkpoint.run();
        if (metadata.isEmpty() || metadata.length() > metadataLimit) throw invalidMetadata();
        ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(metadata));
        if (encoded.remaining() > metadataLimit) throw invalidMetadata();
        byte[] header = new byte[encoded.remaining()];
        encoded.get(header);
        DataOutputStream data = new DataOutputStream(new BufferedOutputStream(output, BLOCK));
        data.write(MAGIC);
        data.writeInt(header.length);
        data.write(header);
        byte[] scratch = new byte[BLOCK];
        writeText(data, text, scratch, checkpoint);
        writeText(data, saved, scratch, checkpoint);
        checkpoint.run();
        data.flush();
        return new Receipt(header, text.length(), saved.length());
    }

    private static void writeText(DataOutputStream data, String text, byte[] bytes, Runnable checkpoint)
            throws IOException {
        data.writeLong(text.length());
        boolean high = false;
        int offset = 0;
        while (offset < text.length()) {
            checkpoint.run();
            int count = Math.min(bytes.length / 2, text.length() - offset);
            for (int i = 0; i < count; i++) {
                char c = text.charAt(offset + i);
                high = validateUnit(c, high);
                bytes[2 * i] = (byte) (c >>> 8);
                bytes[2 * i + 1] = (byte) c;
            }
            data.write(bytes, 0, count * 2);
            offset += count;
        }
        if (high) throw incomplete();
    }

    private static boolean validateUnit(char c, boolean high) throws IOException {
        if (c == 0 || Character.isLowSurrogate(c) != high) throw incomplete();
        return Character.isHighSurrogate(c);
    }

    private static IOException incomplete() {
        return new IOException("草稿包含二进制内容或不完整字符");
    }

    private static IOException invalidMetadata() {
        return new IOException("草稿元数据长度无效");
    }

    static Record read(InputStream input, int metadataLimit, Runnable checkpoint) throws IOException {
        checkpoint.run();
        // 对违反 InputStream 合同的零进展读取显式失败，避免 readFully 原地等待。
        BufferedInputStream buffer = new BufferedInputStream(new ProgressInput(input), BLOCK);
        buffer.mark(MAGIC.length);
        byte[] prefix = new byte[MAGIC.length];
        int total = 0;
        while (total < prefix.length) {
            int n = buffer.read(prefix, total, prefix.length - total);
            if (n == -1) break;
            total += n;
        }
        if (!Arrays.equals(MAGIC, prefix)) {
            buffer.reset();
            return new Record(readLegacy(buffer, checkpoint), null, null);
        }
        DataInputStream data = new DataInputStream(buffer);
        int size = data.readInt();
        if (size <= 0 || size > metadataLimit) throw invalidMetadata();
        String metadata = decode(exact(data, size));
        byte[] bytes = new byte[BLOCK];
        char[] units = new char[BLOCK / 2];
        String text = readText(data, bytes, units, checkpoint);
        String saved = readText(data, bytes, units, checkpoint);
        checkpoint.run();
        if (data.read() != -1) throw new IOException("草稿包含异常尾部数据");
        return new Record(metadata, text, saved);
    }

    private static String readText(DataInputStream data, byte[] bytes, char[] units, Runnable checkpoint)
            throws IOException {
        long remaining = data.readLong();
        if (remaining < 0 || remaining > Integer.MAX_VALUE) throw new IOException("草稿字符长度无效");
        // 长度来自文件，先收取真实数据再增长容量。截断文件不能按声明大小直接分配。
        StringBuilder result = new StringBuilder((int) Math.min(65536L, remaining));
        boolean high = false;
        while (remaining > 0) {
            checkpoint.run();
            int count = (int) Math.min(remaining, units.length);
            data.readFully(bytes, 0, count * 2);
            for (int i = 0; i < count; i++) {
                char c = (char) (((bytes[i * 2] & 0xff) << 8) | (bytes[i * 2 + 1] & 0xff));
                high = validateUnit(c, high);
                units[i] = c;
            }
            result.append(units, 0, count);
            remaining -= count;
        }
        if (high) throw incomplete();
        return result.toString();
    }

    private static String readLegacy(InputStream input, Runnable checkpoint) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] block = new byte[BLOCK];
        while (true) {
            checkpoint.run();
            int remaining = LEGACY_LIMIT - out.size();
            int count = input.read(block, 0, Math.min(block.length, remaining + 1));
            if (count < 0) break;
            if (count > remaining) throw new IOException("旧版 JSON 草稿超出历史容量");
            out.write(block, 0, count);
        }
        String content = decode(out.toByteArray());
        if (content.startsWith("\ufeff")) content = content.substring(1);
        int first = 0;
        while (first < content.length() && Character.isWhitespace(content.charAt(first))) first++;
        if (first == content.length()) throw new EOFException("草稿为空");
        if (content.charAt(first) != '{') throw new IOException("无法识别草稿版本");
        return content;
    }

    private static String decode(byte[] bytes) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static byte[] exact(InputStream input, int length) throws IOException {
        byte[] result = new byte[length];
        int offset = 0;
        while (offset < length) {
            int count = input.read(result, offset, length - offset);
            if (count == -1) throw new EOFException("草稿字段不完整");
            if (count <= 0 || count > length - offset) throw new IOException("无法读取草稿字段");
            offset += count;
        }
        return result;
    }

    private static final class ProgressInput extends InputStream {
        private final InputStream input;

        ProgressInput(InputStream input) {
            this.input = input;
        }

        @Override
        public int read() throws IOException {
            return input.read();
        }

        @Override
        public int read(byte[] bytes, int offset, int count) throws IOException {
            int read = input.read(bytes, offset, count);
            if ((count != 0 && read == 0) || read < -1 || read > count) throw new IOException("无法继续读取草稿");
            return read;
        }
    }
}
