package com.kiyori.platform.protocol;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 单条 HLS 标签中的属性列表。值的起止位置指向原字符串，替换 URI 不会重新编码其他字段。
 * 引号内的逗号和等号属于值；不能用逗号拆分，也不能在整个标签中搜索 URI= 子串。
 */
public final class HlsAttributes {
    private final String source;
    private final Map<String, Span> fields = new HashMap<>();

    private static final class Span {
        final int start;
        final int end;
        final boolean quoted;

        Span(int start, int end, boolean quoted) {
            this.start = start;
            this.end = end;
            this.quoted = quoted;
        }
    }

    private HlsAttributes(String source) {
        this.source = source;
    }

    public static HlsAttributes parse(String line) {
        HlsAttributes result = new HlsAttributes(line);
        int colon = line.indexOf(':');
        int offset = skipSpaces(line, 0);
        if (offset < line.length() && line.charAt(offset) == '#') {
            require(colon >= 0);
            offset = skipSpaces(line, colon + 1);
        }
        require(offset < line.length());
        while (offset < line.length()) {
            require(result.fields.size() < 256);
            int nameStart = offset;
            while (offset < line.length() && isNameCharacter(line.charAt(offset))) offset++;
            require(offset > nameStart);
            String name = line.substring(nameStart, offset).toUpperCase(Locale.ROOT);
            offset = skipSpaces(line, offset);
            require(offset < line.length() && line.charAt(offset) == '=');
            offset = skipSpaces(line, offset + 1);
            require(offset < line.length());
            boolean quoted = line.charAt(offset) == '"';
            int start;
            int end;
            if (quoted) {
                start = ++offset;
                end = line.indexOf('"', start);
                require(end >= start);
                offset = skipSpaces(line, end + 1);
            } else {
                start = offset;
                while (offset < line.length() && line.charAt(offset) != ',') {
                    require(line.charAt(offset) != '"');
                    offset++;
                }
                end = offset;
                while (end > start && isSpace(line.charAt(end - 1))) end--;
                require(end > start);
            }
            require(result.fields.put(name, new Span(start, end, quoted)) == null);
            if (offset == line.length()) break;
            require(line.charAt(offset) == ',');
            offset = skipSpaces(line, offset + 1);
            require(offset < line.length());
        }
        return result;
    }

    public String value(String name) {
        Span span = fields.get(name.toUpperCase(Locale.ROOT));
        return span == null ? null : source.substring(span.start, span.end);
    }

    public String required(String name) {
        String value = value(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("HLS 标签缺少有效的 " + name + " 属性");
        }
        return value;
    }

    public String replace(String name, String replacement) {
        Span span = fields.get(name.toUpperCase(Locale.ROOT));
        require(span != null);
        HlsManifest.checkReference(replacement);
        String text = span.quoted ? replacement : "\"" + replacement + "\"";
        return source.substring(0, span.start) + text + source.substring(span.end);
    }

    private static boolean isNameCharacter(char ch) {
        return ch == '-' || ch == '_' || ch >= '0' && ch <= '9'
                || ch >= 'A' && ch <= 'Z' || ch >= 'a' && ch <= 'z';
    }

    private static boolean isSpace(char ch) {
        return ch == ' ' || ch == '\t';
    }

    private static int skipSpaces(String text, int offset) {
        while (offset < text.length() && isSpace(text.charAt(offset))) offset++;
        return offset;
    }

    private static void require(boolean condition) {
        // 原标签可能含签名 URL，错误只暴露问题类型。
        if (!condition) throw new IllegalArgumentException("HLS 属性缺失、重复或格式错误");
    }
}
