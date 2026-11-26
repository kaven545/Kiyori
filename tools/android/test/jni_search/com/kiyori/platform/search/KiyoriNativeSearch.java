package com.kiyori.platform.search;

import java.nio.file.Files;
import java.nio.file.Path;

/** 实际 JNI ABI/JSON 验证，只读取本测试独占创建的临时夹具。 */
public final class KiyoriNativeSearch {
    private static native String searchJson(String path, String[] patterns, String filePattern,
            boolean caseInsensitive, boolean literal, int contextLines, int maxResults);

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        System.load(Path.of(args[0]).toAbsolutePath().toString());
        Path root = Files.createTempDirectory("kiyori-jni-search-");
        Path sample = root.resolve("sample.txt");
        try {
            Files.writeString(sample, "before\nneedle[1]\nneedle1\nend\n");
            String literal = searchJson(sample.toString(), new String[]{"needle[1]"}, "*", false, true, 1, 100);
            require(literal.contains("\"success\":true"), "literal call failed: " + literal);
            require(literal.contains("\"firstMatchLine\":2"), "literal parameter ignored");
            require(literal.contains("\"matchCount\":1"), "wrong match count");
            require(literal.contains("\"matchContext\":\"before\\nneedle[1]\\nneedle1\""), "context contract drift");

            String regex = searchJson(sample.toString(), new String[]{"needle[1]"}, "*", false, false, 0, 100);
            require(regex.contains("\"firstMatchLine\":3"), "regex parameter drift");
            String missing = searchJson(root.resolve("missing").toString(), new String[]{"needle"}, "*", false, false, 1, 100);
            require(missing.contains("\"success\":false") && missing.contains("\"blocks\":[]"), "missing path swallowed");
            String invalid = searchJson(sample.toString(), new String[]{"["}, "*", false, false, 1, 100);
            require(invalid.contains("\"success\":false"), "invalid regex swallowed");
            String[] patterns = new String[1024];
            java.util.Arrays.fill(patterns, "needle");
            String many = searchJson(sample.toString(), patterns, "*", false, false, 0, 100);
            require(many.contains("\"success\":true"), "JNI local reference lifecycle failed");
            String deniedSize = searchJson(sample.toString(), new String[]{"needle"}, "*", false, false, 4097, 100);
            require(deniedSize.contains("\"success\":false"), "context limit silently clamped");
            String tooMany = searchJson(sample.toString(), new String[1025], "*", false, false, 0, 100);
            require(tooMany.contains("\"success\":false"), "pattern count limit ignored");
            String tooLarge = searchJson(sample.toString(), new String[]{"字".repeat(350000)}, "*", false, true, 0, 100);
            require(tooLarge.contains("\"success\":false"), "UTF-8 pattern byte limit ignored");
            String nullPath = searchJson(null, new String[]{"needle"}, "*", false, true, 0, 100);
            require(nullPath.contains("\"success\":false"), "null path accepted");
            String nullPatterns = searchJson(sample.toString(), null, "*", false, true, 0, 100);
            require(nullPatterns.contains("\"success\":false"), "null patterns array accepted");
            String nullElem = searchJson(sample.toString(), new String[]{null}, "*", false, true, 0, 100);
            require(nullElem.contains("\"success\":false"), "null pattern element accepted");
            String loneSurrogate = searchJson(sample.toString(), new String[]{"bad" + '\uD800'}, "*", false, true, 0, 100);
            require(loneSurrogate.contains("\"success\":false"), "lone UTF-16 surrogate silently replaced");
            System.out.println("Kiyori actual JNI search: 12 scenarios passed");
        } finally {
            Files.deleteIfExists(sample);
            Files.delete(root);
        }
    }
}
