package com.kiyori.feature.documents;

/** 原文坐标与编辑容量的共同规则。不先创建整份 UTF-8 字节数组来判断是否超限。 */
final class DocumentTextRules {
    private DocumentTextRules() {}

    static boolean boundary(String value, int offset) {
        return offset >= 0 && offset <= value.length() &&
                (offset == 0 || offset == value.length() ||
                        !Character.isHighSurrogate(value.charAt(offset - 1)) ||
                        !Character.isLowSurrogate(value.charAt(offset)));
    }

    static long utf8Length(String text, int start, int end) {
        if (start < 0 || end < start || end > text.length()) {
            throw new IllegalArgumentException("字符区间无效");
        }
        long bytes = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c == 0) throw new IllegalArgumentException("文本包含二进制内容");
            if (c < 0x80) bytes++;
            else if (c < 0x800) bytes += 2;
            else if (Character.isHighSurrogate(c)) {
                if (++i >= end || !Character.isLowSurrogate(text.charAt(i))) throw incomplete();
                bytes += 4;
            } else if (Character.isLowSurrogate(c)) {
                throw incomplete();
            } else bytes += 3;
        }
        return bytes;
    }

    static long utf8Length(String text) {
        return utf8Length(text, 0, text.length());
    }

    private static IllegalArgumentException incomplete() {
        return new IllegalArgumentException("文本包含不完整字符，请重新输入");
    }

    static int lineOffset(String text, int line) {
        if (line < 1) throw new IllegalArgumentException("行号从 1 开始");
        if (line == 1) return 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\r' && c != '\n') continue;
            if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
            if (--line == 1) return i + 1;
        }
        throw new IllegalArgumentException("行号超出文档范围");
    }

    /** 摘要片段仍是原文的连续区间。边界落在代理对内部时向外扩一个 UTF-16 单元。 */
    static int snippetStart(String text, int matchStart, int context) {
        if (context < 0 || !boundary(text, matchStart)) throw new IllegalArgumentException("摘要起点无效");
        int offset = Math.max(0, matchStart - context);
        return boundary(text, offset) ? offset : offset - 1;
    }

    static int snippetEnd(String text, int matchEnd, int context) {
        if (context < 0 || !boundary(text, matchEnd)) throw new IllegalArgumentException("摘要终点无效");
        int offset = (int) Math.min(text.length(), (long) matchEnd + context);
        return boundary(text, offset) ? offset : offset + 1;
    }
}
