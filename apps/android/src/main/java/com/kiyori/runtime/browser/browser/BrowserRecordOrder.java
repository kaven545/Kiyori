package com.kiyori.runtime.browser.browser;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** DataStore 编辑块使用的纯顺序规则。所有比较均针对事务开始时读到的当前快照。 */
public final class BrowserRecordOrder {
    private BrowserRecordOrder() {}

    /** 拖动只允许当前同级集合的完整排列，防止已移走的条目占用序号或新条目出现重复序号。 */
    public static Map<Long, Long> permutation(List<Long> current, List<Long> requested) {
        if (current.size() != requested.size()) throw changed();
        Set<Long> remaining = new HashSet<>(current);
        Map<Long, Long> positions = new HashMap<>();
        for (Long id : requested) {
            if (id == null || !remaining.remove(id)) throw changed();
            positions.put(id, (long) positions.size());
        }
        if (!remaining.isEmpty()) throw changed();
        return positions;
    }

    private static IllegalStateException changed() {
        return new IllegalStateException("列表内容已变化，请重新排序");
    }

    public static long appendAfter(long maximum) {
        if (maximum == Long.MAX_VALUE) throw new IllegalArgumentException("书签排序值已达上限");
        return maximum + 1;
    }

    /** 旧记录以毫秒作 ID，无需迁移；只避开正在使用的值。 */
    public static long unusedId(long now, Set<Long> occupied) {
        while (occupied.contains(now)) {
            if (now == Long.MAX_VALUE) throw new IllegalArgumentException("记录 ID 已达上限");
            now++;
        }
        return now;
    }

    /**
     * 同一网址与分类在同一毫秒再次访问时要与已打开的删除弹窗区分。
     * 仅在冲突时前进，不让历史中的异常未来时间长期推高系统时钟。
     */
    public static long visitTime(long now, Long previous) {
        if (previous == null || previous < now) return now;
        if (now <= Long.MAX_VALUE - 1000L && previous > now + 1000L) return now;
        if (previous == Long.MAX_VALUE) {
            if (previous == now) throw new IllegalArgumentException("历史记录时间已达上限");
            return now;
        }
        return previous + 1;
    }

    public static long cutoff(long now, long interval) {
        if (interval < 0) throw new IllegalArgumentException("时间范围无效");
        return now < Long.MIN_VALUE + interval ? Long.MIN_VALUE : now - interval;
    }
}
