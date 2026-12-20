package com.kiyori.runtime.browser.browser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 单份书签快照的目录索引。先按同级顺序迭代遍历，再倒序合并子树边界与计数。
 * 每个可达节点只入栈一次；层级来自数据文件，不能借用 Android 线程调用栈。
 */
public final class BookmarkFolderIndex {
    public static final class Folder {
        public final long id;
        public final Long parentId;
        public final String title;
        public final boolean secret;
        public final long order;
        public final long createdAt;

        public Folder(long id, Long parentId, String title, boolean secret, long order, long createdAt) {
            this.id = id;
            this.parentId = parentId;
            this.title = title;
            this.secret = secret;
            this.order = order;
            this.createdAt = createdAt;
        }
    }

    public static final class Entry {
        public final Folder folder;
        public final int depth;
        private final int start;
        private int end;

        private Entry(Folder folder, int depth, int start) {
            this.folder = folder;
            this.depth = depth;
            this.start = start;
            end = start + 1;
        }

        public int subtreeSize() {
            return end - start;
        }

        private boolean contains(Entry candidate) {
            return candidate.start >= start && candidate.start < end;
        }
    }

    private static final Comparator<Folder> SIBLING_ORDER =
            Comparator.comparingLong((Folder folder) -> folder.order)
                    .thenComparingLong(folder -> folder.createdAt)
                    .thenComparingLong(folder -> folder.id);

    private final Map<Long, Entry> entries = new HashMap<>();
    private final List<Entry> traversal;
    private final boolean valid;

    public BookmarkFolderIndex(List<Folder> folders) {
        Map<Long, List<Folder>> children = new HashMap<>();
        Map<Long, Folder> unique = new HashMap<>();
        boolean clean = true;
        for (Folder folder : folders) {
            if (folder.title.trim().isEmpty() || unique.put(folder.id, folder) != null) clean = false;
        }
        for (Folder folder : folders) {
            if (unique.get(folder.id) != folder) continue;
            if (folder.parentId != null) {
                Folder parent = unique.get(folder.parentId);
                if (parent == null || parent.secret != folder.secret) {
                    clean = false;
                    continue;
                }
            }
            children.computeIfAbsent(folder.parentId, ignored -> new ArrayList<>()).add(folder);
        }
        ArrayDeque<Folder> pending = new ArrayDeque<>();
        pushChildren(pending, children.remove(null));
        List<Entry> ordered = new ArrayList<>(folders.size());
        while (!pending.isEmpty()) {
            Folder folder = pending.pop();
            if (entries.containsKey(folder.id)) continue;
            int depth = folder.parentId == null ? 0 : entries.get(folder.parentId).depth + 1;
            Entry entry = new Entry(folder, depth, ordered.size());
            entries.put(folder.id, entry);
            ordered.add(entry);
            pushChildren(pending, children.remove(folder.id));
        }
        // 环及其挂载的所有后代均不可从根到达。无效图不能用于导入或提交。
        valid = clean && ordered.size() == folders.size();
        for (int i = ordered.size() - 1; i >= 0; i--) {
            Entry child = ordered.get(i);
            if (child.folder.parentId != null) {
                Entry parent = entries.get(child.folder.parentId);
                parent.end = Math.max(parent.end, child.end);
            }
        }
        traversal = Collections.unmodifiableList(ordered);
    }

    private static void pushChildren(ArrayDeque<Folder> pending, List<Folder> children) {
        if (children == null) return;
        children.sort(SIBLING_ORDER);
        for (int i = children.size() - 1; i >= 0; i--) pending.push(children.get(i));
    }

    public boolean isValid() {
        return valid;
    }

    public List<Entry> ordered() {
        return traversal;
    }

    public boolean accepts(Long folderId, boolean secret) {
        if (folderId == null) return true;
        Entry entry = entries.get(folderId);
        return entry != null && entry.folder.secret == secret;
    }

    public boolean canMove(long folderId, Long destination) {
        Entry item = entries.get(folderId);
        if (!valid || item == null) return false;
        if (destination == null) return true;
        Entry parent = entries.get(destination);
        return parent != null && item.folder.secret == parent.folder.secret && !item.contains(parent);
    }

    public Set<Long> descendants(long folderId) {
        Entry root = entries.get(folderId);
        if (root == null) return Collections.emptySet();
        Set<Long> result = new LinkedHashSet<>();
        for (int i = root.start + 1; i < root.end; i++) result.add(traversal.get(i).folder.id);
        return result;
    }

    /** 直接挂载数由调用方按空间准备。避免每个可见文件夹都重新扫描全部书签。 */
    public Map<Long, Integer> counts(Map<Long, Integer> direct) {
        Map<Long, Integer> totals = new HashMap<>();
        for (int i = traversal.size() - 1; i >= 0; i--) {
            Folder folder = traversal.get(i).folder;
            int count = Math.addExact(totals.getOrDefault(folder.id, 0), direct.getOrDefault(folder.id, 0));
            totals.put(folder.id, count);
            if (folder.parentId != null) totals.merge(folder.parentId, count, Math::addExact);
        }
        return totals;
    }

    public List<Folder> ancestorsIncludingSelf(Long folderId) {
        List<Folder> path = new ArrayList<>();
        Entry entry = entries.get(folderId);
        while (entry != null) {
            path.add(entry.folder);
            entry = entries.get(entry.folder.parentId);
        }
        Collections.reverse(path);
        return path;
    }

    /** 移动面板会同时生成许多目标。只显示末尾若干层，完整路径仍可在目录导航查看。 */
    public String compactPath(long id, int levels) {
        if (levels < 1) throw new IllegalArgumentException("目录路径层数无效");
        Entry entry = entries.get(id);
        if (entry == null) throw new IllegalArgumentException("书签目录已变更");
        ArrayDeque<String> names = new ArrayDeque<>();
        while (entry != null && names.size() < levels) {
            names.push(entry.folder.title);
            entry = entries.get(entry.folder.parentId);
        }
        StringBuilder result = new StringBuilder(entry == null ? "根目录" : "…");
        for (String name : names) result.append(" › ").append(name);
        return result.toString();
    }
}
