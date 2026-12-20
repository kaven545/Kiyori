package com.kiyori.runtime.browser.browser;

import com.kiyori.platform.protocol.HlsAttributes;
import com.kiyori.platform.protocol.HlsByteRange;
import com.kiyori.platform.protocol.HlsManifest;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 将一份媒体清单编译为独立资源和本地引用。每次调用使用独立状态，不持有网络或任务。 */
final class BrowserHlsPlan {
    final String text;
    final List<Resource> resources;

    static final class Resource {
        final String url;
        final String name;
        final String localUri;
        private long minimumBytes = 1;

        Resource(String url, String name, String localUri) {
            this.url = url;
            this.name = name;
            this.localUri = localUri;
        }

        long minimumBytes() {
            return minimumBytes;
        }

        private void include(HlsByteRange range) {
            if (range != null) minimumBytes = Math.max(minimumBytes, range.endExclusive);
        }
    }

    private BrowserHlsPlan(String text, List<Resource> resources) {
        this.text = text;
        this.resources = resources;
    }

    static BrowserHlsPlan compile(String content, String base, String directory, int limit) {
        if (!HlsManifest.hasHeader(content)) throw new IllegalArgumentException("无效的 HLS 清单头");
        Builder builder = new Builder(base, directory, limit);
        String text = HlsManifest.mapLines(content, builder::rewrite);
        if (builder.pendingRange != null || builder.waitingForMedia) {
            throw new IllegalArgumentException("HLS 清单末尾缺少媒体分片");
        }
        if (!builder.hasMedia) throw new IllegalArgumentException("HLS 清单没有可保存的媒体分片");
        return new BrowserHlsPlan(text, new ArrayList<>(builder.entries.values()));
    }

