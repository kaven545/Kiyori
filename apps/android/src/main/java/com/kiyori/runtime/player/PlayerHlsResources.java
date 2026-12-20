package com.kiyori.runtime.player;

import com.kiyori.platform.protocol.HlsManifest;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToIntFunction;

/**
 * 一条播放桥接会话的资源索引。清单内资源必须一起注册；逐条淘汰会让长清单头部在首次读取前就失效。
 * T 是完整的请求身份，同一 URL 的不同请求头不能共用一个入口。
 */
public final class PlayerHlsResources<T> implements AutoCloseable {
    @FunctionalInterface
    public interface Resolver<T> {
        T resolve(String reference);
    }

    private final Object writer = new Object();
    private final LinkedHashMap<String, T> resources = new LinkedHashMap<>(128, 0.75f, true);
    private final Map<T, String> ids = new HashMap<>();
    private final ToIntFunction<T> size;
    private final int capacity;
    private final int maxChars;
    private volatile boolean closed;
    private int storedChars;

    public PlayerHlsResources(ToIntFunction<T> size) {
        this(HlsManifest.MAX_RESOURCES, HlsManifest.MAX_RESOURCE_URL_CHARS, size);
    }

    PlayerHlsResources(int capacity, int maxChars, ToIntFunction<T> size) {
        if (capacity <= 0 || maxChars <= 0) throw new IllegalArgumentException("HLS 资源容量无效");
        this.capacity = capacity;
        this.maxChars = maxChars;
        this.size = size;
    }

    public synchronized T lookup(String id) {
        return resources.get(id);
    }

    public String rewrite(String manifest, String prefix, Resolver<T> resolver) {
        // 多个清单顺序提交；解析、解析相对地址和拼接正文期间，分片读取与 close 均不等待 writer。
        synchronized (writer) {
            ensureOpen();
            Batch batch = new Batch();
            String output = HlsManifest.rewriteReferences(manifest, reference -> {
                ensureOpen();
                if (reference.regionMatches(true, 0, "data:", 0, 5)) return reference;
                T resource = resolver.resolve(reference);
                return prefix + batch.register(resource);
            });
            commit(batch);
            return output;
        }
    }

    private final class Batch {
        final Map<T, String> entries = new LinkedHashMap<>();
        int chars;

        String register(T resource) {
            String existing = entries.get(resource);
            if (existing != null) return existing;
            int length = size.applyAsInt(resource);
            if (entries.size() >= capacity || length < 0 || length > maxChars - chars) {
                throw new IllegalArgumentException("当前清单超出播放会话的资源容量");
            }
            chars += length;
            String id;
            synchronized (PlayerHlsResources.this) {
                id = ids.get(resource);
            }
            if (id == null) id = UUID.randomUUID().toString().replace("-", "");
            entries.put(resource, id);
            return id;
        }
    }

    private synchronized void commit(Batch batch) {
        ensureOpen();
        // 先移出本轮将复用的项，再只从旧清单中回收最久未使用的资源，最后整体追加。
        // 重叠资源保持原有 ID，播放器手中上一轮的地址仍有效。
        for (Map.Entry<T, String> entry : batch.entries.entrySet()) {
            T previous = resources.remove(entry.getValue());
            if (previous != null) {
                // HashMap.put 对相等键保留旧对象，显式删除才能释放上一轮的 URL 和请求头。
                ids.remove(previous);
                storedChars -= size.applyAsInt(previous);
            }
        }
        Iterator<T> oldest = resources.values().iterator();
        while (resources.size() > capacity - batch.entries.size() || storedChars > maxChars - batch.chars) {
            T expired = oldest.next();
            oldest.remove();
            ids.remove(expired);
            storedChars -= size.applyAsInt(expired);
        }
        batch.entries.forEach((resource, id) -> {
            ids.put(resource, id);
            resources.put(id, resource);
        });
        storedChars += batch.chars;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("播放桥接已关闭");
    }

    @Override
    public synchronized void close() {
        closed = true;
        resources.clear();
        ids.clear();
        storedChars = 0;
    }
}
