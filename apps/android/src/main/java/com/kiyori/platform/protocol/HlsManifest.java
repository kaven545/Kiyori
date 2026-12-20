package com.kiyori.platform.protocol;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** 在线桥接、离线包和播放器副本共享的清单文本边界，无网络和文件所有权。 */
public final class HlsManifest {
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    public static final int MAX_RESOURCES = 50_000;
    public static final int MAX_RESOURCE_URL_CHARS = 16 * 1024 * 1024;

    private HlsManifest() {}

    @FunctionalInterface
    public interface ReferenceMapper {
        String map(String reference);
    }

    @FunctionalInterface
    public interface LineMapper {
        /** 返回 null 表示有意去掉这一行。 */
        String map(String line);
    }

    public static String read(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        while (true) {
            int count = input.read(chunk, 0, Math.min(chunk.length, MAX_BYTES + 1 - buffer.size()));
            if (count < 0) break;
            if (count == 0) throw new IOException("读取 HLS 清单没有取得进展");
            if (count > MAX_BYTES - buffer.size()) throw limitExceeded();
            buffer.write(chunk, 0, count);
        }
        return decode(buffer.toByteArray());
    }

    public static String decode(byte[] content) {
        if (content.length > MAX_BYTES) throw limitExceeded();
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException error) {
            throw new IllegalArgumentException("HLS 清单不是有效的 UTF-8 文本", error);
        }
    }

    /** 允许 UTF-8 BOM 和前导空行，不把 #EXTM3U-... 等相似前缀当成文件头。 */
    public static boolean hasHeader(String content) {
        int start = 0;
        while (start < content.length()) {
            char ch = content.charAt(start);
            if (ch != '\uFEFF' && !Character.isWhitespace(ch)) break;
            start++;
        }
        if (!content.regionMatches(true, start, "#EXTM3U", 0, 7)) return false;
        int i = start + 7;
        while (i < content.length() && (content.charAt(i) == ' ' || content.charAt(i) == '\t')) i++;
        return i == content.length() || content.charAt(i) == '\r' || content.charAt(i) == '\n';
    }

    public static String tagName(String line) {
        int colon = line.indexOf(':');
        return (colon < 0 ? line : line.substring(0, colon)).trim().toUpperCase(Locale.ROOT);
    }

    /** 只识别协议定义为资源位置的属性。标题、注释与扩展元数据中的 URI 文本不参与改写。 */
    public static String referenceAttribute(String tag) {
        switch (tag) {
            case "#EXT-X-CONTENT-STEERING":
                return "SERVER-URI";
            case "#EXT-X-KEY":
            case "#EXT-X-MAP":
            case "#EXT-X-PART":
            case "#EXT-X-MEDIA":
            case "#EXT-X-SESSION-KEY":
            case "#EXT-X-SESSION-DATA":
            case "#EXT-X-I-FRAME-STREAM-INF":
            case "#EXT-X-IMAGE-STREAM-INF":
            case "#EXT-X-PRELOAD-HINT":
            case "#EXT-X-RENDITION-REPORT":
                return "URI";
            default:
                return null;
        }
    }

    public static String rewriteReferences(String content, ReferenceMapper mapper) {
        return mapLines(content, line -> {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) return line;
            if (!trimmed.startsWith("#")) {
                checkReference(trimmed);
                String replacement = mapper.map(trimmed);
                checkReference(replacement);
                return replacement;
            }
            String attribute = referenceAttribute(tagName(trimmed));
            if (attribute == null) return line;
            HlsAttributes attrs = HlsAttributes.parse(line);
            String raw = attrs.value(attribute);
            if (raw == null) return line;
            checkReference(raw);
            String replacement = mapper.map(raw);
            return raw.equals(replacement) ? line : attrs.replace(attribute, replacement);
        });
    }

    /** 逐行计量 UTF-8 长度，避免按段还原 KEY 等标签时先生成不受限的巨型字符串。 */
    public static final class Lines {
        private final StringBuilder output = new StringBuilder();
        private int used;
        private boolean first = true;

        public void append(String line) {
            int prefix = first ? 0 : 1;
            if (line.length() > MAX_BYTES - used - prefix) throw limitExceeded();
            int bytes = line.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_BYTES - used - prefix) throw limitExceeded();
            used += prefix + bytes;
            if (!first) output.append('\n');
            output.append(line);
            first = false;
        }

        @Override
        public String toString() {
            return output.toString();
        }
    }

    /** 顺序扫描 CR、LF、CRLF，避免对大清单创建全量行列表。 */
    public static String mapLines(String content, LineMapper mapper) {
        if (content.length() > MAX_BYTES) throw limitExceeded();
        Lines output = new Lines();
        int cursor = 0;
        if (hasHeader(content)) {
            while (cursor < content.length() && content.charAt(cursor) != '#') cursor++;
        }
        while (cursor <= content.length()) {
            int start = cursor;
            while (cursor < content.length()) {
                char ch = content.charAt(cursor);
                if (ch == '\n' || ch == '\r') break;
                if (ch == '\0') throw new IllegalArgumentException("HLS 清单包含空字符");
                cursor++;
            }
            String mapped = mapper.map(content.substring(start, cursor));
            if (mapped != null) output.append(mapped);
            if (cursor == content.length()) break;
            if (content.charAt(cursor++) == '\r' && cursor < content.length() && content.charAt(cursor) == '\n') {
                cursor++;
            }
        }
        return output.toString();
    }

    public static void checkReference(String value) {
        if (value == null || value.trim().isEmpty() || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("HLS 资源引用为空或包含无效字符");
        }
    }

    private static IllegalArgumentException limitExceeded() {
        return new IllegalArgumentException("HLS 清单超过 8 MiB");
    }
}
