package com.kiyori.feature.documents;

import java.net.URI;
import java.net.URISyntaxException;

/** 工作台保存对话框与真正提交使用同一个名称和来源判定。 */
final class DocumentCopyTarget {
    private DocumentCopyTarget() {}

    static String suggestedName(String displayName) {
        int dot = displayName.lastIndexOf('.');
        boolean hasExtension = dot > 0 && dot + 1 < displayName.length();
        if (hasExtension) return displayName.substring(0, dot) + "_edited" + displayName.substring(dot);
        return displayName + "_edited.txt";
    }

    static String nameError(String name) {
        boolean blank = true;
        if (name.equals(".") || name.equals("..")) return "副本名称不能是目录标记";
        if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) return "名称中不能包含路径分隔符";
        for (int i = 0; i < name.length(); i++) {
            if (!Character.isWhitespace(name.charAt(i)) && !Character.isSpaceChar(name.charAt(i))) blank = false;
            if (Character.isISOControl(name.charAt(i))) return "名称中不能包含控制字符";
        }
        if (blank) return "请输入副本名称";
        try {
            DocumentTextRules.utf8Length(name);
        } catch (IllegalArgumentException badName) {
            return "名称中包含不完整字符";
        }
        return null;
    }

    static String siblingError(String source, String name) {
        String error = nameError(name);
        if (error != null) return error;
        if (!source.startsWith("/") || source.endsWith("/")) return "请选择副本保存位置";
        if (source.substring(source.lastIndexOf('/') + 1).equals(name)) return "同目录副本必须使用不同名称";
        return null;
    }

    static String sibling(String source, String name) {
        String error = siblingError(source, name);
        if (error != null) throw new IllegalArgumentException(error);
        return source.substring(0, source.lastIndexOf('/') + 1) + name;
    }

    /**
     * 保存位置选择器可能返回同一个文档的另一种 URI。比较同提供方的文档 ID，
     * 忽略 tree 授权外层、片段及查询。不同提供方之间没有可靠的全局文档身份。
     */
    static boolean permitsExport(String source, String destination) {
        if (destination == null || source.equals(destination)) return false;
        try {
            URI target = new URI(destination);
            if (!isContent(target)) return false;
            if (!source.regionMatches(true, 0, "content:", 0, 8)) return true;
            URI original = new URI(source);
            if (!isContent(original)) return false;
            if (!original.getAuthority().equalsIgnoreCase(target.getAuthority())) return true;
            if (original.getPath().equals(target.getPath())) return false;
            String id = documentId(original);
            return id == null || !id.equals(documentId(target));
        } catch (URISyntaxException invalid) {
            return false;
        }
    }

    private static boolean isContent(URI uri) {
        return "content".equalsIgnoreCase(uri.getScheme()) && uri.getAuthority() != null &&
                !uri.getAuthority().isEmpty() && uri.getPath() != null && uri.getPath().length() > 1;
    }

    private static String documentId(URI uri) {
        String[] parts = uri.getRawPath().split("/");
        if ((parts.length == 3 && parts[1].equals("document")) ||
                (parts.length == 5 && parts[1].equals("tree") && parts[3].equals("document"))) {
            // 先按原始路径分段，再解码单个 ID。加号在 URI 路径中是普通字符。
            return URI.create("id:/" + parts[parts.length - 1]).getPath().substring(1);
        }
        return null;
    }
}