    static String resolve(String base, String value) {
        HlsManifest.checkReference(value);
        URI result;
        try {
            // java.net.URI.resolve 对仅含查询的引用会移除末段文件名。签名只能沿用原始编码。
            if (value.startsWith("?")) {
                int end = base.indexOf('#');
                if (end < 0) end = base.length();
                int query = base.indexOf('?');
                if (query >= 0) end = Math.min(end, query);
                result = URI.create(base.substring(0, end) + value);
            } else {
                result = URI.create(base).resolve(value);
            }
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("HLS 资源地址格式无效");
        }
        String scheme = result.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || result.getRawAuthority() == null || result.getRawAuthority().isEmpty()) {
            throw new IllegalArgumentException("HLS 离线资源需要完整的 HTTP 或 HTTPS 地址");
        }
        return result.toString();
    }

    static String extension(String address) {
        int end = address.length();
        int query = address.indexOf('?');
        int fragment = address.indexOf('#');
        if (query >= 0) end = query;
        if (fragment >= 0) end = Math.min(end, fragment);
        int dot = address.lastIndexOf('.', end - 1);
        if (dot < 0 || end - dot < 2 || end - dot > 9) return ".bin";
        for (int i = dot + 1; i < end; i++) {
            if (!Character.isLetterOrDigit(address.charAt(i))) return ".bin";
        }
        String suffix = address.substring(dot, end).toLowerCase(Locale.ROOT);
        return suffix.equals(".jpeg") ? ".jpg" : suffix;
    }

    private static final class Builder {
        final String base;
        final String directory;
        final int limit;
        final Map<String, Resource> entries = new LinkedHashMap<>();
        final HlsByteRange.Cursor segments = new HlsByteRange.Cursor();
        final HlsByteRange.Cursor maps = new HlsByteRange.Cursor();
        final HlsByteRange.Cursor parts = new HlsByteRange.Cursor();
        int urlChars;
        int mediaIndex;
        int resourceIndex;
        String pendingRange;
        boolean waitingForMedia;
        boolean hasMedia;

        Builder(String base, String directory, int limit) {
            this.base = base;
            this.limit = limit;
            URI prefix = URI.create(directory);
            if (!"file".equalsIgnoreCase(prefix.getScheme()) || prefix.getRawAuthority() != null
                    || prefix.getRawPath() == null || !prefix.getRawPath().startsWith("/")
                    || prefix.getRawQuery() != null || prefix.getRawFragment() != null) {
                throw new IllegalArgumentException("离线包目录必须是本地文件 URI");
            }
            String path = prefix.getRawPath();
            this.directory = "file://" + path + (path.endsWith("/") ? "" : "/");
        }

        String rewrite(String raw) {
            String line = raw.trim();
            if (line.isEmpty()) return raw;
            if (line.charAt(0) != '#') {
                Resource media = register(line, true);
                media.include(segments.accept(media.url, pendingRange));
                pendingRange = null;
                waitingForMedia = false;
                hasMedia = true;
                return media.localUri;
            }

            String tag = HlsManifest.tagName(line);
            switch (tag) {
                case "#EXTINF":
                    if (waitingForMedia) throw new IllegalArgumentException("HLS 分片缺少地址");
                    waitingForMedia = true;
                    return raw;
                case "#EXT-X-BYTERANGE":
                    if (pendingRange != null || !line.contains(":")) {
                        throw new IllegalArgumentException("HLS 分片的字节范围缺失或重复");
                    }
                    pendingRange = line.substring(line.indexOf(':') + 1).trim();
                    return raw;
                case "#EXT-X-KEY":
                case "#EXT-X-MAP":
                case "#EXT-X-PART":
                    return rewriteAttribute(raw, tag);
                case "#EXT-X-RENDITION-REPORT":
                case "#EXT-X-PRELOAD-HINT":
                case "#EXT-X-SERVER-CONTROL":
                    // 离线包没有下一次清单刷新，不能保留指向未下载资源的提示。
                    return null;
                case "#EXT-X-SKIP":
                    throw new IllegalArgumentException("增量 HLS 清单缺少完整历史分片");
                case "#EXT-X-STREAM-INF":
                    throw new IllegalArgumentException("尚未解析完主清单，不能作为媒体清单保存");
                case "#EXT-X-SESSION-DATA":
                    // RFC 8216 允许 EXT-X-SESSION-DATA 仅携带内联 VALUE 而不含外部 URI。
                    if (HlsAttributes.parse(raw).value("URI") != null) {
                        throw new IllegalArgumentException("离线媒体清单包含未解析的关联清单");
                    }
                    return raw;
                default:
                    if (HlsManifest.referenceAttribute(tag) != null) {
                        throw new IllegalArgumentException("离线媒体清单包含未解析的关联清单");
                    }
                    return raw;
            }
        }

        private String rewriteAttribute(String line, String tag) {
            HlsAttributes fields = HlsAttributes.parse(line);
            if ("#EXT-X-KEY".equals(tag) && "NONE".equalsIgnoreCase(fields.required("METHOD"))) {
                if (fields.value("URI") != null) throw new IllegalArgumentException("METHOD=NONE 不能指定密钥地址");
                return line;
            }
            Resource resource = register(fields.required("URI"), false);
            if ("#EXT-X-PART".equals(tag)) {
                resource.include(parts.accept(resource.url, fields.value("BYTERANGE")));
                hasMedia = true;
            } else if ("#EXT-X-MAP".equals(tag)) {
                resource.include(maps.accept(resource.url, fields.value("BYTERANGE")));
            }
            return fields.replace("URI", resource.localUri);
        }

        private Resource register(String reference, boolean media) {
            String url = resolve(base, reference);
            Resource previous = entries.get(url);
            if (previous != null) return previous;
            if (entries.size() >= limit) throw new IllegalArgumentException("HLS 清单资源数量超过 " + limit);
            // 长公共基址会在每个相对引用中展开，仅限制原始清单长度不足以限制内存。
            if (url.length() > HlsManifest.MAX_RESOURCE_URL_CHARS - urlChars) {
                throw new IllegalArgumentException("HLS 清单展开后的资源地址总长度超过上限");
            }
            urlChars += url.length();
            String name = (media ? "segment_" + mediaIndex++ : "resource_" + resourceIndex++) + extension(url);
            Resource resource = new Resource(url, name, directory + name);
            entries.put(url, resource);
            return resource;
        }
    }
}
