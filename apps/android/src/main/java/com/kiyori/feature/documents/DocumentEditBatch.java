package com.kiyori.feature.documents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次替换只生成一个撤销单元。保留各处真正改变的内容和两个坐标，
 * 避免首尾各改一个词就把中间整本小说复制到历史栈。
 */
public final class DocumentEditBatch {
    private static final class Change {
        final int beforeStart;
        final int afterStart;
        final String before;
        final String after;

        Change(int beforeStart, int afterStart, String before, String after) {
            this.beforeStart = beforeStart;
            this.afterStart = afterStart;
            this.before = before;
            this.after = after;
        }
    }

    private final int beforeSize;
    private final int afterSize;
    private final List<Change> changes;
    private final long weight;

    private DocumentEditBatch(int beforeSize, int afterSize, List<Change> changes, long weight) {
        this.beforeSize = beforeSize;
        this.afterSize = afterSize;
        this.changes = changes;
        this.weight = weight;
    }

    static DocumentEditBatch between(String before, String after) {
        int start = 0;
        int common = Math.min(before.length(), after.length());
        while (start < common && before.charAt(start) == after.charAt(start)) start++;
        if (!DocumentTextRules.boundary(before, start) || !DocumentTextRules.boundary(after, start)) start--;
        int oldEnd = before.length();
        int newEnd = after.length();
        while (oldEnd > start && newEnd > start && before.charAt(oldEnd - 1) == after.charAt(newEnd - 1)) {
            oldEnd--;
            newEnd--;
        }
        if (!DocumentTextRules.boundary(before, oldEnd) || !DocumentTextRules.boundary(after, newEnd)) {
            oldEnd++;
            newEnd++;
        }
        if (start == oldEnd && start == newEnd) {
            return new DocumentEditBatch(before.length(), after.length(), Collections.emptyList(), 0);
        }
        Change edit = new Change(start, start, before.substring(start, oldEnd), after.substring(start, newEnd));
        return new DocumentEditBatch(before.length(), after.length(), Collections.singletonList(edit),
                (long) edit.before.length() + edit.after.length());
    }

    /**
     * 所有位置均来自操作前同一快照，先完整计算长度、实际编码字节与可撤销预算。
     * 即使替换文本很长，也不会在检查通过前构造放大后的正文。
     */
    static DocumentEditBatch plan(String source, List<DocumentLiteralSearch.Hit> hits, String replacement,
                                  long byteLimit, long historyLimit, Runnable checkpoint) {
        checkpoint.run();
        long replacementBytes = DocumentTextRules.utf8Length(replacement);
        long bytes = byteLimit == Long.MAX_VALUE ? 0 : DocumentTextRules.utf8Length(source);
        long size = source.length();
        long weight = 0;
        int previousEnd = 0;
        List<Change> changes = new ArrayList<>();
        for (DocumentLiteralSearch.Hit hit : hits) {
            checkpoint.run();
            if (hit.start < previousEnd || hit.end < hit.start || hit.end > source.length()) throw stale();
            int start = (int) hit.start;
            int end = (int) hit.end;
            if (!DocumentTextRules.boundary(source, start) || !DocumentTextRules.boundary(source, end)) {
                throw new IllegalArgumentException("替换范围截断了字符");
            }
            previousEnd = end;
            int removed = end - start;
            if (removed == replacement.length() && source.regionMatches(start, replacement, 0, removed)) continue;
            weight += (long) removed + replacement.length();
            if (weight > historyLimit) {
                throw new IllegalArgumentException("本次替换超出撤销容量，请缩小范围或分次替换");
            }
            if (byteLimit != Long.MAX_VALUE) {
                bytes += replacementBytes - DocumentTextRules.utf8Length(source, start, end);
            }
            long destination = start + size - source.length();
            size += (long) replacement.length() - removed;
            if (destination + replacement.length() > Integer.MAX_VALUE - 8L) throw tooLarge();
            changes.add(new Change(start, (int) destination, source.substring(start, end), replacement));
        }
        if (size > Integer.MAX_VALUE - 8L) throw tooLarge();
        if (bytes > byteLimit) throw new IllegalArgumentException("代码与 Markdown 编辑缓冲超过 1 MiB");
        return new DocumentEditBatch(source.length(), (int) size, changes, weight);
    }

    private static IllegalArgumentException stale() {
        return new IllegalArgumentException("文本修订或选择范围已变化，请重新选择");
    }

    private static IllegalArgumentException tooLarge() {
        return new IllegalArgumentException("替换结果超出当前文本缓冲区的字符寻址范围");
    }

    String apply(String source, boolean reverse, Runnable checkpoint) {
        checkpoint.run();
        if (source.length() != (reverse ? afterSize : beforeSize)) throw stale();
        if (changes.isEmpty()) return source;
        StringBuilder output = new StringBuilder(reverse ? beforeSize : afterSize);
        int previousEnd = 0;
        for (Change change : changes) {
            int start = reverse ? change.afterStart : change.beforeStart;
            String expected = reverse ? change.after : change.before;
            if (!source.regionMatches(start, expected, 0, expected.length())) throw stale();
            copy(output, source, previousEnd, start, checkpoint);
            output.append(reverse ? change.before : change.after);
            previousEnd = start + expected.length();
        }
        copy(output, source, previousEnd, source.length(), checkpoint);
        checkpoint.run();
        return output.toString();
    }

    private static void copy(StringBuilder target, String text, int from, int until, Runnable checkpoint) {
        while (from < until) {
            checkpoint.run();
            int end = from + Math.min(65536, until - from);
            target.append(text, from, end);
            from = end;
        }
    }

    long weight() {
        return weight;
    }

    int count() {
        return changes.size();
    }
}
