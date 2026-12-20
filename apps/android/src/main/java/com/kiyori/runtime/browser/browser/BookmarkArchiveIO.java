package com.kiyori.runtime.browser.browser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** 只负责传输格式与容量。备份结构由既有序列化器和目录策略验证。 */
public final class BookmarkArchiveIO {
    public static final int MAX_BYTES = 16 * 1024 * 1024;
    public static final int CLIPBOARD_CHARS = 100_000;
    private static final int BUFFER_SIZE = 8192;

    private BookmarkArchiveIO() {}

    public static final class LimitExceeded extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        private LimitExceeded() {
            super("书签备份超出大小限制");
        }
    }

    /** 在打开 SAF 输出之前完成有界编码。不可用的导出不能先截断用户选择的目标。 */
    public static final class Buffer extends OutputStream {
        private final ByteArrayOutputStream bytes;
        private final int limit;

        public Buffer(int limit) {
            if (limit < 1 || limit > MAX_BYTES) throw new IllegalArgumentException("书签传输容量无效");
            this.limit = limit;
            bytes = new ByteArrayOutputStream(Math.min(limit, BUFFER_SIZE));
        }

        @Override
        public void write(int value) {
            if (bytes.size() == limit) throw new LimitExceeded();
            bytes.write(value);
        }

        @Override
        public void write(byte[] source, int offset, int length) {
            if (offset < 0 || length < 0 || length > source.length - offset) {
                throw new IndexOutOfBoundsException();
            }
            if (length > limit - bytes.size()) throw new LimitExceeded();
            bytes.write(source, offset, length);
        }

        public void copyTo(OutputStream destination) throws IOException {
            bytes.writeTo(destination);
        }

        public String text() throws IOException {
            ByteBuffer input = ByteBuffer.wrap(bytes.toByteArray());
            String decoded = StandardCharsets.UTF_8.newDecoder().decode(input).toString();
            return decoded.startsWith("\ufeff") ? decoded.substring(1) : decoded;
        }

        public String clipboardText() throws IOException {
            String value = text();
            if (value.length() > CLIPBOARD_CHARS) throw new LimitExceeded();
            return value;
        }
    }

    public static String read(InputStream input) throws IOException {
        Buffer buffer = new Buffer(MAX_BYTES);
        byte[] chunk = new byte[BUFFER_SIZE];
        int remaining = MAX_BYTES;
        while (true) {
            int request = Math.min(chunk.length, remaining + 1);
            int count = input.read(chunk, 0, request);
            if (count == -1) return buffer.text();
            if (count <= 0 || count > request) throw new IOException("书签文件读取未取得有效数据");
            buffer.write(chunk, 0, count);
            remaining -= count;
        }
    }

    /** 文本入口与文件入口共用同一 UTF-8 预算，逐个码点计数，避免为超长剪贴板再次分配整份字节。 */
    public static void checkText(String value) {
        if (value.length() > MAX_BYTES) throw new LimitExceeded();
        int total = 0;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x80) total++;
            else if (ch < 0x800) total += 2;
            else if (Character.isHighSurrogate(ch)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) throw invalidText();
                total += 4;
            } else if (Character.isLowSurrogate(ch)) {
                throw invalidText();
            } else {
                total += 3;
            }
            if (total > MAX_BYTES) throw new LimitExceeded();
        }
    }

    private static IllegalArgumentException invalidText() {
        return new IllegalArgumentException("书签文本包含不完整字符");
    }
}
