package com.kiyori.runtime.player;

import com.kiyori.platform.protocol.HlsManifest;
import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;

/** 仅在生成会话清单时使用。播放器和转封装必须按原始文件位置解析相对路径。 */
public final class PlayerHlsLocalReference {
    private PlayerHlsLocalReference() {}

    public static String normalize(String content, String baseUri, boolean localPaths) {
        URI base = baseUri == null ? null : parse(baseUri);
        return HlsManifest.rewriteReferences(content, raw -> normalizeOne(raw, base, localPaths));
    }

    private static String normalizeOne(String raw, URI base, boolean localPaths) {
        HlsManifest.checkReference(raw);
        URI ref = parse(raw);
        if (ref.isAbsolute() && !"file".equalsIgnoreCase(ref.getScheme())) return raw;
        if (base == null && !ref.isAbsolute()) return raw;
        URI resolved = ref.isAbsolute() ? ref : base.resolve(ref);
        if (!"file".equalsIgnoreCase(resolved.getScheme())) return resolved.toString();
        if (resolved.getRawAuthority() != null || resolved.getRawPath() == null
                || !resolved.getRawPath().startsWith("/")) {
            throw new IllegalArgumentException("HLS 本地资源需要绝对文件路径");
        }
        if (resolved.getRawQuery() != null || resolved.getRawFragment() != null) {
            throw new IllegalArgumentException("HLS 本地路径中的问号或井号需要百分号编码");
        }
        // 解码不能把一个引用扩展成额外的指令、行或带双引号的属性。
        // 使用 URI.normalize().getPath() 保持 POSIX 绝对路径语义（跨 Android 与 Windows 单测一致）。
        String decoded = resolved.normalize().getPath();
        HlsManifest.checkReference(decoded);
        return localPaths ? decoded : "file://" + resolved.getRawPath();
    }

    private static URI parse(String value) {
        try {
            return new URI(value);
        } catch (URISyntaxException malformed) {
            throw new IllegalArgumentException("本地 HLS 资源地址格式无效");
        }
    }
}
