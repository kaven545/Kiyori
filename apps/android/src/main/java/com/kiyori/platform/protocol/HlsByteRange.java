package com.kiyori.platform.protocol;

/**
 * HLS 以长度和可选起点表示区间。内部一律使用右开边界，直接与完整资源字节数比较。
 * 调用方按媒体、初始化段和部分分片分别持有游标，绝不跨种类借用隐式起点。
 */
public final class HlsByteRange {
    public final long length;
    public final long offset;
    public final long endExclusive;

    private HlsByteRange(long length, long offset) {
        if (length <= 0 || offset < 0 || offset > Long.MAX_VALUE - length) throw invalid();
        this.length = length;
        this.offset = offset;
        this.endExclusive = offset + length;
    }

    public String explicit() {
        return length + "@" + offset;
    }

    public static final class Cursor {
        private String previousUrl;
        private long previousEnd;

        public HlsByteRange accept(String url, String text) {
            if (text == null) {
                previousUrl = null;
                previousEnd = 0;
                return null;
            }
            if (url == null || url.isEmpty()) throw invalid();
            int separator = text.indexOf('@');
            long length = number(text, 0, separator < 0 ? text.length() : separator);
            long offset;
            if (separator < 0) {
                if (!url.equals(previousUrl)) {
                    throw new IllegalArgumentException("HLS 隐式字节范围缺少相同资源的前一段");
                }
                offset = previousEnd;
            } else {
                offset = number(text, separator + 1, text.length());
            }
            HlsByteRange range = new HlsByteRange(length, offset);
            previousUrl = url;
            previousEnd = range.endExclusive;
            return range;
        }
    }

    private static long number(String text, int from, int to) {
        if (from >= to) throw invalid();
        long value = 0;
        for (int i = from; i < to; i++) {
            int digit = text.charAt(i) - '0';
            if (digit < 0 || digit > 9 || value > (Long.MAX_VALUE - digit) / 10) throw invalid();
            value = value * 10 + digit;
        }
        return value;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("HLS 字节范围无效或超出可表示的文件长度");
    }
}
