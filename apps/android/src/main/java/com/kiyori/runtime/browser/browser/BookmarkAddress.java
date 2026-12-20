package com.kiyori.runtime.browser.browser;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** 书签按完整导航地址标识；来源页和旧历史键沿用不含 fragment 的规则。 */
public final class BookmarkAddress {
    private BookmarkAddress() {}

    public static String normalize(String raw, boolean keepFragment) {
        if (raw == null) return null;
        String text = raw.trim();
        try {
            URI uri = new URI(text);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return null;
            scheme = scheme.toLowerCase(Locale.ROOT);
            String authority = uri.getRawAuthority();
            if (authority == null || authority.isEmpty() || authority.indexOf('@') >= 0) return null;

            // URI.getHost() 对 Unicode 主机返回 null。仅转换主机部分，不重编码签名查询或路径。
            String host = uri.getHost();
            int port = uri.getPort();
            if (host == null) {
                int colon = authority.lastIndexOf(':');
                String name = colon < 0 ? authority : authority.substring(0, colon);
                if (name.isEmpty() || name.indexOf(':') >= 0 || name.indexOf('%') >= 0) return null;
                String ascii = IDN.toASCII(name, IDN.USE_STD3_ASCII_RULES);
                String suffix = colon < 0 ? "" : authority.substring(colon);
                URI canonical = new URI(scheme + "://" + ascii + suffix).parseServerAuthority();
                host = canonical.getHost();
                port = canonical.getPort();
            }
            if (host == null || host.isEmpty() || authority.endsWith(":") || port == 0 || port > 65535) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (host.indexOf(':') >= 0 && !host.startsWith("[")) host = "[" + host + "]";
            StringBuilder address = new StringBuilder(scheme).append("://").append(host);
            int defaultPort = scheme.equals("https") ? 443 : 80;
            if (port != -1 && port != defaultPort) address.append(':').append(port);
            String path = uri.getRawPath();
            address.append(path == null || path.isEmpty() ? "/" : path);
            if (uri.getRawQuery() != null) address.append('?').append(uri.getRawQuery());
            if (keepFragment && uri.getRawFragment() != null) address.append('#').append(uri.getRawFragment());
            return address.toString();
        } catch (IllegalArgumentException | URISyntaxException invalid) {
            // 原始地址可能带签名、个人查询或账号，校验失败不向 UI 或日志转交原始异常。
            return null;
        }
    }
}
