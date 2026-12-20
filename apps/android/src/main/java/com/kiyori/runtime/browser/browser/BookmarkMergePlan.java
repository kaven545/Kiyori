package com.kiyori.runtime.browser.browser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 一次事务中的合并计划。只维护目标位置和 ID，标题、图标和序列化仍由书签策略负责。
 * 对同名兄弟目录按各自的可见顺序一一匹配，重复导入不会把兄弟子树折叠到一起。
 */
public final class BookmarkMergePlan {
    public static final class Placement {
        public final long id;
        public final Long folderId;
        public final long order;
        public final boolean existing;

        private Placement(long id, Long folderId, long order, boolean existing) {
            this.id = id;
            this.folderId = folderId;
            this.order = order;
            this.existing = existing;
        }
    }

    private static final class Sequence {
        private final Map<Long, Long> maximum = new HashMap<>();

        void include(Long parent, long order) {
            maximum.merge(parent, order, Math::max);
        }

        long append(Long parent) {
            long last = maximum.getOrDefault(parent, -1L);
            long order = BrowserRecordOrder.appendAfter(last);
            maximum.put(parent, order);
            return order;
        }
    }

    private final boolean secret;
    private final BookmarkFolderIndex destination;
    private final Set<Long> occupied = new HashSet<>();
    private final Set<Long> destinationFolders = new HashSet<>();
    private final Map<Long, Map<String, ArrayDeque<Long>>> byName = new HashMap<>();
    // 旧版本移动操作允许同目录保留多份同地址书签。按出现次序配对，不能只留下最后的标题。
    private final Map<Long, Map<String, List<Placement>>> byUrl = new HashMap<>();
    private final Map<Long, Long> remap = new HashMap<>();
    private final List<BookmarkFolderIndex.Folder> additions = new ArrayList<>();
    private final Sequence folderOrder = new Sequence();
    private final Sequence bookmarkOrder = new Sequence();
    private long candidate;
    private final long now;
    private boolean mapped;

    public BookmarkMergePlan(BookmarkFolderIndex destination, boolean secret, long now) {
        if (!destination.isValid()) throw new IllegalArgumentException("目标书签目录结构无效");
        this.destination = destination;
        this.secret = secret;
        this.now = now;
        this.candidate = now;
        for (BookmarkFolderIndex.Entry entry : destination.ordered()) {
            BookmarkFolderIndex.Folder folder = entry.folder;
            occupied.add(folder.id);
            if (folder.secret != secret) continue;
            destinationFolders.add(folder.id);
            folderOrder.include(folder.parentId, folder.order);
            byName.computeIfAbsent(folder.parentId, ignored -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER))
                    .computeIfAbsent(folder.title.trim(), ignored -> new ArrayDeque<>()).addLast(folder.id);
        }
    }

    public void includeBookmark(long id, Long parent, boolean hidden, String url, long order) {
        if (mapped) throw new IllegalStateException("不能向已开始合并的计划追加原始书签");
        if (!occupied.add(id) || !destination.accepts(parent, hidden)) {
            throw new IllegalArgumentException("目标书签身份重复或目录无效");
        }
        if (hidden != secret) return;
        bookmarkOrder.include(parent, order);
        byUrl.computeIfAbsent(parent, ignored -> new HashMap<>())
                .computeIfAbsent(url, ignored -> new ArrayList<>(1))
                .add(new Placement(id, parent, order, true));
    }

    public void mapFolders(BookmarkFolderIndex source) {
        if (mapped) throw new IllegalStateException("书签目录已映射");
        if (!source.isValid()) throw new IllegalArgumentException("导入目录结构无效");
        mapped = true;
        for (BookmarkFolderIndex.Entry entry : source.ordered()) {
            BookmarkFolderIndex.Folder folder = entry.folder;
            Long parent = destinationOf(folder.parentId);
            String title = folder.title.trim();
            Map<String, ArrayDeque<Long>> siblings = byName.get(parent);
            ArrayDeque<Long> sameName = siblings == null ? null : siblings.get(title);
            long id;
            if (sameName != null && !sameName.isEmpty()) {
                id = sameName.removeFirst();
            } else {
                id = nextId();
                destinationFolders.add(id);
                additions.add(new BookmarkFolderIndex.Folder(id, parent, title, secret, folderOrder.append(parent), now));
            }
            remap.put(folder.id, id);
        }
    }

    public List<BookmarkFolderIndex.Folder> newFolders() {
        return Collections.unmodifiableList(additions);
    }

    public Long destinationOf(Long sourceId) {
        if (sourceId == null) return null;
        Long target = remap.get(sourceId);
        if (target == null) throw new IllegalArgumentException("备份指向不存在的书签文件夹");
        return target;
    }

    public Placement place(Long folderId, String normalizedUrl) {
        return place(folderId, normalizedUrl, 0);
    }

    public Placement place(Long folderId, String normalizedUrl, int occurrence) {
        if (!mapped) throw new IllegalStateException("请先映射书签目录");
        if (folderId != null && !destinationFolders.contains(folderId)) {
            throw new IllegalArgumentException("书签目标不在当前空间");
        }
        List<Placement> matches = byUrl.computeIfAbsent(folderId, ignored -> new HashMap<>())
                .computeIfAbsent(normalizedUrl, ignored -> new ArrayList<>(1));
        if (occurrence < 0 || occurrence > matches.size()) {
            throw new IllegalArgumentException("同地址书签序号不连续");
        }
        if (occurrence < matches.size()) return matches.get(occurrence);
        Placement created = new Placement(nextId(), folderId, bookmarkOrder.append(folderId), false);
        matches.add(created);
        return created;
    }

    private long nextId() {
        while (!occupied.add(candidate)) {
            if (candidate == Long.MAX_VALUE) throw new IllegalArgumentException("书签 ID 已达上限");
            candidate++;
        }
        return candidate;
    }
}
