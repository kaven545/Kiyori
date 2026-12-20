package com.kiyori.feature.documents;

import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** 顺序搜索期间复用一个只读句柄和字节缓冲。按文件内偏移定位，不依赖上一片的读取长度。 */
final class DocumentSectionReader implements Closeable {
    private final Runnable checkpoint;
    private File source;
    private RandomAccessFile input;
    private final byte[] bytes = new byte[16 * 1024];

    DocumentSectionReader(Runnable checkpoint) {
        this.checkpoint = checkpoint;
    }

    private void position(File file, long offset, int length) throws IOException {
        if (offset < 0 || (offset & 1L) != 0 || length < 0) {
            throw new IOException("正文分片位置无效");
        }
        if (!file.equals(source)) {
            close();
            input = new RandomAccessFile(file, "r");
            source = file;
        }
        if (input.length() - offset < length * 2L) throw new EOFException("正文分片已截断");
        if (input.getFilePointer() != offset) input.seek(offset);
    }

    /** 单片读取沿用编辑坐标，解码失败不得替换成 U+FFFD 后继续定位。 */
    String read(File file, long offset, int length) throws IOException {
        checkpoint.run();
        position(file, offset, length);
        if (length > Integer.MAX_VALUE / 2) throw new IOException("正文分片长度异常");
        byte[] buffer = length * 2 <= bytes.length ? bytes : new byte[length * 2];
        input.readFully(buffer, 0, length * 2);
        return StandardCharsets.UTF_16BE.newDecoder().decode(ByteBuffer.wrap(buffer, 0, length * 2)).toString();
    }

    boolean search(File file, long offset, int length, DocumentLiteralSearch.Cursor cursor) throws IOException {
        checkpoint.run();
        position(file, offset, length);
        int remaining = length;
        while (remaining > 0) {
            checkpoint.run();
            int count = Math.min(remaining, bytes.length / 2);
            input.readFully(bytes, 0, count * 2);
            // 内部块可能在代理对之间结束，原样传递 UTF-16 单元，由查找游标跨块组合。
            char[] units = new char[count];
            for (int i = 0; i < count; i++) {
                units[i] = (char) (((bytes[i * 2] & 0xff) << 8) | (bytes[i * 2 + 1] & 0xff));
            }
            if (!cursor.feed(new String(units))) return false;
            remaining -= count;
        }
        return true;
    }

    @Override
    public void close() throws IOException {
        RandomAccessFile previous = input;
        input = null;
        source = null;
        if (previous != null) previous.close();
    }
}
