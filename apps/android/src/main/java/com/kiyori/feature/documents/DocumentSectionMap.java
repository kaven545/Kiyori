package com.kiyori.feature.documents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 章节内位置使用 Int，整书累计使用 Long。零长度图片与空章节不占字符坐标。 */
public final class DocumentSectionMap {
    public static final class Location {
        final int section;
        final int offset;

        private Location(int section, int offset) {
            this.section = section;
            this.offset = offset;
        }
    }

    private final long[] starts;

    DocumentSectionMap(int[] lengths) {
        starts = new long[lengths.length + 1];
        for (int i = 0; i < lengths.length; i++) {
            if (lengths[i] < 0) throw new IllegalArgumentException("分片长度无效");
            starts[i + 1] = Math.addExact(starts[i], lengths[i]);
        }
    }

    long length() {
        return starts[starts.length - 1];
    }

    Location locate(long position) {
        if (position < 0 || position >= length()) throw new IllegalArgumentException("查找位置超出正文");
        int low = 0;
        int high = starts.length - 1;
        // upper_bound 跳过同坐标的空分片，不能把下一段开头送给前一张图片。
        while (low + 1 < high) {
            int mid = (low + high) >>> 1;
            if (starts[mid] <= position) low = mid;
            else high = mid;
        }
        return new Location(low, (int) (position - starts[low]));
    }

    /**
     * 只给当前组合的可见分片投影高亮。跨界条目按两侧的实际原文长度裁剪，
     * 不因截断、整词邻接或大小写判定而与跳转列表出现不同结果。
     */
    List<DocumentLiteralSearch.Hit> clip(List<DocumentLiteralSearch.Hit> hits, int section) {
        if (section < 0 || section >= starts.length - 1) return Collections.emptyList();
        long start = starts[section];
        long end = starts[section + 1];
        if (start == end) return Collections.emptyList();
        int low = 0;
        int high = hits.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (hits.get(mid).end <= start) low = mid + 1;
            else high = mid;
        }
        if (low == hits.size() || hits.get(low).start >= end) return Collections.emptyList();
        List<DocumentLiteralSearch.Hit> visible = new ArrayList<>();
        for (int i = low; i < hits.size(); i++) {
            DocumentLiteralSearch.Hit hit = hits.get(i);
            if (hit.start >= end) break;
            visible.add(new DocumentLiteralSearch.Hit(
                    Math.max(start, hit.start) - start, Math.min(end, hit.end) - start));
        }
        return visible;
    }
}
