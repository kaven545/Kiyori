package com.kiyori.runtime.browser.browser;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

/** 只处理本地文件。任务状态、分片回收和原子提交能力由下载管理器持有。 */
final class BrowserDownloadFiles {
    private BrowserDownloadFiles() {}

    // 同时遵守原 180 个 UTF-16 单元上限和文件系统的 UTF-8 字节上限。
    private static final int MAX_CHARS = 180;
    private static final int MAX_BYTES = 255;

    private static String prefix(String value, int chars, int bytes) {
        int end = 0;
        while (end < value.length()) {
            int codePoint = value.codePointAt(end);
            int next = end + Character.charCount(codePoint);
            int width = codePoint <= 0x7f ? 1 : codePoint <= 0x7ff ? 2 : codePoint <= 0xffff ? 3 : 4;
            if (next > chars || width > bytes) break;
            bytes -= width;
            end = next;
        }
        while (end > 0 && (value.charAt(end - 1) == '.' || value.charAt(end - 1) == ' ')) end--;
        return value.substring(0, end);
    }

    static String candidate(String sanitized, int index) {
        return candidate(sanitized, index, MAX_BYTES);
    }

    static String candidate(String sanitized, int index, int maxBytes) {
        String suffix = index == 0 ? "" : " (" + index + ")";
        int dot = sanitized.lastIndexOf('.');
        String extension = dot > 0 ? sanitized.substring(dot) : "";
        int chars = MAX_CHARS - suffix.length();
        int bytes = maxBytes - suffix.length();
        String base = sanitized.substring(0, sanitized.length() - extension.length());
        String stem = prefix(base, chars - extension.length(),
                bytes - extension.getBytes(StandardCharsets.UTF_8).length);
        // 超长扩展名或点文件也必须保留非空、可区分的名称，不能截断代理对。
        if (stem.isEmpty()) {
            stem = prefix(sanitized, chars, bytes);
            extension = "";
        }
        return (stem.isEmpty() ? "download" : stem) + suffix + extension;
    }

    interface Commit {
        void move(Path source, Path target) throws IOException;
    }

    /** 同目录单分片直接提交。多分片和跨目录的转码输出先合并到独占临时文件。 */
    static void publish(List<File> parts, File destination, Commit commit) throws IOException {
        publish(parts, destination, () -> {}, commit);
    }

    static void publish(List<File> parts, File destination, Runnable checkActive, Commit commit) throws IOException {
        if (parts.isEmpty()) throw new IOException("下载缺少分片");
        checkActive.run();
        Path target = destination.toPath();
        Path directory = target.getParent();
        if (directory != null) {
            Files.createDirectories(directory);
        }
        long expected = 0L;
        for (File part : parts) {
            if (!Files.isRegularFile(part.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("下载分片不存在或类型不正确");
            }
            expected = Math.addExact(expected, Files.size(part.toPath()));
        }
        Path first = parts.get(0).toPath();
        if (parts.size() == 1 && directory.equals(first.getParent())) {
            commit.move(first, target);
            return;
        }

        Path staged = Files.createTempFile(directory, ".kiyori-merge-", ".partial");
        try {
            try (OutputStream output = Files.newOutputStream(staged)) {
                byte[] buffer = new byte[64 * 1024];
                for (File part : parts) {
                    checkActive.run();
                    try (InputStream input = Files.newInputStream(part.toPath())) {
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            checkActive.run();
                            output.write(buffer, 0, count);
                        }
                    }
                }
            }
            if (Files.size(staged) != expected) throw new IOException("合并时下载分片长度发生变化");
            commit.move(staged, target);
        } catch (Throwable failure) {
            try {
                Files.deleteIfExists(staged);
            } catch (IOException | SecurityException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
}
