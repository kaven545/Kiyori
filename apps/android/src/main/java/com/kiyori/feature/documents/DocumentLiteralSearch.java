package com.kiyori.feature.documents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 匹配以 Unicode 码点为单位，结果是阅读器和编辑器使用的 UTF-16 半开区间。
 * 编译后的前缀表可以复用。每次扫描只有自己的游标，取消一次查询不会污染下一次。
 */
public final class DocumentLiteralSearch {
    public static final class Hit {
        final long start;
        final long end;

        Hit(long start, long end) {
            this.start = start;
            this.end = end;
        }
    }

    public static final class Result {
        final List<Hit> hits;
        final boolean truncated;

        private Result(List<Hit> hits, boolean truncated) {
            this.hits = Collections.unmodifiableList(new ArrayList<>(hits));
            this.truncated = truncated;
        }
    }

    private final int[] pattern;
    private final int[] prefix;
    private final boolean matchCase;
    private final boolean wholeWord;

    DocumentLiteralSearch(String query, boolean matchCase, boolean wholeWord, Runnable checkpoint) {
        if (query.isEmpty()) throw new IllegalArgumentException("查找内容为空");
        this.matchCase = matchCase;
        this.wholeWord = wholeWord;
        int count = query.codePointCount(0, query.length());
        pattern = new int[count];
        prefix = new int[count];
        int matched = 0;
        for (int i = 0, offset = 0; i < count; i++) {
            if ((i & 2047) == 0) checkpoint.run();
            int cp = query.codePointAt(offset);
            if (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE) {
                throw new IllegalArgumentException("查找词包含不完整字符");
            }
            offset += Character.charCount(cp);
            pattern[i] = fold(cp);
            if (i == 0) continue;
            while (matched > 0 && pattern[matched] != pattern[i]) matched = prefix[matched - 1];
            if (pattern[matched] == pattern[i]) matched++;
            prefix[i] = matched;
        }
    }

    private int fold(int cp) {
        if (matchCase) return cp;
        return Character.toLowerCase(Character.toUpperCase(cp));
    }

    // 组合标记、连接符和非 BMP 字母属于同一词，不能在重音或代理对中间报出整词。
    private static boolean word(int cp) {
        if (Character.isLetterOrDigit(cp) || cp == 0x200c || cp == 0x200d) return true;
        switch (Character.getType(cp)) {
            case Character.NON_SPACING_MARK:
            case Character.COMBINING_SPACING_MARK:
            case Character.ENCLOSING_MARK:
            case Character.CONNECTOR_PUNCTUATION:
                return true;
            default:
                return false;
        }
    }

    Cursor cursor(int limit, Runnable checkpoint) {
        return new Cursor(limit, checkpoint);
    }

    public final class Cursor {
        private final int limit;
        private final Runnable checkpoint;
        private final List<Hit> hits = new ArrayList<>();
        // 最近 pattern.length 个码点的原文位置和左边界。无需保留任何已读章节的字符串。
        private final long[] offsets = new long[pattern.length];
        private final boolean[] leftWord = wholeWord ? new boolean[pattern.length] : null;
        private long position;
        private int ring;
        private int matched;
        private boolean previousWord;
        private char pendingHigh;
        private Hit awaitingRight;
        private boolean truncated;
        private boolean finished;

        private Cursor(int limit, Runnable checkpoint) {
            if (limit <= 0) throw new IllegalArgumentException("查找上限无效");
            this.limit = limit;
            this.checkpoint = checkpoint;
        }

        /** 返回 false 表示已看到第 limit + 1 个有效匹配，调用者不必再读取后续文件。 */
        boolean feed(String text) {
            requireOpen();
            if (truncated) return false;
            checkpoint.run();
            int offset = 0;
            if (pendingHigh != 0 && !text.isEmpty()) {
                if (!Character.isLowSurrogate(text.charAt(0))) throw invalidInput();
                consume(Character.toCodePoint(pendingHigh, text.charAt(0)));
                pendingHigh = 0;
                offset++;
            }
            int remaining = 2048;
            while (!truncated && offset < text.length()) {
                if (--remaining == 0) {
                    checkpoint.run();
                    remaining = 2048;
                }
                char ch = text.charAt(offset);
                if (Character.isHighSurrogate(ch) && offset + 1 == text.length()) {
                    pendingHigh = ch;
                    break;
                }
                int cp = text.codePointAt(offset);
                if (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE) throw invalidInput();
                consume(cp);
                offset += Character.charCount(cp);
            }
            return !truncated;
        }

        private IllegalArgumentException invalidInput() {
            return new IllegalArgumentException("查找范围包含不完整字符");
        }

        private void consume(int cp) {
            boolean isWord = wholeWord && word(cp);
            resolveRight(isWord);
            if (truncated) return;
            offsets[ring] = position;
            if (wholeWord) leftWord[ring] = previousWord;
            previousWord = isWord;
            if (++ring == pattern.length) ring = 0;
            position = Math.addExact(position, Character.charCount(cp));
            int token = fold(cp);
            while (matched > 0 && pattern[matched] != token) matched = prefix[matched - 1];
            if (pattern[matched] == token) matched++;
            if (matched != pattern.length) return;
            if (!wholeWord) {
                accept(new Hit(offsets[ring], position));
                matched = 0;
            } else {
                if (!leftWord[ring]) awaitingRight = new Hit(offsets[ring], position);
                // 边界不合格时，后缀仍可能是下一个有效候选的前缀。
                matched = prefix[matched - 1];
            }
        }

        private void resolveRight(boolean nextWord) {
            if (awaitingRight == null) return;
            if (!nextWord) {
                accept(awaitingRight);
                matched = 0;
            }
            awaitingRight = null;
        }

        private void accept(Hit hit) {
            if (hits.size() == limit) truncated = true;
            else hits.add(hit);
        }

        /** 逻辑断点不虚构任何正文字符。不同章节、图片两侧不能拼成一个词。 */
        boolean boundary() {
            requireOpen();
            if (pendingHigh != 0) throw invalidInput();
            resolveRight(false);
            matched = 0;
            previousWord = false;
            return !truncated;
        }

        Result finish() {
            checkpoint.run();
            boundary();
            finished = true;
            return new Result(hits, truncated);
        }

        private void requireOpen() {
            if (finished) throw new IllegalStateException("当前查找已结束");
        }
    }
}
